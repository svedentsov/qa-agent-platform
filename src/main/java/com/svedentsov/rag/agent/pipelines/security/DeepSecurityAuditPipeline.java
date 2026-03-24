package com.svedentsov.rag.agent.pipelines.security;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.security.domain.AuthRiskDetectorAgent;
import com.svedentsov.rag.agent.security.domain.RbacExtractorAgent;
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
