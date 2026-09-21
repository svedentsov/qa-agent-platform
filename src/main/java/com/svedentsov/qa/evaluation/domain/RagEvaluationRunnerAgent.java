package com.svedentsov.qa.evaluation.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.RagEvaluationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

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
        UUID projectId = toUuid(context == null ? null : context.getInput("projectId"));
        if (projectId == null) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Оценка RAG остановлена: проект не указан.",
                    Map.of("errorCode", "RAG_EVALUATION_PROJECT_REQUIRED")
            ));
        }
        return evaluationService.evaluate(projectId)
                .map(result -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Оценка RAG завершена.",
                        Map.of("projectId", projectId.toString(), "evaluationResult", result)
                ));
    }

    private UUID toUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return UUID.fromString(text);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }
}
