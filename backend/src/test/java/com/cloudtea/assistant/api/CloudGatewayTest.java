package com.cloudtea.assistant.api;

import com.cloudtea.integration.asr.TencentAsrGateway;
import com.cloudtea.integration.ocr.TencentOcrGateway;
import com.cloudtea.shared.api.ApiException;
import com.tencentcloudapi.asr.v20190614.AsrClient;
import com.tencentcloudapi.asr.v20190614.models.*;
import com.tencentcloudapi.ocr.v20181119.OcrClient;
import com.tencentcloudapi.ocr.v20181119.models.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class CloudGatewayTest {
    @Test void ocrPreservesProviderTextAndReferenceWithoutAutoPublishing()throws Exception{
        var client=mock(OcrClient.class);var response=new GeneralAccurateOCRResponse();response.setRequestId("ocr-fixture-1");var line=new TextDetection();line.setDetectedText("绿茶 100g");line.setConfidence(97L);response.setTextDetections(new TextDetection[]{line});when(client.GeneralAccurateOCR(any())).thenReturn(response);
        var result=new TencentOcrGateway(client).recognize(new byte[]{1,2,3},"image/png");assertThat(result.text()).isEqualTo("绿茶 100g");assertThat(result.blocks().getFirst().confidence()).isEqualTo(.97);assertThat(result.providerRequestId()).isEqualTo("ocr-fixture-1");
        verify(client).GeneralAccurateOCR(argThat(r->"AQID".equals(r.getImageBase64())&&r.getImageUrl()==null));
    }
    @Test void asrUsesInlineAudioAndDoesNotInventConfidence()throws Exception{
        var client=mock(AsrClient.class);var response=new SentenceRecognitionResponse();response.setRequestId("asr-fixture-1");response.setResult("我不喜欢苦味");when(client.SentenceRecognition(any())).thenReturn(response);
        var result=new TencentAsrGateway(client).transcribe(new byte[]{1,2,3},"audio/mp3","16k_zh");assertThat(result.transcript()).isEqualTo("我不喜欢苦味");assertThat(result.confidence()).isNull();verify(client).SentenceRecognition(argThat(r->r.getSourceType()==1L&&r.getDataLen()==3L&&r.getUrl()==null));
    }
    @Test void rejectsOversizedAudioBeforePaidCall(){var client=mock(AsrClient.class);assertThatThrownBy(()->new TencentAsrGateway(client).transcribe(new byte[3*1024*1024+1],"audio/mp3","16k_zh")).isInstanceOf(ApiException.class);verifyNoInteractions(client);}
    @Test void providerFailureHasStableErrorWithoutCredentialDetails()throws Exception{var client=mock(AsrClient.class);when(client.SentenceRecognition(any())).thenThrow(new RuntimeException("private-provider-detail"));assertThatThrownBy(()->new TencentAsrGateway(client).transcribe(new byte[]{1},"audio/mp3","16k_zh")).isInstanceOf(ApiException.class).hasMessage("语音识别失败，请重试或使用文字");}
}
