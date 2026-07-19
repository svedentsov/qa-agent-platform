package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.DeploymentProof;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J4DeploymentProofGateTest {

    private static final String CURRENT_FINGERPRINT = "a".repeat(64);
    private static final String CURRENT_TARGET = "http://127.0.0.1:8080/qa-assistant";

    @Test
    void derivesTheProofFromTheLoadedArtifactAndConfiguredOriginBeforeRunning() {
        J4DeploymentProofGate gate = gate("", "", CURRENT_FINGERPRINT);
        DeploymentProof current = gate.currentProof(CURRENT_TARGET);
        AtomicInteger operations = new AtomicInteger();

        Mono<String> guarded = gate.verifyThen(
                current, CURRENT_TARGET,
                () -> Mono.just("run-" + operations.incrementAndGet()));

        assertThat(current.deploymentRevision()).isEqualTo(CURRENT_FINGERPRINT);
        assertThat(current.deploymentEvidenceHash()).matches("[0-9a-f]{64}");
        assertThat(operations).hasValue(0);
        assertThat(guarded.block()).isEqualTo("run-1");
        assertThat(operations).hasValue(1);
    }

    @Test
    void rejectsAProofFromAnOlderBuildBeforeTheProtectedOperation() {
        J4DeploymentProofGate gate = gate("", "", CURRENT_FINGERPRINT);
        DeploymentProof current = gate.currentProof(CURRENT_TARGET);
        AtomicInteger operations = new AtomicInteger();

        Mono<String> guarded = gate.verifyThen(
                new DeploymentProof("c".repeat(64), current.deploymentEvidenceHash()),
                CURRENT_TARGET,
                () -> Mono.just("run-" + operations.incrementAndGet()));

        assertThatThrownBy(guarded::block)
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_DEPLOYMENT_PROOF_STALE_OR_TAMPERED");
        assertThat(operations).hasValue(0);
    }

    @Test
    void rejectsATamperedEvidenceHashBeforeTheProtectedOperation() {
        J4DeploymentProofGate gate = gate("", "", CURRENT_FINGERPRINT);
        DeploymentProof current = gate.currentProof(CURRENT_TARGET);
        AtomicInteger operations = new AtomicInteger();

        Mono<String> guarded = gate.verifyThen(
                new DeploymentProof(current.deploymentRevision(), "d".repeat(64)),
                CURRENT_TARGET,
                () -> Mono.just("run-" + operations.incrementAndGet()));

        assertThatThrownBy(guarded::block)
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_DEPLOYMENT_PROOF_STALE_OR_TAMPERED");
        assertThat(operations).hasValue(0);
    }

    @Test
    void rejectsAUserTargetFromAnotherOriginBeforeTheProtectedOperation() {
        J4DeploymentProofGate gate = gate("", "", CURRENT_FINGERPRINT);
        DeploymentProof current = gate.currentProof(CURRENT_TARGET);
        AtomicInteger operations = new AtomicInteger();

        Mono<String> guarded = gate.verifyThen(
                current, "http://127.0.0.1:8081/qa-assistant",
                () -> Mono.just("run-" + operations.incrementAndGet()));

        assertThatThrownBy(guarded::block)
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_DEPLOYMENT_TARGET_ORIGIN_MISMATCH");
        assertThat(operations).hasValue(0);
    }

    @Test
    void bindsTheEvidenceHashToTheConfiguredApplicationOrigin() {
        J4DeploymentProofGate first = gateForOrigin(
                "http://127.0.0.1:8080/", CURRENT_FINGERPRINT);
        J4DeploymentProofGate second = gateForOrigin(
                "http://127.0.0.1:8081/", CURRENT_FINGERPRINT);

        DeploymentProof firstProof = first.currentProof("http://127.0.0.1:8080/qa-assistant");
        DeploymentProof secondProof = second.currentProof("http://127.0.0.1:8081/qa-assistant");

        assertThat(secondProof.deploymentRevision())
                .isEqualTo(firstProof.deploymentRevision());
        assertThat(secondProof.deploymentEvidenceHash())
                .isNotEqualTo(firstProof.deploymentEvidenceHash());
    }

    @Test
    void rejectsAnArbitraryConfiguredHashInsteadOfTrustingIt() {
        J4DeploymentProofGate gate = gate(
                CURRENT_FINGERPRINT, "f".repeat(64), CURRENT_FINGERPRINT);

        assertThat(gate.available()).isFalse();
        assertThatThrownBy(() -> gate.currentProof(CURRENT_TARGET))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_DEPLOYMENT_CONFIGURED_PROOF_MISMATCH");
    }

    @Test
    void rejectsFilesChangedAfterApplicationStartupBeforeTheProtectedOperation() {
        AtomicReference<String> actualFingerprint =
                new AtomicReference<>(CURRENT_FINGERPRINT);
        J4DeploymentProofGate gate = gate(
                "", "", actualFingerprint::get);
        DeploymentProof captured = gate.currentProof(CURRENT_TARGET);
        AtomicInteger operations = new AtomicInteger();
        actualFingerprint.set("e".repeat(64));

        Mono<String> guarded = gate.verifyThen(
                captured, CURRENT_TARGET,
                () -> Mono.just("run-" + operations.incrementAndGet()));

        assertThatThrownBy(guarded::block)
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_DEPLOYMENT_FILES_CHANGED_RESTART_REQUIRED");
        assertThat(operations).hasValue(0);
    }

    @Test
    void failsClosedWhenTheLoadedArtifactFingerprintIsInvalid() {
        assertThatThrownBy(() -> gate("", "", "not-a-sha256"))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_DEPLOYMENT_FINGERPRINT_INVALID");
    }

    private J4DeploymentProofGate gate(
            String configuredRevision,
            String configuredEvidenceHash,
            String actualFingerprint
    ) {
        return gate(configuredRevision, configuredEvidenceHash, () -> actualFingerprint);
    }

    private J4DeploymentProofGate gate(
            String configuredRevision,
            String configuredEvidenceHash,
            J4DeploymentArtifactFingerprint actualFingerprint
    ) {
        return gate(configuredRevision, configuredEvidenceHash,
                "http://127.0.0.1:8080/", actualFingerprint);
    }

    private J4DeploymentProofGate gateForOrigin(
            String configuredOrigin,
            String actualFingerprint
    ) {
        return gate("", "", configuredOrigin, () -> actualFingerprint);
    }

    private J4DeploymentProofGate gate(
            String configuredRevision,
            String configuredEvidenceHash,
            String configuredOrigin,
            J4DeploymentArtifactFingerprint actualFingerprint
    ) {
        LocalExploratoryBrowserProperties browser = new LocalExploratoryBrowserProperties(
                true, null, null, null, null, 0, null,
                configuredOrigin, null);
        return new J4DeploymentProofGate(
                new J4DeploymentProofProperties(
                        configuredRevision, configuredEvidenceHash),
                browser,
                actualFingerprint);
    }
}
