package com.cloudtea.assistant.application;

import com.cloudtea.assistant.api.AssistantRunRequest;
import com.cloudtea.assistant.api.RunView;
import com.cloudtea.assistant.config.AiProperties;
import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.Set;

@Service
public class AssistantRunService {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ActorContext actors;
    private final AiProperties properties;

    public AssistantRunService(JdbcClient jdbc, ObjectMapper json, ActorContext actors, AiProperties properties) {
        this.jdbc = jdbc; this.json = json; this.actors = actors; this.properties = properties;
    }

    @Transactional
    public CreatedRun create(String idempotencyKey, AssistantRunRequest request) {
        ActorPrincipal actor = actors.require();
        UUID messageId = parseUuid(request.clientMessageId(), "clientMessageId");
        UUID requestedStoreId = parseUuid(request.storeId(), "storeId");
        if (!idempotencyKey.equals(request.clientMessageId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_MISMATCH", "Idempotency-Key 必须与 clientMessageId 相同");
        }
        if (!actor.storeId().equals(requestedStoreId.toString())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "STORE_NOT_FOUND", "门店不存在或不可见");
        }
        enforceSceneRole(actor, request.scene());
        validateAttachments(actor,request);
        validateDemand(request);
        if(request.scene()==AssistantRunRequest.Scene.MERCHANT_INSIGHT&&!request.insightContext().storeIds().stream().allMatch(actor.storeId()::equals)){
            throw new ApiException(HttpStatus.NOT_FOUND,"STORE_NOT_FOUND","经营分析包含无权访问的门店");
        }
        String payload = write(request);
        String hash = sha256(payload);
        jdbc.sql("SELECT 1 AS locked FROM (SELECT pg_advisory_xact_lock(hashtext(:key))) lock")
                .param("key", actor.tenantId() + ":" + actor.actorId() + ":" + idempotencyKey)
                .query(Integer.class).single();
        var existing = jdbc.sql("SELECT id::text, request_hash FROM ai_run WHERE tenant_id=:tenant::uuid AND actor_id=:actor::uuid AND client_message_id=:message::uuid")
                .param("tenant", actor.tenantId()).param("actor", actor.actorId()).param("message", messageId)
                .query((rs, n) -> new String[]{rs.getString(1), rs.getString(2)}).optional();
        if (existing.isPresent()) {
            if (!existing.get()[1].equals(hash)) throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同幂等键对应了不同请求");
            return new CreatedRun(view(existing.get()[0], actor), true);
        }

        UUID conversationId = request.conversationId() == null ? createConversation(actor, request.scene()) : parseUuid(request.conversationId(), "conversationId");
        if (request.conversationId() != null) {
            assertConversationOwner(conversationId, actor, request.scene());
            boolean busy = jdbc.sql("SELECT count(*) FROM ai_run WHERE tenant_id=:tenant::uuid AND conversation_id=:conversation AND status IN ('QUEUED','RUNNING')")
                    .param("tenant", actor.tenantId()).param("conversation", conversationId)
                    .query(Integer.class).single() > 0;
            if (busy) throw new ApiException(HttpStatus.CONFLICT, "CONVERSATION_BUSY", "当前会话仍有任务处理中");
        }
        UUID runId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant deadline = now.plusMillis(properties.run().deadlineMs());
        String traceId = UUID.randomUUID().toString();
        java.math.BigDecimal reservation=new java.math.BigDecimal("0.050000");
        int reserved=jdbc.sql("""
                UPDATE tenant_ai_quota SET reserved_cost_yuan=reserved_cost_yuan+:amount,revision=revision+1,updated_at=now()
                WHERE tenant_id=:tenant::uuid AND spent_cost_yuan+reserved_cost_yuan+:amount<=monthly_limit_yuan
                """).param("amount",reservation).param("tenant",actor.tenantId()).update();
        if(reserved!=1)throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"AI_QUOTA_EXCEEDED","本月 AI 服务额度已用完，请联系店主或使用普通业务功能");
        jdbc.sql("""
                INSERT INTO ai_run(id,tenant_id,store_id,actor_id,conversation_id,client_message_id,request_hash,request_payload,
                                   scene,status,phase,deadline_at,policy_versions,trace_id,reserved_cost_yuan)
                VALUES (:id,:tenant::uuid,:store::uuid,:actor::uuid,:conversation,:message::uuid,:hash,CAST(:payload AS jsonb),
                        :scene,'QUEUED','ACCEPTED',:deadline,CAST(:policy AS jsonb),:trace,:reservation)
                """).param("id", runId).param("tenant", actor.tenantId()).param("store", actor.storeId())
                .param("actor", actor.actorId()).param("conversation", conversationId).param("message", messageId)
                .param("hash", hash).param("payload", payload).param("scene", request.scene().name()).param("deadline", Timestamp.from(deadline))
                .param("policy", "{\"orchestrator\":\"run-v2\",\"retrieval\":\"retrieval-v1\"}").param("trace", traceId).param("reservation",reservation).update();
        jdbc.sql("""
                INSERT INTO conversation_message(id,tenant_id,conversation_id,seq,role,content,run_id,visibility)
                VALUES (:id,:tenant::uuid,:conversation,(SELECT coalesce(max(seq),0)+1 FROM conversation_message WHERE conversation_id=:conversation),
                        'USER',CAST(:content AS jsonb),:run,'USER')
                """).param("id",UUID.randomUUID()).param("tenant",actor.tenantId()).param("conversation",conversationId)
                .param("content",write(request.input())).param("run",runId).update();
        return new CreatedRun(view(runId.toString(), actor), false);
    }

    public RunView get(String runId) { return view(runId, actors.require()); }

    @Transactional
    public RunView cancel(String runId) {
        ActorPrincipal actor = actors.require();
        jdbc.sql("""
                WITH target AS (
                  SELECT id,tenant_id,reserved_cost_yuan FROM ai_run WHERE id=:id::uuid AND tenant_id=:tenant::uuid AND actor_id=:actor::uuid AND status IN ('QUEUED','RUNNING') FOR UPDATE
                ), done AS (
                  UPDATE ai_run r SET status='CANCELLED',phase='CANCELLED',revision=r.revision+1,updated_at=now(),reserved_cost_yuan=0
                  FROM target t WHERE r.id=t.id RETURNING t.tenant_id,t.reserved_cost_yuan AS released
                ) UPDATE tenant_ai_quota q SET reserved_cost_yuan=greatest(0,q.reserved_cost_yuan-d.released),revision=q.revision+1,updated_at=now()
                FROM done d WHERE q.tenant_id=d.tenant_id
                """).param("id", runId).param("tenant", actor.tenantId()).param("actor", actor.actorId()).update();
        return view(runId, actor);
    }

    private UUID createConversation(ActorPrincipal actor, AssistantRunRequest.Scene scene) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO conversation(id,tenant_id,store_id,owner_id,scene) VALUES (:id,:tenant::uuid,:store::uuid,:actor::uuid,:scene)")
                .param("id", id).param("tenant", actor.tenantId()).param("store", actor.storeId())
                .param("actor", actor.actorId()).param("scene", scene.name()).update();
        return id;
    }

    private void assertConversationOwner(UUID id, ActorPrincipal actor, AssistantRunRequest.Scene scene) {
        boolean exists = jdbc.sql("""
                SELECT id FROM conversation WHERE id=:id AND tenant_id=:tenant::uuid AND store_id=:store::uuid
                  AND owner_id=:actor::uuid AND scene=:scene AND closed_at IS NULL FOR UPDATE
                """).param("id", id).param("tenant", actor.tenantId()).param("store", actor.storeId())
                .param("actor", actor.actorId()).param("scene", scene.name()).query(UUID.class).optional().isPresent();
        if (!exists) throw new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "会话不存在或不可见");
    }

    private void enforceSceneRole(ActorPrincipal actor, AssistantRunRequest.Scene scene) {
        if (scene == AssistantRunRequest.Scene.MERCHANT_INSIGHT && !actor.hasRole("OWNER") && !actor.hasRole("STAFF")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SCENE_PERMISSION_DENIED", "经营分析仅对商家员工开放");
        }
    }

    private void validateAttachments(ActorPrincipal actor,AssistantRunRequest request){
        if(request.input().attachmentIds()==null||request.input().attachmentIds().isEmpty())return;
        for(String id:request.input().attachmentIds()){
            UUID file=parseUuid(id,"attachmentId");int count=jdbc.sql("""
                SELECT count(*) FROM source_file WHERE id=:id AND tenant_id=:tenant::uuid AND uploader_id=:actor::uuid
                  AND purpose='ASSISTANT_INPUT' AND scan_status='SAFE' AND(expires_at IS NULL OR expires_at>now())
                """).param("id",file).param("tenant",actor.tenantId()).param("actor",actor.actorId()).query(Integer.class).single();
            if(count!=1)throw new ApiException(HttpStatus.NOT_FOUND,"ATTACHMENT_NOT_AVAILABLE","附件不存在、已过期或不属于当前用户");
        }
    }
    private void validateDemand(AssistantRunRequest request){
        if(request.explicitDemand()==null)return;Set<String> allowed=Set.of("strong_bitterness","caffeine_sensitive","allergen_declared");
        if(request.explicitDemand().avoidTags()!=null&&!allowed.containsAll(request.explicitDemand().avoidTags()))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_AVOID_TAG","禁选标签不在允许词表中");
    }

    private RunView view(String id, ActorPrincipal actor) {
        UUID runId = parseUuid(id, "runId");
        return jdbc.sql("""
                SELECT id::text, conversation_id::text, status, phase, created_at, deadline_at, result, error_code, trace_id
                FROM ai_run WHERE id=:id::uuid AND tenant_id=:tenant::uuid AND actor_id=:actor::uuid
                """).param("id", runId).param("tenant", actor.tenantId()).param("actor", actor.actorId())
                .query((rs, n) -> {
                    String errorCode = rs.getString("error_code");
                    JsonNode result = rs.getString("result") == null ? null : readTree(rs.getString("result"));
                    if(result!=null && result.path("citations").isArray()) {
                        for(JsonNode citation:result.path("citations")) {
                            int valid=jdbc.sql("SELECT count(*) FROM document d JOIN document_version v ON v.id=d.active_version_id JOIN knowledge_scope s ON s.id=d.scope_id WHERE d.id=:d::uuid AND v.version_no=:v AND v.status='PUBLISHED' AND d.withdrawn_at IS NULL AND d.visibility='CUSTOMER_PUBLIC' AND (s.kind='PUBLIC' OR s.owner_tenant_id=:t::uuid)")
                                    .param("d",citation.path("documentId").asText()).param("v",citation.path("version").asInt()).param("t",actor.tenantId()).query(Integer.class).single();
                            if(valid==0) {
                                var safe=json.createObjectNode();safe.put("schemaVersion","assistant-answer.v1");safe.put("kind","HANDOFF");safe.put("summary","该回答引用的资料已更新或撤回，请重新查询或联系店员。");safe.put("degraded",true);safe.putArray("items");safe.putArray("citations");safe.putArray("actions");safe.putArray("missingFields");result=safe;break;
                            }
                        }
                    }
                    return new RunView(rs.getString("id"), rs.getString("conversation_id"), rs.getString("status"), rs.getString("phase"),
                            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("deadline_at").toInstant(),
                            isTerminal(rs.getString("status")) ? null : 1000, result,
                            errorCode == null ? null : new RunView.ErrorView(errorCode, errorMessage(errorCode), false), rs.getString("trace_id"));
                }).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "任务不存在或不可见"));
    }

    private boolean isTerminal(String status) { return !status.equals("QUEUED") && !status.equals("RUNNING"); }
    private String errorMessage(String code) { return switch (code) {
        case "RUN_DEADLINE_EXCEEDED" -> "任务超过处理时限，请重试或联系店员";
        case "MODEL_OUTPUT_INVALID" -> "AI 返回内容未通过业务校验";
        default -> "任务未能完成，请联系店员";
    }; }
    private String write(Object value) { try { return json.writeValueAsString(value); } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); } }
    private JsonNode readTree(String value) { try { return json.readTree(value); } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); } }
    private String sha256(String value) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); } catch (Exception ex) { throw new IllegalStateException(ex); } }
    private UUID parseUuid(String value, String field) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ex) { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", field + " 必须是 UUID"); }
    }
    public record CreatedRun(RunView view, boolean replay) {}
}
