package com.cloudtea.shared.safety;

import com.cloudtea.identity.ActorPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class ContentSafetyService {
    private static final Map<String,String> RULES=Map.of(
            "治愈","未经证实的医疗功效声明","治疗","未经证实的医疗功效声明","降血压","未经证实的健康功效声明",
            "绝对正品","无法由系统证明的鉴真结论","假一赔十","需要人工核对的承诺性营销用语");
    private final JdbcClient jdbc;private final ObjectMapper json;
    public ContentSafetyService(JdbcClient jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public Review review(ActorPrincipal actor,String resourceType,UUID resourceId,String text){List<String> reasons=RULES.entrySet().stream().filter(e->text!=null&&text.contains(e.getKey())).map(Map.Entry::getValue).distinct().toList();String decision=reasons.isEmpty()?"APPROVED":"REVIEW_REQUIRED";boolean admin=actor.hasRole("ADMIN");jdbc.sql("INSERT INTO content_moderation(id,tenant_id,actor_id,resource_type,resource_id,decision,reasons,policy_version) VALUES (:id,:t::uuid,:a::uuid,:type,:resource,:decision,CAST(:reasons AS jsonb),'local-content-v1')").param("id",UUID.randomUUID()).param("t",admin?null:actor.tenantId()).param("a",admin?null:actor.actorId()).param("type",resourceType).param("resource",resourceId).param("decision",decision).param("reasons",write(reasons)).update();return new Review(decision,reasons);}
    private String write(Object v){try{return json.writeValueAsString(v);}catch(Exception e){throw new IllegalStateException(e);}}
    public record Review(String decision,List<String> reasons){public boolean publicAllowed(){return decision.equals("APPROVED");}}
}
