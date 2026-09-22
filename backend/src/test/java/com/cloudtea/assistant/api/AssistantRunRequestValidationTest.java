package com.cloudtea.assistant.api;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantRunRequestValidationTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsVersionedGuideContract() {
        var request = new AssistantRunRequest("assistant-run-request.v1", "20000000-0000-0000-0000-000000000001",
                null, AssistantRunRequest.Scene.GUIDE, "8eec4f77-9a84-4a5f-af19-40961f1587a1",
                new AssistantRunRequest.Input("预算两百，不喜欢苦味", List.of()),
                new AssistantRunRequest.ExplicitDemand(20_000L, AssistantRunRequest.BudgetScope.TOTAL,
                        AssistantRunRequest.Purpose.SELF, 1, List.of(), List.of("strong_bitterness")), null);
        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsEmptyInputAndUnsafeBudget() {
        var request = new AssistantRunRequest("assistant-run-request.v1", "store", null,
                AssistantRunRequest.Scene.GUIDE, "message", new AssistantRunRequest.Input("", List.of()),
                new AssistantRunRequest.ExplicitDemand(10_000_001L, AssistantRunRequest.BudgetScope.TOTAL,
                        AssistantRunRequest.Purpose.SELF, 1, List.of(), List.of()), null);
        assertThat(validator.validate(request)).extracting(v -> v.getPropertyPath().toString())
                .contains("input.content", "explicitDemand.budgetMaxFen");
    }
}
