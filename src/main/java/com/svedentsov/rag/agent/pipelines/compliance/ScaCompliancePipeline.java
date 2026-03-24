package com.svedentsov.rag.agent.pipelines.compliance;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.compliance.domain.ScaComplianceAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ScaCompliancePipeline implements AgentPipeline {

    private final ScaComplianceAgent scaComplianceAgent;

    @Override
    public String getName() {
        return "sca-compliance-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(scaComplianceAgent)
        );
    }
}
