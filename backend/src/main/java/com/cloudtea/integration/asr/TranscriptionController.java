package com.cloudtea.integration.asr;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Base64;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

@RestController
@RequestMapping("/api/v1/transcriptions")
public class TranscriptionController {
    private final ActorContext actors;private final AsrGateway asr;private final JdbcClient jdbc;private final MultipartAsrGateway multipart;
    private final QwenAsrGateway qwen;
    public TranscriptionController(ActorContext actors,AsrGateway asr,JdbcClient jdbc,QwenAsrGateway qwen,MultipartAsrGateway multipart){this.actors=actors;this.asr=asr;this.jdbc=jdbc;this.qwen=qwen;this.multipart=multipart;}
    @PostMapping(consumes="multipart/form-data")
    Map<String,Object> transcribe(@RequestPart MultipartFile file,@RequestParam(defaultValue="16k_zh")String language)throws IOException{
        actors.require();if(file.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"EMPTY_AUDIO","语音文件不能为空");if(file.getSize()>3L*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"AUDIO_TOO_LARGE","短语音文件不能超过 3MB");String media=file.getContentType()==null?"":file.getContentType();if(media.equals("application/octet-stream")&&file.getOriginalFilename()!=null&&file.getOriginalFilename().toLowerCase().endsWith(".mp3"))media="audio/mp3";if(!media.matches("audio/(mpeg|mp3|wav|x-wav|mp4|aac)"))throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"UNSUPPORTED_AUDIO_TYPE","仅支持 MP3、WAV、M4A 或 AAC 短语音");
        return transcribe(file.getBytes(),media,file.getOriginalFilename(),language);
    }
    /** JSON transport keeps binary audio out of gateways that only forward text bodies. */
    @PostMapping(consumes="application/json")
    Map<String,Object> transcribeJson(@Valid @RequestBody AudioRequest request) {
        actors.require();
        if(request.audioBase64().length()>4*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"AUDIO_TOO_LARGE","短语音文件不能超过 3MB");
        byte[] audio;
        try {audio=Base64.getDecoder().decode(request.audioBase64());}
        catch(IllegalArgumentException error){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_AUDIO_ENCODING","语音编码无效，请重新录音");}
        String media=request.mediaType();
        if(media==null||!media.matches("audio/(mpeg|mp3|wav|x-wav|mp4|aac)"))throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"UNSUPPORTED_AUDIO_TYPE","仅支持 MP3、WAV、M4A 或 AAC 短语音");
        if(audio.length==0)throw new ApiException(HttpStatus.BAD_REQUEST,"EMPTY_AUDIO","语音文件不能为空");
        if(audio.length>3*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"AUDIO_TOO_LARGE","短语音文件不能超过 3MB");
        return transcribe(audio,media,request.filename()==null?"voice.mp3":request.filename(),request.language()==null?"16k_zh":request.language());
    }
    public record AudioRequest(@NotBlank String audioBase64,@NotBlank @Size(max=32)String mediaType,
                               @Pattern(regexp="[A-Za-z0-9_.-]{1,120}")String filename,@Size(max=32)String language){}
    private Map<String,Object> transcribe(byte[] audio,String media,String filename,String language) {
        var configs=jdbc.sql("SELECT enabled,base_url,model,credential_env FROM external_service_config WHERE service_key='ASR'").query().listOfRows();
        if(!configs.isEmpty() && QwenAsrGateway.supports(Objects.toString(configs.getFirst().get("model"),""))) {
            var config=configs.getFirst();
            if(!Boolean.TRUE.equals(config.get("enabled")))throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_DISABLED","语音服务已在管理后台关闭");
            String url=Objects.toString(config.get("base_url"),""),credential=Objects.toString(config.get("credential_env"),"");
            String key=credential.isBlank()?"":System.getenv(credential);
            if(!url.startsWith("https://")||key==null||key.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_NOT_CONFIGURED","语音服务地址或凭据缺失");
            try {
                String transcript=qwen.transcribe(url,config.get("model").toString(),key,audio,media);
                usage("SUCCEEDED");return Map.of("transcript",transcript,"providerRequestId",UUID.randomUUID().toString(),"requiresUserConfirmation",true,"source","REAL_MODEL");
            }catch(Exception e){usage("FAILED");throw new ApiException(HttpStatus.BAD_GATEWAY,"ASR_PROVIDER_UNAVAILABLE","语音识别失败，请重试或使用文字");}
        }
        if(!configs.isEmpty()){var config=configs.getFirst();if(!Boolean.TRUE.equals(config.get("enabled")))throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_DISABLED","语音服务已在管理后台关闭");String url=Objects.toString(config.get("base_url"),"");String env=Objects.toString(config.get("credential_env"),"");String key=env.isBlank()?"":System.getenv(env);if(!url.startsWith("https://")||key==null||key.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_NOT_CONFIGURED","语音服务地址或凭据缺失");try{var result=multipart.transcribe(url,config.get("model").toString(),key,audio,media,filename);usage("SUCCEEDED");return Map.of("transcript",result.transcript(),"providerRequestId",result.requestId(),"requiresUserConfirmation",true,"source","REAL_MODEL");}catch(Exception e){usage("FAILED");throw new ApiException(HttpStatus.BAD_GATEWAY,"ASR_PROVIDER_UNAVAILABLE","语音识别失败，请重试或使用文字");}}
        if(!asr.configured())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"ASR_NOT_CONFIGURED","当前环境未配置短语音识别服务，请继续使用文字输入");try{var result=asr.transcribe(audio,media,language);usage("SUCCEEDED");return Map.of("transcript",result.transcript(),"providerRequestId",result.providerRequestId(),"requiresUserConfirmation",true,"source","REAL_MODEL");}catch(Exception e){usage("FAILED");throw e;}}
    private void usage(String status){jdbc.sql("INSERT INTO external_service_call(service_key,status) VALUES ('ASR',:status)").param("status",status).update();}
}
