package com.example.ragollama.agent.pipelines.security;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.security.domain.AuthRiskDetectorAgent;
import com.example.ragollama.agent.security.domain.RbacExtractorAgent;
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
