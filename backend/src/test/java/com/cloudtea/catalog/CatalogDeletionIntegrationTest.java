package com.cloudtea.catalog;

import com.cloudtea.database.TestPostgres;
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

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=true","cloudtea.ai.enabled=false","logging.level.root=WARN"})
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogDeletionIntegrationTest {
    static final TestPostgres db=new TestPostgres();
    @AfterAll static void stop(){db.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",db::getJdbcUrl);r.add("spring.datasource.username",db::getUsername);r.add("spring.datasource.password",db::getPassword);}
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcClient jdbc;
    static final String T="10000000-0000-0000-0000-000000000001",S="20000000-0000-0000-0000-000000000001",C="30000000-0000-0000-0000-000000000003",O="30000000-0000-0000-0000-000000000001";
    record Product(UUID id,UUID sku){}
    Product create()throws Exception{
        var r=mvc.perform(post("/api/v1/merchant/catalog").header("X-Dev-Actor","owner").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("name","删除验证茶","teaType","红茶","skuName","100g","netContentGrams",100,"priceFen",12800,"initialStock",10)))).andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(201);var ids=json.readTree(r.getContentAsByteArray());return new Product(UUID.fromString(ids.path("productId").asText()),UUID.fromString(ids.path("skuId").asText()));
    }
    void saved(Product p){
        jdbc.sql("INSERT INTO customer_favorite(tenant_id,customer_id,product_id) VALUES(:t::uuid,:c::uuid,:p)").param("t",T).param("c",C).param("p",p.id()).update();
        jdbc.sql("INSERT INTO customer_browse(tenant_id,customer_id,product_id) VALUES(:t::uuid,:c::uuid,:p)").param("t",T).param("c",C).param("p",p.id()).update();
        jdbc.sql("INSERT INTO cart_item(tenant_id,store_id,customer_id,sku_id,quantity) VALUES(:t::uuid,:s::uuid,:c::uuid,:sku,1)").param("t",T).param("s",S).param("c",C).param("sku",p.sku()).update();
    }
    int count(String table,UUID sku){return jdbc.sql("SELECT count(*) FROM "+table+" WHERE sku_id=:sku").param("sku",sku).query(Integer.class).single();}
    @Test void ownerDeletesOnlyTargetAndCleansSavedListsAndCanRepeat()throws Exception{
        var p=create();saved(p);var other=create();
        assertThat(mvc.perform(post("/api/v1/merchant/catalog/"+p.id()+"/publish").header("X-Dev-Actor","owner")).andReturn().getResponse().getStatus()).isEqualTo(200);
        for(int i=0;i<2;i++)assertThat(mvc.perform(delete("/api/v1/merchant/catalog/"+p.id()).header("X-Dev-Actor","owner")).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.sql("SELECT count(*) FROM product WHERE id=:p").param("p",p.id()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM product WHERE id=:p").param("p",other.id()).query(Integer.class).single()).isEqualTo(1);
        for(String table:new String[]{"cart_item","stock_balance","stock_ledger","price_history"})assertThat(count(table,p.sku())).isZero();
        for(String table:new String[]{"customer_favorite","customer_browse"})assertThat(jdbc.sql("SELECT count(*) FROM "+table+" WHERE product_id=:p").param("p",p.id()).query(Integer.class).single()).isZero();
        assertThat(mvc.perform(get("/api/v1/public/products/"+p.sku()).param("tenantId",T).param("storeId",S)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }
    @Test void staffAndCustomerCannotDelete()throws Exception{
        var p=create();for(String role:new String[]{"staff","customer"})assertThat(mvc.perform(delete("/api/v1/merchant/catalog/"+p.id()).header("X-Dev-Actor",role)).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(count("stock_balance",p.sku())).isEqualTo(1);
    }
    @Test void reservationBlocksDeletionWithoutChangingSavedLists()throws Exception{
        var p=create();saved(p);jdbc.sql("UPDATE stock_balance SET reserved=1 WHERE sku_id=:sku").param("sku",p.sku()).update();
        assertThat(mvc.perform(delete("/api/v1/merchant/catalog/"+p.id()).header("X-Dev-Actor","owner")).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(count("cart_item",p.sku())).isEqualTo(1);assertThat(count("stock_balance",p.sku())).isEqualTo(1);
    }
    @Test void protectedWorkflowForeignKeyRollsBackAllDependentDeletes()throws Exception{
        var p=create();saved(p);
        jdbc.sql("INSERT INTO merchant_workflow_run(id,tenant_id,store_id,created_by,mode,status,product_id,sku_id) VALUES(:id,:t::uuid,:s::uuid,:o::uuid,'NEW_PRODUCT','DRAFT',:p,:sku)")
                .param("id",UUID.randomUUID()).param("t",T).param("s",S).param("o",O).param("p",p.id()).param("sku",p.sku()).update();
        var response=mvc.perform(delete("/api/v1/merchant/catalog/"+p.id()).header("X-Dev-Actor","owner")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(409);assertThat(json.readTree(response.getContentAsByteArray()).path("error").path("code").asText()).isEqualTo("PRODUCT_HAS_HISTORY");
        for(String table:new String[]{"cart_item","stock_balance","stock_ledger","price_history"})assertThat(count(table,p.sku())).isGreaterThan(0);
        assertThat(jdbc.sql("SELECT count(*) FROM customer_favorite WHERE product_id=:p").param("p",p.id()).query(Integer.class).single()).isEqualTo(1);
    }
}
