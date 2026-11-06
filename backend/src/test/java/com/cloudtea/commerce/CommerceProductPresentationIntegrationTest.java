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
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","logging.level.root=WARN"})
@AutoConfigureMockMvc
@Transactional
class CommerceProductPresentationIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcClient jdbc;
    JsonNode getJson(String path,String actor)throws Exception{
        var response=mvc.perform(get(path).header("X-Dev-Actor",actor)).andReturn().getResponse();
        assertThat(response.getStatus()).withFailMessage(response.getContentAsString()).isEqualTo(200);
        return json.readTree(response.getContentAsByteArray());
    }
    JsonNode postJson(String path,String actor,Object body,int status)throws Exception{
        var response=mvc.perform(post(path).header("X-Dev-Actor",actor).header("Idempotency-Key",UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn().getResponse();
        assertThat(response.getStatus()).withFailMessage(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsByteArray());
    }
    JsonNode product(String name,String spec)throws Exception{
        var p=postJson("/api/v1/merchant/catalog","owner",Map.of("name",name,"teaType","红茶","skuName",spec,"netContentGrams",100,"priceFen",12800,"initialStock",5),201);
        postJson("/api/v1/merchant/catalog/"+p.path("productId").asText()+"/publish","owner",Map.of(),200);
        return p;
    }
    @Test void specOnlySkuHasSameFullNameInCatalogCartQuoteAndBothOrderViews()throws Exception{
        var p=product("正山小种红茶","100g 袋装");String sku=p.path("skuId").asText();
        var detail=getJson("/api/v1/public/products/"+sku+"?tenantId=10000000-0000-0000-0000-000000000001&storeId=20000000-0000-0000-0000-000000000001","customer");
        assertThat(detail.path("name").asText()).isEqualTo("正山小种红茶 100g 袋装");
        assertThat(mvc.perform(put("/api/v1/me/cart/"+sku).header("X-Dev-Actor","customer").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2}")).andReturn().getResponse().getStatus()).isEqualTo(200);
        JsonNode cart=null;for(var row:getJson("/api/v1/me/cart","customer"))if(row.path("sku_id").asText().equals(sku))cart=row;
        assertThat(cart).isNotNull();assertThat(cart.path("name").asText()).isEqualTo(detail.path("name").asText());
        assertThat(cart.path("sku_name").asText()).isEqualTo("100g 袋装");assertThat(cart.path("tea_type").asText()).isEqualTo("红茶");
        var quote=postJson("/api/v1/orders/quote","customer",Map.of("items",List.of(Map.of("skuId",sku,"quantity",2))),200);
        assertThat(quote.path("items").get(0).path("name").asText()).isEqualTo(detail.path("name").asText());
        assertThat(quote.path("totalFen").asLong()).isEqualTo(25600);
        String order=postJson("/api/v1/orders","customer",Map.of("quoteId",quote.path("quoteId").asText(),"paymentMode","DEMO"),201).path("id").asText();
        for(var pair:List.of(List.of("/api/v1/orders","customer"),List.of("/api/v1/orders/merchant","owner"))){
            JsonNode line=null;for(var row:getJson(pair.get(0),pair.get(1)))if(row.path("id").asText().equals(order))line=row.path("items").get(0);
            assertThat(line).isNotNull();assertThat(line.path("name").asText()).isEqualTo(detail.path("name").asText());
            assertThat(line.path("skuId").asText()).isEqualTo(sku);assertThat(line.path("productType").asText()).isEqualTo("TEA");assertThat(line.path("unitPriceFen").asLong()).isEqualTo(12800);
        }
        // Old spec-only orders can be displayed without rewriting the historical snapshot or price.
        jdbc.sql("UPDATE order_item SET name_snapshot='100g 袋装' WHERE order_id=:o::uuid").param("o",order).update();
        for(var row:getJson("/api/v1/orders","customer"))if(row.path("id").asText().equals(order))assertThat(row.path("items").get(0).path("name").asText()).isEqualTo(detail.path("name").asText());
        assertThat(jdbc.sql("SELECT name_snapshot FROM order_item WHERE order_id=:o::uuid").param("o",order).query(String.class).single()).isEqualTo("100g 袋装");
        jdbc.sql("UPDATE order_item SET name_snapshot='原包装正山红茶 100g' WHERE order_id=:o::uuid").param("o",order).update();
        for(var row:getJson("/api/v1/orders","customer"))if(row.path("id").asText().equals(order))assertThat(row.path("items").get(0).path("name").asText()).isEqualTo("原包装正山红茶 100g");
    }
    @Test void alreadyCompleteSkuNameIsNotPrefixedTwice()throws Exception{
        var p=product("云岭蜜香红茶","云岭蜜香红茶 100g");
        var quote=postJson("/api/v1/orders/quote","customer",Map.of("items",List.of(Map.of("skuId",p.path("skuId").asText(),"quantity",1))),200);
        assertThat(quote.path("items").get(0).path("name").asText()).isEqualTo("云岭蜜香红茶 100g");
    }
    @Test void completeLongNameSurvivesOrderAndCabinetSnapshot()throws Exception{
        String name="山".repeat(150),spec="100g 袋装 "+"香".repeat(60),complete=name+" "+spec;
        var p=product(name,spec);String sku=p.path("skuId").asText();
        var quote=postJson("/api/v1/orders/quote","customer",Map.of("items",List.of(Map.of("skuId",sku,"quantity",1))),200);
        assertThat(complete.length()).isGreaterThan(180);
        assertThat(quote.path("items").get(0).path("name").asText()).isEqualTo(complete);
        String order=postJson("/api/v1/orders","customer",Map.of("quoteId",quote.path("quoteId").asText(),"paymentMode","DEMO"),201).path("id").asText();
        assertThat(jdbc.sql("SELECT name_snapshot FROM order_item WHERE order_id=:o::uuid").param("o",order).query(String.class).single()).isEqualTo(complete);
        postJson("/api/v1/orders/"+order+"/demo-payment","customer",Map.of("outcome","SUCCESS"),200);
        postJson("/api/v1/orders/"+order+"/fulfill","owner",Map.of(),200);
        assertThat(jdbc.sql("SELECT display_name FROM owned_tea WHERE order_item_id IN (SELECT id FROM order_item WHERE order_id=:o::uuid)").param("o",order).query(String.class).single()).isEqualTo(complete);
    }
}
