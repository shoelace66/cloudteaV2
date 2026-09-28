package com.cloudtea.booking;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.marketing.MarketingAttributionService;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final MarketingAttributionService attribution;

    public BookingController(JdbcClient jdbc, ActorContext actors,MarketingAttributionService attribution) { this.jdbc = jdbc; this.actors = actors;this.attribution=attribution; }

    @GetMapping("/slots")
    List<Map<String, Object>> slots() {
        ActorPrincipal actor = actors.require();
        return jdbc.sql("""
                SELECT id::text, starts_at, ends_at, capacity, (capacity-reserved) remaining
                FROM booking_slot WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid
                  AND status='OPEN' AND starts_at > now() ORDER BY starts_at LIMIT 20
                """).param("tenant", actor.tenantId()).param("store", actor.storeId()).query().listOfRows();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> create(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 80) String idempotencyKey,
                               @Valid @RequestBody CreateBooking request) {
        ActorPrincipal actor = actors.require();
        UUID slotId = parseUuid(request.slotId());
        String requestHash = sha256(slotId + ":" + request.partySize()+(request.marketingTouchId()==null?"":":"+request.marketingTouchId()));
        jdbc.sql("SELECT 1 AS locked FROM (SELECT pg_advisory_xact_lock(hashtext(:key))) lock")
                .param("key", actor.tenantId() + ":" + actor.actorId() + ":booking:" + idempotencyKey)
                .query(Integer.class).single();
        var existing = jdbc.sql("SELECT id::text, status, request_hash FROM booking WHERE tenant_id=:tenant::uuid AND customer_id=:actor::uuid AND idempotency_key=:key")
                .param("tenant", actor.tenantId()).param("actor", actor.actorId()).param("key", idempotencyKey)
                .query().listOfRows().stream().findFirst();
        if (existing.isPresent()) {
            if (!requestHash.equals(existing.get().get("request_hash"))) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同幂等键对应了不同预约请求");
            }
            return Map.of("id", existing.get().get("id"), "status", existing.get().get("status"));
        }

        attribution.validate(actor,request.marketingTouchId(),"BOOKING",List.of());
        int changed = jdbc.sql("""
                UPDATE booking_slot SET reserved=reserved+:size, revision=revision+1
                WHERE id=:slot::uuid AND tenant_id=:tenant::uuid AND store_id=:store::uuid
                  AND status='OPEN' AND starts_at > now() AND capacity-reserved >= :size
                """).param("size", request.partySize()).param("slot", slotId)
                .param("tenant", actor.tenantId()).param("store", actor.storeId()).update();
        if (changed != 1) throw new ApiException(HttpStatus.CONFLICT, "SLOT_FULL", "该时段已满或不可预约");

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO booking(id,tenant_id,store_id,slot_id,customer_id,party_size,status,idempotency_key,request_hash)
                VALUES (:id,:tenant::uuid,:store::uuid,:slot::uuid,:actor::uuid,:size,'CONFIRMED',:key,:hash)
                """).param("id", id).param("tenant", actor.tenantId()).param("store", actor.storeId())
                .param("slot", slotId).param("actor", actor.actorId()).param("size", request.partySize())
                .param("key", idempotencyKey).param("hash", requestHash).update();
        attribution.conversion(actor,request.marketingTouchId(),"BOOKING",id);
        return Map.of("id", id.toString(), "status", "CONFIRMED");
    }

    @PostMapping("/{id}/cancel")
    @Transactional
    Map<String,Object> cancel(@PathVariable UUID id) {
        ActorPrincipal actor=actors.require();
        var booking=jdbc.sql("""
                UPDATE booking SET status='CANCELLED',cancelled_at=now(),updated_at=now()
                WHERE id=:id AND tenant_id=:tenant::uuid AND customer_id=:actor::uuid AND status='CONFIRMED'
                RETURNING slot_id::text,party_size
                """).param("id",id).param("tenant",actor.tenantId()).param("actor",actor.actorId())
                .query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"BOOKING_NOT_CANCELLABLE","预约不存在或当前状态不能取消"));
        jdbc.sql("UPDATE booking_slot SET reserved=reserved-:size,revision=revision+1 WHERE id=:slot::uuid AND tenant_id=:tenant::uuid AND reserved>=:size")
                .param("size",booking.get("party_size")).param("slot",booking.get("slot_id")).param("tenant",actor.tenantId()).update();
        return Map.of("id",id.toString(),"status","CANCELLED");
    }

    @GetMapping("/merchant")
    List<Map<String,Object>> merchantBookings(){
        ActorPrincipal actor=actors.requireMerchant();
        return jdbc.sql("""
                SELECT b.id::text,b.status,b.party_size,b.created_at,b.updated_at,b.checked_in_at,
                       s.starts_at,s.ends_at,u.display_name customer_name
                FROM booking b JOIN booking_slot s ON s.id=b.slot_id AND s.tenant_id=b.tenant_id
                JOIN platform_user u ON u.id=b.customer_id
                WHERE b.tenant_id=:tenant::uuid AND b.store_id=:store::uuid ORDER BY s.starts_at DESC LIMIT 100
                """).param("tenant",actor.tenantId()).param("store",actor.storeId()).query().listOfRows();
    }

    @PostMapping("/{id}/checkin")
    @Transactional
    Map<String,Object> checkin(@PathVariable UUID id){
        ActorPrincipal actor=actors.requireMerchant();
        int changed=jdbc.sql("""
                UPDATE booking SET status='CHECKED_IN',checked_in_at=now(),checked_in_by=:actor::uuid,updated_at=now()
                WHERE id=:id AND tenant_id=:tenant::uuid AND store_id=:store::uuid AND status='CONFIRMED'
                  AND EXISTS(SELECT 1 FROM booking_slot s WHERE s.id=booking.slot_id AND now() BETWEEN s.starts_at-interval '4 hours' AND s.ends_at+interval '4 hours')
                """).param("actor",actor.actorId()).param("id",id).param("tenant",actor.tenantId()).param("store",actor.storeId()).update();
        if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"BOOKING_NOT_CHECKABLE","预约不存在、已核销或不在允许核销时段");
        jdbc.sql("INSERT INTO business_event(tenant_id,store_id,actor_id,event_type,resource_type,resource_id) VALUES (:tenant::uuid,:store::uuid,:actor::uuid,'BOOKING_CHECKED_IN','booking',:id)")
                .param("tenant",actor.tenantId()).param("store",actor.storeId()).param("actor",actor.actorId()).param("id",id).update();
        return Map.of("id",id.toString(),"status","CHECKED_IN");
    }

    public record CreateBooking(@NotBlank @Pattern(regexp = "[0-9a-fA-F-]{36}") String slotId,
                                @Min(1) @Max(8) int partySize,UUID marketingTouchId) {}

    @PostMapping("/slots")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> createSlot(@Valid @RequestBody SlotRequest request) {
        var a=actors.requireMerchant();
        if(!request.startsAt().isAfter(java.time.Instant.now()) || !request.endsAt().isAfter(request.startsAt()) || request.endsAt().isAfter(request.startsAt().plusSeconds(86400)))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_SLOT_TIME","请选择未来的时段，结束时间应晚于开始且相差不超过一天");
        UUID id=UUID.randomUUID();
        jdbc.sql("INSERT INTO booking_slot(id,tenant_id,store_id,starts_at,ends_at,capacity,status) VALUES (:id,:t::uuid,:s::uuid,:start,:end,:capacity,'OPEN')")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("start",java.sql.Timestamp.from(request.startsAt())).param("end",java.sql.Timestamp.from(request.endsAt())).param("capacity",request.capacity()).update();
        return Map.of("id",id.toString(),"status","OPEN");
    }
    public record SlotRequest(@jakarta.validation.constraints.NotNull java.time.Instant startsAt,@jakarta.validation.constraints.NotNull java.time.Instant endsAt,@Min(1)@Max(100) int capacity) {}

    private UUID parseUuid(String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ex) { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", "slotId 必须是 UUID"); }
    }

    private String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
}
