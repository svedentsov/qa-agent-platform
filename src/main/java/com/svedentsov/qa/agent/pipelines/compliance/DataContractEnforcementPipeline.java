package com.svedentsov.qa.agent.pipelines.compliance;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.datacontract.domain.DataContractEnforcerAgent;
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
