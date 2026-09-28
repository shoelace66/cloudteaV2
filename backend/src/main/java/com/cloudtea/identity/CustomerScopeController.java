package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class CustomerScopeController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final AuthenticatedSessionContext sessions;
    private final WechatIdentityService identities;
    public CustomerScopeController(JdbcClient jdbc,ActorContext actors,AuthenticatedSessionContext sessions,WechatIdentityService identities){
        this.jdbc=jdbc;this.actors=actors;this.sessions=sessions;this.identities=identities;
    }
    @PostMapping("/store-switch")
    @Transactional
    public Map<String,Object> switchStore(@Valid @RequestBody SwitchStore request){
        var actor=actors.requireCustomer();var session=sessions.current();
        if(session==null||!"MINIPROGRAM".equals(session.clientType())||session.appId()==null)
            throw new ApiException(HttpStatus.FORBIDDEN,"MINIPROGRAM_SESSION_REQUIRED","请使用小程序微信登录");
        if(session.scopeVersion()!=request.expectedScopeVersion())
            throw new ApiException(HttpStatus.CONFLICT,"SCOPE_VERSION_CONFLICT","门店范围已变化，请重新登录");
        if(!jdbc.sql("SELECT count(*)>0 FROM wechat_app_binding WHERE app_id=:app AND tenant_id=:t::uuid AND status='ACTIVE'")
                .param("app",session.appId()).param("t",actor.tenantId()).query(Boolean.class).single())
            throw new ApiException(HttpStatus.FORBIDDEN,"WECHAT_APP_DISABLED","小程序绑定不可用");
        identities.requireStore(actor.tenantId(),request.storeId().toString());
        jdbc.sql("UPDATE business_session SET revoked_at=now() WHERE id=:id").param("id",session.id()).update();
        jdbc.sql("UPDATE customer_agent_run SET status='CANCELLED',phase='SCOPE_CHANGED',fence=fence+1,revision=revision+1,lease_until=NULL,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND status IN ('QUEUED','RUNNING','WAITING_CONFIRMATION')")
                .param("t",actor.tenantId()).param("s",actor.storeId()).param("c",actor.actorId()).update();
        jdbc.sql("UPDATE customer_agent_action SET status='EXPIRED' WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND status='PENDING'")
                .param("t",actor.tenantId()).param("s",actor.storeId()).param("c",actor.actorId()).update();
        return identities.issue(UUID.fromString(actor.actorId()),actor.tenantId(),request.storeId().toString(),session.appId(),session.scopeVersion()+1);
    }
    public record SwitchStore(@NotNull UUID storeId,@Positive long expectedScopeVersion){}
}
