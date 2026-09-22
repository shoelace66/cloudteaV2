package com.cloudtea.assistant.provider;

import java.util.Optional;

public interface ChatGateway {
    Optional<ChatResult> summarize(String trustedFacts, String userText);
    record ChatResult(String text,String provider,String model,Integer inputTokens,Integer outputTokens){}
}
