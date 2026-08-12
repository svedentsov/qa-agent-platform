package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort.PersistedSemanticStageResult;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.SemanticArtifactKind;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.security.MessageDigest;
import java.time.Clock;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Reads a private typed stage result only after revalidating every durable
 * capability, execution, schema, artifact and fingerprint binding.
 */
@Component
public final class AuthorizedPushSemanticStageResultReadAdapter
    implements PushSemanticStageResultReadPort,
    PushSemanticStageResultReplayPort {

    private static final String HASH_PATTERN = "[0-9a-f]{64}";

    private final PushSemanticBatchMetadataPort metadata;
    private final PushSemanticPrivateArtifactPort artifacts;
    private final PushSemanticPrivatePayloadCodec codec;
    private final Clock clock;

    @Autowired
    public AuthorizedPushSemanticStageResultReadAdapter(
        PushSemanticBatchMetadataPort metadata,
        PushSemanticPrivateArtifactPort artifacts,
        PushSemanticPrivatePayloadCodec codec
    ) {
        this(metadata, artifacts, codec, Clock.systemUTC());
    }

    AuthorizedPushSemanticStageResultReadAdapter(
        PushSemanticBatchMetadataPort metadata,
        PushSemanticPrivateArtifactPort artifacts,
        PushSemanticPrivatePayloadCodec codec,
        Clock clock
    ) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<PushSemanticTaskOutput> read(
        PushSemanticBatchAccess access,
        UUID stageResultId,
        UUID semanticExecutionId,
        UUID stageAttemptId,
        String outputFingerprint
    ) {
        PushSemanticBatchAccess requiredAccess =
            Objects.requireNonNull(access, "access");
        UUID requiredResultId = Objects.requireNonNull(
            stageResultId,
            "stageResultId"
        );
        UUID requiredExecutionId = Objects.requireNonNull(
            semanticExecutionId,
            "semanticExecutionId"
        );
        UUID requiredAttemptId = Objects.requireNonNull(
            stageAttemptId,
            "stageAttemptId"
        );
        String requiredFingerprint = requireHash(outputFingerprint);
        return metadata.findBatch(
                requiredAccess.projectId(),
                requiredAccess.semanticBatchId()
            )
            .switchIfEmpty(unavailable())
            .flatMap(batch -> {
                PushSemanticAccessBinding.requireExact(
                    requiredAccess,
                    batch,
                    clock.instant()
                );
                return metadata.findStageResult(
                    requiredAccess.projectId(),
                    requiredResultId
                );
            })
            .switchIfEmpty(unavailable())
            .flatMap(result -> readExact(
                requiredAccess,
                requiredResultId,
                requiredExecutionId,
                requiredAttemptId,
                requiredFingerprint,
                result
            ));
    }

    @Override
    public Mono<ReplayReference> find(
        PushSemanticBatchAccess access,
        UUID semanticExecutionId,
        UUID stageAttemptId
    ) {
        PushSemanticBatchAccess requiredAccess =
            Objects.requireNonNull(access, "access");
        UUID requiredExecutionId = Objects.requireNonNull(
            semanticExecutionId,
            "semanticExecutionId"
        );
        UUID requiredAttemptId = Objects.requireNonNull(
            stageAttemptId,
            "stageAttemptId"
        );
        return metadata.findBatch(
                requiredAccess.projectId(),
                requiredAccess.semanticBatchId()
            )
            .switchIfEmpty(unavailable())
            .flatMap(batch -> {
                PushSemanticAccessBinding.requireExact(
                    requiredAccess,
                    batch,
                    clock.instant()
                );
                return metadata.findStageResultByAttempt(
                    requiredAccess.projectId(),
                    requiredAccess.semanticBatchId(),
                    requiredExecutionId,
                    requiredAttemptId
                );
            })
            .flatMap(result -> replayReference(
                requiredAccess,
                requiredExecutionId,
                requiredAttemptId,
                result
            ));
    }

    private static Mono<ReplayReference> replayReference(
        PushSemanticBatchAccess access,
        UUID semanticExecutionId,
        UUID stageAttemptId,
        PersistedSemanticStageResult result
    ) {
        if (!result.projectId().equals(access.projectId())
            || !result.runId().equals(access.runId())
            || !result.semanticBatchId().equals(
            access.semanticBatchId()
        )
            || !result.semanticExecutionId().equals(
            semanticExecutionId
        )
            || !result.stageAttemptId().equals(stageAttemptId)
            || result.taskType() != access.taskType()
            || !result.configFingerprint().equals(
            access.configFingerprint()
        )
            || !result.outputSchemaVersion().equals(
            access.versions().outputSchemaVersion()
        )
            || result.resultCount()
            != access.expectedReferences().size()) {
            return Mono.error(mismatch());
        }
        return Mono.just(new ReplayReference(
            result.stageResultId(),
            result.outputFingerprint(),
            result.resultCount()
        ));
    }

    private Mono<PushSemanticTaskOutput> readExact(
        PushSemanticBatchAccess access,
        UUID stageResultId,
        UUID semanticExecutionId,
        UUID stageAttemptId,
        String outputFingerprint,
        PersistedSemanticStageResult result
    ) {
        requireExactResult(
            access,
            stageResultId,
            semanticExecutionId,
            stageAttemptId,
            outputFingerprint,
            result
        );
        SemanticArtifactCoordinate coordinate =
            new SemanticArtifactCoordinate(
                access.projectId(),
                access.runId(),
                access.semanticBatchId(),
                access.taskType(),
                SemanticArtifactKind.STAGE_RESULT,
                result.artifactId(),
                result.stageAttemptId(),
                access.retentionDeadline()
            );
        return artifacts.read(coordinate, result.artifact())
            .switchIfEmpty(unavailable())
            .map(payload -> decodeExact(
                access,
                outputFingerprint,
                result,
                payload
            ));
    }

    private PushSemanticTaskOutput decodeExact(
        PushSemanticBatchAccess access,
        String outputFingerprint,
        PersistedSemanticStageResult result,
        byte[] payload
    ) {
        try {
            if (payload.length != result.artifact().plaintextBytes()
                || !sha256(payload).equals(
                result.artifact().plaintextSha256()
            )) {
                throw mismatch();
            }
            PushSemanticTaskOutput output = codec.decodeOutput(
                access.taskType(),
                payload
            );
            if (output.taskType() != access.taskType()
                || !output.schemaVersion().equals(
                access.versions().outputSchemaVersion()
            )
                || !PushSemanticOutputFingerprint.digest(output)
                .equals(outputFingerprint)) {
                throw mismatch();
            }
            return output;
        } finally {
            Arrays.fill(payload, (byte) 0);
        }
    }

    private static void requireExactResult(
        PushSemanticBatchAccess access,
        UUID stageResultId,
        UUID semanticExecutionId,
        UUID stageAttemptId,
        String outputFingerprint,
        PersistedSemanticStageResult result
    ) {
        if (!result.projectId().equals(access.projectId())
            || !result.runId().equals(access.runId())
            || !result.semanticBatchId().equals(
            access.semanticBatchId()
        )
            || !result.stageResultId().equals(stageResultId)
            || !result.semanticExecutionId().equals(
            semanticExecutionId
        )
            || !result.stageAttemptId().equals(stageAttemptId)
            || result.taskType() != access.taskType()
            || !result.configFingerprint().equals(
            access.configFingerprint()
        )
            || !result.outputSchemaVersion().equals(
            access.versions().outputSchemaVersion()
        )
            || !result.outputFingerprint().equals(
            outputFingerprint
        )) {
            throw mismatch();
        }
    }

    private static String requireHash(String value) {
        if (value == null || !value.matches(HASH_PATTERN)) {
            throw new IllegalArgumentException(
                "semantic output fingerprint is invalid"
            );
        }
        return value;
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "SHA-256 is unavailable",
                exception
            );
        }
    }

    private static IllegalArgumentException mismatch() {
        return new IllegalArgumentException(
            "semantic stage result binding mismatch"
        );
    }

    private static <T> Mono<T> unavailable() {
        return Mono.error(new IllegalArgumentException(
            "semantic stage result is unavailable"
        ));
    }
}
