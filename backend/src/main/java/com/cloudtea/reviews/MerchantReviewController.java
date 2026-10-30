package com.cloudtea.reviews;

import com.cloudtea.identity.ActorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merchant")
public class MerchantReviewController {
    private final ActorContext actors;
    private final ReviewReplyService service;
    public MerchantReviewController(ActorContext actors,ReviewReplyService service) { this.actors=actors;this.service=service; }
    @GetMapping("/reviews") public Map<String,Object> list(@RequestParam(defaultValue="ALL") String filter,@RequestParam(defaultValue="1") int page) {
        return service.list(actors.requireMerchant(),filter,page);
    }
    @GetMapping("/review-reply-policy") public Map<String,Object> policy() { return service.policy(actors.requireMerchant()); }
    public record PolicyRequest(@NotNull Boolean enabled,@NotNull @Min(0) Long revision) {}
    @PutMapping("/review-reply-policy") @Transactional
    public Map<String,Object> policy(@Valid @RequestBody PolicyRequest body) { return service.setPolicy(actors.requireOwner(),body.enabled(),body.revision()); }
    public record ReplyRequest(@NotBlank @Size(max=1000) String content,@NotNull @Min(0) Long revision) {}
    @PutMapping("/reviews/{id}/reply") @Transactional
    public Map<String,Object> reply(@PathVariable UUID id,@Valid @RequestBody ReplyRequest body) {
        return service.manual(actors.requireMerchant(),id,body.content(),body.revision());
    }
    @PostMapping("/reviews/{id}/retry") @Transactional
    public Map<String,Object> retry(@PathVariable UUID id) { service.retry(actors.requireMerchant(),id);return Map.of("status","QUEUED"); }
}
