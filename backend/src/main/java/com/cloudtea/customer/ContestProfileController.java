package com.cloudtea.customer;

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
@RequestMapping("/api/v1/me")
public class ContestProfileController {
    private final JdbcClient jdbc;private final ActorContext actors;
    public ContestProfileController(JdbcClient jdbc,ActorContext actors){this.jdbc=jdbc;this.actors=actors;}
    @GetMapping("/profile")
    Map<String,Object> profile(){var a=actors.requireCustomer();return jdbc.sql("SELECT id::text,display_name,avatar_url,EXISTS(SELECT 1 FROM wechat_identity w WHERE w.user_id=u.id AND w.status='ACTIVE') wechat_bound FROM platform_user u WHERE id=:id::uuid")
            .param("id",a.actorId()).query().singleRow();}
    @PatchMapping("/profile") @Transactional
    Map<String,Object> profile(@Valid @RequestBody Profile r){var a=actors.requireCustomer();
        // Avatar writes must pass the validated upload endpoint; nickname-only updates preserve it.
        if(r.avatarUrl()!=null) {
            boolean owned=jdbc.sql("SELECT count(*)>0 FROM customer_avatar WHERE user_id=:id::uuid AND '/api/v1/public/avatars/'||id::text=:url")
                    .param("id",a.actorId()).param("url",r.avatarUrl()).query(Boolean.class).single();
            if(!owned)throw new ApiException(HttpStatus.BAD_REQUEST,"AVATAR_UPLOAD_REQUIRED","请先选择并上传头像");
        }
        jdbc.sql("UPDATE platform_user SET display_name=:name WHERE id=:id::uuid")
            .param("name",r.displayName().strip()).param("id",a.actorId()).update();return profile();}
    public record Profile(@NotBlank @Size(max=80)String displayName,@Size(max=500)String avatarUrl){}
    @GetMapping("/complaints")
    List<Map<String,Object>> mine(){var a=actors.requireCustomer();return jdbc.sql("SELECT id::text,kind,content,status,reply,created_at,updated_at FROM customer_complaint WHERE tenant_id=:t::uuid AND customer_id=:c::uuid ORDER BY created_at DESC")
            .param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows();}
    @PostMapping("/complaints")
    Map<String,Object> submit(@Valid @RequestBody Complaint r){var a=actors.requireCustomer();UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO customer_complaint(id,tenant_id,store_id,customer_id,kind,content) VALUES (:id,:t::uuid,:s::uuid,:c::uuid,:kind,:content)")
            .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).param("kind",r.kind()).param("content",r.content()).update();return Map.of("id",id.toString(),"status","OPEN");}
    public record Complaint(@NotBlank @Pattern(regexp="COMPLAINT|SUGGESTION")String kind,@NotBlank @Size(max=2000)String content){}
}
