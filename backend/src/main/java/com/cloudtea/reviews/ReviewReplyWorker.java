package com.cloudtea.reviews;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.UUID;
import java.util.concurrent.*;

@Component
public class ReviewReplyWorker {
    private static final Logger log=LoggerFactory.getLogger(ReviewReplyWorker.class);
    private final ReviewReplyService service;
    private final ReviewReplyGateway gateway;
    private final boolean enabled;
    private final Semaphore slots;
    private final ExecutorService workers;
    public ReviewReplyWorker(ReviewReplyService service,ReviewReplyGateway gateway,
                             @Value("${cloudtea.reviews.worker-enabled:true}") boolean enabled,
                             @Value("${cloudtea.reviews.concurrency:2}") int concurrency) {
        this.service=service;this.gateway=gateway;this.enabled=enabled;
        int count=Math.max(1,Math.min(8,concurrency));slots=new Semaphore(count);
        workers=Executors.newFixedThreadPool(count,Thread.ofPlatform().name("review-reply-",0).factory());
    }
    @Scheduled(fixedDelay=1000,initialDelay=3000)
    public void tick() {
        if(!enabled||!slots.tryAcquire())return;
        try {
            var claim=service.claim(null);
            if(claim.isEmpty()){slots.release();return;}
            workers.submit(()->{try{execute(claim.get());}catch(RuntimeException ex){log.warn("Review reply task will recover after its lease: {}",ex.getClass().getSimpleName());}finally{slots.release();}});
        }catch(RuntimeException ex){slots.release();log.warn("Review reply queue unavailable: {}",ex.getClass().getSimpleName());}
    }
    /** Deterministic tests use the same claim, model and completion path as the scheduler. */
    boolean executeOne(UUID review) { var claim=service.claim(review);claim.ifPresent(this::execute);return claim.isPresent(); }
    private void execute(ReviewReplyService.Claim claim) {
        ReviewReplyGateway.GeneratedReply result=null;ReviewReplyGateway.Failure failure=null;
        try {
            result=gateway.generate(claim.rating(),claim.review(),claim.products());
            CompatibleReviewReplyGateway.validate(result.content());
        } catch(ReviewReplyGateway.Failure ex){failure=ex;}
        catch(RuntimeException ex){failure=new ReviewReplyGateway.Failure("生成回复暂时失败，请人工回复或重试",false);}
        service.finish(claim,result,failure);
    }
    @PreDestroy public void shutdown() { workers.shutdownNow(); }
}
