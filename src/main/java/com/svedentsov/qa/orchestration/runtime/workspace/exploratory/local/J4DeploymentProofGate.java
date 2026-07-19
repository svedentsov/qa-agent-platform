package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.DeploymentProof;
import reactor.core.publisher.Mono;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Compares a captured J4 deployment identity with the identity of the running
 * application immediately before the browser operation is subscribed.
 */
public final class J4DeploymentProofGate {

    private static final String ATTESTATION_SCHEMA = "j4-deployment-attestation-v2";

    private final J4DeploymentProofProperties configuredPins;
    private final LocalExploratoryBrowserProperties browser;
    private final J4DeploymentArtifactFingerprint artifactFingerprint;
    private final String startupFingerprint;

    public J4DeploymentProofGate(
            J4DeploymentProofProperties configuredPins,
            LocalExploratoryBrowserProperties browser,
            J4DeploymentArtifactFingerprint artifactFingerprint
    ) {
        this.configuredPins = Objects.requireNonNull(configuredPins, "configuredPins");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.artifactFingerprint = Objects.requireNonNull(
                artifactFingerprint, "artifactFingerprint");
        this.startupFingerprint = validFingerprint(artifactFingerprint.fingerprint());
    }

    public boolean available() {
        try {
            current();
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    public DeploymentProof currentProof(String targetUri) {
        CurrentDeployment deployment = current();
        String targetOrigin = canonicalOrigin(targetUri);
        if (!constantEquals(deployment.origin(), targetOrigin)) {
            throw new SecurityException("J4_DEPLOYMENT_TARGET_ORIGIN_MISMATCH");
        }
        return deployment.proof();
    }

    public <T> Mono<T> verifyThen(
            DeploymentProof captured,
            String targetUri,
            Supplier<? extends Mono<T>> protectedOperation
    ) {
        Objects.requireNonNull(captured, "captured");
        Objects.requireNonNull(targetUri, "targetUri");
        Objects.requireNonNull(protectedOperation, "protectedOperation");
        return Mono.defer(() -> {
            requireCurrent(captured, targetUri);
            return Objects.requireNonNull(
                    protectedOperation.get(), "protectedOperation result");
        });
    }

    private void requireCurrent(DeploymentProof captured, String targetUri) {
        DeploymentProof current = currentProof(targetUri);
        if (!sameProof(current, captured)) {
            throw new SecurityException("J4_DEPLOYMENT_PROOF_STALE_OR_TAMPERED");
        }
    }

    private CurrentDeployment current() {
        try {
            String currentFingerprint = validFingerprint(artifactFingerprint.fingerprint());
            if (!constantEquals(startupFingerprint, currentFingerprint)) {
                throw new SecurityException(
                        "J4_DEPLOYMENT_FILES_CHANGED_RESTART_REQUIRED");
            }
            String origin = canonicalOrigin(browser.startUri());
            String evidenceHash = attestationHash(startupFingerprint, origin);
            DeploymentProof derived = new DeploymentProof(startupFingerprint, evidenceHash);
            if (!configuredPins.empty() && !sameProof(configuredPins.proof(), derived)) {
                throw new SecurityException("J4_DEPLOYMENT_CONFIGURED_PROOF_MISMATCH");
            }
            return new CurrentDeployment(origin, derived);
        } catch (SecurityException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new SecurityException("J4_DEPLOYMENT_PROOF_UNAVAILABLE", error);
        }
    }

    private String validFingerprint(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new SecurityException("J4_DEPLOYMENT_FINGERPRINT_INVALID");
        }
        return value;
    }

    private boolean sameProof(DeploymentProof current, DeploymentProof captured) {
        byte[] expected = canonical(current);
        byte[] actual = canonical(captured);
        return MessageDigest.isEqual(expected, actual);
    }

    private boolean constantEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private String attestationHash(String revision, String origin) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            frame(digest, ATTESTATION_SCHEMA);
            frame(digest, revision);
            frame(digest, origin);
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private String canonicalOrigin(String rawUri) {
        try {
            URI uri = URI.create(Objects.requireNonNull(rawUri, "targetUri").strip()).normalize();
            String scheme = uri.getScheme() == null
                    ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!("http".equals(scheme) || "https".equals(scheme))
                    || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getPort() == 0) {
                throw new SecurityException("J4_DEPLOYMENT_TARGET_ORIGIN_INVALID");
            }
            String rawHost = uri.getHost().toLowerCase(Locale.ROOT);
            String host = rawHost.indexOf(':') >= 0 ? rawHost : IDN.toASCII(rawHost);
            int port = uri.getPort() > 0 ? uri.getPort() : "https".equals(scheme) ? 443 : 80;
            return new URI(scheme, null, host, port, null, null, null).toASCIIString();
        } catch (SecurityException error) {
            throw error;
        } catch (IllegalArgumentException | URISyntaxException error) {
            throw new SecurityException("J4_DEPLOYMENT_TARGET_ORIGIN_INVALID", error);
        }
    }

    private void frame(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private byte[] canonical(DeploymentProof proof) {
        return (proof.deploymentRevision() + '\0' + proof.deploymentEvidenceHash())
                .getBytes(StandardCharsets.UTF_8);
    }

    private record CurrentDeployment(String origin, DeploymentProof proof) {
        private CurrentDeployment {
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(proof, "proof");
        }
    }
}
