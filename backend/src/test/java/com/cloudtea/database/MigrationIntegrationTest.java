package com.cloudtea.database;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.sql.DriverManager;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationIntegrationTest {
    static final TestPostgres postgres = new TestPostgres();
    @org.junit.jupiter.api.AfterAll static void stop(){postgres.close();}

    @Test
    void upgradesExistingV23ProductsAndOrdersWithLegacyDefaults() throws Exception {
        try(var old=new TestPostgres()){
            Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).target("23").load().migrate();
            long products;long orders;
            try(var connection=DriverManager.getConnection(old.getJdbcUrl(),old.getUsername(),old.getPassword());var statement=connection.createStatement()){
                try(var rows=statement.executeQuery("SELECT count(*) FROM product")){rows.next();products=rows.getLong(1);}
                try(var rows=statement.executeQuery("SELECT count(*) FROM customer_order")){rows.next();orders=rows.getLong(1);}
            }
            assertThat(Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).load().migrate().targetSchemaVersion).isEqualTo("31");
            try(var connection=DriverManager.getConnection(old.getJdbcUrl(),old.getUsername(),old.getPassword());var statement=connection.createStatement()){
                try(var rows=statement.executeQuery("SELECT count(*) FROM product WHERE product_type='TEA'")){rows.next();assertThat(rows.getLong(1)).isEqualTo(products);}
                try(var rows=statement.executeQuery("SELECT count(*) FROM customer_order WHERE delivery_mode='PICKUP'")){rows.next();assertThat(rows.getLong(1)).isEqualTo(orders);}
            }
        }
    }

    @Test
    void upgradesV18WithoutReawardingHistoricalPointsOrInventingWechatIdentity() throws Exception {
        try(var old=new TestPostgres()){
            Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).target("18").load().migrate();
            String tenant="10000000-0000-0000-0000-000000000001",store="20000000-0000-0000-0000-000000000001",customer="30000000-0000-0000-0000-000000000003";
            String quote=java.util.UUID.randomUUID().toString(),order=java.util.UUID.randomUUID().toString(),event=java.util.UUID.randomUUID().toString();
            try(var connection=DriverManager.getConnection(old.getJdbcUrl(),old.getUsername(),old.getPassword());var statement=connection.createStatement()){
                statement.executeUpdate("INSERT INTO order_quote(id,tenant_id,store_id,customer_id,items,total_fen,price_revisions,expires_at) VALUES ('"+quote+"','"+tenant+"','"+store+"','"+customer+"','[]',12800,'[]',now())");
                statement.executeUpdate("INSERT INTO customer_order(id,tenant_id,store_id,customer_id,quote_id,order_no,payment_status,fulfillment_status,total_fen,payment_mode,idempotency_key,request_hash) VALUES ('"+order+"','"+tenant+"','"+store+"','"+customer+"','"+quote+"','LEGACY-1','EXTERNAL_CONFIRMED','FULFILLED',12800,'EXTERNAL_CASHIER','legacy','"+"a".repeat(64)+"')");
                statement.executeUpdate("INSERT INTO business_event(id,tenant_id,store_id,event_type,resource_type,resource_id) VALUES ('"+event+"','"+tenant+"','"+store+"','ORDER_FULFILLED','order','"+order+"')");
                statement.executeUpdate("INSERT INTO points_ledger(tenant_id,customer_id,points,reason,business_event_id,balance_after) VALUES ('"+tenant+"','"+customer+"',128,'ORDER_FULFILLED','"+event+"',128)");
                statement.executeUpdate("UPDATE membership SET points_balance=128 WHERE customer_id='"+customer+"'");
                statement.executeUpdate("UPDATE platform_user SET wechat_openid='unmapped-demo-alias' WHERE id='"+customer+"'");
            }
            var result=Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).load().migrate();
            assertThat(result.targetSchemaVersion).isEqualTo("31");
            try(var connection=DriverManager.getConnection(old.getJdbcUrl(),old.getUsername(),old.getPassword());var statement=connection.createStatement()){
                try(var rows=statement.executeQuery("SELECT net_points FROM points_order_projection WHERE order_id='"+order+"'")){assertThat(rows.next()).isTrue();assertThat(rows.getLong(1)).isEqualTo(128);}
                try(var rows=statement.executeQuery("SELECT points_balance,points_adjustment_debt FROM membership WHERE customer_id='"+customer+"'")){assertThat(rows.next()).isTrue();assertThat(rows.getLong(1)).isEqualTo(128);assertThat(rows.getLong(2)).isZero();}
                try(var rows=statement.executeQuery("SELECT count(*) FROM wechat_identity")){rows.next();assertThat(rows.getLong(1)).isZero();}
            }
        }
    }

    @Test
    void migratesPgvectorSchemaAndSeedsExplicitDemoTenant() throws Exception {
        var result = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration").load().migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("31");
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var rows = statement.executeQuery("select name from tenant where id='10000000-0000-0000-0000-000000000001'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).contains("演示租户");
        }
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("select count(*) from product where product_type in ('TEAWARE','GIFT')")) {
                rows.next();assertThat(rows.getLong(1)).isEqualTo(2);
            }
            try (var rows = statement.executeQuery("select count(*) from customer_order where order_no in ('CT-DEMO-SHIPPED','CT-DEMO-REFUNDED')")) {
                rows.next();assertThat(rows.getLong(1)).isEqualTo(2);
            }
            try (var rows = statement.executeQuery("select status,remaining_grams from owned_tea where id='88600000-0000-0000-0000-000000000001'")) {
                assertThat(rows.next()).isTrue();assertThat(rows.getString(1)).isEqualTo("ARCHIVED");assertThat(rows.getBigDecimal(2)).isZero();
            }
        }
    }

    @Test
    void upgradesV30RetireRefundedAssetsAndReconcileOnlyEligibleLockedCoupons() throws Exception {
        try(var old=new TestPostgres()){
            Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).target("30").load().migrate();
            var jdbc=JdbcClient.create(new DriverManagerDataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()));
            String paid="88100000-0000-0000-0000-000000000001",refunded="88100000-0000-0000-0000-000000000002";
            String tea="88600000-0000-0000-0000-000000000001",plan=java.util.UUID.randomUUID().toString();
            String unrelatedTea=java.util.UUID.randomUUID().toString();
            jdbc.sql("INSERT INTO owned_tea(id,tenant_id,store_id,customer_id,product_id,sku_id,display_name,remaining_grams,status) SELECT :id::uuid,tenant_id,store_id,customer_id,product_id,sku_id,'历史自有茶',50,'ACTIVE' FROM owned_tea WHERE id=:tea::uuid")
                    .param("id",unrelatedTea).param("tea",tea).update();
            jdbc.sql("INSERT INTO brew_plan(id,tenant_id,owned_tea_id,version,vessel,water_ml,tea_grams,water_temp_c,steep_seconds,steps,evidence,status) SELECT :id::uuid,tenant_id,id,1,'盖碗',110,5,90,20,'[]'::jsonb,'[]'::jsonb,'ACTIVE' FROM owned_tea WHERE id=:tea::uuid")
                    .param("id",plan).param("tea",tea).update();
            for(String status:java.util.List.of("RUNNING","COMPLETED")){
                jdbc.sql("INSERT INTO brew_session(id,tenant_id,customer_id,owned_tea_id,plan_id,started_at,ended_at,status) SELECT gen_random_uuid(),tenant_id,customer_id,id,:plan::uuid,now()-interval '1 hour',CASE WHEN :status='COMPLETED' THEN now()-interval '30 minutes' END,:status FROM owned_tea WHERE id=:tea::uuid")
                        .param("plan",plan).param("status",status).param("tea",tea).update();
            }
            String pending=migrationOrder(jdbc,"PENDING"),expiredRefund=migrationOrder(jdbc,"REFUNDED");
            String usedCoupon=migrationCoupon(jdbc,paid,true),returnedCoupon=migrationCoupon(jdbc,refunded,true);
            String pendingCoupon=migrationCoupon(jdbc,pending,true),expiredCoupon=migrationCoupon(jdbc,expiredRefund,false);
            var inventory=jdbc.sql("SELECT sku_id::text,on_hand,reserved FROM stock_balance ORDER BY sku_id").query().listOfRows();
            var points=jdbc.sql("SELECT customer_id::text,points_balance FROM membership ORDER BY customer_id").query().listOfRows();
            var upgraded=Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).load().migrate();
            assertThat(upgraded.targetSchemaVersion).isEqualTo("31");
            assertThat(jdbc.sql("SELECT fulfillment_status FROM customer_order WHERE id=:id::uuid").param("id",refunded).query(String.class).single()).isEqualTo("CANCELLED");
            assertThat(jdbc.sql("SELECT status FROM owned_tea WHERE id=:id::uuid").param("id",tea).query(String.class).single()).isEqualTo("ARCHIVED");
            assertThat(jdbc.sql("SELECT remaining_grams FROM owned_tea WHERE id=:id::uuid").param("id",tea).query(java.math.BigDecimal.class).single()).isZero();
            assertThat(jdbc.sql("SELECT status FROM owned_tea WHERE id=:id::uuid").param("id",unrelatedTea).query(String.class).single()).isEqualTo("ACTIVE");
            assertThat(jdbc.sql("SELECT status FROM brew_plan WHERE id=:id::uuid").param("id",plan).query(String.class).single()).isEqualTo("SUPERSEDED");
            assertThat(jdbc.sql("SELECT status FROM brew_session WHERE owned_tea_id=:id::uuid ORDER BY status").param("id",tea).query(String.class).list()).containsExactly("CANCELLED","COMPLETED");
            assertThat(jdbc.sql("SELECT count(*) FROM brew_session WHERE owned_tea_id=:id::uuid AND ended_at IS NULL").param("id",tea).query(Integer.class).single()).isZero();
            assertThat(jdbc.sql("SELECT fulfillment_status FROM customer_order WHERE id=:id::uuid").param("id",paid).query(String.class).single()).isEqualTo("SHIPPED");
            for(var expected:java.util.Map.of(usedCoupon,"USED",returnedCoupon,"AVAILABLE",pendingCoupon,"LOCKED",expiredCoupon,"USED").entrySet()){
                assertThat(jdbc.sql("SELECT status FROM customer_coupon WHERE id=:id::uuid").param("id",expected.getKey()).query(String.class).single()).isEqualTo(expected.getValue());
            }
            assertThat(jdbc.sql("SELECT order_id IS NULL AND used_at IS NULL FROM customer_coupon WHERE id=:id::uuid").param("id",returnedCoupon).query(Boolean.class).single()).isTrue();
            assertThat(jdbc.sql("SELECT used_at IS NOT NULL FROM customer_coupon WHERE id=:id::uuid").param("id",usedCoupon).query(Boolean.class).single()).isTrue();
            assertThat(jdbc.sql("SELECT sku_id::text,on_hand,reserved FROM stock_balance ORDER BY sku_id").query().listOfRows()).isEqualTo(inventory);
            assertThat(jdbc.sql("SELECT customer_id::text,points_balance FROM membership ORDER BY customer_id").query().listOfRows()).isEqualTo(points);
            assertThat(Flyway.configure().dataSource(old.getJdbcUrl(),old.getUsername(),old.getPassword()).load().migrate().migrationsExecuted).isZero();
        }
    }

    private String migrationOrder(JdbcClient jdbc,String payment){
        String quote=java.util.UUID.randomUUID().toString(),order=java.util.UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO order_quote(id,tenant_id,store_id,customer_id,items,total_fen,price_revisions,expires_at) SELECT :id::uuid,tenant_id,store_id,customer_id,items,total_fen,price_revisions,now()+interval '1 hour' FROM order_quote WHERE id='88000000-0000-0000-0000-000000000001'")
                .param("id",quote).update();
        jdbc.sql("INSERT INTO customer_order(id,tenant_id,store_id,customer_id,quote_id,order_no,payment_status,fulfillment_status,total_fen,payment_mode,idempotency_key,request_hash) SELECT :id::uuid,tenant_id,store_id,customer_id,:quote::uuid,:no,:payment,'PENDING',total_fen,'EXTERNAL_CASHIER',:id,repeat('c',64) FROM customer_order WHERE id='88100000-0000-0000-0000-000000000001'")
                .param("id",order).param("quote",quote).param("no",order.replace("-","")).param("payment",payment).update();
        return order;
    }

    private String migrationCoupon(JdbcClient jdbc,String order,boolean valid){
        String campaign=java.util.UUID.randomUUID().toString(),coupon=java.util.UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO coupon_campaign(id,tenant_id,store_id,name,threshold_fen,discount_fen,total_limit,issued,starts_at,ends_at,status) SELECT :campaign::uuid,tenant_id,store_id,'历史券修复',0,1000,1,1,now()-interval '1 day',CASE WHEN :valid THEN now()+interval '1 day' ELSE now()-interval '1 hour' END,'ACTIVE' FROM customer_order WHERE id=:order::uuid")
                .param("campaign",campaign).param("valid",valid).param("order",order).update();
        jdbc.sql("INSERT INTO customer_coupon(id,tenant_id,store_id,customer_id,campaign_id,status,order_id) SELECT :coupon::uuid,tenant_id,store_id,customer_id,:campaign::uuid,'LOCKED',id FROM customer_order WHERE id=:order::uuid")
                .param("coupon",coupon).param("campaign",campaign).param("order",order).update();
        jdbc.sql("UPDATE customer_order SET coupon_id=:coupon::uuid WHERE id=:id::uuid").param("coupon",coupon).param("id",order).update();
        return coupon;
    }
}
