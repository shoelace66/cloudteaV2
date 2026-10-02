package com.cloudtea.integration;

import com.cloudtea.assistant.config.AiProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
public class ExternalAiService {
    private final JdbcClient jdbc;
    public ExternalAiService(JdbcClient jdbc){this.jdbc=jdbc;}
    public Config text(AiProperties fallback){
        var rows=jdbc.sql("SELECT enabled,base_url,model,credential_env FROM external_service_config WHERE service_key='TEXT_AI'").query().listOfRows();
        if(rows.isEmpty())return new Config(fallback.enabled(),fallback.chat().compatibleBaseUrl(),fallback.chat().model(),fallback.chat().apiKey());
        var row=rows.getFirst();String env=Objects.toString(row.get("credential_env"),"");String key=env.isBlank()?"":System.getenv(env);
        return new Config(Boolean.TRUE.equals(row.get("enabled")),Objects.toString(row.get("base_url"),""),Objects.toString(row.get("model"),""),key);
    }
    public record Config(boolean enabled,String baseUrl,String model,String apiKey){public boolean available(){return enabled&&(baseUrl.startsWith("https://")||baseUrl.startsWith("http://localhost")||baseUrl.startsWith("http://127.0.0.1"))&&!model.isBlank()&&apiKey!=null&&!apiKey.isBlank();}}
}
