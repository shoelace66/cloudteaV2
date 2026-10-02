package com.cloudtea.admin;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@RestController
@RequestMapping("/api/v1/admin")
public class ContestAdminController {
    private final JdbcClient jdbc;private final ActorContext actors;
    public ContestAdminController(JdbcClient jdbc,ActorContext actors){this.jdbc=jdbc;this.actors=actors;}
    @GetMapping("/external-services")
    List<Map<String,Object>> services(){actors.requireAdmin();var result=jdbc.sql("SELECT service_key,enabled,base_url,model,credential_env,updated_at FROM external_service_config ORDER BY service_key").query().listOfRows();for(var row:result){String env=Objects.toString(row.get("credential_env"),"");row.put("credential_configured",!env.isBlank()&&System.getenv(env)!=null&&!System.getenv(env).isBlank());row.put("usage_calls", "TEXT_AI".equals(row.get("service_key"))?jdbc.sql("SELECT count(*) FROM ai_usage").query(Long.class).single():jdbc.sql("SELECT count(*) FROM external_service_call WHERE service_key=:key").param("key",row.get("service_key")).query(Long.class).single());}return result;}
    @PutMapping("/external-services/{key}") @Transactional
    Map<String,Object> service(@PathVariable @Pattern(regexp="TEXT_AI|VISION_AI|ASR")String key,@Valid @RequestBody ServiceConfig r){var a=actors.requireAdmin();
        if(r.enabled()&&(!r.baseUrl().startsWith("https://")||r.model().isBlank()))throw new ApiException(HttpStatus.BAD_REQUEST,"SERVICE_CONFIG_INVALID","启用服务需要 HTTPS 地址和模型名称");
        jdbc.sql("INSERT INTO external_service_config(service_key,enabled,base_url,model,credential_env) VALUES (:key,:enabled,:url,:model,:env) ON CONFLICT(service_key) DO UPDATE SET enabled=:enabled,base_url=:url,model=:model,credential_env=:env,updated_at=now()")
                .param("key",key).param("enabled",r.enabled()).param("url",r.baseUrl()).param("model",r.model()).param("env",r.credentialEnv()).update();
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (NULL,:a::uuid,'ADMIN_SERVICE_CONFIG','external_service',:key,jsonb_build_object('enabled',:enabled))")
                .param("a",a.actorId()).param("key",key).param("enabled",r.enabled()).update();
        return Map.of("serviceKey",key,"enabled",r.enabled());}
    @PostMapping("/external-services/{key}/test")
    Map<String,Object> testService(@PathVariable @Pattern(regexp="TEXT_AI|VISION_AI|ASR") String key){var a=actors.requireAdmin();var rows=jdbc.sql("SELECT base_url FROM external_service_config WHERE service_key=:key").param("key",key).query(String.class).list();if(rows.isEmpty()||!rows.getFirst().startsWith("https://"))throw new ApiException(HttpStatus.BAD_REQUEST,"SERVICE_URL_INVALID","请先配置 HTTPS 服务地址");String status="UNREACHABLE";int code=0;try{URI uri=URI.create(rows.getFirst());if(uri.getUserInfo()!=null||uri.getFragment()!=null)throw new IllegalArgumentException("invalid URL");var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4)).method("HEAD",HttpRequest.BodyPublishers.noBody()).build();var response=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build().send(request,HttpResponse.BodyHandlers.discarding());code=response.statusCode();status="REACHABLE";}catch(Exception ignored){}
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (NULL,:a::uuid,'ADMIN_SERVICE_TEST','external_service',:key,jsonb_build_object('status',:status,'httpStatus',:code))").param("a",a.actorId()).param("key",key).param("status",status).param("code",code).update();return Map.of("serviceKey",key,"status",status,"httpStatus",code,"note","仅检查连通性，未调用模型或验证凭据");}
    public record ServiceConfig(boolean enabled,@NotNull @Size(max=500)String baseUrl,@NotNull @Size(max=120)String model,
                                @NotNull @Pattern(regexp="[A-Z][A-Z0-9_]{0,119}|^")String credentialEnv){}
    @GetMapping("/complaints")
    List<Map<String,Object>> complaints(){actors.requireAdmin();return jdbc.sql("SELECT c.id::text,c.kind,c.content,c.status,c.reply,c.created_at,c.updated_at,u.display_name customer_name,s.name store_name FROM customer_complaint c JOIN platform_user u ON u.id=c.customer_id JOIN store s ON s.id=c.store_id ORDER BY c.created_at DESC LIMIT 500").query().listOfRows();}
    @PatchMapping("/complaints/{id}") @Transactional
    Map<String,Object> complaint(@PathVariable UUID id,@Valid @RequestBody ComplaintAction r){var a=actors.requireAdmin();int changed=jdbc.sql("UPDATE customer_complaint SET status=:status,reply=:reply,updated_at=now() WHERE id=:id")
                .param("status",r.status()).param("reply",r.reply()).param("id",id).update();
        if(changed!=1)throw new ApiException(HttpStatus.NOT_FOUND,"COMPLAINT_NOT_FOUND","记录不存在");
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (NULL,:a::uuid,'ADMIN_COMPLAINT_UPDATED','complaint',:id,jsonb_build_object('status',:status))")
                .param("a",a.actorId()).param("id",id.toString()).param("status",r.status()).update();return Map.of("id",id.toString(),"status",r.status());}
    public record ComplaintAction(@NotBlank @Pattern(regexp="OPEN|HANDLING|CLOSED")String status,@Size(max=2000)String reply){}
    @PostMapping("/merchant-knowledge/{id}/withdraw") @Transactional
    Map<String,Object> withdrawMerchantKnowledge(@PathVariable UUID id){var a=actors.requireAdmin();var scopes=jdbc.sql("SELECT s.id FROM document d JOIN knowledge_scope s ON s.id=d.scope_id WHERE d.id=:id AND s.kind='TENANT' AND d.active_version_id IS NOT NULL FOR UPDATE OF d").param("id",id).query(UUID.class).list();if(scopes.isEmpty())throw new ApiException(HttpStatus.CONFLICT,"DOCUMENT_NOT_PUBLISHED","商家资料不存在或尚未发布");UUID scope=scopes.getFirst();jdbc.sql("UPDATE document SET active_version_id=NULL,withdrawn_at=now(),revision=revision+1 WHERE id=:id").param("id",id).update();jdbc.sql("UPDATE knowledge_scope SET kb_revision=kb_revision+1 WHERE id=:id").param("id",scope).update();jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id) VALUES (NULL,:actor::uuid,'ADMIN_MERCHANT_KNOWLEDGE_WITHDRAWN','document',:id)").param("actor",a.actorId()).param("id",id.toString()).update();return Map.of("id",id.toString(),"status","WITHDRAWN");}
    @GetMapping("/contest-overview")
    Map<String,Object> overview(){actors.requireAdmin();return jdbc.sql("SELECT (SELECT count(*) FROM customer_order WHERE payment_mode='DEMO') demo_orders,(SELECT coalesce(sum(total_fen),0) FROM customer_order WHERE payment_mode='DEMO' AND payment_status IN ('EXTERNAL_CONFIRMED','REFUNDING','REFUNDED')) demo_order_fen,(SELECT count(*) FROM refund_record r JOIN customer_order o ON o.id=r.order_id WHERE o.payment_mode='DEMO' AND r.status='SUCCEEDED') demo_refunds,(SELECT count(*) FROM customer_complaint WHERE status<>'CLOSED') open_complaints,(SELECT count(*) FROM product WHERE status='PUBLISHED') published_products,(SELECT count(*) FROM ai_run) ai_runs").query().singleRow();}
}
