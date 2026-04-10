package com.svedentsov.qa.agent.pipelines.knowledge;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.evaluation.RagEvaluationService;
import com.svedentsov.qa.evaluation.domain.EvaluationComparatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class KnowledgeCiCdPipeline implements AgentPipeline {

    private final RagEvaluationService evaluationService;
    private final EvaluationComparatorAgent comparatorAgent;

    @Override
    public String getName() {
        return "knowledge-ci-cd-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        QaAgent evaluationStep = new QaAgent() {
            @Override
            public String getName() {
                return "rag-evaluation-runner";
            }

            @Override
            public String getDescription() {
                return "Запускает полный прогон оценки по золотому датасету.";
            }

            @Override
            public boolean canHandle(AgentContext context) {
                return true;
            }

            @Override
            public Mono<AgentResult> execute(AgentContext context) {
                return evaluationService.evaluate()
                        .map(result -> new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Оценка успешно завершена.",
                                Map.of("evaluationResult", result)
                        ));
            }
        };

        return List.of(
                List.of(evaluationStep),
                List.of(comparatorAgent)
        );
    }
}
