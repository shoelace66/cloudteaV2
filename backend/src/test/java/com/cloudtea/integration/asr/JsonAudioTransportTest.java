package com.cloudtea.integration.asr;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import com.cloudtea.shared.api.ApiExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class JsonAudioTransportTest {
    final ActorContext actors=mock(ActorContext.class);
    final AsrGateway gateway=mock(AsrGateway.class);
    final JdbcClient jdbc=mock(JdbcClient.class,RETURNS_DEEP_STUBS);
    final ObjectMapper json=new ObjectMapper();
    MockMvc mvc;
    @BeforeEach void setup(){
        when(jdbc.sql(anyString()).query().listOfRows()).thenReturn(List.of());
        when(gateway.configured()).thenReturn(true);
        mvc=MockMvcBuilders.standaloneSetup(new TranscriptionController(actors,gateway,jdbc,
                mock(QwenAsrGateway.class),mock(MultipartAsrGateway.class)))
                .setControllerAdvice(new ApiExceptionHandler(new SimpleMeterRegistry())).build();
    }
    @Test void jsonAudioPreservesBinaryBytesAndConfirmation() throws Exception {
        byte[] audio={0,13,10,(byte)255,(byte)128,65};
        when(gateway.transcribe(eq(audio),eq("audio/mpeg"),eq("16k_zh")))
                .thenReturn(new AsrGateway.Result("provider-trace","演示语音",null));
        mvc.perform(post("/api/v1/transcriptions").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("audioBase64",Base64.getEncoder().encodeToString(audio),"mediaType","audio/mpeg","filename","voice.mp3"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.transcript").value("演示语音"))
                .andExpect(jsonPath("$.source").value("REAL_MODEL"))
                .andExpect(jsonPath("$.requiresUserConfirmation").value(true));
        verify(actors).require();verify(gateway).transcribe(eq(audio),eq("audio/mpeg"),eq("16k_zh"));
    }
    @Test void rejectsBadEncodingTypeAndOversizedAudioBeforeCallingProvider() throws Exception {
        send("not-base64!","audio/mpeg",400,"INVALID_AUDIO_ENCODING");
        send("AA==","image/png",415,"UNSUPPORTED_AUDIO_TYPE");
        send("A".repeat(4*1024*1024+1),"audio/mpeg",413,"AUDIO_TOO_LARGE");
        mvc.perform(post("/api/v1/transcriptions").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("audioBase64","AA==","mediaType","audio/mpeg","filename","bad\r\nheader.mp3"))))
                .andExpect(status().isBadRequest());
        verify(gateway,never()).transcribe(any(),anyString(),anyString());
    }
    @Test void requiresIdentityBeforeDecodingOrCallingProvider() throws Exception {
        when(actors.require()).thenThrow(new ApiException(HttpStatus.UNAUTHORIZED,"AUTH_REQUIRED","请登录"));
        send("AA==","audio/mpeg",401,"AUTH_REQUIRED");
        verify(gateway,never()).transcribe(any(),anyString(),anyString());
    }
    void send(String data,String media,int status,String error) throws Exception {
        mvc.perform(post("/api/v1/transcriptions").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("audioBase64",data,"mediaType",media))))
                .andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(error));
    }
}
