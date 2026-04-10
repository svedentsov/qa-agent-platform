package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.architecture.domain.ArchConsistencyMapperAgent;
import com.svedentsov.qa.agent.compliance.domain.PrivacyComplianceAgent;
import com.svedentsov.qa.agent.compliance.domain.ScaComplianceAgent;
import com.svedentsov.qa.agent.executive.domain.PolicyGuardianAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import com.svedentsov.qa.agent.security.domain.SastAgent;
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
