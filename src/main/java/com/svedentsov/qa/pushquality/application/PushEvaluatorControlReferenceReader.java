package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import java.util.Objects;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Internal source-free reader; caller authorizes project and resolves the exact control subject. */
@Component
public final class PushEvaluatorControlReferenceReader {
    private final PushSemanticBatchService batches;
    private final PushEvaluatorBatchReferenceAttestation references;

    public PushEvaluatorControlReferenceReader(PushSemanticBatchService batches, PushEvaluatorBatchReferenceAttestation references) {
        this.batches = Objects.requireNonNull(batches);
        this.references = Objects.requireNonNull(references);
    }

    public Mono<Match> read(PushEvaluatorControlSubjectsPort.SubjectAttempt subject,
                           PushSemanticAttemptSettingsReader.Result execution, PushEvaluatorTestDependencies expected) {
        Objects.requireNonNull(subject); Objects.requireNonNull(execution); Objects.requireNonNull(expected);
        if (subject.itemRef() == null || subject.itemRef().isBlank() || subject.evaluatorCode() == null
            || subject.evaluatorCode().isBlank() || subject.operationalRunId() == null || subject.batchId() == null
            || subject.attemptId() == null || subject.rowEvaluationId() == null || expected.references() == null) {
            return Mono.just(Match.UNKNOWN);
        }
        if (execution.origin() == PushSemanticAttemptSettingsReader.Origin.UNAVAILABLE) return Mono.just(Match.UNKNOWN);
        boolean cached = execution.origin() == PushSemanticAttemptSettingsReader.Origin.CACHE_SOURCE;
        var physical = execution.physical();
        if (physical == null || !expected.projectId().equals(physical.projectId())
            || cached && subject.attemptId().equals(physical.attemptId())
            || !cached && (!subject.operationalRunId().equals(physical.runId()) || !subject.batchId().equals(physical.semanticBatchId())
                || !subject.attemptId().equals(physical.attemptId()))) {
            return Mono.error(new IllegalStateException("CONTROL_REFERENCE_EXECUTION_SCOPE_MISMATCH"));
        }
        return Mono.defer(() -> batches.findBatchAccess(expected.projectId(), subject.batchId()))
            .flatMap(access -> {
                if (!expected.projectId().equals(access.projectId()) || !subject.operationalRunId().equals(access.runId())
                    || !subject.batchId().equals(access.semanticBatchId())
                    || access.evaluationSubjectType() != PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN
                    || !subject.operationalRunId().equals(access.evaluationSubjectId())) {
                    return Mono.error(new IllegalStateException("CONTROL_REFERENCE_BATCH_SCOPE_MISMATCH"));
                }
                if (access.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE) return Mono.just(Match.UNKNOWN);
                if (cached) return compareCacheSource(access, physical, subject, expected);
                if (!java.time.Instant.now().isBefore(access.retentionDeadline())) return Mono.just(Match.UNKNOWN);
                return references.compare(access, subject.itemRef(), subject.evaluatorCode(), expected.references());
            }).defaultIfEmpty(Match.UNKNOWN);
    }

    private Mono<Match> compareCacheSource(PushSemanticBatchAccess target, PushSemanticLlmSettingsPort.Settings physical,
                                          PushEvaluatorControlSubjectsPort.SubjectAttempt subject,
                                          PushEvaluatorTestDependencies expected) {
        // The exact source identity is supplied by the persisted cache-call lineage,
        // not looked up by model, item contents, latest attempt or current settings.
        return Mono.defer(() -> batches.findBatchAccess(expected.projectId(), physical.semanticBatchId()))
            .flatMap(source -> {
                if (!expected.projectId().equals(source.projectId()) || !physical.runId().equals(source.runId())
                    || !physical.semanticBatchId().equals(source.semanticBatchId())) {
                    return Mono.error(new IllegalStateException("CONTROL_REFERENCE_CACHE_SCOPE_MISMATCH"));
                }
                if (source.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE
                    || target.taskInputFingerprint() == null || source.taskInputFingerprint() == null) return Mono.just(Match.UNKNOWN);
                // Configurable task fingerprints include itemRef, ruleCode and the
                // reference projection. Equality proves the same itemRef is usable.
                if (!target.taskInputFingerprint().equals(source.taskInputFingerprint())) return Mono.just(Match.MISMATCH);
                if (!java.time.Instant.now().isBefore(source.retentionDeadline())) return Mono.just(Match.UNKNOWN);
                return references.compare(source, subject.itemRef(), subject.evaluatorCode(), expected.references());
            }).defaultIfEmpty(Match.UNKNOWN);
    }
}
