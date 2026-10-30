package com.cloudtea.reviews;

import com.cloudtea.assistant.config.AiProperties;
import com.cloudtea.integration.ExternalAiService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CompatibleReviewReplyGatewayTest {
    HttpServer server;CompatibleReviewReplyGateway gateway;ExternalAiService services;
    final ObjectMapper json=new ObjectMapper();final AtomicReference<String> request=new AtomicReference<>();
    int responseStatus=200;String content="感谢您分享茶香与包装的体验，您的反馈让我们更了解茶友的喜好。期待下次再见。";
    @BeforeEach void start()throws Exception{
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",exchange->{
            request.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] body=json.writeValueAsBytes(Map.of("choices",java.util.List.of(Map.of("message",Map.of("content",content)))));
            exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(responseStatus,body.length);exchange.getResponseBody().write(body);exchange.close();
        });server.start();services=mock(ExternalAiService.class);
        var props=new AiProperties(true,new AiProperties.Chat("http://127.0.0.1","test-key","test-model",false,1024,1000,1000),null,null);
        when(services.text(props)).thenReturn(new ExternalAiService.Config(true,"http://127.0.0.1:"+server.getAddress().getPort()+"/v1","test-model","test-key"));
        gateway=new CompatibleReviewReplyGateway(services,props);
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void sendsOnlyReviewContextAndRedactsContactDetails()throws Exception{
        var result=gateway.generate(5,"好喝，我的手机号13800138000，邮箱tea@example.com","测试红茶");
        assertThat(result.content()).isEqualTo(content);assertThat(result.model()).isEqualTo("test-model");
        JsonNode body=json.readTree(request.get());assertThat(body.path("enable_thinking").asBoolean()).isFalse();
        assertThat(body.path("messages").get(1).path("content").asText()).contains("测试红茶").doesNotContain("13800138000","tea@example.com");
    }
    @Test void busyProviderIsRetryableButAuthenticationFailureIsNot(){
        responseStatus=429;assertThatThrownBy(()->gateway.generate(5,"好喝","红茶")).isInstanceOfSatisfying(ReviewReplyGateway.Failure.class,e->assertThat(e.retryable()).isTrue());
        responseStatus=401;assertThatThrownBy(()->gateway.generate(5,"好喝","红茶")).isInstanceOfSatisfying(ReviewReplyGateway.Failure.class,e->assertThat(e.retryable()).isFalse());
    }
    @Test void unsafeEmptyAndInternalResponsesAreNeverAutoPublished(){
        for(String text:java.util.List.of("","NEED_MANUAL","为您退款并赠送优惠券","<script>alert(1)</script>","请联系13800138000","来源[E_73000]","字".repeat(301))){
            content=text;assertThatThrownBy(()->gateway.generate(5,"好喝","红茶")).isInstanceOf(ReviewReplyGateway.Failure.class);
        }
    }
    @Test void disabledProviderDoesNotMakeNetworkRequest(){
        when(services.text(any())).thenReturn(new ExternalAiService.Config(false,"https://invalid.example","model","test-key"));
        assertThat(gateway.available()).isFalse();assertThatThrownBy(()->gateway.generate(5,"好喝","红茶")).isInstanceOf(ReviewReplyGateway.Failure.class);assertThat(request.get()).isNull();
    }
}
