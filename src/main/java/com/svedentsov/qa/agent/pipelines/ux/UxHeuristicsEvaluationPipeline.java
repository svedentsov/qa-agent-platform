package com.svedentsov.qa.agent.pipelines.ux;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.ux.domain.UxHeuristicsEvaluatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class UxHeuristicsEvaluationPipeline implements AgentPipeline {

    private final UxHeuristicsEvaluatorAgent heuristicsEvaluator;

    @Override
    public String getName() {
        return "ux-heuristics-evaluation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(heuristicsEvaluator));
    }
}
