package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class WebLoginController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final boolean demo;
    public WebLoginController(JdbcClient jdbc, ActorContext actors, @Value("${cloudtea.security.dev-auth-enabled:false}") boolean demo) {
        this.jdbc=jdbc; this.actors=actors; this.demo=demo;
    }
    @GetMapping("/public/runtime")
    Map<String,Object> runtime() { return Map.of("demoMode",demo,"version","2.0.0","loginMethod","MERCHANT_PASSWORD","surfaces",java.util.List.of("CUSTOMER_MINIPROGRAM","MERCHANT_WEB","ADMIN_WEB")); }
    @GetMapping("/auth/me")
    Map<String,Object> me() { var a=actors.require();return Map.of("actorId",a.actorId(),"tenantId",a.tenantId(),"storeId",a.storeId(),"roles",a.roles(),"demoMode",demo); }

    @PostMapping("/public/web-login")
    @Transactional
    Map<String,Object> begin() {
        jdbc.sql("DELETE FROM web_login_challenge WHERE expires_at<now()-interval '1 day'").update();
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        String code=UUID.randomUUID().toString().replace("-", "").substring(0,12).toUpperCase();
        UUID id=UUID.randomUUID();
        jdbc.sql("INSERT INTO web_login_challenge(id,poll_token_hash,approval_code,expires_at) VALUES (:id,:hash,:code,now()+interval '5 minutes')")
                .param("id",id).param("hash",BearerSessionFilter.sha(token)).param("code",code).update();
        return Map.of("pollToken",token,"approvalCode",code,"expiresInSeconds",300);
    }

    @PostMapping("/auth/web-login/approve")
    @Transactional
    Map<String,Object> approve(@Valid @RequestBody Approval body) {
        var a=actors.requireMerchant();
        int count=jdbc.sql("UPDATE web_login_challenge SET user_id=:u::uuid,tenant_id=:t::uuid,store_id=:s::uuid WHERE approval_code=:code AND expires_at>now() AND consumed_at IS NULL AND user_id IS NULL")
                .param("u",a.actorId()).param("t",a.tenantId()).param("s",a.storeId()).param("code",body.code()).update();
        if(count!=1)throw new ApiException(HttpStatus.CONFLICT,"LOGIN_CODE_EXPIRED","登录码已过期或已确认，请在电脑重新获取");
        return Map.of("status","APPROVED");
    }

    @PostMapping("/public/web-login/exchange")
    @Transactional
    Map<String,Object> exchange(@Valid @RequestBody Poll body) {
        var rows=jdbc.sql("SELECT * FROM web_login_challenge WHERE poll_token_hash=:hash AND expires_at>now() AND consumed_at IS NULL FOR UPDATE")
                .param("hash",BearerSessionFilter.sha(body.pollToken())).query().listOfRows();
        if(rows.isEmpty())throw new ApiException(HttpStatus.GONE,"LOGIN_EXPIRED","登录请求已过期，请重新获取");
        var row=rows.getFirst();
        if(row.get("user_id")==null)return Map.of("status","WAITING");
        // Recheck staff status at exchange, not just at mobile approval.
        if(jdbc.sql("SELECT count(*) FROM staff_membership m JOIN platform_user u ON u.id=m.user_id JOIN tenant t ON t.id=m.tenant_id AND t.status='ACTIVE' JOIN store s ON s.id=m.store_id AND s.tenant_id=m.tenant_id AND s.status='ACTIVE' WHERE m.user_id=:u AND m.tenant_id=:t AND m.store_id=:s AND m.status='ACTIVE' AND u.status='ACTIVE'")
                .param("u",row.get("user_id")).param("t",row.get("tenant_id")).param("s",row.get("store_id")).query(Integer.class).single()==0)
            throw new ApiException(HttpStatus.FORBIDDEN,"STAFF_DISABLED","商家身份已失效");
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        Instant expires=Instant.now().plusSeconds(28800);
        jdbc.sql("INSERT INTO business_session(id,user_id,tenant_id,store_id,token_hash,client_type,expires_at) VALUES (:id,:u,:t,:s,:hash,'WEB',:expires)")
                .param("id",UUID.randomUUID()).param("u",row.get("user_id")).param("t",row.get("tenant_id")).param("s",row.get("store_id"))
                .param("hash",BearerSessionFilter.sha(token)).param("expires",java.sql.Timestamp.from(expires)).update();
        jdbc.sql("UPDATE web_login_challenge SET consumed_at=now() WHERE id=:id").param("id",row.get("id")).update();
        return Map.of("status","APPROVED","accessToken",token,"expiresAt",expires);
    }
    @PostMapping("/auth/logout")
    @Transactional
    void logout(@RequestHeader("Authorization") String authorization) {
        actors.require();
        jdbc.sql("UPDATE business_session SET revoked_at=now() WHERE token_hash=:hash")
                .param("hash",BearerSessionFilter.sha(authorization.replaceFirst("^Bearer ",""))).update();
        jdbc.sql("UPDATE admin_session SET revoked_at=now() WHERE token_hash=:hash")
                .param("hash",BearerSessionFilter.sha(authorization.replaceFirst("^Bearer ",""))).update();
    }
    public record Approval(@NotBlank @Pattern(regexp="[A-F0-9]{12}") String code) {}
    public record Poll(@NotBlank @Pattern(regexp="[a-f0-9-]{72}") String pollToken) {}
}
