package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final WechatIdentityService identities;private final WechatCodeGateway codes;private final String appId,defaultTenant,defaultStore;
    public AuthController(WechatIdentityService identities,WechatCodeGateway codes,@Value("${cloudtea.wechat.app-id:}")String appId,@Value("${cloudtea.wechat.default-tenant-id:}")String defaultTenant,@Value("${cloudtea.wechat.default-store-id:}")String defaultStore){this.identities=identities;this.codes=codes;this.appId=appId;this.defaultTenant=defaultTenant;this.defaultStore=defaultStore;}
    @PostMapping("/wechat")
    Map<String,Object> wechat(@Valid@RequestBody WechatRequest request){
        if(appId.isBlank()||!codes.configured()||defaultTenant.isBlank()||defaultStore.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_NOT_CONFIGURED","微信登录需要后端配置小程序 AppID、AppSecret 与默认门店");
        return identities.login(appId,codes.exchange(request.code()),defaultTenant,defaultStore,request.storeId());
    }
    public record WechatRequest(@NotBlank@Size(max=128)String code,UUID storeId){}
}
