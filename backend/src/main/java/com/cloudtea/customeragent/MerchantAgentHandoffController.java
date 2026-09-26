package com.cloudtea.customeragent;

import com.cloudtea.identity.ActorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merchant/agent-handoffs")
public class MerchantAgentHandoffController {
    private final ActorContext actors;private final AgentActionService service;
    public MerchantAgentHandoffController(ActorContext actors,AgentActionService service){this.actors=actors;this.service=service;}
    @GetMapping public Object list(){return service.merchantHandoffs(actors.requireMerchant());}
    @PostMapping("/{id}/reply") public Object reply(@PathVariable UUID id,@Valid @RequestBody ReplyRequest body){return service.reply(actors.requireMerchant(),id,body.clientMessageId(),body.text(),Boolean.TRUE.equals(body.resolve()));}
    public record ReplyRequest(@NotNull UUID clientMessageId,@NotBlank @Size(max=2000) String text,Boolean resolve){}
}
