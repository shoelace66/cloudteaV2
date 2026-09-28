package com.cloudtea.database;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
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
            assertThat(result.targetSchemaVersion).isEqualTo("23");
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
        assertThat(result.targetSchemaVersion).isEqualTo("23");
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var rows = statement.executeQuery("select name from tenant where id='10000000-0000-0000-0000-000000000001'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).contains("演示租户");
        }
    }
}
