package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final JdbcClient jdbc;private final RestClient http;private final String appId,secret,defaultTenant,defaultStore;
    public AuthController(JdbcClient jdbc,RestClient.Builder builder,@Value("${cloudtea.wechat.app-id:}")String appId,@Value("${cloudtea.wechat.app-secret:}")String secret,@Value("${cloudtea.wechat.default-tenant-id:}")String defaultTenant,@Value("${cloudtea.wechat.default-store-id:}")String defaultStore){this.jdbc=jdbc;this.http=builder.baseUrl("https://api.weixin.qq.com").build();this.appId=appId;this.secret=secret;this.defaultTenant=defaultTenant;this.defaultStore=defaultStore;}
    @PostMapping("/wechat")
    @Transactional
    Map<String,Object> wechat(@Valid@RequestBody WechatRequest request){
        if(appId.isBlank()||secret.isBlank()||defaultTenant.isBlank()||defaultStore.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_NOT_CONFIGURED","微信登录适配已实现，但当前环境尚未配置小程序 AppID 与密钥");
        JsonNode result=http.get().uri(uri->uri.path("/sns/jscode2session").queryParam("appid",appId).queryParam("secret",secret).queryParam("js_code",request.code()).queryParam("grant_type","authorization_code").build()).retrieve().body(JsonNode.class);
        if(result==null||!result.hasNonNull("openid"))throw new ApiException(HttpStatus.UNAUTHORIZED,"WECHAT_CODE_INVALID","微信登录凭证无效或已过期");
        String openid=appId+":"+result.get("openid").asText();UUID user=jdbc.sql("SELECT id FROM platform_user WHERE wechat_openid=:openid").param("openid",openid).query(UUID.class).optional().orElseGet(()->{UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO platform_user(id,wechat_openid,display_name,status) VALUES (:id,:openid,'茶友','ACTIVE')").param("id",id).param("openid",openid).update();return id;});
        String token=UUID.randomUUID().toString()+UUID.randomUUID();UUID session=UUID.randomUUID();Instant expires=Instant.now().plusSeconds(7*24*3600);
        jdbc.sql("INSERT INTO business_session(id,user_id,tenant_id,store_id,token_hash,client_type,expires_at) VALUES (:id,:user,:tenant::uuid,:store::uuid,:hash,'MINIPROGRAM',:expires)").param("id",session).param("user",user).param("tenant",defaultTenant).param("store",defaultStore).param("hash",BearerSessionFilter.sha(token)).param("expires",java.sql.Timestamp.from(expires)).update();
        return Map.of("accessToken",token,"tokenType","Bearer","expiresAt",expires,"userId",user.toString(),"storeId",defaultStore);
    }
    public record WechatRequest(@NotBlank@Size(max=128)String code){}
}
