package com.cloudtea.customeragent;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
public class AgentRepository {
    final JdbcClient jdbc;
    final ObjectMapper json;
    static final Set<String> ACTIVE=Set.of("QUEUED","RUNNING","WAITING_CONFIRMATION");
    public AgentRepository(JdbcClient jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public JdbcClient jdbc(){return jdbc;}
    public ObjectMapper json(){return json;}
    JdbcClient.StatementSpec scoped(String sql,ActorPrincipal a){return jdbc.sql(sql).param("tenant",a.tenantId()).param("store",a.storeId()).param("customer",a.actorId());}
    static final String SCOPE="tenant_id=:tenant::uuid AND store_id=:store::uuid AND customer_id=:customer::uuid";
    Map<String,Object> conversation(ActorPrincipal a,UUID id,boolean lock){
        return scoped("SELECT * FROM conversation WHERE id=:id AND tenant_id=:tenant::uuid AND store_id=:store::uuid AND owner_id=:customer::uuid AND scene='CUSTOMER_AGENT' AND closed_at IS NULL"+(lock?" FOR UPDATE":""),a)
                .param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("会话不存在或已删除"));
    }
    Map<String,Object> run(ActorPrincipal a,UUID id,boolean lock){
        if(lock){var snapshot=run(a,id,false);conversation(a,id(snapshot,"conversation_id"),true);}
        return scoped("SELECT * FROM customer_agent_run WHERE id=:id AND "+SCOPE+(lock?" FOR UPDATE":""),a).param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("任务不存在"));
    }
    void checkLive(ActorPrincipal a){
        boolean live=scoped("SELECT count(*) FROM platform_user u CROSS JOIN tenant t JOIN store s ON s.tenant_id=t.id WHERE u.id=:customer::uuid AND t.id=:tenant::uuid AND s.id=:store::uuid AND u.status='ACTIVE' AND t.status='ACTIVE' AND s.status='ACTIVE'",a).query(Integer.class).single()==1;
        if(!a.hasRole("CUSTOMER") || !live)throw new ApiException(HttpStatus.FORBIDDEN,"CUSTOMER_UNAVAILABLE","顾客或门店当前不可用");
    }
    List<Map<String,Object>> history(ActorPrincipal a,UUID conversation,int limit){
        return scoped("""
            SELECT m.id::text,m.role,m.content->>'text' text,m.created_at AS "createdAt",m.customer_agent_run_id::text AS "agentRunId" FROM conversation_message m
            JOIN conversation c ON c.id=m.conversation_id AND c.tenant_id=m.tenant_id
            WHERE c.id=:id AND c.tenant_id=:tenant::uuid AND c.store_id=:store::uuid AND c.owner_id=:customer::uuid
              AND c.closed_at IS NULL AND m.visibility='USER' AND m.role IN ('USER','ASSISTANT')
              AND m.content->>'text' IS NOT NULL ORDER BY m.seq DESC LIMIT :limit
            """,a).param("id",conversation).param("limit",limit).query().listOfRows().reversed();
    }
    UUID message(ActorPrincipal a,UUID conversation,String role,String text){
        return message(a,conversation,role,text,null);
    }
    UUID message(ActorPrincipal a,UUID conversation,String role,String text,UUID run){
        conversation(a,conversation,true);UUID id=UUID.randomUUID();
        scoped("""
            INSERT INTO conversation_message(id,tenant_id,conversation_id,seq,role,content,visibility,customer_agent_run_id)
            SELECT :id,:tenant::uuid,:conversation,coalesce(max(seq),0)+1,:role,CAST(:content AS jsonb),'USER',:run
            FROM conversation_message WHERE conversation_id=:conversation
            """,a).param("id",id).param("conversation",conversation).param("role",role).param("run",run).param("content",write(Map.of("text",text))).update();
        jdbc.sql("UPDATE conversation SET updated_at=now(),revision=revision+1 WHERE id=:id").param("id",conversation).update();return id;
    }
    List<Map<String,Object>> actions(ActorPrincipal a,UUID conversation,UUID run){
        // Bound history without hiding current confirmation cards behind older settled actions.
        return scoped("SELECT * FROM (SELECT * FROM customer_agent_action WHERE "+SCOPE+(run!=null?" AND run_id=:id":" AND conversation_id=:id")
                +" ORDER BY (status='PENDING') DESC,created_at DESC,id DESC LIMIT 50) recent ORDER BY created_at,id",a)
                .param("id",run!=null?run:conversation).query().listOfRows().stream().map(this::actionView).toList();
    }
    Map<String,Object> actionView(Map<String,Object> row){
        return Map.of("id",row.get("id").toString(),"type",row.get("type"),"status",row.get("status"),"payload",read(row.get("payload")),"result",read(row.get("result")),"expiresAt",instant(row.get("expires_at")).toString());
    }
    Map<String,Object> propose(ActorPrincipal a,UUID conversation,UUID run,String callId,String type,Object payload){
        UUID id=UUID.randomUUID();
        scoped("""
            INSERT INTO customer_agent_action(id,tenant_id,store_id,customer_id,conversation_id,run_id,provider_call_id,type,payload)
            VALUES(:id,:tenant::uuid,:store::uuid,:customer::uuid,:conversation,:run,:call,:type,CAST(:payload AS jsonb))
            ON CONFLICT(run_id,provider_call_id) DO NOTHING
            """,a).param("id",id).param("conversation",conversation).param("run",run).param("call",callId).param("type",type).param("payload",write(payload)).update();
        return actionView(scoped("SELECT * FROM customer_agent_action WHERE "+SCOPE+" AND "+(run==null?"id=:id":"run_id=:run AND provider_call_id=:call"),a)
                .param("id",id).param("run",run).param("call",callId).query().singleRow());
    }
    @Transactional
    public Optional<Map<String,Object>> claim(){
        jdbc.sql("UPDATE customer_agent_run SET status='QUEUED',lease_until=null WHERE status='RUNNING' AND lease_until<now()").update();
        return jdbc.sql("""
            UPDATE customer_agent_run SET status='RUNNING',phase='THINKING',fence=fence+1,lease_until=now()+interval '120 seconds',revision=revision+1,updated_at=now()
            WHERE id=(SELECT id FROM customer_agent_run WHERE status='QUEUED' ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING *
            """).query().listOfRows().stream().findFirst();
    }
    @Transactional public Optional<Map<String,Object>> claimSpecific(UUID id){
        return jdbc.sql("UPDATE customer_agent_run SET status='RUNNING',phase='THINKING',fence=fence+1,lease_until=now()+interval '120 seconds',revision=revision+1 WHERE id=:id AND status='QUEUED' RETURNING *")
                .param("id",id).query().listOfRows().stream().findFirst();
    }
    boolean fenced(Map<String,Object> row,long fence){return "RUNNING".equals(row.get("status")) && ((Number)row.get("fence")).longValue()==fence;}
    ActorPrincipal actor(Map<String,Object> row){return new ActorPrincipal(row.get("customer_id").toString(),row.get("tenant_id").toString(),row.get("store_id").toString(),Set.of("CUSTOMER"));}
    void audit(ActorPrincipal a,String action,String type,UUID id){
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id) VALUES(:t::uuid,:a::uuid,:action,:type,:id)")
                .param("t",a.tenantId()).param("a",a.actorId()).param("action",action).param("type",type).param("id",id.toString()).update();
    }
    String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    JsonNode read(Object value){try{return json.readTree(value.toString());}catch(Exception e){throw new IllegalStateException(e);}}
    List<Map<String,Object>> transcript(Object value){return json.convertValue(read(value),new TypeReference<>(){});}
    static UUID id(Map<String,Object> r,String key){return UUID.fromString(r.get(key).toString());}
    static Instant instant(Object value){return value instanceof Timestamp t?t.toInstant():value instanceof java.time.OffsetDateTime t?t.toInstant():Instant.parse(value.toString());}
    static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    static ApiException missing(String text){return new ApiException(HttpStatus.NOT_FOUND,"AGENT_RESOURCE_NOT_FOUND",text);}
    static ApiException conflict(String code,String text){return new ApiException(HttpStatus.CONFLICT,code,text);}
}
