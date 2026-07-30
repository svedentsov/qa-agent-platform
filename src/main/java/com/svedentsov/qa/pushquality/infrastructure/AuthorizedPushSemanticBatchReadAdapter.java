package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PrivateSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchReadPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPrivatePayloadCodec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Arrays;
import java.util.Objects;

/**
 * Reads a private input only for an opaque capability that still matches its
 * durable, project-scoped metadata.
 */
@Component
public final class AuthorizedPushSemanticBatchReadAdapter
        implements PushSemanticBatchReadPort {

    private final PushSemanticBatchMetadataPort metadata;
    private final PushSemanticPrivateArtifactPort artifacts;
    private final PushSemanticPrivatePayloadCodec codec;
    private final Clock clock;

    @Autowired
    public AuthorizedPushSemanticBatchReadAdapter(
            PushSemanticBatchMetadataPort metadata,
            PushSemanticPrivateArtifactPort artifacts,
            PushSemanticPrivatePayloadCodec codec
    ) {
        this(metadata, artifacts, codec, Clock.systemUTC());
    }

    AuthorizedPushSemanticBatchReadAdapter(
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
    public Mono<PrivateSemanticBatch> read(
            PushSemanticBatchAccess access
    ) {
        Objects.requireNonNull(access, "access");
        return metadata.findBatch(
                        access.projectId(),
                        access.semanticBatchId()
                )
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "semantic batch is unavailable"
                )))
                .flatMap(batch -> {
                    PushSemanticAccessBinding.requireExact(
                            access,
                            batch,
                            clock.instant()
                    );
                    return artifacts.read(
                            PushSemanticBatchService.inputCoordinate(access),
                            batch.artifact()
                    );
                })
                .map(bytes -> {
                    try {
                        return PrivateSemanticBatch.materialize(
                                access,
                                codec.decodeInput(access.taskType(), bytes)
                        );
                    } finally {
                        Arrays.fill(bytes, (byte) 0);
                    }
                });
    }

}
