package com.cloudtea.customeragent;

import com.cloudtea.assistant.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.util.*;

@Component
public class CompatibleAgentModelGateway implements AgentModelGateway {
    private final AiProperties properties;
    private final ObjectMapper json;
    private final RestClient client;
    private com.cloudtea.integration.ExternalAiService services;
    public CompatibleAgentModelGateway(AiProperties properties,ObjectMapper json) {
        this.properties=properties;this.json=json;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.chat().connectTimeoutMs());
        factory.setReadTimeout(properties.chat().responseTimeoutMs());
        client=RestClient.builder().requestFactory(factory).build();
    }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void services(com.cloudtea.integration.ExternalAiService value){this.services=value;}
    private com.cloudtea.integration.ExternalAiService.Config config(){return services==null?new com.cloudtea.integration.ExternalAiService.Config(properties.enabled(),properties.chat().compatibleBaseUrl(),properties.chat().model(),properties.chat().apiKey()):services.text(properties);}
    public boolean available(){return config().available();}
    public String classify(List<Map<String,Object>> messages) {
        var reply=next(messages,List.of());
        return reply.calls().isEmpty()?reply.text():"";
    }
    public Reply next(List<Map<String,Object>> messages,List<Map<String,Object>> tools) {
        if(!available())throw new ModelFailure("MODEL_DISABLED");
        try {
            var selected=config();
            var body=new LinkedHashMap<String,Object>();
            body.put("model",selected.model());body.put("messages",messages);
            if(!tools.isEmpty()){
                body.put("tools",tools);
                body.put("tool_choice","auto");
            }
            body.put("enable_thinking",false);
            body.put("max_tokens",Math.max(1024,properties.chat().maxOutputTokens()));
            JsonNode result=client.post().uri(selected.baseUrl().replaceAll("/+$","")+"/chat/completions")
                    .header("Authorization","Bearer "+selected.apiKey()).body(body).retrieve().body(JsonNode.class);
            if(result==null)throw new ModelFailure("MODEL_INVALID_RESPONSE");
            JsonNode choice=result.path("choices").path(0),message=choice.path("message");
            if("length".equals(choice.path("finish_reason").asText()))throw new ModelFailure("MODEL_TRUNCATED");
            var calls=new ArrayList<ToolCall>();var ids=new HashSet<String>();
            for(JsonNode call:message.path("tool_calls")) {
                String id=call.path("id").asText(),name=call.path("function").path("name").asText();
                String raw=call.path("function").path("arguments").asText();
                if(!"function".equals(call.path("type").asText()) || id.isBlank() || id.length()>100 || name.isBlank() || name.length()>80
                        || raw.length()>10000 || !ids.add(id) || calls.size()>=8)throw new ModelFailure("MODEL_INVALID_TOOL_CALL");
                JsonNode args=json.readTree(raw);
                if(args==null || !args.isObject())throw new ModelFailure("MODEL_INVALID_TOOL_ARGUMENTS");
                calls.add(new ToolCall(id,name,args));
            }
            String text=message.path("content").asText("");
            if(text.length()>12000 || (text.isBlank() && calls.isEmpty()))throw new ModelFailure("MODEL_EMPTY_RESPONSE");
            return new Reply(text,List.copyOf(calls));
        } catch(ModelFailure ex){throw ex;}
        catch(Exception ex){throw new ModelFailure("MODEL_UNAVAILABLE");} // Never expose provider headers or credentials.
    }
    public static class ModelFailure extends RuntimeException {
        public ModelFailure(String code){super(code);}
    }
}
