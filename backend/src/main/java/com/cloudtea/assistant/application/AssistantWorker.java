package com.cloudtea.assistant.application;

import com.cloudtea.assistant.api.AssistantRunRequest;
import com.cloudtea.assistant.provider.ChatGateway;
import com.cloudtea.catalog.CatalogService;
import com.cloudtea.catalog.ProductView;
import com.cloudtea.knowledge.KnowledgeService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.core.task.TaskExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import com.cloudtea.assistant.config.AiProperties;

@Component
public class AssistantWorker {
    private static final Logger log = LoggerFactory.getLogger(AssistantWorker.class);
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CatalogService catalog;
    private final ChatGateway chat;
    private final KnowledgeService knowledge;
    private final TaskExecutor executor;
    private final Semaphore capacity;

    public AssistantWorker(JdbcClient jdbc, ObjectMapper json, CatalogService catalog, ChatGateway chat, KnowledgeService knowledge,
                           @Qualifier("assistantExecutor") TaskExecutor executor,AiProperties properties) {
        this.jdbc = jdbc; this.json = json; this.catalog = catalog; this.chat = chat; this.knowledge=knowledge;this.executor=executor;this.capacity=new Semaphore(properties.worker().chatConcurrency());
    }

    @Scheduled(fixedDelayString = "${cloudtea.ai.worker.poll-ms:500}",
            initialDelayString = "${cloudtea.ai.worker.initial-delay-ms:500}")
    public void work() {
        if(!capacity.tryAcquire())return;
        Optional<WorkItem> claimed;
        try { claimed = jdbc.sql("""
                UPDATE ai_run r SET status='RUNNING', phase='TOOLS', fence=fence+1,
                    lease_owner='local-worker', lease_until=now()+interval '30 seconds', updated_at=now()
                WHERE r.id=(SELECT id FROM ai_run WHERE status='QUEUED' AND deadline_at>now() ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT 1)
                RETURNING id::text, tenant_id::text, store_id::text, actor_id::text, scene, request_payload::text, fence
                """).query((rs, n) -> new WorkItem(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getLong(7))).optional();
        } catch (RuntimeException ex) { capacity.release(); throw ex; }
        if(claimed.isEmpty()){capacity.release();return;}
        executor.execute(()->{try{processSafely(claimed.get());}finally{capacity.release();}});
    }

    @Scheduled(fixedDelayString = "${cloudtea.ai.worker.deadline-poll-ms:1000}",
            initialDelayString = "${cloudtea.ai.worker.initial-delay-ms:500}")
    public void expireDeadlines() {
        jdbc.sql("""
                WITH target AS (
                  SELECT id,tenant_id,reserved_cost_yuan FROM ai_run WHERE status IN ('QUEUED','RUNNING') AND deadline_at<=now() FOR UPDATE
                ), expired AS (
                  UPDATE ai_run r SET status='FAILED',phase='FAILED',error_code='RUN_DEADLINE_EXCEEDED',revision=r.revision+1,updated_at=now(),reserved_cost_yuan=0
                  FROM target t WHERE r.id=t.id RETURNING t.tenant_id,t.reserved_cost_yuan AS released
                ), totals AS (SELECT tenant_id,sum(released) released FROM expired GROUP BY tenant_id)
                UPDATE tenant_ai_quota q SET reserved_cost_yuan=greatest(0,q.reserved_cost_yuan-t.released),revision=q.revision+1,updated_at=now()
                FROM totals t WHERE q.tenant_id=t.tenant_id
                """).update();
    }

    @Scheduled(fixedDelayString="${cloudtea.ai.worker.recovery-poll-ms:5000}",initialDelayString="${cloudtea.ai.worker.initial-delay-ms:500}")
    public void recoverExpiredLeases(){jdbc.sql("""
            UPDATE ai_run SET status='QUEUED',phase='RECOVERING',lease_owner=null,lease_until=null,fence=fence+1,revision=revision+1,updated_at=now()
            WHERE status='RUNNING' AND lease_until<now() AND deadline_at>now()
            """).update();}

    private void processSafely(WorkItem item) {
        try {
            AssistantRunRequest request = json.readValue(item.payload(), AssistantRunRequest.class);
            switch (request.scene()) {
                case GUIDE -> guide(item, request);
                case BREW_SUPPORT -> brewSupport(item, request);
                case MERCHANT_INSIGHT -> merchantInsight(item, request);
            }
        } catch (Exception ex) {
            log.error("Assistant run failed: {}", item.id(), ex);
            finishError(item, "MODEL_OUTPUT_INVALID");
        }
    }

    private void guide(WorkItem item, AssistantRunRequest request) {
        if (request.explicitDemand()!=null && request.explicitDemand().avoidTags()!=null &&
                request.explicitDemand().avoidTags().stream().anyMatch(t -> t.equals("caffeine_sensitive") || t.equals("allergen_declared"))) {
            handoff(item,"现有商品资料无法验证咖啡因或过敏原禁选要求，请由店员核对包装及成分后再选购。","UNVERIFIED_HARD_CONSTRAINT");
            return;
        }
        if (request.explicitDemand() == null || request.explicitDemand().budgetMaxFen() == null) {
            finish(item, "NEED_MORE_INFO", "COMMIT", Map.of(
                    "schemaVersion", "assistant-answer.v1", "kind", "CLARIFICATION",
                    "summary", "请告诉我预算上限，以及是自己喝还是送礼。",
                    "items", List.of(), "citations", List.of(), "actions", List.of(),
                    "missingFields", List.of("budgetMaxFen", "purpose"), "degraded", false));
            return;
        }
        long itemBudget = request.explicitDemand().budgetMaxFen();
        if (request.explicitDemand().budgetScope() == AssistantRunRequest.BudgetScope.TOTAL) {
            itemBudget = itemBudget / Math.max(1, request.explicitDemand().quantity() == null ? 1 : request.explicitDemand().quantity());
        }
        int quantity=Math.max(1,request.explicitDemand().quantity()==null?1:request.explicitDemand().quantity());
        recordStep(item,"READ_FACTS","STARTED",Map.of("budgetFen",itemBudget,"quantity",quantity));
        long started=System.nanoTime();
        List<ProductView> products = request.explicitDemand().purpose()==AssistantRunRequest.Purpose.GIFT
                ?catalog.searchGifts(item.tenantId(),item.storeId(),itemBudget,request.explicitDemand().avoidTags(),quantity)
                :catalog.search(item.tenantId(), item.storeId(), itemBudget, request.explicitDemand().avoidTags(),request.explicitDemand().preferredTeaTypes(),quantity);
        recordTool(item,"search_products",Map.of("budgetFen",itemBudget,"quantity",quantity),Map.of("candidateCount",products.size()),started);
        if (products.isEmpty()) {
            handoff(item, "当前门店没有同时满足预算与库存条件的商品，请让店员帮你确认替代选择。", "NO_MATCHING_PRODUCT");
            return;
        }
        Map<String,List<String>> productEvidence=new LinkedHashMap<>();
        List<KnowledgeService.Evidence> allEvidence=new java.util.ArrayList<>();
        for(ProductView p:products){
            var found=knowledge.retrieve(item.tenantId(),request.input().text(),List.of(p.productId()),2);
            if(found.isEmpty()) found=knowledge.retrieve(item.tenantId(),"",List.of(p.productId()),2);
            allEvidence.addAll(found);productEvidence.put(p.productId(),found.stream().map(e->"E"+(allEvidence.indexOf(e)+1)).toList());
        }
        products=products.stream().filter(p->!productEvidence.getOrDefault(p.productId(),List.of()).isEmpty()).toList();
        if(products.isEmpty()){handoff(item,"找到了符合库存与预算的商品，但缺少已发布的说明依据，请让店员补充资料后再推荐。","KNOWLEDGE_NOT_READY");return;}
        persistEvidence(item,allEvidence);
        String trustedFacts = products.stream().map(p -> p.skuId() + "|" + p.name() + "|" + p.priceFen() + "分|库存" + p.available()).reduce((a,b) -> a + "\n" + b).orElse("");
        trustedFacts += "\n已发布的茶知识：\n" + allEvidence.stream()
                .map(e -> e.sourceTitle() + "：" + e.excerpt()).distinct()
                .collect(java.util.stream.Collectors.joining("\n"));
        Optional<ChatGateway.ChatResult> aiSummary = chat.summarize(trustedFacts, request.input().text() == null ? "" : request.input().text());
        String summary = aiSummary.map(ChatGateway.ChatResult::text).orElse("已按当前门店的预算、在售状态和库存筛选出以下选择。口味说明来自门店已审核资料。");
        List<Map<String, Object>> items = products.stream().map(p -> {
            Map<String, Object> card = new LinkedHashMap<>();
            card.put("skuId", p.skuId()); card.put("name", p.name()); card.put("priceFen", p.priceFen());
            card.put("currency", p.currency()); card.put("availability", "IN_STOCK"); card.put("asOf", p.asOf());
            card.put("reasons", List.of(Map.of("text", "符合预算、数量和门店当前库存约束；风味说明来自已审核资料", "evidenceIds", productEvidence.get(p.productId()))));
            return card;
        }).toList();
        List<Map<String, Object>> actions = products.stream().map(p -> Map.<String, Object>of(
                "type", "VIEW_PRODUCT", "label", "查看商品", "resourceId", p.skuId(), "requiresConfirmation", false)).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "assistant-answer.v1"); result.put("kind", "RECOMMENDATION");
        List<Map<String,Object>> citations=new java.util.ArrayList<>();for(int i=0;i<allEvidence.size();i++){var e=allEvidence.get(i);citations.add(Map.of("evidenceId","E"+(i+1),"sourceTitle",e.sourceTitle(),"locator",e.locator(),"excerpt",e.excerpt(),"documentId",e.documentId(),"version",e.version()));}
        result.put("summary", summary); result.put("items", items); result.put("citations", citations);
        result.put("actions", actions); result.put("missingFields", List.of()); result.put("degraded", aiSummary.isEmpty());
        if(finish(item, "SUCCEEDED", "COMMIT", result)) recordUsage(item,aiSummary.orElse(null));
    }

    private void brewSupport(WorkItem item,AssistantRunRequest request){
        String productId=request.brewContext()==null?null:request.brewContext().productId();
        if(productId==null&&request.brewContext()!=null&&request.brewContext().ownedTeaId()!=null){
            productId=jdbc.sql("SELECT product_id::text FROM owned_tea WHERE id=:id::uuid AND tenant_id=:t::uuid AND customer_id=:a::uuid")
                    .param("id",request.brewContext().ownedTeaId()).param("t",item.tenantId()).param("a",item.actorId()).query(String.class).optional().orElse(null);
        }
        if(productId==null){finish(item,"NEED_MORE_INFO","COMMIT",Map.of("schemaVersion","assistant-answer.v1","kind","CLARIFICATION","summary","请选择茶柜中的茶品，或提供明确的商品。","items",List.of(),"citations",List.of(),"actions",List.of(),"missingFields",List.of("productId"),"degraded",false));return;}
        var evidence=knowledge.retrieve(item.tenantId(),request.input().text(),List.of(productId),3);
        if(evidence.isEmpty())evidence=knowledge.retrieve(item.tenantId(),"",List.of(productId),3);
        if(evidence.isEmpty()){handoff(item,"该茶品暂时没有已审核的冲泡资料，已保留你的问题，请店员协助确认。","KNOWLEDGE_NOT_READY");return;}
        persistEvidence(item,evidence);String excerpt=evidence.getFirst().excerpt();
        List<Map<String,Object>> citations=new java.util.ArrayList<>();for(int i=0;i<evidence.size();i++){var e=evidence.get(i);citations.add(Map.of("evidenceId","E"+(i+1),"sourceTitle",e.sourceTitle(),"locator",e.locator(),"excerpt",e.excerpt(),"documentId",e.documentId(),"version",e.version()));}
        Map<String,Object> result=new LinkedHashMap<>();result.put("schemaVersion","assistant-answer.v1");result.put("kind","BREW_GUIDE");result.put("summary","根据门店已审核资料："+excerpt);result.put("items",List.of());result.put("citations",citations);result.put("actions",List.of(Map.of("type","OPEN_BREW_PLAN","label","生成冲泡计划","resourceId",productId,"requiresConfirmation",true),Map.of("type","CONTACT_STAFF","label","咨询店员","resourceId",item.storeId(),"requiresConfirmation",false)));result.put("missingFields",List.of());result.put("degraded",false);if(finish(item,"SUCCEEDED","COMMIT",result))recordUsage(item,null);
    }

    private void merchantInsight(WorkItem item, AssistantRunRequest request) {
        Map<String, Object> metrics = jdbc.sql("""
                SELECT
                  (SELECT count(*) FROM ai_run WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND scene='GUIDE' AND created_at>=now()-interval '7 days') guide_runs_7d,
                  (SELECT count(*) FROM booking WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND created_at>=now()-interval '7 days') bookings_7d,
                  (SELECT count(*) FROM stock_balance WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND on_hand-reserved<=3) low_stock_skus
                """).param("tenant", item.tenantId()).param("store", item.storeId()).query().singleRow();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "assistant-answer.v1"); result.put("kind", "INSIGHT");
        result.put("summary", "以下是最近七天固定口径的服务快照，不包含测试环境外的数据。");
        result.put("metricVersion", "service-funnel-v1"); result.put("window", "P7D"); result.put("values", metrics);
        result.put("limitations", List.of("演示种子数据未剔除", "未接入真实支付")); result.put("degraded", true);
        if(finish(item, "SUCCEEDED", "COMMIT", result))recordUsage(item,null);
    }

    private void handoff(WorkItem item, String summary, String reason) {
        finish(item, "HANDOFF", "COMMIT", Map.of(
                "schemaVersion", "assistant-answer.v1", "kind", "HANDOFF", "summary", summary,
                "items", List.of(), "citations", List.of(), "actions", List.of(
                        Map.of("type", "CONTACT_STAFF", "label", "咨询店员", "resourceId", item.storeId(), "requiresConfirmation", false)),
                "missingFields", List.of(), "reasonCode", reason, "degraded", true));
    }

    private boolean finish(WorkItem item, String status, String phase, Map<String, Object> result) {
        int changed=jdbc.sql("""
                WITH target AS (
                  SELECT id,tenant_id,reserved_cost_yuan FROM ai_run WHERE id=:id::uuid AND status='RUNNING' AND fence=:fence AND deadline_at>now() FOR UPDATE
                ), done AS (
                  UPDATE ai_run r SET status=:status,phase=:phase,result=CAST(:result AS jsonb),revision=r.revision+1,updated_at=now(),reserved_cost_yuan=0
                  FROM target t WHERE r.id=t.id RETURNING t.tenant_id,t.reserved_cost_yuan AS released
                )
                UPDATE tenant_ai_quota q SET reserved_cost_yuan=greatest(0,q.reserved_cost_yuan-d.released),revision=q.revision+1,updated_at=now()
                FROM done d WHERE q.tenant_id=d.tenant_id RETURNING 1
                """).param("status", status).param("phase", phase).param("result", write(result))
                .param("id", item.id()).param("fence", item.fence()).query(Integer.class).optional().orElse(0);
        if(changed==1)appendAssistantMessage(item,result);return changed==1;
    }

    private void finishError(WorkItem item, String code) {
        jdbc.sql("""
                WITH target AS (
                  SELECT id,tenant_id,reserved_cost_yuan FROM ai_run WHERE id=:id::uuid AND status='RUNNING' AND fence=:fence FOR UPDATE
                ), done AS (
                  UPDATE ai_run r SET status='FAILED',phase='FAILED',error_code=:code,revision=r.revision+1,updated_at=now(),reserved_cost_yuan=0
                  FROM target t WHERE r.id=t.id RETURNING t.tenant_id,t.reserved_cost_yuan AS released
                ) UPDATE tenant_ai_quota q SET reserved_cost_yuan=greatest(0,q.reserved_cost_yuan-d.released),revision=q.revision+1,updated_at=now()
                FROM done d WHERE q.tenant_id=d.tenant_id
                """).param("code", code).param("id", item.id()).param("fence", item.fence()).update();
    }

    private String write(Object value) { try { return json.writeValueAsString(value); } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); } }
    private void recordStep(WorkItem item,String phase,String status,Object output){jdbc.sql("INSERT INTO ai_step(id,tenant_id,run_id,phase,attempt,status,input_hash,output_ref,started_at,finished_at,fence) VALUES (:id,:t::uuid,:run,:phase,1,:status,:hash,CAST(:output AS jsonb),now(),now(),:fence) ON CONFLICT(run_id,phase,attempt) DO NOTHING").param("id",java.util.UUID.randomUUID()).param("t",item.tenantId()).param("run",java.util.UUID.fromString(item.id())).param("phase",phase).param("status",status).param("hash","0".repeat(64)).param("output",write(output)).param("fence",item.fence()).update();}
    private void recordTool(WorkItem item,String name,Object args,Object result,long started){jdbc.sql("INSERT INTO ai_tool_call(id,tenant_id,run_id,provider_call_id,tool_name,arguments,result_ref,status,duration_ms) VALUES (:id,:t::uuid,:run,:call,:name,CAST(:args AS jsonb),CAST(:result AS jsonb),'SUCCEEDED',:duration) ON CONFLICT(run_id,provider_call_id) DO NOTHING").param("id",java.util.UUID.randomUUID()).param("t",item.tenantId()).param("run",java.util.UUID.fromString(item.id())).param("call",name+"-1").param("name",name).param("args",write(args)).param("result",write(result)).param("duration",(int)((System.nanoTime()-started)/1_000_000)).update();}
    private void persistEvidence(WorkItem item,List<KnowledgeService.Evidence> evidence){for(int i=0;i<evidence.size();i++){var e=evidence.get(i);jdbc.sql("INSERT INTO ai_evidence(id,tenant_id,run_id,evidence_key,scope_id,document_id,version_id,chunk_id,scope_revision,excerpt,content_hash) SELECT :id,:t::uuid,:run,:key,c.scope_id,:doc::uuid,:version::uuid,:chunk::uuid,:revision,:excerpt,:hash FROM knowledge_chunk c WHERE c.id=:chunk::uuid ON CONFLICT(run_id,evidence_key) DO NOTHING").param("id",java.util.UUID.randomUUID()).param("t",item.tenantId()).param("run",java.util.UUID.fromString(item.id())).param("key","E"+(i+1)).param("doc",e.documentId()).param("version",e.versionId()).param("chunk",e.chunkId()).param("revision",e.scopeRevision()).param("excerpt",e.excerpt()).param("hash",e.contentHash()).update();}}
    private void appendAssistantMessage(WorkItem item,Object result){jdbc.sql("INSERT INTO conversation_message(id,tenant_id,conversation_id,seq,role,content,run_id,visibility) SELECT :id,:t::uuid,r.conversation_id,(SELECT coalesce(max(seq),0)+1 FROM conversation_message m WHERE m.conversation_id=r.conversation_id),'ASSISTANT',CAST(:content AS jsonb),r.id,'USER' FROM ai_run r WHERE r.id=:run::uuid AND r.status NOT IN ('RUNNING','QUEUED') AND NOT EXISTS(SELECT 1 FROM conversation_message x WHERE x.run_id=r.id AND x.role='ASSISTANT')").param("id",java.util.UUID.randomUUID()).param("t",item.tenantId()).param("content",write(result)).param("run",item.id()).update();}
    private void recordUsage(WorkItem item,ChatGateway.ChatResult usage){jdbc.sql("INSERT INTO ai_usage(id,tenant_id,run_id,provider,model,input_tokens,output_tokens,cost_yuan,accounting_status) VALUES (:id,:t::uuid,:run,:provider,:model,:input,:output,:cost,:status) ON CONFLICT(run_id,provider,model) DO NOTHING").param("id",java.util.UUID.randomUUID()).param("t",item.tenantId()).param("run",java.util.UUID.fromString(item.id())).param("provider",usage==null?"local-controlled":usage.provider()).param("model",usage==null?"deterministic-v1":usage.model()).param("input",usage==null?null:usage.inputTokens()).param("output",usage==null?null:usage.outputTokens()).param("cost",usage==null?java.math.BigDecimal.ZERO:null).param("status",usage==null?"NOT_BILLED":"UNKNOWN").update();}
    private record WorkItem(String id, String tenantId, String storeId, String actorId, String scene, String payload, long fence) {}
}
