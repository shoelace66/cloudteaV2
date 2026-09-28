package com.cloudtea.merchantworkflow;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

@Component
public class WorkflowRepository {
    public static final UUID CREATE_RESOURCE=new UUID(0,0);
    public static final String SCOPE="tenant_id=:t::uuid AND store_id=:s::uuid";
    public final JdbcClient jdbc;
    public final ObjectMapper json;
    public final TransactionTemplate tx;
    public WorkflowRepository(JdbcClient jdbc,ObjectMapper json,PlatformTransactionManager manager) {
        this.jdbc=jdbc;this.json=json;this.tx=new TransactionTemplate(manager);
    }
    public JdbcClient.StatementSpec scoped(String sql,ActorPrincipal a) {
        return jdbc.sql(sql).param("t",a.tenantId()).param("s",a.storeId());
    }
    public Map<String,Object> run(ActorPrincipal a,UUID id,boolean lock) {
        return scoped("SELECT * FROM merchant_workflow_run WHERE id=:id AND "+SCOPE+(lock?" FOR UPDATE":""),a)
                .param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("WORKFLOW_NOT_FOUND","流程不存在"));
    }
    public ActorPrincipal currentActor(String actor,String tenant,String store) {
        var roles=jdbc.sql("""
            SELECT m.role FROM staff_membership m JOIN platform_user u ON u.id=m.user_id AND u.status='ACTIVE'
            JOIN tenant t ON t.id=m.tenant_id AND t.status='ACTIVE'
            JOIN store s ON s.id=m.store_id AND s.tenant_id=m.tenant_id AND s.status='ACTIVE'
            WHERE m.tenant_id=:t::uuid AND m.store_id=:s::uuid AND m.user_id=:a::uuid AND m.status='ACTIVE'
            """).param("a",actor).param("t",tenant).param("s",store).query(String.class).list();
        if(roles.isEmpty())throw new ApiException(HttpStatus.FORBIDDEN,"ACTOR_NO_LONGER_AUTHORIZED","员工权限已失效，请店主接手处理");
        return new ActorPrincipal(actor,tenant,store,Set.copyOf(roles));
    }
    public record CommandResult(int status,Map<String,Object> body,boolean replay) {}
    public CommandResult command(ActorPrincipal a,String operation,UUID resource,String key,Object request,int status,Supplier<Map<String,Object>> task) {
        if(key==null||key.isBlank()||key.length()>80)throw invalid("幂等键必须为1至80字符");
        String fingerprint=hash(request);
        return tx.execute(txStatus->{
            String lock=a.tenantId()+":"+a.storeId()+":"+a.actorId()+":"+operation+":"+resource+":"+key;
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))").param("key",lock).query().singleRow();
            var existing=scoped("SELECT request_hash,response_status,response_body FROM merchant_workflow_command WHERE "+SCOPE+" AND actor_id=:a::uuid AND operation=:o AND resource_id=:r AND idempotency_key=:k",a)
                    .param("a",a.actorId()).param("o",operation).param("r",resource).param("k",key).query().listOfRows();
            if(!existing.isEmpty()) {
                var row=existing.getFirst();
                if(!fingerprint.equals(row.get("request_hash")))throw conflict("IDEMPOTENCY_CONFLICT","相同幂等键对应了不同请求");
                return new CommandResult(((Number)row.get("response_status")).intValue(),map(row.get("response_body")),true);
            }
            Map<String,Object> result=task.get();
            scoped("INSERT INTO merchant_workflow_command(id,tenant_id,store_id,actor_id,operation,resource_id,idempotency_key,request_hash,response_status,response_body) VALUES(:id,:t::uuid,:s::uuid,:a::uuid,:o,:r,:k,:h,:status,CAST(:body AS jsonb))",a)
                    .param("id",UUID.randomUUID()).param("a",a.actorId()).param("o",operation).param("r",resource).param("k",key)
                    .param("h",fingerprint).param("status",status).param("body",write(result)).update();
            return new CommandResult(status,result,false);
        });
    }
    public void audit(ActorPrincipal a,String action,String type,UUID resource,Object detail) {
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES(:t::uuid,:a::uuid,:action,:type,:resource,CAST(:detail AS jsonb))")
                .param("t",a.tenantId()).param("a",a.actorId()).param("action",action).param("type",type)
                .param("resource",resource.toString()).param("detail",write(detail)).update();
    }
    public JsonNode read(Object value) {
        if(value==null)return json.createObjectNode();
        if(value instanceof JsonNode node)return node;
        try{return json.readTree(value.toString());}catch(Exception ex){throw new IllegalStateException("Invalid persisted workflow JSON",ex);}
    }
    @SuppressWarnings("unchecked") public Map<String,Object> map(Object value) {return json.convertValue(read(value),Map.class);}
    public ObjectNode object(Object value) {return (ObjectNode)read(value).deepCopy();}
    public String write(Object value) {try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    public String hash(Object value) {return sha(write(canonical(json.valueToTree(value))).getBytes(StandardCharsets.UTF_8));}
    private JsonNode canonical(JsonNode node) {
        if(node.isObject()) {ObjectNode out=json.createObjectNode();var keys=new TreeSet<String>();node.fieldNames().forEachRemaining(keys::add);keys.forEach(k->out.set(k,canonical(node.get(k))));return out;}
        if(node.isArray()) {ArrayNode out=json.createArrayNode();node.forEach(v->out.add(canonical(v)));return out;}
        if(node.isFloatingPointNumber())return DecimalNode.valueOf(node.decimalValue().stripTrailingZeros());
        return node;
    }
    public static String sha(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception ex){throw new IllegalStateException(ex);}}
    public static UUID id(Map<String,Object> row,String field){Object v=row.get(field);return v==null?null:UUID.fromString(v.toString());}
    public static long number(Map<String,Object> row,String field){return ((Number)row.get(field)).longValue();}
    public static String instant(Object value){if(value==null)return null;if(value instanceof Timestamp t)return t.toInstant().toString();if(value instanceof Instant i)return i.toString();if(value instanceof java.time.OffsetDateTime d)return d.toInstant().toString();return value.toString();}
    public static ApiException invalid(String message){return new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",message);}
    public static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
    public static ApiException missing(String code,String message){return new ApiException(HttpStatus.NOT_FOUND,code,message);}
}
