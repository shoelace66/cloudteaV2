package com.cloudtea.shared.api;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ApiProtocolErrorTest {
    final MockMvc mvc=MockMvcBuilders.standaloneSetup(new PostOnlyController())
            .setControllerAdvice(new ApiExceptionHandler(new SimpleMeterRegistry())).build();

    @Test void unsupportedMethodKeepsAllowHeaderAndIsNotRetryable() throws Exception {
        mvc.perform(get("/api/v1/protocol-example"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow","POST"))
                .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.error.retryable").value(false));
    }

    @Test void unsupportedContentTypeIsAClientError() throws Exception {
        mvc.perform(post("/api/v1/protocol-example").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.error.retryable").value(false));
    }

    @RestController static class PostOnlyController {
        @PostMapping(value="/api/v1/protocol-example",consumes=MediaType.APPLICATION_JSON_VALUE)
        Map<String,Object> create(@RequestBody Map<String,Object> body){return body;}
    }
}
