package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public")
public class SurfaceLoginController {
    private final JdbcClient jdbc;
    private final PasswordLoginService passwords;
    private final TransactionTemplate transaction;

    public SurfaceLoginController(JdbcClient jdbc, PasswordLoginService passwords, TransactionTemplate transaction) {
        this.jdbc=jdbc; this.passwords=passwords; this.transaction=transaction;
    }

    @PostMapping("/admin/login")
    Map<String,Object> admin(@Valid @RequestBody Login body) {
        String id=passwords.authenticate(true,body.username(),body.password());
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        Instant expiry=Instant.now().plusSeconds(7200);
        jdbc.sql("INSERT INTO admin_session(id,admin_id,token_hash,expires_at) VALUES (:id,:admin::uuid,:hash,:expiry)")
                .param("id",UUID.randomUUID()).param("admin",id).param("hash",BearerSessionFilter.sha(token))
                .param("expiry",java.sql.Timestamp.from(expiry)).update();
        return Map.of("accessToken",token,"expiresAt",expiry,"roles",java.util.List.of("ADMIN"));
    }

    @PostMapping("/merchant-login")
    Map<String,Object> merchant(@Valid @RequestBody Login body) {
        String id=passwords.authenticate(false,body.username(),body.password());
        var memberships=jdbc.sql("""
                SELECT m.tenant_id::text,m.store_id::text,m.role,s.name store_name FROM staff_membership m
                JOIN platform_user u ON u.id=m.user_id AND u.status='ACTIVE'
                JOIN tenant t ON t.id=m.tenant_id AND t.status='ACTIVE'
                JOIN store s ON s.id=m.store_id AND s.tenant_id=m.tenant_id AND s.status='ACTIVE'
                WHERE m.user_id=:id::uuid AND m.status='ACTIVE' ORDER BY s.name,m.store_id
                """).param("id",id).query().listOfRows();
        if(memberships.isEmpty()) throw new ApiException(HttpStatus.FORBIDDEN,"MERCHANT_PERMISSION_REQUIRED","账号没有有效的门店成员身份");
        if(memberships.size()>1 && body.storeId()==null) return Map.of("status","SELECT_STORE","stores",memberships);
        var membership=memberships.stream().filter(m->body.storeId()==null||body.storeId().toString().equals(m.get("store_id")))
                .findFirst().orElseThrow(()->new ApiException(HttpStatus.FORBIDDEN,"STORE_NOT_ALLOWED","无权进入该门店"));
        return issueMerchantSession(id,membership.get("tenant_id").toString(),membership.get("store_id").toString());
    }

    @PostMapping("/merchant-register")
    Map<String,Object> register(@Valid @RequestBody Registration body) {
        String hash=passwords.encode(body.password());
        try { return transaction.execute(status->{
            var rows=jdbc.sql("""
                    SELECT i.id::text,i.tenant_id::text,i.store_id::text,i.role FROM staff_invitation i
                    JOIN tenant t ON t.id=i.tenant_id AND t.status='ACTIVE'
                    JOIN store s ON s.id=i.store_id AND s.tenant_id=i.tenant_id AND s.status='ACTIVE'
                    WHERE i.token_hash=:hash AND i.status='PENDING' AND i.expires_at>now() FOR UPDATE OF i
                    """).param("hash",BearerSessionFilter.sha(body.invitationCode())).query().listOfRows();
            if(rows.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVITATION_INVALID","邀请口令无效、过期或已使用");
            var invitation=rows.getFirst();
            String user=UUID.randomUUID().toString();
            jdbc.sql("INSERT INTO platform_user(id,display_name,status) VALUES (:id::uuid,:name,'ACTIVE')")
                    .param("id",user).param("name",body.displayName()).update();
            jdbc.sql("INSERT INTO merchant_credential(user_id,username,password_hash) VALUES (:id::uuid,:name,:hash)")
                    .param("id",user).param("name",body.username()).param("hash",hash).update();
            jdbc.sql("INSERT INTO staff_membership(tenant_id,store_id,user_id,role,status) VALUES (:tenant::uuid,:store::uuid,:user::uuid,:role,'ACTIVE')")
                    .param("tenant",invitation.get("tenant_id")).param("store",invitation.get("store_id"))
                    .param("user",user).param("role",invitation.get("role")).update();
            jdbc.sql("UPDATE staff_invitation SET status='ACCEPTED',accepted_by=:user::uuid WHERE id=:id::uuid")
                    .param("user",user).param("id",invitation.get("id")).update();
            jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id) VALUES (:t::uuid,:u::uuid,'STAFF_INVITATION_ACCEPTED','staff_membership',:u)")
                    .param("t",invitation.get("tenant_id")).param("u",user).update();
            return issueMerchantSession(user,invitation.get("tenant_id").toString(),invitation.get("store_id").toString());
        }); } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT,"USERNAME_EXISTS","登录名已被使用，请选择其他名称");
        }
    }

    private Map<String,Object> issueMerchantSession(String user,String tenant,String store) {
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        Instant expiry=Instant.now().plusSeconds(28800);
        jdbc.sql("INSERT INTO business_session(id,user_id,tenant_id,store_id,token_hash,client_type,expires_at) VALUES (:id,:user::uuid,:tenant::uuid,:store::uuid,:hash,'WEB',:expiry)")
                .param("id",UUID.randomUUID()).param("user",user).param("tenant",tenant).param("store",store)
                .param("hash",BearerSessionFilter.sha(token)).param("expiry",java.sql.Timestamp.from(expiry)).update();
        return Map.of("status","APPROVED","accessToken",token,"expiresAt",expiry,"storeId",store);
    }

    public record Login(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,64}") String username,
                        @NotBlank @Size(max=72) String password, UUID storeId) {}
    public record Registration(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,64}") String username,
                               @NotBlank @Size(min=12,max=72) String password,
                               @NotBlank @Size(max=80) String displayName,
                               @NotBlank @Pattern(regexp="[a-zA-Z0-9]{24,80}") String invitationCode) {}
}
