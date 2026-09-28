package com.cloudtea.merchantworkflow;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.marketing.MarketingMediaService;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowDtos.*;

@RestController
@RequestMapping("/api/v1/merchant/workflows")
public class MerchantWorkflowController {
    private final ActorContext actors;private final WorkflowApplicationService service;private final MarketingMediaService media;private final WorkflowPolicy policy;
    public MerchantWorkflowController(ActorContext actors,WorkflowApplicationService service,MarketingMediaService media,WorkflowPolicy policy){this.actors=actors;this.service=service;this.media=media;this.policy=policy;}
    @GetMapping("/templates") Map<String,Object> templates(){actors.requireMerchant();return service.templates();}
    @GetMapping("/runs") Map<String,Object> list(@RequestParam(required=false)String status,@RequestParam(defaultValue="20")int limit,@RequestParam(required=false)String cursor){return service.list(actors.requireMerchant(),status,limit,cursor);}
    @GetMapping("/runs/{id}") Map<String,Object> get(@PathVariable UUID id){return service.get(actors.requireMerchant(),id);}
    @PostMapping("/runs") ResponseEntity<?> create(@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody CreateRun request){return response(service.create(actors.requireMerchant(),key,request));}
    @PatchMapping("/runs/{id}/draft") ResponseEntity<?> draft(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody DraftCommand request){return response(service.draft(actors.requireMerchant(),id,key,request));}
    @PostMapping("/runs/{id}/extract") ResponseEntity<?> extract(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RevisionCommand request){return response(service.enqueue(actors.requireMerchant(),id,key,request,"EXTRACT_SOURCE",null));}
    @PostMapping("/runs/{id}/prepare") ResponseEntity<?> prepare(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RevisionCommand request){return response(service.enqueue(actors.requireMerchant(),id,key,request,"SAVE_DRAFTS",null));}
    @PostMapping("/runs/{id}/channels/{channel}/generate") ResponseEntity<?> generate(@PathVariable UUID id,@PathVariable Channel channel,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RevisionCommand request){return response(service.enqueue(actors.requireMerchant(),id,key,request,"GENERATE_COPY",channel));}
    @PostMapping("/runs/{id}/creatives/{channel}") ResponseEntity<?> manual(@PathVariable UUID id,@PathVariable Channel channel,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody CreativeCommand request){return response(service.manual(actors.requireMerchant(),id,key,channel,request));}
    @PostMapping("/runs/{id}/submit") ResponseEntity<?> submit(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody SubmitCommand request){return response(service.submit(actors.requireMerchant(),id,key,request));}
    @PostMapping("/runs/{id}/review") ResponseEntity<?> review(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ReviewCommand request){return response(service.review(actors.requireOwner(),id,key,request));}
    @PostMapping("/runs/{id}/retry") ResponseEntity<?> retry(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RetryCommand request){return response(service.retry(actors.requireMerchant(),id,key,request));}
    @PostMapping("/runs/{id}/cancel") ResponseEntity<?> cancel(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody CancelCommand request){return response(service.cancel(actors.requireMerchant(),id,key,request));}
    @PostMapping("/runs/{id}/revisions") ResponseEntity<?> revision(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RevisionCommand request){return response(service.revision(actors.requireMerchant(),id,key,request));}
    @PostMapping("/runs/{id}/refresh-source") ResponseEntity<?> refresh(@PathVariable UUID id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RevisionCommand request){return response(service.refresh(actors.requireMerchant(),id,key,request));}
    @PostMapping(value="/source-files",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> source(@RequestHeader("Idempotency-Key")String key,@RequestParam MultipartFile file)throws IOException{var a=actors.requireMerchant();policy.enabled();return response(media.uploadSource(a,key,file));}
    @GetMapping("/source-files/{id}/content") ResponseEntity<byte[]> source(@PathVariable UUID id){var a=actors.requireMerchant();policy.enabled();return file(media.source(a,id));}
    public static ResponseEntity<?> response(WorkflowRepository.CommandResult result){return ResponseEntity.status(result.status()).header("Idempotent-Replay",Boolean.toString(result.replay())).cacheControl(CacheControl.noStore()).body(result.body());}
    public static ResponseEntity<byte[]> file(MarketingMediaService.FileContent file){return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mediaType())).cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.name(),StandardCharsets.UTF_8).build().toString()).body(file.bytes());}
}
