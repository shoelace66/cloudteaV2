package com.cloudtea.integration.asr;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/transcriptions")
public class TranscriptionController {
    private final ActorContext actors;private final AsrGateway asr;
    public TranscriptionController(ActorContext actors,AsrGateway asr){this.actors=actors;this.asr=asr;}
    @PostMapping(consumes="multipart/form-data")
    Map<String,Object> transcribe(@RequestPart MultipartFile file,@RequestParam(defaultValue="16k_zh")String language)throws IOException{
        actors.require();if(file.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"EMPTY_AUDIO","语音文件不能为空");if(file.getSize()>3L*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"AUDIO_TOO_LARGE","短语音文件不能超过 3MB");String media=file.getContentType()==null?"":file.getContentType();if(media.equals("application/octet-stream")&&file.getOriginalFilename()!=null&&file.getOriginalFilename().toLowerCase().endsWith(".mp3"))media="audio/mp3";if(!media.matches("audio/(mpeg|mp3|wav|x-wav|mp4|aac)"))throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"UNSUPPORTED_AUDIO_TYPE","仅支持 MP3、WAV、M4A 或 AAC 短语音");if(!asr.configured())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_NOT_CONFIGURED","当前环境未配置短语音识别服务，请继续使用文字输入");var result=asr.transcribe(file.getBytes(),media,language);return Map.of("transcript",result.transcript(),"providerRequestId",result.providerRequestId(),"requiresUserConfirmation",true);}
}
