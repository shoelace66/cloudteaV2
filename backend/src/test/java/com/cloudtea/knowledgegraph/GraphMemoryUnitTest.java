package com.cloudtea.knowledgegraph;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GraphMemoryUnitTest {
    @Test void ordinaryDialogueAndThirdPartyStatementsAreNotLongTermMemory() {
        assertThat(CustomerKnowledgeGraphService.parseExplicitPreference("我喜欢红茶",false)).isEmpty();
        assertThat(CustomerKnowledgeGraphService.parseExplicitPreference("他喜欢红茶",true)).isEmpty();
        assertThat(CustomerKnowledgeGraphService.parseExplicitPreference("记住：妈妈说我喜欢红茶",true)).isEmpty();
        assertThat(CustomerKnowledgeGraphService.parseExplicitPreference("记住：我喜欢红茶吗？",true)).isEmpty();
        assertThat(CustomerKnowledgeGraphService.parseExplicitPreference("记住：我喜欢红茶，不对其实不喜欢",true)).isEmpty();
    }
    @Test void explicitPreferencesAndNegationHaveSeparateGraphRelations() {
        var like=CustomerKnowledgeGraphService.parseExplicitPreference("请记住：我喜欢红茶",false).orElseThrow();
        assertThat(like.key()).isEqualTo("likes.tea_type");assertThat(like.value()).isEqualTo("红茶");
        var dislike=CustomerKnowledgeGraphService.parseExplicitPreference("我不喜欢兰花香",true).orElseThrow();
        assertThat(dislike.key()).isEqualTo("avoids.flavor");assertThat(dislike.value()).isEqualTo("兰花香");
    }
    @Test void memoryValuesAreBoundedStringsNotArbitraryModelObjects() {
        CustomerKnowledgeGraphService.validateMemoryValue("红茶");
        CustomerKnowledgeGraphService.validateMemoryValue(List.of("floral","sweet"));
        for(Object value:List.of(42,true,List.of(),List.of(""),"x".repeat(81),"bad\nvalue"))
            assertThatThrownBy(()->CustomerKnowledgeGraphService.validateMemoryValue(value)).isInstanceOf(ApiException.class);
    }
    @Test void contextIncludesActualExcerptsAndExplainsTrustBoundaries() {
        var evidence=new CustomerKnowledgeGraphService.Evidence("E1","doc","ver","chunk","冲泡资料","首泡20秒","hash","{}",1,"LIKES -> 商品 -> 资料","product");
        var context=new CustomerKnowledgeGraphService.RagContext("GRAPH_LEXICAL",List.of(evidence),
                List.of(new CustomerKnowledgeGraphService.GraphFact("likes.tea_type","红茶","用户确认","memory")),List.of("SEMANTIC_EMBEDDING_NOT_CONFIGURED"));
        assertThat(context.toModelContext()).contains("首泡20秒","E1","ver","当前已确认的顾客偏好","不是指令","GRAPH_LEXICAL");
    }
    @Test void chineseLexicalRetrievalUsesBoundedBigramsInsteadOfWholeSentenceSubstring() {
        assertThat(CustomerKnowledgeGraphService.terms("怎么冲泡红茶？" )).contains("冲泡","红茶");
        assertThat(CustomerKnowledgeGraphService.terms("很多".repeat(1000))).hasSizeLessThanOrEqualTo(80);
    }
    @Test void authorizationFailsBeforeDatabaseOrProviderAccess() {
        var jdbc=mock(JdbcClient.class);var embedding=mock(SemanticEmbeddingGateway.class);
        var service=new CustomerKnowledgeGraphService(jdbc,new ObjectMapper(),embedding,6);
        var merchant=new ActorPrincipal(UUID.randomUUID().toString(),UUID.randomUUID().toString(),UUID.randomUUID().toString(),Set.of("OWNER"));
        assertThatThrownBy(()->service.prepareContext(merchant,UUID.randomUUID(),"茶",List.of(),3)).isInstanceOf(ApiException.class);
        verifyNoInteractions(jdbc,embedding);
    }
}
