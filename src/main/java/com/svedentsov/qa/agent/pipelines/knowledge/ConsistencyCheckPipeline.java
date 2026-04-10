package com.svedentsov.qa.agent.pipelines.knowledge;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.ConsistencyCheckerAgent;
import com.svedentsov.qa.optimization.CrossValidatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ConsistencyCheckPipeline implements AgentPipeline {

    private final ConsistencyCheckerAgent consistencyCheckerAgent;
    private final CrossValidatorAgent crossValidatorAgent;

    @Override
    public String getName() {
        return "consistency-check-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(consistencyCheckerAgent),
                List.of(crossValidatorAgent)
        );
    }
}
