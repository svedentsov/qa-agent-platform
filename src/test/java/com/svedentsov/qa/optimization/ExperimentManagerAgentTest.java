package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.evaluation.model.EvaluationResult;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExperimentManagerAgentTest {

    private final IsolatedEvaluationRunner evaluationRunner = mock(IsolatedEvaluationRunner.class);
    private final ExperimentManagerAgent agent = new ExperimentManagerAgent(evaluationRunner);

    @Test
    void dryRunValidatesExperimentWithoutRunningEvaluation() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "dryRun", true,
                "variants", Map.of(
                        "compactContext", Map.of("chunkLimit", 3),
                        "expandedContext", Map.of("chunkLimit", 8)
                )
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("Dry run");
        assertThat(result.details()).containsEntry("dryRun", true);
        assertThat(result.details()).containsEntry("variantCount", 2);
        assertThat(result.details()).containsEntry("plannedEvaluations", 3);

        @SuppressWarnings("unchecked")
        Map<String, Object> experimentResults = (Map<String, Object>) result.details().get("experimentResults");
        assertThat(experimentResults).containsKeys("baseline", "compactContext", "expandedContext");

        verifyNoInteractions(evaluationRunner);
    }

    @Test
    void runsLocalExperimentByDefaultWhenNotDryRun() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "dryRun", false,
                "variants", Map.of(
                        "compactContext", Map.of("chunkLimit", 3),
                        "expandedContext", Map.of("chunkLimit", 8)
                ),
                "evaluationSamples", Map.of(
                        "baseline", Map.of("f1", 0.62),
                        "compactContext", Map.of("f1", 0.71),
                        "expandedContext", Map.of("f1", 0.84)
                )
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("mode=local-evaluation-samples")
                .contains("variantCount=2")
                .contains("bestVariant=expandedContext")
                .contains("bestF1=0.84")
                .contains("baselineF1=0.62");
        assertThat(result.details()).containsEntry("mode", "local-evaluation-samples");
        assertThat(result.details()).containsEntry("bestVariant", "expandedContext");
        verifyNoInteractions(evaluationRunner);
    }

    @Test
    void executesBaselineAndVariantsWhenFullEvaluationRequested() {
        EvaluationResult evaluation = new EvaluationResult(1, 1.0, 1.0, 1.0, 1.0, 1.0, List.of(), Map.of());
        when(evaluationRunner.runEvaluationWithOverrides(Map.of())).thenReturn(Mono.just(evaluation));
        when(evaluationRunner.runEvaluationWithOverrides(Map.of("chunkLimit", 3))).thenReturn(Mono.just(evaluation));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "runFullEvaluation", true,
                "variants", Map.of("compactContext", Map.of("chunkLimit", 3))
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details()).containsKey("experimentResults");
        assertThat(result.details()).containsEntry("mode", "full-rag-evaluation");
        verify(evaluationRunner).runEvaluationWithOverrides(Map.of());
        verify(evaluationRunner).runEvaluationWithOverrides(Map.of("chunkLimit", 3));
    }
}
