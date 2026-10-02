package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class WechatCodeGatewayTest {
    @Test void validCodeYieldsOnlyOpenId() {
        var builder=RestClient.builder().baseUrl("https://api.weixin.qq.com");
        var server=MockRestServiceServer.bindTo(builder).build();
        var gateway=new WechatCodeGateway(builder.build(),"wx-test","test-secret");
        server.expect(queryParam("appid","wx-test")).andExpect(queryParam("grant_type","authorization_code"))
                .andExpect(queryParam("js_code","fresh-code"))
                .andRespond(withSuccess("{\"openid\":\"real-wechat-user\",\"session_key\":\"not-returned\"}",MediaType.APPLICATION_JSON));
        assertThat(gateway.exchange("fresh-code")).isEqualTo("real-wechat-user");server.verify();
    }
    @Test void acceptsWechatJsonWithTextPlainContentType() {
        var builder=RestClient.builder().baseUrl("https://api.weixin.qq.com");
        var server=MockRestServiceServer.bindTo(builder).build();
        var gateway=new WechatCodeGateway(builder.build(),"wx-test","test-secret");
        server.expect(anything()).andRespond(withSuccess("{\"openid\":\"real-wechat-user\",\"session_key\":\"not-returned\"}",MediaType.TEXT_PLAIN));
        assertThat(gateway.exchange("fresh-code")).isEqualTo("real-wechat-user");server.verify();
    }
    @Test void mapsWechatErrorsFromTextPlainJson() {
        var builder=RestClient.builder().baseUrl("https://api.weixin.qq.com");
        var server=MockRestServiceServer.bindTo(builder).build();
        var gateway=new WechatCodeGateway(builder.build(),"wx-test","test-secret");
        server.expect(anything()).andRespond(withSuccess("{\"errcode\":40125,\"errmsg\":\"test-secret\"}",MediaType.TEXT_PLAIN));
        assertThatThrownBy(()->gateway.exchange("code")).isInstanceOfSatisfying(ApiException.class,
                error->assertThat(error.code()).isEqualTo("WECHAT_CONFIGURATION_INVALID")).hasMessageNotContaining("test-secret");
        server.verify();
    }
    @Test void errorsAreMappedWithoutProviderDetailOrSecrets() {
        for(int code:new int[]{40029,40163,40013,40125,40164,45011,-1}) {
            var builder=RestClient.builder().baseUrl("https://api.weixin.qq.com");
            var server=MockRestServiceServer.bindTo(builder).build();
            var gateway=new WechatCodeGateway(builder.build(),"wx-test","test-secret");
            server.expect(anything()).andRespond(withSuccess("{\"errcode\":"+code+",\"errmsg\":\"test-secret\"}",MediaType.APPLICATION_JSON));
            assertThatThrownBy(()->gateway.exchange("code")).isInstanceOf(ApiException.class).hasMessageNotContaining("test-secret");server.verify();
        }
    }
    @Test void transportFailureNeverLeaksSecretBearingUrl() {
        var builder=RestClient.builder().baseUrl("https://api.weixin.qq.com");
        var server=MockRestServiceServer.bindTo(builder).build();
        var gateway=new WechatCodeGateway(builder.build(),"wx-test","test-secret");
        server.expect(anything()).andRespond(withServerError());
        assertThatThrownBy(()->gateway.exchange("code")).isInstanceOf(ApiException.class).hasMessageNotContaining("test-secret");
        assertThatThrownBy(()->new WechatCodeGateway(builder.build(),"wx-test","").exchange("code"))
                .isInstanceOf(ApiException.class).hasMessageContaining("AppSecret");
    }
}
