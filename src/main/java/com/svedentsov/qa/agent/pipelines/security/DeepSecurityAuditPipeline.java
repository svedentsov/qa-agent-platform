package com.svedentsov.qa.agent.pipelines.security;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.security.domain.AuthRiskDetectorAgent;
import com.svedentsov.qa.agent.security.domain.RbacExtractorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class DeepSecurityAuditPipeline implements AgentPipeline {

    private final RbacExtractorAgent rbacExtractor;
    private final AuthRiskDetectorAgent riskDetector;

    @Override
    public String getName() {
        return "deep-security-audit-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(rbacExtractor),
                List.of(riskDetector)
        );
    }
}
