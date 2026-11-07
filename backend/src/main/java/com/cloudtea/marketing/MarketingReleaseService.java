package com.cloudtea.marketing;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class MarketingReleaseService {
    private final WorkflowRepository db;private final MarketingMediaService media;
    public MarketingReleaseService(WorkflowRepository db,MarketingMediaService media){this.db=db;this.media=media;}
    /** Current public source versions; inventory is evaluated separately so existing details can show SOLD_OUT. */
    public static final String LIVE_JOIN="""
        FROM campaign_release r
        JOIN campaign c ON c.tenant_id=r.tenant_id AND c.store_id=r.store_id AND c.id=r.campaign_id AND c.active_release_id=r.id AND c.status='ACTIVE'
        JOIN tenant t ON t.id=r.tenant_id AND t.status='ACTIVE'
        JOIN store st ON st.tenant_id=r.tenant_id AND st.id=r.store_id AND st.status='ACTIVE'
        JOIN product p ON p.tenant_id=r.tenant_id AND p.id=r.product_id AND p.status='PUBLISHED'
        JOIN sku s ON s.tenant_id=r.tenant_id AND s.product_id=p.id AND s.id=r.sku_id AND s.status='ACTIVE'
        JOIN stock_balance b ON b.tenant_id=r.tenant_id AND b.store_id=r.store_id AND b.sku_id=s.id
        JOIN document d ON d.id=r.document_id AND d.scope_id=r.knowledge_scope_id AND d.product_id=p.id
          AND d.visibility='CUSTOMER_PUBLIC' AND d.withdrawn_at IS NULL AND d.active_version_id=r.document_version_id
        JOIN knowledge_scope ks ON ks.id=d.scope_id AND ks.owner_tenant_id=r.tenant_id
        JOIN document_version v ON v.scope_id=d.scope_id AND v.document_id=d.id AND v.id=d.active_version_id AND v.status='PUBLISHED'
        """;
    public static final String LIVE_VERSIONS="""
        p.revision=(r.source_versions->>'productRevision')::bigint AND s.revision=(r.source_versions->>'skuRevision')::bigint
        AND d.revision=(r.source_versions->>'documentRevision')::bigint AND v.revision=(r.source_versions->>'versionRevision')::bigint
        """;
    public Map<String,Object> current(ActorPrincipal a,UUID release) {
        return db.jdbc.sql("SELECT r.*,c.revision campaign_revision,b.on_hand-b.reserved available,s.price_fen,st.name store_name "+LIVE_JOIN+
                " WHERE r.id=:id AND r.tenant_id=:t::uuid AND r.store_id=:s::uuid AND "+LIVE_VERSIONS)
                .param("id",release).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows().stream().findFirst()
                .orElseThrow(()->missing("RELEASE_NOT_AVAILABLE","发布版本已更新或来源已失效，请重新生成素材"));
    }
    public JsonNode creative(Map<String,Object> release,String channel) {
        JsonNode manifest=db.read(release.get("manifest"));
        if(!db.hash(manifest).equals(release.get("manifest_hash")))throw missing("PROMOTION_NOT_AVAILABLE","发布快照校验失败，请重新审核");
        for(var creative:manifest.path("creatives"))if(channel.equals(creative.path("channel").asText()))return creative;
        throw missing("CREATIVE_NOT_FOUND","本次审核未包含该渠道");
    }
    public MarketingMediaService.FileContent export(ActorPrincipal a,UUID release,String channel,String format) {
        if(!Set.of("WECHAT_MOMENTS","SOCIAL_GENERIC").contains(channel))throw invalid("请选择朋友圈或通用社媒渠道");
        if(!Set.of("txt","zip").contains(format))throw invalid("导出格式为txt或zip");
        var row=current(a,release);JsonNode creative=creative(row,channel);String text=copyText(creative.path("content"));
        byte[] content=text.getBytes(StandardCharsets.UTF_8);
        MarketingMediaService.FileContent result;
        if(format.equals("txt"))result=new MarketingMediaService.FileContent(content,"text/plain;charset=UTF-8",channel+"-"+release+".txt");
        else {
            try(var bytes=new ByteArrayOutputStream();var zip=new ZipOutputStream(bytes,StandardCharsets.UTF_8)) {
                long totalBytes=content.length;var fileHashes=new LinkedHashMap<String,String>();fileHashes.put("copy.txt",sha(content));
                entry(zip,"copy.txt",content);var it=creative.path("assetIds").fields();
                while(it.hasNext()){var image=it.next();var file=media.image(a,UUID.fromString(image.getValue().asText()));
                    if(!sha(file.bytes()).equals(creative.path("assetHashes").path(image.getKey()).asText()))throw conflict("ASSET_STALE","审核图片校验失败，请重新生成");
                    totalBytes+=file.bytes().length;if(totalBytes>30L*1024*1024)throw invalid("导出素材超过30MB，请调整图片后重新生成");
                    String filename=image.getKey().toLowerCase(Locale.ROOT)+".png";fileHashes.put(filename,sha(file.bytes()));entry(zip,filename,file.bytes());}
                var manifest=db.json.createObjectNode().put("schemaVersion","merchant-marketing-export.v1").put("releaseId",release.toString())
                        .put("productId",row.get("product_id").toString()).put("skuId",row.get("sku_id").toString()).put("channel",channel)
                        .put("creativeId",creative.path("id").asText()).put("creativeVersion",creative.path("version").asLong())
                        .put("publishedAt",instant(row.get("created_at"))).put("exportedAt",java.time.Instant.now().toString());
                manifest.set("product",db.read(row.get("manifest")).path("product"));manifest.set("files",db.json.valueToTree(fileHashes));
                entry(zip,"manifest.json",db.write(manifest).getBytes(StandardCharsets.UTF_8));
                entry(zip,"README.txt","商品及素材已在知茶智坊审核；下载不代表已在外部社交平台发布。发布前请确认当前商品信息与售价。".getBytes(StandardCharsets.UTF_8));
                zip.finish();if(bytes.size()>30L*1024*1024)throw invalid("导出素材超过30MB，请调整图片后重新生成");
                result=new MarketingMediaService.FileContent(bytes.toByteArray(),"application/zip",channel+"-"+release+".zip");
            }catch(IOException ex){throw new IllegalStateException("Cannot assemble marketing export",ex);}
        }
        // Recheck after file IO so a concurrent withdrawal or revision does not return a stale export.
        current(a,release);db.audit(a,"MARKETING_EXPORTED","campaign_release",release,Map.of("channel",channel,"format",format));return result;
    }
    public static String copyText(JsonNode content) {
        StringBuilder out=new StringBuilder(content.path("title").asText()).append("\n").append(content.path("subtitle").asText()).append("\n\n").append(content.path("body").asText());
        for(var point:content.path("sellingPoints"))out.append("\n• ").append(point.path("text").asText());
        if(!content.path("hashtags").isEmpty()){out.append("\n\n");for(var tag:content.path("hashtags"))out.append('#').append(tag.asText()).append(' ');}
        return out.append('\n').toString();
    }
    private void entry(ZipOutputStream zip,String name,byte[] bytes)throws IOException{zip.putNextEntry(new ZipEntry(name));zip.write(bytes);zip.closeEntry();}
}
