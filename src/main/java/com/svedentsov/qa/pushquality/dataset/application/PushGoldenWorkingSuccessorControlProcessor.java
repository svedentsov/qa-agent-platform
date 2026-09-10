package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetCorpusService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenWorkerIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;

/** Re-audits reusable immutable controls and executes them for one versioned successor. */
@Service
public final class PushGoldenWorkingSuccessorControlProcessor {
    private static final Duration LEASE = Duration.ofSeconds(90);
    private final PushGoldenWorkingSuccessorControlPort controls;
    private final PushDatasetTestRunPort runs;
    private final PushDatasetTestRunService launches;
    private final PushGoldenDatasetCorpusService corpus;
    private final PushEvaluatorQualityCanonicalizer canonical;
    private final Clock clock;
    private final String ownerId;

    @Autowired
    public PushGoldenWorkingSuccessorControlProcessor(
        PushGoldenWorkingSuccessorControlPort controls,
        PushDatasetTestRunPort runs,
        PushDatasetTestRunService launches,
        PushGoldenDatasetCorpusService corpus,
        ObjectMapper mapper,
        Clock clock,
        PushGoldenWorkerIdentity identity
    ) {
        this(controls, runs, launches, corpus, mapper, clock,
            "golden-working-control:" + identity.value());
    }

    PushGoldenWorkingSuccessorControlProcessor(
        PushGoldenWorkingSuccessorControlPort controls,
        PushDatasetTestRunPort runs,
        PushDatasetTestRunService launches,
        PushGoldenDatasetCorpusService corpus,
        ObjectMapper mapper,
        Clock clock,
        String ownerId
    ) {
        this.controls = Objects.requireNonNull(controls, "controls");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.launches = Objects.requireNonNull(launches, "launches");
        this.corpus = Objects.requireNonNull(corpus, "corpus");
        this.canonical = new PushEvaluatorQualityCanonicalizer(
            Objects.requireNonNull(mapper, "mapper")
        );
        this.clock = Objects.requireNonNull(clock, "clock");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
    }

    public Mono<Boolean> processNext() {
        return controls.claimNext(ownerId, LEASE)
            .flatMap(claimed -> (switch (claimed.state()) {
                case "CONTROL_PREPARING" -> prepareOrLaunch(claimed);
                case "CONTROL_RUNNING" -> observe(claimed);
                case "CONTROL_PASSED" -> release(claimed);
                default -> Mono.error(failure("GOLDEN_WORKING_CONTROL_STATE_INVALID"));
            }).thenReturn(true)).defaultIfEmpty(false);
    }

    private Mono<Void> prepareOrLaunch(
        PushGoldenWorkingSuccessorControlPort.Claimed claimed
    ) {
        Mono<Void> prepared = claimed.isolationEvidenceHash() == null
            ? audit(claimed) : Mono.empty();
        return prepared.then(Mono.defer(() -> launches
            .launchIndependentControlForGoldenWorker(
                claimed.projectId(), claimed.controlDatasetId(),
                "golden-working-control:" + claimed.successorId(),
                new ExactSingleEvaluatorLaunchRequest(
                    claimed.controlRevisionId(), claimed.profilePublicationId(),
                    new EvaluatorVersionSelection(
                        claimed.evaluatorCode(), claimed.evaluatorVersionId()
                    )
                ), claimed.actorId()
            )
            .flatMap(run -> controls.attachRun(
                claimed, ownerId, run.id(), clock.instant()
            ))));
    }

    private Mono<Void> audit(
        PushGoldenWorkingSuccessorControlPort.Claimed claimed
    ) {
        return runs.findRevision(
                claimed.projectId(), claimed.controlDatasetId(),
                claimed.controlRevisionId()
            )
            .filter(revision -> revision.itemCount() == claimed.controlItemCount()
                && revision.contentSha256().equals(claimed.controlContentSha256()))
            .switchIfEmpty(Mono.error(failure("GOLDEN_WORKING_CONTROL_REVISION_CHANGED")))
            .thenMany(runs.loadRevisionItems(claimed.controlRevisionId())
                .sort(Comparator.comparingInt(
                    PushDatasetTestRunPort.RevisionItemSnapshot::ordinal
                )))
            .collectList()
            .flatMap(items -> {
                if (items.size() != claimed.controlItemCount()) {
                    return Mono.error(failure("GOLDEN_WORKING_CONTROL_REVISION_INCOMPLETE"));
                }
                List<NormalizedContent> inputs = items.stream().map(item ->
                    new NormalizedContent(
                        item.input().title(), item.input().body(),
                        item.input().insightTitle(), item.input().insightDescription()
                    )
                ).toList();
                Instant now = clock.instant();
                return corpus.auditIndependentControl(
                    claimed.projectId(), claimed.goldenDatasetId(),
                    claimed.controlDatasetId(), claimed.controlRevisionId(),
                    inputs, now
                ).flatMap(evidence -> seal(claimed, evidence, now));
            });
    }

    private Mono<Void> seal(
        PushGoldenWorkingSuccessorControlPort.Claimed claimed,
        JsonNode evidence,
        Instant now
    ) {
        String bindingJson = canonical.canonicalJson(claimed.profileBinding());
        String bindingHash = canonical.sha256(claimed.profileBinding());
        if (evidence == null || !evidence.isObject()
            || !"PASSED".equals(evidence.path("status").asText())
            || evidence.path("containsSourceContent").asBoolean(true)
            || evidence.path("sourceCount").asInt(-1) != claimed.controlItemCount()
            || !bindingHash.equals(evidence.path("bindingHash").asText())
            || !evidence.path("referenceScopeHash").asText().matches("[0-9a-f]{64}")) {
            return Mono.error(failure("GOLDEN_WORKING_CONTROL_ISOLATION_INVALID"));
        }
        String evidenceJson = canonical.canonicalJson(evidence);
        String evidenceHash = canonical.sha256(evidence);
        String requestHash = canonical.sha256(Map.of(
            "schemaVersion", "golden-working-control-isolation-v1",
            "successorId", claimed.successorId(),
            "candidateHash", claimed.candidateHash(),
            "controlRevisionId", claimed.controlRevisionId(),
            "controlContentSha256", claimed.controlContentSha256(),
            "bindingHash", bindingHash,
            "evidenceHash", evidenceHash
        ));
        return controls.sealIsolation(
            claimed, ownerId,
            new PushGoldenWorkingSuccessorControlPort.IsolationReceipt(
                PushStableIds.forFact(claimed.successorId(),
                    "working-control-isolation", claimed.controlRevisionId().toString()),
                bindingJson, bindingHash, evidenceJson, evidenceHash,
                evidence.path("referenceScopeHash").asText(), requestHash, now
            )
        );
    }

    private Mono<Void> observe(
        PushGoldenWorkingSuccessorControlPort.Claimed claimed
    ) {
        return runs.findRun(claimed.projectId(), claimed.controlRunId())
            .switchIfEmpty(Mono.error(failure("GOLDEN_WORKING_CONTROL_RUN_MISSING")))
            .flatMap(run -> {
                String failureCode = controlFailure(run, claimed);
                return controls.finish(
                    claimed, ownerId, failureCode == null, failureCode,
                    clock.instant()
                );
            });
    }

    private Mono<Void> release(
        PushGoldenWorkingSuccessorControlPort.Claimed claimed
    ) {
        Instant now = clock.instant();
        Map<String, Object> facts = Map.ofEntries(
            Map.entry("schemaVersion", "golden-working-release-v1"),
            Map.entry("successorId", claimed.successorId()),
            Map.entry("projectId", claimed.projectId()),
            Map.entry("goldenDatasetId", claimed.goldenDatasetId()),
            Map.entry("datasetRevisionId", claimed.candidateRevisionId()),
            Map.entry("contentSha256", claimed.candidateContentSha256()),
            Map.entry("candidateHash", claimed.candidateHash()),
            Map.entry("evaluatorCode", claimed.evaluatorCode()),
            Map.entry("evaluatorVersionId", claimed.evaluatorVersionId()),
            Map.entry("profilePublicationId", claimed.profilePublicationId()),
            Map.entry("controlDatasetId", claimed.controlDatasetId()),
            Map.entry("controlRevisionId", claimed.controlRevisionId()),
            Map.entry("controlRunId", claimed.controlRunId()),
            Map.entry("isolationEvidenceHash", claimed.isolationEvidenceHash())
        );
        String releaseJson = canonical.canonicalJson(facts);
        String releaseHash = canonical.sha256(facts);
        return controls.release(
            claimed, ownerId,
            new PushGoldenWorkingSuccessorControlPort.ReleaseReceipt(
                PushStableIds.forFact(claimed.successorId(), "working-release", "v1"),
                releaseJson, releaseHash, now
            )
        );
    }

    private static String controlFailure(
        TestRun run,
        PushGoldenWorkingSuccessorControlPort.Claimed claimed
    ) {
        if (run.status() != RunStatus.COMPLETED) {
            return safeFailure(run.failureCode(), run.status());
        }
        if (!run.datasetId().equals(claimed.controlDatasetId())
            || !run.datasetRevisionId().equals(claimed.controlRevisionId())
            || !run.profilePublicationId().equals(claimed.profilePublicationId())
            || run.itemCount() != claimed.controlItemCount()
            || run.completedItemCount() != run.itemCount()
            || run.failedItemCount() != 0
            || run.evaluatorVersions().size() != 1
            || !run.evaluatorVersions().getFirst().evaluatorCode()
                .equals(claimed.evaluatorCode())
            || !run.evaluatorVersions().getFirst().evaluatorVersionId()
                .equals(claimed.evaluatorVersionId())) {
            return "GOLDEN_WORKING_CONTROL_SCOPE_MISMATCH";
        }
        QualityMetrics metrics = run.metrics() == null
            ? null : run.metrics().evaluators().get(claimed.evaluatorCode());
        if (metrics == null || metrics.evaluated() != run.itemCount()) {
            return "GOLDEN_WORKING_CONTROL_RESULT_INCOMPLETE";
        }
        if (metrics.exactDecisionMatches() != run.itemCount()
            || Double.compare(metrics.exactDecisionAccuracy(), 1.0) != 0) {
            return "GOLDEN_WORKING_INDEPENDENT_CONTROL_FAILED";
        }
        return null;
    }

    private static String safeFailure(String code, RunStatus status) {
        return code != null && code.matches("[A-Z0-9_]{3,120}")
            ? code : "GOLDEN_WORKING_CONTROL_" + status;
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, code);
    }
}
