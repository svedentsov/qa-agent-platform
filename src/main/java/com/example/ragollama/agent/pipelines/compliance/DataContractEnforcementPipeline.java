package com.example.ragollama.agent.pipelines.compliance;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.datacontract.domain.DataContractEnforcerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class DataContractEnforcementPipeline implements AgentPipeline {

    private final DataContractEnforcerAgent enforcerAgent;

    @Override
    public String getName() {
        return "data-contract-enforcement-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(enforcerAgent)
        );
    }
}
