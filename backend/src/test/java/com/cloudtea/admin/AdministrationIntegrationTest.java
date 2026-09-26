package com.cloudtea.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Runs against a disposable PostgreSQL+pgvector database supplied explicitly by the verifier. */
@SpringBootTest(properties={"cloudtea.security.dev-auth-enabled=false","cloudtea.ai.enabled=false","cloudtea.ai.worker.initial-delay-ms=600000","logging.level.root=WARN"})
@AutoConfigureMockMvc
@EnabledIfSystemProperty(named="cloudtea.test.jdbc-url",matches=".+")
@Transactional
class AdministrationIntegrationTest {
    static final String ADMIN_NAME="verification_admin", ADMIN_PASSWORD="verification-admin-password";
    static final String TENANT="10000000-0000-0000-0000-000000000001", STORE="20000000-0000-0000-0000-000000000001";
    static final String OWNER="30000000-0000-0000-0000-000000000001", STAFF="30000000-0000-0000-0000-000000000002", CUSTOMER="30000000-0000-0000-0000-000000000003";
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->System.getProperty("cloudtea.test.jdbc-url"));
        r.add("spring.datasource.username",()->System.getProperty("cloudtea.test.jdbc-username","cloudtea"));
        r.add("spring.datasource.password",()->System.getProperty("cloudtea.test.jdbc-password",""));
        r.add("cloudtea.admin.bootstrap-username",()->ADMIN_NAME);
        r.add("cloudtea.admin.bootstrap-password-hash",()->new BCryptPasswordEncoder(10).encode(ADMIN_PASSWORD));
    }
    @Autowired MockMvc mvc; @Autowired JdbcClient jdbc; @Autowired ObjectMapper json;
    JsonNode expect(MvcResult result,int status)throws Exception {
        assertThat(result.getResponse().getStatus()).withFailMessage(result.getResponse().getContentAsString()).isEqualTo(status);
        return result.getResponse().getContentAsByteArray().length==0?json.nullNode():json.readTree(result.getResponse().getContentAsByteArray());
    }
    JsonNode postJson(String path,String token,Object body,int status)throws Exception {
        return expect(mvc.perform(post(path).header("Authorization",token==null?"":"Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn(),status);
    }
    String adminToken()throws Exception {return postJson("/api/v1/public/admin/login",null,Map.of("username",ADMIN_NAME,"password",ADMIN_PASSWORD),200).path("accessToken").asText();}
    String businessToken(String user)throws Exception {
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        jdbc.sql("INSERT INTO business_session(id,user_id,tenant_id,store_id,token_hash,client_type,expires_at) VALUES (:id,:u::uuid,:t::uuid,:s::uuid,:hash,'WEB',now()+interval '1 hour')")
                .param("id",UUID.randomUUID()).param("u",user).param("t",TENANT).param("s",STORE).param("hash",sha(token)).update();
        return token;
    }
    static String sha(String value)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}

    @Test void rejectsAnonymousDevAndTenantIdentitiesFromAdministration()throws Exception {
        expect(mvc.perform(get("/api/v1/admin/overview")).andReturn(),401);
        expect(mvc.perform(get("/api/v1/admin/overview").header("X-Dev-Actor","admin")).andReturn(),401);
        for(String id:List.of(OWNER,STAFF,CUSTOMER))
            expect(mvc.perform(get("/api/v1/admin/overview").header("Authorization","Bearer "+businessToken(id))).andReturn(),403);
    }
    @Test void adminLoginHasRealDataAndCannotEnterBusinessEndpoints()throws Exception {
        String token=adminToken();
        for(String path:List.of("overview","tenants","stores","users","knowledge","audit"))
            expect(mvc.perform(get("/api/v1/admin/"+path).header("Authorization","Bearer "+token)).andReturn(),200);
        var identity=expect(mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer "+token)).andReturn(),200);
        assertThat(identity.path("roles").toString()).isEqualTo("[\"ADMIN\"]");
        expect(mvc.perform(get("/api/v1/merchant/dashboard").header("Authorization","Bearer "+token)).andReturn(),403);
        expect(mvc.perform(get("/api/v1/customer/profile").header("Authorization","Bearer "+token)).andReturn(),403);
        postJson("/api/v1/auth/logout",token,Map.of(),200);
        expect(mvc.perform(get("/api/v1/admin/overview").header("Authorization","Bearer "+token)).andReturn(),401);
    }
    @Test void failedPasswordsLockOutAndNeverIssueToken()throws Exception {
        for(int i=0;i<5;i++)postJson("/api/v1/public/admin/login",null,Map.of("username",ADMIN_NAME,"password","incorrect-password"),401);
        postJson("/api/v1/public/admin/login",null,Map.of("username",ADMIN_NAME,"password",ADMIN_PASSWORD),429);
    }
    @Test void credentialProvisionRequiresExistingMerchantAndAllowsStandaloneWebLogin()throws Exception {
        String admin=adminToken();
        var body=Map.of("username","verification_owner","password","verification-owner-password");
        expect(mvc.perform(put("/api/v1/admin/users/"+CUSTOMER+"/merchant-credential").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn(),409);
        expect(mvc.perform(put("/api/v1/admin/users/"+OWNER+"/merchant-credential").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn(),200);
        String merchant=postJson("/api/v1/public/merchant-login",null,body,200).path("accessToken").asText();
        expect(mvc.perform(get("/api/v1/merchant/dashboard").header("Authorization","Bearer "+merchant)).andReturn(),200);
        expect(mvc.perform(get("/api/v1/admin/users").header("Authorization","Bearer "+merchant)).andReturn(),403);
        postJson("/api/v1/public/merchant-login",null,Map.of("username","verification_owner","password","verification-owner-password","storeId",UUID.randomUUID()),403);
    }
    @Test void invitationRegistersStaffExactlyOnceWithoutMiniProgram()throws Exception {
        var invite=postJson("/api/v1/merchant/staff/invitations",businessToken(OWNER),Map.of("role","STAFF"),200);
        var registration=Map.of("username","invite_"+UUID.randomUUID().toString().substring(0,8),"password","invitation-password-long","displayName","验证店员","invitationCode",invite.path("invitationCode").asText());
        String token=postJson("/api/v1/public/merchant-register",null,registration,200).path("accessToken").asText();
        var identity=expect(mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer "+token)).andReturn(),200);
        assertThat(identity.path("roles").toString()).contains("STAFF").doesNotContain("OWNER","ADMIN");
        assertThat(identity.path("storeId").asText()).isEqualTo(STORE);
        postJson("/api/v1/public/merchant-register",null,registration,400);
    }
    @Test void disablingTenantRevokesItsSessionsAndIsAudited()throws Exception {
        String admin=adminToken(),customer=businessToken(CUSTOMER);
        expect(mvc.perform(patch("/api/v1/admin/tenants/"+TENANT+"/status").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("status","DISABLED","reason","集成测试暂时停用")))).andReturn(),200);
        expect(mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer "+customer)).andReturn(),401);
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action='ADMIN_TENANT_STATUS' AND resource_id=:id").param("id",TENANT).query(Integer.class).single()).isGreaterThan(0);
        expect(mvc.perform(get("/api/v1/admin/overview").header("Authorization","Bearer "+admin)).andReturn(),200);
    }
}
