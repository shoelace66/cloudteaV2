package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class PublicTenantScope {
    private final JdbcClient jdbc;
    private final String appId,configuredTenant;
    private final boolean dev;
    public PublicTenantScope(JdbcClient jdbc,@Value("${cloudtea.wechat.app-id:}")String appId,
                             @Value("${cloudtea.wechat.default-tenant-id:}")String tenant,
                             @Value("${cloudtea.security.dev-auth-enabled:false}")boolean dev){
        this.jdbc=jdbc;this.appId=appId;this.configuredTenant=tenant;this.dev=dev;
    }
    public String tenant(){
        if(!appId.isBlank()){
            var binding=jdbc.sql("SELECT tenant_id::text,status FROM wechat_app_binding WHERE app_id=:app").param("app",appId).query().listOfRows();
            if(!binding.isEmpty()){
                if(!"ACTIVE".equals(binding.getFirst().get("status")))throw unavailable();
                return binding.getFirst().get("tenant_id").toString();
            }
            if(!configuredTenant.isBlank())return configuredTenant;
        }
        if(dev)return "10000000-0000-0000-0000-000000000001";
        throw unavailable();
    }
    public String validate(String requested){
        String tenant=tenant();
        if(requested!=null&&!tenant.equals(requested))
            throw new ApiException(HttpStatus.NOT_FOUND,"TENANT_NOT_FOUND","小程序租户不可用");
        return tenant;
    }
    private ApiException unavailable(){return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_APP_NOT_BOUND","小程序尚未绑定租户");}
}
