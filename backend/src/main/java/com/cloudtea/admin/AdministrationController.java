package com.cloudtea.admin;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.PasswordLoginService;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
public class AdministrationController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final PasswordLoginService passwords;
    private final ObjectMapper json;

    public AdministrationController(JdbcClient jdbc,ActorContext actors,PasswordLoginService passwords,ObjectMapper json) {
        this.jdbc=jdbc; this.actors=actors; this.passwords=passwords; this.json=json;
    }

    @GetMapping("/overview")
    Map<String,Object> overview() {
        actors.requireAdmin();
        var metrics=jdbc.sql("""
                SELECT (SELECT count(*) FROM tenant) tenants,
                (SELECT count(*) FROM store WHERE status='ACTIVE') active_stores,
                (SELECT count(*) FROM platform_user WHERE status='ACTIVE') active_users,
                (SELECT count(*) FROM document_version WHERE status='REVIEWING') reviewing_versions,
                ((SELECT count(*) FROM ai_run WHERE created_at>now()-interval '24 hours') +
                 (SELECT count(*) FROM customer_agent_run WHERE created_at>now()-interval '24 hours')) recent_ai_runs,
                ((SELECT count(*) FROM ai_run WHERE created_at>now()-interval '24 hours' AND status='FAILED') +
                 (SELECT count(*) FROM customer_agent_run WHERE created_at>now()-interval '24 hours' AND status='FAILED')) recent_ai_failures,
                (SELECT count(*) FROM service_ticket WHERE status IN ('OPEN','IN_PROGRESS')) open_tickets
                """).query().singleRow();
        return Map.of("asOf",Instant.now(),"metrics",metrics,"scope","PLATFORM","definition","当前数据库实时计数；AI 运行口径为过去 24 小时");
    }

    @GetMapping("/tenants")
    List<Map<String,Object>> tenants() {
        actors.requireAdmin();
        return jdbc.sql("""
                SELECT t.id::text,t.name,t.status,t.created_at,
                  (SELECT count(*) FROM store s WHERE s.tenant_id=t.id) store_count,
                  (SELECT count(*) FROM product p WHERE p.tenant_id=t.id AND p.status='PUBLISHED') published_products
                FROM tenant t ORDER BY t.created_at DESC LIMIT 500
                """).query().listOfRows();
    }

    @GetMapping("/stores")
    List<Map<String,Object>> stores() {
        actors.requireAdmin();
        return jdbc.sql("""
                SELECT s.id::text,s.tenant_id::text,s.name,s.address,s.status,t.name tenant_name,
                  (SELECT count(*) FROM staff_membership m WHERE m.store_id=s.id AND m.status='ACTIVE') staff_count
                FROM store s JOIN tenant t ON t.id=s.tenant_id ORDER BY t.name,s.name LIMIT 500
                """).query().listOfRows();
    }

    @GetMapping("/users")
    List<Map<String,Object>> users() {
        actors.requireAdmin();
        return jdbc.sql("""
                SELECT u.id::text,u.display_name,u.status,u.created_at,c.username,
                  coalesce((SELECT string_agg(s.name||' / '||m.role,', ' ORDER BY s.name)
                    FROM staff_membership m JOIN store s ON s.id=m.store_id
                    WHERE m.user_id=u.id AND m.status='ACTIVE'),'顾客') memberships
                FROM platform_user u LEFT JOIN merchant_credential c ON c.user_id=u.id
                ORDER BY u.created_at DESC LIMIT 500
                """).query().listOfRows();
    }

    @GetMapping("/knowledge")
    List<Map<String,Object>> knowledge() {
        actors.requireAdmin();
        return jdbc.sql("""
                SELECT d.id::text,d.title,d.visibility,d.withdrawn_at,d.active_version_id::text,
                       coalesce(t.name,'平台公共资料') tenant_name,v.version_no,v.status,v.chunk_count,v.reviewed_at
                FROM document d JOIN knowledge_scope ks ON ks.id=d.scope_id
                LEFT JOIN tenant t ON t.id=ks.owner_tenant_id
                LEFT JOIN LATERAL (SELECT version_no,status,chunk_count,reviewed_at FROM document_version
                    WHERE document_id=d.id ORDER BY version_no DESC LIMIT 1) v ON true
                ORDER BY d.created_at DESC LIMIT 500
                """).query().listOfRows();
    }

    @GetMapping("/audit")
    List<Map<String,Object>> audit() {
        actors.requireAdmin();
        // Only platform administration events are returned; tenant conversation/PII is not exposed here.
        return jdbc.sql("""
                SELECT id::text,actor_id::text,action,resource_type,resource_id,detail::text,created_at
                FROM audit_log WHERE action LIKE 'ADMIN_%' ORDER BY created_at DESC LIMIT 200
                """).query().listOfRows();
    }

    @PatchMapping("/tenants/{id}/status")
    @Transactional
    Map<String,String> tenantStatus(@PathVariable UUID id,@Valid @RequestBody StatusChange body) {
        actors.requireAdmin();
        ensureUpdated(jdbc.sql("UPDATE tenant SET status=:status WHERE id=:id").param("status",body.status()).param("id",id).update());
        if(body.status().equals("DISABLED")) jdbc.sql("UPDATE business_session SET revoked_at=now() WHERE tenant_id=:id AND revoked_at IS NULL").param("id",id).update();
        record("ADMIN_TENANT_STATUS","tenant",id,Map.of("status",body.status(),"reason",body.reason()));
        return Map.of("status",body.status());
    }

    @PatchMapping("/stores/{id}/status")
    @Transactional
    Map<String,String> storeStatus(@PathVariable UUID id,@Valid @RequestBody StatusChange body) {
        actors.requireAdmin();
        ensureUpdated(jdbc.sql("UPDATE store SET status=:status WHERE id=:id").param("status",body.status()).param("id",id).update());
        if(body.status().equals("DISABLED")) jdbc.sql("UPDATE business_session SET revoked_at=now() WHERE store_id=:id AND revoked_at IS NULL").param("id",id).update();
        record("ADMIN_STORE_STATUS","store",id,Map.of("status",body.status(),"reason",body.reason()));
        return Map.of("status",body.status());
    }

    @PatchMapping("/users/{id}/status")
    @Transactional
    Map<String,String> userStatus(@PathVariable UUID id,@Valid @RequestBody StatusChange body) {
        actors.requireAdmin();
        ensureUpdated(jdbc.sql("UPDATE platform_user SET status=:status WHERE id=:id").param("status",body.status()).param("id",id).update());
        if(body.status().equals("DISABLED")) jdbc.sql("UPDATE business_session SET revoked_at=now() WHERE user_id=:id AND revoked_at IS NULL").param("id",id).update();
        record("ADMIN_USER_STATUS","platform_user",id,Map.of("status",body.status(),"reason",body.reason()));
        return Map.of("status",body.status());
    }

    @PutMapping("/users/{id}/merchant-credential")
    @Transactional
    Map<String,String> merchantCredential(@PathVariable UUID id,@Valid @RequestBody Credential body) {
        actors.requireAdmin();
        if(jdbc.sql("SELECT count(*) FROM staff_membership m JOIN platform_user u ON u.id=m.user_id WHERE m.user_id=:id AND m.status='ACTIVE' AND u.status='ACTIVE'")
                .param("id",id).query(Integer.class).single()==0)
            throw new ApiException(HttpStatus.CONFLICT,"NOT_MERCHANT","仅能为已有有效商家成员配置工作台账号，不会提升顾客权限");
        String hash=passwords.encode(body.password());
        try {
            jdbc.sql("""
                    INSERT INTO merchant_credential(user_id,username,password_hash) VALUES (:id,:name,:hash)
                    ON CONFLICT(user_id) DO UPDATE SET username=EXCLUDED.username,password_hash=EXCLUDED.password_hash,
                    failed_attempts=0,locked_until=NULL,updated_at=now()
                    """).param("id",id).param("name",body.username()).param("hash",hash).update();
        } catch(DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT,"USERNAME_EXISTS","登录名已被使用");
        }
        jdbc.sql("UPDATE business_session SET revoked_at=now() WHERE user_id=:id AND client_type='WEB' AND revoked_at IS NULL").param("id",id).update();
        record("ADMIN_MERCHANT_CREDENTIAL_SET","platform_user",id,Map.of("username",body.username()));
        return Map.of("status","UPDATED");
    }

    private void ensureUpdated(int count) {
        if(count!=1) throw new ApiException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND","记录不存在");
    }
    private void record(String action,String type,UUID id,Map<String,String> detail) {
        try {
            jdbc.sql("INSERT INTO audit_log(actor_id,action,resource_type,resource_id,detail) VALUES (:actor::uuid,:action,:type,:id,CAST(:detail AS jsonb))")
                    .param("actor",actors.requireAdmin().actorId()).param("action",action).param("type",type).param("id",id.toString())
                    .param("detail",json.writeValueAsString(detail)).update();
        } catch(JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }
    public record StatusChange(@NotBlank @Pattern(regexp="ACTIVE|DISABLED") String status,@NotBlank @Size(min=5,max=300) String reason) {}
    public record Credential(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,64}") String username,@NotBlank @Size(min=12,max=72) String password) {}
}
