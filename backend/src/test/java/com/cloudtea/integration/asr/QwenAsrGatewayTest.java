package com.cloudtea.integration.asr;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class QwenAsrGatewayTest {
    @Test void qwenUsesBase64AudioChatProtocolAndLeavesOtherAsrModelsOnTheirAdapter() {
        assertThat(QwenAsrGateway.supports("qwen3-asr-flash")).isTrue();
        assertThat(QwenAsrGateway.supports("FunAudioLLM/SenseVoiceSmall")).isFalse();
        assertThat(QwenAsrGateway.supports("Qwen/Qwen3-ASR-1.7B")).isFalse();
        assertThat(QwenAsrGateway.supports("XingChenAGI/XingChenASR-V3.2-Ultra")).isFalse();
        var body=new ObjectMapper().valueToTree(QwenAsrGateway.requestBody("qwen3-asr-flash",new byte[]{0,1,(byte)255},"audio/mp3"));
        assertThat(body.path("messages").get(0).path("content").get(0).path("type").asText()).isEqualTo("input_audio");
        assertThat(body.path("messages").get(0).path("content").get(0).path("input_audio").path("data").asText()).isEqualTo("data:audio/mpeg;base64,AAH/");
        assertThat(body.path("stream").asBoolean()).isFalse();assertThat(body.path("asr_options").path("enable_itn").asBoolean()).isFalse();
        assertThat(body.has("tools")).isFalse();
    }
}
