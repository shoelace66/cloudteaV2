package com.cloudtea.customeragent;

import com.cloudtea.catalog.CatalogService;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.knowledgegraph.CustomerKnowledgeGraphService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.cloudtea.customeragent.AgentToolPolicy.*;
import static com.cloudtea.customeragent.AgentRepository.*;

@Service
public class AgentBusinessTools {
    private final AgentRepository db;
    private final CatalogService catalog;
    private final CustomerKnowledgeGraphService graph;
    public AgentBusinessTools(AgentRepository db,CatalogService catalog,CustomerKnowledgeGraphService graph){this.db=db;this.catalog=catalog;this.graph=graph;}
    Object execute(ActorPrincipal actor,UUID conversation,UUID run,AgentModelGateway.ToolCall call){
        db.checkLive(actor);JsonNode a=call.arguments();
        return switch(call.name()) {
            case "search_products" -> {
                fields(a,"budgetMaxFen","quantity","avoidTags","teaTypes");
                yield catalog.search(actor.tenantId(),actor.storeId(),a.has("budgetMaxFen")?(long)number(a,"budgetMaxFen",0,0,10000000):null,
                        strings(a,"avoidTags"),strings(a,"teaTypes"),number(a,"quantity",1,1,99));
            }
            case "search_knowledge" -> {
                fields(a,"query","productIds");var ids=strings(a,"productIds");
                try{ids.forEach(UUID::fromString);}catch(IllegalArgumentException ex){throw bad("商品编号无效");}
                yield graph.prepareContext(actor,conversation,text(a,"query",1000),ids,6);
            }
            case "get_customer_context" -> {fields(a);yield graph.prepareContext(actor,conversation,"",List.of(),4);}
            case "navigate_page" -> {
                fields(a,"page");String page=text(a,"page",30);if(!PAGES.contains(page))throw bad("不能跳转到这个页面");
                yield db.propose(actor,conversation,run,call.id(),"NAVIGATE",Map.of("page",page));
            }
            case "prepare_order" -> {
                fields(a,"skuId","quantity");UUID sku=uuid(a,"skuId");int qty=number(a,"quantity",1,1,99);
                var product=liveSku(actor,sku,qty);var payload=new LinkedHashMap<String,Object>(product);
                payload.put("page","product");payload.put("quantity",qty);
                yield db.propose(actor,conversation,run,call.id(),"ORDER_PREFILL",payload);
            }
            case "add_to_cart" -> {
                fields(a,"skuId","quantity");UUID sku=uuid(a,"skuId");int qty=number(a,"quantity",1,1,99);
                var product=liveSku(actor,sku,qty);var payload=new LinkedHashMap<String,Object>(product);payload.put("quantity",qty);
                yield db.propose(actor,conversation,run,call.id(),"CART_ADD",payload);
            }
            case "save_address" -> {
                fields(a,"recipient","phone","province","city","district","detail");
                yield db.propose(actor,conversation,run,call.id(),"ADDRESS_SAVE",Map.of("recipient",text(a,"recipient",80),"phone",text(a,"phone",30),
                        "province",text(a,"province",80),"city",text(a,"city",80),"district",a.path("district").asText("").substring(0,Math.min(80,a.path("district").asText("").length())),"detail",text(a,"detail",300)));
            }
            case "update_profile" -> {
                fields(a,"displayName");yield db.propose(actor,conversation,run,call.id(),"PROFILE_UPDATE",Map.of("displayName",text(a,"displayName",80)));
            }
            case "draft_ticket" -> {
                fields(a,"subject","description");yield db.propose(actor,conversation,run,call.id(),"CREATE_TICKET",
                        Map.of("subject",text(a,"subject",160),"description",text(a,"description",2000)));
            }
            case "request_handoff" -> {
                fields(a,"subject","description","reason");yield db.propose(actor,conversation,run,call.id(),"REQUEST_HANDOFF",
                        handoffPayload(actor,conversation,text(a,"subject",160),text(a,"description",2000),text(a,"reason",500)));
            }
            default -> throw bad("未知工具，未执行任何操作");
        };
    }
    Map<String,Object> liveSku(ActorPrincipal actor,UUID sku,int quantity){
        return db.scoped("""
            SELECT s.id::text AS "skuId",s.name,s.price_fen AS "priceFen" FROM sku s
            JOIN product p ON p.id=s.product_id AND p.tenant_id=s.tenant_id
            JOIN stock_balance b ON b.sku_id=s.id AND b.tenant_id=s.tenant_id
            WHERE s.id=:sku AND s.tenant_id=:tenant::uuid AND b.store_id=:store::uuid
              AND s.status='ACTIVE' AND p.status='PUBLISHED' AND b.on_hand-b.reserved>=:qty
            """,actor).param("sku",sku).param("qty",quantity).query().listOfRows().stream().findFirst().orElseThrow(()->conflict("PRODUCT_UNAVAILABLE","商品已下架或库存不足，请重新选择"));
    }
    Map<String,Object> handoffPayload(ActorPrincipal actor,UUID conversation,String subject,String description,String reason){
        var context=new ArrayList<Map<String,Object>>();int remaining=4000;
        for(var m:db.history(actor,conversation,8)){
            String text=m.get("text").toString();text=text.substring(0,Math.min(text.length(),Math.min(800,remaining)));
            if(!text.isEmpty())context.add(Map.of("role",m.get("role"),"text",text));remaining-=text.length();if(remaining==0)break;
        }
        return Map.of("subject",subject,"description",description,"reason",reason,"context",context);
    }
}
