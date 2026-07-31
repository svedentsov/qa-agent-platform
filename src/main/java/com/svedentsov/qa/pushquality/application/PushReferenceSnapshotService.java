package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.PublishReferenceSnapshotCommand;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshotPayload;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshotSummary;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Project authorization and canonical publication for reference snapshots.
 */
@Service
public final class PushReferenceSnapshotService {

    private final PushProjectScopeAuthorizer authorizer;
    private final PushReferenceSnapshotPort snapshots;
    private final ObjectMapper canonicalMapper;
    private final Clock clock;

    public PushReferenceSnapshotService(
            PushProjectScopeAuthorizer authorizer,
            PushReferenceSnapshotPort snapshots,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.authorizer = authorizer;
        this.snapshots = snapshots;
        this.canonicalMapper = objectMapper.copy()
                .configure(
                        MapperFeature.SORT_PROPERTIES_ALPHABETICALLY,
                        true
                )
                .configure(
                        SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,
                        true
                );
        this.clock = clock;
    }

    public Mono<ReferenceSnapshot> publish(
            UUID projectId,
            String name,
            Instant effectiveFrom,
            Instant effectiveTo,
            ReferenceSnapshotPayload payload
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(payload, "payload");
        return authorizer.requireProjectAccess(projectId)
                .flatMap(identity -> {
                    Instant createdAt = clock.instant();
                    String actorId = firstNonBlank(
                            identity.userId(),
                            identity.username()
                    );
                    String fingerprint = fingerprint(
                            name,
                            effectiveFrom,
                            effectiveTo,
                            payload
                    );
                    return snapshots.publish(
                            new PublishReferenceSnapshotCommand(
                                    UUID.randomUUID(),
                                    projectId,
                                    name,
                                    actorId,
                                    effectiveFrom,
                                    effectiveTo,
                                    payload,
                                    fingerprint,
                                    createdAt
                            )
                    );
                });
    }

    public Flux<ReferenceSnapshotSummary> list(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return authorizer.requireProjectAccess(projectId)
                .thenMany(snapshots.list(projectId));
    }

    public Mono<ReferenceSnapshot> get(
            UUID projectId,
            UUID snapshotId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(snapshotId, "snapshotId");
        return authorizer.requireProjectAccess(projectId)
                .then(snapshots.find(projectId, snapshotId))
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Push reference snapshot not found"
                )));
    }

    public Mono<ReferenceSnapshot> requireEffective(
            UUID projectId,
            UUID snapshotId,
            Instant at
    ) {
        if (snapshotId == null) {
            return Mono.empty();
        }
        return snapshots.find(projectId, snapshotId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Push reference snapshot not found"
                )))
                .flatMap(snapshot -> snapshot.effectiveAt(at)
                        ? Mono.just(snapshot)
                        : Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "REFERENCE_SNAPSHOT_NOT_EFFECTIVE"
                        )));
    }

    private String fingerprint(
            String name,
            Instant effectiveFrom,
            Instant effectiveTo,
            ReferenceSnapshotPayload payload
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("name", name);
        value.put("effectiveFrom", effectiveFrom);
        value.put("effectiveTo", effectiveTo);
        value.put("payload", payload);
        try {
            byte[] canonical = canonicalMapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(canonical)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint Push reference snapshot",
                    error
            );
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        if (second != null && !second.isBlank()) {
            return second.trim();
        }
        return "unknown";
    }
}
