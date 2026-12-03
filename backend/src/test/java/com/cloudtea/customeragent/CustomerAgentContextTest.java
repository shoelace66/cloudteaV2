package com.cloudtea.customeragent;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.knowledgegraph.CustomerKnowledgeGraphService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Actual prompt construction with an isolated repository; no provider or database access. */
class CustomerAgentContextTest {
    final ObjectMapper json=new ObjectMapper();
    final ActorPrincipal actor=new ActorPrincipal(UUID.randomUUID().toString(),UUID.randomUUID().toString(),UUID.randomUUID().toString(),Set.of("CUSTOMER"));
    final UUID run=UUID.randomUUID(),previousRun=UUID.randomUUID();
    final CustomerKnowledgeGraphService graph=mock(CustomerKnowledgeGraphService.class);
    TestRepository db;
    CustomerAgentService service;
    String fingerprint;
    @BeforeEach void setup(){
        db=new TestRepository();service=new CustomerAgentService(db,graph,null,null);
        fingerprint=AgentRepository.hash(db.write(List.of(List.of(),List.of())));
        db.previous.put("context_fingerprint",fingerprint);
        db.previous.put("answer","推荐云岭蜜香红茶100g，158元，库存11件。");
        db.previous.put("request",db.write(Map.of("text","推荐一款红茶")));
        db.previous.put("transcript","[]");
        db.previous.put("evidence","[]");db.previous.put("status","SUCCEEDED");
        when(graph.suppressedHistoryMessageIds(actor)).thenReturn(Set.of());
        when(graph.prepareCustomerContext(eq(actor),any())).thenReturn(new CustomerKnowledgeGraphService.RagContext("CUSTOMER_CONTEXT",List.of(),List.of(),List.of()));
        when(graph.revalidateEvidence(eq(actor),anyList())).thenAnswer(i->i.getArgument(1));
        db.history=new ArrayList<>(List.of(user("u1","推荐一款红茶"),assistant(),user("u2","具体一点")));
    }
    Map<String,Object> user(String id,String text){return new HashMap<>(Map.of("id",id,"role","USER","text",text));}
    Map<String,Object> assistant(){return new HashMap<>(Map.of("id","a1","role","ASSISTANT","text",db.previous.get("answer"),"agentRunId",previousRun.toString()));}
    String payload(){return db.write(service.modelMessages(actor,run,1));}
    @Test void followupIncludesPreviousRecommendationWithoutReplayingItAsAnInstruction(){
        var messages=service.modelMessages(actor,run,1);
        assertThat(db.write(messages)).contains("云岭蜜香红茶","158元","推荐一款红茶");
        assertThat(messages.stream().filter(m->"user".equals(m.get("role"))).map(m->m.get("content"))).containsExactly("具体一点");
        assertThat(messages.stream().filter(m->"assistant".equals(m.get("role")))).isEmpty();
        assertThat(db.limit).isEqualTo(20);
    }
    @Test void memoryRevisionOrPolicyChangeExcludesOldAssistantText(){
        db.previous.put("context_fingerprint","older-memory-state");
        assertThat(payload()).contains("推荐一款红茶").doesNotContain("云岭蜜香红茶");
    }
    @Test void suppressedSourceExcludesItsAssistantReplyToo(){
        when(graph.suppressedHistoryMessageIds(actor)).thenReturn(Set.of("u1"));
        assertThat(payload()).doesNotContain("推荐一款红茶","云岭蜜香红茶");
    }
    @Test void missingFingerprintOrFailedRunIsNotTrustedHistory(){
        db.previous.put("context_fingerprint","");assertThat(payload()).doesNotContain("云岭蜜香红茶");
        db.previous.put("context_fingerprint",fingerprint);db.previous.put("status","FAILED");
        assertThat(payload()).doesNotContain("云岭蜜香红茶");
    }
    @Test void invalidatedEvidenceNeverReturnsTheOldAnswer(){
        db.previous.put("answer","红茶首泡20秒[E1]");
        db.previous.put("evidence",db.write(List.of(new CustomerKnowledgeGraphService.Evidence("E1","d","v","c","冲泡资料","首泡20秒","hash","{}",1,"",""))));
        db.history.set(1,assistant());
        when(graph.revalidateEvidence(eq(actor),anyList())).thenReturn(List.of());
        assertThat(payload()).doesNotContain("首泡20秒");
    }
    @Test void assistantAtWindowBoundaryWithoutItsUserMessageIsExcluded(){
        db.history=new ArrayList<>(List.of(assistant(),user("u2","具体一点")));
        assertThat(payload()).doesNotContain("云岭蜜香红茶");
    }
    @Test void newConversationDoesNotInheritOtherConversationHistory(){
        db.history=List.of(user("u2","具体一点"));
        assertThat(payload()).doesNotContain("云岭蜜香红茶","推荐一款红茶");
    }
    @Test void ordinaryHistoryRetainsChronologicalRoleLabels(){
        String value=payload();
        assertThat(value).contains("历史顾客发言","role","assistant");
        assertThat(value.indexOf("推荐一款红茶")).isLessThan(value.indexOf("云岭蜜香红茶"));
    }
    @Test void longHistoryDropsOldestCompleteTurnAndKeepsLatestAnswer(){
        var oldest=assistant();oldest.put("text","旧回答"+"茶".repeat(11000));
        var latest=assistant();latest.put("text","最新回答"+"茶".repeat(11000)+"🍵");
        db.history=new ArrayList<>(List.of(user("u0","最旧问题"),oldest,user("u1","最近问题"),latest,user("u2","具体一点")));
        String value=payload();
        assertThat(value).contains("最近问题","最新回答","🍵").doesNotContain("最旧问题","旧回答");
    }
    class TestRepository extends AgentRepository {
        final Map<String,Object> current=new HashMap<>(),previous=new HashMap<>();
        final JdbcClient.StatementSpec statement;
        List<Map<String,Object>> history=List.of();int limit;
        TestRepository(){
            super(mock(JdbcClient.class),CustomerAgentContextTest.this.json);
            statement=mock(JdbcClient.StatementSpec.class,RETURNS_SELF);
            var query=mock(JdbcClient.ResultQuerySpec.class);
            when(statement.query()).thenReturn(query);when(query.listOfRows()).thenReturn(List.of());
            when(jdbc.sql(anyString())).thenReturn(statement);
            current.put("status","RUNNING");current.put("fence",1L);current.put("context_fingerprint","");
            current.put("conversation_id",UUID.randomUUID());current.put("warnings","[]");current.put("transcript","[]");
            current.put("request",write(Map.of("text","具体一点","pageContext",Map.of("page","guide"))));
        }
        @Override Map<String,Object> run(ActorPrincipal a,UUID id,boolean lock){return previousRun.equals(id)?previous:current;}
        @Override void checkLive(ActorPrincipal a){}
        @Override JdbcClient.StatementSpec scoped(String sql,ActorPrincipal a){return statement;}
        @Override List<Map<String,Object>> history(ActorPrincipal a,UUID conversation,int requested){limit=requested;return history;}
    }
}
