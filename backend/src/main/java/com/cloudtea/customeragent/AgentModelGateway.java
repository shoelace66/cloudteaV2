package com.cloudtea.customeragent;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** OpenAI-compatible tool-calling boundary. Test doubles never become production fallbacks. */
public interface AgentModelGateway {
    boolean available();
    String classify(List<Map<String,Object>> messages);
    Reply next(List<Map<String,Object>> messages, List<Map<String,Object>> tools);
    record ToolCall(String id, String name, JsonNode arguments) {}
    record Reply(String text, List<ToolCall> calls) {}
}
