package com.cloudtea.commerce;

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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","logging.level.root=WARN"})
@AutoConfigureMockMvc
class ContestStorefrontIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcClient jdbc;
    JsonNode postJson(String path,String actor,Object body,String key,int status)throws Exception{
        MvcResult result=mvc.perform(post(path).header("X-Dev-Actor",actor).header("Idempotency-Key",key)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn();
        assertThat(result.getResponse().getStatus()).withFailMessage(result.getResponse().getContentAsString()).isEqualTo(status);
        return json.readTree(result.getResponse().getContentAsByteArray());
    }
    JsonNode postJson(String path,String actor,Object body,int status)throws Exception{return postJson(path,actor,body,UUID.randomUUID().toString(),status);}
    @Test void expressDemoOrderKeepsCouponStockPointsAndReviewConsistent()throws Exception{
        long initialPoints=jdbc.sql("SELECT points_balance FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'::uuid").query(Long.class).single();
        var product=postJson("/api/v1/merchant/catalog","owner",Map.of("name","快递验收茶","teaType","红茶","skuName","快递验收茶 100g","netContentGrams",100,"priceFen",10000,"initialStock",3),201);
        String productId=product.path("productId").asText(),sku=product.path("skuId").asText();
        postJson("/api/v1/merchant/catalog/"+productId+"/publish","owner",Map.of(),200);
        String address=postJson("/api/v1/me/addresses","customer",Map.of("recipient","演示顾客","phone","13800000000","province","四川","city","成都","district","锦江","detail","演示路1号","isDefault",true),200).path("id").asText();
        String campaign=postJson("/api/v1/merchant/coupons","owner",Map.of("name","验收满减","thresholdFen",5000,"discountFen",1000,"pointsCost",0,"totalLimit",5,"startsAt",Instant.now().minusSeconds(60),"endsAt",Instant.now().plusSeconds(3600)),200).path("id").asText();
        String coupon=postJson("/api/v1/me/coupons/"+campaign+"/claim","customer",Map.of(),200).path("id").asText();
        assertThat(postJson("/api/v1/me/coupons/"+campaign+"/claim","customer",Map.of(),200).path("id").asText()).isEqualTo(coupon);
        var quote=postJson("/api/v1/orders/quote","customer",Map.of("items",List.of(Map.of("skuId",sku,"quantity",1)),"addressId",address,"couponId",coupon),200);
        assertThat(quote.path("totalFen").asLong()).isEqualTo(9000);
        String key=UUID.randomUUID().toString();var body=Map.of("quoteId",quote.path("quoteId").asText(),"paymentMode","DEMO","deliveryMode","EXPRESS");
        String order=postJson("/api/v1/orders","customer",body,key,201).path("id").asText();
        assertThat(postJson("/api/v1/orders","customer",body,key,201).path("id").asText()).isEqualTo(order);
        assertThat(jdbc.sql("SELECT sum(coupon_allocation_fen) FROM order_item WHERE order_id=:id::uuid").param("id",order).query(Long.class).single()).isEqualTo(1000);
        assertThat(jdbc.sql("SELECT reserved FROM stock_balance WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isEqualTo(1);
        String paymentKey=UUID.randomUUID().toString();var payment=Map.of("outcome","SUCCESS");
        assertThat(postJson("/api/v1/orders/"+order+"/demo-payment","customer",payment,paymentKey,200).path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(postJson("/api/v1/orders/"+order+"/demo-payment","customer",payment,paymentKey,200).path("replayed").asBoolean()).isTrue();
        postJson("/api/v1/orders/"+order+"/ship","owner",Map.of("carrier","演示快递","trackingNo","DEMO-001","events",List.of("已揽收","运输中")),200);
        assertThat(jdbc.sql("SELECT jsonb_array_length(tracking_events) FROM order_shipment WHERE order_id=:id::uuid").param("id",order).query(Integer.class).single()).isEqualTo(3);
        postJson("/api/v1/orders/"+order+"/ship","owner",Map.of("carrier","演示快递","trackingNo","DEMO-001"),409);
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isEqualTo(2);
        postJson("/api/v1/orders/"+order+"/receive","customer",Map.of(),200);
        postJson("/api/v1/orders/"+order+"/receive","customer",Map.of(),409);
        String tea=ownedTea(order);
        String plan=postJson("/api/v1/me/cabinet/"+tea+"/brew-plan","customer",Map.of(),200).path("planId").asText();
        String session=postJson("/api/v1/me/brew-sessions","customer",Map.of("ownedTeaId",tea,"planId",plan),201).path("sessionId").asText();
        assertThat(jdbc.sql("SELECT points_balance FROM membership WHERE customer_id=(SELECT customer_id FROM customer_order WHERE id=:id::uuid)").param("id",order).query(Long.class).single()).isEqualTo(initialPoints); // Simulated payment never earns real points.
        assertThat(postJson("/api/v1/orders/"+order+"/review-draft","customer",Map.of("feeling","茶香清晰，包装完整"),200).path("source").asText()).isEqualTo("RULE_FALLBACK");
        postJson("/api/v1/orders/"+order+"/review","customer",Map.of("rating",5,"content","茶香清晰，包装完整"),200);
        String refund=postJson("/api/v1/orders/"+order+"/refunds","customer",Map.of("reason","验收退货"),201).path("id").asText();
        postJson("/api/v1/orders/"+order+"/return-received","owner",Map.of("restock",true),200);
        postJson("/api/v1/refunds/"+refund+"/approve","owner",Map.of(),200);
        postJson("/api/v1/refunds/"+refund+"/complete","owner",Map.of("succeeded",true,"channelReference","DEMO-REFUND","note","模拟退款完成"),200);
        assertThat(jdbc.sql("SELECT points_balance FROM membership WHERE customer_id=(SELECT customer_id FROM customer_order WHERE id=:id::uuid)").param("id",order).query(Long.class).single()).isEqualTo(initialPoints);
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT status FROM customer_coupon WHERE id=:id::uuid").param("id",coupon).query(String.class).single()).isEqualTo("AVAILABLE");
        assertRetired(order,tea,plan);
        assertThat(jdbc.sql("SELECT status FROM brew_session WHERE id=:id::uuid").param("id",session).query(String.class).single()).isEqualTo("CANCELLED");
        postJson("/api/v1/me/brew-sessions/"+session+"/complete","customer",Map.of(),409);
        postJson("/api/v1/refunds/"+refund+"/complete","owner",Map.of("succeeded",true,"note","重复确认"),409);
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:sku::uuid").param("sku",sku).query(Integer.class).single()).isEqualTo(3);
    }
    @Test void pickupPaymentConsumesCouponAndCumulativeFullRefundRetiresOnlyItsTea()throws Exception{
        var fixture=paidOrder("EXTERNAL_CASHIER","PICKUP");
        var unrelated=paidOrder("EXTERNAL_CASHIER","PICKUP");
        assertThat(couponStatus(fixture.coupon())).isEqualTo("USED");
        assertThat(jdbc.sql("SELECT used_at IS NOT NULL FROM customer_coupon WHERE id=:id::uuid").param("id",fixture.coupon()).query(Boolean.class).single()).isTrue();
        postJson("/api/v1/orders/"+fixture.order()+"/confirm-external-payment","owner",Map.of("reference",UUID.randomUUID().toString()),409);
        postJson("/api/v1/orders/"+fixture.order()+"/fulfill","owner",Map.of(),200);
        postJson("/api/v1/orders/"+unrelated.order()+"/fulfill","owner",Map.of(),200);
        String tea=ownedTea(fixture.order()),otherTea=ownedTea(unrelated.order());
        String plan=postJson("/api/v1/me/cabinet/"+tea+"/brew-plan","customer",Map.of(),200).path("planId").asText();
        String partial=requestRefund(fixture.order(),3000L);
        postJson("/api/v1/refunds/"+partial+"/approve","owner",Map.of(),200);
        completeRefund(partial,true);
        assertThat(couponStatus(fixture.coupon())).isEqualTo("USED");
        assertThat(teaStatus(tea)).isEqualTo("ACTIVE");
        assertThat(orderState(fixture.order(),"fulfillment_status")).isEqualTo("FULFILLED");
        String remainder=requestRefund(fixture.order(),null);
        postJson("/api/v1/refunds/"+remainder+"/approve","owner",Map.of(),200);
        completeRefund(remainder,true);
        assertRetired(fixture.order(),tea,plan);
        assertThat(couponStatus(fixture.coupon())).isEqualTo("AVAILABLE");
        assertThat(jdbc.sql("SELECT order_id IS NULL AND used_at IS NULL FROM customer_coupon WHERE id=:id::uuid").param("id",fixture.coupon()).query(Boolean.class).single()).isTrue();
        assertThat(teaStatus(otherTea)).isEqualTo("ACTIVE");
        assertThat(couponStatus(unrelated.coupon())).isEqualTo("USED");
    }
    @Test void shippedOrderCannotBeReceivedDuringOrAfterFullRefund()throws Exception{
        var fixture=paidOrder("DEMO","EXPRESS");
        ship(fixture.order());
        String refund=requestRefund(fixture.order(),null);
        postJson("/api/v1/orders/"+fixture.order()+"/receive","customer",Map.of(),409);
        postJson("/api/v1/orders/"+fixture.order()+"/return-received","owner",Map.of("restock",true),200);
        postJson("/api/v1/refunds/"+refund+"/approve","owner",Map.of(),200);
        postJson("/api/v1/orders/"+fixture.order()+"/receive","customer",Map.of(),409);
        completeRefund(refund,true);
        postJson("/api/v1/orders/"+fixture.order()+"/receive","customer",Map.of(),409);
        postJson("/api/v1/orders/"+fixture.order()+"/return-received","owner",Map.of("restock",true),409);
        assertThat(orderState(fixture.order(),"payment_status")).isEqualTo("REFUNDED");
        assertThat(orderState(fixture.order(),"fulfillment_status")).isEqualTo("CANCELLED");
        assertThat(jdbc.sql("SELECT count(*) FROM owned_tea WHERE sku_id=:id::uuid").param("id",fixture.sku()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT on_hand FROM stock_balance WHERE sku_id=:id::uuid").param("id",fixture.sku()).query(Integer.class).single()).isEqualTo(3);
        assertThat(couponStatus(fixture.coupon())).isEqualTo("AVAILABLE");
    }
    @Test void returnedOrderCannotBeReceivedWhenRefundPaymentFails()throws Exception{
        var fixture=paidOrder("DEMO","EXPRESS");
        ship(fixture.order());
        String refund=requestRefund(fixture.order(),null);
        postJson("/api/v1/orders/"+fixture.order()+"/return-received","owner",Map.of("restock",false),200);
        postJson("/api/v1/refunds/"+refund+"/approve","owner",Map.of(),200);
        completeRefund(refund,false);
        assertThat(orderState(fixture.order(),"payment_status")).isEqualTo("EXTERNAL_CONFIRMED");
        postJson("/api/v1/orders/"+fixture.order()+"/receive","customer",Map.of(),409);
        assertThat(jdbc.sql("SELECT count(*) FROM owned_tea WHERE sku_id=:id::uuid").param("id",fixture.sku()).query(Integer.class).single()).isZero();
        assertThat(couponStatus(fixture.coupon())).isEqualTo("USED");
    }
    @Test void fullRefundRacingWithBrewStartLeavesNoUsableTeaOrRunningSession()throws Exception{
        var fixture=paidOrder("EXTERNAL_CASHIER","PICKUP");
        postJson("/api/v1/orders/"+fixture.order()+"/fulfill","owner",Map.of(),200);
        String tea=ownedTea(fixture.order());
        String oldPlan=postJson("/api/v1/me/cabinet/"+tea+"/brew-plan","customer",Map.of(),200).path("planId").asText();
        String plan=postJson("/api/v1/me/cabinet/"+tea+"/brew-plan","customer",Map.of(),200).path("planId").asText();
        postJson("/api/v1/me/brew-sessions","customer",Map.of("ownedTeaId",tea,"planId",oldPlan),404);
        String refund=requestRefund(fixture.order(),null);
        postJson("/api/v1/refunds/"+refund+"/approve","owner",Map.of(),200);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var brew=pool.submit(()->{
                assertThat(start.await(10,TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/v1/me/brew-sessions").header("X-Dev-Actor","customer")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ownedTeaId",tea,"planId",plan))))
                        .andReturn().getResponse().getStatus();
            });
            var completion=pool.submit(()->{
                assertThat(start.await(10,TimeUnit.SECONDS)).isTrue();
                completeRefund(refund,true);
                return true;
            });
            start.countDown();
            assertThat(brew.get(15,TimeUnit.SECONDS)).isIn(201,404);
            assertThat(completion.get(15,TimeUnit.SECONDS)).isTrue();
        }
        assertRetired(fixture.order(),tea,plan);
        assertThat(jdbc.sql("SELECT count(*) FROM brew_session WHERE owned_tea_id=:id::uuid AND status='RUNNING'").param("id",tea).query(Integer.class).single()).isZero();
    }
    private record PaidOrder(String order,String sku,String coupon){}
    private PaidOrder paidOrder(String paymentMode,String deliveryMode)throws Exception{
        var product=postJson("/api/v1/merchant/catalog","owner",Map.of("name","售后回归茶 "+UUID.randomUUID(),"teaType","红茶","skuName","100g","netContentGrams",100,"priceFen",10000,"initialStock",3),201);
        postJson("/api/v1/merchant/catalog/"+product.path("productId").asText()+"/publish","owner",Map.of(),200);
        String sku=product.path("skuId").asText();
        String campaign=postJson("/api/v1/merchant/coupons","owner",Map.of("name","售后回归满减","thresholdFen",5000,"discountFen",1000,"pointsCost",0,"totalLimit",5,"startsAt",Instant.now().minusSeconds(60),"endsAt",Instant.now().plusSeconds(3600)),200).path("id").asText();
        String coupon=postJson("/api/v1/me/coupons/"+campaign+"/claim","customer",Map.of(),200).path("id").asText();
        var quoteRequest=new LinkedHashMap<String,Object>();
        quoteRequest.put("items",List.of(Map.of("skuId",sku,"quantity",1)));quoteRequest.put("couponId",coupon);
        if("EXPRESS".equals(deliveryMode)){
            String address=postJson("/api/v1/me/addresses","customer",Map.of("recipient","验收顾客","phone","13800000000","province","四川","city","成都","district","锦江","detail","验收路1号","isDefault",false),200).path("id").asText();
            quoteRequest.put("addressId",address);
        }
        String quote=postJson("/api/v1/orders/quote","customer",quoteRequest,200).path("quoteId").asText();
        String order=postJson("/api/v1/orders","customer",Map.of("quoteId",quote,"paymentMode",paymentMode,"deliveryMode",deliveryMode),201).path("id").asText();
        assertThat(couponStatus(coupon)).isEqualTo("LOCKED");
        if("DEMO".equals(paymentMode))postJson("/api/v1/orders/"+order+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200);
        else postJson("/api/v1/orders/"+order+"/confirm-external-payment","owner",Map.of("reference",order),200);
        return new PaidOrder(order,sku,coupon);
    }
    private void ship(String order)throws Exception{postJson("/api/v1/orders/"+order+"/ship","owner",Map.of("carrier","演示快递","trackingNo",UUID.randomUUID().toString()),200);}
    private String requestRefund(String order,Long amount)throws Exception{
        var body=new LinkedHashMap<String,Object>();body.put("reason","售后回归验收");if(amount!=null)body.put("amountFen",amount);
        return postJson("/api/v1/orders/"+order+"/refunds","customer",body,201).path("id").asText();
    }
    private void completeRefund(String refund,boolean success)throws Exception{postJson("/api/v1/refunds/"+refund+"/complete","owner",Map.of("succeeded",success,"note","售后验收确认"),200);}
    private String couponStatus(String coupon){return jdbc.sql("SELECT status FROM customer_coupon WHERE id=:id::uuid").param("id",coupon).query(String.class).single();}
    private String teaStatus(String tea){return jdbc.sql("SELECT status FROM owned_tea WHERE id=:id::uuid").param("id",tea).query(String.class).single();}
    private String ownedTea(String order){return jdbc.sql("SELECT tea.id::text FROM owned_tea tea JOIN order_item item ON item.id=tea.order_item_id WHERE item.order_id=:id::uuid").param("id",order).query(String.class).single();}
    private String orderState(String order,String field){return jdbc.sql("SELECT "+field+" FROM customer_order WHERE id=:id::uuid").param("id",order).query(String.class).single();}
    private void assertRetired(String order,String tea,String plan)throws Exception{
        assertThat(orderState(order,"payment_status")).isEqualTo("REFUNDED");
        assertThat(orderState(order,"fulfillment_status")).isEqualTo("CANCELLED");
        assertThat(teaStatus(tea)).isEqualTo("ARCHIVED");
        assertThat(jdbc.sql("SELECT remaining_grams FROM owned_tea WHERE id=:id::uuid").param("id",tea).query(java.math.BigDecimal.class).single()).isZero();
        assertThat(jdbc.sql("SELECT status FROM brew_plan WHERE id=:id::uuid").param("id",plan).query(String.class).single()).isEqualTo("SUPERSEDED");
        postJson("/api/v1/me/cabinet/"+tea+"/brew-plan","customer",Map.of(),404);
        postJson("/api/v1/me/brew-sessions","customer",Map.of("ownedTeaId",tea,"planId",plan),404);
    }
    @Test void adminCanPublishPublicKnowledgeButMerchantCannotReviseIt()throws Exception{
        var created=postJson("/api/v1/admin/public-knowledge","admin",Map.of("title","公共茶文化验收资料","content","绿茶通常采用杀青、揉捻、干燥等工序。"),201);
        String id=created.path("documentId").asText(),version=created.path("versionId").asText();
        postJson("/api/v1/admin/public-knowledge/"+id+"/versions/"+version+"/approve","admin",Map.of(),200);
        postJson("/api/v1/admin/public-knowledge/"+id+"/versions/"+version+"/publish","admin",Map.of(),200);
        assertThat(jdbc.sql("SELECT s.kind FROM document d JOIN knowledge_scope s ON s.id=d.scope_id WHERE d.id=:id::uuid").param("id",id).query(String.class).single()).isEqualTo("PUBLIC");
        postJson("/api/v1/merchant/knowledge/"+id+"/versions","owner",Map.of("content","越权修改"),404);
    }
}
