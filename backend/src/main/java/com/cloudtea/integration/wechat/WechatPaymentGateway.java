package com.cloudtea.integration.wechat;

import java.util.Map;

public interface WechatPaymentGateway {
    boolean configured();
    PrepayResult createPrepay(String orderNo, long amountFen, String openId, String description);
    RefundResult refund(String orderNo, String refundId, long amountFen, long totalFen, String reason);
    NotificationResult verifyAndDecodeNotification(Map<String, String> headers, byte[] body);

    record PrepayResult(String prepayId, Map<String, String> miniProgramPayment) {}
    record RefundResult(String channelRefundId, String status) {}
    record NotificationResult(String eventId, String orderNo, String transactionId, long amountFen, String tradeState) {}
}
