package com.example.ragollama.agent.copilot;

import com.example.ragollama.agent.AgentContext;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
public class CopilotSession implements Serializable {

    private final List<ChatMessage> history = new ArrayList<>();
    private final Map<String, Object> accumulatedContext = new HashMap<>();

    @Setter
    private transient Map<String, Object> lastAgentResult;

    public void addMessage(ChatMessage message) {
        this.history.add(message);
    }

    public void updateContext(Map<String, Object> newDetails) {
        this.accumulatedContext.putAll(newDetails);
    }

    public AgentContext toAgentContext() {
        return new AgentContext(this.accumulatedContext);
    }

    public record ChatMessage(Role role, String content) implements Serializable {
    }

    public enum Role {
        USER, ASSISTANT
    }
}
