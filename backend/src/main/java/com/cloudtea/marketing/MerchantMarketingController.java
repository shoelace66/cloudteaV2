package com.cloudtea.marketing;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.merchantworkflow.WorkflowPolicy;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.merchantworkflow.WorkflowDtos.RevisionCommand;
import com.cloudtea.operations.CampaignCommandService;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.UUID;
import java.time.Instant;
import static com.cloudtea.merchantworkflow.MerchantWorkflowController.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.invalid;

@RestController
@RequestMapping("/api/v1/merchant/marketing")
public class MerchantMarketingController {
    private final ActorContext actors;private final WorkflowPolicy policy;private final MarketingMediaService media;
    private final WorkflowRepository db;private final CampaignCommandService campaigns;private final MarketingReleaseService releases;private final MarketingMetricsService metrics;
    public MerchantMarketingController(ActorContext actors,WorkflowPolicy policy,MarketingMediaService media,WorkflowRepository db,CampaignCommandService campaigns,MarketingReleaseService releases,MarketingMetricsService metrics){
        this.actors=actors;this.policy=policy;this.media=media;this.db=db;this.campaigns=campaigns;this.releases=releases;this.metrics=metrics;
    }
    @PostMapping(value="/assets",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> upload(@RequestHeader("Idempotency-Key")String key,@RequestParam(defaultValue="PRODUCT_IMAGE")String kind,@RequestParam MultipartFile file)throws IOException {
        var a=actors.requireMerchant();policy.enabled();if(!kind.equals("PRODUCT_IMAGE"))throw invalid("只允许上传商品实拍图片");return response(media.uploadImage(a,key,file));
    }
    @GetMapping("/assets/{id}/content") ResponseEntity<byte[]> image(@PathVariable UUID id){var a=actors.requireMerchant();policy.enabled();return file(media.image(a,id));}
    @GetMapping("/releases/{id}/export") ResponseEntity<byte[]> export(@PathVariable UUID id,@RequestParam String channel,@RequestParam(defaultValue="zip")String format){var a=actors.requireMerchant();policy.enabled();return file(releases.export(a,id,channel,format));}
    @PostMapping("/campaigns/{id}/end") ResponseEntity<?> end(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RevisionCommand request){
        var a=actors.requireOwner();policy.enabled();return response(db.command(a,"END_CAMPAIGN",id,key,request,200,()->campaigns.end(a,id,request.expectedRevision(),true)));
    }
    @GetMapping("/campaigns/{id}/metrics") ResponseEntity<?> metrics(@PathVariable UUID id,@RequestParam Instant from,@RequestParam Instant to,@RequestParam(defaultValue="Asia/Shanghai")String timezone){
        var a=actors.requireOwner();policy.enabled();return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(metrics.metrics(a,id,from,to,timezone));
    }
}
