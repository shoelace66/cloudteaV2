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
    private final WechatIdentityService identities;private final JdbcClient jdbc;private final RestClient http;private final String appId,secret,defaultTenant,defaultStore;
    public AuthController(WechatIdentityService identities,JdbcClient jdbc,RestClient.Builder builder,@Value("${cloudtea.wechat.app-id:}")String appId,@Value("${cloudtea.wechat.app-secret:}")String secret,@Value("${cloudtea.wechat.default-tenant-id:}")String defaultTenant,@Value("${cloudtea.wechat.default-store-id:}")String defaultStore){this.identities=identities;this.jdbc=jdbc;this.http=builder.baseUrl("https://api.weixin.qq.com").build();this.appId=appId;this.secret=secret;this.defaultTenant=defaultTenant;this.defaultStore=defaultStore;}
    @PostMapping("/wechat")
    Map<String,Object> wechat(@Valid@RequestBody WechatRequest request){
        if(appId.isBlank()||secret.isBlank()||defaultTenant.isBlank()||defaultStore.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_NOT_CONFIGURED","微信登录适配已实现，但当前环境尚未配置小程序 AppID 与密钥");
        JsonNode result=http.get().uri(uri->uri.path("/sns/jscode2session").queryParam("appid",appId).queryParam("secret",secret).queryParam("js_code",request.code()).queryParam("grant_type","authorization_code").build()).retrieve().body(JsonNode.class);
        if(result==null||!result.hasNonNull("openid"))throw new ApiException(HttpStatus.UNAUTHORIZED,"WECHAT_CODE_INVALID","微信登录凭证无效或已过期");
        return identities.login(appId,result.get("openid").asText(),defaultTenant,defaultStore,request.storeId());
    }
    public record WechatRequest(@NotBlank@Size(max=128)String code,UUID storeId){}
}
