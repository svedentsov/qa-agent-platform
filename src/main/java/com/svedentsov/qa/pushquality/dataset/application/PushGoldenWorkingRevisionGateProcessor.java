package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Summary;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenWorkerIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * Advances only the deterministic readiness gate. A pass is intentionally not
 * a release: independent control remains the next mandatory server-owned step.
 */
@Service
public final class PushGoldenWorkingRevisionGateProcessor {
    private static final Duration LEASE = Duration.ofSeconds(30);
    private final PushGoldenWorkingRevisionGatePort gates;
    private final Clock clock;
    private final String ownerId;

    @Autowired
    public PushGoldenWorkingRevisionGateProcessor(
        PushGoldenWorkingRevisionGatePort gates,
        Clock clock,
        PushGoldenWorkerIdentity identity
    ) {
        this(gates, clock, "golden-working-readiness:" + identity.value());
    }

    PushGoldenWorkingRevisionGateProcessor(
        PushGoldenWorkingRevisionGatePort gates,
        Clock clock,
        String ownerId
    ) {
        this.gates = Objects.requireNonNull(gates, "gates");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
    }

    public Mono<Boolean> processNext() {
        return gates.discoverMissing()
            .then(gates.claimNext(ownerId, LEASE))
            .flatMap(claimed -> {
                Summary summary = summary(claimed);
                String failure = failure(claimed, summary);
                return gates.finish(
                    claimed, ownerId, failure == null, failure, summary,
                    clock.instant()
                ).thenReturn(true);
            })
            .defaultIfEmpty(false);
    }

    private static Summary summary(PushGoldenWorkingRevisionGatePort.Claimed value) {
        JsonNode evaluator = evaluatorMetrics(value);
        return new Summary(
            value.requiredItems(), value.immutableItems(), value.labeledItems(),
            value.exactOracleItems(), value.distinctInputs(),
            evaluator == null ? 0 : evaluator.path("evaluated").asInt(0),
            evaluator == null ? 0 : evaluator.path("exactDecisionMatches").asInt(0)
        );
    }

    private static String failure(
        PushGoldenWorkingRevisionGatePort.Claimed value,
        Summary summary
    ) {
        if (!"COMPLETED".equals(value.testRunStatus())) {
            return safeRunFailure(value.testRunFailureCode(), value.testRunStatus());
        }
        if (value.currentDatasetRevision() != value.gate().datasetRevision()) {
            return "GOLDEN_WORKING_REVISION_SUPERSEDED";
        }
        if (summary.immutableItems() != summary.requiredItems()) {
            return "GOLDEN_WORKING_REQUIRED_TARGET_NOT_REACHED";
        }
        if (summary.labeledItems() != summary.immutableItems()) {
            return "GOLDEN_WORKING_LABELS_INCOMPLETE";
        }
        if (summary.exactOracleItems() != summary.immutableItems()) {
            return "GOLDEN_WORKING_ORACLE_SCOPE_INVALID";
        }
        if (summary.distinctInputs() != summary.immutableItems()) {
            return "GOLDEN_WORKING_DUPLICATE_INPUTS";
        }
        if (value.testRunItems() != summary.immutableItems()
            || value.completedRunItems() != summary.immutableItems()
            || value.failedRunItems() != 0) {
            return "GOLDEN_WORKING_RUN_SCOPE_MISMATCH";
        }
        JsonNode evaluator = evaluatorMetrics(value);
        if (evaluator == null
            || summary.evaluatedItems() != summary.immutableItems()) {
            return "GOLDEN_WORKING_EVALUATOR_RESULT_INCOMPLETE";
        }
        if (summary.exactDecisionMatches() != summary.immutableItems()
            || Double.compare(
                evaluator.path("exactDecisionAccuracy").asDouble(-1), 1.0
            ) != 0) {
            return "GOLDEN_WORKING_EXACT_DECISION_GATE_FAILED";
        }
        return null;
    }

    private static JsonNode evaluatorMetrics(
        PushGoldenWorkingRevisionGatePort.Claimed value
    ) {
        JsonNode metrics = value.metrics();
        if (metrics == null || !metrics.isObject()) return null;
        JsonNode evaluator = metrics.path("evaluators")
            .path(value.gate().evaluatorCode());
        return evaluator.isObject() ? evaluator : null;
    }

    private static String safeRunFailure(String code, String status) {
        if (code != null && code.matches("[A-Z0-9_]{3,120}")) return code;
        return "GOLDEN_WORKING_EVALUATION_" + status;
    }
}
