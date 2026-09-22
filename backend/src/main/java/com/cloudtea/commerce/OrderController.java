package com.cloudtea.commerce;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.integration.wechat.WechatPaymentGateway;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final JdbcClient jdbc; private final ActorContext actors; private final ObjectMapper json; private final WechatPaymentGateway wechatPayment;
    public OrderController(JdbcClient jdbc,ActorContext actors,ObjectMapper json,WechatPaymentGateway wechatPayment){this.jdbc=jdbc;this.actors=actors;this.json=json;this.wechatPayment=wechatPayment;}

    @PostMapping("/quote")
    @Transactional
    Map<String,Object> quote(@Valid @RequestBody QuoteRequest request){
        ActorPrincipal actor=actors.requireCustomer();
        if (request.items().stream().map(QuoteItem::skuId).distinct().count() != request.items().size())
            throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_SKU","同一规格请合并数量后再报价");
        List<Map<String,Object>> items=new ArrayList<>(); long total=0;
        for(QuoteItem wanted:request.items()){
            var row=jdbc.sql("""
                SELECT s.id::text sku_id,s.product_id::text product_id,s.name,s.price_fen,s.revision,
                       (b.on_hand-b.reserved) available
                FROM sku s JOIN product p ON p.tenant_id=s.tenant_id AND p.id=s.product_id
                JOIN stock_balance b ON b.tenant_id=s.tenant_id AND b.sku_id=s.id
                WHERE s.id=:sku::uuid AND s.tenant_id=:tenant::uuid AND b.store_id=:store::uuid
                  AND s.status='ACTIVE' AND p.status='PUBLISHED'
                """).param("sku",wanted.skuId()).param("tenant",actor.tenantId()).param("store",actor.storeId()).query().listOfRows().stream().findFirst()
                .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"SKU_NOT_FOUND","商品规格不存在或不可购买"));
            if(((Number)row.get("available")).intValue()<wanted.quantity())throw new ApiException(HttpStatus.CONFLICT,"OUT_OF_STOCK","商品库存不足");
            long price=((Number)row.get("price_fen")).longValue(), line=price*wanted.quantity();total=Math.addExact(total,line);
            items.add(Map.of("skuId",row.get("sku_id"),"productId",row.get("product_id"),"name",row.get("name"),"unitPriceFen",price,"quantity",wanted.quantity(),"totalFen",line,"priceRevision",row.get("revision")));
        }
        UUID quote=UUID.randomUUID();Instant expires=Instant.now().plusSeconds(600);
        jdbc.sql("INSERT INTO order_quote(id,tenant_id,store_id,customer_id,items,total_fen,price_revisions,expires_at) VALUES (:id,:t::uuid,:s::uuid,:c::uuid,CAST(:items AS jsonb),:total,CAST(:revisions AS jsonb),:expires)")
                .param("id",quote).param("t",actor.tenantId()).param("s",actor.storeId()).param("c",actor.actorId())
                .param("items",write(items)).param("total",total).param("revisions",write(items.stream().map(i->Map.of("skuId",i.get("skuId"),"revision",i.get("priceRevision"))).toList())).param("expires",java.sql.Timestamp.from(expires)).update();
        return Map.of("quoteId",quote.toString(),"items",items,"totalFen",total,"currency","CNY","expiresAt",expires);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String,Object> create(@RequestHeader("Idempotency-Key") @NotBlank @Size(max=80)String key,@Valid @RequestBody CreateOrder request){
        ActorPrincipal actor=actors.requireCustomer();String hash=sha256(request.quoteId()+":"+request.paymentMode());
        if(request.paymentMode().equals("WECHAT")&&!wechatPayment.configured())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WECHAT_PAY_NOT_CONFIGURED","当前环境未配置微信支付，请选择门店收银");
        jdbc.sql("SELECT 1 AS locked FROM (SELECT pg_advisory_xact_lock(hashtext(:key))) lock").param("key",actor.tenantId()+actor.actorId()+"order"+key).query(Integer.class).single();
        var replay=jdbc.sql("SELECT id::text,order_no,payment_status,request_hash FROM customer_order WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND idempotency_key=:key")
                .param("t",actor.tenantId()).param("c",actor.actorId()).param("key",key).query().listOfRows().stream().findFirst();
        if(replay.isPresent()){
            if(!hash.equals(replay.get().get("request_hash")))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","相同幂等键对应了不同订单");
            return replay.get();
        }
        UUID quoteId=parse(request.quoteId(),"quoteId");
        var quote=jdbc.sql("SELECT items::text,total_fen FROM order_quote WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND expires_at>now() FOR UPDATE")
                .param("id",quoteId).param("t",actor.tenantId()).param("s",actor.storeId()).param("c",actor.actorId()).query().listOfRows().stream().findFirst()
                .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"QUOTE_EXPIRED","报价已过期，请重新确认价格和库存"));
        JsonNode items=read((String)quote.get("items"));UUID order=UUID.randomUUID();String orderNo="CT"+System.currentTimeMillis()+Integer.toHexString(order.hashCode()).replace("-","").substring(0,Math.min(4,Integer.toHexString(order.hashCode()).replace("-","").length())).toUpperCase();
        if (jdbc.sql("SELECT count(*) FROM customer_order WHERE quote_id=:q").param("q",quoteId).query(Integer.class).single()>0)
            throw new ApiException(HttpStatus.CONFLICT,"QUOTE_ALREADY_USED","该报价已确认，请查看原订单");
        for (JsonNode item : items) {
            var current = jdbc.sql("SELECT s.price_fen,s.revision,s.status,p.status product_status FROM sku s JOIN product p ON p.id=s.product_id AND p.tenant_id=s.tenant_id WHERE s.id=:id::uuid AND s.tenant_id=:t::uuid FOR SHARE OF s,p")
                    .param("id",item.get("skuId").asText()).param("t",actor.tenantId()).query().listOfRows();
            if (current.isEmpty() || !"ACTIVE".equals(current.getFirst().get("status")) || !"PUBLISHED".equals(current.getFirst().get("product_status"))
                    || ((Number)current.getFirst().get("price_fen")).longValue()!=item.get("unitPriceFen").asLong()
                    || ((Number)current.getFirst().get("revision")).longValue()!=item.get("priceRevision").asLong())
                throw new ApiException(HttpStatus.CONFLICT,"QUOTE_CHANGED","商品价格或状态已变化，请重新报价并确认");
        }
        jdbc.sql("""
            INSERT INTO customer_order(id,tenant_id,store_id,customer_id,quote_id,order_no,payment_status,fulfillment_status,total_fen,payment_mode,idempotency_key,request_hash)
            VALUES (:id,:t::uuid,:s::uuid,:c::uuid,:q,:no,'PENDING','PENDING',:total,:mode,:key,:hash)
            """).param("id",order).param("t",actor.tenantId()).param("s",actor.storeId()).param("c",actor.actorId()).param("q",quoteId)
                .param("no",orderNo).param("total",quote.get("total_fen")).param("mode",request.paymentMode()).param("key",key).param("hash",hash).update();
        for(JsonNode item:items){
            UUID sku=parse(item.get("skuId").asText(),"skuId");int quantity=item.get("quantity").asInt();
            int changed=jdbc.sql("UPDATE stock_balance SET reserved=reserved+:qty,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku AND on_hand-reserved>=:qty")
                    .param("qty",quantity).param("t",actor.tenantId()).param("s",actor.storeId()).param("sku",sku).update();
            if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"OUT_OF_STOCK","库存已变化，请重新下单");
            UUID line=UUID.randomUUID();
            jdbc.sql("INSERT INTO order_item(id,tenant_id,order_id,sku_id,product_id,name_snapshot,unit_price_fen,quantity,total_fen) VALUES (:id,:t::uuid,:o,:sku,:p::uuid,:name,:unit,:qty,:total)")
                    .param("id",line).param("t",actor.tenantId()).param("o",order).param("sku",sku).param("p",item.get("productId").asText())
                    .param("name",item.get("name").asText()).param("unit",item.get("unitPriceFen").asLong()).param("qty",quantity).param("total",item.get("totalFen").asLong()).update();
            jdbc.sql("INSERT INTO stock_reservation(id,tenant_id,store_id,sku_id,owner_type,owner_id,quantity,status,expires_at) VALUES (:id,:t::uuid,:s::uuid,:sku,'ORDER',:o,:qty,'ACTIVE',now()+interval '30 minutes')")
                    .param("id",UUID.randomUUID()).param("t",actor.tenantId()).param("s",actor.storeId()).param("sku",sku).param("o",order).param("qty",quantity).update();
        }
        event(actor,"ORDER_CREATED",order,request.paymentMode().equals("DEMO"));return Map.of("id",order.toString(),"orderNo",orderNo,"paymentStatus","PENDING","paymentMode",request.paymentMode(),"testPayment",request.paymentMode().equals("DEMO"));
    }

    @GetMapping
    List<Map<String,Object>> mine(){ActorPrincipal a=actors.requireCustomer();return orders("WHERE o.tenant_id=:t::uuid AND o.customer_id=:actor::uuid",a);}

    @PostMapping("/{id}/cancel")
    @Transactional
    Map<String,Object> cancel(@PathVariable UUID id){
        ActorPrincipal a=actors.requireCustomer();int changed=jdbc.sql("UPDATE customer_order SET payment_status='CLOSED',fulfillment_status='CANCELLED',revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:t::uuid AND customer_id=:c::uuid AND payment_status='PENDING'")
                .param("id",id).param("t",a.tenantId()).param("c",a.actorId()).update();if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"ORDER_NOT_CANCELLABLE","订单不存在或当前状态不能取消");release(a,id);return Map.of("id",id.toString(),"paymentStatus","CLOSED");
    }

    @GetMapping("/merchant")
    List<Map<String,Object>> merchant(){ActorPrincipal a=actors.requireMerchant();return orders("WHERE o.tenant_id=:t::uuid AND o.store_id=:store::uuid",a);}

    @PostMapping("/{id}/confirm-external-payment")
    @Transactional
    Map<String,Object> confirm(@PathVariable UUID id,@Valid @RequestBody ExternalPayment request){
        ActorPrincipal a=actors.requireMerchant();var row=jdbc.sql("UPDATE customer_order SET payment_status='EXTERNAL_CONFIRMED',external_trade_ref=:ref,revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND payment_status='PENDING' AND payment_mode IN ('EXTERNAL_CASHIER','DEMO') RETURNING total_fen,payment_mode")
                .param("ref",request.reference()).param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"PAYMENT_STATE_CONFLICT","仅可登记待付款的外部收银订单"));
        jdbc.sql("INSERT INTO payment_record(id,tenant_id,order_id,channel,channel_transaction_id,amount_fen,status,verified_by,verified_at,raw_reference) VALUES (:pid,:t::uuid,:o,:channel,:ref,:amount,'CONFIRMED',:actor::uuid,now(),CAST(:raw AS jsonb))")
                .param("pid",UUID.randomUUID()).param("t",a.tenantId()).param("o",id).param("channel",row.get("payment_mode")).param("ref",request.reference()).param("amount",row.get("total_fen")).param("actor",a.actorId()).param("raw","{\"manual\":true}").update();
        event(a,"ORDER_PAID",id,Objects.equals(row.get("payment_mode"),"DEMO"));return Map.of("id",id.toString(),"paymentStatus","EXTERNAL_CONFIRMED","notice","外部收款人工登记，不代表微信支付已接通");
    }

    @PostMapping("/{id}/fulfill")
    @Transactional
    Map<String,Object> fulfill(@PathVariable UUID id){
        ActorPrincipal a=actors.requireMerchant();var order=jdbc.sql("SELECT customer_id::text,total_fen,payment_mode FROM customer_order WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND payment_status IN ('EXTERNAL_CONFIRMED','PAID') AND fulfillment_status IN ('PENDING','READY') FOR UPDATE")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"ORDER_NOT_FULFILLABLE","订单未确认收款或已完成"));
        var lines=jdbc.sql("SELECT i.id::text,i.sku_id::text,i.product_id::text,i.name_snapshot,i.quantity,s.net_content_grams FROM order_item i JOIN sku s ON s.id=i.sku_id AND s.tenant_id=i.tenant_id WHERE i.order_id=:id AND i.tenant_id=:t::uuid")
                .param("id",id).param("t",a.tenantId()).query().listOfRows();
        for(var line:lines){int qty=((Number)line.get("quantity")).intValue();jdbc.sql("UPDATE stock_balance SET on_hand=on_hand-:q,reserved=reserved-:q,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku::uuid AND reserved>=:q")
                    .param("q",qty).param("t",a.tenantId()).param("s",a.storeId()).param("sku",line.get("sku_id")).update();
            jdbc.sql("INSERT INTO owned_tea(id,tenant_id,store_id,customer_id,product_id,sku_id,order_item_id,display_name,remaining_grams,status) VALUES (:id,:t::uuid,:s::uuid,:c::uuid,:p::uuid,:sku::uuid,:line::uuid,:name,:grams,'ACTIVE')")
                    .param("id",UUID.randomUUID()).param("t",a.tenantId()).param("s",a.storeId()).param("c",order.get("customer_id")).param("p",line.get("product_id")).param("sku",line.get("sku_id")).param("line",line.get("id")).param("name",line.get("name_snapshot")).param("grams",((Number)line.get("net_content_grams")).doubleValue()*qty).update();}
        jdbc.sql("UPDATE stock_reservation SET status='CONSUMED',revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND owner_type='ORDER' AND owner_id=:id AND status='ACTIVE'").param("t",a.tenantId()).param("id",id).update();
        jdbc.sql("UPDATE customer_order SET fulfillment_status='FULFILLED',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();UUID event=event(a,"ORDER_FULFILLED",id,Objects.equals(order.get("payment_mode"),"DEMO"));
        if(!Objects.equals(order.get("payment_mode"),"DEMO"))awardPoints(a,(String)order.get("customer_id"),((Number)order.get("total_fen")).longValue()/100,event);
        return Map.of("id",id.toString(),"fulfillmentStatus","FULFILLED");
    }

    private List<Map<String,Object>> orders(String where,ActorPrincipal a){var result=jdbc.sql("SELECT o.id::text,o.order_no,o.payment_status,o.fulfillment_status,o.total_fen,o.currency,o.payment_mode,o.external_trade_ref,o.created_at,coalesce(json_agg(json_build_object('name',i.name_snapshot,'quantity',i.quantity,'unitPriceFen',i.unit_price_fen)) FILTER(WHERE i.id IS NOT NULL),'[]')::text items FROM customer_order o LEFT JOIN order_item i ON i.order_id=o.id AND i.tenant_id=o.tenant_id "+where+" GROUP BY o.id ORDER BY o.created_at DESC LIMIT 100").param("t",a.tenantId()).param("actor",a.actorId()).param("store",a.storeId()).query().listOfRows();result.forEach(r->r.put("items",read((String)r.get("items"))));return result;}
    private void release(ActorPrincipal a,UUID order){var rows=jdbc.sql("SELECT sku_id::text,quantity FROM stock_reservation WHERE tenant_id=:t::uuid AND owner_type='ORDER' AND owner_id=:o AND status='ACTIVE' FOR UPDATE").param("t",a.tenantId()).param("o",order).query().listOfRows();for(var r:rows)jdbc.sql("UPDATE stock_balance SET reserved=reserved-:q,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku::uuid AND reserved>=:q").param("q",r.get("quantity")).param("t",a.tenantId()).param("s",a.storeId()).param("sku",r.get("sku_id")).update();jdbc.sql("UPDATE stock_reservation SET status='RELEASED',revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND owner_id=:o AND status='ACTIVE'").param("t",a.tenantId()).param("o",order).update();}
    private UUID event(ActorPrincipal a,String type,UUID id,boolean test){UUID event=UUID.randomUUID();jdbc.sql("INSERT INTO business_event(id,tenant_id,store_id,actor_id,event_type,resource_type,resource_id,is_test) VALUES (:event,:t::uuid,:s::uuid,:a::uuid,:type,'order',:id,:test)").param("event",event).param("t",a.tenantId()).param("s",a.storeId()).param("a",a.actorId()).param("type",type).param("id",id).param("test",test).update();return event;}
    private void awardPoints(ActorPrincipal a,String customer,long points,UUID event){if(points<=0)return;jdbc.sql("INSERT INTO membership(id,tenant_id,customer_id,level,status) VALUES (:id,:t::uuid,:c::uuid,'TEA_FRIEND','ACTIVE') ON CONFLICT(tenant_id,customer_id) DO NOTHING").param("id",UUID.randomUUID()).param("t",a.tenantId()).param("c",customer).update();var balance=jdbc.sql("UPDATE membership SET points_balance=points_balance+:points,revision=revision+1 WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND status='ACTIVE' RETURNING points_balance").param("points",points).param("t",a.tenantId()).param("c",customer).query(Long.class).single();jdbc.sql("INSERT INTO points_ledger(tenant_id,customer_id,points,reason,business_event_id,balance_after) VALUES (:t::uuid,:c::uuid,:points,'ORDER_FULFILLED',:event,:balance) ON CONFLICT(tenant_id,business_event_id,reason) DO NOTHING").param("t",a.tenantId()).param("c",customer).param("points",points).param("event",event).param("balance",balance).update();}
    private UUID parse(String v,String f){try{return UUID.fromString(v);}catch(Exception e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDENTIFIER",f+" 必须是 UUID");}}
    private String write(Object v){try{return json.writeValueAsString(v);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private JsonNode read(String v){try{return json.readTree(v);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private String sha256(String v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    public record QuoteRequest(@NotEmpty @Size(max=20)List<@Valid QuoteItem> items){}
    public record QuoteItem(@NotBlank @Pattern(regexp="[0-9a-fA-F-]{36}")String skuId,@Min(1)@Max(99)int quantity){}
    public record CreateOrder(@NotBlank @Pattern(regexp="[0-9a-fA-F-]{36}")String quoteId,@NotBlank @Pattern(regexp="WECHAT|EXTERNAL_CASHIER|DEMO")String paymentMode){}
    public record ExternalPayment(@NotBlank @Size(max=100)String reference){}
}
