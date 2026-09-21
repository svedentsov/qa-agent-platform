package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PrivateSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .BatchMetadataWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticStageResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .SemanticBatchStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .StageMetadataWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchSanitizer;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProgressProjectionPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService
        .CreateSemanticBatchCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchVersions;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.application.PushSemanticResolvedInferenceManifest;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPrivatePayloadCodec;
import com.svedentsov.qa.pushquality.application
        .ValidatedSemanticStageResultWrite;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticPrivateAdaptersTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private final FakeStore store = new FakeStore();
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
                    new PushSemanticBatchSanitizer()
            );
    private PushSemanticBatchAccess access;

    @BeforeEach
    void createPrivateBatch() {
        access = service.createBatch(new CreateSemanticBatchCommand(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(new SemanticContentItem(
                                "item-1",
                                "a".repeat(64),
                                "Discount",
                                "Short description",
                                List.of("HAS_DISCOUNT_CLAIM")
                        ))
                ),
                "b".repeat(64),
                versions(),
                Instant.now().plusSeconds(3600)
        )).block();
    }

    @Test
    void readsOnlyThroughAnExactLiveCapability() {
        AuthorizedPushSemanticBatchReadAdapter adapter =
                new AuthorizedPushSemanticBatchReadAdapter(
                        store,
                        store,
                        codec
                );

        PrivateSemanticBatch batch = adapter.read(access).block();

        assertThat(batch.access()).isSameAs(access);
        assertThat(batch.taskInput().taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);
        int readsBeforeMismatch = store.reads;
        store.expire(access.semanticBatchId());

        assertThatThrownBy(() -> adapter.read(access).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binding mismatch");
        assertThat(store.reads).isEqualTo(readsBeforeMismatch);
    }

    @Test
    void persistsOnlyTypedEncryptedStageResultsAndReplaysExactlyOnce() {
        PushEvaluatorProgressProjectionPort progress =
                org.mockito.Mockito.mock(PushEvaluatorProgressProjectionPort.class);
        PrivatePushSemanticStageResultAdapter adapter =
                new PrivatePushSemanticStageResultAdapter(
                        store,
                        store,
                        lifecycle,
                        codec,
                        progress,
                        lineage(),
                        java.time.Clock.systemUTC()
                );
        ValidatedSemanticStageResultWrite write =
                service.validateStageResult(
                        access,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        output()
                );

        var first = adapter.putIfAbsent(write).block();
        var replay = adapter.putIfAbsent(write).block();
        PersistedSemanticStageResult metadata =
                store.results.get(first.stageResultId());
        byte[] encryptedBoundaryPayload =
                store.artifacts.get(metadata.artifactId());

        assertThat(first.replay()).isFalse();
        assertThat(replay.replay()).isTrue();
        assertThat(codec.decodeOutput(
                SemanticTaskType.CLAIM_EXTRACT,
                encryptedBoundaryPayload
        )).isEqualTo(output());
        AuthorizedPushSemanticStageResultReadAdapter reader =
                new AuthorizedPushSemanticStageResultReadAdapter(
                        store,
                        store,
                        codec
                );
        assertThat(reader.read(
                access,
                first.stageResultId(),
                write.semanticExecutionId(),
                write.stageAttemptId(),
                first.outputFingerprint()
        ).block()).isEqualTo(output());
        assertThat(reader.find(
                access,
                write.semanticExecutionId(),
                write.stageAttemptId()
        ).block()).satisfies(reference -> {
            assertThat(reference.stageResultId())
                    .isEqualTo(first.stageResultId());
            assertThat(reference.outputFingerprint())
                    .isEqualTo(first.outputFingerprint());
            assertThat(reference.resultCount()).isEqualTo(1);
        });
        int readsBeforeFingerprintMismatch = store.reads;
        assertThatThrownBy(() -> reader.read(
                access,
                first.stageResultId(),
                write.semanticExecutionId(),
                write.stageAttemptId(),
                "f".repeat(64)
        ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binding mismatch");
        assertThat(store.reads).isEqualTo(
                readsBeforeFingerprintMismatch
        );
        int artifactsBeforeExpiry = store.artifacts.size();
        store.expire(access.semanticBatchId());
        ValidatedSemanticStageResultWrite rejected =
                service.validateStageResult(
                        access,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        output()
                );
        assertThatThrownBy(() -> adapter.putIfAbsent(rejected).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binding mismatch");
        assertThat(store.artifacts).hasSize(artifactsBeforeExpiry);
    }

    private static ClaimExtractOutput output() {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        "item-1",
                        "a".repeat(64),
                        ItemResultStatus.NO_FINDINGS,
                        List.of(),
                        null
                ))
        );
    }

    private static PushEvaluatorAttemptLineagePort lineage() {
        return new PushEvaluatorAttemptLineagePort() {
            @Override
            public Mono<Void> reserve(Reservation reservation) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> record(ValidatedSemanticStageResultWrite write) {
                return Mono.empty();
            }

            @Override
            public Mono<StageMetadataWriteResult> publishWithMembership(
                    ValidatedSemanticStageResultWrite write,
                    Mono<StageMetadataWriteResult> publication
            ) {
                return publication.flatMap(result -> record(write)
                        .thenReturn(result));
            }
        };
    }

    private static PushSemanticBatchVersions versions() {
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
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        SemanticTaskType.CLAIM_EXTRACT,
                        null
                )
        );
    }

    private static final class FakeStore
            implements PushSemanticBatchMetadataPort,
            PushSemanticPrivateArtifactPort {

        private final Map<UUID, PersistedSemanticBatch> batches =
                new ConcurrentHashMap<>();
        private final Map<UUID, PersistedSemanticStageResult> results =
                new ConcurrentHashMap<>();
        private final Map<UUID, byte[]> artifacts =
                new ConcurrentHashMap<>();
        private int reads;

        @Override
        public Mono<Void> deleteRetained(
                SemanticArtifactPathCoordinate coordinate,
                SemanticArtifactCleanupConfirmation confirmation
        ) {
            return Mono.error(new UnsupportedOperationException(
                    "Retained semantic artifact cleanup is unavailable in this fixture"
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
            PersistedSemanticStageResult previous = results.putIfAbsent(
                    result.stageResultId(),
                    result
            );
            if (previous != null && !previous.equals(result)) {
                return Mono.error(new IllegalStateException("mismatch"));
            }
            return Mono.just(new StageMetadataWriteResult(
                    result.stageResultId(),
                    result.outputFingerprint(),
                    previous != null
            ));
        }

        @Override
        public Mono<PersistedSemanticStageResult> findStageResult(
                UUID projectId,
                UUID stageResultId
        ) {
            PersistedSemanticStageResult result = results.get(stageResultId);
            return result != null && result.projectId().equals(projectId)
                    ? Mono.just(result)
                    : Mono.empty();
        }

        @Override
        public Mono<PersistedSemanticStageResult> findStageResultByAttempt(
                UUID projectId,
                UUID semanticBatchId,
                UUID semanticExecutionId,
                UUID stageAttemptId
        ) {
            return reactor.core.publisher.Flux.fromIterable(results.values())
                    .filter(result -> result.projectId().equals(projectId)
                            && result.semanticBatchId().equals(
                            semanticBatchId
                    )
                            && result.semanticExecutionId().equals(
                            semanticExecutionId
                    )
                            && result.stageAttemptId().equals(stageAttemptId))
                    .next();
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
            reads++;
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

        private void expire(UUID semanticBatchId) {
            PersistedSemanticBatch batch = batches.get(semanticBatchId);
            batches.put(semanticBatchId, new PersistedSemanticBatch(
                    batch.projectId(),
                    batch.runId(),
                    batch.evaluationSubjectType(),
                    batch.evaluationSubjectId(),
                    batch.semanticBatchId(),
                    batch.artifactId(),
                    batch.taskType(),
                    batch.configFingerprint(),
                    batch.taskInputFingerprint(),
                    batch.batchFingerprint(),
                    batch.versions(),
                    batch.expectedReferences(),
                    batch.artifact(),
                    SemanticBatchStatus.EXPIRED,
                    batch.retentionDeadline(),
                    batch.createdAt()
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
