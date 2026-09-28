package com.cloudtea.marketing;

import com.cloudtea.merchantworkflow.WorkflowDtos.Channel;
import com.cloudtea.merchantworkflow.WorkflowPolicy;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

/** Mirrors the published copy schema, then applies fact and placeholder checks beyond JSON Schema. */
@Component
public class MarketingCopyPolicy {
    private static final Pattern PLACEHOLDER=Pattern.compile("\\{\\{([A-Za-z]+)}}");
    private static final Set<String> PLACEHOLDERS=Set.of("productName","teaType","originClaim","netContentGrams","priceYuan");
    private final WorkflowRepository db;
    public MarketingCopyPolicy(WorkflowRepository db){this.db=db;}

    public ObjectNode validate(ObjectNode copy,Channel channel,Map<String,Object> facts) {
        var allowed=Set.of("schemaVersion","channel","title","subtitle","body","sellingPoints","hashtags","cta","missingFactKeys");
        WorkflowPolicy.unknown(copy,allowed,"content");
        for(String key:allowed)if(!copy.has(key))throw rejected("缺少文案字段："+key);
        if(!"merchant-marketing-copy.v1".equals(copy.path("schemaVersion").asText())||!channel.name().equals(copy.path("channel").asText()))throw rejected("文案版本或渠道不匹配");
        string(copy.get("title"),channel==Channel.MINIPROGRAM?24:channel==Channel.WECHAT_MOMENTS?36:40,true);
        string(copy.get("subtitle"),channel==Channel.MINIPROGRAM?50:60,false);
        string(copy.get("body"),channel==Channel.MINIPROGRAM?240:channel==Channel.WECHAT_MOMENTS?500:1200,true);
        array(copy.get("sellingPoints"),3);
        for(var point:copy.get("sellingPoints")) {
            if(!point.isObject())throw rejected("卖点格式无效");WorkflowPolicy.unknown(point,Set.of("text","factKeys"),"sellingPoint");
            string(point.path("text"),100,true);keys(point.path("factKeys"),true);
            for(var key:point.path("factKeys"))if(!facts.containsKey(key.asText()))throw rejected("卖点引用了未确认的事实："+key.asText());
        }
        array(copy.get("hashtags"),channel==Channel.MINIPROGRAM?0:channel==Channel.WECHAT_MOMENTS?3:5);
        var tags=new HashSet<String>();
        for(var tag:copy.get("hashtags")){string(tag,20,true);if(!tag.asText().matches("[^\\s#<>:/]+")||!tags.add(tag.asText()))throw rejected("话题格式无效或重复");}
        var cta=copy.get("cta");if(!cta.isObject())throw rejected("操作按钮格式无效");WorkflowPolicy.unknown(cta,Set.of("type","label"),"cta");
        if(!("VIEW_PRODUCT".equals(cta.path("type").asText())&&"查看茶品".equals(cta.path("label").asText()))&&!("BOOK_TASTING".equals(cta.path("type").asText())&&"预约试饮".equals(cta.path("label").asText())))throw rejected("操作按钮类型与文字无效");
        keys(copy.get("missingFactKeys"),false);
        for(String field:List.of("title","subtitle","body"))checkText(copy.get(field).asText(),facts);
        for(var point:copy.get("sellingPoints"))checkText(point.path("text").asText(),facts);
        for(var tag:copy.get("hashtags"))checkText(tag.asText(),facts);
        return copy.deepCopy();
    }
    public ObjectNode render(ObjectNode copy,Map<String,Object> facts) {
        return (ObjectNode)replace(copy,facts);
    }
    private JsonNode replace(JsonNode node,Map<String,Object> facts) {
        if(node.isObject()){ObjectNode out=db.json.createObjectNode();node.fields().forEachRemaining(e->out.set(e.getKey(),replace(e.getValue(),facts)));return out;}
        if(node.isArray()){ArrayNode out=db.json.createArrayNode();node.forEach(v->out.add(replace(v,facts)));return out;}
        if(!node.isTextual())return node;
        String text=node.asText();var matcher=PLACEHOLDER.matcher(text);StringBuilder out=new StringBuilder();
        while(matcher.find()) {String key=matcher.group(1);Object value=facts.get(key.equals("priceYuan")?"priceFen":key);
            if(value==null||value.toString().isBlank())throw rejected("缺少占位符所需事实："+key);
            String replacement=key.equals("priceYuan")?new BigDecimal(value.toString()).movePointLeft(2).setScale(2).toPlainString():value.toString();
            matcher.appendReplacement(out,java.util.regex.Matcher.quoteReplacement(replacement));}
        matcher.appendTail(out);return TextNode.valueOf(out.toString());
    }
    private void checkText(String text,Map<String,Object> facts) {
        var matcher=PLACEHOLDER.matcher(text);while(matcher.find()) {
            String key=matcher.group(1);if(!PLACEHOLDERS.contains(key)||!facts.containsKey(key.equals("priceYuan")?"priceFen":key))throw rejected("未知或未确认的事实占位符："+key);
        }
        String plain=text.replace("¥{{priceYuan}}","").replace("￥{{priceYuan}}","");plain=PLACEHOLDER.matcher(plain).replaceAll("");
        if(plain.contains("{{")||plain.contains("}}")||Pattern.compile("[0-9０-９¥￥<>]|https?://|www\\.|折扣|满减|限量|第一|最低|治愈|治疗|降血压|假一赔十").matcher(plain).find())
            throw rejected("数字和价格请使用事实占位符，文案不能包含未经确认的促销、功效或链接");
    }
    private static void string(JsonNode n,int max,boolean required){if(n==null||!n.isTextual()||n.asText().codePointCount(0,n.asText().length())>max||(required&&n.asText().isBlank()))throw rejected("文案文字类型或长度无效");}
    private static void array(JsonNode n,int max){if(n==null||!n.isArray()||n.size()>max)throw rejected("文案列表类型或长度无效");}
    private static void keys(JsonNode n,boolean required){array(n,7);if(required&&n.isEmpty())throw rejected("卖点必须关联事实");var seen=new HashSet<String>();for(var k:n)if(!k.isTextual()||!WorkflowPolicy.FACT_KEYS.contains(k.asText())||!seen.add(k.asText()))throw rejected("事实键无效或重复");}
    private static ApiException rejected(String message){return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"COPY_POLICY_REJECTED",message);}
}
