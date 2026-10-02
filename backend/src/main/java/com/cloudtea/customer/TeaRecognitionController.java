package com.cloudtea.customer;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@RestController
@RequestMapping("/api/v1/me/tea-recognition")
public class TeaRecognitionController {
    private final ActorContext actors;private final JdbcClient jdbc;private final ObjectMapper json;private final RestClient client;
    public TeaRecognitionController(ActorContext actors,JdbcClient jdbc,ObjectMapper json){this.actors=actors;this.jdbc=jdbc;this.json=json;
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(3000);factory.setReadTimeout(12000);
        this.client=RestClient.builder().requestFactory(factory).build();}
    @GetMapping("/demo")
    Map<String,Object> example(){actors.requireCustomer();return Map.of("source","DEMO_PRESET","candidate","绿茶（预置示例）",
            "features",List.of("干茶色泽偏绿","条索较细"),"uncertainty","仅用于展示界面，不能判断任意实拍图片；产地、品种和品质需更多证据","confidence","LOW");}
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Map<String,Object> recognize(@RequestParam("file")MultipartFile file){actors.requireCustomer();
        if(file.isEmpty()||file.getSize()>4*1024*1024||!Set.of("image/jpeg","image/png").contains(file.getContentType()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"IMAGE_INVALID","请上传 4MB 以内的 JPG 或 PNG 茶叶照片");
        var configs=jdbc.sql("SELECT enabled,base_url,model,credential_env FROM external_service_config WHERE service_key='VISION_AI'").query().listOfRows();
        if(configs.isEmpty()||!Boolean.TRUE.equals(configs.getFirst().get("enabled")))throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"VISION_NOT_CONFIGURED","图片识茶尚未配置真实视觉模型，可查看预置示例");
        var config=configs.getFirst();String env=Objects.toString(config.get("credential_env"),"");String key=env.isBlank()?"":System.getenv(env);
        if(key==null||key.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"VISION_KEY_MISSING","视觉模型凭据未配置");
        String url=Objects.toString(config.get("base_url"),"").replaceAll("/+$","")+"/chat/completions";
        if(!url.startsWith("https://"))throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"VISION_URL_INVALID","视觉服务地址必须使用 HTTPS");
        String mime=file.getContentType();
        try{
            String image="data:"+mime+";base64,"+Base64.getEncoder().encodeToString(file.getBytes());
            Map<String,Object> body=Map.of("model",config.get("model"),"max_tokens",350,"messages",List.of(Map.of("role","user","content",List.of(
                    Map.of("type","text","text","仅依据照片中干茶或叶底的可见外观，给出候选茶类、可见特征和无法确定之处。若看不到茶叶，应将candidate设为无法判断、confidence设为LOW，并说明原因。不要推断产地、功效、品质或具体商品。严格输出JSON对象：candidate字符串，features字符串数组，uncertainty字符串，confidence为LOW/MEDIUM/HIGH。"),
                    Map.of("type","image_url","image_url",Map.of("url",image))))));
            JsonNode result=client.post().uri(url).header("Authorization","Bearer "+key).body(body).retrieve().body(JsonNode.class);
            String content=result.path("choices").path(0).path("message").path("content").asText("");
            JsonNode parsed=json.readTree(content);
            String candidate=parsed.path("candidate").asText("").strip(),uncertainty=parsed.path("uncertainty").asText("").strip(),confidence=parsed.path("confidence").asText("LOW");
            if(candidate.isBlank()||uncertainty.isBlank()||!Set.of("LOW","MEDIUM","HIGH").contains(confidence))throw new IllegalArgumentException("invalid vision output");
            List<String> features=new ArrayList<>();parsed.path("features").forEach(node->{if(node.isTextual()&&features.size()<5)features.add(node.asText().substring(0,Math.min(100,node.asText().length())));});
            usage("SUCCEEDED");return Map.of("source","REAL_MODEL","candidate",candidate.substring(0,Math.min(100,candidate.length())),"features",features,"uncertainty",uncertainty.substring(0,Math.min(300,uncertainty.length())),"confidence",confidence);
        }catch(Exception ex){usage("FAILED");throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"VISION_UNAVAILABLE","真实识茶暂不可用，请稍后重试");}
    }
    private void usage(String status){jdbc.sql("INSERT INTO external_service_call(service_key,status) VALUES ('VISION_AI',:status)").param("status",status).update();}
}
