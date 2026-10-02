package com.cloudtea.integration.asr;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Component
public class QwenAsrGateway {
    private final RestClient client;
    public QwenAsrGateway() {
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);factory.setReadTimeout(20000);
        client=RestClient.builder().requestFactory(factory).build();
    }
    public static boolean supports(String model) { return model.startsWith("qwen3-asr-"); }
    public static Map<String,Object> requestBody(String model,byte[] audio,String media) {
        String mime=media.equals("audio/mp3")?"audio/mpeg":media;
        return Map.of("model",model,"stream",false,"asr_options",Map.of("enable_itn",false),
                "messages",List.of(Map.of("role","user","content",List.of(Map.of("type","input_audio",
                        "input_audio",Map.of("data","data:"+mime+";base64,"+Base64.getEncoder().encodeToString(audio)))))));
    }
    public String transcribe(String url,String model,String key,byte[] audio,String media) {
        JsonNode result=client.post().uri(url.replaceAll("/+$","")+"/chat/completions")
                .header("Authorization","Bearer "+key).body(requestBody(model,audio,media)).retrieve().body(JsonNode.class);
        String text=result==null?"":result.path("choices").path(0).path("message").path("content").asText("").strip();
        if(text.isBlank())throw new IllegalArgumentException("Empty ASR response");
        return text;
    }
}
