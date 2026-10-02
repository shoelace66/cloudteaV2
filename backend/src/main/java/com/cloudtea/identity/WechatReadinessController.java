package com.cloudtea.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
public class WechatReadinessController {
    private final WechatCodeGateway codes;
    private final String tenant,store;
    public WechatReadinessController(WechatCodeGateway codes,@Value("${cloudtea.wechat.default-tenant-id:}") String tenant,
                                    @Value("${cloudtea.wechat.default-store-id:}") String store) {
        this.codes=codes;this.tenant=tenant;this.store=store;
    }
    @GetMapping("/api/v1/public/auth-capabilities")
    Map<String,Object> capabilities() {
        boolean configured=codes.configured()&&!tenant.isBlank()&&!store.isBlank();
        return Map.of("wechatConfigured",configured,"flow","WX_LOGIN_CODE_EXCHANGE",
                "reason",configured?"READY":"WECHAT_NOT_CONFIGURED");
    }
}
