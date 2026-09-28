package com.cloudtea.merchantworkflow;

import com.cloudtea.marketing.PosterRenderer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.actuate.health.*;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.util.*;

@Component("merchantWorkflow")
public class WorkflowHealthIndicator implements HealthIndicator {
    private final WorkflowConfiguration config;private final PosterRenderer renderer;
    public WorkflowHealthIndicator(WorkflowConfiguration config,PosterRenderer renderer,WorkflowRepository db,MeterRegistry registry){
        this.config=config;this.renderer=renderer;
        for(String status:List.of("PENDING","RUNNING","SUCCEEDED","FAILED","CANCELLED"))
            Gauge.builder("cloudtea.workflow.steps",db,r->r.jdbc.sql("SELECT count(*) FROM merchant_workflow_step WHERE status=:status").param("status",status).query(Long.class).single()).tag("status",status).register(registry);
        for(String kind:List.of("MODEL","TEMPLATE","LOCAL"))for(String status:List.of("SUCCEEDED","FAILED","DISCARDED"))
            Gauge.builder("cloudtea.workflow.attempts",db,r->r.jdbc.sql("SELECT count(*) FROM merchant_workflow_attempt WHERE kind=:kind AND status=:status").param("kind",kind).param("status",status).query(Long.class).single()).tag("kind",kind).tag("status",status).register(registry);
        Gauge.builder("cloudtea.workflow.oldest.wait.seconds",db,r->r.jdbc.sql("SELECT coalesce(extract(epoch FROM now()-min(created_at)),0) FROM merchant_workflow_step WHERE status='PENDING'").query(Double.class).single()).register(registry);
        Gauge.builder("cloudtea.workflow.timeouts",db,r->r.jdbc.sql("SELECT count(*) FROM merchant_workflow_attempt WHERE error_code IN ('MODEL_TIMEOUT','LEASE_EXPIRED')").query(Long.class).single()).register(registry);
        Gauge.builder("cloudtea.workflow.template.creatives",db,r->r.jdbc.sql("SELECT count(*) FROM campaign_creative WHERE generation_mode='TEMPLATE'").query(Long.class).single()).register(registry);
        Gauge.builder("cloudtea.workflow.render.failures",db,r->r.jdbc.sql("SELECT count(*) FROM merchant_workflow_step WHERE step_key LIKE 'RENDER_ASSETS:%' AND status='FAILED'").query(Long.class).single()).register(registry);
    }
    @Override public Health health(){
        if(!config.enabled()&&!config.publicEnabled())return Health.up().withDetail("enabled",false).build();
        try {
            Path root=Path.of(config.assetDirectory()).toAbsolutePath().normalize();Files.createDirectories(root);
            Path probe=Files.createTempFile(root,"health-",".tmp");
            try{Files.write(probe,new byte[]{1});if(Files.readAllBytes(probe).length!=1)throw new java.io.IOException("Storage probe failed");}finally{Files.deleteIfExists(probe);}
            String hash=renderer.fontFingerprint();
            if(config.publicEnabled()&&config.signingKey().getBytes(java.nio.charset.StandardCharsets.UTF_8).length<32)
                return Health.down().withDetail("reason","MARKETING_SIGNING_UNAVAILABLE").build();
            return Health.up().withDetail("storage","READ_WRITE").withDetail("fontSha256",hash).withDetail("workerEnabled",config.workerEnabled()).build();
        }catch(Exception ex){return Health.down().withDetail("reason","FONT_OR_STORAGE_UNAVAILABLE").build();}
    }
}
