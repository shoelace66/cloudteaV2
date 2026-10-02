package com.cloudtea.customer;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.cloudtea.shared.safety.ContentSafetyService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/me")
public class CustomerController {
    private final JdbcClient jdbc;private final ActorContext actors;private final ObjectMapper json;private final ContentSafetyService safety;
    public CustomerController(JdbcClient jdbc,ActorContext actors,ObjectMapper json,ContentSafetyService safety){this.jdbc=jdbc;this.actors=actors;this.json=json;this.safety=safety;}

    @GetMapping("/cabinet")
    List<Map<String,Object>> cabinet(){ActorPrincipal a=actors.requireCustomer();return jdbc.sql("""
        SELECT o.id::text,o.sku_id::text,o.product_id::text,o.display_name,o.remaining_grams,o.acquired_at,o.status,o.revision,p.name product_name,p.tea_type,p.description,
               bp.id::text plan_id,bp.version plan_version,bp.vessel,bp.water_ml,bp.tea_grams,bp.water_temp_c,bp.steep_seconds,bp.steps::text
        FROM owned_tea o JOIN product p ON p.id=o.product_id AND p.tenant_id=o.tenant_id
        LEFT JOIN LATERAL(SELECT * FROM brew_plan x WHERE x.owned_tea_id=o.id AND x.status='ACTIVE' ORDER BY version DESC LIMIT 1)bp ON true
        WHERE o.tenant_id=:t::uuid AND o.customer_id=:c::uuid ORDER BY o.acquired_at DESC
        """).param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows();}

    @PostMapping("/cabinet/{id}/brew-plan")
    @Transactional
    Map<String,Object> brewPlan(@PathVariable UUID id,@Valid @RequestBody BrewPlanRequest request){
        ActorPrincipal a=actors.requireCustomer();requireActiveTea(id,a);var tea=jdbc.sql("""
            SELECT o.product_id::text,p.tea_type,v.reviewed_facts::text,v.id::text version_id,d.id::text document_id
            FROM owned_tea o JOIN product p ON p.id=o.product_id AND p.tenant_id=o.tenant_id
            LEFT JOIN document d ON d.product_id=p.id AND d.withdrawn_at IS NULL AND d.visibility='CUSTOMER_PUBLIC'
              AND EXISTS(SELECT 1 FROM knowledge_scope ks WHERE ks.id=d.scope_id AND (ks.kind='PUBLIC' OR ks.owner_tenant_id=o.tenant_id))
            LEFT JOIN document_version v ON v.id=d.active_version_id AND v.status='PUBLISHED'
            WHERE o.id=:id AND o.tenant_id=:t::uuid AND o.customer_id=:c::uuid AND o.status='ACTIVE' LIMIT 1
            """).param("id",id).param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows().stream().findFirst()
            .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"OWNED_TEA_NOT_FOUND","茶品不存在或不属于当前用户"));
        JsonNode facts=tea.get("reviewed_facts")==null?json.createObjectNode():read((String)tea.get("reviewed_facts"));
        int temp=request.waterTempC()!=null?request.waterTempC():facts.path("brew.temp_c").asInt(defaultTemp((String)tea.get("tea_type")));
        int seconds=request.steepSeconds()!=null?request.steepSeconds():facts.path("brew.seconds").asInt(20);
        double grams=request.teaGrams()!=null?request.teaGrams():facts.path("brew.tea_grams").asDouble(5);
        int water=request.waterMl()!=null?request.waterMl():facts.path("brew.water_ml").asInt(110);
        String vessel=request.vessel()==null||request.vessel().isBlank()?"盖碗":request.vessel();
        jdbc.sql("UPDATE brew_plan SET status='SUPERSEDED' WHERE owned_tea_id=:id AND status='ACTIVE'").param("id",id).update();
        int version=jdbc.sql("SELECT coalesce(max(version),0)+1 FROM brew_plan WHERE owned_tea_id=:id").param("id",id).query(Integer.class).single();UUID plan=UUID.randomUUID();
        List<Map<String,Object>> steps=List.of(Map.of("round",1,"seconds",seconds,"instruction","注水后计时，出汤尽量利落"),Map.of("round",2,"seconds",seconds+5,"instruction","根据上一泡口感微调 5 秒"),Map.of("round",3,"seconds",seconds+10,"instruction","香气转淡后逐泡延长"));
        List<Map<String,Object>> evidence=tea.get("version_id")==null?List.of():List.of(Map.of("documentId",tea.get("document_id"),"versionId",tea.get("version_id")));
        jdbc.sql("INSERT INTO brew_plan(id,tenant_id,owned_tea_id,version,vessel,water_ml,tea_grams,water_temp_c,steep_seconds,steps,evidence,status) VALUES (:id,:t::uuid,:tea,:v,:vessel,:water,:grams,:temp,:seconds,CAST(:steps AS jsonb),CAST(:evidence AS jsonb),'ACTIVE')")
                .param("id",plan).param("t",a.tenantId()).param("tea",id).param("v",version).param("vessel",vessel).param("water",water).param("grams",grams).param("temp",temp).param("seconds",seconds).param("steps",write(steps)).param("evidence",write(evidence)).update();
        return Map.of("planId",plan.toString(),"version",version,"vessel",vessel,"waterMl",water,"teaGrams",grams,"waterTempC",temp,"steepSeconds",seconds,"steps",steps,"evidence",evidence,"notice",evidence.isEmpty()?"缺少已审核资料，当前为通用起点，请按口感调整":"依据门店已审核资料生成");
    }

    @PostMapping("/brew-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String,Object> start(@Valid @RequestBody SessionRequest r){ActorPrincipal a=actors.requireCustomer();UUID tea=parse(r.ownedTeaId(),"ownedTeaId"),plan=parse(r.planId(),"planId");requireActiveTea(tea,a);boolean allowed=jdbc.sql("SELECT count(*) FROM brew_plan p JOIN owned_tea o ON o.id=p.owned_tea_id AND o.tenant_id=p.tenant_id WHERE p.id=:p AND o.id=:o AND o.customer_id=:c::uuid AND o.tenant_id=:t::uuid AND p.status='ACTIVE'").param("p",plan).param("o",tea).param("c",a.actorId()).param("t",a.tenantId()).query(Integer.class).single()==1;if(!allowed)throw new ApiException(HttpStatus.NOT_FOUND,"BREW_PLAN_NOT_FOUND","冲泡方案不存在或不可见");UUID id=UUID.randomUUID();Instant started=Instant.now();jdbc.sql("INSERT INTO brew_session(id,tenant_id,customer_id,owned_tea_id,plan_id,started_at,status) VALUES (:id,:t::uuid,:c::uuid,:o,:p,:started,'RUNNING')").param("id",id).param("t",a.tenantId()).param("c",a.actorId()).param("o",tea).param("p",plan).param("started",java.sql.Timestamp.from(started)).update();return Map.of("sessionId",id.toString(),"startedAt",started,"status","RUNNING");}

    private void requireActiveTea(UUID id,ActorPrincipal actor){
        if(jdbc.sql("SELECT id FROM owned_tea WHERE id=:id AND tenant_id=:t::uuid AND customer_id=:c::uuid AND status='ACTIVE' FOR UPDATE")
                .param("id",id).param("t",actor.tenantId()).param("c",actor.actorId()).query(UUID.class).optional().isEmpty())
            throw new ApiException(HttpStatus.NOT_FOUND,"OWNED_TEA_NOT_FOUND","茶品不存在、已归档或不属于当前用户");
    }

    @PostMapping("/brew-sessions/{id}/complete")
    @Transactional
    Map<String,Object> complete(@PathVariable UUID id){ActorPrincipal a=actors.requireCustomer();int n=jdbc.sql("UPDATE brew_session SET status='COMPLETED',ended_at=now() WHERE id=:id AND tenant_id=:t::uuid AND customer_id=:c::uuid AND status='RUNNING'").param("id",id).param("t",a.tenantId()).param("c",a.actorId()).update();if(n!=1)throw new ApiException(HttpStatus.CONFLICT,"SESSION_NOT_RUNNING","冲泡计时不存在或已结束");return Map.of("sessionId",id.toString(),"status","COMPLETED");}

    @PostMapping("/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String,Object> feedback(@Valid @RequestBody FeedbackRequest r){ActorPrincipal a=actors.requireCustomer();UUID tea=parse(r.ownedTeaId(),"ownedTeaId");boolean owned=jdbc.sql("SELECT count(*) FROM owned_tea WHERE id=:id AND tenant_id=:t::uuid AND customer_id=:c::uuid").param("id",tea).param("t",a.tenantId()).param("c",a.actorId()).query(Integer.class).single()==1;if(!owned)throw new ApiException(HttpStatus.NOT_FOUND,"OWNED_TEA_NOT_FOUND","茶品不存在或不属于当前用户");UUID id=UUID.randomUUID();var review=safety.review(a,"feedback",id,r.comment());jdbc.sql("INSERT INTO feedback(id,tenant_id,customer_id,owned_tea_id,brew_session_id,rating,taste_tags,comment,preference_consent,moderation_status) VALUES (:id,:t::uuid,:c::uuid,:tea,:session,:rating,string_to_array(:tags,','),:comment,:consent,:moderation)").param("id",id).param("t",a.tenantId()).param("c",a.actorId()).param("tea",tea).param("session",parseOptional(r.brewSessionId())).param("rating",r.rating()).param("tags",String.join(",",r.tasteTags()==null?List.of():r.tasteTags())).param("comment",r.comment()==null?"":r.comment()).param("consent",r.preferenceConsent()).param("moderation",review.publicAllowed()?"APPROVED":"PENDING").update();if(r.preferenceConsent()&&r.tasteTags()!=null&&!r.tasteTags().isEmpty())upsertPreference(a,"taste.feedback",r.tasteTags(),"FEEDBACK",id,true);return Map.of("feedbackId",id.toString(),"preferenceSaved",r.preferenceConsent(),"moderationStatus",review.publicAllowed()?"APPROVED":"PENDING");}

    @GetMapping("/preferences")
    List<Map<String,Object>> preferences(){ActorPrincipal a=actors.requireCustomer();return jdbc.sql("SELECT id::text,preference_key,preference_value::text,source_type,confirmed,active,revision,updated_at FROM customer_preference WHERE tenant_id=:t::uuid AND customer_id=:c::uuid ORDER BY updated_at DESC").param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows();}

    @PutMapping("/preferences/{key}")
    @Transactional
    Map<String,Object> preference(@PathVariable @Pattern(regexp="[a-z0-9_.-]{1,80}")String key,@Valid @RequestBody PreferenceRequest r){ActorPrincipal a=actors.requireCustomer();upsertPreference(a,key,r.value(),"USER_CONFIRMED",null,true);return Map.of("key",key,"active",true,"confirmed",true);}

    @DeleteMapping("/preferences/{key}")
    @Transactional
    Map<String,Object> deletePreference(@PathVariable String key){ActorPrincipal a=actors.requireCustomer();jdbc.sql("UPDATE customer_preference SET active=false,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND preference_key=:key").param("t",a.tenantId()).param("c",a.actorId()).param("key",key).update();return Map.of("key",key,"active",false);}

    @GetMapping("/bookings")
    List<Map<String,Object>> bookings(){ActorPrincipal a=actors.requireCustomer();return jdbc.sql("SELECT b.id::text,b.status,b.party_size,b.created_at,b.updated_at,s.starts_at,s.ends_at,st.name store_name,st.address FROM booking b JOIN booking_slot s ON s.id=b.slot_id AND s.tenant_id=b.tenant_id JOIN store st ON st.id=b.store_id AND st.tenant_id=b.tenant_id WHERE b.tenant_id=:t::uuid AND b.customer_id=:c::uuid ORDER BY s.starts_at DESC").param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows();}

    @GetMapping("/tickets")
    List<Map<String,Object>> tickets(){ActorPrincipal a=actors.requireCustomer();return jdbc.sql("SELECT id::text,subject,description,status,resolution_note,created_at,updated_at FROM service_ticket WHERE tenant_id=:t::uuid AND customer_id=:c::uuid ORDER BY created_at DESC").param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows();}

    @GetMapping("/membership")
    Map<String,Object> membership(){ActorPrincipal a=actors.requireCustomer();return jdbc.sql("SELECT level,points_balance,points_balance AS \"pointsBalance\",points_adjustment_debt AS \"adjustmentDebt\",'NET_PAID_V1' AS \"ruleVersion\",status,joined_at FROM membership WHERE tenant_id=:t::uuid AND customer_id=:c::uuid").param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows().stream().findFirst().orElse(Map.of("level","TEA_FRIEND","points_balance",0,"pointsBalance",0,"adjustmentDebt",0,"ruleVersion","NET_PAID_V1","status","NOT_JOINED"));}

    @GetMapping("/points-ledger")
    List<Map<String,Object>> pointsLedger(@RequestParam(required=false)UUID cursor){
        var a=actors.requireCustomer();
        return jdbc.sql("SELECT id::text,points,reason,balance_after,debt_change,order_id::text,created_at FROM points_ledger WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND (:cursor::uuid IS NULL OR (created_at,id)<(SELECT created_at,id FROM points_ledger WHERE id=:cursor::uuid AND tenant_id=:t::uuid AND customer_id=:c::uuid)) ORDER BY created_at DESC,id DESC LIMIT 50")
                .param("t",a.tenantId()).param("c",a.actorId()).param("cursor",cursor).query().listOfRows();
    }

    private void upsertPreference(ActorPrincipal a,String key,Object value,String source,UUID sourceId,boolean confirmed){jdbc.sql("""
        INSERT INTO customer_preference(id,tenant_id,customer_id,source_store_id,preference_key,preference_value,source_type,source_id,confirmed,active)
        VALUES (:id,:t::uuid,:c::uuid,:store::uuid,:key,CAST(:value AS jsonb),:source,:sourceId,:confirmed,true)
        ON CONFLICT(tenant_id,customer_id,preference_key) DO UPDATE SET preference_value=excluded.preference_value,source_type=excluded.source_type,source_id=excluded.source_id,source_store_id=excluded.source_store_id,confirmed=excluded.confirmed,active=true,revision=customer_preference.revision+1,updated_at=now()
        """).param("id",UUID.randomUUID()).param("t",a.tenantId()).param("c",a.actorId()).param("store",a.storeId()).param("key",key).param("value",write(value)).param("source",source).param("sourceId",sourceId).param("confirmed",confirmed).update();}
    private int defaultTemp(String type){return switch(type){case"绿茶"->80;case"红茶"->90;default->95;};}
    private UUID parse(String v,String f){try{return UUID.fromString(v);}catch(Exception e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDENTIFIER",f+" 必须是 UUID");}}
    private UUID parseOptional(String v){return v==null||v.isBlank()?null:parse(v,"id");}
    private String write(Object v){try{return json.writeValueAsString(v);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private JsonNode read(String v){try{return json.readTree(v);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    public record BrewPlanRequest(@Size(max=50)String vessel,@Min(20)@Max(5000)Integer waterMl,@DecimalMin("0.1")@DecimalMax("100")Double teaGrams,@Min(1)@Max(100)Integer waterTempC,@Min(1)@Max(3600)Integer steepSeconds){}
    public record SessionRequest(@NotBlank String ownedTeaId,@NotBlank String planId){}
    public record FeedbackRequest(@NotBlank String ownedTeaId,String brewSessionId,@Min(1)@Max(5)Integer rating,@Size(max=10)List<@Pattern(regexp="[a-z0-9_]{1,40}")String> tasteTags,@Size(max=1000)String comment,boolean preferenceConsent){}
    public record PreferenceRequest(@NotNull Object value){}
}
