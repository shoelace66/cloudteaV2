package com.cloudtea.integration;

import com.tencentcloudapi.common.Credential;
import com.tencentcloudapi.common.profile.ClientProfile;
import com.tencentcloudapi.common.profile.HttpProfile;
import com.tencentcloudapi.ocr.v20181119.OcrClient;
import com.tencentcloudapi.asr.v20190614.AsrClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TencentConfiguration {
    private final String id,key,region;
    public TencentConfiguration(@Value("${cloudtea.tencent.secret-id:}") String id,@Value("${cloudtea.tencent.secret-key:}")String key,@Value("${cloudtea.tencent.region:ap-guangzhou}")String region){this.id=id;this.key=key;this.region=region;}
    private Credential credential(){if(id.isBlank()||key.isBlank())throw new IllegalStateException("启用腾讯 OCR/ASR 前必须配置 TENCENT_SECRET_ID 和 TENCENT_SECRET_KEY");return new Credential(id,key);}
    private ClientProfile profile(String endpoint){var http=new HttpProfile();http.setEndpoint(endpoint);http.setConnTimeout(3);http.setReadTimeout(10);var p=new ClientProfile();p.setHttpProfile(http);return p;}
    @Bean @ConditionalOnProperty(name="cloudtea.tencent.ocr-enabled",havingValue="true")
    OcrClient ocrClient(){return new OcrClient(credential(),region,profile("ocr.tencentcloudapi.com"));}
    @Bean @ConditionalOnProperty(name="cloudtea.tencent.asr-enabled",havingValue="true")
    AsrClient asrClient(){return new AsrClient(credential(),region,profile("asr.tencentcloudapi.com"));}
}
