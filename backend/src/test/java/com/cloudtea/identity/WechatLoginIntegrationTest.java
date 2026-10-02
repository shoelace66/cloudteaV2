package com.cloudtea.identity;

import com.cloudtea.database.TestPostgres;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=false","cloudtea.ai.enabled=false",
        "cloudtea.customer-agent.worker-enabled=false","cloudtea.wechat.app-id=wx-test",
        "cloudtea.wechat.default-tenant-id=10000000-0000-0000-0000-000000000001",
        "cloudtea.wechat.default-store-id=20000000-0000-0000-0000-000000000001","logging.level.root=WARN"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext
class WechatLoginIntegrationTest {
    static final TestPostgres postgres=new TestPostgres();
    @AfterAll static void stop(){postgres.close();}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean WechatCodeGateway codes;
    @BeforeEach void configured(){when(codes.configured()).thenReturn(true);}
    @Test void sameWechatIdentityReceivesCustomerSessionWithoutMerchantPrivileges() throws Exception {
        String openid="verify-"+UUID.randomUUID();when(codes.exchange(anyString())).thenReturn(openid);
        var first=login("first-code");var second=login("second-code");
        assertThat(first.path("userId").asText()).isEqualTo(second.path("userId").asText());
        assertThat(first.path("accessToken").asText()).isNotEqualTo(second.path("accessToken").asText());
        mvc.perform(get("/api/v1/me/addresses").header("Authorization","Bearer "+first.path("accessToken").asText())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/merchant/knowledge").header("Authorization","Bearer "+first.path("accessToken").asText())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/external-services").header("Authorization","Bearer "+first.path("accessToken").asText())).andExpect(status().isForbidden());
    }
    @Test void clientCannotSubmitAnOpenIdOrImpersonateThroughHeaders() throws Exception {
        mvc.perform(post("/api/v1/auth/wechat").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"code\",\"openid\":\"forged\"}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/me/addresses").header("X-WX-OPENID","forged").header("X-Dev-Actor","customer")).andExpect(status().isUnauthorized());
        verify(codes,never()).exchange(anyString());
    }
    @Test void readinessDoesNotExposeSecretsAndMissingCredentialsFailClearly() throws Exception {
        when(codes.configured()).thenReturn(false);
        mvc.perform(get("/api/v1/public/auth-capabilities")).andExpect(status().isOk()).andExpect(jsonPath("$.wechatConfigured").value(false));
        mvc.perform(post("/api/v1/auth/wechat").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"code\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.error.code").value("WECHAT_NOT_CONFIGURED"));
    }
    @Test void unavailableStoreDoesNotIssueSession() throws Exception {
        when(codes.exchange(anyString())).thenReturn("verify-"+UUID.randomUUID());
        mvc.perform(post("/api/v1/auth/wechat").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"code\",\"storeId\":\""+UUID.randomUUID()+"\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("STORE_UNAVAILABLE"));
    }
    private com.fasterxml.jackson.databind.JsonNode login(String code) throws Exception {
        var response=mvc.perform(post("/api/v1/auth/wechat").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\""+code+"\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return json.readTree(response);
    }
}
