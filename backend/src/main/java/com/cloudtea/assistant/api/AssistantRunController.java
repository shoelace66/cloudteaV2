package com.cloudtea.assistant.api;

import com.cloudtea.assistant.application.AssistantRunService;
import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/assistant/runs")
public class AssistantRunController {
    private final AssistantRunService runs;
    private final JdbcClient jdbc;
    private final ActorContext actors;
    public AssistantRunController(AssistantRunService runs, JdbcClient jdbc, ActorContext actors) { this.runs = runs;this.jdbc=jdbc;this.actors=actors; }

    @PostMapping
    ResponseEntity<RunView> create(@RequestHeader("Idempotency-Key") @NotBlank String key,
                                   @Valid @RequestBody AssistantRunRequest request) {
        var created = runs.create(key, request);
        return ResponseEntity.status(created.replay() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(created.view());
    }
    @GetMapping("/{id}") RunView get(@PathVariable String id) { return runs.get(id); }
    @PostMapping("/{id}/cancel") RunView cancel(@PathVariable String id) { return runs.cancel(id); }
    @GetMapping("/{id}/evidence/{key}")
    java.util.Map<String,Object> evidence(@PathVariable java.util.UUID id,@PathVariable String key){
        ActorPrincipal actor=actors.require();
        return jdbc.sql("""
                SELECT e.evidence_key,d.title source_title,c.locator::text,c.content excerpt,v.version_no version,e.content_hash
                FROM ai_evidence e JOIN ai_run r ON r.id=e.run_id
                JOIN document d ON d.id=e.document_id AND d.active_version_id=e.version_id AND d.withdrawn_at IS NULL
                JOIN document_version v ON v.id=e.version_id AND v.status='PUBLISHED'
                JOIN knowledge_chunk c ON c.id=e.chunk_id AND c.version_id=v.id
                WHERE e.run_id=:run AND e.evidence_key=:key AND r.tenant_id=:tenant::uuid AND r.actor_id=:actor::uuid
                  AND d.visibility='CUSTOMER_PUBLIC'
                """).param("run",id).param("key",key).param("tenant",actor.tenantId()).param("actor",actor.actorId())
                .query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"EVIDENCE_NOT_AVAILABLE","引用资料已更新、撤回或不可见"));
    }
}
