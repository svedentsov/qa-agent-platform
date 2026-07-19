package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentLearningEvaluationIntegrityTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void candidateAndArtifactVersionsAreContentAddressedAndOrderIndependent() {
        AgentLearningCandidate candidate = verifiedCandidate();
        Map<String, Object> firstOrder = new LinkedHashMap<>();
        firstOrder.put("retry", 2);
        firstOrder.put("timeout", 10);
        Map<String, Object> reverseOrder = new LinkedHashMap<>();
        reverseOrder.put("timeout", 10);
        reverseOrder.put("retry", 2);
        Map<String, Object> risk = Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp");
        ImmutableEvidencePackageQueryPort.Proof proof = proof(candidate);

        AgentLearningEvaluationIntegrity.FrozenCandidate first = AgentLearningEvaluationIntegrity.freezeCandidate(
                candidate, firstOrder, risk, proof, objectMapper);
        AgentLearningEvaluationIntegrity.FrozenCandidate same = AgentLearningEvaluationIntegrity.freezeCandidate(
                candidate, reverseOrder, risk, proof, objectMapper);
        AgentLearningEvaluationIntegrity.FrozenCandidate changed = AgentLearningEvaluationIntegrity.freezeCandidate(
                candidate, Map.of("retry", 3, "timeout", 10), risk, proof, objectMapper);
        AgentLearningEvaluationIntegrity.FrozenCandidate temporarilyUnresolved =
                AgentLearningEvaluationIntegrity.freezeCandidate(
                        candidate, firstOrder, risk, null, objectMapper);

        assertThat(first.candidateHash()).isEqualTo(same.candidateHash());
        assertThat(first.artifactHash()).isEqualTo(same.artifactHash());
        assertThat(first.versionRef()).isEqualTo(same.versionRef());
        assertThat(changed.candidateHash()).isNotEqualTo(first.candidateHash());
        assertThat(changed.artifactHash()).isNotEqualTo(first.artifactHash());
        assertThat(changed.versionRef()).isNotEqualTo(first.versionRef());
        assertThat(first.artifactVerificationStatus()).isEqualTo("VERIFIED");
        assertThat(first.evidenceBindingVerified()).isTrue();
        assertThat(temporarilyUnresolved.candidateHash()).isEqualTo(first.candidateHash());
        assertThat(temporarilyUnresolved.evidenceBindingVerified()).isFalse();
    }

    @Test
    void promotionProofFailsClosedWhenDatasetOrConfidenceBindingIsMissing() {
        AgentLearningCandidate candidate = verifiedCandidate();
        candidate.setFrozenCandidateRevisionId(UUID.randomUUID());
        candidate.setFrozenCandidateHash("a".repeat(64));
        candidate.setFrozenArtifactHash("b".repeat(64));
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setStatus(AgentLearningEvaluationStatus.PASSED.name());
        run.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        run.setCandidateRevisionId(candidate.getFrozenCandidateRevisionId());
        run.setCandidateRevisionHash(candidate.getFrozenCandidateHash());
        run.setCandidateArtifactHash(candidate.getFrozenArtifactHash());
        run.setCandidateArtifactVerificationStatus("VERIFIED");
        run.setEvaluationSetId(UUID.randomUUID());
        run.setEvaluationSetHash("c".repeat(64));
        run.setEvaluatorVersion("paired-evaluator-v7");
        run.setSampleSize(10);
        run.setScoreDelta(0.08d);
        run.setMinimumScoreDelta(0.03d);
        run.setConfidenceLowerBound(0.05d);
        run.setConfidenceConditionMet(true);

        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run)).isTrue();

        run.setConfidenceConditionMet(false);
        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run)).isFalse();
        run.setConfidenceConditionMet(true);
        run.setEvaluationSetHash("");
        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run)).isFalse();
    }

    @Test
    void promotionProofChecksEveryStatusIdentityHashDatasetScoreAndConfidenceCondition() {
        AgentLearningCandidate candidate = verifiedCandidate();
        candidate.setFrozenCandidateRevisionId(UUID.randomUUID());
        candidate.setFrozenCandidateHash("a".repeat(64));
        candidate.setFrozenArtifactHash("b".repeat(64));

        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(null, validRun(candidate))).isFalse();
        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, null)).isFalse();
        assertInvalid(candidate, run -> run.setStatus(AgentLearningEvaluationStatus.FAILED.name()));
        assertInvalid(candidate, run -> run.setGateVerdict(AgentLearningGateVerdict.FAILED.name()));
        UUID frozenId = candidate.getFrozenCandidateRevisionId();
        candidate.setFrozenCandidateRevisionId(null);
        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, validRun(candidate))).isFalse();
        candidate.setFrozenCandidateRevisionId(frozenId);
        assertInvalid(candidate, run -> run.setCandidateRevisionId(UUID.randomUUID()));
        assertInvalid(candidate, run -> run.setCandidateRevisionHash("bad"));
        assertInvalid(candidate, run -> run.setCandidateArtifactHash("bad"));
        assertInvalid(candidate, run -> run.setCandidateArtifactVerificationStatus("NOT_VERIFIED"));
        assertInvalid(candidate, run -> run.setEvaluationSetId(null));
        assertInvalid(candidate, run -> run.setEvaluationSetHash("bad"));
        assertInvalid(candidate, run -> run.setEvaluatorVersion(null));
        assertInvalid(candidate, run -> run.setEvaluatorVersion(" "));
        assertInvalid(candidate, run -> run.setSampleSize(1));
        assertInvalid(candidate, run -> run.setConfidenceConditionMet(null));
        assertInvalid(candidate, run -> run.setConfidenceConditionMet(false));
        assertInvalid(candidate, run -> run.setScoreDelta(Double.NaN));
        assertInvalid(candidate, run -> run.setScoreDelta(0.0d));
        assertInvalid(candidate, run -> run.setMinimumScoreDelta(-0.1d));
        assertInvalid(candidate, run -> {
            run.setScoreDelta(0.02d);
            run.setMinimumScoreDelta(0.03d);
        });
        assertInvalid(candidate, run -> run.setConfidenceLowerBound(Double.NaN));
        assertInvalid(candidate, run -> run.setConfidenceLowerBound(0.0d));
        assertInvalid(candidate, run -> {
            run.setConfidenceLowerBound(0.02d);
            run.setMinimumScoreDelta(0.03d);
        });
        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, validRun(candidate))).isTrue();
    }

    @Test
    void evidenceBindingAndSnapshotHelpersCoverNullCandidateEveryProofMismatchAndParsingFailure() {
        AgentLearningCandidate candidate = verifiedCandidate();
        Map<String, Object> risk = Map.of("runtimeModeFingerprint", "mode-fp");
        ImmutableEvidencePackageQueryPort.Proof proof = proof(candidate);

        AgentLearningEvaluationIntegrity.FrozenCandidate empty = AgentLearningEvaluationIntegrity.freezeCandidate(
                null, null, null, null, objectMapper);
        assertThat(empty.artifactVerificationStatus()).isEqualTo("NOT_VERIFIED");
        assertThat(empty.evidenceBindingVerified()).isFalse();
        candidate.setTargetRef(" ");
        assertThat(AgentLearningEvaluationIntegrity.freezeCandidate(candidate, null, null, proof, objectMapper)
                .artifactVerificationStatus()).isEqualTo("NOT_VERIFIED");
        candidate.setTargetRef("skill-a");

        List<ImmutableEvidencePackageQueryPort.Proof> rejected = new ArrayList<>();
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), false, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, false, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, false));
        rejected.add(copyProof(proof, UUID.randomUUID(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), "f".repeat(64), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), List.of(UUID.randomUUID()),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), UUID.randomUUID(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                new ImprovementScope("other", proof.scope().projectId(), proof.scope().workspaceId(), proof.scope().sessionId()),
                proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                new ImprovementScope(proof.scope().tenantId(), "other", proof.scope().workspaceId(), proof.scope().sessionId()),
                proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                new ImprovementScope(proof.scope().tenantId(), proof.scope().projectId(), "other", proof.scope().sessionId()),
                proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                new ImprovementScope(proof.scope().tenantId(), proof.scope().projectId(), proof.scope().workspaceId(), "other"),
                proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), "other", proof.runtimeModeFingerprint(), proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), "other", proof.provenance(), true, true, true));
        rejected.add(copyProof(proof, proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), "SYNTHETIC", true, true, true));
        for (ImmutableEvidencePackageQueryPort.Proof rejectedProof : rejected) {
            assertThat(AgentLearningEvaluationIntegrity.freezeCandidate(
                    candidate, Map.of(), risk, rejectedProof, objectMapper).evidenceBindingVerified()).isFalse();
        }
        candidate.setExcludedFromLearning(true);
        assertThat(AgentLearningEvaluationIntegrity.freezeCandidate(candidate, Map.of(), risk, proof, objectMapper)
                .evidenceBindingVerified()).isFalse();
        candidate.setExcludedFromLearning(false);
        candidate.setIntegrityStatus("UNVERIFIED");
        assertThat(AgentLearningEvaluationIntegrity.freezeCandidate(candidate, Map.of(), risk, proof, objectMapper)
                .evidenceBindingVerified()).isFalse();

        assertThat(AgentLearningEvaluationIntegrity.evidenceItemIds(null, objectMapper)).isEmpty();
        assertThat(AgentLearningEvaluationIntegrity.evidenceItemIds(" ", objectMapper)).isEmpty();
        assertThat(AgentLearningEvaluationIntegrity.evidenceItemIds("bad", objectMapper)).isEmpty();
        assertThat(AgentLearningEvaluationIntegrity.evidenceItemIds("[null,\" \",1,\" value \"]", objectMapper))
                .containsExactly("1", "value");
        assertThat(AgentLearningEvaluationIntegrity.sha256(null)).hasSize(64);
        assertThat(AgentLearningEvaluationIntegrity.sha256Value(null)).isFalse();
        assertThat(AgentLearningEvaluationIntegrity.sha256Value("a".repeat(64))).isTrue();

        Map<String, Object> cyclic = new LinkedHashMap<>();
        cyclic.put("self", cyclic);
        assertThatThrownBy(() -> AgentLearningEvaluationIntegrity.canonicalJson(cyclic, objectMapper))
                .isInstanceOf(ResponseStatusException.class);
    }

    private AgentLearningCandidate verifiedCandidate() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setCandidateType(AgentLearningCandidateType.SKILL_PATCH.name());
        candidate.setCandidateSchemaVersion("learning-candidate-v2");
        candidate.setTargetRef("skill-a");
        candidate.setSummary("candidate");
        candidate.setTenantId("tenant-a");
        candidate.setProjectId(UUID.randomUUID());
        candidate.setWorkspaceId("workspace-a");
        candidate.setSessionId(UUID.randomUUID());
        candidate.setSourceTrajectoryId(UUID.randomUUID());
        candidate.setRuntimeModeId("TMS_WORKER");
        candidate.setEvidencePackageId(UUID.randomUUID());
        candidate.setEvidencePackageHash("d".repeat(64));
        candidate.setEvidenceItemIdsJson("[\"" + UUID.randomUUID() + "\"]");
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setExcludedFromLearning(false);
        return candidate;
    }

    private AgentLearningEvaluationRun validRun(AgentLearningCandidate candidate) {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setStatus(AgentLearningEvaluationStatus.PASSED.name());
        run.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        run.setCandidateRevisionId(candidate.getFrozenCandidateRevisionId());
        run.setCandidateRevisionHash(candidate.getFrozenCandidateHash());
        run.setCandidateArtifactHash(candidate.getFrozenArtifactHash());
        run.setCandidateArtifactVerificationStatus("VERIFIED");
        run.setEvaluationSetId(UUID.randomUUID());
        run.setEvaluationSetHash("c".repeat(64));
        run.setEvaluatorVersion("paired-evaluator-v7");
        run.setSampleSize(10);
        run.setScoreDelta(0.08d);
        run.setMinimumScoreDelta(0.03d);
        run.setConfidenceLowerBound(0.05d);
        run.setConfidenceConditionMet(true);
        return run;
    }

    private void assertInvalid(AgentLearningCandidate candidate,
                               java.util.function.Consumer<AgentLearningEvaluationRun> mutation) {
        AgentLearningEvaluationRun run = validRun(candidate);
        mutation.accept(run);
        assertThat(AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run)).isFalse();
    }

    private ImmutableEvidencePackageQueryPort.Proof copyProof(
            ImmutableEvidencePackageQueryPort.Proof original,
            UUID packageId,
            UUID trajectoryId,
            String snapshotHash,
            List<UUID> itemIds,
            ImprovementScope scope,
            String runtimeModeId,
            String fingerprint,
            String provenance,
            boolean verified,
            boolean productionEligible,
            boolean usableNow
    ) {
        return new ImmutableEvidencePackageQueryPort.Proof(
                packageId, trajectoryId, snapshotHash, original.itemSetHash(), itemIds, scope,
                runtimeModeId, fingerprint, provenance,
                verified ? original.integrityStatus() : "UNVERIFIED", original.completenessStatus(),
                productionEligible, usableNow);
    }

    private ImmutableEvidencePackageQueryPort.Proof proof(AgentLearningCandidate candidate) {
        List<String> ids = AgentLearningEvaluationIntegrity.evidenceItemIds(
                candidate.getEvidenceItemIdsJson(), objectMapper);
        return new ImmutableEvidencePackageQueryPort.Proof(
                candidate.getEvidencePackageId(),
                candidate.getSourceTrajectoryId(),
                candidate.getEvidencePackageHash(),
                "e".repeat(64),
                ids.stream().map(UUID::fromString).toList(),
                new ImprovementScope(
                        candidate.getTenantId(),
                        candidate.getProjectId().toString(),
                        candidate.getWorkspaceId(),
                        candidate.getSessionId().toString()),
                candidate.getRuntimeModeId(),
                "mode-fp",
                "REAL",
                "VERIFIED",
                "COMPLETE",
                true,
                true
        );
    }
}
