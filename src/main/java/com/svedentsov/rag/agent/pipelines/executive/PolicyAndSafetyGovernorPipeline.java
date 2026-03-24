package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.architecture.domain.ArchConsistencyMapperAgent;
import com.svedentsov.rag.agent.compliance.domain.PrivacyComplianceAgent;
import com.svedentsov.rag.agent.compliance.domain.ScaComplianceAgent;
import com.svedentsov.rag.agent.executive.domain.PolicyGuardianAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.security.domain.SastAgent;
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
