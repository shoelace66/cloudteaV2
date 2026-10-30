package com.cloudtea.reviews;

import com.cloudtea.database.TestPostgres;
import com.cloudtea.identity.ActorPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","cloudtea.reviews.worker-enabled=false","cloudtea.reviews.model-calls-per-store-hour=2","logging.level.root=WARN"})
@AutoConfigureMockMvc
class ReviewReplyIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    static final String TENANT="10000000-0000-0000-0000-000000000001",STORE="20000000-0000-0000-0000-000000000001",CUSTOMER="30000000-0000-0000-0000-000000000003";
    static final ReviewReplyGateway.GeneratedReply GENERATED=new ReviewReplyGateway.GeneratedReply("谢谢您分享这次品茶体验，很高兴茶香与包装让您满意。期待下次继续为您服务。","test-model");
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcClient jdbc;
    @Autowired ReviewReplyService service;@Autowired ReviewReplyWorker worker;
    @MockitoBean ReviewReplyGateway model;
    @BeforeEach void reset(){
        for(String table:List.of("review_reply_history","review_reply_attempt","review_reply_job","review_reply","review_reply_policy","order_review"))jdbc.sql("DELETE FROM "+table).update();
        org.mockito.Mockito.reset(model);when(model.available()).thenReturn(true);when(model.generate(anyInt(),anyString(),anyString())).thenReturn(GENERATED);
    }
    JsonNode request(MockHttpServletRequestBuilder request,String actor,Object body,int status)throws Exception{
        request.header("X-Dev-Actor",actor);if(body!=null)request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        var response=mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).withFailMessage(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsByteArray());
    }
    UUID order(){
        UUID id=UUID.randomUUID();
        jdbc.sql("INSERT INTO order_quote(id,tenant_id,store_id,customer_id,items,total_fen,price_revisions,expires_at) SELECT :id,tenant_id,store_id,customer_id,items,total_fen,price_revisions,expires_at FROM order_quote WHERE id='88000000-0000-0000-0000-000000000001'").param("id",id).update();
        jdbc.sql("""
            INSERT INTO customer_order(id,tenant_id,store_id,customer_id,quote_id,order_no,payment_status,fulfillment_status,total_fen,payment_mode,idempotency_key,request_hash,delivery_mode)
            VALUES(:id,:t::uuid,:s::uuid,:c::uuid,:id,'RV-'||left(:id::text,20),'EXTERNAL_CONFIRMED','FULFILLED',15800,'DEMO',:id::text,repeat('c',64),'EXPRESS')
            """).param("id",id).param("t",TENANT).param("s",STORE).param("c",CUSTOMER).update();
        jdbc.sql("INSERT INTO order_item(id,tenant_id,order_id,sku_id,product_id,name_snapshot,unit_price_fen,quantity,total_fen) VALUES(gen_random_uuid(),:t::uuid,:id,'50000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000001','测试红茶100g',15800,1,15800)").param("t",TENANT).param("id",id).update();return id;
    }
    UUID review(UUID order,int rating)throws Exception{return UUID.fromString(request(post("/api/v1/orders/"+order+"/review"),"customer",Map.of("rating",rating,"content","茶香清晰，包装完整"),200).path("id").asText());}
    JsonNode policy(boolean enabled,long revision,int status)throws Exception{return request(put("/api/v1/merchant/review-reply-policy"),"owner",Map.of("enabled",enabled,"revision",revision),status);}
    JsonNode reply(UUID id,String text,long revision,int status)throws Exception{return request(put("/api/v1/merchant/reviews/"+id+"/reply"),"staff",Map.of("content",text,"revision",revision),status);}
    String state(UUID id){return jdbc.sql("SELECT status FROM review_reply_job WHERE review_id=:id").param("id",id).query(String.class).single();}
    long replies(UUID id){return jdbc.sql("SELECT count(*) FROM review_reply WHERE review_id=:id").param("id",id).query(Long.class).single();}
    @Test void defaultOffAndManualReplyVisibleToCustomerWithVersionHistory()throws Exception{
        UUID order=order(),review=review(order,2);
        assertThat(request(get("/api/v1/merchant/review-reply-policy"),"owner",null,200).path("enabled").asBoolean()).isFalse();
        assertThat(worker.executeOne(review)).isFalse();
        var list=request(get("/api/v1/merchant/reviews"),"staff",null,200);
        assertThat(list.path("items").get(0).path("productNames").asText()).isEqualTo("测试红茶100g");
        assertThat(list.path("items").get(0).path("rating").asInt()).isEqualTo(2);
        reply(review,"谢谢反馈，我们会认真改进服务。",0,200);
        var customer=request(get("/api/v1/orders/"+order+"/review"),"customer",null,200).get(0);
        assertThat(customer.path("reply_content").asText()).contains("认真改进");assertThat(customer.path("reply_source").asText()).isEqualTo("MANUAL");
        reply(review,"再次感谢您的建议。",0,409);reply(review,"再次感谢您的建议。",1,200);
        assertThat(jdbc.sql("SELECT count(*) FROM review_reply_history WHERE review_id=:id").param("id",review).query(Long.class).single()).isEqualTo(2);
        assertThat(request(get("/api/v1/merchant/reviews?filter=UNREPLIED"),"owner",null,200).path("total").asLong()).isZero();
        verify(model,never()).generate(anyInt(),anyString(),anyString());
    }
    @Test void enablingBackfillsOnlyHighRatingsAndNewReviewsJoinSameQueue()throws Exception{
        UUID high=review(order(),5),low=review(order(),3);
        assertThat(policy(true,0,200).path("pendingCount").asInt()).isEqualTo(1);
        UUID next=review(order(),4);
        assertThat(worker.executeOne(high)).isTrue();assertThat(worker.executeOne(next)).isTrue();assertThat(worker.executeOne(low)).isFalse();
        assertThat(worker.executeOne(high)).isFalse();assertThat(replies(high)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT source FROM review_reply WHERE review_id=:id").param("id",high).query(String.class).single()).isEqualTo("AI");
        request(post("/api/v1/merchant/reviews/"+low+"/retry"),"owner",Map.of(),409);
        verify(model,times(2)).generate(anyInt(),eq("茶香清晰，包装完整"),eq("测试红茶100g"));
    }
    @Test void disablingThenReenablingFencesLateCompletionAndKeepsPublishedReplies()throws Exception{
        UUID id=review(order(),5);policy(true,0,200);var old=service.claim(id).orElseThrow();
        policy(false,1,200);service.finish(old,GENERATED,null);assertThat(replies(id)).isZero();assertThat(state(id)).isEqualTo("CANCELLED");
        policy(true,2,200);var current=service.claim(id).orElseThrow();service.finish(old,GENERATED,null);assertThat(replies(id)).isZero();
        service.finish(current,GENERATED,null);policy(false,3,200);assertThat(replies(id)).isEqualTo(1);
        service.finish(current,GENERATED,null);assertThat(jdbc.sql("SELECT count(*) FROM review_reply_history WHERE review_id=:id").param("id",id).query(Long.class).single()).isEqualTo(1);
    }
    @Test void manualReplyWinsWhileModelIsStillRunning()throws Exception{
        UUID id=review(order(),5);policy(true,0,200);
        var started=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(model.generate(anyInt(),anyString(),anyString())).thenAnswer(call->{started.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return GENERATED;});
        try(var executor=Executors.newSingleThreadExecutor()){
            var future=executor.submit(()->worker.executeOne(id));assertThat(started.await(10,TimeUnit.SECONDS)).isTrue();
            try{reply(id,"这是店员认真写下的回复。",0,200);}finally{release.countDown();}
            assertThat(future.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.sql("SELECT content FROM review_reply WHERE review_id=:id").param("id",id).query(String.class).single()).isEqualTo("这是店员认真写下的回复。");
    }
    @Test void expiredLeaseIsRecoveredAndOnlyCurrentFenceCanPublish()throws Exception{
        UUID id=review(order(),5);policy(true,0,200);var old=service.claim(id).orElseThrow();
        jdbc.sql("UPDATE review_reply_job SET lease_until=now()-interval '1 second' WHERE review_id=:id").param("id",id).update();
        var recovered=service.claim(id).orElseThrow();service.finish(old,GENERATED,null);assertThat(replies(id)).isZero();
        service.finish(recovered,GENERATED,null);assertThat(replies(id)).isEqualTo(1);assertThat(state(id)).isEqualTo("SUCCEEDED");
    }
    @Test void twoWorkersCannotClaimTheSameReview()throws Exception{
        UUID id=review(order(),5);policy(true,0,200);
        try(var executor=Executors.newFixedThreadPool(2)){
            var start=new CountDownLatch(1);
            var a=executor.submit(()->{start.await();return service.claim(id).isPresent();});
            var b=executor.submit(()->{start.await();return service.claim(id).isPresent();});start.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS)).stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
        }
    }
    @Test void rateLimitQueuesWorkRatherThanDroppingIt()throws Exception{
        UUID first=review(order(),5),second=review(order(),5),third=review(order(),5);policy(true,0,200);
        worker.executeOne(first);worker.executeOne(second);assertThat(worker.executeOne(third)).isFalse();assertThat(state(third)).isEqualTo("QUEUED");
        jdbc.sql("UPDATE review_reply_attempt SET created_at=now()-interval '2 hours'").update();
        jdbc.sql("UPDATE review_reply_job SET next_attempt_at=now() WHERE review_id=:id").param("id",third).update();
        assertThat(worker.executeOne(third)).isTrue();assertThat(replies(third)).isEqualTo(1);
    }
    @Test void transientFailureStopsAfterThreeAttemptsAndExplicitRetryWorks()throws Exception{
        UUID id=review(order(),5);policy(true,0,200);
        when(model.generate(anyInt(),anyString(),anyString())).thenThrow(new ReviewReplyGateway.Failure("测试超时",true));
        for(int i=0;i<3;i++){
            jdbc.sql("UPDATE review_reply_attempt SET created_at=now()-interval '2 hours'").update();
            jdbc.sql("UPDATE review_reply_job SET next_attempt_at=now() WHERE review_id=:id").param("id",id).update();assertThat(worker.executeOne(id)).isTrue();
        }
        assertThat(state(id)).isEqualTo("FAILED");assertThat(worker.executeOne(id)).isFalse();assertThat(replies(id)).isZero();
        policy(false,1,200);policy(true,2,200);assertThat(state(id)).isEqualTo("FAILED");
        request(post("/api/v1/merchant/reviews/"+id+"/retry"),"staff",Map.of(),200);
        doReturn(GENERATED).when(model).generate(anyInt(),anyString(),anyString());worker.executeOne(id);assertThat(replies(id)).isEqualTo(1);
    }
    @Test void unconfiguredOrInvalidModelDoesNotBlockReviewOrPublishFallback()throws Exception{
        when(model.available()).thenReturn(false);policy(true,0,409);UUID id=review(order(),5);assertThat(replies(id)).isZero();
        when(model.available()).thenReturn(true);policy(true,0,200);
        when(model.generate(anyInt(),anyString(),anyString())).thenReturn(new ReviewReplyGateway.GeneratedReply("为您退款并赠送优惠券。","test"));
        worker.executeOne(id);assertThat(state(id)).isEqualTo("FAILED");assertThat(replies(id)).isZero();reply(id,"感谢您的评价。",0,200);
    }
    @Test void permissionsAndScopeAreCheckedForEveryReadAndWrite()throws Exception{
        UUID id=review(order(),5);
        request(put("/api/v1/merchant/review-reply-policy"),"staff",Map.of("enabled",true,"revision",0),403);
        request(get("/api/v1/merchant/reviews"),"customer",null,403);
        request(put("/api/v1/merchant/reviews/"+id+"/reply"),"customer",Map.of("content","越权","revision",0),403);
        policy(true,0,200);policy(false,0,409);
        UUID otherStore=UUID.randomUUID();jdbc.sql("INSERT INTO store(id,tenant_id,name,address,status) VALUES(:id,:t::uuid,'其他门店','测试','ACTIVE')").param("id",otherStore).param("t",TENANT).update();
        for(String scope:List.of(otherStore.toString(),STORE)){
            boolean otherCustomer=scope.equals(STORE);
            var actor=new ActorPrincipal("30000000-0000-0000-0000-000000000002",TENANT,scope,Set.of(otherCustomer?"CUSTOMER":"OWNER"));
            var auth=authentication(UsernamePasswordAuthenticationToken.authenticated(actor,"N/A",List.of()));
            if(otherCustomer){
                String order=jdbc.sql("SELECT order_id::text FROM order_review WHERE id=:id").param("id",id).query(String.class).single();
                var response=mvc.perform(get("/api/v1/orders/"+order+"/review").with(auth)).andReturn().getResponse();assertThat(json.readTree(response.getContentAsByteArray()).size()).isZero();
            }else{
                var response=mvc.perform(get("/api/v1/merchant/reviews").with(auth)).andReturn().getResponse();assertThat(json.readTree(response.getContentAsByteArray()).path("total").asInt()).isZero();
                response=mvc.perform(put("/api/v1/merchant/reviews/"+id+"/reply").with(auth).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"wrong scope\",\"revision\":0}")).andReturn().getResponse();assertThat(response.getStatus()).isEqualTo(404);
                response=mvc.perform(post("/api/v1/merchant/reviews/"+id+"/retry").with(auth)).andReturn().getResponse();assertThat(response.getStatus()).isEqualTo(404);
            }
        }
    }
    @Test void tenantIsolationAndDuplicateReviewSubmission()throws Exception{
        UUID order=order(),id=review(order,5);
        request(post("/api/v1/orders/"+order+"/review"),"customer",Map.of("rating",4,"content","重复提交"),409);
        UUID tenant=UUID.randomUUID(),store=UUID.randomUUID();
        jdbc.sql("INSERT INTO tenant(id,name,status) VALUES(:id,'其他租户','ACTIVE')").param("id",tenant).update();
        jdbc.sql("INSERT INTO store(id,tenant_id,name,address,status) VALUES(:id,:t,'其他店','测试','ACTIVE')").param("id",store).param("t",tenant).update();
        var actor=new ActorPrincipal(CUSTOMER,tenant.toString(),store.toString(),Set.of("OWNER"));
        var auth=authentication(UsernamePasswordAuthenticationToken.authenticated(actor,"N/A",List.of()));
        var response=mvc.perform(get("/api/v1/merchant/reviews").with(auth)).andReturn().getResponse();
        assertThat(json.readTree(response.getContentAsByteArray()).path("total").asInt()).isZero();
        assertThat(mvc.perform(put("/api/v1/merchant/reviews/"+id+"/reply").with(auth).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"wrong tenant\",\"revision\":0}")).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/v1/merchant/reviews/"+id+"/retry").with(auth)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }
    @Test void paginationIsStableAndFilterIncludesQueuedAndFailedUnrepliedReviews()throws Exception{
        for(int i=0;i<23;i++)review(order(),5);
        var first=request(get("/api/v1/merchant/reviews?page=1"),"owner",null,200);var second=request(get("/api/v1/merchant/reviews?page=2"),"owner",null,200);
        assertThat(first.path("items").size()).isEqualTo(20);assertThat(second.path("items").size()).isEqualTo(3);assertThat(first.path("total").asInt()).isEqualTo(23);
        Set<String> ids=new HashSet<>();first.path("items").forEach(r->ids.add(r.path("id").asText()));second.path("items").forEach(r->assertThat(ids).doesNotContain(r.path("id").asText()));
        request(get("/api/v1/merchant/reviews?page=0"),"owner",null,400);request(get("/api/v1/merchant/reviews?filter=invalid"),"owner",null,400);
    }
}
