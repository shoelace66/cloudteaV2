package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/staff/invitations")
public class StaffInvitationController {
    private final JdbcClient jdbc;
    private final ActorContext actors;

    public StaffInvitationController(JdbcClient jdbc, ActorContext actors) {
        this.jdbc = jdbc;
        this.actors = actors;
    }

    @PostMapping("/accept")
    @Transactional
    Map<String, Object> accept(@Valid @RequestBody AcceptInvitation request) {
        ActorPrincipal actor = actors.require();
        var invitation = jdbc.sql("""
                SELECT i.id::text,i.tenant_id::text,i.store_id::text,i.role,i.status,(i.expires_at<=now()) expired
                FROM staff_invitation i
                JOIN tenant t ON t.id=i.tenant_id AND t.status='ACTIVE'
                JOIN store s ON s.id=i.store_id AND s.tenant_id=i.tenant_id AND s.status='ACTIVE'
                WHERE i.token_hash=:hash
                FOR UPDATE OF i
                """).param("hash", sha(request.invitationCode())).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVITATION_NOT_FOUND", "邀请口令无效"));
        if (!"PENDING".equals(invitation.get("status"))) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_ALREADY_USED", "邀请已使用或已撤销");
        }
        if (Boolean.TRUE.equals(invitation.get("expired"))) {
            jdbc.sql("UPDATE staff_invitation SET status='EXPIRED' WHERE id=:id::uuid")
                    .param("id", invitation.get("id")).update();
            throw new ApiException(HttpStatus.GONE, "INVITATION_EXPIRED", "邀请已过期，请联系店主重新生成");
        }
        jdbc.sql("""
                INSERT INTO staff_membership(tenant_id,store_id,user_id,role,status)
                VALUES (:tenant::uuid,:store::uuid,:user::uuid,:role,'ACTIVE')
                ON CONFLICT(tenant_id,store_id,user_id)
                DO UPDATE SET role=EXCLUDED.role,status='ACTIVE'
                """).param("tenant", invitation.get("tenant_id")).param("store", invitation.get("store_id"))
                .param("user", actor.actorId()).param("role", invitation.get("role")).update();
        jdbc.sql("UPDATE staff_invitation SET status='ACCEPTED',accepted_by=:user::uuid WHERE id=:id::uuid AND status='PENDING'")
                .param("user", actor.actorId()).param("id", invitation.get("id")).update();
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (:t::uuid,:a::uuid,'STAFF_INVITATION_ACCEPTED','staff_membership',:id,CAST(:detail AS jsonb))")
                .param("t", invitation.get("tenant_id")).param("a", actor.actorId()).param("id", actor.actorId())
                .param("detail", "{\"role\":\"" + invitation.get("role") + "\",\"storeId\":\"" + invitation.get("store_id") + "\"}").update();
        return Map.of("status", "ACCEPTED", "tenantId", invitation.get("tenant_id"), "storeId", invitation.get("store_id"),
                "role", invitation.get("role"), "sessionRefreshRequired", true);
    }

    private String sha(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public record AcceptInvitation(
            @NotBlank @Size(min = 24, max = 80) @Pattern(regexp = "[0-9a-zA-Z]+") String invitationCode) {}
}
