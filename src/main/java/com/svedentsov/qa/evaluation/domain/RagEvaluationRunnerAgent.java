package com.svedentsov.qa.evaluation.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.RagEvaluationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class RagEvaluationRunnerAgent implements ToolAgent {

    private final RagEvaluationService evaluationService;

    @Override
    public String getName() {
        return "rag-evaluation-runner";
    }

    @Override
    public String getDescription() {
        return "Запускает полную оценку RAG по эталонному набору данных.";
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
                        "Оценка RAG завершена.",
                        Map.of("evaluationResult", result)
                ));
    }
}
