package com.example.ragollama.agent.pipelines.executive;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.architecture.domain.ArchConsistencyMapperAgent;
import com.example.ragollama.agent.compliance.domain.PrivacyComplianceAgent;
import com.example.ragollama.agent.compliance.domain.ScaComplianceAgent;
import com.example.ragollama.agent.executive.domain.PolicyGuardianAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import com.example.ragollama.agent.security.domain.SastAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PolicyAndSafetyGovernorPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final SastAgent sastAgent;
    private final ArchConsistencyMapperAgent archConsistencyMapper;
    private final PrivacyComplianceAgent privacyComplianceAgent;
    private final ScaComplianceAgent scaComplianceAgent;
    private final PolicyGuardianAgent policyGuardianAgent;

    @Override
    public String getName() {
        return "policy-and-safety-governor-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(sastAgent, archConsistencyMapper, privacyComplianceAgent, scaComplianceAgent),
                List.of(policyGuardianAgent)
        );
    }
}
