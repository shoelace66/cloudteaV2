package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.cloudtea.shared.safety.ContentSafetyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class TastingEventController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final ContentSafetyService safety;

    public TastingEventController(JdbcClient jdbc, ActorContext actors, ContentSafetyService safety) {
        this.jdbc = jdbc;
        this.actors = actors;
        this.safety = safety;
    }

    @GetMapping("/tasting-events")
    List<Map<String, Object>> publicEvents() {
        ActorPrincipal a = actors.requireCustomer();
        return jdbc.sql("""
                SELECT e.id::text,e.title,e.description,e.starts_at,e.ends_at,e.capacity,e.reserved,
                       e.capacity-e.reserved remaining,e.waitlist_enabled,e.status,st.name store_name,st.address,
                       c.id::text campaign_id,c.name campaign_name,c.content_draft campaign_description,
                       r.id::text registration_id,r.status registration_status,r.party_size,r.waitlist_rank,
                       (SELECT count(*) FROM tasting_registration q WHERE q.event_id=e.id AND q.status='WAITLISTED'
                          AND q.waitlist_rank<r.waitlist_rank) waitlist_ahead
                FROM tasting_event e JOIN store st ON st.id=e.store_id AND st.tenant_id=e.tenant_id
                LEFT JOIN campaign c ON c.tasting_event_id=e.id AND c.tenant_id=e.tenant_id AND c.store_id=e.store_id
                     AND c.status='ACTIVE' AND NOT c.managed_by_workflow AND c.approved_by IS NOT NULL
                     AND (c.starts_at IS NULL OR c.starts_at<=now()) AND (c.ends_at IS NULL OR c.ends_at>now())
                LEFT JOIN tasting_registration r ON r.event_id=e.id AND r.tenant_id=e.tenant_id
                     AND r.customer_id=:customer::uuid AND r.status IN ('CONFIRMED','WAITLISTED','CHECKED_IN')
                WHERE e.tenant_id=:tenant::uuid AND e.store_id=:store::uuid AND e.status='PUBLISHED'
                  AND e.ends_at>now() ORDER BY e.starts_at
                """).param("customer", a.actorId()).param("tenant", a.tenantId()).param("store", a.storeId())
                .query().listOfRows();
    }

    @GetMapping("/me/tasting-registrations")
    List<Map<String, Object>> mine() {
        ActorPrincipal a = actors.requireCustomer();
        return jdbc.sql("""
                SELECT r.id::text,r.status,r.party_size,r.waitlist_rank,r.created_at,r.checked_in_at,
                       e.id::text event_id,e.title,e.starts_at,e.ends_at,st.name store_name,st.address,
                       (SELECT count(*) FROM tasting_registration q WHERE q.event_id=r.event_id AND q.status='WAITLISTED'
                          AND q.waitlist_rank<r.waitlist_rank) waitlist_ahead
                FROM tasting_registration r JOIN tasting_event e ON e.id=r.event_id AND e.tenant_id=r.tenant_id
                JOIN store st ON st.id=r.store_id AND st.tenant_id=r.tenant_id
                WHERE r.tenant_id=:tenant::uuid AND r.customer_id=:customer::uuid
                ORDER BY e.starts_at DESC
                """).param("tenant", a.tenantId()).param("customer", a.actorId()).query().listOfRows();
    }

    @PostMapping("/tasting-events/{id}/registrations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> register(@PathVariable UUID id,
                                 @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 80) String key,
                                 @Valid @RequestBody RegisterRequest request) {
        ActorPrincipal a = actors.requireCustomer();
        String hash = sha256(id + ":" + request.partySize() + ":" + Objects.toString(request.sourceCode(), ""));
        jdbc.sql("SELECT 1 AS locked FROM (SELECT pg_advisory_xact_lock(hashtext(:key))) lock")
                .param("key", a.tenantId() + ":event:" + id + ":" + a.actorId()).query(Integer.class).single();
        var prior = jdbc.sql("SELECT id::text,status,request_hash,waitlist_rank FROM tasting_registration WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND idempotency_key=:key")
                .param("t", a.tenantId()).param("c", a.actorId()).param("key", key).query().listOfRows().stream().findFirst();
        if (prior.isPresent()) {
            if (!hash.equals(prior.get().get("request_hash"))) throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同幂等键对应了不同报名请求");
            return registrationResult(prior.get());
        }
        var event = jdbc.sql("""
                SELECT id::text,capacity,reserved,waitlist_enabled FROM tasting_event
                WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='PUBLISHED'
                  AND starts_at>now() FOR UPDATE
                """).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "EVENT_NOT_REGISTERABLE", "活动不存在、已开始或未开放报名"));
        boolean alreadyActive = jdbc.sql("SELECT count(*) FROM tasting_registration WHERE tenant_id=:t::uuid AND event_id=:id AND customer_id=:c::uuid AND status IN ('CONFIRMED','WAITLISTED','CHECKED_IN')")
                .param("t", a.tenantId()).param("id", id).param("c", a.actorId()).query(Integer.class).single() > 0;
        if (alreadyActive) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REGISTERED", "你已报名该活动，请勿重复提交");
        int remaining = ((Number) event.get("capacity")).intValue() - ((Number) event.get("reserved")).intValue();
        boolean queueExists = jdbc.sql("SELECT count(*) FROM tasting_registration WHERE event_id=:id AND status='WAITLISTED'")
                .param("id", id).query(Integer.class).single() > 0;
        String status;
        Long rank = null;
        if (remaining >= request.partySize() && !queueExists) {
            status = "CONFIRMED";
            jdbc.sql("UPDATE tasting_event SET reserved=reserved+:size,revision=revision+1,updated_at=now() WHERE id=:id")
                    .param("size", request.partySize()).param("id", id).update();
        } else if (Boolean.TRUE.equals(event.get("waitlist_enabled"))) {
            status = "WAITLISTED";
            rank = jdbc.sql("SELECT coalesce(max(waitlist_rank),0)+1 FROM tasting_registration WHERE event_id=:id")
                    .param("id", id).query(Long.class).single();
        } else throw new ApiException(HttpStatus.CONFLICT, "EVENT_FULL", "活动名额已满且未开启候补");
        UUID registrationId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO tasting_registration(id,tenant_id,store_id,event_id,customer_id,party_size,status,waitlist_rank,source_code,idempotency_key,request_hash)
                VALUES (:id,:t::uuid,:s::uuid,:event,:c::uuid,:size,:status,:rank,:source,:key,:hash)
                """).param("id", registrationId).param("t", a.tenantId()).param("s", a.storeId()).param("event", id)
                .param("c", a.actorId()).param("size", request.partySize()).param("status", status).param("rank", rank)
                .param("source", blankToNull(request.sourceCode())).param("key", key).param("hash", hash).update();
        event(a, "TASTING_REGISTERED", registrationId, "'status',:status,'eventId',:eventId,'sourceCode',:source", Map.of("status", status, "eventId", id.toString(), "source", Objects.toString(request.sourceCode(), "")));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", registrationId.toString()); result.put("status", status); result.put("waitlistRank", rank);
        result.put("message", status.equals("CONFIRMED") ? "报名已确认" : "名额已满，已进入候补队列");
        return result;
    }

    @PostMapping("/tasting-registrations/{id}/cancel")
    @Transactional
    Map<String, Object> cancelRegistration(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireCustomer();
        var row = jdbc.sql("""
                SELECT r.event_id::text,r.status,r.party_size FROM tasting_registration r
                WHERE r.id=:id AND r.tenant_id=:t::uuid AND r.customer_id=:c::uuid
                  AND r.status IN ('CONFIRMED','WAITLISTED') FOR UPDATE
                """).param("id", id).param("t", a.tenantId()).param("c", a.actorId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "REGISTRATION_NOT_CANCELLABLE", "报名不存在或当前状态不能取消"));
        UUID eventId = UUID.fromString((String) row.get("event_id"));
        jdbc.sql("SELECT id FROM tasting_event WHERE id=:id FOR UPDATE").param("id", eventId).query(String.class).single();
        jdbc.sql("UPDATE tasting_registration SET status='CANCELLED',cancelled_at=now(),updated_at=now() WHERE id=:id")
                .param("id", id).update();
        int promoted = 0;
        if ("CONFIRMED".equals(row.get("status"))) {
            jdbc.sql("UPDATE tasting_event SET reserved=reserved-:size,revision=revision+1,updated_at=now() WHERE id=:id AND reserved>=:size")
                    .param("size", row.get("party_size")).param("id", eventId).update();
            promoted = promoteWaitlist(a, eventId);
        }
        event(a, "TASTING_REGISTRATION_CANCELLED", id, "'eventId',:eventId,'promoted',:promoted", Map.of("eventId", eventId.toString(), "promoted", promoted));
        return Map.of("id", id.toString(), "status", "CANCELLED", "promoted", promoted);
    }

    @GetMapping("/merchant/tasting-events")
    List<Map<String, Object>> merchantEvents() {
        ActorPrincipal a = actors.requireMerchant();
        return jdbc.sql("""
                SELECT e.id::text,e.title,e.description,e.starts_at,e.ends_at,e.capacity,e.reserved,e.waitlist_enabled,
                       e.status,e.revision,e.created_at,
                       count(r.id) FILTER (WHERE r.status IN ('CONFIRMED','WAITLISTED','CHECKED_IN')) registrations,
                       count(r.id) FILTER (WHERE r.status='WAITLISTED') waitlisted,
                       coalesce(sum(r.party_size) FILTER (WHERE r.status='CHECKED_IN'),0) checked_in_people
                FROM tasting_event e LEFT JOIN tasting_registration r ON r.event_id=e.id AND r.tenant_id=e.tenant_id
                WHERE e.tenant_id=:t::uuid AND e.store_id=:s::uuid GROUP BY e.id ORDER BY e.starts_at DESC
                """).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows();
    }

    @PostMapping("/merchant/tasting-events")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> create(@Valid @RequestBody CreateEvent request) {
        ActorPrincipal a = actors.requireMerchant();
        if (!request.startsAt().isAfter(Instant.now()) || !request.endsAt().isAfter(request.startsAt()))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EVENT_TIME", "活动开始时间必须在未来，结束时间必须晚于开始时间");
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO tasting_event(id,tenant_id,store_id,title,description,starts_at,ends_at,capacity,waitlist_enabled,status,created_by)
                VALUES (:id,:t::uuid,:s::uuid,:title,:description,:starts,:ends,:capacity,:waitlist,'DRAFT',:actor::uuid)
                """).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).param("title", request.title())
                .param("description", request.description()).param("starts", java.sql.Timestamp.from(request.startsAt()))
                .param("ends", java.sql.Timestamp.from(request.endsAt())).param("capacity", request.capacity())
                .param("waitlist", request.waitlistEnabled()).param("actor", a.actorId()).update();
        audit(a, "TASTING_EVENT_CREATED", id);
        return Map.of("id", id.toString(), "status", "DRAFT");
    }

    @PostMapping("/merchant/tasting-events/{id}/publish")
    @Transactional
    Map<String, Object> publish(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireOwner();
        var row = jdbc.sql("SELECT title,description FROM tasting_event WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='DRAFT' AND starts_at>now() FOR UPDATE")
                .param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "EVENT_NOT_PUBLISHABLE", "活动不存在、已发布或已经开始"));
        var review = safety.review(a, "tasting_event", id, row.get("title") + "\n" + row.get("description"));
        if (!review.publicAllowed()) throw new ApiException(HttpStatus.CONFLICT, "EVENT_REVIEW_REQUIRED", "活动内容需人工复核：" + String.join("；", review.reasons()));
        jdbc.sql("UPDATE tasting_event SET status='PUBLISHED',approved_by=:actor::uuid,revision=revision+1,updated_at=now() WHERE id=:id")
                .param("actor", a.actorId()).param("id", id).update();
        audit(a, "TASTING_EVENT_PUBLISHED", id);
        return Map.of("id", id.toString(), "status", "PUBLISHED");
    }

    @PostMapping("/merchant/tasting-events/{id}/cancel")
    @Transactional
    Map<String, Object> cancelEvent(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireOwner();
        int changed = jdbc.sql("UPDATE tasting_event SET status='CANCELLED',reserved=0,revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status IN ('DRAFT','PUBLISHED')")
                .param("id", id).param("t", a.tenantId()).param("s", a.storeId()).update();
        if (changed != 1) throw new ApiException(HttpStatus.CONFLICT, "EVENT_NOT_CANCELLABLE", "活动不存在或当前状态不能取消");
        int registrations = jdbc.sql("UPDATE tasting_registration SET status='CANCELLED',cancelled_at=now(),updated_at=now() WHERE event_id=:id AND status IN ('CONFIRMED','WAITLISTED')")
                .param("id", id).update();
        audit(a, "TASTING_EVENT_CANCELLED", id);
        return Map.of("id", id.toString(), "status", "CANCELLED", "cancelledRegistrations", registrations);
    }

    @GetMapping("/merchant/tasting-events/{id}/registrations")
    List<Map<String, Object>> registrations(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireMerchant();
        return jdbc.sql("""
                SELECT r.id::text,r.status,r.party_size,r.waitlist_rank,r.source_code,r.created_at,r.checked_in_at,u.display_name customer_name
                FROM tasting_registration r JOIN platform_user u ON u.id=r.customer_id
                WHERE r.event_id=:id AND r.tenant_id=:t::uuid AND r.store_id=:s::uuid
                ORDER BY CASE r.status WHEN 'CONFIRMED' THEN 0 WHEN 'WAITLISTED' THEN 1 WHEN 'CHECKED_IN' THEN 2 ELSE 3 END,r.waitlist_rank NULLS FIRST,r.created_at
                """).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows();
    }

    @PostMapping("/merchant/tasting-registrations/{id}/checkin")
    @Transactional
    Map<String, Object> checkin(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireMerchant();
        int changed = jdbc.sql("""
                UPDATE tasting_registration r SET status='CHECKED_IN',checked_in_by=:actor::uuid,checked_in_at=now(),updated_at=now()
                FROM tasting_event e WHERE r.id=:id AND r.event_id=e.id AND r.tenant_id=:t::uuid AND r.store_id=:s::uuid
                  AND r.status='CONFIRMED' AND now() BETWEEN e.starts_at-interval '4 hours' AND e.ends_at+interval '4 hours'
                """).param("actor", a.actorId()).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).update();
        if (changed != 1) throw new ApiException(HttpStatus.CONFLICT, "REGISTRATION_NOT_CHECKABLE", "报名不存在、未确认或不在核销时段");
        event(a, "TASTING_CHECKED_IN", id, "'registrationId',:registrationId", Map.of("registrationId", id.toString()));
        return Map.of("id", id.toString(), "status", "CHECKED_IN");
    }

    private int promoteWaitlist(ActorPrincipal actor, UUID eventId) {
        var event = jdbc.sql("SELECT capacity,reserved,status FROM tasting_event WHERE id=:id FOR UPDATE")
                .param("id", eventId).query().singleRow();
        if (!"PUBLISHED".equals(event.get("status"))) return 0;
        int remaining = ((Number) event.get("capacity")).intValue() - ((Number) event.get("reserved")).intValue();
        int promoted = 0;
        for (var candidate : jdbc.sql("SELECT id::text,party_size,customer_id::text FROM tasting_registration WHERE event_id=:id AND status='WAITLISTED' ORDER BY waitlist_rank FOR UPDATE")
                .param("id", eventId).query().listOfRows()) {
            int size = ((Number) candidate.get("party_size")).intValue();
            if (size > remaining) break;
            UUID registrationId = UUID.fromString((String) candidate.get("id"));
            jdbc.sql("UPDATE tasting_registration SET status='CONFIRMED',waitlist_rank=NULL,updated_at=now() WHERE id=:id")
                    .param("id", registrationId).update();
            jdbc.sql("UPDATE tasting_event SET reserved=reserved+:size,revision=revision+1,updated_at=now() WHERE id=:id")
                    .param("size", size).param("id", eventId).update();
            jdbc.sql("""
                    INSERT INTO outbox_event(tenant_id,aggregate_type,aggregate_id,event_type,payload)
                    VALUES (:t::uuid,'TASTING_REGISTRATION',:registration,'TASTING_WAITLIST_PROMOTED',
                            jsonb_build_object('registrationId',:registration::text,'eventId',:event::text,'customerId',:customer))
                    """).param("t", actor.tenantId()).param("registration", registrationId).param("event", eventId)
                    .param("customer", candidate.get("customer_id")).update();
            remaining -= size; promoted++;
        }
        return promoted;
    }

    private Map<String, Object> registrationResult(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", row.get("id")); result.put("status", row.get("status")); result.put("waitlistRank", row.get("waitlist_rank"));
        result.put("idempotentReplay", true); return result;
    }

    private void audit(ActorPrincipal a, String action, UUID id) {
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id) VALUES (:t::uuid,:a::uuid,:action,'tasting_event',:id)")
                .param("t", a.tenantId()).param("a", a.actorId()).param("action", action).param("id", id.toString()).update();
    }

    private void event(ActorPrincipal a, String type, UUID id, String attributesSql, Map<String, Object> values) {
        var spec = jdbc.sql("INSERT INTO business_event(tenant_id,store_id,actor_id,event_type,resource_type,resource_id,attributes) VALUES (:t::uuid,:s::uuid,:a::uuid,:type,'tasting',:id,jsonb_build_object(" + attributesSql + "))")
                .param("t", a.tenantId()).param("s", a.storeId()).param("a", a.actorId()).param("type", type).param("id", id);
        for (var item : values.entrySet()) spec = spec.param(item.getKey(), item.getValue());
        spec.update();
    }

    private String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }

    public record CreateEvent(@NotBlank @Size(max = 120) String title,
                              @NotNull @Size(max = 2000) String description,
                              @NotNull Instant startsAt,
                              @NotNull Instant endsAt,
                              @Min(1) @Max(200) int capacity,
                              boolean waitlistEnabled) {}
    public record RegisterRequest(@Min(1) @Max(8) int partySize,
                                  @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String sourceCode) {}
}
