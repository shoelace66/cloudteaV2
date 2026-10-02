package com.cloudtea.customeragent;

import com.cloudtea.identity.ActorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/customer-agent")
public class CustomerAgentController {
    private final ActorContext actors;
    private final CustomerAgentService service;
    private final AgentActionService actions;
    public CustomerAgentController(ActorContext actors,CustomerAgentService service,AgentActionService actions){this.actors=actors;this.service=service;this.actions=actions;}
    @GetMapping("/conversations") public Object list(){return service.conversations(actors.requireCustomer());}
    @PostMapping("/conversations") public Object create(){return service.createConversation(actors.requireCustomer());}
    @GetMapping("/conversations/{id}") public Object conversation(@PathVariable UUID id){return service.conversation(actors.requireCustomer(),id);}
    @DeleteMapping("/conversations/{id}") public Object delete(@PathVariable UUID id){return service.deleteConversation(actors.requireCustomer(),id);}
    @PostMapping("/conversations/{id}/runs") public Object start(@PathVariable UUID id,@Valid @RequestBody RunRequest body){return service.start(actors.requireCustomer(),id,body);}
    @GetMapping("/runs/{id}") public Object run(@PathVariable UUID id){return service.view(actors.requireCustomer(),id);}
    @PostMapping("/runs/{id}/cancel") public Object cancel(@PathVariable UUID id){return service.cancel(actors.requireCustomer(),id);}
    @PostMapping("/actions/{id}/confirm") public Object confirm(@PathVariable UUID id){var result=actions.decide(actors.requireCustomer(),id,true);if(!"CONFIRMED".equals(result.get("status")))throw AgentRepository.conflict("ACTION_NOT_CONFIRMABLE","操作已取消或过期，请重新发起");return result;}
    @PostMapping("/actions/{id}/dismiss") public Object dismiss(@PathVariable UUID id){return actions.decide(actors.requireCustomer(),id,false);}
    @PostMapping("/conversations/{id}/handoff") public Object handoff(@PathVariable UUID id,@Valid @RequestBody HandoffRequest body){return actions.manualHandoff(actors.requireCustomer(),id,body.subject(),body.description());}
    public record PageContext(@NotBlank @Pattern(regexp="(?:pages/)?(?:home|store|gift|promotion|guide|cabinet|profile|booking|tasting-events|orders|preferences|tickets|product|account-link|cart|recognize|addresses|coupons|complaints|personal|favorites|history|points|membership)(?:/index)?") String page,
                              @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String skuId){}
    public record RunRequest(@NotNull UUID clientMessageId,@NotBlank @Size(max=2000) String text,@Valid PageContext pageContext,Boolean rememberRequested){}
    public record HandoffRequest(@NotBlank @Size(max=160) String subject,@NotBlank @Size(max=2000) String description){}
}
