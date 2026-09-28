package com.cloudtea.catalog;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.knowledge.KnowledgeService;
import com.cloudtea.integration.ocr.OcrGateway;
import com.cloudtea.shared.api.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

@Service
public class CatalogImportService {
    private final JdbcClient jdbc;
    private final KnowledgeService knowledge;
    private final OcrGateway ocr;
    private final Path root;
    private final TransactionTemplate tx;
    public CatalogImportService(JdbcClient jdbc,KnowledgeService knowledge,OcrGateway ocr,
            @Value("${cloudtea.files.directory}") String root,PlatformTransactionManager manager) {
        this.jdbc=jdbc;this.knowledge=knowledge;this.ocr=ocr;
        this.root=Path.of(root).toAbsolutePath().normalize();this.tx=new TransactionTemplate(manager);
    }
    public Map<String,Object> upload(ActorPrincipal a,MultipartFile file,String title,String productId,String visibility) throws IOException {
        if(!a.hasRole("OWNER")&&!a.hasRole("STAFF"))throw new ApiException(HttpStatus.FORBIDDEN,"MERCHANT_PERMISSION_REQUIRED","没有商家权限");
        if(title==null||title.isBlank()||title.length()>200||!Set.of("CUSTOMER_PUBLIC","STAFF_ONLY").contains(visibility))
            throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","资料标题或可见范围无效");
        if(file.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"EMPTY_FILE","上传文件不能为空");
        if(file.getSize()>20L*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"FILE_TOO_LARGE","文件不能超过 20MB");
        byte[] bytes=file.getBytes();String media=detect(bytes,file.getOriginalFilename()), hash=sha(bytes);
        UUID source=UUID.randomUUID(),job=UUID.randomUUID();
        List<String> warnings=new ArrayList<>();String extracted="",error=null;
        try {extracted=parse(bytes,media,warnings);if(extracted.isBlank()){warnings.add("未提取到足够文字，需要 OCR 或人工录入");error="OCR_REQUIRED";}}
        catch(ApiException ex){throw ex;}
        catch(Exception ex){warnings.add("文件结构无法自动解析，请人工检查原文件");error="PARSE_FAILED";}
        if(extracted.length()>20000)throw new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_TOO_LONG","提取文字超过20000字，请拆分资料");
        String text=extracted,errorCode=error;Map<String,Object> fields=extract(text);
        Path target=root.resolve(a.tenantId()).resolve(source+extension(media)).normalize();
        if(!target.startsWith(root))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_FILE_NAME","文件路径无效");
        Files.createDirectories(target.getParent());Files.write(target,bytes,StandardOpenOption.CREATE_NEW);
        try {
            return tx.execute(status->{
                jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:key))").param("key",a.tenantId()+":import:"+hash).query().singleRow();
                if(jdbc.sql("SELECT count(*) FROM source_file WHERE tenant_id=:t::uuid AND sha256=:hash AND purpose='CATALOG_IMPORT'")
                        .param("t",a.tenantId()).param("hash",hash).query(Integer.class).single()>0)
                    throw new ApiException(HttpStatus.CONFLICT,"DUPLICATE_FILE","相同内容的资料已经上传，请在导入记录中继续审核");
                jdbc.sql("INSERT INTO source_file(id,tenant_id,uploader_id,original_name,media_type,byte_size,sha256,storage_key,scan_status,purpose) VALUES(:id,:t::uuid,:u::uuid,:name,:media,:size,:hash,:key,'STRUCTURE_VALIDATED','CATALOG_IMPORT')")
                        .param("id",source).param("t",a.tenantId()).param("u",a.actorId()).param("name",safeName(file.getOriginalFilename()))
                        .param("media",media).param("size",bytes.length).param("hash",hash).param("key",target.toString()).update();
                Map<String,Object> doc=null;
                if(!text.isBlank()){doc=knowledge.create(a,title,visibility,productId,text,fields);
                    jdbc.sql("UPDATE document_version SET source_file_id=:f WHERE id=:v::uuid").param("f",source).param("v",doc.get("versionId")).update();}
                String importStatus=doc==null?"REVIEW_REQUIRED":"EXTRACTED";
                jdbc.sql("INSERT INTO catalog_import_job(id,tenant_id,store_id,source_file_id,title,status,extracted_fields,warnings,error_code,document_id,created_by) VALUES(:id,:t::uuid,:s::uuid,:file,:title,:status,CAST(:fields AS jsonb),CAST(:warnings AS jsonb),:error,:doc,:actor::uuid)")
                        .param("id",job).param("t",a.tenantId()).param("s",a.storeId()).param("file",source).param("title",title)
                        .param("status",importStatus).param("fields",json(fields)).param("warnings",json(warnings)).param("error",errorCode)
                        .param("doc",doc==null?null:UUID.fromString((String)doc.get("documentId"))).param("actor",a.actorId()).update();
                Map<String,Object> result=new LinkedHashMap<>();result.put("importId",job.toString());result.put("mediaType",media);
                result.put("extractedFields",fields);result.put("warnings",warnings);if(doc!=null)result.putAll(doc);result.put("importStatus",importStatus);return result;
            });
        } catch(RuntimeException ex) {try{Files.deleteIfExists(target);}catch(IOException cleanup){ex.addSuppressed(cleanup);}throw ex;}
    }
    public String parse(byte[] b,String media,List<String>w)throws Exception{
        if(media.equals("text/plain"))return new String(b,StandardCharsets.UTF_8);
        if(media.equals("application/pdf")){try(PDDocument d=Loader.loadPDF(b)){if(d.getNumberOfPages()>100)throw new ApiException(HttpStatus.BAD_REQUEST,"TOO_MANY_PAGES","PDF 不能超过 100 页");return new PDFTextStripper().getText(d);}}
        if(media.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document")){try(XWPFDocument d=new XWPFDocument(new ByteArrayInputStream(b))){StringBuilder s=new StringBuilder();d.getParagraphs().forEach(p->s.append(p.getText()).append('\n'));d.getTables().forEach(t->t.getRows().forEach(r->{r.getTableCells().forEach(c->s.append(c.getText()).append('\t'));s.append('\n');}));return s.toString();}}
        if(media.equals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")){try(Workbook wb=new XSSFWorkbook(new ByteArrayInputStream(b))){DataFormatter f=new DataFormatter(Locale.CHINA);StringBuilder s=new StringBuilder();int rows=0;for(Sheet sheet:wb){s.append("# ").append(sheet.getSheetName()).append('\n');for(Row row:sheet){if(++rows>1000)throw new ApiException(HttpStatus.BAD_REQUEST,"TOO_MANY_ROWS","表格业务记录不能超过 1000 行");for(Cell c:row)s.append(f.formatCellValue(c)).append('\t');s.append('\n');}}return s.toString();}}
        if(media.startsWith("image/")){if(!ocr.configured()){w.add("图片已保存并通过文件结构校验；当前环境未配置 OCR 服务，请人工录入文字或配置 OCR 适配器");return "";}var result=ocr.recognize(b,media);w.add("OCR 结果必须由店员对照原图确认后才能发布（请求 "+result.providerRequestId()+"）");return result.text();}throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"UNSUPPORTED_FILE_TYPE","仅支持 TXT、PDF、DOCX、XLSX、JPEG、PNG");
    }
    public Map<String,Object> extract(String text){Map<String,Object> f=new LinkedHashMap<>();String type=List.of("红茶","绿茶","乌龙茶","白茶","黑茶","黄茶").stream().filter(text::contains).findFirst().orElse(null);Matcher grams=Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:g|克)",Pattern.CASE_INSENSITIVE).matcher(text);boolean found=grams.find();f.put("teaType",Map.of("value",type==null?"":type,"sourceRefs",type==null?List.of():List.of("text:match"),"status",type==null?"MISSING":"REVIEW_REQUIRED"));f.put("netWeightGrams",Map.of("value",found?Double.valueOf(grams.group(1)):0,"sourceRefs",found?List.of("text:match"):List.of(),"status",found?"REVIEW_REQUIRED":"MISSING"));return f;}
    public String detect(byte[] b,String name){String n=name==null?"":name.toLowerCase(Locale.ROOT);if(b.length>=4&&b[0]=='%'&&b[1]=='P'&&b[2]=='D'&&b[3]=='F')return"application/pdf";if(b.length>=8&&b[0]==(byte)0x89&&b[1]=='P'&&b[2]=='N'&&b[3]=='G')return"image/png";if(b.length>=2&&b[0]==(byte)0xff&&b[1]==(byte)0xd8)return"image/jpeg";if(b.length>=4&&b[0]=='P'&&b[1]=='K'){if(n.endsWith(".docx"))return"application/vnd.openxmlformats-officedocument.wordprocessingml.document";if(n.endsWith(".xlsx"))return"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";}if(n.endsWith(".txt"))return"text/plain";throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"FILE_SIGNATURE_MISMATCH","文件扩展名与实际文件头不匹配或不受支持");}
    public String extension(String m){return switch(m){case"application/pdf"->".pdf";case"image/png"->".png";case"image/jpeg"->".jpg";case"text/plain"->".txt";case"application/vnd.openxmlformats-officedocument.wordprocessingml.document"->".docx";default->".xlsx";};}
    public String safeName(String n){if(n==null)return"unnamed";return n.replaceAll("[\\r\\n\\t\\\\/]","_").substring(0,Math.min(240,n.length()));}
    private String sha(byte[] b){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(Exception e){throw new IllegalStateException(e);}}
    private String json(Object v){try{return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(v);}catch(Exception e){throw new IllegalStateException(e);}}
}
