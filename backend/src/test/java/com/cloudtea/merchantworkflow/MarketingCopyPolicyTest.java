package com.cloudtea.merchantworkflow;

import com.cloudtea.marketing.MarketingCopyPolicy;
import com.cloudtea.merchantworkflow.WorkflowDtos.Channel;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class MarketingCopyPolicyTest {
    final ObjectMapper json=new ObjectMapper();
    final MarketingCopyPolicy policy=new MarketingCopyPolicy(new WorkflowRepository(mock(JdbcClient.class),json,mock(PlatformTransactionManager.class)));
    final Map<String,Object> facts=Map.of("productName","乌龙茶","teaType","乌龙茶","netContentGrams","100.00","priceFen",12800);
    ObjectNode copy(){
        var c=json.createObjectNode().put("schemaVersion","merchant-marketing-copy.v1").put("channel","MINIPROGRAM").put("title","新茶上新").put("subtitle","慢慢喝一杯茶")
                .put("body","{{productName}}，{{netContentGrams}}克，售价¥{{priceYuan}}。");
        c.putArray("sellingPoints").addObject().put("text","这是一款{{teaType}}").putArray("factKeys").add("teaType");
        c.putArray("hashtags");c.putArray("missingFactKeys");c.putObject("cta").put("type","VIEW_PRODUCT").put("label","查看茶品");return c;
    }
    @Test void onlyConfirmedFactsAreSubstitutedAndFenRemainsExact(){
        var result=policy.render(policy.validate(copy(),Channel.MINIPROGRAM,facts),facts);
        assertThat(result.path("body").asText()).isEqualTo("乌龙茶，100.00克，售价¥128.00。");
        assertThat(copy().path("body").asText()).contains("{{priceYuan}}");
    }
    @Test void outputCannotSetApprovalAndUnconfirmedOriginCannotBeInvented(){
        var approved=copy().put("approved",true);assertThatThrownBy(()->policy.validate(approved,Channel.MINIPROGRAM,facts)).hasMessageContaining("未知字段");
        var origin=copy().put("body","来自{{originClaim}}的茶");assertThatThrownBy(()->policy.validate(origin,Channel.MINIPROGRAM,facts)).hasMessageContaining("未确认");
        var unsupported=copy();((ObjectNode)unsupported.withArray("sellingPoints").get(0)).withArray("factKeys").add("originClaim");
        assertThatThrownBy(()->policy.validate(unsupported,Channel.MINIPROGRAM,facts)).hasMessageContaining("未确认");
    }
    @Test void literalPricesMedicalClaimsArbitraryLinksAndMismatchedCtaAreRejected(){
        for(String body:List.of("售价99元","价格￥１２８","治疗高血压","查看https://untrusted.example","<script>价格</script>","限量满减")){
            var value=copy().put("body",body);assertThatThrownBy(()->policy.validate(value,Channel.MINIPROGRAM,facts)).as(body).isInstanceOf(com.cloudtea.shared.api.ApiException.class);
        }
        var cta=copy();cta.withObject("/cta").put("type","CUSTOM_URL");assertThatThrownBy(()->policy.validate(cta,Channel.MINIPROGRAM,facts)).hasMessageContaining("按钮");
    }
}
