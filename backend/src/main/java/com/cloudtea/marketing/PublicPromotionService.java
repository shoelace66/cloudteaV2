package com.cloudtea.marketing;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.merchantworkflow.WorkflowConfiguration;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;
import static com.cloudtea.marketing.MarketingReleaseService.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class PublicPromotionService {
    private final WorkflowRepository db;private final WorkflowConfiguration config;private final MarketingReleaseService releases;
    private final MarketingMediaService media;private final DisplayTokenService tokens;
    private final io.micrometer.core.instrument.MeterRegistry metrics;
    public PublicPromotionService(WorkflowRepository db,WorkflowConfiguration config,MarketingReleaseService releases,MarketingMediaService media,DisplayTokenService tokens,io.micrometer.core.instrument.MeterRegistry metrics){
        this.db=db;this.config=config;this.releases=releases;this.media=media;this.tokens=tokens;this.metrics=metrics;
    }
    private static final String SELECT="SELECT r.*,st.name store_name,s.price_fen,b.on_hand-b.reserved available,pl.id placement_id,pl.slot,pl.ends_at placement_ends_at ";
    private static final String PLACEMENTS="""
        JOIN campaign_placement pl ON pl.tenant_id=r.tenant_id AND pl.store_id=r.store_id AND pl.campaign_id=r.campaign_id AND pl.release_id=r.id
          AND pl.enabled AND pl.starts_at<=now() AND pl.ends_at>now()
        """;
    public Map<String,Object> list(UUID store,String slot) {
        if(slot!=null&&!Set.of("HOME_HERO","HOME_NEW").contains(slot))throw invalid("推广位置无效");
        if(!config.publicEnabled())return Map.of("asOf",Instant.now().toString(),"storeId",store.toString(),"items",List.of());
        var query=db.jdbc.sql(SELECT+LIVE_JOIN+PLACEMENTS+" WHERE r.store_id=:store AND "+LIVE_VERSIONS+" AND b.on_hand-b.reserved>0"+
                (slot==null?"":" AND pl.slot=:slot")+" ORDER BY pl.priority DESC,pl.starts_at DESC,pl.id LIMIT 100").param("store",store);
        if(slot!=null)query=query.param("slot",slot);
        List<Map<String,Object>> items=new ArrayList<>();Map<String,Integer> count=new HashMap<>();Set<String> seenSkus=new HashSet<>();
        for(var row:query.query().listOfRows()) {
            String position=row.get("slot").toString();if(count.getOrDefault(position,0)>=(position.equals("HOME_HERO")?3:4))continue;
            String scopedSku=position+":"+row.get("sku_id");if(seenSkus.contains(scopedSku))continue;
            try{Map<String,Object> item=view(row,false);items.add(item);seenSkus.add(scopedSku);count.merge(position,1,Integer::sum);}catch(ApiException ex){
                if("MARKETING_SIGNING_UNAVAILABLE".equals(ex.code()))throw ex;
                metrics.counter("cloudtea.marketing.public.rejected","reason","ASSET_OR_MANIFEST_INVALID").increment();
                // Unavailable assets and invalid manifests never replace the core catalog/home fallback.
            }
        }
        return Map.of("asOf",Instant.now().toString(),"storeId",store.toString(),"items",items);
    }
    public Map<String,Object> resolve(UUID store,UUID campaign) {
        if(!config.publicEnabled())throw unavailable();
        return db.jdbc.sql(SELECT+LIVE_JOIN+PLACEMENTS+" WHERE r.store_id=:store AND r.campaign_id=:campaign AND "+LIVE_VERSIONS+
                " ORDER BY pl.priority DESC,pl.starts_at DESC,pl.id LIMIT 1").param("store",store).param("campaign",campaign).query().listOfRows().stream().findFirst().orElseThrow(PublicPromotionService::unavailable);
    }
    public Map<String,Object> detail(UUID store,UUID campaign){return view(resolve(store,campaign),true);}
    public Map<String,Object> context(JsonNode claims) {
        var row=resolve(UUID.fromString(claims.path("storeId").asText()),UUID.fromString(claims.path("campaignId").asText()));
        if(!row.get("tenant_id").toString().equals(claims.path("tenantId").asText())||!row.get("id").toString().equals(claims.path("releaseId").asText())||!row.get("sku_id").toString().equals(claims.path("skuId").asText()))throw unavailable();
        int placement=db.jdbc.sql("SELECT count(*) FROM campaign_placement WHERE id=:p::uuid AND release_id=:r AND tenant_id=:t AND store_id=:s AND enabled AND starts_at<=now() AND ends_at>now()")
                .param("p",claims.path("placementId").asText()).param("r",id(row,"id")).param("t",id(row,"tenant_id")).param("s",id(row,"store_id")).query(Integer.class).single();
        if(placement!=1||!releases.creative(row,"MINIPROGRAM").path("id").asText().equals(claims.path("creativeId").asText()))throw unavailable();return row;
    }
    private Map<String,Object> view(Map<String,Object> row,boolean detail) {
        var creative=releases.creative(row,"MINIPROGRAM");var content=creative.path("content");String slot=row.get("slot").toString();
        UUID imageId=UUID.fromString(creative.path("assetIds").path(slot.equals("HOME_HERO")?"BANNER":"CARD").asText());
        var a=scope(row);var file=media.image(a,imageId);
        if(!sha(file.bytes()).equals(creative.path("assetHashes").path(slot.equals("HOME_HERO")?"BANNER":"CARD").asText()))throw unavailable();
        UUID campaign=id(row,"campaign_id"),release=id(row,"id"),store=id(row,"store_id");
        var out=new LinkedHashMap<String,Object>();out.put("campaignId",campaign.toString());out.put("releaseId",release.toString());out.put("placementId",id(row,"placement_id").toString());
        out.put("slot",slot);out.put("title",content.path("title").asText());out.put("subtitle",content.path("subtitle").asText());out.put("imageUrl",assetUrl(store,campaign,release,imageId));
        out.put("skuId",id(row,"sku_id").toString());out.put("productId",id(row,"product_id").toString());out.put("priceFen",row.get("price_fen"));
        boolean stock=number(row,"available")>0;out.put("availability",stock?"AVAILABLE":"SOLD_OUT");out.put("purchaseEnabled",stock);
        out.put("detailPath","/pages/promotion/index?campaignId="+campaign+"&storeId="+store);
        out.put("displayToken",tokens.sign(Map.of("tenantId",a.tenantId(),"storeId",a.storeId(),"campaignId",campaign.toString(),"releaseId",release.toString(),
                "placementId",id(row,"placement_id").toString(),"creativeId",creative.path("id").asText(),"skuId",id(row,"sku_id").toString())));
        if(detail){out.put("body",content.path("body").asText());out.put("sellingPoints",content.path("sellingPoints"));out.put("storeName",row.get("store_name"));
            out.put("endsAt",instant(row.get("placement_ends_at")));out.put("cta",content.path("cta"));out.put("shareTitle",content.path("title").asText());out.put("shareImage",out.get("imageUrl"));}
        return out;
    }
    public MarketingMediaService.FileContent image(UUID store,UUID campaign,UUID release,UUID asset) {
        var row=resolve(store,campaign);if(!id(row,"id").equals(release))throw unavailable();
        // Public reads expose only the site's selected creative, never social-only or source images.
        String kind=null;var creative=releases.creative(row,"MINIPROGRAM");var fields=creative.path("assetIds").fields();
        while(fields.hasNext()){var value=fields.next();if(value.getValue().asText().equals(asset.toString()))kind=value.getKey();}
        if(kind==null)throw unavailable();var file=media.image(scope(row),asset);
        if(!sha(file.bytes()).equals(creative.path("assetHashes").path(kind).asText()))throw unavailable();return file;
    }
    private ActorPrincipal scope(Map<String,Object> row){return new ActorPrincipal("public",row.get("tenant_id").toString(),row.get("store_id").toString(),Set.of());}
    private String assetUrl(UUID store,UUID campaign,UUID release,UUID asset){return "/api/v1/public/promotions/"+campaign+"/releases/"+release+"/assets/"+asset+"?storeId="+store;}
    public static ApiException unavailable(){return missing("PROMOTION_NOT_AVAILABLE","推广已结束或内容已更新，请查看当前门店商品");}
}
