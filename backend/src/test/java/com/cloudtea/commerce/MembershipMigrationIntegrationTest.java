package com.cloudtea.commerce;

import com.cloudtea.database.TestPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.assertThat;

class MembershipMigrationIntegrationTest {
    @Test
    void upgradesPreviousMainWithV35AlreadyApplied(@TempDir Path previousMigrations) throws IOException {
        var resources = new PathMatchingResourcePatternResolver();
        for (var resource : resources.getResources("classpath:/db/migration/*.sql")) {
            String filename = resource.getFilename();
            if (!filename.startsWith("V34__")) {
                try (var content = resource.getInputStream()) {
                    Files.copy(content, previousMigrations.resolve(filename));
                }
            }
        }
        try (var db = new TestPostgres()) {
            var old = Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
                .locations("filesystem:" + previousMigrations.toString().replace('\\', '/'))
                .target("35").load();
            assertThat(old.migrate().targetSchemaVersion).isEqualTo("35");

            var appConfig = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml")).getFirst();
            var latest = Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
                .outOfOrder(Boolean.TRUE.equals(appConfig.getProperty("spring.flyway.out-of-order"))).load();
            assertThat(latest.migrate().migrationsExecuted).isEqualTo(3);
            assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("37");
            assertThat(latest.migrate().migrationsExecuted).isZero();
        }
    }

    @ParameterizedTest @ValueSource(strings={"CONFIRMED","FAILED","CLOSED"})
    void historicalPaidDemoGrowthIsRecoveredNetOfRefundsWithoutChangingTheWallet(String paymentStatus){
        try(var db=new TestPostgres()){
            Flyway.configure().dataSource(db.getJdbcUrl(),db.getUsername(),db.getPassword()).target("33").load().migrate();
            var jdbc=JdbcClient.create(new DriverManagerDataSource(db.getJdbcUrl(),db.getUsername(),db.getPassword()));
            jdbc.sql("UPDATE customer_order SET total_fen=60000,fulfillment_status='READY' WHERE order_no='CT-DEMO-SHIPPED'").update();
            jdbc.sql("UPDATE payment_record SET amount_fen=60000,status=:status WHERE channel_transaction_id='DEMO-SHIPPED-V1'").param("status",paymentStatus).update();
            jdbc.sql("INSERT INTO refund_record(id,tenant_id,order_id,amount_fen,reason,status,requested_by,previous_payment_status) SELECT gen_random_uuid(),tenant_id,id,10000,'迁移回归','SUCCEEDED',customer_id,'EXTERNAL_CONFIRMED' FROM customer_order WHERE order_no='CT-DEMO-SHIPPED'").update();
            var wallet=jdbc.sql("SELECT points_balance,points_adjustment_debt FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow();
            long ledgerCount=jdbc.sql("SELECT count(*) FROM points_ledger").query(Long.class).single();
            var flyway=Flyway.configure().dataSource(db.getJdbcUrl(),db.getUsername(),db.getPassword()).load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(4); // V34 through V37 after the V33 fixture.
            var account=jdbc.sql("SELECT growth_fen,level FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow();
            assertThat(((Number)account.get("growth_fen")).longValue()).isEqualTo("CONFIRMED".equals(paymentStatus)?50000:0);
            assertThat(account.get("level")).isEqualTo("CONFIRMED".equals(paymentStatus)?"TEA_REGULAR":"TEA_FRIEND");
            assertThat(jdbc.sql("SELECT points_balance,points_adjustment_debt FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow()).isEqualTo(wallet);
            assertThat(jdbc.sql("SELECT count(*) FROM points_ledger").query(Long.class).single()).isEqualTo(ledgerCount);
            assertThat(jdbc.sql("SELECT coalesce(sum(net_points),0) FROM points_order_projection").query(Long.class).single()).isZero();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.sql("SELECT growth_fen,level FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow()).isEqualTo(account);
        }
    }
    @ParameterizedTest @ValueSource(longs={690,10})
    void legacyDemoNetAwardsAreCorrectedOnceWithoutTouchingExplicitSeedOrAlreadyReversedAwards(long balance){
        try(var db=new TestPostgres()){
            Flyway.configure().dataSource(db.getJdbcUrl(),db.getUsername(),db.getPassword()).target("31").load().migrate();
            var jdbc=JdbcClient.create(new DriverManagerDataSource(db.getJdbcUrl(),db.getUsername(),db.getPassword()));
            // Emulate a 180 point demo award with 90 points already reversed by a partial refund.
            jdbc.sql("INSERT INTO points_order_projection(tenant_id,order_id,customer_id,net_points) SELECT tenant_id,id,customer_id,90 FROM customer_order WHERE order_no='CT-DEMO-SHIPPED'").update();
            jdbc.sql("INSERT INTO points_order_projection(tenant_id,order_id,customer_id,net_points) SELECT tenant_id,id,customer_id,0 FROM customer_order WHERE order_no='CT-DEMO-REFUNDED'").update();
            jdbc.sql("UPDATE membership SET points_balance=:balance WHERE customer_id='30000000-0000-0000-0000-000000000003'").param("balance",balance).update();
            var flyway=Flyway.configure().dataSource(db.getJdbcUrl(),db.getUsername(),db.getPassword()).load();
            assertThat(flyway.migrate().success).isTrue();
            var account=jdbc.sql("SELECT points_balance,points_adjustment_debt,growth_fen,level FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow();
            assertThat(((Number)account.get("points_balance")).longValue()).isEqualTo(Math.max(0,balance-90));
            assertThat(((Number)account.get("points_adjustment_debt")).longValue()).isEqualTo(Math.max(0,90-balance));
            assertThat(((Number)account.get("growth_fen")).longValue()).isEqualTo(15800);assertThat(account.get("level")).isEqualTo("TEA_FRIEND");
            assertThat(jdbc.sql("SELECT sum(net_points) FROM points_order_projection").query(Long.class).single()).isZero();
            assertThat(jdbc.sql("SELECT points FROM points_ledger WHERE reason='DEMO_SEED'").query(Long.class).single()).isEqualTo(600);
            assertThat(jdbc.sql("SELECT count(*) FROM points_ledger WHERE reason='DEMO_POINTS_CORRECTION'").query(Long.class).single()).isEqualTo(1);
            assertThat(jdbc.sql("SELECT points-debt_change FROM points_ledger WHERE reason='DEMO_POINTS_CORRECTION'").query(Long.class).single()).isEqualTo(-90);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.sql("SELECT points_balance,points_adjustment_debt,growth_fen,level FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow()).isEqualTo(account);
        }
    }
}
