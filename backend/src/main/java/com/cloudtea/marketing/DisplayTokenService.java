package com.cloudtea.marketing;

import com.cloudtea.merchantworkflow.WorkflowConfiguration;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
public class DisplayTokenService {
    private final WorkflowConfiguration config;private final WorkflowRepository db;
    public DisplayTokenService(WorkflowConfiguration config,WorkflowRepository db){this.config=config;this.db=db;}
    public String sign(Map<String,Object> scope) {
        Map<String,Object> claims=new LinkedHashMap<>(scope);claims.put("exp",Instant.now().plusSeconds(600).getEpochSecond());claims.put("v",1);
        String payload=Base64.getUrlEncoder().withoutPadding().encodeToString(db.write(claims).getBytes(StandardCharsets.UTF_8));return payload+"."+signature(payload);
    }
    public JsonNode verify(String value) {
        try {
            if(value==null||value.length()>3000)throw new IllegalArgumentException();
            String[] parts=value.split("\\.",-1);
            if(parts.length!=2||!MessageDigest.isEqual(signature(parts[0]).getBytes(StandardCharsets.US_ASCII),parts[1].getBytes(StandardCharsets.US_ASCII)))throw new IllegalArgumentException();
            var claims=db.json.readTree(Base64.getUrlDecoder().decode(parts[0]));
            if(claims.path("v").asInt()!=1||claims.path("exp").asLong()<=Instant.now().getEpochSecond())throw new IllegalArgumentException();
            for(String key:List.of("tenantId","storeId","campaignId","releaseId","placementId","creativeId","skuId"))UUID.fromString(claims.path(key).asText());
            return claims;
        }catch(ApiException ex){throw ex;}
        catch(Exception ex){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_DISPLAY_TOKEN","推广凭证无效或已过期，请刷新");}
    }
    private String signature(String payload) {
        if(config.signingKey().getBytes(StandardCharsets.UTF_8).length<32)throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"MARKETING_SIGNING_UNAVAILABLE","推广签名服务尚未配置");
        try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(config.signingKey().getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.US_ASCII)));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
}
