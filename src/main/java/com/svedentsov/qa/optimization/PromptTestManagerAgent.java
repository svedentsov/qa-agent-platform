package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.model.EvaluationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class PromptTestManagerAgent implements ToolAgent {

    private final IsolatedEvaluationRunner evaluationRunner;

    @Override
    public String getName() {
        return "prompt-test-manager";
    }

    @Override
    public String getDescription() {
        return "Оркестрирует A/B-тест для новой версии промпта.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("promptName") && context.payload().containsKey("newPromptContent");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String promptName = (String) context.payload().get("promptName");
        String newPromptContent = (String) context.payload().get("newPromptContent");

        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: prompt A/B test workflow validated without running RAG evaluation.",
                    Map.of(
                            "experimentResults", Map.of(
                                    "baseline", Map.of("wouldRunEvaluation", true, "promptName", promptName),
                                    "variant", Map.of("wouldRunEvaluation", true, "promptName", promptName, "overrideLength", newPromptContent.length())
                            ),
                            "dryRun", true
                    )
            ));
        }

        log.info("Запуск A/B-теста для промпта '{}'", promptName);

        Mono<EvaluationResult> baselineMono = evaluationRunner.runWithPromptOverride(promptName, null);
        Mono<EvaluationResult> variantMono = evaluationRunner.runWithPromptOverride(promptName, newPromptContent);

        return Mono.zip(baselineMono, variantMono)
                .map(tuple -> {
                    Map<String, Object> results = new HashMap<>();
                    results.put("baseline", tuple.getT1());
                    results.put("variant", tuple.getT2());

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "A/B-тестирование промпта завершено.",
                            Map.of("experimentResults", results)
                    );
                });
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
