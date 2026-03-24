package com.svedentsov.rag.agent.pipelines.compliance;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.datacontract.domain.DataContractEnforcerAgent;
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
