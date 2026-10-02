package com.cloudtea.integration;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ExternalServiceBootstrapTest {
    @Test void missingCredentialsCannotEnableService() {
        var jdbc=mock(JdbcClient.class);
        var env=new MockEnvironment().withProperty("CLOUDTEA_TEXT_BASE_URL","https://example.com/v1")
                .withProperty("CLOUDTEA_TEXT_MODEL","model").withProperty("CLOUDTEA_TEXT_CREDENTIAL_ENV","TEST_API_KEY");
        new ExternalServiceBootstrap(jdbc,env).run(null);
        verifyNoInteractions(jdbc);
    }
    @Test void deploymentDefaultsKeepExistingAdminEditsAndNeverStoreSecretValue() {
        var jdbc=mock(JdbcClient.class);var statement=mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(statement);when(statement.param(anyString(),any())).thenReturn(statement);
        var env=new MockEnvironment().withProperty("CLOUDTEA_TEXT_BASE_URL","https://example.com/v1")
                .withProperty("CLOUDTEA_TEXT_MODEL","model").withProperty("CLOUDTEA_TEXT_CREDENTIAL_ENV","TEST_API_KEY")
                .withProperty("TEST_API_KEY","test-secret-value");
        new ExternalServiceBootstrap(jdbc,env).run(null);
        var sql=ArgumentCaptor.forClass(String.class);verify(jdbc).sql(sql.capture());
        assertThat(sql.getValue()).contains("ON CONFLICT(service_key) DO NOTHING");
        verify(statement).param("credential","TEST_API_KEY");verify(statement,never()).param(anyString(),eq("test-secret-value"));
        verify(statement).update();
    }
}
