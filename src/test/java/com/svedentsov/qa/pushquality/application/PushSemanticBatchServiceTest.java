package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .BatchMetadataWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticStageResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .StageMetadataWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService
        .CreateSemanticBatchCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .ArtifactDeleteClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .ArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.support
        .InMemorySemanticArtifactLifecycle;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushSemanticBatchServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-07-28T19:00:00Z");
    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private final InMemoryStore store = new InMemoryStore();
    private final PushSemanticPrivatePayloadCodec codec =
            new PushSemanticPrivatePayloadCodec(
                    new ObjectMapper().findAndRegisterModules()
            );
    private final InMemorySemanticArtifactLifecycle lifecycle =
            new InMemorySemanticArtifactLifecycle(store);
    private final PushSemanticBatchService service =
            new PushSemanticBatchService(
                    store,
                    store,
                    lifecycle,
                    codec,
                    new PushSemanticBatchSanitizer(),
                    Clock.fixed(NOW, ZoneOffset.UTC)
            );

    @Test
    void createsAnIdempotentBoundedPrivateBatchAndLoadsItsCapability() {
        PushSemanticBatchAccess first = service.createBatch(command(item()))
                .block();
        PushSemanticBatchAccess replay = service.createBatch(command(item()))
                .block();
        PushSemanticBatchAccess loaded = service.loadBatchAccess(
                PROJECT_ID,
                first.semanticBatchId()
        ).block();

        assertThat(replay.semanticBatchId())
                .isEqualTo(first.semanticBatchId());
        assertThat(loaded.batchFingerprint())
                .isEqualTo(first.batchFingerprint());
        assertThat(first.expectedReferences()).singleElement()
                .satisfies(reference -> {
                    assertThat(reference.itemRef()).isEqualTo("item-1");
                    assertThat(reference.candidateRef()).isNull();
                });
        assertThat(first.toString())
                .doesNotContain("Скидка", "Описание", "a".repeat(64));
        assertThat(store.artifacts).hasSize(1);
    }

    @Test
    void createsBatchForAnImmutableStoredProfilePromptBinding() {
        PushSemanticBatchVersions storedProfile = new PushSemanticBatchVersions(
                "profile:" + PROJECT_ID + ":v2",
                "profile-version:" + RUN_ID + ":3",
                "1".repeat(64),
                "claim-extract-rubric-v17",
                "2".repeat(64),
                "claim-extract-v1",
                "3".repeat(64),
                "gpt-oss-20b-local-v1",
                "4".repeat(64),
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        SemanticTaskType.CLAIM_EXTRACT,
                        null
                )
        );
        CreateSemanticBatchCommand command =
                new CreateSemanticBatchCommand(
                        PROJECT_ID,
                        RUN_ID,
                        EvaluationSubjectType.BATCH_RUN,
                        RUN_ID,
                        new ContentTaskInput(
                                SemanticTaskType.CLAIM_EXTRACT,
                                List.of(item())
                        ),
                        "b".repeat(64),
                        storedProfile,
                        NOW.plusSeconds(3_600)
                );

        PushSemanticBatchAccess access = service.createBatch(command).block();

        assertThat(access).isNotNull();
        assertThat(access.versions()).isEqualTo(storedProfile);
        assertThat(store.artifacts).hasSize(1);
    }

    @Test
    void validatesExactPerItemCoverageBeforeIssuingAgentWrite() {
        PushSemanticBatchAccess access =
                service.createBatch(command(item())).block();
        ClaimExtractOutput valid = output("item-1", "a".repeat(64));

        ValidatedSemanticStageResultWrite write =
                service.validateStageResult(
                        access,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        valid
                );

        assertThat(write.outputFingerprint()).matches("[0-9a-f]{64}");
        assertThat(write.resultCount()).isOne();
        assertThat(write.toString())
                .doesNotContain("item-1", "a".repeat(64));
        assertThatThrownBy(() -> service.validateStageResult(
                access,
                UUID.randomUUID(),
                UUID.randomUUID(),
                output("other-item", "a".repeat(64))
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reference coverage");
    }

    @Test
    void rejectsSensitiveContentAndUnpinnedSanitizerVersion() {
        SemanticContentItem email = new SemanticContentItem(
                "item-1",
                "a".repeat(64),
                "Пишите user@example.org",
                "Описание",
                List.of()
        );
        PushSemanticBatchVersions wrong = versions(
                "semantic-sanitizer-untrusted"
        );

        assertThatThrownBy(() -> service.createBatch(
                command(email)
        )).isInstanceOf(
                PushSemanticBatchSanitizer
                        .SemanticBatchRejectedException.class
        );
        assertThatThrownBy(() -> service.createBatch(
                new CreateSemanticBatchCommand(
                        PROJECT_ID,
                        RUN_ID,
                        EvaluationSubjectType.BATCH_RUN,
                        RUN_ID,
                        new ContentTaskInput(
                                SemanticTaskType.CLAIM_EXTRACT,
                                List.of(item())
                        ),
                        "b".repeat(64),
                        wrong,
                        NOW.plusSeconds(3600)
                )
        ).block()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sanitizer version");
    }

    @Test
    void compensatesPhysicalArtifactWhenMetadataPublicationFails() {
        PushSemanticBatchMetadataPort metadata =
                mock(PushSemanticBatchMetadataPort.class);
        PushSemanticPrivateArtifactPort artifacts =
                mock(PushSemanticPrivateArtifactPort.class);
        PushSemanticArtifactLifecyclePort lifecycle =
                mock(PushSemanticArtifactLifecyclePort.class);
        PushSemanticBatchService failingService =
                new PushSemanticBatchService(
                        metadata,
                        artifacts,
                        lifecycle,
                        codec,
                        new PushSemanticBatchSanitizer(),
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        UUID writeToken = UUID.randomUUID();
        UUID deleteToken = UUID.randomUUID();
        when(lifecycle.reserve(any(), any(), any())).thenAnswer(invocation -> {
            SemanticArtifactCoordinate coordinate = invocation.getArgument(0);
            UUID metadataId = invocation.getArgument(1);
            return Mono.just(new ArtifactReservation(
                    coordinate,
                    metadataId,
                    writeToken,
                    NOW.plusSeconds(120),
                    false
            ));
        });
        when(artifacts.store(any(), any())).thenAnswer(invocation -> {
            SemanticArtifactCoordinate coordinate = invocation.getArgument(0);
            byte[] payload = invocation.getArgument(1);
            return Mono.just(new StoredSemanticArtifact(
                    coordinate.pathCoordinate().locator(),
                    InMemoryStore.sha256(payload),
                    payload.length
            ));
        });
        when(lifecycle.commitBatch(any(), any())).thenReturn(Mono.error(
                new IllegalStateException("metadata unavailable")
        ));
        when(lifecycle.claimCompensation(any(), any())).thenAnswer(
                invocation -> {
                    ArtifactReservation reservation =
                            invocation.getArgument(0);
                    return Mono.just(new ArtifactDeleteClaim(
                            reservation.coordinate().pathCoordinate(),
                            deleteToken,
                            NOW
                    ));
                }
        );
        when(artifacts.deleteRetained(any(), any()))
                .thenReturn(Mono.empty());
        when(lifecycle.completeDeleteClaim(any()))
                .thenReturn(Mono.just(true));

        assertThatThrownBy(() -> failingService.createBatch(
                command(item())
        ).block()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("metadata unavailable");

        verify(artifacts).deleteRetained(any(), any());
        verify(lifecycle).completeDeleteClaim(any());
    }

    private static CreateSemanticBatchCommand command(
            SemanticContentItem item
    ) {
        return new CreateSemanticBatchCommand(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(item)
                ),
                "b".repeat(64),
                versions(PushSemanticBatchSanitizer.VERSION),
                NOW.plusSeconds(3600)
        );
    }

    private static PushSemanticBatchVersions versions(String sanitizer) {
        return new PushSemanticBatchVersions(
                "push-content-v1",
                "prompt-v1",
                "1".repeat(64),
                "rubric-v1",
                "2".repeat(64),
                "claim-extract-v1",
                "3".repeat(64),
                "gpt-oss-20b-local-v1",
                "4".repeat(64),
                sanitizer,
                "content-only-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        SemanticTaskType.CLAIM_EXTRACT,
                        null
                )
        );
    }

    private static SemanticContentItem item() {
        return new SemanticContentItem(
                "item-1",
                "a".repeat(64),
                "Скидка",
                "Описание",
                List.of("HAS_DISCOUNT_CLAIM")
        );
    }

    private static ClaimExtractOutput output(
            String itemRef,
            String contentHash
    ) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        itemRef,
                        contentHash,
                        ItemResultStatus.NO_FINDINGS,
                        List.of(),
                        null
                ))
        );
    }

    private static final class InMemoryStore
            implements PushSemanticBatchMetadataPort,
            PushSemanticPrivateArtifactPort {

        private final Map<UUID, PersistedSemanticBatch> batches =
                new ConcurrentHashMap<>();
        private final Map<UUID, byte[]> artifacts =
                new ConcurrentHashMap<>();

        @Override
        public Mono<BatchMetadataWriteResult> putBatchIfAbsent(
                PersistedSemanticBatch batch
        ) {
            PersistedSemanticBatch previous = batches.putIfAbsent(
                    batch.semanticBatchId(),
                    batch
            );
            if (previous != null && !previous.equals(batch)) {
                return Mono.error(new IllegalStateException("mismatch"));
            }
            return Mono.just(new BatchMetadataWriteResult(
                    batch.semanticBatchId(),
                    batch.batchFingerprint(),
                    previous != null
            ));
        }

        @Override
        public Mono<PersistedSemanticBatch> findBatch(
                UUID projectId,
                UUID semanticBatchId
        ) {
            PersistedSemanticBatch batch = batches.get(semanticBatchId);
            return batch != null && batch.projectId().equals(projectId)
                    ? Mono.just(batch)
                    : Mono.empty();
        }

        @Override
        public Mono<StageMetadataWriteResult> putStageResultIfAbsent(
                PersistedSemanticStageResult result
        ) {
            return Mono.error(new UnsupportedOperationException());
        }

        @Override
        public Mono<PersistedSemanticStageResult> findStageResult(
                UUID projectId,
                UUID stageResultId
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<PersistedSemanticStageResult> findStageResultByAttempt(
                UUID projectId,
                UUID semanticBatchId,
                UUID semanticExecutionId,
                UUID stageAttemptId
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<StoredSemanticArtifact> store(
                SemanticArtifactCoordinate coordinate,
                byte[] plaintext
        ) {
            byte[] previous = artifacts.putIfAbsent(
                    coordinate.artifactId(),
                    plaintext.clone()
            );
            if (previous != null
                    && !MessageDigest.isEqual(previous, plaintext)) {
                return Mono.error(new IllegalStateException("mismatch"));
            }
            return Mono.just(new StoredSemanticArtifact(
                    locator(coordinate),
                    sha256(plaintext),
                    plaintext.length
            ));
        }

        @Override
        public Mono<byte[]> read(
                SemanticArtifactCoordinate coordinate,
                StoredSemanticArtifact stored
        ) {
            byte[] value = artifacts.get(coordinate.artifactId());
            return value == null ? Mono.empty() : Mono.just(value.clone());
        }

        @Override
        public Mono<Void> delete(
                SemanticArtifactCoordinate coordinate,
                StoredSemanticArtifact stored
        ) {
            artifacts.remove(coordinate.artifactId());
            return Mono.empty();
        }

        @Override
        public Mono<Void> deleteRetained(
                SemanticArtifactPathCoordinate coordinate,
                SemanticArtifactCleanupConfirmation confirmation
        ) {
            return Mono.error(new UnsupportedOperationException(
                    "Semantic artifact retention cleanup is unavailable in this fixture"
            ));
        }

        @Override
        public Mono<List<SemanticArtifactOrphanCandidate>> findOrphanCandidates(
                SemanticArtifactOrphanCutoff cutoff
        ) {
            return Mono.error(new UnsupportedOperationException(
                    "Semantic artifact orphan discovery is unavailable in this fixture"
            ));
        }

        private static String locator(
                SemanticArtifactCoordinate coordinate
        ) {
            String kind = coordinate.kind()
                    == SemanticArtifactKind.BATCH_INPUT
                    ? "batches"
                    : "results";
            return "pushquality://projects/" + coordinate.projectId()
                    + "/runs/" + coordinate.runId()
                    + "/semantic/" + kind
                    + "/" + coordinate.artifactId();
        }

        private static String sha256(byte[] value) {
            try {
                return HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256")
                                .digest(value)
                );
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}
