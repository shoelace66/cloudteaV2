package com.cloudtea.knowledgegraph;

import com.cloudtea.identity.ActorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer-agent/memory")
public class CustomerMemoryController {
    private final ActorContext actors;
    private final CustomerKnowledgeGraphService graph;
    public CustomerMemoryController(ActorContext actors,CustomerKnowledgeGraphService graph){this.actors=actors;this.graph=graph;}

    @GetMapping
    public CustomerKnowledgeGraphService.MemoryView view(){return graph.memoryView(actors.requireCustomer());}
    @PutMapping("/policy")
    public CustomerKnowledgeGraphService.MemoryView policy(@Valid @RequestBody PolicyRequest request){return graph.setPolicy(actors.requireCustomer(),request.enabled());}
    @PostMapping("/candidates/{id}/confirm")
    public CustomerKnowledgeGraphService.MemoryCandidate confirm(@PathVariable UUID id,@Valid @RequestBody ConfirmRequest request){return graph.confirmMemory(actors.requireCustomer(),id,request.value(),request.expectedRevision());}
    @DeleteMapping("/{id}")
    public Map<String,Boolean> forget(@PathVariable UUID id){graph.forgetMemory(actors.requireCustomer(),id);return Map.of("deleted",true);}
    public record PolicyRequest(@NotNull Boolean enabled) {}
    public record ConfirmRequest(@NotNull Object value,@Min(1) long expectedRevision) {}
}
