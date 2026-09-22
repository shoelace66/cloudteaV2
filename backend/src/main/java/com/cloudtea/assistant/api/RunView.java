package com.cloudtea.assistant.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;

public record RunView(String runId, String conversationId, String status, String phase,
                      Instant acceptedAt, Instant deadlineAt, Integer pollAfterMs,
                      JsonNode result, ErrorView error, String traceId) {
    public record ErrorView(String code, String message, boolean retryable) {}
}
