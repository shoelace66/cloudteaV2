package com.cloudtea.assistant.api;

import com.cloudtea.assistant.application.AssistantWorker;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "cloudtea.security.dev-auth-enabled=true",
        "cloudtea.ai.enabled=false",
        "cloudtea.ai.worker.initial-delay-ms=600000",
        "debug=false",
        "logging.level.root=WARN","logging.level.org.springframework=WARN"
})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc
class AssistantRunIntegrationTest {
    static final com.cloudtea.database.TestPostgres postgres = new com.cloudtea.database.TestPostgres();
    @org.junit.jupiter.api.AfterAll static void stop(){postgres.close();}

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AssistantWorker worker;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.cloudtea.assistant.provider.ChatGateway chat;

    @Test
    void createsProcessesAndReplaysGuideRun() throws Exception {
        String messageId = UUID.randomUUID().toString();
        String body = """
                {
                  "schemaVersion":"assistant-run-request.v1",
                  "storeId":"20000000-0000-0000-0000-000000000001",
                  "scene":"GUIDE",
                  "clientMessageId":"%s",
                  "input":{"text":"推荐一款库存充足的日常茶"},
                  "explicitDemand":{"budgetMaxFen":20000,"budgetScope":"PER_ITEM","purpose":"SELF","quantity":1,"avoidTags":[]}
                }
                """.formatted(messageId);

        var created = mvc.perform(post("/api/v1/assistant/runs")
                        .header("X-Dev-Actor", "customer")
                        .header("Idempotency-Key", messageId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        JsonNode accepted = json.readTree(created.getResponse().getContentAsByteArray());
        String runId = accepted.path("runId").asText();
        assertThat(runId).isNotBlank();

        String nextMessageId = UUID.randomUUID().toString();
        String busyBody = body.replace(messageId, nextMessageId)
                .replace("\"scene\":\"GUIDE\",", "\"conversationId\":\"" + accepted.path("conversationId").asText() + "\",\"scene\":\"GUIDE\",");
        mvc.perform(post("/api/v1/assistant/runs")
                        .header("X-Dev-Actor", "customer")
                        .header("Idempotency-Key", nextMessageId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(busyBody))
                .andExpect(status().isConflict());

        worker.work();
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() -> {
            var response = mvc.perform(get("/api/v1/assistant/runs/{id}", runId)
                    .header("X-Dev-Actor", "customer")).andReturn().getResponse();
            assertThat(json.readTree(response.getContentAsByteArray()).path("status").asText()).isEqualTo("SUCCEEDED");
        });
        var fetched = mvc.perform(get("/api/v1/assistant/runs/{id}", runId)
                        .header("X-Dev-Actor", "customer"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode completed = json.readTree(fetched.getResponse().getContentAsByteArray());
        assertThat(completed.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(completed.path("result").path("kind").asText()).isEqualTo("RECOMMENDATION");
        assertThat(completed.path("result").path("items").size()).isGreaterThan(0);
        var facts = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(chat, org.mockito.Mockito.atLeastOnce()).summarize(facts.capture(), org.mockito.ArgumentMatchers.anyString());
        assertThat(facts.getValue()).contains("已发布的茶知识", "云岭蜜香红茶");
        String excerpt=completed.path("result").path("citations").path(0).path("excerpt").asText();
        assertThat(excerpt).isNotBlank();
        assertThat(facts.getValue()).contains(excerpt);

        var replay = mvc.perform(post("/api/v1/assistant/runs")
                        .header("X-Dev-Actor", "customer")
                        .header("Idempotency-Key", messageId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(replay.getResponse().getContentAsByteArray()).path("runId").asText()).isEqualTo(runId);

        mvc.perform(post("/api/v1/assistant/runs")
                        .header("X-Dev-Actor", "customer")
                        .header("Idempotency-Key", messageId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("日常茶", "送礼茶")))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/assistant/runs/{id}", runId).header("X-Dev-Actor", "owner"))
                .andExpect(status().isNotFound());

        String ticketBody = """
                {"subject":"AI 导购转人工","description":"请店员继续协助选茶。","sourceRunId":"%s"}
                """.formatted(runId);
        String ticketKey = "ticket:" + runId;
        var ticket = mvc.perform(post("/api/v1/service-tickets")
                        .header("X-Dev-Actor", "customer")
                        .header("Idempotency-Key", ticketKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketBody))
                .andExpect(status().isCreated())
                .andReturn();
        String ticketId = json.readTree(ticket.getResponse().getContentAsByteArray()).path("id").asText();
        var ticketReplay = mvc.perform(post("/api/v1/service-tickets")
                        .header("X-Dev-Actor", "customer")
                        .header("Idempotency-Key", ticketKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketBody))
                .andExpect(status().isCreated())
                .andReturn();
        assertThat(json.readTree(ticketReplay.getResponse().getContentAsByteArray()).path("id").asText()).isEqualTo(ticketId);
        mvc.perform(post("/api/v1/service-tickets")
                        .header("X-Dev-Actor", "customer").header("Idempotency-Key", ticketKey)
                        .contentType(MediaType.APPLICATION_JSON).content(ticketBody.replace("继续协助", "电话联系")))
                .andExpect(status().isConflict());
    }

    @Test
    void enforcesAuthenticationAndMerchantRole() throws Exception {
        mvc.perform(get("/api/v1/merchant/dashboard"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/merchant/dashboard").header("X-Dev-Actor", "customer"))
                .andExpect(status().isForbidden());
    }

    @Test
    void bookingIsIdempotentAndNeverExceedsCapacity() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = "{\"slotId\":\"60000000-0000-0000-0000-000000000001\",\"partySize\":4}";
        var created = mvc.perform(post("/api/v1/bookings")
                        .header("X-Dev-Actor", "customer").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        String bookingId = json.readTree(created.getResponse().getContentAsByteArray()).path("id").asText();

        var replay = mvc.perform(post("/api/v1/bookings")
                        .header("X-Dev-Actor", "customer").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        assertThat(json.readTree(replay.getResponse().getContentAsByteArray()).path("id").asText()).isEqualTo(bookingId);

        mvc.perform(post("/api/v1/bookings")
                        .header("X-Dev-Actor", "customer").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace(":4", ":1")))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/bookings")
                        .header("X-Dev-Actor", "customer").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace(":4", ":1")))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsMalformedJsonAsClientError() throws Exception {
        mvc.perform(post("/api/v1/assistant/runs")
                        .header("X-Dev-Actor", "customer").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isBadRequest());
    }
}
