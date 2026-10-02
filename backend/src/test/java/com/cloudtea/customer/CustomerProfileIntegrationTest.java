package com.cloudtea.customer;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","logging.level.root=WARN"})
@AutoConfigureMockMvc
@Transactional
class CustomerProfileIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    static final String CUSTOMER="30000000-0000-0000-0000-000000000003";
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcClient jdbc;

    JsonNode call(MockHttpServletRequestBuilder request,Object body,int status)throws Exception {
        if(body!=null)request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        var response=mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).withFailMessage(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsByteArray());
    }
    JsonNode upload(String encoded,String type,int status)throws Exception {
        return call(post("/api/v1/me/profile/avatar").header("X-Dev-Actor","customer"),Map.of("imageBase64",encoded,"mediaType",type),status);
    }
    String png(int width,int height)throws Exception {
        var output=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB),"png",output);
        return Base64.getEncoder().encodeToString(output.toByteArray());
    }
    @Test void avatarIsPersistedNormalizedPublicAndNicknameOnlyUpdatesPreserveIt()throws Exception {
        var saved=upload(png(1000,600),"image/png",200);
        String url=saved.path("avatarUrl").asText();
        assertThat(url).matches("/api/v1/public/avatars/[a-f0-9-]{36}").doesNotContain(CUSTOMER);
        var response=mvc.perform(get(url)).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("image/jpeg");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        byte[] bytes=response.getContentAsByteArray();
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo(saved.path("sha256").asText());
        var image=ImageIO.read(new ByteArrayInputStream(bytes));
        assertThat(image.getWidth()).isEqualTo(512);assertThat(image.getHeight()).isEqualTo(307);
        assertThat(jdbc.sql("SELECT image_bytes FROM customer_avatar WHERE user_id=:id::uuid").param("id",CUSTOMER).query(byte[].class).single()).isEqualTo(bytes);
        var profile=call(patch("/api/v1/me/profile").header("X-Dev-Actor","customer"),Map.of("displayName","  新茶友  "),200);
        assertThat(profile.path("display_name").asText()).isEqualTo("新茶友");
        assertThat(profile.path("avatar_url").asText()).isEqualTo(url);
        assertThat(profile.has("wechat_bound")).isTrue();
        assertThat(profile.toString()).doesNotContain("openid","open_id","union_id");
    }
    @Test void malformedSpoofedOversizedAndUnauthorizedUploadsCannotReplaceAvatar()throws Exception {
        String url=upload(png(20,20),"image/png",200).path("avatarUrl").asText();
        upload("not-valid-base64!","image/png",400);
        upload(Base64.getEncoder().encodeToString("<svg/>".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"image/png",400);
        upload(png(20,20),"image/jpeg",400);
        upload(png(20,20),"image/svg+xml",400);
        upload(Base64.getEncoder().encodeToString(new byte[CustomerAvatarService.MAX_BYTES+1]),"image/png",400);
        call(post("/api/v1/me/profile/avatar").header("X-Dev-Actor","owner"),Map.of("imageBase64",png(20,20),"mediaType","image/png"),403);
        call(post("/api/v1/me/profile/avatar"),Map.of("imageBase64",png(20,20),"mediaType","image/png"),401);
        assertThat(jdbc.sql("SELECT avatar_url FROM platform_user WHERE id=:id::uuid").param("id",CUSTOMER).query(String.class).single()).isEqualTo(url);
    }
    @Test void replacementRemovesPreviousAssetAndProfileCannotStoreTempOrForeignUrls()throws Exception {
        String previous=upload(png(20,20),"image/png",200).path("avatarUrl").asText();
        String current=upload(png(30,20),"image/png",200).path("avatarUrl").asText();
        assertThat(current).isNotEqualTo(previous);
        call(get(previous),null,404);
        assertThat(jdbc.sql("SELECT count(*) FROM customer_avatar WHERE user_id=:id::uuid").param("id",CUSTOMER).query(Integer.class).single()).isEqualTo(1);
        for(String invalid:new String[]{"wxfile://tmp-avatar.jpg","https://other.example/avatar.jpg","/api/v1/public/avatars/"+UUID.randomUUID()})
            call(patch("/api/v1/me/profile").header("X-Dev-Actor","customer"),Map.of("displayName","茶友","avatarUrl",invalid),400);
        assertThat(call(get("/api/v1/me/profile").header("X-Dev-Actor","customer"),null,200).path("avatar_url").asText()).isEqualTo(current);
    }
    @Test void savedProductsKeepUnavailableRecordsButNeverReturnAnInactiveOrOtherStoreSku()throws Exception {
        var created=call(post("/api/v1/merchant/catalog").header("X-Dev-Actor","owner"),Map.of("name","收藏测试红茶","teaType","红茶","skuName","收藏测试红茶 100g","netContentGrams",100,"priceFen",12800,"initialStock",3),201);
        String product=created.path("productId").asText(),sku=created.path("skuId").asText();
        call(post("/api/v1/merchant/catalog/"+product+"/publish").header("X-Dev-Actor","owner"),Map.of(),200);
        call(put("/api/v1/me/favorites/"+product).header("X-Dev-Actor","customer"),Map.of(),200);
        call(post("/api/v1/me/browse-history/"+product).header("X-Dev-Actor","customer"),Map.of(),200);
        for(String path:new String[]{"favorites","browse-history"}) {
            var row=savedRow(path,product);assertThat(row.path("sku_id").asText()).isEqualTo(sku);
            assertThat(row.path("can_view").asBoolean()).isTrue();assertThat(row.path("price_fen").asLong()).isEqualTo(12800);
        }
        jdbc.sql("UPDATE product SET status='WITHDRAWN' WHERE id=:id::uuid").param("id",product).update();
        for(String path:new String[]{"favorites","browse-history"}) {var row=savedRow(path,product);assertThat(row.path("can_view").asBoolean()).isFalse();assertThat(row.path("sku_id").isNull()).isTrue();}
        jdbc.sql("UPDATE product SET status='PUBLISHED' WHERE id=:id::uuid").param("id",product).update();
        jdbc.sql("UPDATE sku SET status='INACTIVE' WHERE id=:id::uuid").param("id",sku).update();
        assertThat(savedRow("favorites",product).path("can_view").asBoolean()).isFalse();
        UUID otherStore=UUID.randomUUID(),otherSku=UUID.randomUUID();
        jdbc.sql("INSERT INTO store(id,tenant_id,name,address,status) SELECT :store,tenant_id,'Other store','Test address','ACTIVE' FROM product WHERE id=:product::uuid")
                .param("store",otherStore).param("product",product).update();
        jdbc.sql("INSERT INTO sku(id,tenant_id,product_id,name,net_content_grams,price_fen,status) SELECT :sku,tenant_id,product_id,name,net_content_grams,price_fen,'ACTIVE' FROM sku WHERE id=:original::uuid")
                .param("sku",otherSku).param("original",sku).update();
        jdbc.sql("INSERT INTO stock_balance(tenant_id,store_id,sku_id,on_hand,reserved) SELECT tenant_id,:store,id,3,0 FROM sku WHERE id=:sku")
                .param("store",otherStore).param("sku",otherSku).update();
        for(String path:new String[]{"favorites","browse-history"})assertThat(savedRow(path,product).path("can_view").asBoolean()).isFalse();
        call(delete("/api/v1/me/favorites/"+product).header("X-Dev-Actor","customer"),null,200);
        assertThat(call(get("/api/v1/me/favorites").header("X-Dev-Actor","customer"),null,200).toString()).doesNotContain(product);
        assertThat(savedRow("browse-history",product).path("viewed_at").asText()).isNotBlank();
    }
    JsonNode savedRow(String path,String product)throws Exception {
        var rows=call(get("/api/v1/me/"+path).header("X-Dev-Actor","customer"),null,200);
        for(var row:rows)if(product.equals(row.path("product_id").asText()))return row;
        throw new AssertionError("Saved product missing: "+path);
    }
}
