package com.cloudtea.catalog;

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
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false",
        "cloudtea.ai.worker.initial-delay-ms=600000","logging.level.root=WARN"})
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogDisplayNameIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;
    static final String T="10000000-0000-0000-0000-000000000001",S="20000000-0000-0000-0000-000000000001";

    @Test void specificationOnlySkuShowsProductNameInListAndDetailWithoutChangingStoredNames() throws Exception {
        verifyName("名称回归茶", "114g", "名称回归茶 114g");
    }
    @Test void alreadyCompleteSkuNameDoesNotDuplicateProductName() throws Exception {
        verifyName("完整名称茶", "完整名称茶 100g", "完整名称茶 100g");
        verifyName("固定礼盒", "固定礼盒", "固定礼盒");
    }
    private void verifyName(String productName,String skuName,String expected) throws Exception {
        var created=mvc.perform(post("/api/v1/merchant/catalog").header("X-Dev-Actor","owner")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                        "name",productName,"teaType","红茶","skuName",skuName,"netContentGrams",114,
                        "priceFen",12800,"initialStock",10)))).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        JsonNode ids=json.readTree(created.getContentAsByteArray());
        String product=ids.path("productId").asText(),sku=ids.path("skuId").asText();
        assertThat(mvc.perform(post("/api/v1/merchant/catalog/"+product+"/publish").header("X-Dev-Actor","owner"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        var listResponse=mvc.perform(get("/api/v1/public/products").param("tenantId",T).param("storeId",S)).andReturn().getResponse();
        assertThat(listResponse.getStatus()).isEqualTo(200);
        JsonNode match=null;
        for(JsonNode item:json.readTree(listResponse.getContentAsByteArray()))if(sku.equals(item.path("skuId").asText()))match=item;
        assertThat(match).isNotNull();assertThat(match.path("name").asText()).isEqualTo(expected);
        var detail=mvc.perform(get("/api/v1/public/products/"+sku).param("tenantId",T).param("storeId",S)).andReturn().getResponse();
        assertThat(detail.getStatus()).isEqualTo(200);
        assertThat(json.readTree(detail.getContentAsByteArray()).path("name").asText()).isEqualTo(expected);
        assertThat(jdbc.sql("SELECT name FROM sku WHERE id=:id").param("id",UUID.fromString(sku)).query(String.class).single()).isEqualTo(skuName);
        assertThat(jdbc.sql("SELECT name FROM product WHERE id=:id").param("id",UUID.fromString(product)).query(String.class).single()).isEqualTo(productName);
    }
}
