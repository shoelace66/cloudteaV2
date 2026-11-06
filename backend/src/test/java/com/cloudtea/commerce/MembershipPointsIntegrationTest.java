package com.cloudtea.commerce;

import com.cloudtea.database.TestPostgres;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","logging.level.root=WARN"})
@AutoConfigureMockMvc
class MembershipPointsIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    static final String TENANT="10000000-0000-0000-0000-000000000001",CUSTOMER="30000000-0000-0000-0000-000000000003";
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcClient jdbc;@Autowired PointsService points;@Autowired PlatformTransactionManager transactions;
    @BeforeEach void emptyWallet(){
        jdbc.sql("DELETE FROM points_ledger WHERE tenant_id=:t::uuid AND customer_id=:c::uuid").param("t",TENANT).param("c",CUSTOMER).update();
        jdbc.sql("DELETE FROM points_order_projection WHERE tenant_id=:t::uuid AND customer_id=:c::uuid").param("t",TENANT).param("c",CUSTOMER).update();
        jdbc.sql("DELETE FROM membership WHERE tenant_id=:t::uuid AND customer_id=:c::uuid").param("t",TENANT).param("c",CUSTOMER).update();
    }
    JsonNode postJson(String url,String actor,Object data,int status)throws Exception{
        var result=mvc.perform(post(url).header("X-Dev-Actor",actor).header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data))).andReturn();
        assertThat(result.getResponse().getStatus()).withFailMessage(result.getResponse().getContentAsString()).isEqualTo(status);return json.readTree(result.getResponse().getContentAsByteArray());
    }
    JsonNode summary()throws Exception{return json.readTree(mvc.perform(get("/api/v1/me/membership").header("X-Dev-Actor","customer")).andReturn().getResponse().getContentAsByteArray());}
    JsonNode checkIn()throws Exception{return postJson("/api/v1/me/points/check-in","customer",Map.of(),200);}
    String campaign(int cost)throws Exception{return postJson("/api/v1/merchant/coupons","owner",Map.of("name","积分测试 "+UUID.randomUUID(),"thresholdFen",0,"discountFen",100,"pointsCost",cost,"totalLimit",2,"startsAt",Instant.now().minusSeconds(30),"endsAt",Instant.now().plusSeconds(3600)),200).path("id").asText();}
    List<Integer> race(String...urls)throws Exception{
        try(var pool=Executors.newFixedThreadPool(urls.length)){
            var gate=new CountDownLatch(1);var futures=new ArrayList<Future<Integer>>();
            for(String url:urls)futures.add(pool.submit(()->{gate.await();return mvc.perform(post(url).header("X-Dev-Actor","customer")).andReturn().getResponse().getStatus();}));
            gate.countDown();var results=new ArrayList<Integer>();for(var future:futures)results.add(future.get(15,TimeUnit.SECONDS));return results;
        }
    }
    long count(String reason){return jdbc.sql("SELECT count(*) FROM points_ledger WHERE customer_id=:c::uuid AND reason=:r").param("c",CUSTOMER).param("r",reason).query(Long.class).single();}

    @Test void demoPaymentImmediatelyUpgradesAtThresholdsAndRefundsDowngradeWithoutMintingPoints()throws Exception{
        String first=order(49999,"DEMO");
        assertThat(summary().path("growthFen").asLong()).isZero();
        postJson("/api/v1/orders/"+first+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200);
        assertThat(summary().path("growthFen").asLong()).isEqualTo(49999);
        assertThat(summary().path("level").asText()).isEqualTo("TEA_FRIEND");
        assertThat(summary().path("remainingGrowthFen").asLong()).isEqualTo(1);
        String second=order(1,"DEMO");
        postJson("/api/v1/orders/"+second+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200);
        assertThat(summary().path("level").asText()).isEqualTo("TEA_REGULAR");
        String third=order(150000,"DEMO");
        postJson("/api/v1/orders/"+third+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200);
        assertThat(summary().path("growthFen").asLong()).isEqualTo(200000);
        assertThat(summary().path("demoGrowthFen").asLong()).isEqualTo(200000);
        assertThat(summary().path("verifiedGrowthFen").asLong()).isZero();
        assertThat(summary().path("level").asText()).isEqualTo("TEA_MASTER");
        assertThat(summary().path("status").asText()).isEqualTo("ACTIVE");
        postJson("/api/v1/orders/"+first+"/fulfill","owner",Map.of(),200);
        assertThat(summary().path("growthFen").asLong()).isEqualTo(200000);
        refund(third,150000);refund(second,1);
        assertThat(summary().path("growthFen").asLong()).isEqualTo(49999);
        assertThat(summary().path("level").asText()).isEqualTo("TEA_FRIEND");
        refund(first,9999);
        assertThat(summary().path("demoGrowthFen").asLong()).isEqualTo(40000);
        refund(first,40000);
        assertThat(summary().path("growthFen").asLong()).isZero();
        assertThat(summary().path("pointsBalance").asLong()).isZero();
        assertThat(summary().path("adjustmentDebt").asLong()).isZero();
        assertThat(count("ORDER_FULFILLED")).isZero();
    }
    @Test void failedCancelledUnverifiedAndReplayedDemoPaymentsCannotInflateGrowth()throws Exception{
        String failed=order(100000,"DEMO"),cancelled=order(100000,"DEMO");
        postJson("/api/v1/orders/"+failed+"/demo-payment","customer",Map.of("outcome","FAILED"),200);
        postJson("/api/v1/orders/"+cancelled+"/demo-payment","customer",Map.of("outcome","CANCELLED"),200);
        new TransactionTemplate(transactions).executeWithoutResult(s->points.reconcile(TENANT,UUID.fromString(failed),"NO_EVIDENCE",null));
        assertThat(summary().path("growthFen").asLong()).isZero();
        String key=UUID.randomUUID().toString();
        for(int i=0;i<2;i++)assertThat(mvc.perform(post("/api/v1/orders/"+failed+"/demo-payment")
                .header("X-Dev-Actor","customer").header("Idempotency-Key",key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\":\"SUCCESS\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(summary().path("growthFen").asLong()).isEqualTo(100000);
        assertThat(summary().path("pointsBalance").asLong()).isZero();
    }
    @Test void concurrentDemoPaymentsAccumulateOnceAndDoNotDependOnFulfillment()throws Exception{
        String first=order(100000,"DEMO"),second=order(100000,"DEMO");
        try(var pool=Executors.newFixedThreadPool(2)){
            var one=pool.submit(()->postJson("/api/v1/orders/"+first+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200));
            var two=pool.submit(()->postJson("/api/v1/orders/"+second+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200));
            one.get(15,TimeUnit.SECONDS);two.get(15,TimeUnit.SECONDS);
        }
        assertThat(summary().path("growthFen").asLong()).isEqualTo(200000);
        assertThat(summary().path("level").asText()).isEqualTo("TEA_MASTER");
        assertThat(summary().path("pointsBalance").asLong()).isZero();
    }
    @Test void newCustomerCanCheckInExactlyOnceUnderConcurrentRequests()throws Exception{
        assertThat(summary().path("pointsBalance").asLong()).isZero();assertThat(summary().path("status").asText()).isEqualTo("NOT_JOINED");
        assertThat(race(Collections.nCopies(8,"/api/v1/me/points/check-in").toArray(String[]::new))).containsOnly(200);
        var account=summary();assertThat(account.path("pointsBalance").asLong()).isEqualTo(5);assertThat(account.path("growthFen").asLong()).isZero();
        assertThat(account.path("checkedInToday").asBoolean()).isTrue();assertThat(account.path("levelText").asText()).isEqualTo("茶友");assertThat(count("DAILY_CHECK_IN")).isEqualTo(1);
        assertThat(checkIn().path("replayed").asBoolean()).isTrue();assertThat(summary().path("pointsBalance").asLong()).isEqualTo(5);
    }
    @Test void checkInOffsetsRefundDebtAndDisabledAccountsCannotCheckInOrExchange()throws Exception{
        checkIn();jdbc.sql("DELETE FROM points_ledger WHERE customer_id=:c::uuid").param("c",CUSTOMER).update();
        jdbc.sql("UPDATE membership SET points_balance=0,points_adjustment_debt=7 WHERE customer_id=:c::uuid").param("c",CUSTOMER).update();
        var result=checkIn();assertThat(result.path("balanceAdded").asLong()).isZero();assertThat(result.path("debtOffset").asLong()).isEqualTo(5);assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(2);
        checkIn();assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(2);
        jdbc.sql("UPDATE membership SET status='DISABLED',points_balance=100,points_adjustment_debt=0 WHERE customer_id=:c::uuid").param("c",CUSTOMER).update();
        postJson("/api/v1/me/points/check-in","customer",Map.of(),409);
        postJson("/api/v1/me/coupons/"+campaign(5)+"/claim","customer",Map.of(),409);
        assertThat(summary().path("pointsBalance").asLong()).isEqualTo(100);
    }
    @Test void duplicateExchangeChargesOnceAndExpiredReplayReturnsOriginalCoupon()throws Exception{
        checkIn();String id=campaign(5),url="/api/v1/me/coupons/"+id+"/claim";
        assertThat(race(url,url,url,url)).containsOnly(200);assertThat(summary().path("pointsBalance").asLong()).isZero();assertThat(count("COUPON_EXCHANGE")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT issued FROM coupon_campaign WHERE id=:id::uuid").param("id",id).query(Integer.class).single()).isEqualTo(1);
        String original=postJson(url,"customer",Map.of(),200).path("id").asText();
        jdbc.sql("UPDATE coupon_campaign SET status='ENDED' WHERE id=:id::uuid").param("id",id).update();
        var replay=postJson(url,"customer",Map.of(),200);assertThat(replay.path("id").asText()).isEqualTo(original);assertThat(replay.path("replayed").asBoolean()).isTrue();assertThat(count("COUPON_EXCHANGE")).isEqualTo(1);
    }
    @Test void competingExchangesCannotOverdrawAndInsufficientClaimsDoNotUseSupply()throws Exception{
        checkIn();String first=campaign(5),second=campaign(5);
        assertThat(race("/api/v1/me/coupons/"+first+"/claim","/api/v1/me/coupons/"+second+"/claim")).containsExactlyInAnyOrder(200,409);
        assertThat(summary().path("pointsBalance").asLong()).isZero();assertThat(count("COUPON_EXCHANGE")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT sum(issued) FROM coupon_campaign WHERE id IN(:a::uuid,:b::uuid)").param("a",first).param("b",second).query(Integer.class).single()).isEqualTo(1);
        postJson("/api/v1/me/coupons/"+campaign(0)+"/claim","customer",Map.of(),200);assertThat(count("COUPON_EXCHANGE")).isEqualTo(1);
    }
    String order(long amount,String mode)throws Exception{return order(amount,mode,null);}
    String order(long amount,String mode,String coupon)throws Exception{
        var product=postJson("/api/v1/merchant/catalog","owner",Map.of("name","积分成长茶","teaType","红茶","skuName","茶100g","netContentGrams",100,"priceFen",amount,"initialStock",1),201);
        postJson("/api/v1/merchant/catalog/"+product.path("productId").asText()+"/publish","owner",Map.of(),200);
        var input=new HashMap<String,Object>();input.put("items",List.of(Map.of("skuId",product.path("skuId").asText(),"quantity",1)));if(coupon!=null)input.put("couponId",coupon);
        String quote=postJson("/api/v1/orders/quote","customer",input,200).path("quoteId").asText();
        return postJson("/api/v1/orders","customer",Map.of("quoteId",quote,"paymentMode",mode),201).path("id").asText();
    }
    void fulfill(String order)throws Exception{postJson("/api/v1/orders/"+order+"/confirm-external-payment","owner",Map.of("reference",order),200);postJson("/api/v1/orders/"+order+"/fulfill","owner",Map.of(),200);}
    void refund(String order,long amount)throws Exception{
        String id=postJson("/api/v1/orders/"+order+"/refunds","customer",Map.of("amountFen",amount,"reason","积分回归退款"),201).path("id").asText();
        postJson("/api/v1/refunds/"+id+"/approve","owner",Map.of(),200);postJson("/api/v1/refunds/"+id+"/complete","owner",Map.of("succeeded",true,"channelReference",id,"note","已核验"),200);
    }
    @Test void fullRefundReturnsOnlyTheSameValidExchangedCouponAndNeverBothCouponAndExchangePoints()throws Exception{
        checkIn();String campaign=campaign(5);
        String coupon=postJson("/api/v1/me/coupons/"+campaign+"/claim","customer",Map.of(),200).path("id").asText();
        String paid=order(10000,"EXTERNAL_CASHIER",coupon);fulfill(paid);
        refund(paid,9900);assertThat(summary().path("pointsBalance").asLong()).isZero();assertThat(summary().path("adjustmentDebt").asLong()).isZero();
        assertThat(jdbc.sql("SELECT status FROM customer_coupon WHERE id=:id::uuid").param("id",coupon).query(String.class).single()).isEqualTo("AVAILABLE");
        assertThat(postJson("/api/v1/me/coupons/"+campaign+"/claim","customer",Map.of(),200).path("id").asText()).isEqualTo(coupon);assertThat(count("COUPON_EXCHANGE")).isEqualTo(1);
        String reused=order(10000,"EXTERNAL_CASHIER",coupon);fulfill(reused);
        jdbc.sql("UPDATE coupon_campaign SET status='ENDED' WHERE id=:id::uuid").param("id",campaign).update();
        refund(reused,9900);assertThat(summary().path("pointsBalance").asLong()).isZero();assertThat(count("COUPON_EXCHANGE")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT status FROM customer_coupon WHERE id=:id::uuid").param("id",coupon).query(String.class).single()).isEqualTo("USED");
    }
    @Test void verifiedGrowthSurvivesSpendingPointsAndCumulativeRefundsDowngradeWithoutDoubleReversal()throws Exception{
        String real=order(50000,"EXTERNAL_CASHIER");fulfill(real);
        assertThat(summary().path("growthFen").asLong()).isEqualTo(50000);assertThat(summary().path("level").asText()).isEqualTo("TEA_REGULAR");
        postJson("/api/v1/me/coupons/"+campaign(450)+"/claim","customer",Map.of(),200);
        assertThat(summary().path("pointsBalance").asLong()).isEqualTo(50);assertThat(summary().path("level").asText()).isEqualTo("TEA_REGULAR");
        refund(real,100);assertThat(summary().path("growthFen").asLong()).isEqualTo(49900);assertThat(summary().path("level").asText()).isEqualTo("TEA_FRIEND");
        refund(real,24900);assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(200);
        refund(real,25000);assertThat(summary().path("growthFen").asLong()).isZero();assertThat(summary().path("pointsBalance").asLong()).isZero();assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(450);
        new TransactionTemplate(transactions).executeWithoutResult(s->points.reconcile(TENANT,UUID.fromString(real),"REPLAY_AFTER_REFUND",null));
        assertThat(count("REFUND_REVERSAL")).isEqualTo(3);assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(450);
        checkIn();assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(445);
        String demo=order(300000,"DEMO");fulfill(demo);assertThat(summary().path("growthFen").asLong()).isEqualTo(300000);assertThat(summary().path("adjustmentDebt").asLong()).isEqualTo(445);
    }
    @Test void concurrentRealOrdersAccumulateGrowthAndMissingPaymentEvidenceCannotAward()throws Exception{
        String first=order(100000,"EXTERNAL_CASHIER"),second=order(100000,"EXTERNAL_CASHIER");
        for(String id:List.of(first,second))postJson("/api/v1/orders/"+id+"/confirm-external-payment","owner",Map.of("reference",id),200);
        try(var pool=Executors.newFixedThreadPool(2)){
            var one=pool.submit(()->postJson("/api/v1/orders/"+first+"/fulfill","owner",Map.of(),200));
            var two=pool.submit(()->postJson("/api/v1/orders/"+second+"/fulfill","owner",Map.of(),200));one.get(15,TimeUnit.SECONDS);two.get(15,TimeUnit.SECONDS);
        }
        assertThat(summary().path("growthFen").asLong()).isEqualTo(200000);assertThat(summary().path("pointsBalance").asLong()).isEqualTo(2000);assertThat(summary().path("level").asText()).isEqualTo("TEA_MASTER");
        String unverified=order(900000,"EXTERNAL_CASHIER");jdbc.sql("UPDATE customer_order SET fulfillment_status='FULFILLED' WHERE id=:id::uuid").param("id",unverified).update();
        new TransactionTemplate(transactions).executeWithoutResult(s->points.reconcile(TENANT,UUID.fromString(unverified),"INVALID_EVIDENCE",null));
        assertThat(summary().path("growthFen").asLong()).isEqualTo(200000);assertThat(summary().path("pointsBalance").asLong()).isEqualTo(2000);
    }
}
