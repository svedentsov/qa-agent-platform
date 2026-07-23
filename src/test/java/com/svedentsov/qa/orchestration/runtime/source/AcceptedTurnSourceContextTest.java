package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AcceptedTurnSourceContextTest {

    @Test
    void preReadyBindingKeepsCompatibilityIdsButProducesTypedRuntimeFailure() {
        UUID file = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        SourceHandle uploaded = new SourceHandle(
                source,
                UUID.randomUUID(),
                "upload.txt",
                List.of(),
                "a".repeat(64),
                "text/plain",
                12,
                SourceLifecycleStatus.INDEXING,
                null,
                null,
                Instant.parse("2026-07-10T08:00:00Z"),
                null
        );
        AcceptedTurnSourceContext context = new AcceptedTurnSourceContext(
                List.of(file), List.of(), List.of(uploaded), true
        );
        UniversalRequest original = new UniversalRequest(
                "read it", UUID.randomUUID(), null, null, null, null, null,
                null, null, null, null, null, InteractionMode.AGENT
        );

        UniversalRequest effective = context.applyTo(original);
        assertThat(effective.fileIds()).containsExactly(file);
        assertThat(context.runtimeReadinessFailure()).satisfies(error -> {
            assertThat(error.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_READY);
            assertThat(error.sourceId()).isEqualTo(source);
        });
    }

    @Test
    void readyPinnedVersionsHaveNoRuntimeReadinessFailure() {
        Instant created = Instant.parse("2026-07-10T08:00:00Z");
        SourceHandle ready = new SourceHandle(
                UUID.randomUUID(), UUID.randomUUID(), "ready.txt", List.of(),
                "b".repeat(64), "text/plain", 12, SourceLifecycleStatus.READY,
                null, null, created, created.plusSeconds(1)
        );

        assertThat(new AcceptedTurnSourceContext(List.of(), List.of(), List.of(ready), true)
                .runtimeReadinessFailure()).isNull();
    }

    @Test
    void rejectedResolutionPreservesExactTypedFailureForPostAcceptancePersistence() {
        UUID pageId = UUID.randomUUID();
        SourceResolutionException failure = new SourceResolutionException(
                SourceFailureCode.SOURCE_NOT_FOUND,
                pageId
        );

        AcceptedTurnSourceContext context = AcceptedTurnSourceContext.rejected(
                List.of(),
                List.of(pageId),
                failure
        );

        assertThat(context.registryApplied()).isTrue();
        assertThat(context.knowledgePageIds()).containsExactly(pageId);
        assertThat(context.sourceHandles()).isEmpty();
        assertThat(context.runtimeReadinessFailure()).isSameAs(failure);
    }
}
