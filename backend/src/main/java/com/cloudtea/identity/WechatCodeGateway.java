package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Exchange only a wx.login code; never accept a client-supplied OpenID. */
@Component
public class WechatCodeGateway {
    private final RestClient client;
    private final ObjectMapper json=new ObjectMapper();
    private final String appId, secret;
    @org.springframework.beans.factory.annotation.Autowired
    public WechatCodeGateway(@Value("${cloudtea.wechat.app-id:}") String appId,
                             @Value("${cloudtea.wechat.app-secret:}") String secret) {
        this(client(), appId, secret);
    }
    WechatCodeGateway(RestClient client, String appId, String secret) {
        this.client=client;this.appId=appId;this.secret=secret;
    }
    private static RestClient client() {
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);factory.setReadTimeout(10000);
        return RestClient.builder().baseUrl("https://api.weixin.qq.com").requestFactory(factory).build();
    }
    public boolean configured() { return !appId.isBlank()&&!secret.isBlank(); }
    public String exchange(String code) {
        if(!configured())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_NOT_CONFIGURED","请在后端配置小程序 AppID 与 AppSecret");
        JsonNode result;
        try {
            // WeChat sends JSON with Content-Type text/plain; parse the text explicitly.
            String body=client.get().uri(uri->uri.path("/sns/jscode2session").queryParam("appid",appId)
                    .queryParam("secret",secret).queryParam("js_code",code).queryParam("grant_type","authorization_code").build())
                    .retrieve().body(String.class);
            result=body==null?null:json.readTree(body);
        } catch(Exception e) {
            // Provider exceptions may contain the URL (including the secret). Do not propagate them.
            throw new ApiException(HttpStatus.BAD_GATEWAY,"WECHAT_PROVIDER_UNAVAILABLE","微信登录服务暂时不可用，请重试");
        }
        int error=result==null?-1:result.path("errcode").asInt(0);
        if(error==40013||error==40125||error==40164)
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_CONFIGURATION_INVALID","微信登录配置无效，请检查 AppID、AppSecret 及服务端 IP 设置");
        if(error==-1||error==45011)
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_PROVIDER_BUSY","微信登录服务繁忙，请稍后重试");
        String openId=result==null?"":result.path("openid").asText("");
        if(error!=0||openId.isBlank())
            throw new ApiException(HttpStatus.UNAUTHORIZED,"WECHAT_CODE_INVALID","微信登录凭证无效或已过期，请重新登录");
        return openId;
    }
}
