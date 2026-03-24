package com.svedentsov.rag.agent.pipelines.compliance;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.compliance.domain.GeoLegalNavigatorAgent;
import com.svedentsov.rag.agent.compliance.domain.PrivacyComplianceAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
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
