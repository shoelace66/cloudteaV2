package com.cloudtea.merchantworkflow;

import com.cloudtea.catalog.MerchantCatalogController.ProductRequest;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static com.cloudtea.merchantworkflow.WorkflowRepository.*;
import static com.cloudtea.merchantworkflow.WorkflowDtos.*;

@Component
public class WorkflowPolicy {
    public static final Set<String> FACT_KEYS=Set.of("productName","teaType","originClaim","netContentGrams","priceFen","flavorDescription","brewingSummary");
    public static final Set<String> TERMINAL=Set.of("SUCCEEDED","CANCELLED");
    private final WorkflowRepository db;
    private final WorkflowConfiguration config;
    public WorkflowPolicy(WorkflowRepository db,WorkflowConfiguration config){this.db=db;this.config=config;}
    public void enabled(){if(!config.enabled())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WORKFLOW_DISABLED","商品上新工作流尚未启用");}
    public void editable(ActorPrincipal a,Map<String,Object> run,long revision) {
        if(!a.hasRole("OWNER")&&!a.actorId().equals(String.valueOf(run.get("created_by"))))
            throw new ApiException(HttpStatus.FORBIDDEN,"WORKFLOW_PERMISSION_REQUIRED","只能编辑本人发起的流程");
        version(run,revision);
        if(TERMINAL.contains(run.get("status")))throw conflict("INVALID_WORKFLOW_STATE","已完成或取消的流程不能编辑");
    }
    public static void version(Map<String,Object> run,long revision){if(number(run,"revision")!=revision)throw conflict("REVISION_CONFLICT","流程已变化，请刷新核对后重试");}
    public static void idle(Map<String,Object> run){if("RUNNING".equals(run.get("status")))throw conflict("INVALID_WORKFLOW_STATE","正在生成，请等待或取消后编辑");}
    public static void owner(ActorPrincipal a){if(!a.hasRole("OWNER"))throw new ApiException(HttpStatus.FORBIDDEN,"OWNER_PERMISSION_REQUIRED","当前操作需要店主权限");}
    public ObjectNode validateDraft(ObjectNode input) {
        unknown(input,Set.of("sourceText","sourceFileIds","product","knowledge","imageAssetIds","confirmedFactKeys","marketing"),"draft");
        ObjectNode d=input.deepCopy();
        text(d,"sourceText",20000,false);
        identifiers(d,"sourceFileIds",5);identifiers(d,"imageAssetIds",5);
        var p=object(d,"product");unknown(p,Set.of("name","teaType","skuName","netContentGrams","priceFen","initialStock","originClaim","flavorTags","description"),"product");
        text(p,"name",160,false);text(p,"teaType",40,false);text(p,"skuName",180,false);text(p,"originClaim",200,true);text(p,"description",2000,false);
        if(p.has("netContentGrams")) {
            String grams=p.path("netContentGrams").asText();
            if(!p.get("netContentGrams").isTextual()||!grams.matches("[0-9]{1,6}(\\.[0-9]{1,2})?"))throw invalid("净含量应为最多两位小数的十进制字符串");
            BigDecimal n=new BigDecimal(grams);if(n.compareTo(new BigDecimal("0.01"))<0||n.compareTo(new BigDecimal("100000"))>0)throw invalid("净含量超出范围");
        }
        integer(p,"priceFen",0,10000000);integer(p,"initialStock",0,1000000);
        if(p.has("flavorTags")){array(p.get("flavorTags"),20,"flavorTags");for(var tag:p.get("flavorTags"))if(!tag.isTextual()||!tag.asText().matches("[a-z0-9_]{1,40}"))throw invalid("风味标签格式无效");}
        var k=object(d,"knowledge");unknown(k,Set.of("title","content","facts"),"knowledge");text(k,"title",200,false);text(k,"content",20000,false);
        var facts=object(k,"facts");unknown(facts,Set.of("brew.temp_c","brew.tea_grams","brew.water_ml","brew.seconds"),"knowledge.facts");
        facts.fields().forEachRemaining(e->{if(!e.getValue().isNumber())throw invalid("冲泡参数必须为数字");double v=e.getValue().asDouble();double min=switch(e.getKey()){case "brew.tea_grams"->0.1;case "brew.water_ml"->20;default->1;};double max=switch(e.getKey()){case "brew.water_ml"->5000;case "brew.seconds"->3600;default->100;};if(!Double.isFinite(v)||v<min||v>max)throw invalid("冲泡参数超出范围");});
        if(d.has("confirmedFactKeys")){array(d.get("confirmedFactKeys"),7,"confirmedFactKeys");var seen=new HashSet<String>();for(var key:d.get("confirmedFactKeys"))if(!key.isTextual()||!FACT_KEYS.contains(key.asText())||!seen.add(key.asText()))throw invalid("事实确认字段无效或重复");}
        var m=object(d,"marketing");unknown(m,Set.of("goal","tone","channels"),"marketing");text(m,"goal",300,false);text(m,"tone",120,false);
        if(m.has("channels")){array(m.get("channels"),3,"channels");var seen=new HashSet<String>();for(var c:m.get("channels")){try{Channel.valueOf(c.asText());}catch(Exception ex){throw invalid("文案渠道无效");}if(!c.isTextual()||!seen.add(c.asText()))throw invalid("文案渠道重复");}}
        return d;
    }
    public List<Map<String,String>> issues(ObjectNode d) {
        List<Map<String,String>> issues=new ArrayList<>();
        for(String name:List.of("name","teaType","skuName","netContentGrams","priceFen","initialStock"))
            if(d.path("product").path(name).isMissingNode()||d.path("product").path(name).asText().isBlank())issues.add(issue("product."+name,"请补全商品字段"));
        for(String name:List.of("title","content"))if(d.path("knowledge").path(name).asText().isBlank())issues.add(issue("knowledge."+name,"请补全商品知识说明"));
        var confirmed=new HashSet<String>();d.path("confirmedFactKeys").forEach(v->confirmed.add(v.asText()));
        for(String key:List.of("productName","teaType","netContentGrams","priceFen"))if(!confirmed.contains(key))issues.add(issue("confirmedFactKeys."+key,"请核对并确认商品事实"));
        if(!channels(d).isEmpty()&&d.path("imageAssetIds").isEmpty())issues.add(issue("imageAssetIds","请上传商品实拍主图，或取消营销渠道仅发布商品"));
        return issues;
    }
    public void requireComplete(ObjectNode d){var issues=issues(d);if(!issues.isEmpty())throw invalid(issues.getFirst().get("field")+"："+issues.getFirst().get("message"));}
    public List<Channel> channels(JsonNode d){List<Channel> out=new ArrayList<>();d.path("marketing").path("channels").forEach(v->out.add(Channel.valueOf(v.asText())));return out;}
    public Map<String,Object> facts(JsonNode d) {
        var p=d.path("product");Map<String,Object> facts=new LinkedHashMap<>();
        var confirmed=new HashSet<String>();d.path("confirmedFactKeys").forEach(v->confirmed.add(v.asText()));
        Map<String,String> fields=Map.of("productName","name","teaType","teaType","originClaim","originClaim","netContentGrams","netContentGrams","priceFen","priceFen","flavorDescription","description");
        fields.forEach((key,field)->{var v=p.path(field);if(confirmed.contains(key)&&!v.isNull()&&!v.isMissingNode()&&!v.asText().isBlank())facts.put(key,v.isIntegralNumber()?v.longValue():v.asText());});
        if(confirmed.contains("brewingSummary")&&!d.path("knowledge").path("facts").isEmpty())facts.put("brewingSummary",db.write(d.path("knowledge").path("facts")));
        return facts;
    }
    public String sourceFingerprint(ObjectNode d) {return db.hash(Map.of("facts",facts(d),"product",d.path("product"),"knowledge",d.path("knowledge"),"images",d.path("imageAssetIds"),"goal",d.path("marketing").path("goal"),"tone",d.path("marketing").path("tone")));}
    public String businessFingerprint(ObjectNode d){return db.hash(Map.of("product",d.path("product"),"knowledge",d.path("knowledge")));}
    public ProductRequest product(ObjectNode d) {
        var p=d.path("product");var tags=new ArrayList<String>();p.path("flavorTags").forEach(v->tags.add(v.asText()));
        return new ProductRequest(p.path("name").asText(),p.path("teaType").asText(),tags,p.path("originClaim").isTextual()?p.path("originClaim").asText():null,
                p.path("description").asText(""),p.path("skuName").asText(),new BigDecimal(p.path("netContentGrams").asText()).doubleValue(),p.path("priceFen").asLong(),p.path("initialStock").asInt());
    }
    public ObjectNode publication(Publication p) {
        if(new HashSet<>(p.slots()).size()!=p.slots().size())throw invalid("推广位置不能重复");
        var out=db.json.valueToTree(p);ObjectNode result=(ObjectNode)out;
        if(p.siteEnabled()) {
            Instant start=p.startsAt()==null?Instant.now():p.startsAt();
            if(p.slots().isEmpty()||p.endsAt()==null||!p.endsAt().isAfter(start)||!p.endsAt().isAfter(Instant.now())||Duration.between(start,p.endsAt()).compareTo(Duration.ofDays(90))>0)
                throw invalid("请设置有效推广位和最长90天的起止时间");
            result.put("startsAt",start.toString());
        } else if(!p.slots().isEmpty()||p.startsAt()!=null||p.endsAt()!=null)throw invalid("未启用站内推广时无需设置位置和排期");
        return result;
    }
    public void validateReferences(ActorPrincipal a,ObjectNode d) {
        for(JsonNode file:d.path("sourceFileIds")) {
            if(db.scoped("SELECT count(*) FROM source_file WHERE id=:id AND "+SCOPE+" AND purpose='WORKFLOW_SOURCE' AND scan_status<>'REJECTED'",a)
                    .param("id",UUID.fromString(file.asText())).query(Integer.class).single()!=1)throw missing("ASSET_NOT_FOUND","来源文件不存在");
        }
        for(JsonNode image:d.path("imageAssetIds")) {
            if(db.scoped("SELECT count(*) FROM marketing_asset WHERE id=:id AND "+SCOPE+" AND state='READY' AND kind='PRODUCT_IMAGE'",a)
                    .param("id",UUID.fromString(image.asText())).query(Integer.class).single()!=1)throw missing("ASSET_NOT_FOUND","商品图片不存在或不可用");
        }
    }
    private static Map<String,String> issue(String field,String message){return Map.of("field",field,"code","REQUIRED","message",message);}
    public static void unknown(JsonNode node,Set<String> allowed,String field){node.fieldNames().forEachRemaining(k->{if(!allowed.contains(k))throw invalid(field+" 含未知字段："+k);});}
    private static ObjectNode object(ObjectNode n,String field){if(!n.has(field))n.putObject(field);if(!n.get(field).isObject())throw invalid(field+" 必须是对象");return (ObjectNode)n.get(field);}
    private static void text(ObjectNode n,String field,int max,boolean nullable){if(!n.has(field))return;JsonNode v=n.get(field);if(nullable&&v.isNull())return;if(!v.isTextual()||v.asText().codePointCount(0,v.asText().length())>max)throw invalid(field+" 类型或长度无效");}
    private static void integer(ObjectNode n,String field,long min,long max){if(!n.has(field))return;JsonNode v=n.get(field);if(!v.isIntegralNumber()||!v.canConvertToLong()||v.asLong()<min||v.asLong()>max)throw invalid(field+" 必须为范围内整数");}
    private static void array(JsonNode n,int max,String field){if(!n.isArray()||n.size()>max)throw invalid(field+" 必须为最多"+max+"项的数组");}
    private static void identifiers(ObjectNode n,String field,int max){if(!n.has(field))n.putArray(field);array(n.get(field),max,field);var seen=new HashSet<UUID>();for(var v:n.get(field)){try{if(!v.isTextual()||!v.asText().matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")||!seen.add(UUID.fromString(v.asText())))throw invalid(field+"含无效或重复ID");}catch(IllegalArgumentException ex){throw invalid(field+"含无效ID");}}}
}
