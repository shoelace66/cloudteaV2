package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class ActorContext {
    private AuthenticatedSessionContext sessions;
    @org.springframework.beans.factory.annotation.Autowired
    void sessionContext(AuthenticatedSessionContext sessions){this.sessions=sessions;}
    public ActorPrincipal require() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();
        if (principal instanceof ActorPrincipal actor) {
            if(sessions!=null)sessions.lockIfTransactional();
            return actor;
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
    }

    public ActorPrincipal requireAdmin() {
        ActorPrincipal actor = require();
        if (!actor.hasRole("ADMIN")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_PERMISSION_REQUIRED", "当前操作需要平台管理员身份");
        }
        return actor;
    }

    public ActorPrincipal requireMerchant() {
        ActorPrincipal actor = require();
        if (!actor.hasRole("OWNER") && !actor.hasRole("STAFF")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MERCHANT_PERMISSION_REQUIRED", "当前账号没有商家权限");
        }
        return actor;
    }

    public ActorPrincipal requireOwner() {
        ActorPrincipal actor = require();
        if (!actor.hasRole("OWNER")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_PERMISSION_REQUIRED", "当前操作需要店主权限");
        }
        return actor;
    }

    public ActorPrincipal requireCustomer() {
        ActorPrincipal actor = require();
        if (!actor.hasRole("CUSTOMER")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_PERMISSION_REQUIRED", "当前操作需要顾客身份");
        }
        return actor;
    }
}
