package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentWorkflowResponseComposerTest {

    private final AgentWorkflowResponseComposer composer = new AgentWorkflowResponseComposer();

    @Test
    void summarizeResultsPrefersPrimaryDetailsAndSkipsWorkflowTraceAgent() {
        AgentResult traceResult = new AgentResult(
                AgentPipelineExecutionService.PIPELINE_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "trace",
                Map.of("answer", "technical trace")
        );
        AgentResult userResult = new AgentResult(
                "planner",
                AgentResult.Status.SUCCESS,
                "summary fallback",
                Map.of("response", "visible answer")
        );

        assertThat(composer.summarizeResults(List.of(traceResult, userResult)))
                .isEqualTo("visible answer");
    }

    @Test
    void summarizeResultsReadsNestedDataBeforeSummaryFallback() {
        AgentResult result = new AgentResult(
                "nested",
                AgentResult.Status.SUCCESS,
                "summary fallback",
                Map.of("data", Map.of("message", "nested answer"))
        );

        assertThat(composer.summarizeResults(List.of(result))).isEqualTo("nested answer");
    }

    @Test
    void summarizeResultsUsesStatusFallbackAndFormatsMultipleVisibleResults() {
        AgentResult first = new AgentResult(
                "alpha",
                AgentResult.Status.SUCCESS,
                "",
                Map.of()
        );
        AgentResult second = new AgentResult(
                "",
                AgentResult.Status.FAILURE,
                "нужно проверить",
                Map.of()
        );

        assertThat(composer.summarizeResults(List.of(first, second)))
                .isEqualTo("""
                        Агентский сценарий завершен:
                        - alpha: Статус: успешно
                        - агент: нужно проверить""");
    }

    @Test
    void summarizeResultsReturnsNoResultWhenOnlyTraceOrEmptyInput() {
        AgentResult traceResult = new AgentResult(
                AgentPipelineExecutionService.PIPELINE_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "trace",
                Map.of("answer", "technical trace")
        );

        assertThat(composer.summarizeResults(null))
                .isEqualTo("Агентский сценарий завершился без результата.");
        assertThat(composer.summarizeResults(List.of(traceResult)))
                .isEqualTo("Агентский сценарий завершился без результата.");
    }

    @Test
    void userFacingFailureMessageNeverExposesInternalExceptionDetails() {
        IllegalStateException internalError = new IllegalStateException("R2DBC ROLLBACK internal_table");

        assertThat(composer.userFacingFailureMessage(internalError, AgentRuntimeStatus.FAILED))
                .isEqualTo(AgentWorkflowResponseComposer.WORKFLOW_FAILED_MESSAGE)
                .doesNotContain("R2DBC", "ROLLBACK", "internal_table");
        assertThat(composer.userFacingFailureMessage(internalError, AgentRuntimeStatus.INCOMPLETE))
                .isEqualTo(AgentWorkflowResponseComposer.WORKFLOW_INCOMPLETE_MESSAGE)
                .doesNotContain("R2DBC", "ROLLBACK", "internal_table");
        assertThat(composer.userFacingFailureMessage(internalError, AgentRuntimeStatus.TIMEOUT))
                .isEqualTo(AgentWorkflowResponseComposer.WORKFLOW_TIMEOUT_MESSAGE)
                .doesNotContain("R2DBC", "ROLLBACK", "internal_table");
    }
}
