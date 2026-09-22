package com.cloudtea.assistant.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("cloudtea.ai")
public record AiProperties(
        boolean enabled,
        @Valid Chat chat,
        @Valid Run run,
        @Valid Worker worker
) {
    public record Chat(
            @NotBlank String compatibleBaseUrl,
            String apiKey,
            @NotBlank String model,
            boolean enableThinking,
            @Min(128) @Max(8192) int maxOutputTokens,
            @Min(100) int connectTimeoutMs,
            @Min(500) int responseTimeoutMs
    ) {}
    public record Run(@Min(1000) int deadlineMs, @Min(1) @Max(3) int maxModelAttempts,
                      @Min(1) @Max(5) int maxDynamicToolCalls) {}
    public record Worker(@Min(1) @Max(16) int chatConcurrency, @Min(5) int leaseSeconds) {}
}
