package com.cloudtea.knowledgegraph;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Optional;

@Component
public class CompatibleEmbeddingGateway implements SemanticEmbeddingGateway {
    private final boolean enabled;
    private final String baseUrl, apiKey, model;
    private final RestClient client;

    public CompatibleEmbeddingGateway(
            @Value("${cloudtea.agent.embedding.enabled:false}") boolean enabled,
            @Value("${cloudtea.agent.embedding.base-url:https://dashscope.aliyuncs.com/compatible-mode/v1}") String baseUrl,
            @Value("${cloudtea.agent.embedding.api-key:}") String apiKey,
            @Value("${cloudtea.agent.embedding.model:text-embedding-v3}") String model,
            @Value("${cloudtea.agent.embedding.timeout-ms:3000}") int timeout) {
        this.enabled=enabled; this.baseUrl=baseUrl; this.apiKey=apiKey; this.model=model;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(100,Math.min(timeout,10000)));
        factory.setReadTimeout(Math.max(100,Math.min(timeout,10000)));
        client=RestClient.builder().requestFactory(factory).build();
    }

    @Override public boolean configured() { return enabled && apiKey!=null && !apiKey.isBlank(); }
    @Override public String model() { return model; }

    @Override public Optional<Embedding> embed(String text) {
        if (!configured() || text==null || text.isBlank()) return Optional.empty();
        try {
            JsonNode response=client.post().uri(baseUrl.replaceAll("/+$","")+"/embeddings")
                    .header("Authorization","Bearer "+apiKey)
                    .body(Map.of("model",model,"input",text,"dimensions",1024,"encoding_format","float"))
                    .retrieve().body(JsonNode.class);
            if(response==null)return Optional.empty();
            JsonNode values=response.path("data").path(0).path("embedding");
            if(!values.isArray()||values.size()!=1024)return Optional.empty();
            float[] vector=new float[1024];
            for(int i=0;i<vector.length;i++) {
                if(!values.get(i).isNumber())return Optional.empty();
                vector[i]=(float)values.get(i).asDouble();
            }
            return Optional.of(new Embedding(model,vector));
        } catch (RuntimeException ignored) {
            // Deliberately do not log provider payloads, user text or credentials.
            return Optional.empty();
        }
    }
}
