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
    void migratesPgvectorSchemaAndSeedsExplicitDemoTenant() throws Exception {
        var result = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration").load().migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("15");
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var rows = statement.executeQuery("select name from tenant where id='10000000-0000-0000-0000-000000000001'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).contains("演示租户");
        }
    }
}
