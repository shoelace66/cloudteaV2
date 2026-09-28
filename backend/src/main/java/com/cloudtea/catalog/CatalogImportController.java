package com.cloudtea.catalog;

import com.cloudtea.identity.ActorContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.*;

@RestController
@RequestMapping("/api/v1/catalog/imports")
public class CatalogImportController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final CatalogImportService imports;
    public CatalogImportController(JdbcClient jdbc,ActorContext actors,CatalogImportService imports) {
        this.jdbc=jdbc;this.actors=actors;this.imports=imports;
    }
    @GetMapping
    List<Map<String,Object>> list() {
        var a=actors.requireMerchant();
        return jdbc.sql("SELECT id::text,title,status,extracted_fields::text,warnings::text,error_code,document_id::text,revision,created_at,updated_at FROM catalog_import_job WHERE tenant_id=:t::uuid AND store_id=:s::uuid ORDER BY created_at DESC LIMIT 100")
                .param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();
    }
    @PostMapping(consumes="multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> upload(@RequestPart MultipartFile file,@RequestParam String title,
            @RequestParam(required=false)String productId,@RequestParam(defaultValue="CUSTOMER_PUBLIC")String visibility) throws IOException {
        return imports.upload(actors.requireMerchant(),file,title,productId,visibility);
    }
}
