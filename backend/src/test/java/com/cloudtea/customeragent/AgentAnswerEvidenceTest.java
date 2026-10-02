package com.cloudtea.customeragent;

import com.cloudtea.knowledgegraph.CustomerKnowledgeGraphService.Evidence;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class AgentAnswerEvidenceTest {
    private Evidence evidence(String key) {
        return new Evidence(key,"document","version","chunk","title","excerpt","hash","locator",1,"path","product");
    }

    @Test void keepsOnlyUsedAvailableKeysInAnswerOrderWithoutDuplicates() {
        var first=evidence("E_first");var second=evidence("E_second");var unused=evidence("E_unused");
        assertThat(AgentAnswerEvidence.used("先说明[E_second]，再说明[E_first]，重提[E_second]。",List.of(first,second,unused)))
                .containsExactly(second,first);
    }

    @Test void retrievedButUncitedKnowledgeIsNotAnAnswerSource() {
        assertThat(AgentAnswerEvidence.used("积分中心可签到。",List.of(evidence("E_tea")))).isEmpty();
        assertThat(AgentAnswerEvidence.used("",List.of(evidence("E_tea")))).isEmpty();
        assertThat(AgentAnswerEvidence.used(null,List.of(evidence("E_tea")))).isEmpty();
    }

    @Test void inventedKeysDoNotBecomeSourcesButRemainDetectableForRemoval() {
        assertThat(AgentAnswerEvidence.citedKeys("[E1][E_unknown]及[E_valid]"))
                .containsExactly("E1","E_unknown","E_valid");
        assertThat(AgentAnswerEvidence.used("[E_unknown][E_valid]",List.of(evidence("E_valid"))))
                .extracting(Evidence::key).containsExactly("E_valid");
    }
}
