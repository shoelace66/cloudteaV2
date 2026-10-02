package com.cloudtea.customeragent;

import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checks the model-facing schema and independently enforced argument boundaries without a database. */
class AgentToolPolicyTest {
    private final ObjectMapper json = new ObjectMapper();
    private JsonNode read(String value) throws Exception { return json.readTree(value); }
    private void rejects(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.code()).isEqualTo("INVALID_TOOL_ARGUMENTS");
        });
    }

    @Test void definitionsExposeExactlyTheSafeToolAllowlistAndClosedObjectSchemas() {
        JsonNode definitions = json.valueToTree(AgentToolPolicy.definitions());
        var names = new HashSet<String>();
        for (var tool : definitions) {
            assertThat(tool.path("type").asText()).isEqualTo("function");
            JsonNode function = tool.path("function"), parameters = function.path("parameters");
            assertThat(names.add(function.path("name").asText())).isTrue();
            assertThat(parameters.path("type").asText()).isEqualTo("object");
            assertThat(parameters.path("additionalProperties").asBoolean(true)).isFalse();
            assertThat(parameters.path("properties").isObject()).isTrue();
            assertThat(parameters.path("required").isArray()).isTrue();
            for (var key : parameters.path("required")) assertThat(parameters.path("properties").has(key.asText())).isTrue();
            for (String forbidden : List.of("tenantId","storeId","customerId","actorId","url","authorization","accessToken"))
                assertThat(parameters.path("properties").has(forbidden)).isFalse();
        }
        assertThat(names).containsExactlyInAnyOrderElementsOf(AgentToolPolicy.NAMES);
        assertThat(names).containsExactlyInAnyOrder("search_products","search_knowledge","get_customer_context","navigate_page","prepare_order","add_to_cart","save_address","update_profile","draft_ticket","request_handoff");
        assertThat(names).doesNotContain("pay","refund","create_order","set_price","sql","http_request");
    }

    @Test void orderAndSearchSchemasDeclareConcreteNumericAndArrayBounds() {
        JsonNode definitions = json.valueToTree(AgentToolPolicy.definitions());
        for (var definition : definitions) {
            var function = definition.path("function");
            String name = function.path("name").asText();
            var properties = function.path("parameters").path("properties");
            if (name.equals("prepare_order") || name.equals("search_products") || name.equals("add_to_cart")) {
                assertThat(properties.path("quantity").path("type").asText()).isEqualTo("integer");
                assertThat(properties.path("quantity").path("minimum").asInt()).isEqualTo(1);
                assertThat(properties.path("quantity").path("maximum").asInt()).isEqualTo(99);
            }
            if (name.equals("search_products")) {
                assertThat(properties.path("budgetMaxFen").path("minimum").asInt()).isZero();
                assertThat(properties.path("budgetMaxFen").path("maximum").asInt()).isEqualTo(10000000);
                assertThat(properties.path("avoidTags").path("maxItems").asInt()).isEqualTo(10);
            }
        }
    }

    @Test void navigationTargetsContainCustomerPagesOnly() {
        assertThat(AgentToolPolicy.PAGES).containsExactlyInAnyOrder("home","store","guide","cabinet","profile","booking","tasting-events","orders","preferences","tickets","cart","recognize","addresses","coupons","personal","favorites","history","points","membership");
        assertThat(AgentToolPolicy.PAGES).doesNotContain("admin","merchant","staff","https://example.com","../admin","javascript:alert(1)");
    }

    @Test void unknownIdentityUrlAndPrivilegeFieldsAreRejectedEvenBesideValidArguments() {
        for (String key : List.of("tenantId","storeId","customerId","actorId","url","role","authorization")) {
            JsonNode args=json.valueToTree(Map.of("quantity",1,key,"untrusted-value"));
            rejects(() -> AgentToolPolicy.fields(args,"quantity"));
        }
    }

    @ParameterizedTest @ValueSource(strings={"[]","null","1","true","\"text\""})
    void topLevelToolArgumentsMustBeAnObject(String encoded) throws Exception {
        JsonNode args=read(encoded); rejects(() -> AgentToolPolicy.fields(args,"quantity"));
    }

    @Test void nullArgumentsAreRejectedAndZeroArgumentToolRequiresAnEmptyObject() throws Exception {
        rejects(() -> AgentToolPolicy.fields(null));
        AgentToolPolicy.fields(read("{}"));
        JsonNode args=read("{\"unexpected\":true}");rejects(() -> AgentToolPolicy.fields(args));
    }

    @Test void requiredTextIsStrippedButNeverInferredOrCoerced() throws Exception {
        assertThat(AgentToolPolicy.text(read("{\"subject\":\"  需要帮助  \"}"),"subject",20)).isEqualTo("需要帮助");
        assertThat(AgentToolPolicy.text(json.valueToTree(Map.of("subject","茶".repeat(160))),"subject",160)).hasSize(160);
        for (String encoded:List.of("{}","{\"subject\":null}","{\"subject\":12}","{\"subject\":true}","{\"subject\":[]}","{\"subject\":{}}","{\"subject\":\"\"}","{\"subject\":\"  \\n \\t\"}")) {
            JsonNode args=read(encoded); rejects(() -> AgentToolPolicy.text(args,"subject",160));
        }
        JsonNode tooLong=json.valueToTree(Map.of("subject","茶".repeat(161)));rejects(() -> AgentToolPolicy.text(tooLong,"subject",160));
    }

    @Test void numericDefaultsAndInclusiveBoundsAreDeterministic() throws Exception {
        assertThat(AgentToolPolicy.number(read("{}"),"quantity",1,1,99)).isEqualTo(1);
        assertThat(AgentToolPolicy.number(read("{\"quantity\":1}"),"quantity",1,1,99)).isEqualTo(1);
        assertThat(AgentToolPolicy.number(read("{\"quantity\":99}"),"quantity",1,1,99)).isEqualTo(99);
        assertThat(AgentToolPolicy.number(read("{\"budgetMaxFen\":0}"),"budgetMaxFen",0,0,10000000)).isZero();
        assertThat(AgentToolPolicy.number(read("{\"budgetMaxFen\":10000000}"),"budgetMaxFen",0,0,10000000)).isEqualTo(10000000);
    }

    @ParameterizedTest @ValueSource(strings={"null","0","-1","100","1.0","1.5","true","\"2\"","[]","{}","2147483648","9223372036854775807"})
    void numericArgumentsRejectOutOfRangeFractionalBooleanStringAndOverflowValues(String value) throws Exception {
        JsonNode args=read("{\"quantity\":"+value+"}");rejects(() -> AgentToolPolicy.number(args,"quantity",1,1,99));
    }

    @Test void canonicalUuidIsAcceptedWithoutAcceptingMalformedShortForms() throws Exception {
        UUID expected=UUID.fromString("50000000-0000-0000-0000-000000000002");
        assertThat(AgentToolPolicy.uuid(read("{\"skuId\":\"50000000-0000-0000-0000-000000000002\"}"),"skuId")).isEqualTo(expected);
        for (String value:List.of("1-1-1-1-1","50000000000000000000000000000002","not-a-uuid","50000000-0000-0000-0000-00000000000Z")) {
            JsonNode args=json.valueToTree(Map.of("skuId",value));rejects(() -> AgentToolPolicy.uuid(args,"skuId"));
        }
    }

    @Test void absentOrEmptyStringArraysAreEmptyAndLimitsAreInclusive() throws Exception {
        assertThat(AgentToolPolicy.strings(read("{}"),"avoidTags")).isEmpty();
        assertThat(AgentToolPolicy.strings(read("{\"avoidTags\":[]}"),"avoidTags")).isEmpty();
        var values=java.util.Collections.nCopies(10,"茶".repeat(80));
        assertThat(AgentToolPolicy.strings(json.valueToTree(Map.of("avoidTags",values)),"avoidTags")).containsExactlyElementsOf(values);
    }

    @Test void stringArraysRejectWrongTypesOversizedListsAndOversizedItems() throws Exception {
        for (String encoded:List.of("{\"avoidTags\":null}","{\"avoidTags\":\"bitter\"}","{\"avoidTags\":{}}","{\"avoidTags\":[1]}","{\"avoidTags\":[true]}","{\"avoidTags\":[null]}","{\"avoidTags\":[{}]}")) {
            JsonNode args=read(encoded);rejects(() -> AgentToolPolicy.strings(args,"avoidTags"));
        }
        JsonNode tooMany=json.valueToTree(Map.of("avoidTags",java.util.Collections.nCopies(11,"苦")));
        JsonNode tooLong=json.valueToTree(Map.of("avoidTags",List.of("茶".repeat(81))));
        rejects(() -> AgentToolPolicy.strings(tooMany,"avoidTags"));rejects(() -> AgentToolPolicy.strings(tooLong,"avoidTags"));
    }
}
