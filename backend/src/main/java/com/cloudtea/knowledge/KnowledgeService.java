package com.cloudtea.knowledge;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.cloudtea.shared.safety.ContentSafetyService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class KnowledgeService {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ContentSafetyService safety;
    public KnowledgeService(JdbcClient jdbc,ObjectMapper json,ContentSafetyService safety){this.jdbc=jdbc;this.json=json;this.safety=safety;}

    public List<Map<String,Object>> documents(ActorPrincipal actor){
        if(actor.hasRole("ADMIN"))return jdbc.sql("""
            SELECT d.id::text,d.title,d.visibility,d.product_id::text,d.active_version_id::text,d.withdrawn_at,d.revision,
                   v.id::text version_id,v.version_no,v.status,v.chunk_count,v.reviewed_at,v.created_at,v.source_text,v.reviewed_facts::text
            FROM document d JOIN knowledge_scope s ON s.id=d.scope_id AND s.kind='PUBLIC'
            LEFT JOIN LATERAL(SELECT * FROM document_version x WHERE x.document_id=d.id ORDER BY version_no DESC LIMIT 1)v ON true
            ORDER BY d.created_at DESC
            """).query().listOfRows();
        return jdbc.sql("""
            SELECT d.id::text,d.title,d.visibility,d.product_id::text,d.active_version_id::text,d.withdrawn_at,d.revision,
                   v.id::text version_id,v.version_no,v.status,v.chunk_count,v.reviewed_at,v.created_at,v.source_text,v.reviewed_facts::text
            FROM document d JOIN knowledge_scope s ON s.id=d.scope_id AND s.owner_tenant_id=:tenant::uuid
            LEFT JOIN LATERAL(SELECT * FROM document_version x WHERE x.document_id=d.id ORDER BY version_no DESC LIMIT 1)v ON true
            ORDER BY d.created_at DESC
            """).param("tenant",actor.tenantId()).query().listOfRows();
    }

    @Transactional
    public Map<String,Object> create(ActorPrincipal actor,String title,String visibility,String productId,String content,Map<String,Object> facts){
        UUID scope=scope(actor), doc=UUID.randomUUID(), version=UUID.randomUUID();
        UUID product=parseOptional(productId,"productId");
        if(actor.hasRole("ADMIN")&&product!=null)throw new ApiException(HttpStatus.BAD_REQUEST,"PUBLIC_PRODUCT_NOT_ALLOWED","平台公共知识不能关联商家商品");
        if(product!=null){
            boolean exists=jdbc.sql("SELECT count(*) FROM product WHERE id=:id AND tenant_id=:tenant::uuid")
                    .param("id",product).param("tenant",actor.tenantId()).query(Integer.class).single()==1;
            if(!exists)throw new ApiException(HttpStatus.NOT_FOUND,"PRODUCT_NOT_FOUND","关联商品不存在");
        }
        jdbc.sql("INSERT INTO document(id,scope_id,title,visibility,product_id) VALUES (:id,:scope,:title,:visibility,:product)")
                .param("id",doc).param("scope",scope).param("title",title).param("visibility",visibility).param("product",product).update();
        jdbc.sql("""
            INSERT INTO document_version(id,scope_id,document_id,version_no,status,source_sha256,embedding_model,preprocess_version,reviewed_facts,source_text)
            VALUES (:id,:scope,:doc,1,'REVIEWING',:hash,'local-hash-1024','preprocess-v1',CAST(:facts AS jsonb),:content)
            """).param("id",version).param("scope",scope).param("doc",doc).param("hash",sha256(content))
                .param("facts",write(facts==null?Map.of():facts)).param("content",content).update();
        safety.review(actor,"document",doc,title+" "+content);
        audit(actor,"DOCUMENT_CREATED",doc);
        return Map.of("documentId",doc.toString(),"versionId",version.toString(),"status","REVIEWING");
    }

    @Transactional
    public Map<String,Object> revise(ActorPrincipal actor,UUID documentId,String content,Map<String,Object> facts){
        UUID scope=scope(actor);
        if(jdbc.sql("SELECT id FROM document WHERE id=:d AND scope_id=:s FOR UPDATE").param("d",documentId).param("s",scope).query(UUID.class).optional().isEmpty())
            throw new ApiException(HttpStatus.NOT_FOUND,"DOCUMENT_NOT_FOUND","资料不存在");
        int next=jdbc.sql("SELECT coalesce(max(version_no),0)+1 FROM document_version WHERE scope_id=:scope AND document_id=:doc")
                .param("scope",scope).param("doc",documentId).query(Integer.class).optional()
                .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"DOCUMENT_NOT_FOUND","资料不存在"));
        UUID version=UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO document_version(id,scope_id,document_id,version_no,status,source_sha256,embedding_model,preprocess_version,reviewed_facts,source_text)
            VALUES (:id,:scope,:doc,:version,'REVIEWING',:hash,'local-hash-1024','preprocess-v1',CAST(:facts AS jsonb),:content)
            """).param("id",version).param("scope",scope).param("doc",documentId).param("version",next)
                .param("hash",sha256(content)).param("facts",write(facts==null?Map.of():facts)).param("content",content).update();
        safety.review(actor,"document",documentId,content);
        return Map.of("documentId",documentId.toString(),"versionId",version.toString(),"version",next,"status","REVIEWING");
    }

    @Transactional
    public Map<String,Object> approve(ActorPrincipal actor,UUID documentId,UUID versionId){
        UUID scope=scope(actor);
        var row=jdbc.sql("""
            SELECT source_text FROM document_version WHERE id=:v AND document_id=:d AND scope_id=:s AND status='REVIEWING' FOR UPDATE
            """).param("v",versionId).param("d",documentId).param("s",scope).query(String.class).optional()
                .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"DOCUMENT_NOT_REVIEWABLE","资料版本不存在或不在待审核状态"));
        List<String> chunks=chunks(row);
        int ordinal=0;
        for(String chunk:chunks){
            ordinal++;
            jdbc.sql("""
                INSERT INTO knowledge_chunk(id,scope_id,document_id,version_id,ordinal,content,heading_path,locator,content_hash,embedding)
                VALUES (:id,:scope,:doc,:version,:ordinal,:content,'正文',CAST(:locator AS jsonb),:hash,CAST(:embedding AS vector))
                """).param("id",UUID.randomUUID()).param("scope",scope).param("doc",documentId).param("version",versionId)
                    .param("ordinal",ordinal).param("content",chunk).param("locator","{\"section\":\"正文\",\"ordinal\":"+ordinal+"}")
                    .param("hash",sha256(chunk)).param("embedding",localVector(chunk)).update();
        }
        jdbc.sql("""
            UPDATE document_version SET status='READY',reviewed_by=:actor::uuid,reviewed_at=now(),chunk_count=:count,revision=revision+1
            WHERE id=:v AND document_id=:d AND scope_id=:s
            """).param("actor",actor.hasRole("ADMIN")?null:actor.actorId()).param("count",chunks.size()).param("v",versionId).param("d",documentId).param("s",scope).update();
        audit(actor,"DOCUMENT_APPROVED",documentId);
        return Map.of("documentId",documentId.toString(),"versionId",versionId.toString(),"status","READY","chunkCount",chunks.size());
    }

    @Transactional
    public Map<String,Object> publish(ActorPrincipal actor,UUID documentId,UUID versionId){
        UUID scope=scope(actor);
        int changed=jdbc.sql("""
            UPDATE document SET active_version_id=:v,withdrawn_at=null,revision=revision+1
            WHERE id=:d AND scope_id=:s AND EXISTS(SELECT 1 FROM document_version v WHERE v.id=:v AND v.document_id=:d AND v.scope_id=:s AND v.status='READY')
              AND (SELECT decision FROM content_moderation m WHERE m.resource_type='document' AND m.resource_id=:d ORDER BY created_at DESC LIMIT 1)='APPROVED'
            """).param("v",versionId).param("d",documentId).param("s",scope).update();
        if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"DOCUMENT_NOT_READY","只能发布已审核且索引就绪的版本");
        jdbc.sql("UPDATE document_version SET status=CASE WHEN id=:v THEN 'PUBLISHED' ELSE CASE WHEN status='PUBLISHED' THEN 'INVALID' ELSE status END END WHERE document_id=:d AND scope_id=:s")
                .param("v",versionId).param("d",documentId).param("s",scope).update();
        jdbc.sql("UPDATE knowledge_scope SET kb_revision=kb_revision+1 WHERE id=:s").param("s",scope).update();
        audit(actor,"DOCUMENT_PUBLISHED",documentId);
        return Map.of("documentId",documentId.toString(),"versionId",versionId.toString(),"status","PUBLISHED");
    }

    @Transactional
    public Map<String,Object> withdraw(ActorPrincipal actor,UUID documentId){
        UUID scope=scope(actor);
        int changed=jdbc.sql("UPDATE document SET active_version_id=null,withdrawn_at=now(),revision=revision+1 WHERE id=:d AND scope_id=:s AND active_version_id IS NOT NULL")
                .param("d",documentId).param("s",scope).update();
        if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"DOCUMENT_NOT_PUBLISHED","资料未发布或已撤回");
        jdbc.sql("UPDATE knowledge_scope SET kb_revision=kb_revision+1 WHERE id=:s").param("s",scope).update();
        audit(actor,"DOCUMENT_WITHDRAWN",documentId);
        return Map.of("documentId",documentId.toString(),"status","WITHDRAWN");
    }

    public List<Evidence> retrieve(String tenantId,String query,List<String> productIds,int limit){
        String q=query==null?"":query.trim();
        String pattern="%"+q.replace("%","\\%").replace("_","\\_")+"%";
        String product=productIds==null||productIds.isEmpty()?null:productIds.getFirst();
        return jdbc.sql("""
            SELECT c.id::text chunk_id,d.id::text document_id,v.id::text version_id,v.version_no,d.title,c.content,c.content_hash,
                   c.locator::text,s.kb_revision
            FROM knowledge_scope s JOIN document d ON d.scope_id=s.id JOIN document_version v ON v.id=d.active_version_id
            JOIN knowledge_chunk c ON c.version_id=v.id
            WHERE (s.kind='PUBLIC' OR s.owner_tenant_id=:tenant::uuid) AND d.visibility='CUSTOMER_PUBLIC' AND d.withdrawn_at IS NULL
              AND (:product::uuid IS NULL OR d.product_id=:product::uuid)
              AND (:query='' OR d.title ILIKE :pattern ESCAPE '\\' OR c.content ILIKE :pattern ESCAPE '\\')
            ORDER BY CASE WHEN d.title ILIKE :pattern ESCAPE '\\' THEN 0 ELSE 1 END,c.ordinal LIMIT :limit
            """).param("tenant",tenantId).param("product",product).param("query",q).param("pattern",pattern).param("limit",limit)
                .query((rs,n)->new Evidence(rs.getString("chunk_id"),rs.getString("document_id"),rs.getString("version_id"),
                        rs.getInt("version_no"),rs.getString("title"),rs.getString("content"),rs.getString("content_hash"),
                        rs.getString("locator"),rs.getLong("kb_revision"))).list();
    }

    private UUID scope(ActorPrincipal a){if(a.hasRole("ADMIN"))return jdbc.sql("SELECT id FROM knowledge_scope WHERE kind='PUBLIC'").query(UUID.class).single();return jdbc.sql("SELECT id FROM knowledge_scope WHERE kind='TENANT' AND owner_tenant_id=:tenant::uuid")
            .param("tenant",a.tenantId()).query(UUID.class).optional().orElseThrow();}
    private List<String> chunks(String value){
        String clean=value.strip().replaceAll("\\r\\n?","\n"); if(clean.length()<=900)return List.of(clean);
        List<String> out=new ArrayList<>(); for(int start=0;start<clean.length();){int end=Math.min(clean.length(),start+600);out.add(clean.substring(start,end));if(end==clean.length())break;start=end-100;}return out;
    }
    private String localVector(String text){
        byte[] h=MessageDigestHolder.digest(text);StringJoiner j=new StringJoiner(",","[","]");double norm=0;double[] v=new double[1024];for(int i=0;i<v.length;i++){v[i]=((h[i%h.length]&255)-127.5)/127.5;norm+=v[i]*v[i];}norm=Math.sqrt(norm);for(double x:v)j.add(String.format(Locale.ROOT,"%.8f",x/norm));return j.toString();
    }
    private UUID parseOptional(String value,String field){if(value==null||value.isBlank())return null;try{return UUID.fromString(value);}catch(Exception e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDENTIFIER",field+" 必须是 UUID");}}
    private String sha256(String v){return HexFormat.of().formatHex(MessageDigestHolder.digest(v));}
    private String write(Object v){try{return json.writeValueAsString(v);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private void audit(ActorPrincipal a,String action,UUID id){jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id) VALUES (:t::uuid,:a::uuid,:action,'document',:id)").param("t",a.hasRole("ADMIN")?null:a.tenantId()).param("a",a.actorId()).param("action",action).param("id",id.toString()).update();}
    public record Evidence(String chunkId,String documentId,String versionId,int version,String sourceTitle,String excerpt,String contentHash,String locator,long scopeRevision){}
    private static final class MessageDigestHolder{static byte[] digest(String v){try{return MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8));}catch(Exception e){throw new IllegalStateException(e);}}}
}
