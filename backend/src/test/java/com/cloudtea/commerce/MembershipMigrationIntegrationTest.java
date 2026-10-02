package com.cloudtea.commerce;

import com.cloudtea.database.TestPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;

class MembershipMigrationIntegrationTest {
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
            assertThat(((Number)account.get("growth_fen")).longValue()).isZero();assertThat(account.get("level")).isEqualTo("TEA_FRIEND");
            assertThat(jdbc.sql("SELECT sum(net_points) FROM points_order_projection").query(Long.class).single()).isZero();
            assertThat(jdbc.sql("SELECT points FROM points_ledger WHERE reason='DEMO_SEED'").query(Long.class).single()).isEqualTo(600);
            assertThat(jdbc.sql("SELECT count(*) FROM points_ledger WHERE reason='DEMO_POINTS_CORRECTION'").query(Long.class).single()).isEqualTo(1);
            assertThat(jdbc.sql("SELECT points-debt_change FROM points_ledger WHERE reason='DEMO_POINTS_CORRECTION'").query(Long.class).single()).isEqualTo(-90);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.sql("SELECT points_balance,points_adjustment_debt,growth_fen,level FROM membership WHERE customer_id='30000000-0000-0000-0000-000000000003'").query().singleRow()).isEqualTo(account);
        }
    }
}
