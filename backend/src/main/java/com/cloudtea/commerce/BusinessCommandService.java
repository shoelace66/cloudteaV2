package com.cloudtea.commerce;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Supplier;

/** Only non-credential business responses belong in this durable replay journal. */
@Service
public class BusinessCommandService {
    private final JdbcClient jdbc;private final ObjectMapper json;
    public BusinessCommandService(JdbcClient jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Transactional(propagation=Propagation.MANDATORY)
    public Map<String,Object> execute(ActorPrincipal a,String operation,String resource,String key,Object request,Supplier<Map<String,Object>> command){
        if(key==null||key.isBlank()||key.length()>100)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","请提供有效的幂等键");
        String hash=hash(write(canonical(json.valueToTree(request))));
        String lock=write(List.of(a.tenantId(),a.storeId(),a.actorId(),operation,resource,key));
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:lock,0))) locked").param("lock",lock).query(Integer.class).single();
        var rows=jdbc.sql("SELECT request_hash,response::text FROM business_command WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND actor_id=:a::uuid AND operation=:op AND resource_id=:r AND idempotency_key=:key")
                .param("t",a.tenantId()).param("s",a.storeId()).param("a",a.actorId()).param("op",operation).param("r",resource).param("key",key).query().listOfRows();
        if(!rows.isEmpty()){
            if(!hash.equals(rows.getFirst().get("request_hash")))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_KEY_REUSED","同一幂等键不能用于不同请求");
            try{return json.readValue(rows.getFirst().get("response").toString(),new TypeReference<Map<String,Object>>(){});}catch(Exception e){throw new IllegalStateException(e);}
        }
        Map<String,Object> response=command.get();
        jdbc.sql("INSERT INTO business_command(tenant_id,store_id,actor_id,operation,resource_id,idempotency_key,request_hash,response) VALUES (:t::uuid,:s::uuid,:a::uuid,:op,:r,:key,:hash,CAST(:response AS jsonb))")
                .param("t",a.tenantId()).param("s",a.storeId()).param("a",a.actorId()).param("op",operation).param("r",resource).param("key",key).param("hash",hash).param("response",write(response)).update();
        return response;
    }
    private Object canonical(JsonNode node){
        if(node.isObject()){Map<String,Object> sorted=new TreeMap<>();node.fields().forEachRemaining(e->sorted.put(e.getKey(),canonical(e.getValue())));return sorted;}
        if(node.isArray()){List<Object> items=new ArrayList<>();node.forEach(item->items.add(canonical(item)));return items;}
        return node;
    }
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    private String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
