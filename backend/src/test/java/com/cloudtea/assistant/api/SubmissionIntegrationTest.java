package com.cloudtea.assistant.api;

import com.cloudtea.assistant.application.AssistantWorker;
import com.cloudtea.commerce.OrderExpiryWorker;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","cloudtea.ai.worker.initial-delay-ms=600000","logging.level.root=WARN","logging.level.org.springframework=WARN"})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc
class SubmissionIntegrationTest {
    static final com.cloudtea.database.TestPostgres db=new com.cloudtea.database.TestPostgres();
    @org.junit.jupiter.api.AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired AssistantWorker worker;
    @Autowired OrderExpiryWorker expiry;
    @Autowired com.cloudtea.identity.WechatIdentityService identities;
    static final String T="10000000-0000-0000-0000-000000000001", S="20000000-0000-0000-0000-000000000001";
    MvcResult postAs(String path,String actor,Object body,String key)throws Exception{return mvc.perform(post(path).header("X-Dev-Actor",actor).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn();}
    JsonNode ok(MvcResult result,int status)throws Exception{assertThat(result.getResponse().getStatus()).withFailMessage(result.getResponse().getContentAsString()).isEqualTo(status);return json.readTree(result.getResponse().getContentAsByteArray());}
    JsonNode postOk(String path,String actor,Object body,int status)throws Exception{return ok(postAs(path,actor,body,UUID.randomUUID().toString()),status);}
    String sku(int stock)throws Exception{
        var p=postOk("/api/v1/merchant/catalog","owner",Map.of("name","验收茶"+UUID.randomUUID(),"teaType","红茶","flavorTags",List.of("low_bitterness"),"description","测试","skuName","验收茶 100g","netContentGrams",100,"priceFen",10000,"initialStock",stock),201);
        String product=p.path("productId").asText();postOk("/api/v1/merchant/catalog/"+product+"/publish","owner",Map.of(),200);
        return p.path("skuId").asText();
    }
    String quote(String sku)throws Exception{return postOk("/api/v1/orders/quote","customer",Map.of("items",List.of(Map.of("skuId",sku,"quantity",1))),200).path("quoteId").asText();}
    JsonNode order(String quote)throws Exception{return postOk("/api/v1/orders","customer",Map.of("quoteId",quote,"paymentMode","DEMO"),201);}
    int reserved(String sku){return jdbc.sql("SELECT reserved FROM stock_balance WHERE sku_id=:s::uuid").param("s",sku).query(Integer.class).single();}

    @Test void inventoryLedgerCoversReservationAndReleaseExactlyOnce()throws Exception{
        String sku=sku(2),id=order(quote(sku)).path("id").asText();
        postOk("/api/v1/orders/"+id+"/cancel","customer",Map.of(),200);
        var entries=jdbc.sql("SELECT reason,change_reserved FROM stock_ledger WHERE reference_id=:id::uuid ORDER BY created_at")
                .param("id",id).query().listOfRows();
        assertThat(entries).hasSize(2);
        assertThat(entries.stream().map(e->e.get("reason"))).containsExactly("ORDER_RESERVED","ORDER_RELEASED");
        assertThat(entries.stream().mapToInt(e->((Number)e.get("change_reserved")).intValue()).sum()).isZero();
    }
    @Test void failedStockConsumptionRollsBackCabinetAndFulfillment()throws Exception{
        String sku=sku(2),id=order(quote(sku)).path("id").asText();
        postOk("/api/v1/orders/"+id+"/confirm-external-payment","staff",Map.of("reference",id),200);
        jdbc.sql("UPDATE stock_balance SET reserved=0 WHERE sku_id=:sku::uuid").param("sku",sku).update();
        ok(postAs("/api/v1/orders/"+id+"/fulfill","staff",Map.of(),"fail"),409);
        assertThat(jdbc.sql("SELECT count(*) FROM owned_tea WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT fulfillment_status FROM customer_order WHERE id=:id::uuid").param("id",id).query(String.class).single()).isEqualTo("PENDING");
    }
    @Test void cumulativeRefundsReversePointsAndRequireOwner()throws Exception{
        String sku=sku(2);
        jdbc.sql("UPDATE sku SET price_fen=12800 WHERE id=:sku::uuid").param("sku",sku).update();
        String id=postOk("/api/v1/orders","customer",Map.of("quoteId",quote(sku),"paymentMode","EXTERNAL_CASHIER"),201).path("id").asText();
        postOk("/api/v1/orders/"+id+"/confirm-external-payment","staff",Map.of("reference",id),200);
        postOk("/api/v1/orders/"+id+"/fulfill","staff",Map.of(),200);
        assertThat(netPoints(id)).isEqualTo(128);
        for(long amount:List.of(3300L,9500L)){
            String refund=postOk("/api/v1/orders/"+id+"/refunds","customer",Map.of("amountFen",amount,"reason","refund test"),201).path("id").asText();
            ok(postAs("/api/v1/refunds/"+refund+"/approve","staff",Map.of(),"denied"),403);
            postOk("/api/v1/refunds/"+refund+"/approve","owner",Map.of(),200);
            postOk("/api/v1/refunds/"+refund+"/complete","owner",Map.of("succeeded",true,"channelReference",refund,"note","confirmed"),200);
            assertThat(netPoints(id)).isEqualTo(amount==3300?95:0);
        }
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isEqualTo(1);
    }
    long netPoints(String id){return jdbc.sql("SELECT net_points FROM points_order_projection WHERE order_id=:id::uuid").param("id",id).query(Long.class).single();}

    @Test void identityLoginIsRaceSafeAndSwitchRevokesOldScope()throws Exception{
        String app="test-"+UUID.randomUUID(),openid="openid-"+UUID.randomUUID();
        Map<String,Object> one,two;
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->identities.login(app,openid,T,S,null));
            var second=pool.submit(()->identities.login(app,openid,T,S,null));
            one=first.get(10,TimeUnit.SECONDS);two=second.get(10,TimeUnit.SECONDS);
        }
        assertThat(one.get("userId")).isEqualTo(two.get("userId"));
        assertThat(jdbc.sql("SELECT open_id FROM wechat_identity WHERE app_id=:app").param("app",app).query(String.class).single()).isEqualTo(openid);
        UUID target=UUID.randomUUID();
        jdbc.sql("INSERT INTO store(id,tenant_id,name,address,status) VALUES (:id,:t::uuid,'Second store','test address','ACTIVE')").param("id",target).param("t",T).update();
        var switched=ok(mvc.perform(post("/api/v1/auth/store-switch").header("Authorization","Bearer "+one.get("accessToken"))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("storeId",target,"expectedScopeVersion",1)))).andReturn(),200);
        assertThat(switched.path("storeId").asText()).isEqualTo(target.toString());
        assertThat(switched.path("scopeVersion").asLong()).isEqualTo(2);
        assertThat(mvc.perform(get("/api/v1/orders").header("Authorization","Bearer "+one.get("accessToken"))).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get("/api/v1/orders").header("Authorization","Bearer "+switched.path("accessToken").asText())).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT count(*) FROM staff_membership WHERE user_id=:id::uuid").param("id",one.get("userId")).query(Integer.class).single()).isZero();
    }
    @Test void publicDetailIncludesZeroStockButRejectsForeignTenant()throws Exception{
        String sku=sku(0);
        var detail=ok(mvc.perform(get("/api/v1/public/products/"+sku).param("tenantId",T).param("storeId",S)).andReturn(),200);
        assertThat(detail.path("available").asInt()).isZero();
        assertThat(mvc.perform(get("/api/v1/public/products/"+sku).param("tenantId",UUID.randomUUID().toString()).param("storeId",S)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }
    @Test void batchAdjustmentsReplayBeforeVersionAndRollbackAllLines()throws Exception{
        String first=sku(5),second=sku(5),key=UUID.randomUUID().toString();
        var body=Map.of("reason","CORRECTION","lines",List.of(Map.of("skuId",first,"delta",2,"expectedRevision",1),Map.of("skuId",second,"delta",3,"expectedRevision",1)));
        var done=ok(postAs("/api/v1/merchant/inventory/adjustments","staff",body,key),201);
        assertThat(ok(postAs("/api/v1/merchant/inventory/adjustments","staff",body,key),201)).isEqualTo(done);
        ok(postAs("/api/v1/merchant/inventory/adjustments","staff",Map.of("reason","DAMAGE","lines",body.get("lines")),key),409);
        var conflict=Map.of("reason","CORRECTION","lines",List.of(Map.of("skuId",first,"delta",2,"expectedRevision",2),Map.of("skuId",second,"delta",2,"expectedRevision",1)));
        ok(postAs("/api/v1/merchant/inventory/adjustments","staff",conflict,UUID.randomUUID().toString()),409);
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:id::uuid").param("id",first).query(Integer.class).single()).isEqualTo(7);
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:id::uuid").param("id",second).query(Integer.class).single()).isEqualTo(8);
    }
    @Test void stocktakeRejectsConcurrentReservationAndRequiresOwner()throws Exception{
        String sku=sku(5);
        var draft=postOk("/api/v1/merchant/inventory/stocktakes","staff",Map.of("skuIds",List.of(sku)),201);
        String path="/api/v1/merchant/inventory/stocktakes/"+draft.path("stocktakeId").asText()+"/confirm";
        var counts=Map.of("expectedRevision",1,"counts",List.of(Map.of("skuId",sku,"onHand",4,"stockRevision",1)));
        ok(postAs(path,"staff",counts,"staff"),403);
        String orderId=order(quote(sku)).path("id").asText();
        ok(postAs(path,"owner",counts,"stale"),409);
        assertThat(reserved(sku)).isEqualTo(1);
        postOk("/api/v1/orders/"+orderId+"/cancel","customer",Map.of(),200);
        draft=postOk("/api/v1/merchant/inventory/stocktakes","staff",Map.of("skuIds",List.of(sku)),201);
        path="/api/v1/merchant/inventory/stocktakes/"+draft.path("stocktakeId").asText()+"/confirm";
        counts=Map.of("expectedRevision",1,"counts",List.of(Map.of("skuId",sku,"onHand",4,"stockRevision",draft.path("lines").get(0).path("stockRevision").asLong())));
        var confirmed=ok(postAs(path,"owner",counts,"confirmed"),200);
        assertThat(ok(postAs(path,"owner",counts,"confirmed"),200)).isEqualTo(confirmed);
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isEqualTo(4);
    }

    @Test void changedPriceRequiresNewConfirmation()throws Exception{
        String sku=sku(2),q=quote(sku);jdbc.sql("UPDATE sku SET price_fen=price_fen+100,revision=revision+1 WHERE id=:id::uuid").param("id",sku).update();
        var result=ok(postAs("/api/v1/orders","customer",Map.of("quoteId",q,"paymentMode","DEMO"),UUID.randomUUID().toString()),409);
        assertThat(result.path("error").path("code").asText()).isEqualTo("QUOTE_CHANGED");assertThat(reserved(sku)).isZero();
    }
    @Test void oneQuoteCannotCreateTwoOrders()throws Exception{String sku=sku(3),q=quote(sku);order(q);ok(postAs("/api/v1/orders","customer",Map.of("quoteId",q,"paymentMode","DEMO"),UUID.randomUUID().toString()),409);assertThat(reserved(sku)).isEqualTo(1);}
    @Test void repeatedOrderKeyReplaysWithoutDoubleReservation()throws Exception{String sku=sku(2),q=quote(sku),key=UUID.randomUUID().toString();var body=Map.of("quoteId",q,"paymentMode","DEMO");String id=ok(postAs("/api/v1/orders","customer",body,key),201).path("id").asText();assertThat(ok(postAs("/api/v1/orders","customer",body,key),201).path("id").asText()).isEqualTo(id);assertThat(reserved(sku)).isEqualTo(1);}
    @Test void lastUnitConcurrentOrdersCannotOversell()throws Exception{
        String sku=sku(1),q1=quote(sku),q2=quote(sku);var latch=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<Integer>> results=new ArrayList<>();for(String q:List.of(q1,q2))results.add(pool.submit(()->{latch.await();return postAs("/api/v1/orders","customer",Map.of("quoteId",q,"paymentMode","DEMO"),UUID.randomUUID().toString()).getResponse().getStatus();}));
            latch.countDown();assertThat(List.of(results.get(0).get(15,TimeUnit.SECONDS),results.get(1).get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
        }assertThat(reserved(sku)).isEqualTo(1);
    }
    @Test void cancelDoesNotReleaseTwice()throws Exception{String sku=sku(2),id=order(quote(sku)).path("id").asText();postOk("/api/v1/orders/"+id+"/cancel","customer",Map.of(),200);ok(postAs("/api/v1/orders/"+id+"/cancel","customer",Map.of(),UUID.randomUUID().toString()),409);assertThat(reserved(sku)).isZero();}
    @Test void abandonedOrderExpiresAndReleasesStock()throws Exception{String sku=sku(1),id=order(quote(sku)).path("id").asText();jdbc.sql("UPDATE customer_order SET created_at=now()-interval '31 minutes' WHERE id=:id::uuid").param("id",id).update();expiry.expire();expiry.expire();assertThat(reserved(sku)).isZero();assertThat(jdbc.sql("SELECT payment_status FROM customer_order WHERE id=:id::uuid").param("id",id).query(String.class).single()).isEqualTo("CLOSED");}
    @Test void fulfilledPurchaseEntersCabinetExactlyOnce()throws Exception{String sku=sku(2),id=order(quote(sku)).path("id").asText();postOk("/api/v1/orders/"+id+"/confirm-external-payment","staff",Map.of("reference","test-"+id),200);postOk("/api/v1/orders/"+id+"/fulfill","staff",Map.of(),200);ok(postAs("/api/v1/orders/"+id+"/fulfill","staff",Map.of(),UUID.randomUUID().toString()),409);assertThat(reserved(sku)).isZero();assertThat(jdbc.sql("SELECT count(*) FROM owned_tea WHERE sku_id=:s::uuid").param("s",sku).query(Integer.class).single()).isEqualTo(1);}
    @Test void missingPaymentModeIsBadRequest()throws Exception{ok(postAs("/api/v1/orders","customer",Map.of("quoteId",UUID.randomUUID().toString()),"missing"),400);}
    @Test void missingIdempotencyHeaderIsBadRequest()throws Exception{var r=mvc.perform(post("/api/v1/orders").header("X-Dev-Actor","customer").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();assertThat(r.getResponse().getStatus()).isEqualTo(400);}
    @Test void merchantRoutesRejectCustomer()throws Exception{for(String path:List.of("/api/v1/merchant/catalog","/api/v1/orders/merchant","/api/v1/bookings/merchant","/api/v1/merchant/knowledge"))assertThat(mvc.perform(get(path).header("X-Dev-Actor","customer")).andReturn().getResponse().getStatus()).isEqualTo(403);}
    @Test void unconfiguredCloudCapabilitiesDoNotReportSuccess()throws Exception{ok(postAs("/api/v1/auth/wechat","customer",Map.of("code","unconfigured"),"none"),503);String q=quote(sku(2));ok(postAs("/api/v1/orders","customer",Map.of("quoteId",q,"paymentMode","WECHAT"),"wechat"),503);}
    @Test void webLoginRequiresMerchantAndExchangesOnlyOnce()throws Exception{
        var challenge=postOk("/api/v1/public/web-login","customer",Map.of(),200);var approve=Map.of("code",challenge.path("approvalCode").asText());
        ok(postAs("/api/v1/auth/web-login/approve","customer",approve,"customer"),403);
        var poll=Map.of("pollToken",challenge.path("pollToken").asText());assertThat(postOk("/api/v1/public/web-login/exchange","customer",poll,200).path("status").asText()).isEqualTo("WAITING");
        postOk("/api/v1/auth/web-login/approve","owner",approve,200);String token=postOk("/api/v1/public/web-login/exchange","customer",poll,200).path("accessToken").asText();assertThat(token).hasSize(72);
        assertThat(mvc.perform(get("/api/v1/merchant/dashboard").header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus()).isEqualTo(200);
        ok(postAs("/api/v1/public/web-login/exchange","customer",poll,"again"),410);
        mvc.perform(post("/api/v1/auth/logout").header("Authorization","Bearer "+token)).andReturn();assertThat(mvc.perform(get("/api/v1/merchant/dashboard").header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
    @Test void privateKnowledgeCannotBePublishedByCustomer()throws Exception{
        var d=postOk("/api/v1/merchant/knowledge","owner",Map.of("title","内部资料","visibility","STAFF_ONLY","content","内部成本 100 元","facts",Map.of()),201);
        ok(postAs("/api/v1/merchant/knowledge/"+d.path("documentId").asText()+"/versions/"+d.path("versionId").asText()+"/publish","customer",Map.of(),"no"),403);
    }
    @Test void unreviewedKnowledgeCannotPublish()throws Exception{var d=postOk("/api/v1/merchant/knowledge","owner",Map.of("title","资料待审","visibility","CUSTOMER_PUBLIC","content","测试文档","facts",Map.of()),201);ok(postAs("/api/v1/merchant/knowledge/"+d.path("documentId").asText()+"/versions/"+d.path("versionId").asText()+"/publish","owner",Map.of(),"not-ready"),409);}
    @Test void crossTenantDocumentRevisionIsNotFound()throws Exception{ok(postAs("/api/v1/merchant/knowledge/"+UUID.randomUUID()+"/versions","owner",Map.of("content","不应写入","facts",Map.of()),"other"),404);}
    JsonNode run(String scene,Map<String,Object> extras)throws Exception {
        String key=UUID.randomUUID().toString();var body=new HashMap<String,Object>();body.put("schemaVersion","assistant-run-request.v1");body.put("storeId",S);body.put("scene",scene);body.put("clientMessageId",key);body.put("input",Map.of("text","请按资料给出建议"));body.putAll(extras);
        return ok(postAs("/api/v1/assistant/runs","customer",body,key),202);
    }
    JsonNode finished(String id)throws Exception {worker.work();org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10)).until(()->!Set.of("QUEUED","RUNNING").contains(json.readTree(mvc.perform(get("/api/v1/assistant/runs/"+id).header("X-Dev-Actor","customer")).andReturn().getResponse().getContentAsByteArray()).path("status").asText()));return ok(mvc.perform(get("/api/v1/assistant/runs/"+id).header("X-Dev-Actor","customer")).andReturn(),200);}
    @Test void unknownHardConstraintRequiresHandoff()throws Exception {String id=run("GUIDE",Map.of("explicitDemand",Map.of("budgetMaxFen",20000,"quantity",1,"avoidTags",List.of("caffeine_sensitive")))).path("runId").asText();assertThat(finished(id).path("status").asText()).isEqualTo("HANDOFF");}
    @Test void cancelledQueuedRunNeverProducesRecommendation()throws Exception{String id=run("GUIDE",Map.of()).path("runId").asText();postOk("/api/v1/assistant/runs/"+id+"/cancel","customer",Map.of(),200);worker.work();assertThat(ok(mvc.perform(get("/api/v1/assistant/runs/"+id).header("X-Dev-Actor","customer")).andReturn(),200).path("status").asText()).isEqualTo("CANCELLED");assertThat(jdbc.sql("SELECT reserved_cost_yuan FROM ai_run WHERE id=:id::uuid").param("id",id).query(java.math.BigDecimal.class).single()).isZero();}
    @Test void deadlineWatchdogReleasesReservation()throws Exception{String id=run("GUIDE",Map.of()).path("runId").asText();jdbc.sql("UPDATE ai_run SET deadline_at=now()-interval '1 second' WHERE id=:id::uuid").param("id",id).update();worker.expireDeadlines();var r=ok(mvc.perform(get("/api/v1/assistant/runs/"+id).header("X-Dev-Actor","customer")).andReturn(),200);assertThat(r.path("error").path("code").asText()).isEqualTo("RUN_DEADLINE_EXCEEDED");}
    @Test void withdrawnEvidenceDisappearsFromSavedAnswer()throws Exception{
        String sku=sku(1);String product=jdbc.sql("SELECT product_id::text FROM sku WHERE id=:id::uuid").param("id",sku).query(String.class).single();
        var d=postOk("/api/v1/merchant/knowledge","owner",Map.of("title","验收冲泡知识","visibility","CUSTOMER_PUBLIC","productId",product,"content","仅供测试的冲泡说明 90 度水","facts",Map.of()),201);String doc=d.path("documentId").asText(),v=d.path("versionId").asText();
        postOk("/api/v1/merchant/knowledge/"+doc+"/versions/"+v+"/approve","owner",Map.of(),200);postOk("/api/v1/merchant/knowledge/"+doc+"/versions/"+v+"/publish","owner",Map.of(),200);
        String id=run("BREW_SUPPORT",Map.of("brewContext",Map.of("productId",product))).path("runId").asText();assertThat(finished(id).path("result").path("citations").size()).isPositive();
        postOk("/api/v1/merchant/knowledge/"+doc+"/withdraw","owner",Map.of(),200);
        var saved=ok(mvc.perform(get("/api/v1/assistant/runs/"+id).header("X-Dev-Actor","customer")).andReturn(),200);
        assertThat(saved.path("result").path("kind").asText()).isEqualTo("HANDOFF");assertThat(saved.toString()).doesNotContain("仅供测试的冲泡说明");
        assertThat(mvc.perform(get("/api/v1/assistant/runs/"+id+"/evidence/E1").header("X-Dev-Actor","customer")).andReturn().getResponse().getStatus()).isEqualTo(404);
    }
    @Test void lastBookingSeatConcurrentRequestsCannotOverbook()throws Exception{
        UUID slot=UUID.randomUUID();jdbc.sql("INSERT INTO booking_slot(id,tenant_id,store_id,starts_at,ends_at,capacity,status) VALUES (:id,:t::uuid,:s::uuid,now()+interval '1 hour',now()+interval '2 hours',1,'OPEN')").param("id",slot).param("t",T).param("s",S).update();
        var gate=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){Callable<Integer> task=()->{gate.await();return postAs("/api/v1/bookings","customer",Map.of("slotId",slot.toString(),"partySize",1),UUID.randomUUID().toString()).getResponse().getStatus();};var a=pool.submit(task);var b=pool.submit(task);gate.countDown();assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);}
        assertThat(jdbc.sql("SELECT reserved FROM booking_slot WHERE id=:id").param("id",slot).query(Integer.class).single()).isEqualTo(1);
    }
}
