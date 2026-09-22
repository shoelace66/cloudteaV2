package com.cloudtea.integration.asr;

import com.cloudtea.shared.api.ApiException;
import com.tencentcloudapi.asr.v20190614.AsrClient;
import com.tencentcloudapi.asr.v20190614.models.SentenceRecognitionRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
@ConditionalOnProperty(name="cloudtea.tencent.asr-enabled",havingValue="true")
public class TencentAsrGateway implements AsrGateway {
    private final AsrClient client;
    public TencentAsrGateway(AsrClient client){this.client=client;}
    public boolean configured(){return true;}
    public Result transcribe(byte[] audio,String mediaType,String language){
        if(audio.length>3*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"AUDIO_TOO_LARGE","短语音不能超过 3MB 或 60 秒");
        if(!Set.of("16k_zh","16k_en","16k_yue").contains(language))throw new ApiException(HttpStatus.BAD_REQUEST,"UNSUPPORTED_LANGUAGE","请选择支持的识别语言");
        String format=switch(mediaType){case "audio/mpeg","audio/mp3"->"mp3";case "audio/wav","audio/x-wav"->"wav";case "audio/mp4"->"m4a";case "audio/aac"->"aac";default->throw new ApiException(HttpStatus.BAD_REQUEST,"UNSUPPORTED_AUDIO_TYPE","不支持此音频格式");};
        try{var request=new SentenceRecognitionRequest();request.setEngSerViceType(language);request.setSourceType(1L);request.setSubServiceType(2L);request.setVoiceFormat(format);request.setData(Base64.getEncoder().encodeToString(audio));request.setDataLen((long)audio.length);
            var response=client.SentenceRecognition(request);
            // SentenceRecognition has no utterance-level confidence. Do not invent one.
            return new Result(response.getRequestId(),response.getResult(),null);
        }catch(Exception e){throw new ApiException(HttpStatus.BAD_GATEWAY,"ASR_PROVIDER_UNAVAILABLE","语音识别失败，请重试或使用文字");}
    }
}
