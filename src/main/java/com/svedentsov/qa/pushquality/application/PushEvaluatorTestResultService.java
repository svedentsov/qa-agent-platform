package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultExportProjection;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Read-only diagnostic outcome. No profile publication, source material or trace access. */
@Service
public final class PushEvaluatorTestResultService {
    public static final int MAX_DIAGNOSTIC_ATTEMPTS = PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS
        * PushSemanticRetryPolicy.MAX_ATTEMPTS;
    public enum Availability { SAVED, NOT_PRODUCED, UNAVAILABLE }
    public record Item(UUID executionItemId, UUID itemId, String sourceState,
                       Availability availability, JsonNode result) { }
    public record View(PushEvaluatorTestRunPort.Snapshot snapshot, List<Item> items) {
        public View { items = List.copyOf(items); }
    }
    public record AttemptView(PushEvaluatorTestRunPort.Snapshot snapshot, List<ExecutionAttemptLineage> attempts) {
        public AttemptView { attempts = List.copyOf(attempts); }
    }

    private final PushEvaluatorTestRunService runs;
    private final PushEvaluatorExecutionHistoryPort history;
    private final TransactionalOperator transactions;

    public PushEvaluatorTestResultService(PushEvaluatorTestRunService runs,
        PushEvaluatorExecutionHistoryPort history, ReactiveTransactionManager transactionManager) {
        this.runs = Objects.requireNonNull(runs);
        this.history = Objects.requireNonNull(history);
        this.transactions = TransactionalOperator.create(Objects.requireNonNull(transactionManager));
    }

    public Mono<View> read(UUID projectId, String evaluatorCode, UUID versionId, UUID runId) {
        // The outer transaction retains find()'s manifest SHARE lock through row reads.
        // Completion cannot commit a new manifest revision between these projections.
        return Mono.defer(() -> runs.read(projectId, evaluatorCode, versionId, runId))
            .flatMap(snapshot -> history.findRows(projectId, snapshot.job().material().bindings().getFirst().evaluatorCode(), runId)
                .take(PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS + 1L).collectList()
                .map(rows -> project(snapshot, rows))
                .onErrorMap(IllegalArgumentException.class, ignored -> invalidResult()))
            .as(transactions::transactional);
    }

    /** Uses the diagnostic manifest, never a fabricated profile execution summary. */
    public Mono<AttemptView> readAttempts(UUID projectId, String evaluatorCode, UUID versionId, UUID runId) {
        return Mono.defer(() -> runs.read(projectId, evaluatorCode, versionId, runId))
            .flatMap(snapshot -> history.findAttemptLineage(projectId, runId, versionId)
                .take(MAX_DIAGNOSTIC_ATTEMPTS + 1L).collectList().map(attempts -> {
                    if (attempts.size() > MAX_DIAGNOSTIC_ATTEMPTS
                        || attempts.stream().map(ExecutionAttemptLineage::attemptId).distinct().count() != attempts.size()) {
                        throw invalidAttempt();
                    }
                    for (var attempt : attempts) {
                        if (attempt.members().size() != 1
                            || !versionId.equals(attempt.members().getFirst().evaluatorVersionId())) throw invalidAttempt();
                        attempt.subjects().forEach(subject -> requireSubject(snapshot, subject));
                    }
                    return new AttemptView(snapshot, attempts);
                }).onErrorMap(IllegalArgumentException.class, ignored -> invalidAttempt()))
            .as(transactions::transactional);
    }

    /** Source-independent safe values for one exact participant, without any trace permission. */
    public Mono<ExecutionAttemptResult> readAttemptResult(UUID projectId, String evaluatorCode, UUID versionId,
        UUID runId, UUID attemptId, String memberId) {
        return Mono.defer(() -> {
            if (attemptId == null || memberId == null || !memberId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
                return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST, "TEST_ATTEMPT_MEMBER_INVALID"));
            }
            return runs.read(projectId, evaluatorCode, versionId, runId).flatMap(snapshot -> {
                var code = snapshot.job().material().bindings().getFirst().evaluatorCode();
                return history.findAttemptResult(projectId, code, runId, versionId, attemptId, memberId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND, "TEST_ATTEMPT_NOT_FOUND")))
                    .map(result -> {
                        if (!projectId.equals(result.projectId()) || !code.equals(result.evaluatorCode())
                            || !versionId.equals(result.evaluatorVersionId()) || !runId.equals(result.runId())
                            || !attemptId.equals(result.attemptId()) || !memberId.equals(result.subject().itemRef())) {
                            throw invalidAttempt();
                        }
                        requireSubject(snapshot, result.subject());
                        return result;
                    }).onErrorMap(IllegalArgumentException.class, ignored -> invalidAttempt());
            });
        }).as(transactions::transactional);
    }

    private static void requireSubject(PushEvaluatorTestRunPort.Snapshot snapshot, ExecutionAttemptSubject subject) {
        var binding = snapshot.job().material().bindings().getFirst();
        var item = snapshot.items().stream().filter(selected -> selected.executionItemId().equals(subject.rowId()))
            .findFirst().orElseThrow(PushEvaluatorTestResultService::invalidAttempt);
        if (!binding.evaluatorCode().equals(subject.evaluatorCode())
            || !binding.evaluatorVersionId().equals(subject.evaluatorVersionId())
            || item.executionOrdinal() != subject.rowNumber()
            || !PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId()).equals(subject.rowEvaluationId())) {
            throw invalidAttempt();
        }
    }

    private static PushQualityFailure invalidAttempt() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "TEST_ATTEMPT_LINEAGE_IDENTITY_CONFLICT");
    }

    private static View project(PushEvaluatorTestRunPort.Snapshot snapshot, List<ExecutionRow> rows) {
        var job = snapshot.job();
        var binding = job.material().bindings().getFirst();
        var selected = snapshot.items().stream().map(PushEvaluatorTestRunPort.SelectedItem::executionItemId)
            .collect(java.util.stream.Collectors.toSet());
        var byRow = new HashMap<UUID, ExecutionRow>();
        for (var row : rows) {
            if (!selected.contains(row.rowId()) || byRow.put(row.rowId(), row) != null
                || !Set.of("AVAILABLE", "EXPIRED", "DELETED").contains(row.sourceState())) throw invalidResult();
        }
        return new View(snapshot, snapshot.items().stream().map(item -> {
            var row = byRow.get(item.executionItemId());
            if (row != null && (row.rowNumber() != item.executionOrdinal()
                || !binding.evaluatorCode().equals(row.result().path("evaluatorCode").asText()))) throw invalidResult();
            JsonNode result = null;
            if (row != null && !"EVALUATOR_RESULT_NOT_MATERIALIZED".equals(row.result().path("safeSummaryCode").asText())) {
                var envelope = row.result();
                if (!binding.evaluatorCode().equals(envelope.path("evaluatorCode").asText())
                    || !binding.evaluatorVersionId().toString().equals(envelope.path("evaluatorVersionId").asText())
                    || item.status() == PushEvaluatorTestRunPort.ItemStatus.QUEUED
                    || item.status() == PushEvaluatorTestRunPort.ItemStatus.RUNNING) {
                    throw invalidResult();
                }
                result = PushEvaluatorResultExportProjection.project(envelope);
            }
            var availability = result != null ? Availability.SAVED
                : item.status() == PushEvaluatorTestRunPort.ItemStatus.COMPLETED ? Availability.UNAVAILABLE
                : Availability.NOT_PRODUCED;
            return new Item(item.executionItemId(), item.itemId(), row == null ? "UNKNOWN" : row.sourceState(), availability, result);
        }).toList());
    }

    private static PushQualityFailure invalidResult() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "TEST_RESULT_IDENTITY_CONFLICT");
    }
}
