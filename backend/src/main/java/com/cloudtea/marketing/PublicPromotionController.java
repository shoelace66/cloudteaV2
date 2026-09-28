package com.cloudtea.marketing;

import com.cloudtea.identity.ActorContext;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.cloudtea.merchantworkflow.MerchantWorkflowController.response;

@RestController
public class PublicPromotionController {
    private final PublicPromotionService promotions;private final MarketingAttributionService attribution;private final ActorContext actors;
    public PublicPromotionController(PublicPromotionService promotions,MarketingAttributionService attribution,ActorContext actors){this.promotions=promotions;this.attribution=attribution;this.actors=actors;}
    @GetMapping("/api/v1/public/promotions") ResponseEntity<?> list(@RequestParam UUID storeId,@RequestParam(required=false)String slot){return fresh(promotions.list(storeId,slot));}
    @GetMapping("/api/v1/public/promotions/{campaign}") ResponseEntity<?> detail(@PathVariable UUID campaign,@RequestParam UUID storeId){return fresh(promotions.detail(storeId,campaign));}
    @GetMapping("/api/v1/public/promotions/{campaign}/releases/{release}/assets/{asset}")
    ResponseEntity<byte[]> image(@PathVariable UUID campaign,@PathVariable UUID release,@PathVariable UUID asset,@RequestParam UUID storeId) {
        var file=promotions.image(storeId,campaign,release,asset);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG).header("X-Content-Type-Options","nosniff").body(file.bytes());
    }
    @PostMapping("/api/v1/public/marketing/events") ResponseEntity<?> events(@Valid @RequestBody MarketingAttributionService.Events request){return fresh(attribution.events(request));}
    @PostMapping("/api/v1/marketing/touches") ResponseEntity<?> touch(@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody MarketingAttributionService.Touch request){return response(attribution.touch(actors.requireCustomer(),key,request));}
    private ResponseEntity<?> fresh(Object body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
}
