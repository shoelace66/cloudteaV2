package com.cloudtea.commerce;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.assistant.config.AiProperties;
import com.cloudtea.integration.ExternalAiService;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.util.*;

/** The contest payment endpoint never calls a money-moving provider. */
@RestController
@RequestMapping("/api/v1/orders")
public class ContestOrderController {
    private final com.cloudtea.reviews.ReviewReplyService reviewReplies; private final JdbcClient jdbc; private final ActorContext actors; private final InventoryService inventory; private final PointsService points;private final ExternalAiService ai;private final AiProperties aiProperties;private final RestClient model;private final ObjectMapper json;
    public ContestOrderController(JdbcClient jdbc,ActorContext actors,InventoryService inventory,PointsService points,ExternalAiService ai,AiProperties aiProperties,ObjectMapper json,com.cloudtea.reviews.ReviewReplyService reviewReplies){this.reviewReplies=reviewReplies;this.jdbc=jdbc;this.actors=actors;this.inventory=inventory;this.points=points;this.ai=ai;this.aiProperties=aiProperties;this.json=json;var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(3000);factory.setReadTimeout(8000);this.model=RestClient.builder().requestFactory(factory).build();}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}

    @PostMapping("/{id}/demo-payment") @Transactional
    Map<String,Object> pay(@PathVariable UUID id,@RequestHeader("Idempotency-Key") @NotBlank @Size(max=80) String key,@Valid @RequestBody DemoPayment r){var a=actors.requireCustomer();
        var rows=jdbc.sql("SELECT payment_status,payment_mode,delivery_mode FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid FOR UPDATE")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows();
        if(rows.isEmpty()||!"DEMO".equals(rows.getFirst().get("payment_mode")))throw conflict("DEMO_ORDER_REQUIRED","不是当前门店的演示支付订单");
        var previous=jdbc.sql("SELECT order_id,status,raw_reference->>'outcome' outcome FROM payment_record WHERE tenant_id=:t::uuid AND channel='DEMO' AND channel_transaction_id=:key")
                .param("t",a.tenantId()).param("key",key).query().listOfRows();
        if(!previous.isEmpty()){
            if(!id.equals(previous.getFirst().get("order_id"))||!r.outcome().equals(previous.getFirst().get("outcome")))throw conflict("IDEMPOTENCY_CONFLICT","同一支付请求号对应了不同订单或结果");
            return Map.of("orderId",id.toString(),"status",previous.getFirst().get("status"),"simulation",true,"replayed",true);
        }
        if(!"PENDING".equals(rows.getFirst().get("payment_status")))throw conflict("PAYMENT_STATE_CONFLICT","订单已支付或已关闭");
        String paymentStatus=switch(r.outcome()){case "SUCCESS"->"CONFIRMED";case "FAILED"->"FAILED";default->"CLOSED";};
        jdbc.sql("INSERT INTO payment_record(id,tenant_id,order_id,channel,channel_transaction_id,amount_fen,status,verified_by,verified_at,raw_reference) SELECT :pid,:t::uuid,id,'DEMO',:key,total_fen,:status,:actor::uuid,now(),jsonb_build_object('simulation',true,'outcome',:outcome) FROM customer_order WHERE id=:id")
                .param("pid",UUID.randomUUID()).param("t",a.tenantId()).param("key",key).param("status",paymentStatus).param("actor",a.actorId()).param("outcome",r.outcome()).param("id",id).update();
        if("CONFIRMED".equals(paymentStatus)){
            jdbc.sql("UPDATE customer_order SET payment_status='EXTERNAL_CONFIRMED',fulfillment_status='READY',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();
            jdbc.sql("UPDATE customer_coupon SET status='USED',used_at=now() WHERE order_id=:id AND status='LOCKED'").param("id",id).update();
            points.reconcile(a.tenantId(),id,"DEMO_PAYMENT:"+key,null);
        }else if("CLOSED".equals(paymentStatus)){
            jdbc.sql("UPDATE customer_order SET payment_status='CLOSED',fulfillment_status='CANCELLED',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();
            inventory.release(a.tenantId(),id,a.actorId(),false);
            jdbc.sql("UPDATE customer_coupon SET status='AVAILABLE',order_id=NULL WHERE order_id=:id AND status='LOCKED'").param("id",id).update();
        }
        return Map.of("orderId",id.toString(),"status",paymentStatus,"simulation",true,"replayed",false);
    }
    public record DemoPayment(@NotBlank @Pattern(regexp="SUCCESS|FAILED|CANCELLED") String outcome){}

    @PostMapping("/{id}/ship") @Transactional
    Map<String,Object> ship(@PathVariable UUID id,@Valid @RequestBody Shipment r){var a=actors.requireMerchant();
        var rows=jdbc.sql("SELECT delivery_mode FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND payment_status IN ('PAID','EXTERNAL_CONFIRMED') AND fulfillment_status='READY' FOR UPDATE")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();
        if(rows.isEmpty()||!"EXPRESS".equals(rows.getFirst().get("delivery_mode")))throw conflict("ORDER_NOT_SHIPPABLE","订单未付款、已发货或不是快递订单");
        var lines=jdbc.sql("SELECT sku_id::text,quantity FROM order_item WHERE tenant_id=:t::uuid AND order_id=:id ORDER BY sku_id")
                .param("t",a.tenantId()).param("id",id).query().listOfRows();
        for(var line:lines){int qty=((Number)line.get("quantity")).intValue();inventory.change(a.tenantId(),a.storeId(),(String)line.get("sku_id"),-qty,-qty,"ORDER_SHIPPED",id,a.actorId());}
        jdbc.sql("UPDATE stock_reservation SET status='CONSUMED',revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND owner_type='ORDER' AND owner_id=:id AND status='ACTIVE'")
                .param("t",a.tenantId()).param("id",id).update();
        List<Map<String,Object>> events=new ArrayList<>();events.add(Map.of("detail","商家已发货（演示轨迹）","time",java.time.Instant.now().toString()));if(r.events()!=null)for(String detail:r.events())events.add(Map.of("detail",detail.strip(),"time",java.time.Instant.now().toString()));
        jdbc.sql("INSERT INTO order_shipment(order_id,tenant_id,store_id,carrier,tracking_no,tracking_events) VALUES (:id,:t::uuid,:s::uuid,:carrier,:tracking,CAST(:events AS jsonb))")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("carrier",r.carrier()).param("tracking",r.trackingNo()).param("events",write(events)).update();
        jdbc.sql("UPDATE customer_order SET fulfillment_status='SHIPPED',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();
        return Map.of("orderId",id.toString(),"fulfillmentStatus","SHIPPED","trackingNo",r.trackingNo());
    }
    public record Shipment(@NotBlank @Size(max=80) String carrier,@NotBlank @Size(max=100) String trackingNo,@Size(max=10) List<@NotBlank @Size(max=100) String> events){}

    @PostMapping("/{id}/return-received") @Transactional
    Map<String,Object> returnReceived(@PathVariable UUID id,@Valid @RequestBody ReturnReceipt r){var a=actors.requireOwner();
        // Serialize return receipt with customer receipt and refund completion on the order first.
        var order=jdbc.sql("SELECT id FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND delivery_mode='EXPRESS' AND fulfillment_status IN ('SHIPPED','FULFILLED') FOR UPDATE")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query(UUID.class).optional();
        if(order.isEmpty())throw conflict("RETURN_NOT_ALLOWED","该快递订单没有待处理退货");
        var shipment=jdbc.sql("SELECT sh.return_received_at FROM order_shipment sh JOIN customer_order o ON o.id=sh.order_id WHERE o.id=:id AND o.tenant_id=:t::uuid AND o.store_id=:s::uuid AND EXISTS(SELECT 1 FROM refund_record rr WHERE rr.order_id=o.id AND rr.status IN ('REQUESTED','PROCESSING')) FOR UPDATE OF sh")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows().stream().findFirst().orElseThrow(()->conflict("RETURN_NOT_ALLOWED","该快递订单没有待处理退货"));
        if(shipment.get("return_received_at")!=null)throw conflict("RETURN_ALREADY_RECEIVED","退货已登记");
        if(r.restock()){
            boolean full=jdbc.sql("SELECT count(*)>0 FROM refund_record rr JOIN customer_order o ON o.id=rr.order_id WHERE o.id=:id AND rr.status IN ('REQUESTED','PROCESSING') AND rr.amount_fen=o.total_fen")
                    .param("id",id).query(Boolean.class).single();
            if(!full)throw conflict("FULL_RETURN_REQUIRED","仅整单退货可以整单回库");
            var lines=jdbc.sql("SELECT sku_id::text,quantity FROM order_item WHERE tenant_id=:t::uuid AND order_id=:id ORDER BY sku_id")
                    .param("t",a.tenantId()).param("id",id).query().listOfRows();
            for(var line:lines)inventory.change(a.tenantId(),a.storeId(),(String)line.get("sku_id"),((Number)line.get("quantity")).intValue(),0,"RETURN_RESTOCK",id,a.actorId());
        }
        jdbc.sql("UPDATE order_shipment SET return_received_at=now(),restocked=:restock WHERE order_id=:id")
                .param("restock",r.restock()).param("id",id).update();return Map.of("orderId",id.toString(),"restocked",r.restock());
    }
    public record ReturnReceipt(boolean restock){}

    @PostMapping("/{id}/receive") @Transactional
    Map<String,Object> receive(@PathVariable UUID id){var a=actors.requireCustomer();
        var order=jdbc.sql("SELECT payment_mode FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND delivery_mode='EXPRESS' AND fulfillment_status='SHIPPED' AND payment_status IN ('PAID','EXTERNAL_CONFIRMED') FOR UPDATE")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows().stream().findFirst()
                .orElseThrow(()->conflict("ORDER_NOT_RECEIVABLE","订单未付款、尚未发货、已收货或已退款"));
        boolean returning=jdbc.sql("SELECT EXISTS(SELECT 1 FROM refund_record WHERE tenant_id=:t::uuid AND order_id=:id AND status IN ('REQUESTED','PROCESSING')) OR EXISTS(SELECT 1 FROM order_shipment WHERE tenant_id=:t::uuid AND order_id=:id AND return_received_at IS NOT NULL)")
                .param("t",a.tenantId()).param("id",id).query(Boolean.class).single();
        if(returning)throw conflict("ORDER_NOT_RECEIVABLE","订单正在退款或已退货，不能确认收货");
        var lines=jdbc.sql("SELECT i.id::text,i.sku_id::text,i.product_id::text,i.name_snapshot,i.quantity,s.net_content_grams FROM order_item i JOIN product p ON p.id=i.product_id AND p.tenant_id=i.tenant_id AND p.product_type='TEA' JOIN sku s ON s.id=i.sku_id AND s.tenant_id=i.tenant_id WHERE i.tenant_id=:t::uuid AND i.order_id=:id")
                .param("t",a.tenantId()).param("id",id).query().listOfRows();
        for(var line:lines)jdbc.sql("INSERT INTO owned_tea(id,tenant_id,store_id,customer_id,product_id,sku_id,order_item_id,display_name,remaining_grams,status) VALUES (:id,:t::uuid,:s::uuid,:c::uuid,:p::uuid,:sku::uuid,:line::uuid,:name,:grams,'ACTIVE')")
                .param("id",UUID.randomUUID()).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).param("p",line.get("product_id"))
                .param("sku",line.get("sku_id")).param("line",line.get("id")).param("name",line.get("name_snapshot"))
                .param("grams",((Number)line.get("net_content_grams")).doubleValue()*((Number)line.get("quantity")).intValue()).update();
        jdbc.sql("UPDATE order_shipment SET received_at=now(),tracking_events=tracking_events||jsonb_build_array(jsonb_build_object('detail','顾客已确认收货（演示轨迹）','time',now())) WHERE order_id=:id").param("id",id).update();
        jdbc.sql("UPDATE customer_order SET fulfillment_status='FULFILLED',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();
        points.reconcile(a.tenantId(),id,"RECEIVED",null);
        return Map.of("orderId",id.toString(),"fulfillmentStatus","FULFILLED","simulation","DEMO".equals(order.get("payment_mode")));
    }
    @GetMapping("/{id}/shipment")
    Map<String,Object> shipment(@PathVariable UUID id){var a=actors.require();
        String where=a.hasRole("CUSTOMER")?"o.customer_id=:actor::uuid AND o.store_id=:store::uuid":"o.store_id=:store::uuid";
        var rows=jdbc.sql("SELECT sh.carrier,sh.tracking_no,sh.shipped_at,sh.received_at,sh.return_received_at,sh.restocked,sh.tracking_events::text tracking_events FROM order_shipment sh JOIN customer_order o ON o.id=sh.order_id WHERE o.id=:id AND o.tenant_id=:t::uuid AND "+where)
                .param("id",id).param("t",a.tenantId()).param("actor",a.actorId()).param("store",a.storeId()).query().listOfRows();
        if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"SHIPMENT_NOT_FOUND","暂无物流记录");var result=rows.getFirst();try{result.put("tracking_events",json.readTree((String)result.get("tracking_events")));}catch(Exception e){throw new IllegalStateException(e);}return result;}
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    @PostMapping("/{id}/review") @Transactional
    Map<String,Object> review(@PathVariable UUID id,@Valid @RequestBody Review r){var a=actors.requireCustomer();boolean valid=jdbc.sql("SELECT count(*)>0 FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND fulfillment_status='FULFILLED' AND delivery_mode='EXPRESS'")
            .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query(Boolean.class).single();if(!valid)throw conflict("REVIEW_NOT_ALLOWED","仅本人已收货订单可以评价");
        UUID reviewId=UUID.randomUUID();int inserted=jdbc.sql("INSERT INTO order_review(id,tenant_id,order_id,customer_id,rating,content) VALUES (:review,:t::uuid,:id,:c::uuid,:rating,:content) ON CONFLICT(order_id,customer_id) DO NOTHING")
                .param("review",reviewId).param("t",a.tenantId()).param("id",id).param("c",a.actorId()).param("rating",r.rating()).param("content",r.content()).update();if(inserted==0)throw conflict("REVIEW_ALREADY_EXISTS","该订单已评价，请查看已发布评价");reviewReplies.enqueueNewReview(a,reviewId);return Map.of("id",reviewId.toString());}
    public record Review(@Min(1) @Max(5) int rating,@NotBlank @Size(max=1000) String content){}
    @PostMapping("/{id}/review-draft")
    Map<String,Object> reviewDraft(@PathVariable UUID id,@Valid @RequestBody ReviewFeeling r){var a=actors.requireCustomer();boolean received=jdbc.sql("SELECT count(*)>0 FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND fulfillment_status='FULFILLED' AND delivery_mode='EXPRESS'").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query(Boolean.class).single();if(!received)throw conflict("REVIEW_NOT_ALLOWED","仅本人已收货订单可以生成茶评");
        var config=ai.text(aiProperties);if(config.available())try{JsonNode response=model.post().uri(config.baseUrl().replaceAll("/+$","")+"/chat/completions").header("Authorization","Bearer "+config.apiKey()).body(Map.of("model",config.model(),"max_tokens",250,"messages",List.of(Map.of("role","system","content","根据用户真实感受拟一段第一人称茶评，不添加用户未提及的具体产地、功效、鉴真结论或感受。只输出可编辑正文，160字内。"),Map.of("role","user","content",r.feeling())))).retrieve().body(JsonNode.class);String draft=response.path("choices").path(0).path("message").path("content").asText("").strip();if(!draft.isBlank())return Map.of("source","REAL_MODEL","draft",draft.substring(0,Math.min(500,draft.length())));}catch(Exception ignored){}
        return Map.of("source","RULE_FALLBACK","draft","这次收到的茶品，我的实际体验是："+r.feeling().strip()+"。以上是我的个人感受，供其他茶友参考。");}
    public record ReviewFeeling(@NotBlank @Size(max=300)String feeling){}
    @GetMapping("/{id}/review")
    List<Map<String,Object>> reviews(@PathVariable UUID id){var a=actors.require();return jdbc.sql("SELECT r.id,r.rating,r.content,r.created_at,p.content AS reply_content,p.source AS reply_source,p.updated_at AS replied_at FROM order_review r JOIN customer_order o ON o.id=r.order_id LEFT JOIN review_reply p ON p.review_id=r.id WHERE o.id=:id AND o.tenant_id=:t::uuid AND o.store_id=:store::uuid AND (o.customer_id=:actor::uuid OR :merchant)")
            .param("id",id).param("t",a.tenantId()).param("actor",a.actorId()).param("store",a.storeId()).param("merchant",a.hasRole("OWNER")||a.hasRole("STAFF")).query().listOfRows();}
}
