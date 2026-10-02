package com.cloudtea.merchantworkflow;

import com.cloudtea.database.TestPostgres;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.marketing.MarketingMediaService;
import com.cloudtea.marketing.PublicPromotionService;
import com.cloudtea.marketing.MarketingAttributionService;
import com.cloudtea.marketing.MarketingReleaseService;
import com.cloudtea.marketing.MarketingMetricsService;
import com.cloudtea.marketing.MarketingCopyGateway;
import com.cloudtea.marketing.PosterRenderer;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.sha;

/** Real PostgreSQL and HTTP filters, with paid models disabled. No encompassing transaction around workers. */
@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=false","cloudtea.merchant-workflow.enabled=true",
    "cloudtea.merchant-workflow.worker-enabled=false","cloudtea.ai.enabled=false","cloudtea.ai.worker.initial-delay-ms=600000",
    "cloudtea.customer-agent.worker-enabled=false","cloudtea.agent.embedding.enabled=false","logging.level.root=WARN",
    "cloudtea.marketing.public-enabled=true","cloudtea.marketing.event-signing-key=integration-test-only-signing-key-not-for-production"})
@AutoConfigureMockMvc
@EnabledIfSystemProperty(named="cloudtea.test.jdbc-url",matches=".+")
class MerchantWorkflowIntegrationTest {
    static final TestPostgres postgres=new TestPostgres();
    static final String TENANT="10000000-0000-0000-0000-000000000001",STORE="20000000-0000-0000-0000-000000000001";
    static final String OWNER="30000000-0000-0000-0000-000000000001",STAFF="30000000-0000-0000-0000-000000000002";
    static final Path assets=temp();
    @Autowired MockMvc mvc;@Autowired JdbcClient jdbc;@Autowired ObjectMapper json;@Autowired WorkflowWorker worker;
    @Autowired WorkflowApplicationService service;@Autowired MarketingMediaService media;
    @Autowired PublicPromotionService promotions;@Autowired MarketingAttributionService attribution;@Autowired MarketingReleaseService releases;@Autowired MarketingMetricsService metrics;
    @MockitoSpyBean MarketingCopyGateway copyGateway;
    @MockitoSpyBean PosterRenderer posterRenderer;
    String owner,staff;
    static Path temp(){try{return Files.createTempDirectory("cloudtea-launch-test-");}catch(Exception ex){throw new IllegalStateException(ex);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){
        registry.add("spring.datasource.url",postgres::getJdbcUrl);registry.add("spring.datasource.username",postgres::getUsername);registry.add("spring.datasource.password",postgres::getPassword);
        registry.add("cloudtea.marketing.asset-directory",assets::toString);
        registry.add("cloudtea.marketing.font-path",()->System.getProperty("cloudtea.test.font-path","fonts/NotoSansCJKsc-Regular.otf"));
    }
    @BeforeEach void credentials(){reset(copyGateway,posterRenderer);owner=token(OWNER);staff=token(STAFF);}
    String token(String user){
        return token(user,TENANT,STORE);
    }
    String token(String user,String tenant,String store){
        String token=UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO business_session(id,user_id,tenant_id,store_id,token_hash,client_type,expires_at) VALUES(:id,:u::uuid,:t::uuid,:s::uuid,:h,'WEB',now()+interval '1 hour')")
            .param("id",UUID.randomUUID()).param("u",user).param("t",tenant).param("s",store).param("h",sha(token.getBytes(java.nio.charset.StandardCharsets.UTF_8))).update();return token;
    }
    ObjectNode draft(boolean marketing){
        ObjectNode d=json.createObjectNode();d.put("sourceText","商家确认的合成测试商品");d.putArray("sourceFileIds");d.putArray("imageAssetIds");
        var p=d.putObject("product");p.put("name","工作流测试乌龙").put("teaType","乌龙茶").put("skuName","标准罐装").put("netContentGrams","100.00")
            .put("priceFen",12800).put("initialStock",20).put("description","日常喝茶的新选择").putNull("originClaim");p.putArray("flavorTags");
        d.putObject("knowledge").put("title","测试乌龙说明").put("content","本品为乌龙茶，适合按个人口味冲泡。").putObject("facts");
        d.putArray("confirmedFactKeys").add("productName").add("teaType").add("netContentGrams").add("priceFen");
        var channels=d.putObject("marketing").put("goal","新品介绍").put("tone","温和").putArray("channels");
        if(marketing)channels.add("MINIPROGRAM").add("WECHAT_MOMENTS").add("SOCIAL_GENERIC");return d;
    }
    JsonNode post(String path,String token,String key,Object body,int status)throws Exception{
        var r=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/merchant/workflows"+path).header("Authorization","Bearer "+token).header("Idempotency-Key",key)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn();
        assertThat(r.getResponse().getStatus()).withFailMessage(r.getResponse().getContentAsString()).isEqualTo(status);return json.readTree(r.getResponse().getContentAsByteArray());
    }
    JsonNode create(ObjectNode d)throws Exception{return post("/runs",staff,UUID.randomUUID().toString(),Map.of("templateKey","PRODUCT_LAUNCH_V1","templateVersion",1,"draft",d),201);}
    JsonNode getRun(String id)throws Exception{
        var r=mvc.perform(get("/api/v1/merchant/workflows/runs/"+id).header("Authorization","Bearer "+owner)).andReturn();
        assertThat(r.getResponse().getStatus()).withFailMessage(r.getResponse().getContentAsString()).isEqualTo(200);return json.readTree(r.getResponse().getContentAsByteArray());
    }
    JsonNode prepare(JsonNode r)throws Exception{
        String id=r.path("id").asText();post("/runs/"+id+"/prepare",staff,UUID.randomUUID().toString(),Map.of("expectedRevision",r.path("revision").asLong()),202);
        for(int i=0;i<20&&worker.executeOne(UUID.fromString(id));i++){}
        var done=getRun(id);assertThat(done.path("status").asText()).withFailMessage(done.toPrettyString()).isEqualTo("WAITING_INPUT");return done;
    }
    JsonNode submit(JsonNode r,boolean site)throws Exception{
        List<String> selected=new ArrayList<>();r.path("creatives").forEach(c->{if(c.path("state").asText().equals("READY"))selected.add(c.path("id").asText());});
        Map<String,Object> pub=new LinkedHashMap<>();pub.put("siteEnabled",site);pub.put("slots",site?List.of("HOME_HERO","HOME_NEW"):List.of());pub.put("startsAt",null);pub.put("endsAt",site?java.time.Instant.now().plusSeconds(86400).toString():null);pub.put("priority",50);
        return post("/runs/"+r.path("id").asText()+"/submit",staff,UUID.randomUUID().toString(),Map.of("expectedRevision",r.path("revision").asLong(),"selectedCreativeIds",selected,"publication",pub),200);
    }
    Map<String,Object> reviewBody(JsonNode r){return Map.of("expectedRevision",r.path("revision").asLong(),"reviewId",r.path("review").path("id").asText(),"snapshotHash",r.path("review").path("snapshotHash").asText(),"decision","APPROVE","reason","");}
    @Test void homeHeroReturnsThreeSortedLivePromotionsAndSkipsExpiredOnes()throws Exception{
        BufferedImage image=new BufferedImage(400,500,BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();graphics.setColor(new Color(220,230,210));graphics.fillRect(0,0,400,500);graphics.dispose();
        var bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);
        var actor=new ActorPrincipal(STAFF,TENANT,STORE,Set.of("STAFF"));
        var upload=media.uploadImage(actor,"carousel-"+UUID.randomUUID(),new MockMultipartFile("file","carousel-fixture.png","image/png",bytes.toByteArray()));
        List<String> campaigns=new ArrayList<>(),releaseIds=new ArrayList<>();
        for(int index=0;index<4;index++){
            var d=draft(true);d.withArray("imageAssetIds").add(upload.body().get("id").toString());
            d.withObject("marketing").putArray("channels").add("MINIPROGRAM");
            var run=submit(prepare(create(d)),true);
            var approved=post("/runs/"+run.path("id").asText()+"/review",owner,UUID.randomUUID().toString(),reviewBody(run),200);
            campaigns.add(approved.path("artifacts").path("campaignId").asText());
            String release=approved.path("result").path("releaseId").asText();releaseIds.add(release);
            jdbc.sql("UPDATE campaign_placement SET priority=:priority WHERE release_id=:id::uuid AND slot='HOME_HERO'")
                .param("priority",90+index).param("id",release).update();
        }
        JsonNode first=json.valueToTree(promotions.list(UUID.fromString(STORE),"HOME_HERO")).path("items");
        assertThat(first.size()).isEqualTo(3);
        assertThat(first.findValuesAsText("campaignId")).containsExactly(campaigns.get(3),campaigns.get(2),campaigns.get(1));
        for(var item:first){assertThat(item.path("slot").asText()).isEqualTo("HOME_HERO");assertThat(item.path("displayToken").asText()).isNotBlank();}
        jdbc.sql("UPDATE campaign_placement SET starts_at=now()-interval '2 days',ends_at=now()-interval '1 day' WHERE release_id=:id::uuid")
            .param("id",releaseIds.get(3)).update();
        JsonNode afterExpiry=json.valueToTree(promotions.list(UUID.fromString(STORE),"HOME_HERO")).path("items");
        assertThat(afterExpiry.findValuesAsText("campaignId")).containsExactly(campaigns.get(2),campaigns.get(1),campaigns.get(0));
    }
    @Test void productOnlyAtomicPublishIdempotencyAndStaffBoundary()throws Exception{
        var r=prepare(create(draft(false)));String id=r.path("id").asText(),product=r.path("artifacts").path("productId").asText();
        assertThat(jdbc.sql("SELECT status FROM product WHERE id=:id::uuid").param("id",product).query(String.class).single()).isEqualTo("DRAFT");
        var preparedAgain=prepare(r);assertThat(preparedAgain.path("artifacts")).isEqualTo(r.path("artifacts"));
        r=submit(preparedAgain,false);var body=reviewBody(r);
        post("/runs/"+id+"/review",staff,"staff-review",body,403);
        var approved=post("/runs/"+id+"/review",owner,"approve",body,200);
        assertThat(approved.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(post("/runs/"+id+"/review",owner,"approve",body,200)).isEqualTo(approved);
        assertThat(jdbc.sql("SELECT status FROM product WHERE id=:id::uuid").param("id",product).query(String.class).single()).isEqualTo("PUBLISHED");
        assertThat(jdbc.sql("SELECT count(*) FROM stock_ledger WHERE sku_id=:id::uuid").param("id",r.path("artifacts").path("skuId").asText()).query(Integer.class).single()).isEqualTo(1);
        var revision=post("/runs/"+id+"/revisions",staff,"revision",Map.of("expectedRevision",approved.path("revision").asLong()),201);
        assertThat(revision.path("mode").asText()).isEqualTo("REFRESH_MARKETING");assertThat(revision.path("artifacts").path("productId").asText()).isEqualTo(product);
        post("/runs/"+id+"/revisions",owner,"second",Map.of("expectedRevision",approved.path("revision").asLong()),409);
    }
    @Test void sourceChangeRejectsFrozenReviewAndRefreshRequiresConfirmation()throws Exception{
        var r=submit(prepare(create(draft(false))),false);String id=r.path("id").asText();
        jdbc.sql("UPDATE sku SET price_fen=price_fen+100,revision=revision+1 WHERE id=:id::uuid").param("id",r.path("artifacts").path("skuId").asText()).update();
        var error=post("/runs/"+id+"/review",owner,"old",reviewBody(r),409);assertThat(error.path("error").path("code").asText()).isEqualTo("RESOURCE_CHANGED");
        assertThat(jdbc.sql("SELECT status FROM product WHERE id=:id::uuid").param("id",r.path("artifacts").path("productId").asText()).query(String.class).single()).isEqualTo("DRAFT");
        var refreshed=post("/runs/"+id+"/refresh-source",owner,"refresh",Map.of("expectedRevision",r.path("revision").asLong()),200);
        assertThat(refreshed.path("draft").path("confirmedFactKeys").isEmpty()).isTrue();assertThat(refreshed.path("draft").path("product").path("priceFen").asLong()).isEqualTo(12900);
        post("/runs/"+id+"/review",owner,"stale-review",reviewBody(r),409);
    }
    @Test void allThreeTemplateChannelsRenderAndPublish()throws Exception{
        assertThat(Files.exists(Path.of(System.getProperty("cloudtea.test.font-path","fonts/NotoSansCJKsc-Regular.otf")))).as("Bundled Chinese font").isTrue();
        BufferedImage image=new BufferedImage(400,500,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(new Color(235,229,207));g.fillRect(0,0,400,500);g.setColor(new Color(32,89,70));g.fillRect(120,90,160,320);g.dispose();var bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);
        var actor=new ActorPrincipal(STAFF,TENANT,STORE,Set.of("STAFF"));var upload=media.uploadImage(actor,"image-"+UUID.randomUUID(),new MockMultipartFile("file","synthetic-fixture.png","image/png",bytes.toByteArray()));
        var d=draft(true);d.withArray("imageAssetIds").add(upload.body().get("id").toString());var r=prepare(create(d));
        assertThat(r.path("creatives").size()).withFailMessage(r.toPrettyString()).isEqualTo(3);
        for(var creative:r.path("creatives")){assertThat(creative.path("state").asText()).withFailMessage(r.toPrettyString()).isEqualTo("READY");assertThat(creative.path("generationMode").asText()).isEqualTo("TEMPLATE");}
        r=submit(r,true);var approved=post("/runs/"+r.path("id").asText()+"/review",owner,"approve-render",reviewBody(r),200);
        assertThat(approved.path("result").path("site").asText()).isEqualTo("LIVE");
        assertThat(approved.path("result").path("WECHAT_MOMENTS").asText()).isEqualTo("EXPORT_READY");
        assertThat(jdbc.sql("SELECT count(*) FROM campaign_placement WHERE release_id=:id::uuid").param("id",approved.path("result").path("releaseId").asText()).query(Integer.class).single()).isEqualTo(2);
        UUID campaign=UUID.fromString(approved.path("artifacts").path("campaignId").asText()),release=UUID.fromString(approved.path("result").path("releaseId").asText());
        var publicDetail=promotions.detail(UUID.fromString(STORE),campaign);
        assertThatThrownBy(()->promotions.image(UUID.fromString(STORE),campaign,release,UUID.fromString(upload.body().get("id").toString()))).hasMessageContaining("推广已结束");
        jdbc.sql("UPDATE campaign_placement SET starts_at=now()+interval '1 day',ends_at=now()+interval '2 days' WHERE release_id=:id").param("id",release).update();
        assertThatThrownBy(()->promotions.detail(UUID.fromString(STORE),campaign)).hasMessageContaining("推广已结束");
        jdbc.sql("UPDATE campaign_placement SET starts_at=now()-interval '2 days',ends_at=now()-interval '1 day' WHERE release_id=:id").param("id",release).update();
        assertThatThrownBy(()->promotions.detail(UUID.fromString(STORE),campaign)).hasMessageContaining("推广已结束");
        jdbc.sql("UPDATE campaign_placement SET starts_at=now()-interval '1 minute',ends_at=now()+interval '1 day' WHERE release_id=:id").param("id",release).update();
        jdbc.sql("UPDATE store SET status='DISABLED' WHERE id=:id::uuid").param("id",STORE).update();
        try{assertThatThrownBy(()->promotions.detail(UUID.fromString(STORE),campaign)).hasMessageContaining("推广已结束");}
        finally{jdbc.sql("UPDATE store SET status='ACTIVE' WHERE id=:id::uuid").param("id",STORE).update();}
        jdbc.sql("UPDATE product SET status='WITHDRAWN' WHERE id=:id::uuid").param("id",approved.path("artifacts").path("productId").asText()).update();
        try{assertThatThrownBy(()->promotions.detail(UUID.fromString(STORE),campaign)).hasMessageContaining("推广已结束");}
        finally{jdbc.sql("UPDATE product SET status='PUBLISHED' WHERE id=:id::uuid").param("id",approved.path("artifacts").path("productId").asText()).update();}
        assertThat(publicDetail).containsKeys("title","displayToken","priceFen","detailPath").doesNotContainKeys("draft","sourceVersions","manifest","tenantId");
        var exported=releases.export(actor,release,"WECHAT_MOMENTS","zip").bytes();var exportedFiles=new LinkedHashMap<String,byte[]>();
        try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(exported))){
            java.util.zip.ZipEntry entry;while((entry=zip.getNextEntry())!=null)exportedFiles.put(entry.getName(),zip.readAllBytes());}
        assertThat(exportedFiles).containsKeys("manifest.json","copy.txt","poster.png","README.txt");
        var exportManifest=json.readTree(exportedFiles.get("manifest.json"));assertThat(exportManifest.path("releaseId").asText()).isEqualTo(release.toString());
        assertThat(exportManifest.path("product").path("priceFen").asLong()).isEqualTo(12800);
        exportManifest.path("files").fields().forEachRemaining(file->assertThat(sha(exportedFiles.get(file.getKey()))).isEqualTo(file.getValue().asText()));
        String display=publicDetail.get("displayToken").toString();UUID eventId=UUID.randomUUID();
        var events=new MarketingAttributionService.Events(List.of(new MarketingAttributionService.Event(eventId,UUID.randomUUID(),"CLICK",display)));
        assertThat(attribution.events(events).get("accepted")).isEqualTo(1);assertThat(attribution.events(events).get("duplicates")).isEqualTo(1);
        assertThat(attribution.events(new MarketingAttributionService.Events(List.of(new MarketingAttributionService.Event(UUID.randomUUID(),UUID.randomUUID(),"CLICK",display+"x")))).get("rejected")).isEqualTo(1);
        String customerId="30000000-0000-0000-0000-000000000003";var customer=new ActorPrincipal(customerId,TENANT,STORE,Set.of("CUSTOMER"));String customerToken=token(customerId);
        var touch=attribution.touch(customer,"touch-"+UUID.randomUUID(),new MarketingAttributionService.Touch(display,"VIEW_PRODUCT"));
        var quote=httpPost("/api/v1/orders/quote",customerToken,Map.of("items",List.of(Map.of("skuId",publicDetail.get("skuId"),"quantity",1)),"marketingTouchId",touch.body().get("id")),200,"quote");
        var order=httpPost("/api/v1/orders",customerToken,Map.of("quoteId",quote.path("quoteId").asText(),"paymentMode","DEMO"),201,"order-"+UUID.randomUUID());
        httpPost("/api/v1/orders/"+order.path("id").asText()+"/confirm-external-payment",owner,Map.of("reference","workflow-test-"+UUID.randomUUID()),200,"paid");
        var bookingTouch=attribution.touch(customer,"book-touch-"+UUID.randomUUID(),new MarketingAttributionService.Touch(display,"BOOK_TASTING"));
        UUID slot=UUID.randomUUID();jdbc.sql("INSERT INTO booking_slot(id,tenant_id,store_id,starts_at,ends_at,capacity,status) VALUES(:id,:t::uuid,:s::uuid,now()+interval '1 hour',now()+interval '2 hours',5,'OPEN')").param("id",slot).param("t",TENANT).param("s",STORE).update();
        var booking=httpPost("/api/v1/bookings",customerToken,Map.of("slotId",slot.toString(),"partySize",1,"marketingTouchId",bookingTouch.body().get("id")),201,"booking-"+UUID.randomUUID());
        httpPost("/api/v1/bookings/"+booking.path("id").asText()+"/checkin",owner,Map.of(),200,"checkin");
        var report=json.valueToTree(metrics.metrics(new ActorPrincipal(OWNER,TENANT,STORE,Set.of("OWNER")),campaign,java.time.Instant.now().minusSeconds(3600),java.time.Instant.now().plusSeconds(2),"Asia/Shanghai")).path("values");
        assertThat(report.path("createdOrders").asInt()).isEqualTo(1);assertThat(report.path("grossRevenueFen").asInt()).isZero();
        assertThat(report.path("createdBookings").asInt()).isEqualTo(1);assertThat(report.path("checkedInBookings").asInt()).isEqualTo(1);
        jdbc.sql("UPDATE stock_balance SET on_hand=reserved,revision=revision+1 WHERE sku_id=:sku::uuid AND store_id=:s::uuid").param("sku",publicDetail.get("skuId")).param("s",STORE).update();
        assertThat(promotions.detail(UUID.fromString(STORE),campaign).get("availability")).isEqualTo("SOLD_OUT");
        jdbc.sql("UPDATE sku SET price_fen=price_fen+1,revision=revision+1 WHERE id=:id::uuid").param("id",publicDetail.get("skuId")).update();
        assertThatThrownBy(()->promotions.detail(UUID.fromString(STORE),campaign)).hasMessageContaining("推广已结束");
        assertThatThrownBy(()->releases.export(actor,release,"WECHAT_MOMENTS","txt")).hasMessageContaining("发布版本已更新");
        // A new immutable run adopts current business facts, but reuses the product/knowledge and replaces the active release.
        var revision=post("/runs/"+approved.path("id").asText()+"/revisions",staff,"refresh-after-price",Map.of("expectedRevision",approved.path("revision").asLong()),201);
        ObjectNode revisedDraft=(ObjectNode)revision.path("draft").deepCopy();revisedDraft.putArray("confirmedFactKeys").add("productName").add("teaType").add("netContentGrams").add("priceFen");
        revision=json.valueToTree(service.draft(actor,UUID.fromString(revision.path("id").asText()),"confirm-refreshed-facts",new WorkflowDtos.DraftCommand(revision.path("revision").asLong(),revisedDraft)).body());
        revision=submit(prepare(revision),true);
        var replacement=post("/runs/"+revision.path("id").asText()+"/review",owner,"replace-release",reviewBody(revision),200);
        assertThat(replacement.path("artifacts").path("productId")).isEqualTo(approved.path("artifacts").path("productId"));
        assertThat(replacement.path("artifacts").path("documentVersionId")).isEqualTo(approved.path("artifacts").path("documentVersionId"));
        assertThat(promotions.detail(UUID.fromString(STORE),campaign).get("releaseId")).isEqualTo(replacement.path("result").path("releaseId").asText());
        assertThat(getRun(approved.path("id").asText()).path("result").path("releaseId")).isEqualTo(approved.path("result").path("releaseId"));
    }
    @Test void createReplayConflictAndCancellation()throws Exception{
        var body=Map.of("templateKey","PRODUCT_LAUNCH_V1","templateVersion",1,"draft",draft(false));String key=UUID.randomUUID().toString();
        var r=post("/runs",staff,key,body,201);assertThat(post("/runs",staff,key,body,201)).isEqualTo(r);
        post("/runs",staff,key,Map.of("templateKey","PRODUCT_LAUNCH_V1","templateVersion",1,"draft",json.createObjectNode()),409);
        r=post("/runs/"+r.path("id").asText()+"/prepare",staff,"prepare",Map.of("expectedRevision",r.path("revision").asLong()),202);
        String id=r.path("id").asText();r=post("/runs/"+id+"/cancel",staff,"cancel",Map.of("expectedRevision",r.path("revision").asLong(),"reason","测试取消"),200);
        assertThat(worker.executeOne(UUID.fromString(id))).isFalse();assertThat(r.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(r.path("artifacts").path("productId").isNull()).isTrue();
    }
    JsonNode httpPost(String path,String credential,Object body,int status,String key)throws Exception{
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).header("Authorization","Bearer "+credential).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn().getResponse();
        assertThat(response.getStatus()).withFailMessage(response.getContentAsString()).isEqualTo(status);return json.readTree(response.getContentAsByteArray());
    }
    @Test void finalPublishFailureRollsBackProductKnowledgeAndRun()throws Exception {
        var r=submit(prepare(create(draft(false))),false);String run=r.path("id").asText(),product=r.path("artifacts").path("productId").asText(),document=r.path("artifacts").path("documentId").asText();
        String constraint="test_atomic_"+UUID.randomUUID().toString().replace("-","");
        jdbc.sql("ALTER TABLE merchant_workflow_run ADD CONSTRAINT "+constraint+" CHECK (id<>'"+run+"'::uuid OR status<>'SUCCEEDED')").update();
        try {
            post("/runs/"+run+"/review",owner,"rollback",reviewBody(r),500);
            assertThat(jdbc.sql("SELECT status FROM product WHERE id=:id::uuid").param("id",product).query(String.class).single()).isEqualTo("DRAFT");
            assertThat(jdbc.sql("SELECT count(*) FROM document WHERE id=:id::uuid AND active_version_id IS NOT NULL").param("id",document).query(Integer.class).single()).isZero();
            assertThat(getRun(run).path("status").asText()).isEqualTo("WAITING_REVIEW");
        }finally{jdbc.sql("ALTER TABLE merchant_workflow_run DROP CONSTRAINT "+constraint).update();}
        assertThat(post("/runs/"+run+"/review",owner,"rollback",reviewBody(r),200).path("status").asText()).isEqualTo("SUCCEEDED");
    }
    JsonNode queuedMarketing()throws Exception {
        BufferedImage image=new BufferedImage(20,20,BufferedImage.TYPE_INT_RGB);var bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);
        var uploaded=media.uploadImage(new ActorPrincipal(STAFF,TENANT,STORE,Set.of("STAFF")),"worker-image-"+UUID.randomUUID(),new MockMultipartFile("file","synthetic.png","image/png",bytes.toByteArray()));
        var d=draft(true);d.withArray("imageAssetIds").add(uploaded.body().get("id").toString());d.withObject("/marketing").putArray("channels").add("MINIPROGRAM");
        var r=create(d);String id=r.path("id").asText();post("/runs/"+id+"/prepare",staff,"queue",Map.of("expectedRevision",r.path("revision").asLong()),202);
        assertThat(worker.executeOne(UUID.fromString(id))).isTrue();return getRun(id);
    }
    @Test void cancelledInFlightModelCannotCommitLateOutput()throws Exception {
        var r=queuedMarketing();String id=r.path("id").asText();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        doReturn(true).when(copyGateway).available();
        doAnswer(invocation->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("test timed out");return copyGateway.template(invocation.getArgument(0),invocation.getArgument(1),"TEST_DOUBLE");})
                .when(copyGateway).generate(any(),anyMap(),anyString(),anyString());
        try(var pool=Executors.newSingleThreadExecutor()) {
            var future=pool.submit(()->worker.executeOne(UUID.fromString(id)));
            try{assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();r=getRun(id);post("/runs/"+id+"/cancel",staff,"cancel-in-flight",Map.of("expectedRevision",r.path("revision").asLong()),200);}
            finally{release.countDown();}
            future.get(10,TimeUnit.SECONDS);
        }
        var cancelled=getRun(id);assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");assertThat(cancelled.path("creatives").isEmpty()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM merchant_workflow_attempt WHERE step_id IN (SELECT id FROM merchant_workflow_step WHERE run_id=:run::uuid) AND status='RESERVED'").param("run",id).query(Integer.class).single()).isZero();
    }
    @Test void invalidModelOutputRetriesWithinBudgetThenMarksTemplateFallback()throws Exception {
        var r=queuedMarketing();UUID id=UUID.fromString(r.path("id").asText());
        doReturn(true).when(copyGateway).available();
        doThrow(new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"MODEL_OUTPUT_INVALID","模型输出无效")).when(copyGateway).generate(any(),anyMap(),anyString(),anyString());
        for(int i=0;i<2;i++){jdbc.sql("UPDATE merchant_workflow_step SET next_attempt_at=now() WHERE run_id=:id").param("id",id).update();assertThat(worker.executeOne(id)).isTrue();}
        var after=getRun(id.toString());assertThat(after.path("creatives").size()).isEqualTo(1);assertThat(after.path("creatives").path(0).path("generationMode").asText()).isEqualTo("TEMPLATE");
        assertThat(after.path("creatives").path(0).path("warnings").toString()).contains("MODEL_OUTPUT_INVALID");
        assertThat(jdbc.sql("SELECT count(*) FROM merchant_workflow_attempt a JOIN merchant_workflow_step s ON s.id=a.step_id WHERE s.run_id=:id AND a.kind='MODEL'").param("id",id).query(Integer.class).single()).isEqualTo(2);
    }
    @Test void expiredWorkerLeaseRecoversWithoutDuplicatingBusinessArtifacts()throws Exception {
        var r=create(draft(false));UUID runId=UUID.fromString(r.path("id").asText());
        post("/runs/"+runId+"/prepare",staff,"prepare",Map.of("expectedRevision",r.path("revision").asLong()),202);
        jdbc.sql("UPDATE merchant_workflow_step SET status='RUNNING',attempt=1,fence=7,lease_owner='stopped-process',lease_until=now()-interval '1 second',deadline_at=now()+interval '2 minutes' WHERE run_id=:id").param("id",runId).update();
        assertThat(worker.executeOne(runId)).isTrue();r=getRun(runId.toString());assertThat(r.path("status").asText()).isEqualTo("WAITING_INPUT");
        assertThat(r.path("steps").path(0).path("attempt").asInt()).isEqualTo(2);String product=r.path("artifacts").path("productId").asText();
        assertThat(worker.executeOne(runId)).isFalse();assertThat(getRun(runId.toString()).path("artifacts").path("productId").asText()).isEqualTo(product);
    }
    @Test void tenantStoreAndPrivateFileAuthorizationAreEnforcedOverHttp()throws Exception {
        var r=create(draft(false));String run=r.path("id").asText();
        var source=media.uploadSource(new ActorPrincipal(STAFF,TENANT,STORE,Set.of("STAFF")),"source-"+UUID.randomUUID(),new MockMultipartFile("file","facts.txt","text/plain","乌龙茶100克".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        String tenant2=UUID.randomUUID().toString();jdbc.sql("INSERT INTO tenant(id,name,status) VALUES(:id::uuid,'隔离验证商户','ACTIVE')").param("id",tenant2).update();
        for(String tenant:List.of(TENANT,tenant2)) {
            String store=UUID.randomUUID().toString();jdbc.sql("INSERT INTO store(id,tenant_id,name,address,status) VALUES(:id::uuid,:t::uuid,'隔离验证门店','测试','ACTIVE')").param("id",store).param("t",tenant).update();
            jdbc.sql("INSERT INTO staff_membership(tenant_id,store_id,user_id,role,status) VALUES(:t::uuid,:s::uuid,:u::uuid,'OWNER','ACTIVE')").param("t",tenant).param("s",store).param("u",OWNER).update();
            String other=token(OWNER,tenant,store);
            assertThat(mvc.perform(get("/api/v1/merchant/workflows/runs/"+run).header("Authorization","Bearer "+other)).andReturn().getResponse().getStatus()).isEqualTo(404);
            assertThat(mvc.perform(get("/api/v1/merchant/workflows/source-files/"+source.body().get("id")+"/content").header("Authorization","Bearer "+other)).andReturn().getResponse().getStatus()).isEqualTo(404);
        }
        String customer=token("30000000-0000-0000-0000-000000000003");
        assertThat(mvc.perform(get("/api/v1/merchant/workflows/runs/"+run).header("Authorization","Bearer "+customer)).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/merchant/workflows/source-files/"+source.body().get("id")+"/content")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
    @Test void twoOwnersApprovingTheSameSnapshotPublishOnlyOnce()throws Exception {
        var r=submit(prepare(create(draft(false))),false);String id=r.path("id").asText();
        String second=UUID.randomUUID().toString();jdbc.sql("INSERT INTO platform_user(id,display_name,status) VALUES(:id::uuid,'并发验证店主','ACTIVE')").param("id",second).update();
        jdbc.sql("INSERT INTO staff_membership(tenant_id,store_id,user_id,role,status) VALUES(:t::uuid,:s::uuid,:u::uuid,'OWNER','ACTIVE')").param("t",TENANT).param("s",STORE).param("u",second).update();
        var command=json.convertValue(reviewBody(r),WorkflowDtos.ReviewCommand.class);var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var tasks=List.of(OWNER,second).stream().map(user->pool.submit(()->{
                start.await();try{service.review(new ActorPrincipal(user,TENANT,STORE,Set.of("OWNER")),UUID.fromString(id),"simultaneous",command);return "OK";}catch(ApiException ex){return ex.code();}
            })).toList();start.countDown();
            var results=List.of(tasks.get(0).get(10,TimeUnit.SECONDS),tasks.get(1).get(10,TimeUnit.SECONDS));
            assertThat(results.stream().filter("OK"::equals).count()).isEqualTo(1);assertThat(results).anyMatch(code->Set.of("REVISION_CONFLICT","REVIEW_INVALIDATED").contains(code));
        }
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action='WORKFLOW_PUBLISHED' AND resource_id=:id").param("id",id).query(Integer.class).single()).isEqualTo(1);
    }
    @Test void oneChannelRenderFailureCanBeOmittedWhileProductAndOtherChannelPublish()throws Exception {
        doAnswer(invocation->{if(invocation.<JsonNode>getArgument(2).path("title").asText().contains("店里上新"))throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"TEXT_OVERFLOW","测试指定渠道排版失败");return invocation.callRealMethod();})
                .when(posterRenderer).render(anyString(),any(),any(),anyString(),anyString());
        BufferedImage image=new BufferedImage(20,20,BufferedImage.TYPE_INT_RGB);var bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);
        var uploaded=media.uploadImage(new ActorPrincipal(STAFF,TENANT,STORE,Set.of("STAFF")),"partial-"+UUID.randomUUID(),new MockMultipartFile("file","synthetic.png","image/png",bytes.toByteArray()));
        ObjectNode d=draft(true);d.withArray("imageAssetIds").add(uploaded.body().get("id").toString());var ready=prepare(create(d));
        assertThat(ready.path("creatives").findValuesAsText("state")).containsExactlyInAnyOrder("READY","READY","FAILED");
        var submitted=submit(ready,true);var published=post("/runs/"+submitted.path("id").asText()+"/review",owner,"partial-publish",reviewBody(submitted),200);
        assertThat(published.path("status").asText()).isEqualTo("SUCCEEDED");assertThat(published.path("result").path("WECHAT_MOMENTS").asText()).isEqualTo("OMITTED");
        assertThat(published.path("result").path("SOCIAL_GENERIC").asText()).isEqualTo("EXPORT_READY");
    }
}
