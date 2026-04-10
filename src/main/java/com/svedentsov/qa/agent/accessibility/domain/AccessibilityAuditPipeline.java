package com.svedentsov.qa.agent.accessibility.domain;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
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
