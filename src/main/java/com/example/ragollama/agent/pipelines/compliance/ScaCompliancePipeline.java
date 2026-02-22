package com.example.ragollama.agent.pipelines.compliance;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.compliance.domain.ScaComplianceAgent;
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
