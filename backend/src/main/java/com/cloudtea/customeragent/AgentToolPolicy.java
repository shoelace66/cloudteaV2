package com.cloudtea.customeragent;

import com.fasterxml.jackson.databind.JsonNode;
import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import java.util.*;

/** Model output is untrusted. Schemas help the model; these checks enforce the boundary. */
public final class AgentToolPolicy {
    private AgentToolPolicy(){}
    public static final Set<String> PAGES=Set.of("home","store","guide","cabinet","profile","booking","tasting-events","orders","preferences","tickets","cart","recognize","addresses","coupons","personal","favorites","history","points","membership");
    public static final Set<String> NAMES=Set.of("search_products","search_knowledge","get_customer_context","navigate_page","prepare_order","draft_ticket","request_handoff","add_to_cart","save_address","update_profile");
    static List<Map<String,Object>> definitions(Set<String> allowed) {
        return definitions().stream().filter(def -> allowed.contains(((Map<?,?>)def.get("function")).get("name"))).toList();
    }
    static String publicLabel(String tool) {
        return switch (tool) {
            case "search_products" -> "核对商品";
            case "search_knowledge" -> "查找茶品资料";
            case "get_customer_context" -> "读取已授权偏好";
            case "navigate_page" -> "准备页面跳转";
            case "prepare_order" -> "准备选购信息";
            case "add_to_cart" -> "准备购物车操作";
            case "save_address" -> "准备收货地址";
            case "update_profile" -> "准备昵称修改";
            case "draft_ticket" -> "拟写服务工单";
            case "request_handoff" -> "准备联系商家";
            default -> "操作请求";
        };
    }
    public static List<Map<String,Object>> definitions(){return List.of(
        tool("search_products","查询本店实时在售茶品价格库存。预算以分计；不能编造商品或价格。",Map.of("budgetMaxFen",integer(0,10000000),"quantity",integer(1,99),"avoidTags",strings(),"teaTypes",strings()),List.of()),
        tool("search_knowledge","仅检索已发布茶品/门店知识，返回候选来源；只在回答实际使用相关摘录时引用其key。平台功能、积分会员、头像或页面入口请直接使用平台功能说明，不调用此工具。",Map.of("query",string(),"productIds",strings()),List.of("query")),
        tool("get_customer_context","只读取顾客授权的偏好记忆，不自动检索或返回茶品知识。",Map.of(),List.of()),
        tool("navigate_page","提出前往一个顾客页面的操作卡，由顾客点击确认后跳转。",Map.of("page",Map.of("type","string","enum",PAGES.stream().sorted().toList())),List.of("page")),
        tool("prepare_order","为顾客预填一款茶的sku和数量，需要先查询真实商品。只生成确认卡，不下单、不支付。",Map.of("skuId",string(),"quantity",integer(1,99)),List.of("skuId","quantity")),
        tool("add_to_cart","提议将已查询的在售商品加入当前门店购物车，必须由顾客确认。",Map.of("skuId",string(),"quantity",integer(1,99)),List.of("skuId","quantity")),
        tool("save_address","提议保存顾客明确提供的收货地址，必须由顾客确认。",Map.of("recipient",string(),"phone",string(),"province",string(),"city",string(),"district",string(),"detail",string()),List.of("recipient","phone","province","city","detail")),
        tool("update_profile","提议修改顾客昵称，必须由顾客确认。",Map.of("displayName",string()),List.of("displayName")),
        tool("draft_ticket","根据顾客问题拟好工单，由顾客确认提交；不可声称已经处理。",Map.of("subject",string(),"description",string()),List.of("subject","description")),
        tool("request_handoff","无法解决、需要商家判断或顾客要求人工时申请商家介入。确认后共享当前会话摘要及问题。",Map.of("subject",string(),"description",string(),"reason",string()),List.of("subject","description","reason"))
    );}
    private static Map<String,Object> tool(String name,String description,Map<String,Object> properties,List<String> required){
        return Map.of("type","function","function",Map.of("name",name,"description",description,"parameters",Map.of("type","object","properties",properties,"required",required,"additionalProperties",false)));
    }
    private static Map<String,Object> string(){return Map.of("type","string");}
    private static Map<String,Object> strings(){return Map.of("type","array","items",string(),"maxItems",10);}
    private static Map<String,Object> integer(int min,int max){return Map.of("type","integer","minimum",min,"maximum",max);}
    public static void fields(JsonNode args,String... allowed){
        if(args==null||!args.isObject())throw bad("工具参数必须为对象");
        Set<String> keys=Set.of(allowed);args.fieldNames().forEachRemaining(k->{if(!keys.contains(k))throw bad("工具包含不允许的参数");});
    }
    public static String text(JsonNode args,String key,int max){
        JsonNode value=args.path(key);if(!value.isTextual()||value.asText().isBlank()||value.asText().length()>max)throw bad("参数 "+key+" 缺失或超长");
        return value.asText().strip();
    }
    public static int number(JsonNode args,String key,int fallback,int min,int max){
        if(!args.has(key))return fallback;JsonNode n=args.get(key);
        if(!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<min||n.intValue()>max)throw bad("参数 "+key+" 超出范围");return n.intValue();
    }
    public static UUID uuid(JsonNode args,String key){try{String value=text(args,key,36);UUID parsed=UUID.fromString(value);if(!parsed.toString().equalsIgnoreCase(value))throw new IllegalArgumentException();return parsed;}catch(IllegalArgumentException ex){throw bad("参数 "+key+" 必须是 UUID");}}
    public static List<String> strings(JsonNode args,String key){
        if(!args.has(key))return List.of();var value=args.get(key);
        if(!value.isArray()||value.size()>10)throw bad("参数 "+key+" 必须为至多十项列表");
        var result=new ArrayList<String>();for(JsonNode v:value){if(!v.isTextual()||v.asText().length()>80)throw bad("列表参数无效");result.add(v.asText());}return result;
    }
    public static ApiException bad(String message){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_TOOL_ARGUMENTS",message);}
}
