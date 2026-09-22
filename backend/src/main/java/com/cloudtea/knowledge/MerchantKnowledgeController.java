package com.cloudtea.knowledge;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merchant/knowledge")
public class MerchantKnowledgeController {
    private final KnowledgeService knowledge; private final ActorContext actors;
    public MerchantKnowledgeController(KnowledgeService knowledge,ActorContext actors){this.knowledge=knowledge;this.actors=actors;}
    @GetMapping List<Map<String,Object>> list(){return knowledge.documents(actors.requireMerchant());}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) Map<String,Object> create(@Valid @RequestBody DocumentRequest r){return knowledge.create(actors.requireMerchant(),r.title(),r.visibility(),r.productId(),r.content(),r.facts());}
    @PostMapping("/{id}/versions") @ResponseStatus(HttpStatus.CREATED) Map<String,Object> revise(@PathVariable UUID id,@Valid @RequestBody RevisionRequest r){return knowledge.revise(actors.requireMerchant(),id,r.content(),r.facts());}
    @PostMapping("/{id}/versions/{version}/approve") Map<String,Object> approve(@PathVariable UUID id,@PathVariable UUID version){return knowledge.approve(actors.requireMerchant(),id,version);}
    @PostMapping("/{id}/versions/{version}/publish") Map<String,Object> publish(@PathVariable UUID id,@PathVariable UUID version){return knowledge.publish(actors.requireOwner(),id,version);}
    @PostMapping("/{id}/withdraw") Map<String,Object> withdraw(@PathVariable UUID id){return knowledge.withdraw(actors.requireOwner(),id);}
    public record DocumentRequest(@NotBlank @Size(max=200)String title,@Pattern(regexp="CUSTOMER_PUBLIC|STAFF_ONLY")String visibility,String productId,@NotBlank @Size(max=20000)String content,Map<String,Object> facts){}
    public record RevisionRequest(@NotBlank @Size(max=20000)String content,Map<String,Object> facts){}
}
