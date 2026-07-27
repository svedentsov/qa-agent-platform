package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCompletionStepTest {
    private static final Instant NOW = Instant.parse("2026-07-12T00:00:00Z");

    @Test
    void emptyResultFailsClosed() {
        StepVerifier.create(step(new AgentWorkflowProperties()).verify(null))
                .expectErrorMessage("runtime loop produced no typed result")
                .verify();
    }

    @Test
    void pendingApprovalKeepsActualCapabilityCallCount() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeCompletionStep step = step(properties);
        AgentRuntimeBudget budget = new AgentRuntimeBudget(10, 10, 60, 10_000, 100);
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(Map.of(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget)),
                null,
                List.of(),
                4);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "writer", AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "approval required", Map.of());
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(step.pendingApproval(state, trace, observation, 3))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeStatus.PENDING_APPROVAL);
                    Map<?, ?> details = (Map<?, ?>) result.trace().getLast().get("details");
                    Map<?, ?> budgetDetails = (Map<?, ?>) details.get("budget");
                    assertThat(budgetDetails.get("capabilityCalls")).isEqualTo(3);
                })
                .verifyComplete();
    }

    @Test
    void pendingApprovalCommitsTheSameOrderedAndBoundedEvidenceManifestAsItsContextPacket() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setSignedContextPacketMaxEvidence(2);
        AgentRuntimeCompletionStep step = step(properties);
        UUID firstEvidence = UUID.randomUUID();
        UUID secondEvidence = UUID.randomUUID();
        UUID beyondPacketLimit = UUID.randomUUID();
        AgentRuntimeObservation evidenceObservation = new AgentRuntimeObservation(
                "source-tool",
                AgentRuntimeObservation.Status.SUCCESS,
                "evidence committed",
                Map.of(
                        AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS,
                        List.of(
                                firstEvidence.toString(),
                                firstEvidence.toString(),
                                secondEvidence.toString(),
                                beyondPacketLimit.toString())));
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(Map.of()),
                null,
                List.of(evidenceObservation),
                1);
        AgentRuntimeObservation pending = new AgentRuntimeObservation(
                "writer",
                AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "approval required",
                Map.of());

        StepVerifier.create(step.pendingApproval(state, new ArrayList<>(), pending, 1))
                .assertNext(result -> assertThat(result.usedEvidenceIds())
                        .containsExactly(firstEvidence, secondEvidence))
                .verifyComplete();
    }

    @Test
    void timeoutPreservesAlreadyCommittedObservations() {
        AgentRuntimeCompletionStep step = step(new AgentWorkflowProperties());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "read", AgentRuntimeObservation.Status.SUCCESS, "committed", Map.of());
        AgentRuntimeState state = new AgentRuntimeState(
                null, new AgentContext(Map.of()), null, List.of(observation), 1);
        AgentRuntimeDeadline deadline = new AgentRuntimeDeadline(NOW);

        StepVerifier.create(step.timeout(
                        state,
                        new ArrayList<>(),
                        (AgentRuntimeCorrelationIds) null,
                        deadline,
                        new AgentRuntimeDeadlineExceededException(NOW, "planner-decision")))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeStatus.TIMEOUT);
                    assertThat(result.observations()).containsExactly(observation);
                })
                .verifyComplete();
    }

    @Test
    void terminalDelegationObservationCompletesParentWithChildSynthesisWithoutPlannerReentry() {
        AgentRuntimeCompletionStep step = step(new AgentWorkflowProperties());
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        String synthesis = "The synthetic timeout is caused by the exhausted connection pool.";
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                synthesis,
                Map.of(
                        "target", "root-cause-analyzer",
                        "parentExecutionId", parentExecutionId.toString(),
                        "childExecutionId", childExecutionId.toString(),
                        "terminalAnswer", true,
                        "terminalAnswerReason", "EXPLICIT_DELEGATION_SUCCESS",
                        "delegatedResultSynthesized", true
                )
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(Map.of()),
                null,
                List.of(observation),
                1
        );

        AgentRuntimeCompletionStep.TerminalObservation terminal = step.terminalObservation(state);

        assertThat(terminal).isNotNull();
        assertThat(terminal.answer()).isEqualTo(synthesis);
        assertThat(terminal.successful()).isTrue();
        StepVerifier.create(step.terminalObservation(state, new ArrayList<>(), 1, terminal))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                    assertThat(result.finalAnswer()).isEqualTo(synthesis);
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.trace().getLast().get("message"))
                            .isEqualTo("Агентский режим вернул итоговое наблюдение как финальный ответ.");
                })
                .verifyComplete();
    }

    @Test
    void terminalArtifactBackedObservationReturnsSafePreviewInsteadOfTechnicalTraceSummary() {
        AgentRuntimeCompletionStep step = step(new AgentWorkflowProperties());
        String technicalSummary = "Большой результат сохранен как артефакт runtime-artifact-v2-1; "
                + "полный сырой текст не включен в трассу.";
        String safePreview = "Результаты параллельно делегированных подагентов:\n"
                + "- analogy-engine [УСПЕХ]: краткий результат\n"
                + "- explainer [УСПЕХ]: независимый результат\n\n"
                + "[Полный результат сохранен как артефакт runtime-artifact-v2-1]";
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.SUCCESS,
                technicalSummary,
                Map.of(
                        "terminalAnswer", true,
                        "artifactBacked", true,
                        "artifactRawContentInTrace", false
                ),
                "tool",
                "DELEGATE_TASK",
                safePreview,
                safePreview
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(Map.of()),
                null,
                List.of(observation),
                1
        );

        AgentRuntimeCompletionStep.TerminalObservation terminal = step.terminalObservation(state);

        assertThat(terminal).isNotNull();
        assertThat(terminal.answer())
                .isEqualTo(safePreview)
                .contains("analogy-engine [УСПЕХ]", "explainer [УСПЕХ]", "runtime-artifact-v2-1")
                .doesNotContain("полный сырой текст не включен в трассу");
    }

    private AgentRuntimeCompletionStep step(AgentWorkflowProperties properties) {
        return new AgentRuntimeCompletionStep(
                new AgentRuntimeLoopTraceSupport(properties, () -> NOW), properties);
    }
}
