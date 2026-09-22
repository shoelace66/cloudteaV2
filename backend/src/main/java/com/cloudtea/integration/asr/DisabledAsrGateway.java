package com.cloudtea.integration.asr;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="cloudtea.tencent.asr-enabled",havingValue="false",matchIfMissing=true)
public class DisabledAsrGateway implements AsrGateway {
    @Override public boolean configured(){return false;}
    @Override public Result transcribe(byte[] audio,String mediaType,String language){throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_NOT_CONFIGURED","当前环境未配置短语音识别服务，请继续使用文字输入");}
}
