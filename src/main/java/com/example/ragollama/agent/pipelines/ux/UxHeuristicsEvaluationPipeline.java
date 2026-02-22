package com.example.ragollama.agent.pipelines.ux;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.ux.domain.UxHeuristicsEvaluatorAgent;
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
