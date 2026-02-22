package com.example.ragollama.agent.pipelines.knowledge;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.ConsistencyCheckerAgent;
import com.example.ragollama.optimization.CrossValidatorAgent;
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
