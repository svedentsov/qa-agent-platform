package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.grounding.AssessmentOrigin;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.FreshnessStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingDecisionReason;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Fail-closed completion policy for turns that explicitly require source evidence. */
@Service
public class AgentRuntimeGroundedFinalGate {

    public static final String CONTEXT_GROUNDING_REQUIRED = "agentRuntimeSourceGroundingRequired";
    public static final String OBSERVATION_REGISTRY_EVIDENCE_VALIDATED =
            "agentSourceRegistryEvidenceValidated";

    private final EvidenceQueryPort evidenceQuery;
    private final Clock clock;

    public AgentRuntimeGroundedFinalGate(
            AgentWorkflowProperties properties,
            AgentRuntimeEvidenceLedgerService ledger
    ) {
        this(properties, (EvidenceQueryPort) ledger, Clock.systemUTC());
    }

    @Autowired
    AgentRuntimeGroundedFinalGate(
            AgentWorkflowProperties properties,
            EvidenceQueryPort evidenceQuery
    ) {
        this(properties, evidenceQuery, Clock.systemUTC());
    }

    AgentRuntimeGroundedFinalGate(
            AgentWorkflowProperties properties,
            EvidenceQueryPort evidenceQuery,
            Clock clock
    ) {
        Objects.requireNonNull(properties, "properties");
        this.evidenceQuery = Objects.requireNonNull(evidenceQuery, "evidenceQuery");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Verdict> evaluate(AgentRuntimeState state) {
        return evaluate(state, List.of());
    }

    public Mono<Verdict> evaluate(AgentRuntimeState state, List<UUID> usedEvidenceIds) {
        return Mono.defer(() -> {
            List<UUID> selected = validatedManifest(usedEvidenceIds);
            if (!requiresGrounding(state) && selected.isEmpty()) {
                return Mono.just(Verdict.notRequired());
            }
            AgentRuntimeCorrelationIds correlation = state == null
                    ? null
                    : AgentRuntimeCorrelationIds.from(state.context());
            if (correlation == null) {
                return Mono.just(Verdict.blocked(
                        GroundingDecisionReason.MISSING_RUNTIME_CORRELATION
                ));
            }
            if (selected.isEmpty()) {
                return Mono.just(Verdict.blocked(
                        GroundingDecisionReason.NO_USED_EVIDENCE_IDS
                ));
            }
            return evidenceQuery.evidenceForSelection(correlation, selected)
                    .map(records -> evaluateSelected(records, selected, correlation));
        }).onErrorResume(ManifestValidationException.class,
                error -> Mono.just(Verdict.blocked(
                        GroundingDecisionReason.INVALID_USED_EVIDENCE_MANIFEST
                )))
                .onErrorReturn(Verdict.blocked(
                        GroundingDecisionReason.EVIDENCE_LEDGER_UNAVAILABLE
                ));
    }

    private Verdict evaluateSelected(
            List<AgentRuntimeEvidenceRecord> records,
            List<UUID> selected,
            AgentRuntimeCorrelationIds correlation
    ) {
        if (!exactSelection(records, selected, correlation)) {
            return Verdict.blocked(GroundingDecisionReason.INVALID_USED_EVIDENCE_SELECTION);
        }
        Instant now = clock.instant();
        GroundingAssessment aggregate = GroundingAssessment.aggregate(
                records.stream().map(AgentRuntimeEvidenceRecord::groundingAssessment).toList(),
                now
        );
        for (AgentRuntimeEvidenceRecord record : records) {
            GroundingAssessment assessment = record.groundingAssessment();
            GroundingDecisionReason failure = assessmentFailure(assessment, now);
            if (failure != null) {
                return Verdict.blocked(failure, aggregate);
            }
        }
        return Verdict.passed(aggregate);
    }

    private GroundingDecisionReason assessmentFailure(
            GroundingAssessment assessment,
            Instant now
    ) {
        if (assessment == null
                || assessment.origin() != AssessmentOrigin.SERVER_DERIVED
                || assessment.trust().status() == TrustStatus.UNKNOWN
                || assessment.freshness().status() == FreshnessStatus.NOT_ASSESSED) {
            return GroundingDecisionReason.MISSING_GROUNDING_ASSESSMENT;
        }
        // Explicit allow-list: generic ACL authorization or hash integrity is insufficient.
        if (!assessment.trust().acceptableForGroundedCompletion()) {
            return GroundingDecisionReason.UNACCEPTABLE_EVIDENCE_TRUST;
        }
        if (assessment.freshness().status() == FreshnessStatus.EXPIRED
                || (assessment.freshness().validUntil() != null
                && assessment.freshness().validUntil().isBefore(now))) {
            return GroundingDecisionReason.EXPIRED_EVIDENCE;
        }
        if (assessment.freshness().status() == FreshnessStatus.STALE) {
            return GroundingDecisionReason.STALE_EVIDENCE;
        }
        if (assessment.freshness().status() == FreshnessStatus.UNKNOWN) {
            return GroundingDecisionReason.UNKNOWN_EVIDENCE_FRESHNESS;
        }
        if (assessment.freshness().status() != FreshnessStatus.CURRENT
                && assessment.freshness().status() != FreshnessStatus.PINNED_SNAPSHOT) {
            return GroundingDecisionReason.UNKNOWN_EVIDENCE_FRESHNESS;
        }
        if (assessment.contradiction().status() == ContradictionStatus.CONFLICT
                || assessment.contradiction().status() == ContradictionStatus.CONFIRMED) {
            return GroundingDecisionReason.EVIDENCE_CONTRADICTION;
        }
        if (assessment.contradiction().status() == ContradictionStatus.UNKNOWN) {
            return GroundingDecisionReason.UNKNOWN_CONTRADICTION_ASSESSMENT;
        }
        return null;
    }

    public boolean requiresGrounding(AgentRuntimeState state) {
        return isGroundingRequired(state);
    }

    public static boolean isGroundingRequired(AgentRuntimeState state) {
        if (state == null) {
            return false;
        }
        if (state.request() != null
                && (hasItems(state.request().fileIds()) || hasItems(state.request().knowledgePageIds()))) {
            return true;
        }
        Map<String, Object> payload = state.context() == null ? null : state.context().payload();
        return (payload != null && Boolean.TRUE.equals(payload.get(CONTEXT_GROUNDING_REQUIRED)))
                || hasValidatedRegistryEvidenceObservation(state);
    }

    private static boolean hasValidatedRegistryEvidenceObservation(AgentRuntimeState state) {
        if (state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        return state.observations().stream().anyMatch(observation -> {
            if (observation == null
                    || observation.status() != com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation.Status.SUCCESS
                    || observation.details() == null) {
                return false;
            }
            return Boolean.TRUE.equals(observation.details().get(
                    OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
            ));
        });
    }

    private static boolean hasItems(Collection<?> values) {
        return values != null && !values.isEmpty();
    }

    private static List<UUID> validatedManifest(List<UUID> usedEvidenceIds) {
        java.util.ArrayList<UUID> values = new java.util.ArrayList<>();
        if (usedEvidenceIds != null) {
            for (UUID id : usedEvidenceIds) {
                if (id == null) {
                    throw new ManifestValidationException();
                }
                values.add(id);
            }
        }
        List<UUID> selected = List.copyOf(values);
        if (new LinkedHashSet<>(selected).size() != selected.size()) {
            throw new ManifestValidationException();
        }
        return selected;
    }

    private static final class ManifestValidationException extends IllegalArgumentException {
    }

    private static boolean exactSelection(
            List<AgentRuntimeEvidenceRecord> records,
            List<UUID> selected,
            AgentRuntimeCorrelationIds correlation
    ) {
        if (records == null || records.size() != selected.size()) {
            return false;
        }
        for (int index = 0; index < selected.size(); index++) {
            AgentRuntimeEvidenceRecord record = records.get(index);
            if (record == null
                    || !Objects.equals(record.evidenceId(), selected.get(index))
                    || !Objects.equals(record.runId(), correlation.runId())
                    || !Objects.equals(record.sessionId(), correlation.sessionId())
                    || !Objects.equals(record.branchId(), correlation.branchId())
                    || !Objects.equals(record.turnId(), correlation.turnId())) {
                return false;
            }
        }
        return true;
    }

    public record Verdict(
            Status status,
            String reasonCode,
            GroundingAssessment assessment
    ) {

        public Verdict(Status status, String reasonCode) {
            this(status, reasonCode, GroundingAssessment.notAssessed());
        }

        public Verdict {
            status = Objects.requireNonNull(status, "status");
            assessment = Objects.requireNonNull(assessment, "assessment");
            reasonCode = reasonCode == null || reasonCode.isBlank() ? null : reasonCode.trim();
            if (status == Status.BLOCKED && reasonCode == null) {
                throw new IllegalArgumentException("blocked grounded-final verdict requires a reasonCode");
            }
            if (status != Status.BLOCKED && reasonCode != null) {
                throw new IllegalArgumentException("only a blocked verdict can carry a reasonCode");
            }
        }

        public static Verdict notRequired() {
            return new Verdict(Status.NOT_REQUIRED, null, GroundingAssessment.notAssessed());
        }

        public static Verdict passed() {
            return passed(GroundingAssessment.notAssessed());
        }

        public static Verdict passed(GroundingAssessment assessment) {
            return new Verdict(Status.PASSED, null, assessment);
        }

        public static Verdict blocked(String reasonCode) {
            return new Verdict(Status.BLOCKED, reasonCode, GroundingAssessment.notAssessed());
        }

        public static Verdict blocked(GroundingDecisionReason reason) {
            return blocked(reason, GroundingAssessment.notAssessed());
        }

        public static Verdict blocked(
                GroundingDecisionReason reason,
                GroundingAssessment assessment
        ) {
            return new Verdict(
                    Status.BLOCKED,
                    Objects.requireNonNull(reason, "reason").name(),
                    assessment
            );
        }

        public boolean allowsCompletion() {
            return status != Status.BLOCKED;
        }
    }

    public enum Status {
        NOT_REQUIRED,
        PASSED,
        BLOCKED
    }
}
