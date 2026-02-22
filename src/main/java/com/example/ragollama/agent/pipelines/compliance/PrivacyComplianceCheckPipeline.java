package com.example.ragollama.agent.pipelines.compliance;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.compliance.domain.GeoLegalNavigatorAgent;
import com.example.ragollama.agent.compliance.domain.PrivacyComplianceAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PrivacyComplianceCheckPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final PrivacyComplianceAgent privacyComplianceAgent;
    private final GeoLegalNavigatorAgent geoLegalNavigatorAgent;

    @Override
    public String getName() {
        return "privacy-compliance-check-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(privacyComplianceAgent, geoLegalNavigatorAgent)
        );
    }
}
