package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostRunImmutableEvidencePackageQueryAdapterTest {

    @Test
    void mapsOnlyTheAlreadyRestoredPackageAndExactScope() {
        UUID packageId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        Instant observedAt = Instant.parse("2026-07-03T08:00:00Z");
        PostRunEvidenceItem scope = new PostRunEvidenceItem(
                itemId,
                2,
                "SCOPE_BINDING",
                trajectoryId + "#scope",
                "post-run-evidence-v1",
                "1".repeat(64),
                "VERIFIED",
                "DERIVED_FROM_VERIFIED_TRAJECTORY",
                observedAt,
                observedAt.plusSeconds(3600),
                Map.of(
                        "tenantId", "tenant-a",
                        "projectId", "project-a",
                        "workspaceId", "workspace-a",
                        "sessionId", "session-a"
                ),
                "2".repeat(64)
        );
        PostRunEvidencePackage evidence = new PostRunEvidencePackage(
                trajectoryId,
                UUID.randomUUID(),
                "agent-runtime",
                "SUCCESS",
                false,
                "completed",
                1,
                "QA",
                "TMS_WORKER",
                "mode-fp",
                List.of("completed"),
                List.of(),
                List.of(),
                Map.of(),
                PostRunEvidenceProvenance.REAL
        );
        FrozenPostRunEvidencePackage frozen = new FrozenPostRunEvidencePackage(
                packageId,
                reviewId,
                trajectoryId,
                "post-run-evidence-v1",
                "REAL",
                "VERIFIED",
                "COMPLETE",
                true,
                "3".repeat(64),
                "4".repeat(64),
                observedAt,
                List.of(scope),
                evidence,
                true
        );
        PostRunEvidencePackageStore store = mock(PostRunEvidencePackageStore.class);
        when(store.findByPackageId(packageId)).thenReturn(Mono.just(frozen));

        StepVerifier.create(new PostRunImmutableEvidencePackageQueryAdapter(store).findById(packageId))
                .assertNext(proof -> {
                    assertThat(proof.verified()).isTrue();
                    assertThat(proof.packageId()).isEqualTo(packageId);
                    assertThat(proof.trajectoryId()).isEqualTo(trajectoryId);
                    assertThat(proof.itemIds()).containsExactly(itemId);
                    assertThat(proof.scope().tenantId()).isEqualTo("tenant-a");
                    assertThat(proof.runtimeModeFingerprint()).isEqualTo("mode-fp");
                    assertThat(proof.productionEligible()).isTrue();
                    assertThat(proof.usableNow()).isTrue();
                })
                .verifyComplete();
    }
}
