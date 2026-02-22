package com.example.ragollama.agent.pipelines.security;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.compliance.domain.PrivacyComplianceAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import com.example.ragollama.agent.security.domain.AuthRiskDetectorAgent;
import com.example.ragollama.agent.security.domain.RbacExtractorAgent;
import com.example.ragollama.agent.security.domain.SastAgent;
import com.example.ragollama.agent.security.domain.SecurityReportAggregatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class FullSecurityAuditPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final SastAgent sastAgent;
    private final RbacExtractorAgent rbacExtractor;
    private final AuthRiskDetectorAgent authRiskDetector;
    private final PrivacyComplianceAgent privacyComplianceAgent;
    private final SecurityReportAggregatorAgent aggregatorAgent;

    @Override
    public String getName() {
        return "full-security-audit-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(sastAgent, rbacExtractor, privacyComplianceAgent),
                List.of(authRiskDetector),
                List.of(aggregatorAgent)
        );
    }
}
