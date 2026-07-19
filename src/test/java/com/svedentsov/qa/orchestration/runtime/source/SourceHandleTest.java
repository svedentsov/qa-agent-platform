package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SourceHandleTest {

    private static final String UPPERCASE_SHA_256 = "A".repeat(64);
    private static final Instant CREATED_AT = Instant.parse("2026-07-09T08:00:00Z");
    private static final Instant READY_AT = Instant.parse("2026-07-09T08:00:30Z");

    @Test
    void snapshotsAliasesAndNormalizesSha256() {
        List<String> aliases = new ArrayList<>(List.of(" handbook.pdf ", "handbook", "handbook"));

        SourceHandle handle = handle(
                aliases,
                SourceLifecycleStatus.READY,
                null,
                "must be discarded",
                READY_AT
        );
        aliases.add("late-alias");

        assertThat(handle.aliases()).containsExactly("handbook.pdf", "handbook");
        assertThat(handle.aliases()).doesNotContain("late-alias");
        assertThat(handle.contentHash()).isEqualTo("a".repeat(64));
        assertThat(handle.failureCode()).isNull();
        assertThat(handle.failureMessage()).isNull();
    }

    @Test
    void publicFailureMasksForbiddenCodeAndDiscardsInternalDetails() {
        SourceFailure failure = new SourceFailure(
                SourceFailureCode.SOURCE_FORBIDDEN,
                "C:\\uploads\\tenant-secret\\source.pdf",
                true
        );
        SourceHandle handle = handle(
                List.of(),
                SourceLifecycleStatus.FAILED,
                SourceFailureCode.SOURCE_FORBIDDEN,
                "s3://private-bucket/secret-object",
                null
        );

        assertThat(failure.code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
        assertThat(failure.message()).isEqualTo("The selected source is unavailable.");
        assertThat(failure.retryable()).isFalse();
        assertThat(handle.failureCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
        assertThat(handle.failureMessage())
                .isEqualTo("The selected source is unavailable.")
                .doesNotContain("uploads", "bucket", "secret");
    }

    @Test
    void rejectsNonSha256NegativeSizeAndInvalidLifecycleShape() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "handbook.pdf",
                List.of(),
                "not-a-sha256",
                "application/pdf",
                10,
                SourceLifecycleStatus.UPLOADED,
                null,
                null,
                CREATED_AT,
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "handbook.pdf",
                List.of(),
                UPPERCASE_SHA_256,
                "application/pdf",
                -1,
                SourceLifecycleStatus.UPLOADED,
                null,
                null,
                CREATED_AT,
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> handle(
                List.of(),
                SourceLifecycleStatus.READY,
                null,
                null,
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> handle(
                List.of(),
                SourceLifecycleStatus.FAILED,
                null,
                null,
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> handle(
                List.of(),
                SourceLifecycleStatus.QUARANTINED,
                null,
                null,
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> handle(
                List.of(),
                SourceLifecycleStatus.READY,
                SourceFailureCode.INDEXING_FAILED,
                "must not be accepted",
                READY_AT
        ));
    }

    private SourceHandle handle(
            List<String> aliases,
            SourceLifecycleStatus status,
            SourceFailureCode failureCode,
            String failureMessage,
            Instant readyAt
    ) {
        return new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                " handbook.pdf ",
                aliases,
                UPPERCASE_SHA_256,
                " application/pdf ",
                42,
                status,
                failureCode,
                failureMessage,
                CREATED_AT,
                readyAt
        );
    }
}
