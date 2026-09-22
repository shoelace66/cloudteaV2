package com.cloudtea.integration.ocr;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="cloudtea.tencent.ocr-enabled",havingValue="false",matchIfMissing=true)
public class DisabledOcrGateway implements OcrGateway {
    @Override public boolean configured() { return false; }
    @Override public Result recognize(byte[] image, String mediaType) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OCR_NOT_CONFIGURED", "当前环境未配置 OCR 服务");
    }
}
