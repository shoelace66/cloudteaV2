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
    private final JdbcClient jdbc;private final ActorContext actors;private final ObjectMapper json;private final MerchantMetricsService metrics;private final ContentSafetyService safety;private final CampaignCommandService campaigns;
    public MerchantOperationsController(JdbcClient jdbc,ActorContext actors,ObjectMapper json,MerchantMetricsService metrics,ContentSafetyService safety,CampaignCommandService campaigns){this.jdbc=jdbc;this.actors=actors;this.json=json;this.metrics=metrics;this.safety=safety;this.campaigns=campaigns;}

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

    @GetMapping("/campaigns") List<Map<String,Object>> campaigns(){ActorPrincipal a=actors.requireMerchant();return jdbc.sql("""
        SELECT c.id::text,c.name,c.content_draft,c.status,c.starts_at,c.ends_at,c.revision,c.created_at,c.managed_by_workflow,
               c.tasting_event_id::text,e.title tasting_event_title,e.status tasting_event_status,e.starts_at tasting_starts_at
        FROM campaign c LEFT JOIN tasting_event e ON e.id=c.tasting_event_id AND e.tenant_id=c.tenant_id AND e.store_id=c.store_id
        WHERE c.tenant_id=:t::uuid AND c.store_id=:s::uuid ORDER BY c.created_at DESC
        """).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}
    @PostMapping("/campaigns") Map<String,Object> campaign(@Valid@RequestBody CampaignRequest r){return campaigns.create(actors.requireMerchant(),r);}
    @PostMapping("/campaigns/{id}/approve") Map<String,Object> approveCampaign(@PathVariable UUID id){return campaigns.approve(actors.requireOwner(),id);}
    @PostMapping("/campaigns/{id}/activate") Map<String,Object> activateCampaign(@PathVariable UUID id){return campaigns.activate(actors.requireOwner(),id);}
    @PostMapping("/campaigns/{id}/end") Map<String,Object> endCampaign(@PathVariable UUID id){return campaigns.end(actors.requireOwner(),id,null,false);}
    @PatchMapping("/campaigns/{id}/tasting-event") Map<String,Object> linkTasting(@PathVariable UUID id,@Valid@RequestBody TastingLink r){return campaigns.linkTasting(actors.requireOwner(),id,r.tastingEventId(),r.revision());}

    private String write(Object value){try{return json.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private String sha(String v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    public record InviteRequest(@Pattern(regexp="OWNER|STAFF")String role){}
    public record StoreSettings(@NotBlank@Size(max=120)String name,@NotBlank@Size(max=300)String address,@Size(max=40)String phone,@NotBlank@Size(max=120)String businessHours,Map<String,Object> settings){}
    public record CampaignRequest(@NotBlank@Size(max=120)String name,@NotBlank@Size(max=4000)String content,Instant startsAt,Instant endsAt,UUID tastingEventId){}
    public record TastingLink(@NotNull UUID tastingEventId,@Min(1) long revision){}
}
