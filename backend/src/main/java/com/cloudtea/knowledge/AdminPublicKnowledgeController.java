package com.cloudtea.knowledge;

import com.cloudtea.identity.ActorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/admin/public-knowledge")
public class AdminPublicKnowledgeController {
    private final KnowledgeService knowledge;
    private final ActorContext actors;
    public AdminPublicKnowledgeController(KnowledgeService knowledge,ActorContext actors){this.knowledge=knowledge;this.actors=actors;}
    @GetMapping List<Map<String,Object>> list(){return knowledge.documents(actors.requireAdmin());}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) Map<String,Object> create(@Valid @RequestBody Document r){return knowledge.create(actors.requireAdmin(),r.title(),"CUSTOMER_PUBLIC",null,r.content(),Map.of());}
    @PostMapping("/{id}/versions") Map<String,Object> revise(@PathVariable UUID id,@Valid @RequestBody Revision r){return knowledge.revise(actors.requireAdmin(),id,r.content(),Map.of());}
    @PostMapping("/{id}/versions/{version}/approve") Map<String,Object> approve(@PathVariable UUID id,@PathVariable UUID version){return knowledge.approve(actors.requireAdmin(),id,version);}
    @PostMapping("/{id}/versions/{version}/publish") Map<String,Object> publish(@PathVariable UUID id,@PathVariable UUID version){return knowledge.publish(actors.requireAdmin(),id,version);}
    @PostMapping("/{id}/withdraw") Map<String,Object> withdraw(@PathVariable UUID id){return knowledge.withdraw(actors.requireAdmin(),id);}
    public record Document(@NotBlank @Size(max=200)String title,@NotBlank @Size(max=20000)String content){}
    public record Revision(@NotBlank @Size(max=20000)String content){}
}
