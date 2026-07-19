package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Verifies the candidate against the already restored immutable ORCH-501 package. */
@Component
final class AgentLearningEvidencePackageGate {

    private final ImmutableEvidencePackageQueryPort packageQuery;
    private final ObjectMapper objectMapper;

    AgentLearningEvidencePackageGate(
            ImmutableEvidencePackageQueryPort packageQuery,
            ObjectMapper objectMapper
    ) {
        this.packageQuery = packageQuery;
        this.objectMapper = objectMapper;
    }

    Mono<Binding> resolve(AgentLearningCandidate candidate) {
        if (candidate == null
                || candidate.getEvidencePackageId() == null
                || !AgentLearningEvaluationIntegrity.sha256Value(candidate.getEvidencePackageHash())
                || AgentLearningEvaluationIntegrity.evidenceItemIds(
                candidate.getEvidenceItemIdsJson(), objectMapper).isEmpty()) {
            return Mono.just(Binding.missing("immutable_evidence_package_binding_missing"));
        }
        return packageQuery.findById(candidate.getEvidencePackageId())
                .map(Binding::resolved)
                .switchIfEmpty(Mono.just(Binding.missing("immutable_evidence_package_not_found")))
                .onErrorResume(error -> Mono.just(Binding.invalid(
                        "immutable_evidence_package_verification_failed")));
    }

    Binding assess(AgentLearningCandidate candidate, Map<String, Object> risk, Binding unresolved) {
        Binding source = unresolved == null
                ? Binding.missing("immutable_evidence_package_binding_missing")
                : unresolved;
        List<String> hard = new ArrayList<>(source.hardFailures());
        List<String> soft = new ArrayList<>(source.softFindings());
        ImmutableEvidencePackageQueryPort.Proof proof = source.proof();
        if (proof == null) {
            return new Binding(null, hard, soft);
        }
        if (!proof.verified()) {
            add(hard, "immutable_evidence_package_invalid");
        }
        List<String> declaredItems = AgentLearningEvaluationIntegrity.evidenceItemIds(
                candidate.getEvidenceItemIdsJson(), objectMapper);
        List<String> storedItems = proof.itemIds().stream().map(UUID::toString).toList();
        if (!candidate.getEvidencePackageId().equals(proof.packageId())
                || !candidate.getEvidencePackageHash().equals(proof.snapshotHash())
                || !declaredItems.equals(storedItems)) {
            add(hard, "immutable_evidence_package_binding_mismatch");
        }
        if (candidate.getSourceTrajectoryId() == null) {
            add(soft, "candidate_source_trajectory_missing");
        } else if (!candidate.getSourceTrajectoryId().equals(proof.trajectoryId())) {
            add(hard, "immutable_evidence_trajectory_mismatch");
        }
        ImprovementScope scope = proof.scope();
        if (scope == null) {
            add(hard, "immutable_evidence_scope_invalid");
        } else {
            compare(candidate.getTenantId(), scope.tenantId(), "tenant", hard, soft);
            compare(candidate.getProjectId() == null ? null : candidate.getProjectId().toString(),
                    scope.projectId(), "project", hard, soft);
            compare(candidate.getWorkspaceId(), scope.workspaceId(), "workspace", hard, soft);
            compare(candidate.getSessionId() == null ? null : candidate.getSessionId().toString(),
                    scope.sessionId(), "session", hard, soft);
        }
        compare(candidate.getRuntimeModeId(), proof.runtimeModeId(), "runtime_mode", hard, soft);
        compare(runtimeModeFingerprint(risk), proof.runtimeModeFingerprint(),
                "runtime_mode_fingerprint", hard, soft);
        if (!"REAL".equals(proof.provenance()) || !proof.productionEligible()) {
            add(hard, "immutable_evidence_not_eligible_for_learning");
        }
        if (!proof.usableNow()) {
            add(soft, "immutable_evidence_package_expired_or_unusable");
        }
        if (blank(candidate.getIntegrityStatus())) {
            add(soft, "candidate_integrity_status_missing");
        } else if (!"VERIFIED_IMMUTABLE_EVIDENCE".equals(candidate.getIntegrityStatus())
                || Boolean.TRUE.equals(candidate.getExcludedFromLearning())) {
            add(hard, "candidate_integrity_rejected");
        }
        return new Binding(proof, hard, soft);
    }

    private void compare(
            String candidateValue,
            String evidenceValue,
            String coordinate,
            List<String> hard,
            List<String> soft
    ) {
        if (blank(candidateValue) || blank(evidenceValue)) {
            add(soft, "immutable_evidence_" + coordinate + "_missing");
        } else if (!candidateValue.trim().equals(evidenceValue.trim())) {
            add(hard, "immutable_evidence_" + coordinate + "_mismatch");
        }
    }

    private String runtimeModeFingerprint(Map<String, Object> risk) {
        if (risk == null) {
            return null;
        }
        Object value = risk.get("runtimeModeFingerprint");
        if (value == null) {
            value = risk.get("modeFingerprint");
        }
        return value == null ? null : String.valueOf(value).trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private void add(List<String> target, String value) {
        if (value != null && !value.isBlank() && !target.contains(value)) {
            target.add(value);
        }
    }

    record Binding(
            ImmutableEvidencePackageQueryPort.Proof proof,
            List<String> hardFailures,
            List<String> softFindings
    ) {
        Binding {
            hardFailures = List.copyOf(hardFailures == null ? List.of() : hardFailures);
            softFindings = List.copyOf(softFindings == null ? List.of() : softFindings);
        }

        static Binding resolved(ImmutableEvidencePackageQueryPort.Proof proof) {
            return new Binding(proof, List.of(), List.of());
        }

        static Binding missing(String reason) {
            return new Binding(null, List.of(), List.of(reason));
        }

        static Binding invalid(String reason) {
            return new Binding(null, List.of(reason), List.of());
        }
    }
}
