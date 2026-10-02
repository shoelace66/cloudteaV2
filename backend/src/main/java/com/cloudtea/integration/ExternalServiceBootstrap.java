package com.cloudtea.integration;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Restore deployment defaults after demo DB initialization; keep administrator edits intact. */
@Component
public class ExternalServiceBootstrap implements ApplicationRunner {
    private final JdbcClient jdbc;
    private final Environment env;
    public ExternalServiceBootstrap(JdbcClient jdbc, Environment env) { this.jdbc=jdbc;this.env=env; }
    @Override @Transactional public void run(ApplicationArguments args) {
        seed("TEXT_AI","TEXT");seed("VISION_AI","VISION");seed("ASR","ASR");
    }
    private void seed(String service,String prefix) {
        String baseUrl=env.getProperty("CLOUDTEA_"+prefix+"_BASE_URL","");
        String model=env.getProperty("CLOUDTEA_"+prefix+"_MODEL","");
        String credential=env.getProperty("CLOUDTEA_"+prefix+"_CREDENTIAL_ENV","");
        if (!baseUrl.startsWith("https://") || model.isBlank() || !credential.matches("[A-Z][A-Z0-9_]{0,119}")) return;
        if (env.getProperty(credential,"").isBlank()) return;
        boolean enabled=Boolean.parseBoolean(env.getProperty("CLOUDTEA_"+prefix+"_ENABLED","true"));
        int inserted=jdbc.sql("""
            INSERT INTO external_service_config(service_key,enabled,base_url,model,credential_env)
            VALUES (:service,:enabled,:url,:model,:credential)
            ON CONFLICT(service_key) DO NOTHING
            """).param("service",service).param("enabled",enabled).param("url",baseUrl)
                .param("model",model).param("credential",credential).update();
        if(inserted==1)jdbc.sql("""
            INSERT INTO audit_log(action,resource_type,resource_id,detail)
            VALUES ('EXTERNAL_SERVICE_BOOTSTRAP','external_service',:service,'{"source":"deployment-default"}'::jsonb)
            """).param("service",service).update();
    }
}
