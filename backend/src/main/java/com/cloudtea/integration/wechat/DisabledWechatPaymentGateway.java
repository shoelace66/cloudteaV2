package com.cloudtea.integration.wechat;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class DisabledWechatPaymentGateway implements WechatPaymentGateway {
    @Override public boolean configured() { return false; }
    @Override public PrepayResult createPrepay(String orderNo, long amountFen, String openId, String description) { throw unavailable(); }
    @Override public RefundResult refund(String orderNo, String refundId, long amountFen, long totalFen, String reason) { throw unavailable(); }
    @Override public NotificationResult verifyAndDecodeNotification(Map<String, String> headers, byte[] body) { throw unavailable(); }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WECHAT_PAY_NOT_CONFIGURED",
                "当前环境未配置微信商户号、证书与 APIv3 密钥，请使用门店外部收银流程");
    }
}
