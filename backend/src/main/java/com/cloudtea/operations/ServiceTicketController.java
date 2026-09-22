package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@RestController
@RequestMapping("/api/v1/service-tickets")
public class ServiceTicketController {
    private final JdbcClient jdbc;
    private final ActorContext actors;

    public ServiceTicketController(JdbcClient jdbc, ActorContext actors) {
        this.jdbc = jdbc;
        this.actors = actors;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> create(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 80) String idempotencyKey,
                               @Valid @RequestBody CreateTicket request) {
        ActorPrincipal actor = actors.require();
        UUID runId = parseRunId(request.sourceRunId());
        String requestHash = sha256(request.subject() + "\u0000" + request.description() + "\u0000" + (runId == null ? "" : runId));
        jdbc.sql("SELECT 1 AS locked FROM (SELECT pg_advisory_xact_lock(hashtext(:key))) lock")
                .param("key", actor.tenantId() + ":" + actor.actorId() + ":ticket:" + idempotencyKey)
                .query(Integer.class).single();
        var existing = jdbc.sql("""
                SELECT id::text, status, request_hash FROM service_ticket
                WHERE tenant_id=:tenant::uuid AND customer_id=:actor::uuid AND idempotency_key=:key
                """).param("tenant", actor.tenantId()).param("actor", actor.actorId()).param("key", idempotencyKey)
                .query().listOfRows().stream().findFirst();
        if (existing.isPresent()) {
            if (!requestHash.equals(existing.get().get("request_hash"))) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同幂等键对应了不同工单请求");
            }
            return Map.of("id", existing.get().get("id"), "status", existing.get().get("status"));
        }

        if (runId != null) {
            boolean owned = jdbc.sql("SELECT count(*) FROM ai_run WHERE id=:run AND tenant_id=:tenant::uuid AND actor_id=:actor::uuid")
                    .param("run", runId).param("tenant", actor.tenantId()).param("actor", actor.actorId())
                    .query(Integer.class).single() == 1;
            if (!owned) throw new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "关联任务不存在或不可见");
        }

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO service_ticket(id,tenant_id,store_id,customer_id,subject,description,status,idempotency_key,source_run_id,request_hash)
                VALUES (:id,:tenant::uuid,:store::uuid,:actor::uuid,:subject,:description,'OPEN',:key,:run,:hash)
                """).param("id", id).param("tenant", actor.tenantId()).param("store", actor.storeId())
                .param("actor", actor.actorId()).param("subject", request.subject()).param("description", request.description())
                .param("key", idempotencyKey).param("run", runId).param("hash", requestHash).update();
        jdbc.sql("""
                INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail)
                VALUES (:tenant::uuid,:actor::uuid,'SERVICE_TICKET_CREATED','service_ticket',:id,CAST(:detail AS jsonb))
                """).param("tenant", actor.tenantId()).param("actor", actor.actorId()).param("id", id.toString())
                .param("detail", "{\"status\":\"OPEN\"}").update();
        return Map.of("id", id.toString(), "status", "OPEN");
    }

    @GetMapping("/merchant")
    java.util.List<Map<String,Object>> merchantList(){
        ActorPrincipal actor=actors.requireMerchant();
        return jdbc.sql("""
                SELECT t.id::text,t.subject,t.description,t.status,t.resolution_note,t.created_at,t.updated_at,
                       u.display_name customer_name,a.display_name assigned_name
                FROM service_ticket t JOIN platform_user u ON u.id=t.customer_id
                LEFT JOIN platform_user a ON a.id=t.assigned_to
                WHERE t.tenant_id=:tenant::uuid AND t.store_id=:store::uuid ORDER BY t.created_at DESC LIMIT 100
                """).param("tenant",actor.tenantId()).param("store",actor.storeId()).query().listOfRows();
    }

    @PatchMapping("/{id}")
    @Transactional
    Map<String,Object> update(@PathVariable UUID id,@Valid @RequestBody UpdateTicket request){
        ActorPrincipal actor=actors.requireMerchant();
        int changed=jdbc.sql("""
                UPDATE service_ticket SET status=:status,assigned_to=:actor::uuid,resolution_note=:note,updated_at=now()
                WHERE id=:id AND tenant_id=:tenant::uuid AND store_id=:store::uuid
                  AND NOT(status IN ('RESOLVED','CLOSED') AND :status IN ('OPEN','IN_PROGRESS'))
                """).param("status",request.status()).param("actor",actor.actorId()).param("note",request.resolutionNote())
                .param("id",id).param("tenant",actor.tenantId()).param("store",actor.storeId()).update();
        if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"TICKET_STATE_CONFLICT","工单不存在或不能回退到处理中状态");
        return Map.of("id",id.toString(),"status",request.status());
    }

    private UUID parseRunId(String value) {
        if (value == null) return null;
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", "sourceRunId 必须是 UUID");
        }
    }

    private String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    public record CreateTicket(
            @NotBlank @Size(max = 160) String subject,
            @NotBlank @Size(max = 2000) String description,
            @Pattern(regexp = "[0-9a-fA-F-]{36}") String sourceRunId) {}
    public record UpdateTicket(@Pattern(regexp="OPEN|IN_PROGRESS|RESOLVED|CLOSED") String status,
                               @Size(max=2000) String resolutionNote){}
}
