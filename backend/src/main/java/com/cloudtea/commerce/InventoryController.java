package com.cloudtea.commerce;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/merchant/inventory")
public class InventoryController {
    private final JdbcClient jdbc;private final ActorContext actors;private final BusinessCommandService commands;
    public InventoryController(JdbcClient jdbc,ActorContext actors,BusinessCommandService commands){this.jdbc=jdbc;this.actors=actors;this.commands=commands;}
    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> adjust(@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody Adjustment request){
        var a=actors.requireMerchant();
        var lines=request.lines().stream().sorted(Comparator.comparing(Line::skuId)).toList();
        if(lines.stream().map(Line::skuId).distinct().count()!=lines.size()||lines.stream().anyMatch(l->l.delta()==0))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_STOCK_LINES","规格不能重复，调整数量不能为零");
        return commands.execute(a,"INVENTORY_ADJUST","STORE",key,new Adjustment(lines,request.reason(),request.note()),()->{
            UUID adjustment=UUID.randomUUID();List<Map<String,Object>> balances=new ArrayList<>();
            for(var line:lines){
                var changed=jdbc.sql("UPDATE stock_balance SET on_hand=on_hand+:delta,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku AND revision=:revision AND on_hand+:delta>=reserved RETURNING on_hand,reserved,revision")
                        .param("delta",line.delta()).param("t",a.tenantId()).param("s",a.storeId()).param("sku",line.skuId()).param("revision",line.expectedRevision()).query().listOfRows();
                if(changed.size()!=1)throw new ApiException(HttpStatus.CONFLICT,"STOCK_CONFLICT","库存版本或可用数量已变化");
                var balance=changed.getFirst();
                jdbc.sql("INSERT INTO stock_ledger(tenant_id,store_id,sku_id,change_on_hand,change_reserved,reason,reference_type,reference_id,actor_id,balance_after) VALUES (:t::uuid,:s::uuid,:sku,:delta,0,:reason,'ADJUSTMENT',:id,:actor::uuid,:balance)")
                        .param("t",a.tenantId()).param("s",a.storeId()).param("sku",line.skuId()).param("delta",line.delta()).param("reason",request.reason()).param("id",adjustment).param("actor",a.actorId()).param("balance",balance.get("on_hand")).update();
                balances.add(Map.of("skuId",line.skuId().toString(),"onHand",balance.get("on_hand"),"reserved",balance.get("reserved"),"revision",balance.get("revision")));
            }
            return Map.of("adjustmentId",adjustment.toString(),"balances",balances,"reason",request.reason(),"note",request.note()==null?"":request.note());
        });
    }
    @GetMapping("/ledger")
    public List<Map<String,Object>> ledger(@RequestParam(required=false)UUID skuId,@RequestParam(defaultValue="31")@Min(1)@Max(31)int days){
        var a=actors.requireMerchant();
        return jdbc.sql("SELECT id::text,sku_id::text,change_on_hand,change_reserved,reason,reference_type,reference_id::text,actor_id::text,balance_after,created_at FROM stock_ledger WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND (:sku::uuid IS NULL OR sku_id=:sku::uuid) AND created_at>=now()-(:days*interval '1 day') ORDER BY created_at DESC,id LIMIT 200")
                .param("t",a.tenantId()).param("s",a.storeId()).param("sku",skuId).param("days",days).query().listOfRows();
    }
    @PostMapping("/stocktakes")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> stocktake(@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody Stocktake request){
        var a=actors.requireMerchant();
        var skus=request.skuIds().stream().sorted().toList();
        if(skus.stream().distinct().count()!=skus.size())throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_SKU","盘点规格不能重复");
        return commands.execute(a,"STOCKTAKE_CREATE","STORE",key,skus,()->{
            UUID id=UUID.randomUUID();List<Map<String,Object>> lines=new ArrayList<>();
            jdbc.sql("INSERT INTO inventory_stocktake(id,tenant_id,store_id,created_by) VALUES (:id,:t::uuid,:s::uuid,:actor::uuid)")
                    .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("actor",a.actorId()).update();
            for(var sku:skus){
                var row=jdbc.sql("SELECT on_hand,reserved,revision FROM stock_balance WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku FOR SHARE")
                        .param("t",a.tenantId()).param("s",a.storeId()).param("sku",sku).query().listOfRows();
                if(row.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"STOCK_NOT_FOUND","门店库存不存在");
                var balance=row.getFirst();
                jdbc.sql("INSERT INTO inventory_stocktake_line(stocktake_id,sku_id,snapshot_on_hand,snapshot_reserved,stock_revision) VALUES (:id,:sku,:hand,:reserved,:revision)")
                        .param("id",id).param("sku",sku).param("hand",balance.get("on_hand")).param("reserved",balance.get("reserved")).param("revision",balance.get("revision")).update();
                lines.add(Map.of("skuId",sku.toString(),"onHand",balance.get("on_hand"),"reserved",balance.get("reserved"),"stockRevision",balance.get("revision")));
            }
            return Map.of("stocktakeId",id.toString(),"revision",1,"status","DRAFT","lines",lines);
        });
    }
    @GetMapping("/stocktakes")
    public List<Map<String,Object>> stocktakes(){
        var a=actors.requireMerchant();
        var drafts=jdbc.sql("SELECT id::text AS \"stocktakeId\",revision,status,created_at FROM inventory_stocktake WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND status='DRAFT' ORDER BY created_at DESC LIMIT 50")
                .param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();
        for(var draft:drafts)draft.put("lines",jdbc.sql("SELECT l.sku_id::text AS \"skuId\",l.snapshot_on_hand AS \"onHand\",l.snapshot_reserved AS reserved,l.stock_revision AS \"stockRevision\",s.name FROM inventory_stocktake_line l JOIN sku s ON s.id=l.sku_id WHERE l.stocktake_id=:id::uuid ORDER BY l.sku_id")
                .param("id",draft.get("stocktakeId")).query().listOfRows());
        return drafts;
    }
    @PostMapping("/stocktakes/{id}/confirm")
    @Transactional
    public Map<String,Object> confirmStocktake(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody StocktakeConfirmation request){
        var a=actors.requireOwner();
        var counts=request.counts().stream().sorted(Comparator.comparing(Count::skuId)).toList();
        if(counts.stream().map(Count::skuId).distinct().count()!=counts.size())throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_SKU","盘点规格不能重复");
        return commands.execute(a,"STOCKTAKE_CONFIRM",id.toString(),key,new StocktakeConfirmation(request.expectedRevision(),counts),()->{
            var drafts=jdbc.sql("SELECT status,revision FROM inventory_stocktake WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid FOR UPDATE")
                    .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();
            if(drafts.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"STOCKTAKE_NOT_FOUND","盘点单不存在");
            var draft=drafts.getFirst();
            if(!"DRAFT".equals(draft.get("status"))||((Number)draft.get("revision")).longValue()!=request.expectedRevision())
                throw new ApiException(HttpStatus.CONFLICT,"REVISION_CONFLICT","盘点状态已变化");
            int size=jdbc.sql("SELECT count(*) FROM inventory_stocktake_line WHERE stocktake_id=:id").param("id",id).query(Integer.class).single();
            if(size!=counts.size())throw new ApiException(HttpStatus.BAD_REQUEST,"STOCKTAKE_SCOPE_MISMATCH","必须提交盘点单全部规格");
            for(var count:counts){
                var snapshots=jdbc.sql("SELECT snapshot_on_hand,stock_revision FROM inventory_stocktake_line WHERE stocktake_id=:id AND sku_id=:sku")
                        .param("id",id).param("sku",count.skuId()).query().listOfRows();
                if(snapshots.isEmpty()||((Number)snapshots.getFirst().get("stock_revision")).longValue()!=count.stockRevision())
                    throw new ApiException(HttpStatus.CONFLICT,"STOCKTAKE_SCOPE_MISMATCH","盘点基准不一致");
                int delta=count.onHand()-((Number)snapshots.getFirst().get("snapshot_on_hand")).intValue();
                int changed=jdbc.sql("UPDATE stock_balance SET on_hand=:hand,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku AND revision=:revision AND reserved<=:hand")
                        .param("hand",count.onHand()).param("t",a.tenantId()).param("s",a.storeId()).param("sku",count.skuId()).param("revision",count.stockRevision()).update();
                if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"STOCK_CONFLICT","盘点后库存已变化，请重新盘点");
                if(delta!=0)jdbc.sql("INSERT INTO stock_ledger(tenant_id,store_id,sku_id,change_on_hand,change_reserved,reason,reference_type,reference_id,actor_id,balance_after) VALUES (:t::uuid,:s::uuid,:sku,:delta,0,'STOCKTAKE','STOCKTAKE',:id,:actor::uuid,:hand)")
                        .param("t",a.tenantId()).param("s",a.storeId()).param("sku",count.skuId()).param("delta",delta).param("id",id).param("actor",a.actorId()).param("hand",count.onHand()).update();
                jdbc.sql("UPDATE inventory_stocktake_line SET counted_on_hand=:hand WHERE stocktake_id=:id AND sku_id=:sku").param("hand",count.onHand()).param("id",id).param("sku",count.skuId()).update();
            }
            jdbc.sql("UPDATE inventory_stocktake SET status='CONFIRMED',revision=revision+1,confirmed_at=now() WHERE id=:id").param("id",id).update();
            return Map.of("stocktakeId",id.toString(),"status","CONFIRMED","revision",request.expectedRevision()+1);
        });
    }
    public record Stocktake(@NotEmpty @Size(max=100)List<@NotNull UUID> skuIds){}
    public record Count(@NotNull UUID skuId,@Min(0)@Max(1000000)int onHand,@Positive long stockRevision){}
    public record StocktakeConfirmation(@Positive long expectedRevision,@NotEmpty @Size(max=100)List<@Valid Count> counts){}
    public record Line(@NotNull UUID skuId,@Min(-1000000)@Max(1000000)int delta,@Positive long expectedRevision){}
    public record Adjustment(@NotEmpty @Size(max=100)List<@Valid Line> lines,@NotBlank @Pattern(regexp="RECEIPT|DAMAGE|CORRECTION")String reason,@Size(max=500)String note){}
}
