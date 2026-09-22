package com.cloudtea.integration.wechat;

import java.util.Map;

public interface WechatNotificationGateway {
    boolean configured();
    SendResult send(String openId, String templateKey, Map<String, Object> payload);

    record SendResult(String providerMessageId) {}
}
