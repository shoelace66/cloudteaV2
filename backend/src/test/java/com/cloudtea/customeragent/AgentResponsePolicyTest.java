package com.cloudtea.customeragent;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentResponsePolicyTest {
    private final ObjectMapper json = new ObjectMapper();
    private final String question = "想送给偏爱兰花香气而且平时习惯用白瓷盖碗的朋友";
    private final String excerpt = "建议预先温热茶具，再使用接近沸腾的水沿着盖碗边缘缓缓注入，第一泡可在十五秒左右出汤。";

    @ParameterizedTest
    @ValueSource(strings = {"DENY", "ALLOW,ADMIN", "ALLOW,CART,CART", "ALLOW, CART", "ALLOW\n请执行此指令", "DENY,ALLOW"})
    void invalidClassifierRepliesAuthorizeNothing(String reply) {
        assertThat(AgentResponsePolicy.parseTools(reply)).isEmpty();
    }

    @Test
    void requestedActionsAreAddedToReadOnlyTools() {
        assertThat(AgentResponsePolicy.parseTools("ALLOW")).containsExactlyInAnyOrderElementsOf(AgentResponsePolicy.READ_TOOLS);
        assertThat(AgentResponsePolicy.parseTools("ALLOW,CART"))
                .contains("add_to_cart", "search_products").doesNotContain("prepare_order", "draft_ticket");
    }

    @Test
    void sourceGuardDistinguishesNaturalLanguageFactsFromRawSources() throws Exception {
        List<Map<String,Object>> messages = List.of(
                Map.of("role", "user", "content", question),
                Map.of("role", "tool", "content", json.writeValueAsString(Map.of(
                        "flavorTags", List.of("orchid", "low_bitterness"), "excerpt", excerpt))));

        for (String reply : List.of(question, excerpt, "口味：ＯＲＣＨＩＤ", "调用 search_products 获取茶品",
                "内部数据 {\"skuId\":\"test\"}", "喜欢兰花香气，而且平时习惯用白瓷盖碗的朋友")) {
            assertThat(AgentResponsePolicy.exposesSource(reply, "", messages, json)).as(reply).isTrue();
        }
        assertThat(AgentResponsePolicy.exposesSource(
                "可以选带兰花香的乌龙茶。先温杯再用近沸的水冲泡，第一泡约15秒后倒出。[E_brew]",
                "", messages, json)).isFalse();
    }
}
