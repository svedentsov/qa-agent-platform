package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class AccessibilityAuditPipeline implements AgentPipeline {

    private final AccessibilityAuditorAgent accessibilityAuditorAgent;

    @Override
    public String getName() {
        return "accessibility-audit-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(accessibilityAuditorAgent)
        );
    }
}
