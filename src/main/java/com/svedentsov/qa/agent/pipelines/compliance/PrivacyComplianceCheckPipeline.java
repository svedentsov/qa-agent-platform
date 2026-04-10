package com.svedentsov.qa.agent.pipelines.compliance;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.compliance.domain.GeoLegalNavigatorAgent;
import com.svedentsov.qa.agent.compliance.domain.PrivacyComplianceAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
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
