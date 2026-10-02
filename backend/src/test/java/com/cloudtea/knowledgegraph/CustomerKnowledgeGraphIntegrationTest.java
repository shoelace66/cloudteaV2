package com.cloudtea.knowledgegraph;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Disposable real PostgreSQL+pgvector; provider is a deterministic TEST DOUBLE, never production fallback. */
@EnabledIfSystemProperty(named="cloudtea.test.jdbc-url",matches=".+")
class CustomerKnowledgeGraphIntegrationTest {
    private static DriverManagerDataSource dataSource;
    private JdbcClient jdbc;private CustomerKnowledgeGraphService graph;private SemanticEmbeddingGateway embeddings;
    private TransactionTemplate transaction;
    private static final String TENANT="10000000-0000-0000-0000-000000000001",STORE="20000000-0000-0000-0000-000000000001";
    private static final String RED="40000000-0000-0000-0000-000000000001",OOLONG="40000000-0000-0000-0000-000000000002";
    private String customer;
    private ActorPrincipal actor;
    @BeforeAll static void migrate() {
        dataSource=new DriverManagerDataSource(System.getProperty("cloudtea.test.jdbc-url"),System.getProperty("cloudtea.test.jdbc-username","cloudtea"),System.getProperty("cloudtea.test.jdbc-password",""));
        Flyway.configure().dataSource(dataSource).locations(System.getProperty("cloudtea.test.migration-location","classpath:db/migration")).load().migrate();
    }
    @BeforeEach void setup(){
        jdbc=JdbcClient.create(dataSource);transaction=new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        embeddings=mock(SemanticEmbeddingGateway.class);when(embeddings.model()).thenReturn("integration-test-model");
        when(embeddings.embed(anyString())).thenReturn(Optional.empty());
        graph=new CustomerKnowledgeGraphService(jdbc,new ObjectMapper(),embeddings,6);
    }
    private void rollback(Runnable body){transaction.executeWithoutResult(s->{try{
        // Per-test identity prevents demo orders/preferences from influencing privacy assertions.
        customer=UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO platform_user(id,display_name,status) VALUES (:id::uuid,'isolated graph test customer','ACTIVE')")
                .param("id",customer).update();
        actor=new ActorPrincipal(customer,TENANT,STORE,Set.of("CUSTOMER"));
        body.run();
    }finally{s.setRollbackOnly();}});}
    private UUID conversation(){UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO conversation(id,tenant_id,store_id,owner_id,scene) VALUES (:id,:t::uuid,:s::uuid,:c::uuid,'GUIDE')")
            .param("id",id).param("t",TENANT).param("s",STORE).param("c",customer).update();return id;}
    private UUID message(UUID conversation,String text){UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO conversation_message(id,tenant_id,conversation_id,seq,role,content,visibility) VALUES (:id,:t::uuid,:conv,(SELECT coalesce(max(seq),0)+1 FROM conversation_message WHERE conversation_id=:conv),'USER',jsonb_build_object('text',CAST(:text AS text)),'USER')")
            .param("id",id).param("t",TENANT).param("conv",conversation).param("text",text).update();return id;}
    private CustomerKnowledgeGraphService.MemoryCandidate remember(UUID conversation,String text){UUID msg=message(conversation,text);return graph.observeUserMessage(actor,conversation,msg,text,true).getFirst();}

    @Test void baseCustomerContextContainsOnlyAuthorizedMemoryAndNeverRetrievesTea(){rollback(()->{
        UUID conv=conversation();graph.setPolicy(actor,true);
        var candidate=remember(conv,"请记住：我喜欢兰花香");
        graph.confirmMemory(actor,UUID.fromString(candidate.id()),candidate.value(),candidate.revision());
        when(embeddings.configured()).thenReturn(true);
        var context=graph.prepareCustomerContext(actor,conversation());
        assertThat(context.mode()).isEqualTo("CUSTOMER_CONTEXT");
        assertThat(context.graphFacts()).isNotEmpty();
        assertThat(context.toModelContext()).contains("兰花香").doesNotContain("首泡15秒");
        assertThat(context.evidence()).isEmpty();assertThat(context.warnings()).isEmpty();
        verify(embeddings,never()).embed(anyString());
        graph.setPolicy(actor,false);
        assertThat(graph.prepareCustomerContext(actor,conv).graphFacts()).isEmpty();
    });}

    @Test void graphThreeHopPathChangesRetrievalAndDisabledMemoryDoesNotFeedModel(){rollback(()->{
        UUID conversation=conversation();graph.setPolicy(actor,true);
        var candidate=remember(conversation,"请记住：我喜欢兰花香");
        graph.confirmMemory(actor,UUID.fromString(candidate.id()),candidate.value(),candidate.revision());
        UUID newConversation=conversation();
        var context=graph.prepareContext(actor,newConversation,"有什么适合我的",List.of(),3);
        assertThat(context.mode()).isEqualTo("GRAPH_LEXICAL");assertThat(context.evidence()).isNotEmpty();
        assertThat(context.evidence().getFirst().productId()).isEqualTo(OOLONG);
        assertThat(context.evidence().getFirst().graphPath()).contains("LIKES","3 跳","MEMORY");
        assertThat(context.toModelContext()).contains("兰花香","首泡15秒");
        verify(embeddings,never()).embed(anyString());
        graph.setPolicy(actor,false);
        var disabled=graph.prepareContext(actor,newConversation,"有什么适合我的",List.of(),3);
        assertThat(disabled.graphFacts()).isEmpty();assertThat(disabled.evidence()).isEmpty();
    });}

    @Test void correctionDeletionAndConversationForgetPreventSourceResurrection(){rollback(()->{
        UUID conv=conversation();graph.setPolicy(actor,true);
        var candidate=remember(conv,"我喜欢红茶");
        var fact=graph.confirmMemory(actor,UUID.fromString(candidate.id()),"乌龙茶",candidate.revision());
        var context=graph.prepareContext(actor,conv,"有什么适合我的",List.of(),3);
        assertThat(context.evidence().getFirst().productId()).isEqualTo(OOLONG);
        graph.forgetMemory(actor,UUID.fromString(fact.id()));
        assertThat(graph.prepareContext(actor,conv,"有什么适合我的",List.of(),3).evidence()).isEmpty();
        assertThat(graph.observeUserMessage(actor,conv,UUID.fromString(candidate.sourceId()),"我喜欢红茶",true)).isEmpty();
        assertThat(graph.memoryView(actor).facts()).isEmpty();
        var second=remember(conv,"我喜欢兰花香");graph.confirmMemory(actor,UUID.fromString(second.id()),second.value(),second.revision());
        graph.forgetConversation(actor,conv);
        assertThat(graph.memoryView(actor).facts()).isEmpty();
        assertThat(jdbc.sql("SELECT content->>'text' FROM conversation_message WHERE id=:id::uuid").param("id",second.sourceId()).query(String.class).single()).isEmpty();
        assertThatThrownBy(()->graph.prepareContext(actor,conv,"茶",List.of(),3)).isInstanceOf(ApiException.class);
    });}

    @Test void multipleProductFiltersRevalidationAndWrongScopeAreEnforced(){rollback(()->{
        UUID conv=conversation();message(conv,"红茶与乌龙茶");
        var context=graph.prepareContext(actor,conv,"冲泡",List.of(RED,OOLONG),5);
        assertThat(context.evidence()).hasSize(2);assertThat(graph.revalidateEvidence(actor,context.evidence())).hasSize(2);
        var red=graph.prepareContext(actor,conv,"红茶",List.of(RED),1).evidence().getFirst();
        var oolong=graph.prepareContext(actor,conv,"乌龙茶",List.of(OOLONG),1).evidence().getFirst();
        assertThat(red.key()).isNotEqualTo(oolong.key());
        assertThat(context.evidence().stream().map(CustomerKnowledgeGraphService.Evidence::key)).contains(red.key(),oolong.key());
        jdbc.sql("UPDATE document SET withdrawn_at=now() WHERE id=:id::uuid").param("id",context.evidence().getFirst().documentId()).update();
        assertThat(graph.revalidateEvidence(actor,context.evidence())).hasSize(1);
        var another=new ActorPrincipal("30000000-0000-0000-0000-000000000002",TENANT,STORE,Set.of("CUSTOMER"));
        assertThatThrownBy(()->graph.prepareContext(another,conv,"冲泡",List.of(),3)).isInstanceOf(ApiException.class);
        var otherStore=new ActorPrincipal(customer,TENANT,UUID.randomUUID().toString(),Set.of("CUSTOMER"));
        assertThatThrownBy(()->graph.prepareContext(otherStore,conv,"冲泡",List.of(),3)).isInstanceOf(ApiException.class);
        var otherTenant=new ActorPrincipal(customer,UUID.randomUUID().toString(),STORE,Set.of("CUSTOMER"));
        assertThatThrownBy(()->graph.prepareContext(otherTenant,conv,"冲泡",List.of(),3)).isInstanceOf(ApiException.class);
    });}

    @Test void onlyRealEmbeddingResultsPopulateSemanticTableAndEnableHybrid(){rollback(()->{
        float[] vector=new float[1024];Arrays.fill(vector,0.1f);
        when(embeddings.configured()).thenReturn(true);
        when(embeddings.embed(anyString())).thenReturn(Optional.of(new SemanticEmbeddingGateway.Embedding("integration-test-model",vector)));
        var context=graph.prepareContext(actor,conversation(),"怎么泡",List.of(RED,OOLONG),3);
        assertThat(context.mode()).isEqualTo("GRAPH_HYBRID");assertThat(context.evidence()).hasSize(2);
        assertThat(jdbc.sql("SELECT count(*) FROM knowledge_semantic_embedding WHERE model='integration-test-model'").query(Integer.class).single()).isEqualTo(2);
        when(embeddings.embed(anyString())).thenReturn(Optional.empty());
        var failed=graph.prepareContext(actor,conversation(),"怎么泡",List.of(RED),3);
        assertThat(failed.mode()).isEqualTo("GRAPH_LEXICAL");assertThat(failed.warnings()).contains("SEMANTIC_EMBEDDING_UNAVAILABLE");
    });}

    @Test void forgottenImportedPreferenceDoesNotReappearAndInactiveSourceIsInvalidated(){rollback(()->{
        UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO customer_preference(id,tenant_id,customer_id,source_store_id,preference_key,preference_value,source_type,confirmed,active) VALUES (:id,:t::uuid,:c::uuid,:s::uuid,'likes.tea_type','\"红茶\"'::jsonb,'USER_CONFIRMED',true,true)")
                .param("id",id).param("t",TENANT).param("c",customer).param("s",STORE).update();
        graph.setPolicy(actor,true);var fact=graph.memoryView(actor).facts().getFirst();
        graph.forgetMemory(actor,UUID.fromString(fact.id()));assertThat(graph.memoryView(actor).facts()).isEmpty();
        jdbc.sql("UPDATE customer_preference SET revision=revision+1,preference_value='\"乌龙茶\"'::jsonb WHERE id=:id").param("id",id).update();
        assertThat(graph.memoryView(actor).facts()).hasSize(1);
        jdbc.sql("UPDATE customer_preference SET active=false WHERE id=:id").param("id",id).update();
        assertThat(graph.memoryView(actor).facts()).isEmpty();
    });}

    @Test void memoryEndpointsDoNotReadOrModifyAnotherCustomersFacts(){rollback(()->{
        UUID conv=conversation();graph.setPolicy(actor,true);
        var candidate=remember(conv,"我喜欢红茶");
        var other=new ActorPrincipal("30000000-0000-0000-0000-000000000002",TENANT,STORE,Set.of("CUSTOMER"));
        graph.setPolicy(other,true);
        assertThat(graph.memoryView(other).candidates()).isEmpty();assertThat(graph.memoryView(other).facts()).isEmpty();
        assertThatThrownBy(()->graph.confirmMemory(other,UUID.fromString(candidate.id()),"绿茶",candidate.revision())).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->graph.forgetMemory(other,UUID.fromString(candidate.id()))).isInstanceOf(ApiException.class);
        assertThat(graph.memoryView(actor).candidates()).hasSize(1);
    });}

    @Test void internalToolAndAssistantTextCannotBecomeConversationGraphOrMemory(){rollback(()->{
        UUID conv=conversation();graph.setPolicy(actor,true);UUID id=message(conv,"我喜欢兰花香");
        jdbc.sql("UPDATE conversation_message SET role='TOOL',visibility='INTERNAL' WHERE id=:id").param("id",id).update();
        assertThatThrownBy(()->graph.observeUserMessage(actor,conv,id,"我喜欢兰花香",true)).isInstanceOf(ApiException.class);
        var context=graph.prepareContext(actor,conv,"有什么适合我的",List.of(),3);
        assertThat(context.graphFacts()).isEmpty();assertThat(context.evidence()).isEmpty();
        jdbc.sql("UPDATE conversation_message SET role='ASSISTANT',visibility='USER' WHERE id=:id").param("id",id).update();
        assertThatThrownBy(()->graph.observeUserMessage(actor,conv,id,"我喜欢兰花香",true)).isInstanceOf(ApiException.class);
        assertThat(graph.prepareContext(actor,conv,"有什么适合我的",List.of(),3).evidence()).isEmpty();
    });}

    @Test void unscopedLegacyPreferencesAndOtherStoresPreferencesAreNotImported(){rollback(()->{
        UUID anotherStore=UUID.randomUUID();jdbc.sql("INSERT INTO store(id,tenant_id,name,address,status) VALUES (:id,:t::uuid,'test second store','test','ACTIVE')")
                .param("id",anotherStore).param("t",TENANT).update();
        jdbc.sql("INSERT INTO customer_preference(id,tenant_id,customer_id,source_store_id,preference_key,preference_value,source_type,confirmed,active) VALUES (:id,:t::uuid,:c::uuid,:s,'likes.tea_type','\"红茶\"'::jsonb,'USER_CONFIRMED',true,true)")
                .param("id",UUID.randomUUID()).param("t",TENANT).param("c",customer).param("s",anotherStore).update();
        jdbc.sql("INSERT INTO customer_preference(id,tenant_id,customer_id,preference_key,preference_value,source_type,confirmed,active) VALUES (:id,:t::uuid,:c::uuid,'likes.flavor','\"兰花香\"'::jsonb,'USER_CONFIRMED',true,true)")
                .param("id",UUID.randomUUID()).param("t",TENANT).param("c",customer).update();
        graph.setPolicy(actor,true);assertThat(graph.memoryView(actor).facts()).isEmpty();
    });}
}
