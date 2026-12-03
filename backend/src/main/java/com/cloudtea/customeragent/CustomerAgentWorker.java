package com.cloudtea.customeragent;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static com.cloudtea.customeragent.AgentRepository.*;

/** Durable model -> tools -> observations -> model loop; no keyword route chooses the tools. */
@Component
public class CustomerAgentWorker {
    private static final Logger log=LoggerFactory.getLogger(CustomerAgentWorker.class);
    private final AgentRepository db;private final CustomerAgentService service;
    private final AgentModelGateway model;private final AgentActionService actions;private final boolean enabled;
    private final ExecutorService workers=Executors.newFixedThreadPool(2,Thread.ofPlatform().name("customer-agent-",0).factory());
    private final Semaphore slots=new Semaphore(2);
    public CustomerAgentWorker(AgentRepository db,CustomerAgentService service,AgentModelGateway model,AgentActionService actions,
            @Value("${cloudtea.customer-agent.worker-enabled:true}") boolean enabled){this.db=db;this.service=service;this.model=model;this.actions=actions;this.enabled=enabled;}
    @Scheduled(fixedDelay=500,initialDelayString="${cloudtea.customer-agent.initial-delay-ms:2000}")
    public void tick(){
        if(!enabled)return;
        actions.expirePending();
        if(!slots.tryAcquire())return;
        try{
            var row=db.claim();if(row.isEmpty()){slots.release();return;}
            workers.submit(()->{try{executeClaimed(row.get());}finally{slots.release();}});
        }catch(RuntimeException ex){slots.release();log.warn("Agent queue unavailable: {}",ex.getClass().getSimpleName());}
    }
    /** Synchronous entrypoint for integration verification; uses the same fenced path as the scheduler. */
    public void execute(UUID run){db.claimSpecific(run).ifPresent(this::executeClaimed);}
    private void executeClaimed(Map<String,Object> claimed){
        var actor=db.actor(claimed);UUID run=id(claimed,"id");long fence=((Number)claimed.get("fence")).longValue();
        try {
            if(!model.available()){service.fail(actor,run,fence,"MODEL_DISABLED");return;}
            if(!service.initialize(actor,run,fence))return;
            Set<String> allowedTools=null;
            while(true){
                var row=db.run(actor,run,false);if(!db.fenced(row,fence))return;
                if(instant(row.get("deadline_at")).isBefore(Instant.now())){service.fail(actor,run,fence,"DEADLINE_EXCEEDED");return;}
                if(((Number)row.get("model_rounds")).intValue()>=CustomerAgentService.MAX_ROUNDS || ((Number)row.get("tool_calls")).intValue()>=CustomerAgentService.MAX_TOOLS){service.fail(actor,run,fence,"AGENT_LIMIT");return;}
                var messages=service.modelMessages(actor,run,fence);if(messages.isEmpty())return;
                if(allowedTools==null){
                    allowedTools=AgentResponsePolicy.allowedTools(model,messages,db);
                    if(allowedTools.isEmpty()){
                        service.refuse(actor,run,fence,AgentResponsePolicy.REFUSAL);return;
                    }
                }
                if(instant(row.get("deadline_at")).isBefore(Instant.now())){service.fail(actor,run,fence,"DEADLINE_EXCEEDED");return;}
                var authorized=allowedTools;
                var reply=model.next(messages,AgentToolPolicy.definitions(authorized));
                if(reply.calls().stream().anyMatch(call -> AgentToolPolicy.NAMES.contains(call.name()) && !authorized.contains(call.name()))){
                    service.refuse(actor,run,fence,AgentResponsePolicy.REFUSAL);return;
                }
                if(reply.calls().stream().anyMatch(call -> AgentResponsePolicy.exposesSourceInDraft(call,messages,db.json()))){
                    service.refuse(actor,run,fence,AgentResponsePolicy.UNSAFE_ANSWER);return;
                }
                if(reply.calls().isEmpty() && (AgentResponsePolicy.exposesSource(reply.text(),"",messages,db.json())
                        || !AgentResponsePolicy.approvedAnswer(model,messages,reply.text(),db))){
                    service.refuse(actor,run,fence,AgentResponsePolicy.UNSAFE_ANSWER);return;
                }
                if(!service.round(actor,run,fence,reply))return;
            }
        }catch(CompatibleAgentModelGateway.ModelFailure ex){recordFailure(actor,run,fence,ex.getMessage());}
        catch(ApiException ex){
            // A deleted conversation is an intentional terminal state, even while a provider request is in flight.
            if(!"AGENT_RESOURCE_NOT_FOUND".equals(ex.code()))recordFailure(actor,run,fence,"AGENT_EXECUTION_FAILED");
        }
        catch(Exception ex){log.warn("Agent run {} stopped: {}",run,ex.getClass().getSimpleName());recordFailure(actor,run,fence,"AGENT_EXECUTION_FAILED");}
    }
    private void recordFailure(ActorPrincipal actor,UUID run,long fence,String code){
        try{service.fail(actor,run,fence,code);}
        catch(ApiException ex){
            // Deletion may race with the error handler itself. Never recreate a reply or retry its tools.
            if(!"AGENT_RESOURCE_NOT_FOUND".equals(ex.code()))throw ex;
        }
    }
    @PreDestroy public void close(){workers.shutdownNow();}
}
