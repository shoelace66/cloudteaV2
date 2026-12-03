package com.cloudtea.customeragent;

import com.cloudtea.assistant.config.AiProperties;
import com.cloudtea.customeragent.CompatibleAgentModelGateway.ModelFailure;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exercises the real HTTP gateway against a bounded loopback server, never a paid model. */
class AgentModelGatewayTest {
    private static final String TEST_KEY = "local-provider-verification-key";
    private final ObjectMapper json = new ObjectMapper();
    private final Queue<ProviderResponse> responses = new ConcurrentLinkedQueue<>();
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                requests.add(new RecordedRequest(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("Content-Type"), json.readTree(body)));
                ProviderResponse response = responses.poll();
                if (response == null) response = new ProviderResponse(500, "{\"error\":\"No test response queued\"}");
                byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(response.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1///";
    }

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    private CompatibleAgentModelGateway gateway(boolean enabled, String apiKey) {
        return new CompatibleAgentModelGateway(new AiProperties(enabled,
                new AiProperties.Chat(baseUrl, apiKey, "local-test-tool-model", false, 2048, 500, 1000),
                new AiProperties.Run(10000, 2, 5), new AiProperties.Worker(1, 10)), json);
    }
    private List<Map<String,Object>> initialMessages() {
        return List.of(Map.of("role", "system", "content", "只使用声明的门店工具。"),
                Map.of("role", "user", "content", "预算200元，先查库存再帮我选择一款茶。"));
    }
    private void respond(String body) { responses.add(new ProviderResponse(200, body)); }
    private Map<String,Object> function(String id, String name, String arguments) {
        return Map.of("id", id, "type", "function", "function", Map.of("name", name, "arguments", arguments));
    }
    private String toolResponse(List<Map<String,Object>> calls) throws Exception {
        return json.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "tool_calls",
                "message", Map.of("role", "assistant", "content", "", "tool_calls", calls)))));
    }
    private void assertFailure(String expectedCode) {
        assertThatThrownBy(() -> gateway(true, TEST_KEY).next(initialMessages(), AgentToolPolicy.definitions()))
                .isInstanceOf(ModelFailure.class).hasMessage(expectedCode);
        assertThat(requests).hasSize(1);
    }

    @Test void sendsRealToolDefinitionsAndReplaysProviderCallIdsAcrossThreeHttpRounds() throws Exception {
        respond(toolResponse(List.of(function("provider-call-1", "search_products", "{\"budgetMaxFen\":20000,\"quantity\":1}"))));
        respond(toolResponse(List.of(function("provider-call-2", "prepare_order", "{\"skuId\":\"50000000-0000-0000-0000-000000000002\",\"quantity\":2}"))));
        respond("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"已生成选购参数卡，请确认后前往商品页。\"}}]}");
        var model = gateway(true, TEST_KEY);
        var transcript = new ArrayList<>(initialMessages());
        var tools = AgentToolPolicy.definitions();

        var first = model.next(transcript, tools);
        assertThat(first.calls()).hasSize(1);
        assertThat(first.calls().getFirst().id()).isEqualTo("provider-call-1");
        assertThat(first.calls().getFirst().name()).isEqualTo("search_products");
        assertThat(first.calls().getFirst().arguments().path("budgetMaxFen").asInt()).isEqualTo(20000);
        transcript.add(Map.of("role", "assistant", "content", first.text(), "tool_calls", List.of(
                function(first.calls().getFirst().id(), first.calls().getFirst().name(), first.calls().getFirst().arguments().toString()))));
        transcript.add(Map.of("role", "tool", "tool_call_id", "provider-call-1", "content",
                "{\"items\":[{\"skuId\":\"50000000-0000-0000-0000-000000000002\",\"priceFen\":9000,\"available\":6}]}"));

        var second = model.next(transcript, tools);
        assertThat(second.calls()).hasSize(1);
        assertThat(second.calls().getFirst().id()).isEqualTo("provider-call-2");
        assertThat(second.calls().getFirst().arguments().path("quantity").asInt()).isEqualTo(2);
        transcript.add(Map.of("role", "assistant", "content", second.text(), "tool_calls", List.of(
                function(second.calls().getFirst().id(), second.calls().getFirst().name(), second.calls().getFirst().arguments().toString()))));
        transcript.add(Map.of("role", "tool", "tool_call_id", "provider-call-2", "content",
                "{\"status\":\"PENDING_CONFIRMATION\",\"type\":\"ORDER_PREFILL\"}"));

        var last = model.next(transcript, tools);
        assertThat(last.calls()).isEmpty();
        assertThat(last.text()).contains("请确认");
        assertThat(requests).hasSize(3);
        for (var request : requests) {
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo("/v1/chat/completions");
            assertThat(request.authorization()).isEqualTo("Bearer " + TEST_KEY);
            assertThat(request.contentType()).startsWith("application/json");
            assertThat(request.body().path("model").asText()).isEqualTo("local-test-tool-model");
            assertThat(request.body().path("tools")).isEqualTo(json.valueToTree(tools));
            assertThat(request.body().path("tool_choice").asText()).isEqualTo("auto");
            assertThat(request.body().path("enable_thinking").asBoolean()).isFalse();
            assertThat(request.body().path("max_tokens").asInt()).isEqualTo(2048);
        }
        assertThat(requests.get(0).body().path("messages").size()).isEqualTo(2);
        assertThat(requests.get(1).body().path("messages").size()).isEqualTo(4);
        assertThat(requests.get(2).body().path("messages").size()).isEqualTo(6);
        assertThat(requests.get(1).body().path("messages").get(3).path("tool_call_id").asText()).isEqualTo("provider-call-1");
        assertThat(requests.get(2).body().path("messages").get(5).path("tool_call_id").asText()).isEqualTo("provider-call-2");
        assertThat(requests.get(2).body().path("messages").get(4).path("tool_calls").get(0).path("function").path("arguments").asText())
                .contains("50000000-0000-0000-0000-000000000002");
    }

    @Test void disabledModelNeverMakesAnHttpRequestEvenWithAKey() {
        var model = gateway(false, TEST_KEY);
        assertThat(model.available()).isFalse();
        assertThatThrownBy(() -> model.next(initialMessages(), AgentToolPolicy.definitions())).isInstanceOf(ModelFailure.class).hasMessage("MODEL_DISABLED");
        assertThat(requests).isEmpty();
    }

    @Test void classificationRequestsDoNotExposeToolSchemasAndRejectUnexpectedCalls() throws Exception {
        respond("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"ALLOW\"}}]}");
        respond(toolResponse(List.of(function("unexpected", "search_products", "{}"))));
        var model = gateway(true, TEST_KEY);
        assertThat(model.classify(initialMessages())).isEqualTo("ALLOW");
        assertThat(model.classify(initialMessages())).isEmpty();
        assertThat(requests).hasSize(2).allSatisfy(request -> {
            assertThat(request.body().has("tools")).isFalse();
            assertThat(request.body().has("tool_choice")).isFalse();
        });
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ", "\t\n"})
    void missingOrBlankCredentialsNeverMakeAnHttpRequest(String key) {
        var model = gateway(true, key);
        assertThat(model.available()).isFalse();
        assertThatThrownBy(() -> model.next(initialMessages(), AgentToolPolicy.definitions())).isInstanceOf(ModelFailure.class).hasMessage("MODEL_DISABLED");
        assertThat(requests).isEmpty();
    }

    @Test void nonFunctionCallsAreRejected() throws Exception {
        respond(json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("tool_calls", List.of(
                Map.of("id", "call-1", "type", "computer", "function", Map.of("name", "search_products", "arguments", "{}")))))))));
        assertFailure("MODEL_INVALID_TOOL_CALL");
    }

    @ParameterizedTest @ValueSource(strings={"", "   "})
    void missingOrBlankToolNamesAreRejected(String name) throws Exception {
        respond(toolResponse(List.of(function("call-1", name, "{}"))));
        assertFailure("MODEL_INVALID_TOOL_CALL");
    }

    @Test void missingToolIdentifierIsRejected() throws Exception {
        respond(toolResponse(List.of(function("", "search_products", "{}"))));
        assertFailure("MODEL_INVALID_TOOL_CALL");
    }

    @Test void duplicateProviderCallIdsWithinOneReplyAreRejected() throws Exception {
        respond(toolResponse(List.of(function("same-id", "search_products", "{}"), function("same-id", "get_customer_context", "{}"))));
        assertFailure("MODEL_INVALID_TOOL_CALL");
    }

    @Test void acceptsEightCallsButRejectsTheNinth() throws Exception {
        List<Map<String,Object>> calls = IntStream.range(0,8).mapToObj(i -> function("call-"+i,"get_customer_context","{}")).toList();
        respond(toolResponse(calls));
        assertThat(gateway(true, TEST_KEY).next(initialMessages(), AgentToolPolicy.definitions()).calls()).hasSize(8);
        var excessive = new ArrayList<>(calls); excessive.add(function("call-8","get_customer_context","{}"));
        respond(toolResponse(excessive));
        assertThatThrownBy(() -> gateway(true, TEST_KEY).next(initialMessages(), AgentToolPolicy.definitions())).isInstanceOf(ModelFailure.class).hasMessage("MODEL_INVALID_TOOL_CALL");
        assertThat(requests).hasSize(2);
    }

    @Test void rejectsOversizedCallIdentifiersNamesAndSerializedArguments() throws Exception {
        for (var call : List.of(function("x".repeat(101),"search_products","{}"), function("call-1","x".repeat(81),"{}"),
                function("call-1","search_products","{\"padding\":\""+"x".repeat(10000)+"\"}"))) {
            respond(toolResponse(List.of(call)));
            assertThatThrownBy(() -> gateway(true, TEST_KEY).next(initialMessages(), AgentToolPolicy.definitions())).isInstanceOf(ModelFailure.class).hasMessage("MODEL_INVALID_TOOL_CALL");
        }
        assertThat(requests).hasSize(3);
    }

    @ParameterizedTest @ValueSource(strings={"[]", "null", "3", "true", "\"text\"", ""})
    void toolArgumentsMustBeOneJsonObject(String arguments) throws Exception {
        respond(toolResponse(List.of(function("call-1","search_products",arguments))));
        assertFailure("MODEL_INVALID_TOOL_ARGUMENTS");
    }

    @Test void malformedArgumentsFailClosedWithoutLeakingProviderPayload() throws Exception {
        respond(toolResponse(List.of(function("call-1","search_products","{broken-private-provider-detail"))));
        assertThatThrownBy(() -> gateway(true, TEST_KEY).next(initialMessages(), AgentToolPolicy.definitions()))
                .isInstanceOf(ModelFailure.class).hasMessageNotContaining("private-provider-detail").hasMessageNotContaining(TEST_KEY);
        assertThat(requests).hasSize(1);
    }

    @ParameterizedTest @ValueSource(strings={"{}", "{\"choices\":[]}", "{\"choices\":[{\"message\":{}}]}",
            "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"   \"}}]}"})
    void emptyOrMissingChoicesNeverBecomeSuccessfulAnswers(String response) {
        respond(response); assertFailure("MODEL_EMPTY_RESPONSE");
    }

    @Test void malformedResponseJsonHasASanitizedFailure() {
        respond("{invalid-provider-response"); assertFailure("MODEL_UNAVAILABLE");
    }

    @Test void anEmptyHttpResponseIsRejectedInsteadOfInventingAnAnswer() {
        respond(""); assertFailure("MODEL_INVALID_RESPONSE");
    }

    @Test void nullTextWithAValidToolCallIsAValidIntermediateRound() throws Exception {
        respond("{\"choices\":[{\"finish_reason\":\"tool_calls\",\"message\":{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"call-1\",\"type\":\"function\",\"function\":{\"name\":\"get_customer_context\",\"arguments\":\"{}\"}}]}}]}");
        var reply=gateway(true,TEST_KEY).next(initialMessages(),AgentToolPolicy.definitions());
        assertThat(reply.text()).isEmpty();assertThat(reply.calls()).hasSize(1);
        assertThat(reply.calls().getFirst().id()).isEqualTo("call-1");
    }

    @Test void truncatedAnswersAreNotAcceptedAsComplete() {
        respond("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"尚未完成的答案\"}}]}");
        assertFailure("MODEL_TRUNCATED");
    }

    @Test void refusesOversizedAssistantText() throws Exception {
        respond(json.writeValueAsString(Map.of("choices",List.of(Map.of("message",Map.of("content","茶".repeat(12001)))))));
        assertFailure("MODEL_EMPTY_RESPONSE");
    }

    @Test void providerHttpFailureDoesNotExposeAuthorizationOrProviderSecrets() {
        responses.add(new ProviderResponse(503,"{\"error\":\"private-provider-detail " + TEST_KEY + "\"}"));
        assertFailure("MODEL_UNAVAILABLE");
    }

    private record ProviderResponse(int status, String body) {}
    private record RecordedRequest(String method,String path,String authorization,String contentType,JsonNode body) {}
}
