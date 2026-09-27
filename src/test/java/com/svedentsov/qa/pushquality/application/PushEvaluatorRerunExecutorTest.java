package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Job;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticEvaluation;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority.ADVISORY;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** One audit target and exact saved binding, without profile scoring or a provider call. */
class PushEvaluatorRerunExecutorTest {

    private static final Instant NOW = Instant.parse("2026-09-27T09:00:00Z");

    private final PushEvaluatorDiagnosticFixture fixture =
        new PushEvaluatorDiagnosticFixture();
    private final PushEvaluatorProjectReferenceResolver references =
        mock(PushEvaluatorProjectReferenceResolver.class);
    private final PushSemanticOllamaCapabilityProbe probe =
        mock(PushSemanticOllamaCapabilityProbe.class);
    private final PushSemanticTransportConfigurationPort transport =
        mock(PushSemanticTransportConfigurationPort.class);
    private final PushConfigurableEvaluatorExecutionService evaluator =
        mock(PushConfigurableEvaluatorExecutionService.class);

    private final UUID opId = PushEvaluatorDiagnosticFixture.id(40);
    private final UUID targetId = PushEvaluatorDiagnosticFixture.id(41);
    private final UUID sourceRunId = PushEvaluatorDiagnosticFixture.id(42);
    private final UUID sourceRowId = PushEvaluatorDiagnosticFixture.id(43);
    private final UUID sourceRowEvaluationId = PushEvaluatorDiagnosticFixture.id(44);
    private final UUID approvalId = PushEvaluatorDiagnosticFixture.id(45);

    private PushEvaluatorExecutionMaterial material;
    private PushSemanticBatchVersions taskVersions;
    private PushEvaluatorRerunExecutor executor;
    private SemanticContentItem item;

    @BeforeEach
    void setup() {
        material = fixture.material();
        when(references.resolveMaterial(any(), any(), any())).thenReturn(
            Mono.just(PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty())
        );
        when(references.resolveMaterialManifest(any(), any())).thenReturn(
            Mono.just(List.of())
        );
        when(probe.probe()).thenReturn(Mono.just(
            new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
                "rerun-test-v1", true, List.of(), "e".repeat(64)
            )
        ));
        when(transport.current()).thenReturn(new TransportConfiguration(
            "push-semantic-http-transport-v1", 180000, 10000, 262144
        ));
        var dependencyResolver = fixture.dependencies(references, probe, transport);
        var dependencies = dependencyResolver.capture(material, fixture.version)
            .block(Duration.ofSeconds(5));
        var sourceJob = new Job(
            sourceRunId,
            PROJECT,
            DATASET,
            REVISION,
            material,
            dependencies,
            "f".repeat(64),
            "CALIBRATION",
            PushEvaluatorTestRunPort.SelectionMode.SELECTED,
            null,
            1,
            1,
            PushEvaluatorTestRunPort.Status.PREPARING,
            1,
            "test-actor",
            NOW,
            NOW,
            null
        );
        taskVersions = PushEvaluatorTestRuntimeSnapshot.freeze(
            sourceJob,
            fixture.contracts,
            NOW,
            NOW.plusSeconds(600)
        ).taskVersions();
        item = new SemanticContentItem(
            targetId.toString(),
            "d".repeat(64),
            "Synthetic audit title",
            "Synthetic audit description",
            List.of("SIGNAL_TEST"),
            List.of(),
            null
        );
        when(evaluator.evaluate(any(), any(), any(), any())).thenReturn(
            Mono.just(new EvaluationResult(SemanticEvaluation.notRequested(), null, List.of()))
        );
        executor = new PushEvaluatorRerunExecutor(
            references,
            new PushConfigurableEvaluatorSelector(),
            evaluator
        );
        clearInvocations(references, probe, transport, evaluator);
    }

    @Test
    void usesOnlyPinnedEvaluatorWithAuditScopeAndAdvisoryAuthority() {
        EvaluatorResultEnvelope result = executor.execute(command(),
            PushSemanticPlanningBudget.startAt(NOW)).block(Duration.ofSeconds(5));

        assertThat(result).isNotNull();
        assertThat(result.evaluatorCode()).isEqualTo(CODE);
        assertThat(result.evaluatorVersionId()).isEqualTo(VERSION);
        assertThat(result.status()).isEqualTo(EvaluatorResultStatus.UNAVAILABLE);
        assertThat(result.decisionAuthority()).isNotEqualTo("DECISION_ELIGIBLE");

        ArgumentCaptor<EvaluationCommand> captor =
            ArgumentCaptor.forClass(EvaluationCommand.class);
        ArgumentCaptor<Selection> selectionCaptor =
            ArgumentCaptor.forClass(Selection.class);
        verify(evaluator).evaluate(captor.capture(), selectionCaptor.capture(), any(),
            org.mockito.ArgumentMatchers.eq(ADVISORY));
        assertThat(selectionCaptor.getValue().enabledRuleCodes())
            .containsOnly(CODE);
        assertThat(selectionCaptor.getValue().calls()).hasSize(1);
        assertThat(selectionCaptor.getValue().calls().getFirst().items())
            .hasSize(1);
        assertThat(selectionCaptor.getValue().calls().getFirst().items()
            .getFirst().ruleCode().name()).isEqualTo(CODE);
        EvaluationCommand execution = captor.getValue();
        assertThat(execution.projectId()).isEqualTo(PROJECT);
        assertThat(execution.runId()).isEqualTo(sourceRunId);
        assertThat(execution.rowEvaluationId()).isEqualTo(targetId);
        assertThat(execution.approvalId()).isEqualTo(approvalId);
        assertThat(execution.evaluationSubjectType().name())
            .isEqualTo("EVALUATOR_RERUN");
        assertThat(execution.evaluationSubjectId()).isEqualTo(opId);
        assertThat(execution.item().itemRef()).isEqualTo(targetId.toString());
        assertThat(execution.item().contentHash()).isEqualTo("d".repeat(64));
        assertThat(execution.semanticCachePolicy())
            .isEqualTo(com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy.BYPASS);
        assertThat(execution.evaluatorPublication()).isNull();
        assertThat(execution.savedVersionMaterial()).isEqualTo(material);
        assertThat(execution.taskVersions()).isEqualTo(Map.of(
            CONFIGURABLE_EVALUATOR_EXECUTE,
            taskVersions
        ));
        verify(references).resolveMaterial(PROJECT, material, item);
    }

    @Test
    void rejectsContentOrSourceAnchorConfusionBeforeResolvingOrExecuting() {
        var wrongContent = new SemanticContentItem(
            targetId.toString(),
            "c".repeat(64),
            "Synthetic audit title",
            "Synthetic audit description",
            List.of(),
            List.of(),
            null
        );
        var invalid = new PushEvaluatorRerunExecutor.Command(
            opId,
            targetId,
            PROJECT,
            sourceRunId,
            sourceRowId,
            sourceRowEvaluationId,
            approvalId,
            "a".repeat(64),
            CODE,
            VERSION,
            1,
            material.bindings().getFirst().definitionDigest(),
            "d".repeat(64),
            material,
            taskVersions,
            NOW.plusSeconds(600),
            wrongContent
        );

        assertThatThrownBy(() -> executor.execute(
            invalid,
            PushSemanticPlanningBudget.startAt(NOW)
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining("EVALUATOR_RERUN_TARGET_MISMATCH");
        verifyNoInteractions(references, evaluator);
    }

    private PushEvaluatorRerunExecutor.Command command() {
        return new PushEvaluatorRerunExecutor.Command(
            opId,
            targetId,
            PROJECT,
            sourceRunId,
            sourceRowId,
            sourceRowEvaluationId,
            approvalId,
            "a".repeat(64),
            CODE,
            VERSION,
            1,
            material.bindings().getFirst().definitionDigest(),
            item.contentHash(),
            material,
            taskVersions,
            NOW.plusSeconds(600),
            item
        );
    }
}
