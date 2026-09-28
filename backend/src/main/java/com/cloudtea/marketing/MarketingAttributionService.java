package com.cloudtea.marketing;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class MarketingAttributionService {
    public record Event(@NotNull UUID eventId,@NotNull UUID sessionId,@NotBlank @Pattern(regexp="IMPRESSION|CLICK")String type,@NotBlank @Size(max=3000)String displayToken){}
    public record Events(@NotNull @Size(min=1,max=20)List<@NotNull @Valid Event> events){}
    public record Touch(@NotBlank @Size(max=3000)String displayToken,@NotBlank @Pattern(regexp="VIEW_PRODUCT|BOOK_TASTING")String action){}
    private final WorkflowRepository db;private final DisplayTokenService tokens;private final PublicPromotionService promotions;
    public MarketingAttributionService(WorkflowRepository db,DisplayTokenService tokens,PublicPromotionService promotions){this.db=db;this.tokens=tokens;this.promotions=promotions;}
    public Map<String,Object> events(Events request) {
        int accepted=0,duplicates=0;List<Map<String,Object>> rejected=new ArrayList<>();
        for(Event event:request.events()) {
            try {
                JsonNode scope=tokens.verify(event.displayToken());promotions.context(scope);
                int inserted=db.jdbc.sql("""
                    INSERT INTO marketing_event(tenant_id,store_id,event_id,release_id,placement_id,creative_id,type,session_id)
                    VALUES(:t::uuid,:s::uuid,:event,:release::uuid,:placement::uuid,:creative::uuid,:type,:session)
                    ON CONFLICT(tenant_id,store_id,event_id) DO NOTHING
                    """).param("t",scope.path("tenantId").asText()).param("s",scope.path("storeId").asText()).param("event",event.eventId())
                        .param("release",scope.path("releaseId").asText()).param("placement",scope.path("placementId").asText()).param("creative",scope.path("creativeId").asText())
                        .param("type",event.type()).param("session",event.sessionId()).update();
                if(inserted==1)accepted++;else duplicates++;
            }catch(ApiException ex){rejected.add(Map.of("eventId",event.eventId().toString(),"code",ex.code()));}
        }
        return Map.of("accepted",accepted,"duplicates",duplicates,"rejected",rejected.size(),"rejections",rejected);
    }
    public CommandResult touch(ActorPrincipal a,String key,Touch request) {
        return db.command(a,"CREATE_MARKETING_TOUCH",CREATE_RESOURCE,key,request,201,()->{
            var scope=tokens.verify(request.displayToken());
            if(!a.tenantId().equals(scope.path("tenantId").asText())||!a.storeId().equals(scope.path("storeId").asText()))throw badTouch();
            promotions.context(scope);UUID id=UUID.randomUUID();
            var row=db.scoped("""
                INSERT INTO marketing_touch(id,tenant_id,store_id,customer_id,campaign_id,release_id,sku_id,action)
                VALUES(:id,:t::uuid,:s::uuid,:a::uuid,:campaign::uuid,:release::uuid,:sku::uuid,:action)
                RETURNING expires_at
                """,a).param("id",id).param("a",a.actorId()).param("campaign",scope.path("campaignId").asText()).param("release",scope.path("releaseId").asText())
                    .param("sku",scope.path("skuId").asText()).param("action",request.action()).query().singleRow();
            return Map.of("id",id.toString(),"expiresAt",instant(row.get("expires_at")),"skuId",scope.path("skuId").asText(),"source","DIRECT_PROMOTION");
        });
    }
    public void validate(ActorPrincipal a,UUID touch,String type,Collection<String> skus) {
        if(touch==null)return;
        var rows=db.scoped("SELECT sku_id,action FROM marketing_touch WHERE id=:id AND "+SCOPE+" AND customer_id=:a::uuid AND expires_at>now()",a)
                .param("id",touch).param("a",a.actorId()).query().listOfRows();
        if(rows.isEmpty())throw badTouch();var row=rows.getFirst();
        if(type.equals("ORDER")&&(!"VIEW_PRODUCT".equals(row.get("action"))||!skus.contains(row.get("sku_id").toString())))throw badTouch();
        if(type.equals("BOOKING")&&!"BOOK_TASTING".equals(row.get("action")))throw badTouch();
    }
    /** Invoked inside the order/booking transaction, after all business writes succeed. */
    public void conversion(ActorPrincipal a,UUID touch,String type,UUID business) {
        if(touch==null)return;
        db.scoped("INSERT INTO marketing_conversion(tenant_id,store_id,touch_id,business_type,business_id) VALUES(:t::uuid,:s::uuid,:touch,:type,:business) ON CONFLICT(tenant_id,business_type,business_id) DO NOTHING",a)
                .param("touch",touch).param("type",type).param("business",business).update();
    }
    private ApiException badTouch(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_MARKETING_TOUCH","推广来源已过期或与当前门店、商品不匹配，请移除来源后重新提交");}
}
