package com.cloudtea.assistant.provider;

import com.cloudtea.assistant.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class DashScopeChatGateway implements ChatGateway {
    private static final Logger log = LoggerFactory.getLogger(DashScopeChatGateway.class);
    private final AiProperties properties;
    private final RestClient client;

    public DashScopeChatGateway(AiProperties properties) {
        this.properties = properties;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.chat().connectTimeoutMs());
        factory.setReadTimeout(properties.chat().responseTimeoutMs());
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public Optional<ChatResult> summarize(String trustedFacts, String userText) {
        if (!properties.enabled() || properties.chat().apiKey() == null || properties.chat().apiKey().isBlank()) {
            return Optional.empty();
        }
        try {
            String url = properties.chat().compatibleBaseUrl().replaceAll("/+$", "") + "/chat/completions";
            Map<String, Object> body = Map.of(
                    "model", properties.chat().model(),
                    "enable_thinking", properties.chat().enableThinking(),
                    "max_tokens", properties.chat().maxOutputTokens(),
                    "response_format", Map.of("type", "json_object"),
                    "messages", List.of(
                            Map.of("role", "system", "content", "仅依据可信事实写一段不超过120字的中文导购摘要。输出JSON：{\\\"summary\\\":\\\"...\\\"}。不得增加价格、库存、产地或功效事实。"),
                            Map.of("role", "user", "content", "顾客需求：" + userText + "\n可信事实：" + trustedFacts)
                    ));
            JsonNode response = client.post().uri(url)
                    .header("Authorization", "Bearer " + properties.chat().apiKey())
                    .body(body).retrieve().body(JsonNode.class);
            if (response == null) return Optional.empty();
            String content = response.path("choices").path(0).path("message").path("content").asText("");
            JsonNode parsed = new com.fasterxml.jackson.databind.ObjectMapper().readTree(content);
            String summary = parsed.path("summary").asText("").strip();
            if(summary.isBlank() || summary.length() > 500)return Optional.empty();
            JsonNode usage=response.path("usage");
            return Optional.of(new ChatResult(summary,"dashscope",properties.chat().model(),
                    usage.has("prompt_tokens")?usage.get("prompt_tokens").asInt():null,
                    usage.has("completion_tokens")?usage.get("completion_tokens").asInt():null));
        } catch (Exception ex) {
            log.warn("AI provider unavailable; using controlled degraded response: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
