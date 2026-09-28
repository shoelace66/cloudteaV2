package com.cloudtea.marketing;

import com.cloudtea.catalog.CatalogImportService;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.merchantworkflow.WorkflowDtos.Channel;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.List;

import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class MarketingMediaService {
    public record PreparedAsset(UUID id,String kind,String key,String hash,int width,int height,int bytes,
                                UUID source,Map<String,Object> spec,String renderHash,boolean existing) {}
    public record FileContent(byte[] bytes,String mediaType,String name) {}
    private final WorkflowRepository db;
    private final AssetStorage storage;
    private final PosterRenderer renderer;
    private final CatalogImportService imports;
    public MarketingMediaService(WorkflowRepository db,AssetStorage storage,PosterRenderer renderer,CatalogImportService imports) {
        this.db=db;this.storage=storage;this.renderer=renderer;this.imports=imports;
    }
    public WorkflowRepository.CommandResult uploadImage(ActorPrincipal a,String key,MultipartFile file) throws IOException {
        if(file.isEmpty()||file.getSize()>10L*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"FILE_TOO_LARGE","商品图片须为1字节至10MB");
        byte[] bytes=file.getBytes();BufferedImage decoded=decode(bytes,true);BufferedImage image=normalize(decoded);
        var output=new ByteArrayOutputStream();ImageIO.write(image,"png",output);byte[] normalized=output.toByteArray();
        String storageKey=storage.store(a.tenantId(),a.storeId(),"images",".png",normalized);
        var asset=new PreparedAsset(UUID.randomUUID(),"PRODUCT_IMAGE",storageKey,sha(normalized),image.getWidth(),image.getHeight(),normalized.length,null,Map.of(),null,false);
        boolean keep=false;
        try {
            var result=db.command(a,"UPLOAD_IMAGE",CREATE_RESOURCE,key,Map.of("sha256",sha(bytes),"kind","PRODUCT_IMAGE"),201,()->{
                persist(a,asset);db.audit(a,"MARKETING_IMAGE_UPLOADED","marketing_asset",asset.id(),Map.of("sha256",asset.hash()));return view(asset);
            });keep=!result.replay();return result;
        }finally{if(!keep)discard(asset);}
    }
    public WorkflowRepository.CommandResult uploadSource(ActorPrincipal a,String key,MultipartFile file) throws IOException {
        if(file.isEmpty()||file.getSize()>20L*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"FILE_TOO_LARGE","来源文件须为1字节至20MB");
        byte[] bytes=file.getBytes();String mime=imports.detect(bytes,file.getOriginalFilename()),hash=sha(bytes),name=imports.safeName(file.getOriginalFilename());
        String storageKey=storage.store(a.tenantId(),a.storeId(),"sources",imports.extension(mime),bytes);boolean[] keep={false};
        try {
            return db.command(a,"UPLOAD_SOURCE",CREATE_RESOURCE,key,Map.of("sha256",hash,"name",name,"mediaType",mime),201,()->{
                db.jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))").param("key",a.tenantId()+":"+a.storeId()+":source:"+hash).query().singleRow();
                var existing=db.scoped("SELECT id FROM source_file WHERE "+SCOPE+" AND sha256=:hash AND purpose='WORKFLOW_SOURCE'",a).param("hash",hash).query(UUID.class).optional();
                UUID id=existing.orElseGet(UUID::randomUUID);
                if(existing.isEmpty()) {
                    db.scoped("INSERT INTO source_file(id,tenant_id,store_id,uploader_id,original_name,media_type,byte_size,sha256,storage_key,scan_status,purpose) VALUES(:id,:t::uuid,:s::uuid,:a::uuid,:name,:mime,:size,:hash,:key,'STRUCTURE_VALIDATED','WORKFLOW_SOURCE')",a)
                            .param("id",id).param("a",a.actorId()).param("name",name).param("mime",mime).param("size",bytes.length).param("hash",hash).param("key",storageKey).update();keep[0]=true;
                }
                return Map.of("id",id.toString(),"name",name,"mediaType",mime,"byteSize",bytes.length,"sha256",hash);
            });
        }catch(RuntimeException ex){keep[0]=false;throw ex;}
        finally{if(!keep[0])storage.discard(storageKey);}
    }
    public FileContent source(ActorPrincipal a,UUID id) {
        var row=db.scoped("SELECT storage_key,media_type,original_name,sha256 FROM source_file WHERE id=:id AND "+SCOPE+" AND purpose='WORKFLOW_SOURCE' AND scan_status<>'REJECTED'",a)
                .param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("ASSET_NOT_FOUND","来源文件不存在"));
        return new FileContent(readVerified(row),row.get("media_type").toString(),row.get("original_name").toString());
    }
    public Map<String,Object> sourceMetadata(ActorPrincipal a,UUID id) {
        return db.scoped("SELECT id::text,original_name AS name,media_type AS \"mediaType\",byte_size AS \"byteSize\",sha256 FROM source_file WHERE id=:id AND "+SCOPE+" AND purpose='WORKFLOW_SOURCE'",a)
                .param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("ASSET_NOT_FOUND","来源文件不存在"));
    }
    public Map<String,Object> asset(ActorPrincipal a,UUID id) {
        return db.scoped("SELECT * FROM marketing_asset WHERE id=:id AND "+SCOPE+" AND state='READY'",a)
                .param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("ASSET_NOT_FOUND","图片不存在或不可用"));
    }
    public FileContent image(ActorPrincipal a,UUID id) {
        var row=asset(a,id);return new FileContent(readVerified(row),row.get("media_type").toString(),id+".png");
    }
    public Map<String,Object> extractSources(ActorPrincipal a,JsonNode draft) {
        StringBuilder text=new StringBuilder(draft.path("sourceText").asText(""));List<String> warnings=new ArrayList<>();List<Map<String,Object>> sources=new ArrayList<>();
        for(JsonNode file:draft.path("sourceFileIds")) {
            UUID id=UUID.fromString(file.asText());FileContent source=source(a,id);
            try{String extracted=imports.parse(source.bytes(),source.mediaType(),warnings);
                if(text.length()+extracted.length()>20000)throw invalid("合并资料超过20000字，请减少文件或拆分上新流程");
                text.append('\n').append(extracted);sources.add(Map.of("sourceFileId",id.toString(),"name",source.name(),"locator","text:match","fields",imports.extract(extracted)));
            }catch(ApiException ex){throw ex;}
            catch(Exception ex){warnings.add("资料“"+source.name()+"”无法解析，请人工补录");}
        }
        return Map.of("text",text.toString().strip(),"fields",imports.extract(text.toString()),"sources",sources,"warnings",warnings,"requiresConfirmation",true);
    }
    public Map<String,PreparedAsset> render(ActorPrincipal a,Channel channel,JsonNode copy,UUID sourceId,Map<String,Object> facts) {
        var source=asset(a,sourceId);BufferedImage image=decode(readVerified(source),false);
        String price=new BigDecimal(facts.get("priceFen").toString()).movePointLeft(2).setScale(2).toPlainString();
        Map<String,PreparedAsset> output=new LinkedHashMap<>();
        try {
            for(String kind:channel==Channel.MINIPROGRAM?List.of("BANNER","CARD"):List.of("POSTER")) {
                Map<String,Object> spec=Map.of("template","tea-launch-v1","kind",kind,"sourceHash",source.get("sha256"),"fontHash",renderer.fontFingerprint(),"copy",copy,"productName",facts.get("productName"),"price",price);
                String renderHash=db.hash(spec);
                var existing=db.scoped("SELECT * FROM marketing_asset WHERE "+SCOPE+" AND render_hash=:hash AND state='READY' ORDER BY created_at LIMIT 1",a).param("hash",renderHash).query().listOfRows();
                if(!existing.isEmpty()) {
                    var row=existing.getFirst();readVerified(row);
                    output.put(kind,new PreparedAsset(id(row,"id"),kind,row.get("storage_key").toString(),row.get("sha256").toString(),((Number)row.get("width")).intValue(),((Number)row.get("height")).intValue(),((Number)row.get("byte_size")).intValue(),sourceId,spec,renderHash,true));continue;
                }
                var rendered=renderer.render(kind,image,copy,facts.get("productName").toString(),price);
                String path=storage.store(a.tenantId(),a.storeId(),"renders",".png",rendered.bytes());
                output.put(kind,new PreparedAsset(UUID.randomUUID(),kind,path,sha(rendered.bytes()),rendered.width(),rendered.height(),rendered.bytes().length,sourceId,spec,renderHash,false));
            }return output;
        }catch(IOException ex){output.values().forEach(this::discard);throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASSET_STORAGE_UNAVAILABLE","图片文件暂不可写入");}
        catch(RuntimeException ex){output.values().forEach(this::discard);throw ex;}
    }
    public void persist(ActorPrincipal a,PreparedAsset value) {
        if(value.existing())return;
        db.scoped("""
            INSERT INTO marketing_asset(id,tenant_id,store_id,created_by,kind,storage_key,sha256,media_type,width,height,byte_size,state,source_asset_id,render_spec,render_hash)
            VALUES(:id,:t::uuid,:s::uuid,:a::uuid,:kind,:key,:hash,'image/png',:w,:h,:size,'READY',:source,CAST(:spec AS jsonb),:render)
            """,a).param("id",value.id()).param("a",a.actorId()).param("kind",value.kind()).param("key",value.key()).param("hash",value.hash())
                .param("w",value.width()).param("h",value.height()).param("size",value.bytes()).param("source",value.source()).param("spec",db.write(value.spec())).param("render",value.renderHash()).update();
    }
    public Map<String,Object> view(PreparedAsset a){return Map.of("id",a.id().toString(),"kind",a.kind(),"state","READY","width",a.width(),"height",a.height(),"byteSize",a.bytes(),"sha256",a.hash());}
    public void discard(PreparedAsset asset){if(!asset.existing())try{storage.discard(asset.key());}catch(IOException ignored){/* Unreferenced files are safe to reclaim during maintenance. */}}
    private byte[] readVerified(Map<String,Object> row) {
        try{byte[] bytes=storage.read(row.get("storage_key").toString());if(!sha(bytes).equals(row.get("sha256")))throw new IOException("Asset checksum mismatch");return bytes;}
        catch(IOException ex){throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASSET_STORAGE_UNAVAILABLE","素材文件缺失或校验失败，请重新上传");}
    }
    private BufferedImage decode(byte[] bytes,boolean userInput) {
        try(ImageInputStream input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw new IOException("Unsupported image");var reader=readers.next();
            try {reader.setInput(input,true,true);String format=reader.getFormatName();if(!Set.of("png","jpeg","jpg").contains(format.toLowerCase(Locale.ROOT)))throw new IOException("Unsupported image");
                int width=reader.getWidth(0),height=reader.getHeight(0);if(width<1||height<1||(long)width*height>20000000L)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"IMAGE_TOO_LARGE","图片解码像素不能超过2000万");
                return reader.read(0);
            }finally{reader.dispose();}
        }catch(ApiException ex){throw ex;}
        catch(IOException|RuntimeException ex){throw new ApiException(userInput?HttpStatus.UNSUPPORTED_MEDIA_TYPE:HttpStatus.SERVICE_UNAVAILABLE,"INVALID_IMAGE","图片无法读取，请使用完整的JPEG或PNG");}
    }
    private BufferedImage normalize(BufferedImage source) {
        double scale=Math.min(1,2048.0/Math.max(source.getWidth(),source.getHeight()));int w=Math.max(1,(int)(source.getWidth()*scale)),h=Math.max(1,(int)(source.getHeight()*scale));
        BufferedImage result=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);Graphics2D g=result.createGraphics();
        try{g.setColor(Color.WHITE);g.fillRect(0,0,w,h);g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);g.drawImage(source,0,0,w,h,null);}finally{g.dispose();}return result;
    }
}
