package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.UUID;

@Component
public class AuthenticatedSessionContext {
    public record Session(UUID id,String clientType,String appId,long scopeVersion){}
    private final JdbcClient jdbc;
    public AuthenticatedSessionContext(JdbcClient jdbc){this.jdbc=jdbc;}
    public Session current(){
        var auth=SecurityContextHolder.getContext().getAuthentication();
        return auth!=null&&auth.getDetails() instanceof Session session?session:null;
    }
    public void lockIfTransactional(){
        var session=current();
        if(session==null||!TransactionSynchronizationManager.isActualTransactionActive())return;
        boolean valid=!jdbc.sql("SELECT id FROM business_session WHERE id=:id AND scope_version=:version AND revoked_at IS NULL AND expires_at>now() FOR UPDATE")
                .param("id",session.id()).param("version",session.scopeVersion()).query(UUID.class).list().isEmpty();
        if(!valid)throw new ApiException(HttpStatus.UNAUTHORIZED,"SESSION_REVOKED","登录范围已变化，请重新登录");
    }
}
