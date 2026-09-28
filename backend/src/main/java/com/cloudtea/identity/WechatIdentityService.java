package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class WechatIdentityService {
    private final JdbcClient jdbc;
    public WechatIdentityService(JdbcClient jdbc){this.jdbc=jdbc;}

    @Transactional
    public Map<String,Object> login(String appId,String openId,String defaultTenant,String defaultStore,UUID requestedStore){
        jdbc.sql("INSERT INTO wechat_app_binding(app_id,tenant_id,default_store_id,status) VALUES (:app,:t::uuid,:s::uuid,'ACTIVE') ON CONFLICT DO NOTHING")
                .param("app",appId).param("t",defaultTenant).param("s",defaultStore).update();
        var binding=jdbc.sql("SELECT tenant_id::text,default_store_id::text FROM wechat_app_binding WHERE app_id=:app AND status='ACTIVE'")
                .param("app",appId).query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_APP_DISABLED","小程序绑定不可用"));
        String tenant=binding.get("tenant_id").toString();
        String store=requestedStore==null?binding.get("default_store_id").toString():requestedStore.toString();
        requireStore(tenant,store);
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:identity,0))) locked")
                .param("identity",appId+":"+openId).query(Integer.class).single();
        var identity=jdbc.sql("SELECT i.user_id,i.status,u.status user_status FROM wechat_identity i JOIN platform_user u ON u.id=i.user_id WHERE i.app_id=:app AND i.open_id=:openid")
                .param("app",appId).param("openid",openId).query().listOfRows().stream().findFirst();
        UUID user;
        if(identity.isPresent()){
            var row=identity.get();
            if(!"ACTIVE".equals(row.get("status"))||!"ACTIVE".equals(row.get("user_status")))throw new ApiException(HttpStatus.FORBIDDEN,"ACCOUNT_DISABLED","账号不可用");
            user=(UUID)row.get("user_id");
        }else{
            String legacy=appId+":"+openId;
            user=jdbc.sql("SELECT id FROM platform_user WHERE wechat_openid=:legacy AND status='ACTIVE'").param("legacy",legacy).query(UUID.class).optional().orElse(null);
            if(user==null){
                if(jdbc.sql("SELECT count(*)>0 FROM platform_user WHERE wechat_openid=:legacy").param("legacy",legacy).query(Boolean.class).single())
                    throw new ApiException(HttpStatus.FORBIDDEN,"ACCOUNT_DISABLED","账号不可用");
                user=UUID.randomUUID();
                jdbc.sql("INSERT INTO platform_user(id,wechat_openid,display_name,status) VALUES (:id,:legacy,'茶友','ACTIVE')").param("id",user).param("legacy",legacy).update();
            }
            jdbc.sql("INSERT INTO wechat_identity(id,user_id,app_id,open_id,status) VALUES (:id,:user,:app,:openid,'ACTIVE')")
                    .param("id",UUID.randomUUID()).param("user",user).param("app",appId).param("openid",openId).update();
        }
        return issue(user,tenant,store,appId,1);
    }

    void requireStore(String tenant,String store){
        if(!jdbc.sql("SELECT count(*)>0 FROM store s JOIN tenant t ON t.id=s.tenant_id AND t.status='ACTIVE' WHERE s.id=:s::uuid AND s.tenant_id=:t::uuid AND s.status='ACTIVE'")
                .param("s",store).param("t",tenant).query(Boolean.class).single())
            throw new ApiException(HttpStatus.CONFLICT,"STORE_UNAVAILABLE","门店不可用，请重新选择");
    }
    Map<String,Object> issue(UUID user,String tenant,String store,String app,long version){
        String token=UUID.randomUUID().toString()+UUID.randomUUID();Instant expires=Instant.now().plusSeconds(7*24*3600);
        jdbc.sql("INSERT INTO business_session(id,user_id,tenant_id,store_id,token_hash,client_type,expires_at,app_id,scope_version) VALUES (:id,:user,:t::uuid,:s::uuid,:hash,'MINIPROGRAM',:expires,:app,:version)")
                .param("id",UUID.randomUUID()).param("user",user).param("t",tenant).param("s",store).param("hash",BearerSessionFilter.sha(token))
                .param("expires",java.sql.Timestamp.from(expires)).param("app",app).param("version",version).update();
        return Map.of("accessToken",token,"tokenType","Bearer","expiresAt",expires,"userId",user.toString(),"tenantId",tenant,"storeId",store,"scopeVersion",version);
    }
}
