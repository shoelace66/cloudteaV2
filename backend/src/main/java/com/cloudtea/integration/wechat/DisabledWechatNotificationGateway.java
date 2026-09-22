package com.cloudtea.integration.wechat;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class DisabledWechatNotificationGateway implements WechatNotificationGateway {
    @Override public boolean configured() { return false; }
    @Override public SendResult send(String openId, String templateKey, Map<String, Object> payload) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WECHAT_SUBSCRIBE_MESSAGE_NOT_CONFIGURED",
                "当前环境未配置微信订阅消息模板");
    }
}
