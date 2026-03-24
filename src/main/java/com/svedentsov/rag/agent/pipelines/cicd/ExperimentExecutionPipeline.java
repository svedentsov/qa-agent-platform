package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.ExperimentAnalysisAgent;
import com.svedentsov.rag.optimization.ExperimentManagerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ExperimentExecutionPipeline implements AgentPipeline {

    private final ExperimentManagerAgent managerAgent;
    private final ExperimentAnalysisAgent analysisAgent;

    @Override
    public String getName() {
        return "experiment-execution-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(managerAgent),
                List.of(analysisAgent)
        );
    }
}
