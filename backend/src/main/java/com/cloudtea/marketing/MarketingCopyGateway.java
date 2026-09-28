package com.cloudtea.marketing;

import com.cloudtea.merchantworkflow.WorkflowDtos.Channel;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;

public interface MarketingCopyGateway {
    boolean available();
    Generation generate(Channel channel,Map<String,Object> facts,String goal,String tone);
    Generation template(Channel channel,Map<String,Object> facts,String warning);
    record Generation(ObjectNode content,String mode,String model,List<String> warnings,Integer inputTokens,Integer outputTokens) {}
}
