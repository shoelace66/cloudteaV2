package com.cloudtea.customeragent;

import com.cloudtea.knowledgegraph.CustomerKnowledgeGraphService.Evidence;
import java.util.*;
import java.util.regex.Pattern;

/** Only explicit, valid source markers in the final answer establish answer provenance. */
final class AgentAnswerEvidence {
    private AgentAnswerEvidence() {}
    static final Pattern CITATION = Pattern.compile("\\[(E[^\\]\\s]{0,80})\\]");

    static Set<String> citedKeys(String answer) {
        var keys = new LinkedHashSet<String>();
        var matcher = CITATION.matcher(answer == null ? "" : answer);
        while (matcher.find()) keys.add(matcher.group(1));
        return keys;
    }

    static List<Evidence> used(String answer, List<Evidence> candidates) {
        var available = new LinkedHashMap<String, Evidence>();
        candidates.forEach(e -> available.putIfAbsent(e.key(), e));
        return citedKeys(answer).stream().filter(available::containsKey).map(available::get).toList();
    }
}
