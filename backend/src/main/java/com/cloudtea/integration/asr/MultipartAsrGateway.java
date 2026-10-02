package com.cloudtea.integration.asr;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import java.util.UUID;

@Component
public class MultipartAsrGateway {
    private final RestClient client;
    public MultipartAsrGateway() {
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(3000);factory.setReadTimeout(20000);
        // SiliconFlow rejects chunked multipart with HTTP 400. Short audio is capped at 3 MB by the controller.
        client=RestClient.builder().requestFactory(new BufferingClientHttpRequestFactory(factory)).build();
    }
    public Result transcribe(String baseUrl,String model,String key,byte[] audio,String media,String filename) {
        var parts=new LinkedMultiValueMap<String,Object>();parts.add("model",model);
        var headers=new HttpHeaders();headers.setContentType(MediaType.parseMediaType(media.equals("audio/mp3")?"audio/mpeg":media));
        parts.add("file",new HttpEntity<>(new ByteArrayResource(audio){@Override public String getFilename(){return filename==null?"voice.mp3":filename;}},headers));
        var response=client.post().uri(baseUrl.replaceAll("/+$","")+"/audio/transcriptions").header("Authorization","Bearer "+key)
                .contentType(MediaType.MULTIPART_FORM_DATA).body(parts).retrieve().toEntity(JsonNode.class);
        String text=response.getBody()==null?"":response.getBody().path("text").asText("").strip();
        if(text.isBlank())throw new IllegalArgumentException("Empty ASR transcript");
        String trace=response.getHeaders().getFirst("x-siliconcloud-trace-id");
        return new Result(text,trace==null||trace.isBlank()?UUID.randomUUID().toString():trace);
    }
    public record Result(String transcript,String requestId){}
}
