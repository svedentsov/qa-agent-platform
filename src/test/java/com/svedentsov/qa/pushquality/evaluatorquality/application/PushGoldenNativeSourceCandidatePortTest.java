package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushGoldenNativeSourceCandidatePortTest {
    private static final String HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final UUID PROJECT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID DATASET = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID CANDIDATE = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID IMPORT = UUID.fromString("00000000-0000-0000-0000-000000000004");

    @Test
    void candidateRequiresTheCanonicalDatabaseLocatorAndLowercaseHashes() {
        var candidate = candidate();

        assertThat(candidate.artifactLocator()).isEqualTo(
            PushGoldenNativeSourceCandidatePort.StageCandidate.canonicalSourceLocator(
                PROJECT, DATASET, CANDIDATE
            )
        );

        assertThatThrownBy(() -> new PushGoldenNativeSourceCandidatePort.StageCandidate(
            CANDIDATE, DATASET, PROJECT, "EVALUATOR", IMPORT, 1, "source-1",
            Instant.parse("2026-09-19T00:00:00Z"),
            "pushquality://wrong", 1L, HASH, HASH, HASH, HASH, HASH,
            "[\"SLICE\"]", HASH, HASH, HASH, "stage", Instant.EPOCH
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void preparationResultKeepsOnlyEvidenceCountsAndCopiesLists() {
        UUID promoted = UUID.randomUUID();
        var promotedIds = new java.util.ArrayList<>(List.of(promoted));
        var rejectionCodes = new java.util.ArrayList<>(List.of(
            "GOLDEN_NATIVE_SOURCE_CANDIDATE_OVERLAP"
        ));
        var result = new PushGoldenNativeSourceCandidatePort.PreparationResult(
            2, 2, 1, 1, promotedIds, rejectionCodes
        );

        promotedIds.clear();
        rejectionCodes.clear();
        assertThat(result.promotedCandidateIds()).containsExactly(promoted);
        assertThat(result.rejectionCodes()).containsExactly(
            "GOLDEN_NATIVE_SOURCE_CANDIDATE_OVERLAP"
        );
    }

    private static PushGoldenNativeSourceCandidatePort.StageCandidate candidate() {
        return new PushGoldenNativeSourceCandidatePort.StageCandidate(
            CANDIDATE, DATASET, PROJECT, "EVALUATOR", IMPORT, 1, "source-1",
            Instant.parse("2026-09-19T00:00:00Z"),
            PushGoldenNativeSourceCandidatePort.StageCandidate.canonicalSourceLocator(
                PROJECT, DATASET, CANDIDATE
            ),
            1L, HASH, HASH, HASH, HASH, HASH, "[\"SLICE\"]",
            HASH, HASH, HASH, "stage", Instant.parse("2026-09-19T00:00:01Z")
        );
    }
}
