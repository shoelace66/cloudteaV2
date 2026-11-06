package com.cloudtea.operations;

import com.cloudtea.database.TestPostgres;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","logging.level.root=WARN"})
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class CampaignTastingIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;

    @Test void activePromotionUsesOriginalEventAndSharedRegistrationCapacity() throws Exception {
        String event=event(true),campaign=campaign(event);
        assertThat(customerEvent(event).path("campaign_id").isNull()).isTrue();
        call(post("/api/v1/merchant/campaigns/"+campaign+"/approve"),"owner",Map.of(),200);
        assertThat(customerEvent(event).path("campaign_id").isNull()).isTrue();
        call(post("/api/v1/merchant/campaigns/"+campaign+"/activate"),"owner",Map.of(),200);
        var shown=customerEvent(event);
        assertThat(shown.path("campaign_name").asText()).isEqualTo("茶礼搭配活动");
        assertThat(shown.path("title").asText()).isEqualTo("原始品鉴主题");
        assertThat(shown.path("id").asText()).isEqualTo(event);
        var registration=call(post("/api/v1/tasting-events/"+event+"/registrations").header("Idempotency-Key",UUID.randomUUID().toString()),"customer",Map.of("partySize",2),201);
        assertThat(registration.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(customerEvent(event).path("remaining").asInt()).isEqualTo(1);
        call(post("/api/v1/merchant/campaigns/"+campaign+"/end"),"owner",Map.of(),200);
        assertThat(customerEvent(event).path("campaign_id").isNull()).isTrue();
        assertThat(customerEvent(event).path("registration_status").asText()).isEqualTo("CONFIRMED");
        assertThat(customerEvent(event).path("remaining").asInt()).isEqualTo(1);
    }
    @Test void oldActiveCampaignCanBeLinkedWithoutCreatingAnotherEvent() throws Exception {
        String event=event(true),campaign=campaign(null);
        call(post("/api/v1/merchant/campaigns/"+campaign+"/approve"),"owner",Map.of(),200);
        call(post("/api/v1/merchant/campaigns/"+campaign+"/activate"),"owner",Map.of(),200);
        call(patch("/api/v1/merchant/campaigns/"+campaign+"/tasting-event"),"owner",Map.of("tastingEventId",event,"revision",3),200);
        assertThat(customerEvent(event).path("campaign_id").asText()).isEqualTo(campaign);
        call(patch("/api/v1/merchant/campaigns/"+campaign+"/tasting-event"),"owner",Map.of("tastingEventId",event,"revision",3),409);
        String another=event(true);
        call(patch("/api/v1/merchant/campaigns/"+campaign+"/tasting-event"),"owner",Map.of("tastingEventId",another,"revision",4),409);
        assertThat(customerEvent(event).path("campaign_id").asText()).isEqualTo(campaign);
    }
    @Test void rejectsUnpublishedCancelledAndForeignStoreTargetsAndNonOwners() throws Exception {
        String draft=event(false),campaign=campaign(null);
        var url="/api/v1/merchant/campaigns/"+campaign+"/tasting-event";
        call(patch(url),"staff",Map.of("tastingEventId",draft,"revision",1),403);
        call(patch(url),"customer",Map.of("tastingEventId",draft,"revision",1),403);
        call(patch(url),"owner",Map.of("tastingEventId",draft,"revision",1),409);
        String foreign=event(true);UUID store=UUID.randomUUID();
        jdbc.sql("INSERT INTO store(id,tenant_id,name,address,business_hours,status) SELECT :id,tenant_id,'另一门店',address,business_hours,status FROM store WHERE id='20000000-0000-0000-0000-000000000001'").param("id",store).update();
        jdbc.sql("UPDATE tasting_event SET store_id=:store WHERE id=:id").param("store",store).param("id",UUID.fromString(foreign)).update();
        call(patch(url),"owner",Map.of("tastingEventId",foreign,"revision",1),409);
        String cancelled=event(true);call(post("/api/v1/merchant/tasting-events/"+cancelled+"/cancel"),"owner",Map.of(),200);
        call(patch(url),"owner",Map.of("tastingEventId",cancelled,"revision",1),409);
    }
    @Test void duplicateActivePromotionRollsBackAndCancelledEventDisappears() throws Exception {
        String event=event(true),first=campaign(event),second=campaign(event);
        for(String id:new String[]{first,second})call(post("/api/v1/merchant/campaigns/"+id+"/approve"),"owner",Map.of(),200);
        call(post("/api/v1/merchant/campaigns/"+first+"/activate"),"owner",Map.of(),200);
        call(post("/api/v1/merchant/campaigns/"+second+"/activate"),"owner",Map.of(),409);
        assertThat(jdbc.sql("SELECT status FROM campaign WHERE id=:id").param("id",UUID.fromString(second)).query(String.class).single()).isEqualTo("APPROVED");
        call(post("/api/v1/merchant/tasting-events/"+event+"/cancel"),"owner",Map.of(),200);
        assertThat(customerEvent(event)).isNull();
        call(post("/api/v1/tasting-events/"+event+"/registrations").header("Idempotency-Key",UUID.randomUUID().toString()),"customer",Map.of("partySize",1),409);
    }
    @Test void promotionTimeWindowHidesDraftTextUntilActivePeriod() throws Exception {
        String event=event(true),campaign=campaign(event);
        call(post("/api/v1/merchant/campaigns/"+campaign+"/approve"),"owner",Map.of(),200);
        call(post("/api/v1/merchant/campaigns/"+campaign+"/activate"),"owner",Map.of(),200);
        jdbc.sql("UPDATE campaign SET starts_at=now()+interval '1 hour',ends_at=now()+interval '2 hours' WHERE id=:id").param("id",UUID.fromString(campaign)).update();
        assertThat(customerEvent(event).path("campaign_id").isNull()).isTrue();
        jdbc.sql("UPDATE campaign SET starts_at=now()-interval '2 hours',ends_at=now()-interval '1 hour' WHERE id=:id").param("id",UUID.fromString(campaign)).update();
        assertThat(customerEvent(event).path("campaign_id").isNull()).isTrue();
    }
    private String event(boolean published) throws Exception {
        String id=call(post("/api/v1/merchant/tasting-events"),"owner",Map.of("title","原始品鉴主题","description","比较茶叶外观与香气，学习盖碗使用。","startsAt",Instant.now().plusSeconds(86400).toString(),"endsAt",Instant.now().plusSeconds(90000).toString(),"capacity",3,"waitlistEnabled",true),201).path("id").asText();
        if(published)call(post("/api/v1/merchant/tasting-events/"+id+"/publish"),"owner",Map.of(),200);
        return id;
    }
    private String campaign(String event) throws Exception {
        Map<String,Object> body=new java.util.HashMap<>(Map.of("name","茶礼搭配活动","content","比较两款茶叶，体验盖碗冲泡。"));
        if(event!=null)body.put("tastingEventId",event);
        return call(post("/api/v1/merchant/campaigns"),"owner",body,200).path("id").asText();
    }
    private JsonNode customerEvent(String id) throws Exception {
        for(var item:call(get("/api/v1/tasting-events"),"customer",null,200))if(id.equals(item.path("id").asText()))return item;
        return null;
    }
    private JsonNode call(MockHttpServletRequestBuilder request,String actor,Object body,int expected) throws Exception {
        request.header("X-Dev-Actor",actor);
        if(body!=null)request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        var response=mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).withFailMessage(response.getContentAsString()).isEqualTo(expected);
        return json.readTree(response.getContentAsByteArray());
    }
}
