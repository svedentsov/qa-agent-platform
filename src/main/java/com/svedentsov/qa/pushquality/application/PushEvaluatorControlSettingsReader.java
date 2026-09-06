package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match;

/** Exact result coverage, settings and retained-reference observation; not release approval. */
@Component
public final class PushEvaluatorControlSettingsReader {
    private final PushEvaluatorControlSubjectsPort subjects;
    private final PushSemanticAttemptSettingsReader settings;
    private final PushEvaluatorControlReferenceReader references;
    private final PushEvaluatorControlBatchVersionsReader versions;

    public PushEvaluatorControlSettingsReader(PushEvaluatorControlSubjectsPort subjects, PushSemanticAttemptSettingsReader settings,
                                             PushEvaluatorControlReferenceReader references, PushEvaluatorControlBatchVersionsReader versions) {
        this.subjects = Objects.requireNonNull(subjects);
        this.settings = Objects.requireNonNull(settings);
        this.references = Objects.requireNonNull(references);
        this.versions = Objects.requireNonNull(versions);
    }

    public record Observation(int observedItems, int uniqueAttempts, boolean incompleteLineage, Match settingsMatch,
                              int completedResultItems, Match referencesMatch, Match batchVersionsMatch) {
        public Observation(int observedItems, int uniqueAttempts, boolean incompleteLineage, Match settingsMatch,
                           int completedResultItems, Match referencesMatch) {
            this(observedItems, uniqueAttempts, incompleteLineage, settingsMatch, completedResultItems, referencesMatch, Match.UNKNOWN);
        }
        public Observation(int observedItems, int uniqueAttempts, boolean incompleteLineage, Match settingsMatch,
                           int completedResultItems) {
            this(observedItems, uniqueAttempts, incompleteLineage, settingsMatch, completedResultItems, Match.UNKNOWN);
        }
        public Observation(int observedItems, int uniqueAttempts, boolean incompleteLineage, Match settingsMatch) {
            this(observedItems, uniqueAttempts, incompleteLineage, settingsMatch, 0);
        }
    }
    private record Attempt(UUID run, UUID batch, UUID id) { }
    private record Item(int ordinal, UUID run, UUID row, UUID evaluation, boolean completed) { }
    private record SubjectKey(UUID item, UUID attempt) { }
    private record BatchItem(UUID batch, String itemRef, String evaluatorCode) { }
    private record Matches(Match settings, Match references, Match versions) { }

    /** Caller authorizes the project and resolves exact control identity and dependency snapshot server-side. */
    public Mono<Observation> read(UUID testRunId, PushEvaluatorTestDependencies expected) {
        Objects.requireNonNull(testRunId);
        Objects.requireNonNull(expected);
        return Mono.defer(() -> subjects.subjects(expected.projectId(), testRunId, expected.evaluatorVersionId()).collectList())
            .flatMap(rows -> {
                var items = new HashMap<UUID, Item>();
                var ordinals = new HashMap<Integer, UUID>();
                var rowOwners = new HashMap<UUID, UUID>();
                var evaluationOwners = new HashMap<UUID, UUID>();
                var attempts = new LinkedHashMap<UUID, Attempt>();
                var exactSubjects = new LinkedHashMap<SubjectKey, PushEvaluatorControlSubjectsPort.SubjectAttempt>();
                var batchItemOwners = new HashMap<BatchItem, UUID>();
                UUID operationalRun = null;
                boolean missing = rows.isEmpty();
                for (var row : rows) {
                    if (row.itemId() == null || row.ordinal() < 1) return invalid();
                    if (row.exactResultCompleted() && (row.operationalRunId() == null
                        || row.rowId() == null || row.rowEvaluationId() == null)) return invalid();
                    var item = new Item(row.ordinal(), row.operationalRunId(), row.rowId(), row.rowEvaluationId(), row.exactResultCompleted());
                    var prior = items.putIfAbsent(row.itemId(), item);
                    var priorOrdinal = ordinals.putIfAbsent(row.ordinal(), row.itemId());
                    if (prior != null && !prior.equals(item) || priorOrdinal != null && !priorOrdinal.equals(row.itemId())) return invalid();
                    if (row.operationalRunId() != null) {
                        if (operationalRun != null && !operationalRun.equals(row.operationalRunId())) return invalid();
                        operationalRun = row.operationalRunId();
                    }
                    if (row.rowId() != null) {
                        var owner = rowOwners.putIfAbsent(row.rowId(), row.itemId());
                        if (owner != null && !owner.equals(row.itemId())) return invalid();
                    }
                    if (row.rowEvaluationId() != null) {
                        var owner = evaluationOwners.putIfAbsent(row.rowEvaluationId(), row.itemId());
                        if (owner != null && !owner.equals(row.itemId())) return invalid();
                    }
                    if (row.operationalRunId() == null || row.rowId() == null || row.rowEvaluationId() == null
                        || row.batchId() == null || row.attemptId() == null) {
                        missing = true;
                        continue;
                    }
                    var attempt = new Attempt(row.operationalRunId(), row.batchId(), row.attemptId());
                    var previous = attempts.putIfAbsent(row.attemptId(), attempt);
                    if (previous != null && !previous.equals(attempt)) return invalid();
                    var previousSubject = exactSubjects.putIfAbsent(new SubjectKey(row.itemId(), row.attemptId()), row);
                    if (previousSubject != null && !previousSubject.equals(row)) return invalid();
                    if (row.itemRef()!=null && row.evaluatorCode()!=null) {
                        var owner=batchItemOwners.putIfAbsent(new BatchItem(row.batchId(),row.itemRef(),row.evaluatorCode()),row.itemId());
                        if (owner!=null && !owner.equals(row.itemId())) return invalid();
                    }
                }
                boolean incomplete = missing;
                return Flux.fromIterable(attempts.values())
                    .concatMap(attempt -> settings.read(expected.projectId(), attempt.run(), attempt.batch(), attempt.id())
                        .flatMap(result -> Flux.fromIterable(exactSubjects.values())
                            .filter(subject -> attempt.id().equals(subject.attemptId()))
                            .concatMap(subject -> references.read(subject, result, expected).defaultIfEmpty(Match.UNKNOWN))
                            .reduce(Match.MATCH, PushEvaluatorControlSettingsReader::combine)
                            .flatMap(referenceMatch -> versions.read(result, expected).defaultIfEmpty(Match.UNKNOWN)
                                .map(versionMatch -> new Matches(result.compare(expected), referenceMatch, versionMatch))))
                        .defaultIfEmpty(new Matches(Match.UNKNOWN, Match.UNKNOWN, Match.UNKNOWN)))
                    .reduce(new Matches(incomplete || attempts.isEmpty() ? Match.UNKNOWN : Match.MATCH,
                            incomplete || attempts.isEmpty() ? Match.UNKNOWN : Match.MATCH,
                            incomplete || attempts.isEmpty() ? Match.UNKNOWN : Match.MATCH),
                        (left, right) -> new Matches(combine(left.settings(), right.settings()), combine(left.references(), right.references()),
                            combine(left.versions(), right.versions())))
                    .map(match -> new Observation(items.size(), attempts.size(), incomplete, match.settings(),
                        (int) items.values().stream().filter(Item::completed).count(), match.references(), match.versions()));
            });
    }

    private static Mono<Observation> invalid() {
        return Mono.error(new IllegalStateException("CONTROL_SUBJECT_LINEAGE_CONFLICT"));
    }

    private static Match combine(Match left, Match right) {
        return left == Match.MISMATCH || right == Match.MISMATCH ? Match.MISMATCH
            : left == Match.UNKNOWN || right == Match.UNKNOWN ? Match.UNKNOWN : Match.MATCH;
    }
}
