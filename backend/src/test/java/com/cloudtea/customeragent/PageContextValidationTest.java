package com.cloudtea.customeragent;

import jakarta.validation.Validation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;

class PageContextValidationTest {
    @ParameterizedTest
    @ValueSource(strings={"home","pages/home/index","recognize","cart","addresses","coupons","complaints","personal","gift","promotion","pages/recognize/index","favorites","history","points","membership","pages/favorites/index","pages/history/index","pages/points/index","pages/membership/index"})
    void acceptsNewCustomerEntrypoints(String page) {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(new CustomerAgentController.PageContext(page,null))).isEmpty();
        }
    }
    @ParameterizedTest
    @ValueSource(strings={"admin","merchant","https://example.com","pages/../admin/index","__proto__"})
    void rejectsStaffPagesUrlsAndTraversal(String page) {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(new CustomerAgentController.PageContext(page,null))).isNotEmpty();
        }
    }
}
