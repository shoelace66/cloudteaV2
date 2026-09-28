package com.cloudtea.merchantworkflow;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Explicit feature gates: enabling the workflow never implicitly enables paid generation. */
@Component
public record WorkflowConfiguration(
        @Value("${cloudtea.merchant-workflow.enabled:false}") boolean enabled,
        @Value("${cloudtea.merchant-workflow.worker-enabled:false}") boolean workerEnabled,
        @Value("${cloudtea.marketing.public-enabled:false}") boolean publicEnabled,
        @Value("${cloudtea.marketing.copy-enabled:false}") boolean copyEnabled,
        @Value("${cloudtea.marketing.worker-concurrency:2}") int concurrency,
        @Value("${cloudtea.marketing.model-timeout-ms:30000}") int modelTimeoutMs,
        @Value("${cloudtea.marketing.model-calls-per-store-hour:30}") int modelCallsPerHour,
        @Value("${cloudtea.marketing.font-path:}") String fontPath,
        @Value("${cloudtea.marketing.asset-directory:./data/marketing}") String assetDirectory,
        @Value("${cloudtea.marketing.event-signing-key:}") String signingKey) {
    public WorkflowConfiguration {
        if(concurrency<1||concurrency>8||modelTimeoutMs<500||modelTimeoutMs>60000||modelCallsPerHour<1)
            throw new IllegalArgumentException("工作流并发、超时或配额配置无效");
    }
}
