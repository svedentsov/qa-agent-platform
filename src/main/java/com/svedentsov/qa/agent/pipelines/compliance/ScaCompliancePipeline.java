package com.svedentsov.qa.agent.pipelines.compliance;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.compliance.domain.ScaComplianceAgent;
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
