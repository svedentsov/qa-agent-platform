package com.svedentsov.qa.agent.pipelines.knowledge;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.evaluation.domain.EvaluationComparatorAgent;
import com.svedentsov.qa.evaluation.domain.RagEvaluationRunnerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class KnowledgeCiCdPipeline implements AgentPipeline {

    private final RagEvaluationRunnerAgent evaluationRunnerAgent;
    private final EvaluationComparatorAgent comparatorAgent;

    @Override
    public String getName() {
        return "knowledge-ci-cd-pipeline";
    }

    @Override
    public boolean requiresApproval() {
        return true;
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(evaluationRunnerAgent),
                List.of(comparatorAgent)
        );
    }
}
