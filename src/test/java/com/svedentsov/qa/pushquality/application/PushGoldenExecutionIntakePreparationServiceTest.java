package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PushGoldenExecutionIntakePreparationServiceTest {
    private final UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), run = UUID.randomUUID(), attempt = UUID.randomUUID();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PermissionDecisionService permissions = mock(PermissionDecisionService.class);
    private final PushEvaluatorExecutionHistoryService profiles = mock(PushEvaluatorExecutionHistoryService.class);
    private final PushEvaluatorTestResultService diagnostics = mock(PushEvaluatorTestResultService.class);
    private final PushGoldenDatasetService datasets = mock(PushGoldenDatasetService.class);
    private final PushEvaluatorAttemptExchangeBindingPort bindings = mock(PushEvaluatorAttemptExchangeBindingPort.class);
    private final PushSemanticBatchService batches = mock(PushSemanticBatchService.class);
    private final PushSemanticBatchReadPort privateBatches = mock(PushSemanticBatchReadPort.class);
    private final PushGoldenExecutionSourcePreparation redactor = mock(PushGoldenExecutionSourcePreparation.class);
    private final ReactiveTransactionManager tx = mock(ReactiveTransactionManager.class);
    private final PushGoldenDatasetPort.DatasetSummary target = mock(PushGoldenDatasetPort.DatasetSummary.class);
    private PushGoldenExecutionIntakePreparationService service;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(project)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("actor", java.util.Optional.ofNullable("actor"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(datasets.find(project, dataset)).thenReturn(Mono.just(target));
        when(target.projectId()).thenReturn(project);
        when(target.id()).thenReturn(dataset);
        when(target.evaluatorCode()).thenReturn("TEST_RULE");
        when(tx.getReactiveTransaction(any())).thenReturn(Mono.just(mock(ReactiveTransaction.class)));
        when(tx.commit(any())).thenReturn(Mono.empty());
        when(tx.rollback(any())).thenReturn(Mono.empty());
        service = new PushGoldenExecutionIntakePreparationService(projects, permissions, profiles, diagnostics, datasets, bindings, batches, privateBatches, redactor, tx);
    }

    private Mono<PushGoldenExecutionIntakePreparationService.Preparation> read() {
        return service.profile(project, "TEST_RULE", run, attempt, "member", dataset);
    }

    @Test
    void emptyProjectAuthorityStopsBeforePermissionsOrData() {
        when(projects.requireProjectAccess(project)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> read().block()).hasMessageContaining("GOLDEN_INTAKE_SCOPE_UNAVAILABLE");
        verifyNoInteractions(permissions, datasets, profiles, bindings, privateBatches);
    }

    @Test
    void curateAndTracePermissionsPrecedeAnySourceRead() {
        for (var permission : List.of(PUSH_QUALITY_GOLDEN_CURATE, PUSH_QUALITY_PROFILE_READ, PUSH_QUALITY_LLM_TRACE_READ)) {
            when(permissions.require(anyString())).thenReturn(Mono.empty());
            when(permissions.require(permission)).thenReturn(Mono.error(new IllegalStateException("denied")));
            assertThatThrownBy(() -> read().block()).hasMessage("denied");
        }
        verifyNoInteractions(datasets, profiles, bindings, privateBatches);
    }

    @Test
    void foreignTargetStopsBeforeSourceResolution() {
        when(target.projectId()).thenReturn(UUID.randomUUID());
        assertThatThrownBy(() -> read().block()).hasMessageContaining("GOLDEN_INTAKE_TARGET_UNAVAILABLE");
        verifyNoInteractions(profiles, bindings, privateBatches);
    }

    @Test
    void wrongSourceScopeAndMissingSourceAreRejected() {
        when(profiles.attemptResult(project, "TEST_RULE", run, attempt, "member")).thenReturn(Mono.empty());
        assertThatThrownBy(() -> read().block()).hasMessageContaining("GOLDEN_INTAKE_SOURCE_UNAVAILABLE");
        var result = mock(ExecutionAttemptResult.class, RETURNS_DEEP_STUBS);
        when(result.projectId()).thenReturn(UUID.randomUUID());
        when(profiles.attemptResult(project, "TEST_RULE", run, attempt, "member")).thenReturn(Mono.just(result));
        assertThatThrownBy(() -> read().block()).hasMessageContaining("GOLDEN_INTAKE_SOURCE_UNAVAILABLE");
        verifyNoInteractions(bindings, privateBatches);
    }

    @Test
    void preparesExactAuthorizedSourceAndRechecksTarget() {
        var access = validSource();
        var prepared = read().block();
        assertThat(prepared.datasetId()).isEqualTo(dataset);
        assertThat(prepared.source().memberId()).isEqualTo("member");
        assertThat(prepared.expiresAt()).isEqualTo(access.retentionDeadline());
        verify(datasets, times(2)).find(project, dataset);
        verify(bindings, times(2)).find(any());
    }

    @Test
    void expiryDuringFinalTargetReadDoesNotReturnPrivatePreparation() {
        var access = validSource();
        when(datasets.find(project, dataset)).thenReturn(Mono.just(target), Mono.defer(() -> {
            when(access.retentionDeadline()).thenReturn(Instant.EPOCH);
            return Mono.just(target);
        }));
        assertThatThrownBy(() -> read().block()).hasMessageContaining("GOLDEN_INTAKE_SOURCE_CHANGED");
    }

    @Test
    void changedTargetDoesNotReturnPreparation() {
        validSource();
        when(datasets.find(project, dataset)).thenReturn(Mono.just(target), Mono.empty());
        assertThatThrownBy(() -> read().block()).hasMessageContaining("GOLDEN_INTAKE_TARGET_CHANGED");
    }

    @Test
    void confirmationBindsDatasetRevisionSourceAndRedactionPolicy() {
        validSource();
        var prepared = read().block();
        var digest = prepared.confirmationDigest();
        assertThat(digest).matches("[a-f0-9]{64}");
        prepared.requireConfirmation(digest);
        var changedRevision = new PushGoldenExecutionIntakePreparationService.Preparation(dataset,
            prepared.datasetRevision() + 1, prepared.source(), prepared.expiresAt(), prepared.prepared());
        assertThatThrownBy(() -> changedRevision.requireConfirmation(digest)).hasMessageContaining("GOLDEN_INTAKE_CONFIRMATION_CHANGED");
        var changedPolicy = new PushGoldenExecutionIntakePreparationService.Preparation(dataset,
            prepared.datasetRevision(), prepared.source(), prepared.expiresAt(),
            new PushGoldenExecutionSourcePreparation.PreparedSource(prepared.prepared().content(),
                prepared.prepared().contentDigest(), "d".repeat(64), false));
        assertThatThrownBy(() -> changedPolicy.requireConfirmation(digest)).hasMessageContaining("GOLDEN_INTAKE_CONFIRMATION_CHANGED");
        var expired = new PushGoldenExecutionIntakePreparationService.Preparation(dataset,
            prepared.datasetRevision(), prepared.source(), Instant.EPOCH, prepared.prepared());
        assertThatThrownBy(() -> expired.requireConfirmation(digest)).hasMessageContaining("GOLDEN_INTAKE_SOURCE_CHANGED");
        assertThatThrownBy(() -> prepared.requireConfirmation(null)).hasMessageContaining("GOLDEN_INTAKE_CONFIRMATION_CHANGED");
    }

    private PushSemanticBatchAccess validSource() {
        var version = UUID.randomUUID();
        var result = mock(ExecutionAttemptResult.class, RETURNS_DEEP_STUBS);
        when(result.projectId()).thenReturn(project);
        when(result.evaluatorCode()).thenReturn("TEST_RULE");
        when(result.runId()).thenReturn(run);
        when(result.attemptId()).thenReturn(attempt);
        when(result.evaluatorVersionId()).thenReturn(version);
        when(result.subject().itemRef()).thenReturn("member");
        when(result.subject().evaluatorCode()).thenReturn("TEST_RULE");
        when(result.subject().evaluatorVersionId()).thenReturn(version);
        when(result.subject().rowEvaluationId()).thenReturn(UUID.randomUUID());
        when(result.subject().rowId()).thenReturn(UUID.randomUUID());
        when(result.subject().rowNumber()).thenReturn(1);
        when(profiles.attemptResult(project, "TEST_RULE", run, attempt, "member")).thenReturn(Mono.just(result));
        var batchId = UUID.randomUUID();
        var now = Instant.now();
        when(bindings.find(any())).thenAnswer(call -> Mono.just(new PushEvaluatorAttemptExchangeBindingPort.Binding(
            call.getArgument(0), batchId, attempt, "CONFIGURABLE_EVALUATOR_EXECUTE", "COMPLETED", now, now, 1,
            now.plusSeconds(120), PushEvaluatorAttemptExchangeBindingPort.Visibility.AVAILABLE)));
        var access = mock(PushSemanticBatchAccess.class);
        when(access.projectId()).thenReturn(project);
        when(access.runId()).thenReturn(run);
        when(access.semanticBatchId()).thenReturn(batchId);
        when(access.retentionDeadline()).thenReturn(now.plusSeconds(60));
        when(access.taskType()).thenReturn(com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE);
        var group = com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup.valueOf("STYLE");
        var content = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem("member", "a".repeat(64), "title", "body", List.of());
        var item = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem("member", content.contentHash(),
            com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode.of("TEST_RULE", group), content,
            List.of(new com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan(
                com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField.TITLE, 0, 5, "title")));
        var input = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput(group, "v1", List.of(item), null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM);
        when(access.taskInputFingerprint()).thenReturn(PushSemanticTaskInputFingerprint.digest(input));
        when(batches.findBatchAccess(project, batchId)).thenReturn(Mono.just(access));
        var privateBatch = PrivateSemanticBatch.materialize(access, input);
        when(privateBatches.read(access)).thenReturn(Mono.just(privateBatch));
        when(redactor.prepare(any())).thenReturn(new PushGoldenExecutionSourcePreparation.PreparedSource(
            new PushGoldenExecutionSourceSelector.PrivateSource("title", "body", null, null, null, "a".repeat(64)), "b".repeat(64), "c".repeat(64), false));
        return access;
    }
}
