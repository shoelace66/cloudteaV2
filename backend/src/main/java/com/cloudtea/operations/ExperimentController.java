package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class ExperimentController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final ObjectMapper json;

    public ExperimentController(JdbcClient jdbc, ActorContext actors, ObjectMapper json) {
        this.jdbc = jdbc; this.actors = actors; this.json = json;
    }

    @GetMapping("/merchant/experiments")
    List<Map<String, Object>> list() {
        ActorPrincipal a = actors.requireMerchant();
        return jdbc.sql("SELECT id::text,name,hypothesis,status,variants::text,primary_metric,starts_at,ends_at,created_at FROM experiment WHERE tenant_id=:t::uuid AND store_id=:s::uuid ORDER BY created_at DESC")
                .param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows();
    }

    @PostMapping("/merchant/experiments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> create(@Valid @RequestBody CreateExperiment request) {
        ActorPrincipal a = actors.requireOwner();
        if (request.variants().stream().distinct().count() != request.variants().size()) throw new ApiException(HttpStatus.BAD_REQUEST, "DUPLICATE_VARIANT", "实验版本名称不能重复");
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO experiment(id,tenant_id,store_id,name,hypothesis,status,variants,primary_metric,created_by) VALUES (:id,:t::uuid,:s::uuid,:name,:hypothesis,'DRAFT',CAST(:variants AS jsonb),:metric,:actor::uuid)")
                .param("id", id).param("t", a.tenantId()).param("s", a.storeId()).param("name", request.name())
                .param("hypothesis", request.hypothesis()).param("variants", write(request.variants())).param("metric", request.primaryMetric()).param("actor", a.actorId()).update();
        return Map.of("id", id.toString(), "status", "DRAFT", "variants", request.variants());
    }

    @PostMapping("/merchant/experiments/{id}/start")
    @Transactional
    Map<String, Object> start(@PathVariable UUID id) { return transition(id, "DRAFT", "RUNNING", true); }

    @PostMapping("/merchant/experiments/{id}/stop")
    @Transactional
    Map<String, Object> stop(@PathVariable UUID id) { return transition(id, "RUNNING", "STOPPED", false); }

    @GetMapping("/experiments/{id}/assignment")
    @Transactional
    Map<String, Object> assignment(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireCustomer();
        return Map.of("experimentId", id.toString(), "variant", assignedVariant(id, a), "stable", true);
    }

    @PostMapping("/experiments/{id}/events")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> recordEvent(@PathVariable UUID id,
                                    @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 80) String key,
                                    @Valid @RequestBody ExperimentEvent request) {
        ActorPrincipal a = actors.requireCustomer();
        var experiment = jdbc.sql("SELECT primary_metric FROM experiment WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='RUNNING' AND (ends_at IS NULL OR ends_at>now())")
                .param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXPERIMENT_NOT_RUNNING", "实验不存在或未运行"));
        if (request.eventType().equals("OUTCOME") && !experiment.equals(request.metricKey()))
            throw new ApiException(HttpStatus.BAD_REQUEST, "METRIC_NOT_ALLOWED", "结果事件只能记录实验预先定义的主指标");
        String hash = hex(id + ":" + request.eventType() + ":" + request.metricKey() + ":" + request.metricValue());
        var prior = jdbc.sql("SELECT id::text,variant,event_type,request_hash FROM experiment_event WHERE tenant_id=:t::uuid AND actor_id=:a::uuid AND idempotency_key=:key")
                .param("t", a.tenantId()).param("a", a.actorId()).param("key", key).query().listOfRows().stream().findFirst();
        if (prior.isPresent()) {
            if (!hash.equals(prior.get().get("request_hash"))) throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同幂等键对应了不同实验事件");
            return Map.of("id", prior.get().get("id"), "variant", prior.get().get("variant"), "eventType", prior.get().get("event_type"), "idempotentReplay", true);
        }
        String variant = assignedVariant(id, a);
        UUID eventId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO experiment_event(id,tenant_id,store_id,experiment_id,actor_id,variant,event_type,metric_key,metric_value,idempotency_key,request_hash)
                VALUES (:event,:t::uuid,:s::uuid,:experiment,:actor::uuid,:variant,:type,:metric,:value,:key,:hash)
                """).param("event", eventId).param("t", a.tenantId()).param("s", a.storeId()).param("experiment", id)
                .param("actor", a.actorId()).param("variant", variant).param("type", request.eventType())
                .param("metric", request.metricKey()).param("value", request.metricValue()).param("key", key).param("hash", hash).update();
        return Map.of("id", eventId.toString(), "variant", variant, "eventType", request.eventType());
    }

    @GetMapping("/merchant/experiments/{id}/results")
    Map<String, Object> results(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireMerchant();
        boolean exists = jdbc.sql("SELECT count(*) FROM experiment WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid")
                .param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query(Integer.class).single() == 1;
        if (!exists) throw new ApiException(HttpStatus.NOT_FOUND, "EXPERIMENT_NOT_FOUND", "实验不存在");
        var rows = jdbc.sql("""
                SELECT variant,count(DISTINCT actor_id) FILTER (WHERE event_type='EXPOSURE') exposed_users,
                       count(*) FILTER (WHERE event_type='EXPOSURE') exposures,
                       count(DISTINCT actor_id) FILTER (WHERE event_type='OUTCOME') converted_users,
                       count(*) FILTER (WHERE event_type='OUTCOME') outcomes,
                       coalesce(sum(metric_value) FILTER (WHERE event_type='OUTCOME'),0) outcome_value
                FROM experiment_event WHERE experiment_id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid
                GROUP BY variant ORDER BY variant
                """).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows();
        return Map.of("experimentId", id.toString(), "variants", rows,
                "limitations", List.of("仅展示描述性统计，不计算或宣称统计显著性", "曝光与结果由幂等业务事件记录，仍需核对样本量和观察窗口"));
    }

    private String assignedVariant(UUID id, ActorPrincipal a) {
        var exp = jdbc.sql("SELECT variants::text FROM experiment WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='RUNNING' AND (ends_at IS NULL OR ends_at>now())")
                .param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXPERIMENT_NOT_RUNNING", "实验不存在或未运行"));
        var existing = jdbc.sql("SELECT variant FROM experiment_assignment WHERE experiment_id=:id AND tenant_id=:t::uuid AND actor_id=:a::uuid")
                .param("id", id).param("t", a.tenantId()).param("a", a.actorId()).query(String.class).optional();
        if (existing.isPresent()) return existing.get();
        List<String> variants = read(exp);
        int bucket = Math.floorMod(hash(id + ":" + a.actorId()), variants.size());
        String variant = variants.get(bucket);
        jdbc.sql("INSERT INTO experiment_assignment(experiment_id,tenant_id,actor_id,variant) VALUES (:id,:t::uuid,:a::uuid,:variant) ON CONFLICT(experiment_id,actor_id) DO NOTHING")
                .param("id", id).param("t", a.tenantId()).param("a", a.actorId()).param("variant", variant).update();
        String actual = jdbc.sql("SELECT variant FROM experiment_assignment WHERE experiment_id=:id AND actor_id=:a::uuid")
                .param("id", id).param("a", a.actorId()).query(String.class).single();
        return actual;
    }

    private Map<String, Object> transition(UUID id, String from, String to, boolean starting) {
        ActorPrincipal a = actors.requireOwner();
        String time = starting ? "starts_at=now()" : "ends_at=now()";
        int changed = jdbc.sql("UPDATE experiment SET status=:to," + time + " WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status=:from")
                .param("to", to).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).param("from", from).update();
        if (changed != 1) throw new ApiException(HttpStatus.CONFLICT, "EXPERIMENT_STATE_CONFLICT", "实验状态已变化，请刷新后重试");
        return Map.of("id", id.toString(), "status", to);
    }
    private String write(Object value) { try { return json.writeValueAsString(value); } catch (Exception e) { throw new IllegalStateException(e); } }
    private List<String> read(String value) { try { return json.readValue(value, new TypeReference<>() {}); } catch (Exception e) { throw new IllegalStateException(e); } }
    private int hash(String value) { try { byte[] h = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); return java.nio.ByteBuffer.wrap(h).getInt(); } catch (Exception e) { throw new IllegalStateException(e); } }
    private String hex(String value) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); } catch (Exception e) { throw new IllegalStateException(e); } }

    public record CreateExperiment(@NotBlank @Size(max = 100) String name,
                                   @NotBlank @Size(max = 500) String hypothesis,
                                   @NotEmpty @Size(min = 2, max = 5) List<@Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String> variants,
                                   @NotBlank @Pattern(regexp = "[A-Z0-9_]{3,80}") String primaryMetric) {}
    public record ExperimentEvent(@NotBlank @Pattern(regexp = "EXPOSURE|OUTCOME") String eventType,
                                  @NotBlank @Pattern(regexp = "[A-Z0-9_]{3,80}") String metricKey,
                                  @NotNull @DecimalMin("0.0") @DecimalMax("1000000000") BigDecimal metricValue) {}
}
