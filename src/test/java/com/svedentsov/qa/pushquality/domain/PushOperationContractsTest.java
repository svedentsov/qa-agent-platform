package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationKind.CORRECTED_EXPORT_CREATE;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationKind.RUN_TECHNICAL_RETRY;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.framedFingerprint;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.identity;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushOperationContractsTest {

    private static final UUID PROJECT = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final String HASH = "a".repeat(64);

    @Test
    void versionedKeyCarriesTypedGenerationWhileLegacyKeyRemainsReplayable() {
        String versioned = "push-op-v3:run-retry:g7:"
                + "30000000-0000-0000-0000-000000000001";
        String fingerprint = framedFingerprint(
                "push-run-technical-retry-v1",
                PROJECT.toString(),
                RUN.toString(),
                "USER_TECHNICAL_RETRY"
        );

        PushOperationContracts.OperationIdentity operation = identity(
                RUN_TECHNICAL_RETRY,
                new PushOperationContracts.RunScope(PROJECT, RUN),
                versioned,
                HASH,
                fingerprint
        );

        assertThat(operation.generation()).isEqualTo(7L);
        assertThat(identity(
                RUN_TECHNICAL_RETRY,
                new PushOperationContracts.RunScope(PROJECT, RUN),
                "legacy-client-key",
                HASH,
                fingerprint
        ).generation()).isZero();
    }

    @Test
    void versionedKeyCannotCrossOperationBoundaryOrUseMalformedGeneration() {
        String runKey = "push-op-v3:run-retry:g2:"
                + "30000000-0000-0000-0000-000000000001";

        assertThatThrownBy(() -> PushOperationContracts.generation(
                CORRECTED_EXPORT_CREATE,
                runKey
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match endpoint");
        assertThatThrownBy(() -> PushOperationContracts.generation(
                RUN_TECHNICAL_RETRY,
                "push-op-v3:run-retry:g0:not-a-uuid"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("malformed");
    }

    @Test
    void identityContainsOnlyBoundedCoordinatesAndHashes() {
        String privateRequester = "owner@example.test";
        PushOperationContracts.OperationIdentity operation = identity(
                CORRECTED_EXPORT_CREATE,
                new PushOperationContracts.ExportScope(
                        PROJECT,
                        RUN,
                        privateRequester
                ),
                "legacy-export-key",
                HASH,
                "b".repeat(64)
        );

        assertThat(operation.toString())
                .doesNotContain(privateRequester)
                .doesNotContain(HASH)
                .contains("[REDACTED]", "[SHA256]");
        assertThatThrownBy(() -> new PushOperationContracts.OperationIdentity(
                RUN_TECHNICAL_RETRY,
                new PushOperationContracts.RunScope(PROJECT, RUN),
                1_000_000_000L,
                HASH,
                "b".repeat(64)
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void framedFingerprintIsStableAndBoundarySensitive() {
        assertThat(framedFingerprint("v1", "ab", "c"))
                .isEqualTo(framedFingerprint("v1", "ab", "c"))
                .isNotEqualTo(framedFingerprint("v1", "a", "bc"))
                .matches("[0-9a-f]{64}");
    }
}
