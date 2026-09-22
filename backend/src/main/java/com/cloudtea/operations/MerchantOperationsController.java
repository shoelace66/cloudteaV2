package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.cloudtea.shared.safety.ContentSafetyService;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/merchant")
public class MerchantOperationsController {
    private final JdbcClient jdbc;private final ActorContext actors;private final ObjectMapper json;private final MerchantMetricsService metrics;private final ContentSafetyService safety;
    public MerchantOperationsController(JdbcClient jdbc,ActorContext actors,ObjectMapper json,MerchantMetricsService metrics,ContentSafetyService safety){this.jdbc=jdbc;this.actors=actors;this.json=json;this.metrics=metrics;this.safety=safety;}

    @GetMapping("/metrics/funnel")
    Map<String,Object> funnel(@RequestParam(defaultValue="7")@Min(1)@Max(31)int days){return metrics.serviceFunnel(actors.requireMerchant(),days);}

    @GetMapping("/metrics/sales-summary")
    Map<String,Object> sales(@RequestParam(defaultValue="7")@Min(1)@Max(31)int days){return metrics.salesSummary(actors.requireMerchant(),days);}

    @GetMapping("/metrics/stock-alerts")
    Map<String,Object> stock(){return metrics.stockAlerts(actors.requireMerchant());}

    @GetMapping("/staff")
    List<Map<String,Object>> staff(){ActorPrincipal a=actors.requireMerchant();return jdbc.sql("SELECT u.id::text,u.display_name,m.role,m.status FROM staff_membership m JOIN platform_user u ON u.id=m.user_id WHERE m.tenant_id=:t::uuid AND m.store_id=:s::uuid ORDER BY m.role,u.display_name").param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}

    @GetMapping("/staff/invitations")
    List<Map<String,Object>> invitations(){ActorPrincipal a=actors.requireOwner();return jdbc.sql("SELECT id::text,role,status,expires_at,accepted_by::text,created_at FROM staff_invitation WHERE tenant_id=:t::uuid AND store_id=:s::uuid ORDER BY created_at DESC LIMIT 100").param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}

    @PostMapping("/staff/invitations")
    @Transactional
    Map<String,Object> invite(@Valid@RequestBody InviteRequest r){ActorPrincipal a=actors.requireOwner();String token=UUID.randomUUID().toString().replace("-","");UUID id=UUID.randomUUID();Instant expires=Instant.now().plus(Duration.ofDays(2));jdbc.sql("INSERT INTO staff_invitation(id,tenant_id,store_id,role,token_hash,status,expires_at,invited_by) VALUES (:id,:t::uuid,:s::uuid,:role,:hash,'PENDING',:expires,:actor::uuid)").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("role",r.role()).param("hash",sha(token)).param("expires",java.sql.Timestamp.from(expires)).param("actor",a.actorId()).update();return Map.of("invitationId",id.toString(),"invitationCode",token,"expiresAt",expires,"notice","邀请口令仅本次显示，请通过可信渠道发送");}

    @PostMapping("/staff/invitations/{id}/revoke")
    @Transactional Map<String,Object> revokeInvite(@PathVariable UUID id){ActorPrincipal a=actors.requireOwner();int changed=jdbc.sql("UPDATE staff_invitation SET status='REVOKED' WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='PENDING'").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).update();if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"INVITATION_NOT_REVOCABLE","邀请不存在或已失效");return Map.of("id",id.toString(),"status","REVOKED");}

    @GetMapping("/settings")
    Map<String,Object> settings(){ActorPrincipal a=actors.requireMerchant();return jdbc.sql("SELECT id::text,name,address,phone,business_hours,latitude,longitude,settings::text,status FROM store WHERE tenant_id=:t::uuid AND id=:s::uuid").param("t",a.tenantId()).param("s",a.storeId()).query().singleRow();}

    @PatchMapping("/settings")
    @Transactional
    Map<String,Object> settings(@Valid@RequestBody StoreSettings r){ActorPrincipal a=actors.requireOwner();jdbc.sql("UPDATE store SET name=:name,address=:address,phone=:phone,business_hours=:hours,settings=CAST(:settings AS jsonb) WHERE tenant_id=:t::uuid AND id=:s::uuid").param("name",r.name()).param("address",r.address()).param("phone",r.phone()).param("hours",r.businessHours()).param("settings",write(r.settings()==null?Map.of():r.settings())).param("t",a.tenantId()).param("s",a.storeId()).update();return settings();}

    @GetMapping("/audit")
    List<Map<String,Object>> audit(){ActorPrincipal a=actors.requireOwner();return jdbc.sql("SELECT action,resource_type,resource_id,detail::text,trace_id,created_at FROM audit_log WHERE tenant_id=:t::uuid ORDER BY created_at DESC LIMIT 100").param("t",a.tenantId()).query().listOfRows();}

    @GetMapping("/campaigns") List<Map<String,Object>> campaigns(){ActorPrincipal a=actors.requireMerchant();return jdbc.sql("SELECT id::text,name,content_draft,status,starts_at,ends_at,revision,created_at FROM campaign WHERE tenant_id=:t::uuid AND store_id=:s::uuid ORDER BY created_at DESC").param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}
    @PostMapping("/campaigns") @Transactional Map<String,Object> campaign(@Valid@RequestBody CampaignRequest r){ActorPrincipal a=actors.requireMerchant();UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO campaign(id,tenant_id,store_id,name,content_draft,status,starts_at,ends_at,created_by) VALUES (:id,:t::uuid,:s::uuid,:name,:content,'DRAFT',:starts,:ends,:actor::uuid)").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("name",r.name()).param("content",r.content()).param("starts",r.startsAt()==null?null:java.sql.Timestamp.from(r.startsAt())).param("ends",r.endsAt()==null?null:java.sql.Timestamp.from(r.endsAt())).param("actor",a.actorId()).update();return Map.of("id",id.toString(),"status","DRAFT");}

    @PostMapping("/campaigns/{id}/approve") @Transactional Map<String,Object> approveCampaign(@PathVariable UUID id){ActorPrincipal a=actors.requireOwner();var row=jdbc.sql("SELECT name,content_draft FROM campaign WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='DRAFT' FOR UPDATE").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"CAMPAIGN_NOT_APPROVABLE","活动不存在或已离开草稿状态"));var review=safety.review(a,"campaign",id,row.get("name")+"\n"+row.get("content_draft"));if(!review.publicAllowed())throw new ApiException(HttpStatus.CONFLICT,"CAMPAIGN_REVIEW_REQUIRED","活动文案需人工复核："+String.join("；",review.reasons()));jdbc.sql("UPDATE campaign SET status='APPROVED',approved_by=:actor::uuid,approved_at=now(),revision=revision+1,updated_at=now() WHERE id=:id").param("actor",a.actorId()).param("id",id).update();return Map.of("id",id.toString(),"status","APPROVED","moderationPolicy","local-content-v1");}

    @PostMapping("/campaigns/{id}/activate") @Transactional Map<String,Object> activateCampaign(@PathVariable UUID id){ActorPrincipal a=actors.requireOwner();int changed=jdbc.sql("UPDATE campaign SET status='ACTIVE',revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='APPROVED' AND (ends_at IS NULL OR ends_at>now())").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).update();if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"CAMPAIGN_NOT_ACTIVATABLE","活动必须先审核通过且尚未过期");return Map.of("id",id.toString(),"status","ACTIVE");}

    @PostMapping("/campaigns/{id}/end") @Transactional Map<String,Object> endCampaign(@PathVariable UUID id){ActorPrincipal a=actors.requireOwner();int changed=jdbc.sql("UPDATE campaign SET status='ENDED',revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status IN ('APPROVED','ACTIVE')").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).update();if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"CAMPAIGN_NOT_ENDABLE","活动当前状态不能结束");return Map.of("id",id.toString(),"status","ENDED");}

    private String write(Object value){try{return json.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private String sha(String v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    public record InviteRequest(@Pattern(regexp="OWNER|STAFF")String role){}
    public record StoreSettings(@NotBlank@Size(max=120)String name,@NotBlank@Size(max=300)String address,@Size(max=40)String phone,@NotBlank@Size(max=120)String businessHours,Map<String,Object> settings){}
    public record CampaignRequest(@NotBlank@Size(max=120)String name,@NotBlank@Size(max=4000)String content,Instant startsAt,Instant endsAt){}
}
