package com.svedentsov.qa.pushquality.application.run;

import com.svedentsov.qa.pushquality.application.*;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.UploadDraftStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.UploadPreflightStatus;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRunAuditPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushUploadNormalizerPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushExecutionIdentityPort;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.*;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

@Service
public final class PushEvaluationRescoreService {

    private final PushProjectScopeAuthorizer authorizer;
    private final PushArtifactStorePort artifactStore;
    private final PushRunRepositoryPort repository;
    private final PushQualityTelemetryPort telemetry;
    private final Clock clock;
    private final ObjectMapper canonicalMapper;
    private final PushProfileRuntimeSnapshotResolver profileRuntime;
    private final PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles;

    @Autowired
    public PushEvaluationRescoreService(
        PushProjectScopeAuthorizer authorizer,
        PushArtifactStorePort artifactStore,
        PushRunRepositoryPort repository,
        PushQualityTelemetryPort telemetry,
        Clock clock,
        ObjectMapper objectMapper,
        PushProfileRuntimeSnapshotResolver profileRuntime,
        PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles
    ) {
        this.authorizer = authorizer;
        this.artifactStore = artifactStore;
        this.repository = repository;
        this.telemetry = telemetry;
        this.clock = clock;
        this.canonicalMapper = objectMapper.copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.profileRuntime = Objects.requireNonNull(profileRuntime, "profileRuntime");
        this.evaluatorRuntimeProfiles = Objects.requireNonNull(evaluatorRuntimeProfiles, "evaluatorRuntimeProfiles");
    }

    public Mono<Run> rescore(
        UUID parentRunId,
        UUID targetProfileId,
        int targetProfileVersion,
        String idempotencyKey
    ) {
        Objects.requireNonNull(targetProfileId, "targetProfileId");
        if (targetProfileVersion < 1) {
            return Mono.error(new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "EVALUATION_PROFILE_VERSION_INVALID"
            ));
        }
        requireHeader(idempotencyKey, "Idempotency-Key");
        String idempotencyKeyHash = hash(
            idempotencyKey.trim().getBytes(StandardCharsets.UTF_8)
        );
        return repository.findById(parentRunId)
            .switchIfEmpty(Mono.error(
                new NotFoundException("Evaluation run not found")
            ))
            .flatMap(run -> authorizer.requireProjectAccess(
                    run.projectId()
                )
                .map(identity -> new AuthorizedRun(
                    run,
                    identity.userId()
                )))
            .flatMap(authorized -> {
                Run parent = authorized.run();
                UUID runId = UUID.randomUUID();
                UUID approvalId = UUID.randomUUID();
                UUID correlationId = UUID.randomUUID();
                Mono<Run> command = repository.findRescoreByIdempotency(
                        parent.projectId(),
                        authorized.actorId(),
                        parent.id(),
                        targetProfileId,
                        targetProfileVersion,
                        idempotencyKeyHash
                    )
                    .switchIfEmpty(Mono.defer(() -> {
                        validateRescoreParent(parent);
                        Instant capturedAt = clock.instant();
                        return evaluatorRuntimeProfiles.published(
                                parent.projectId(),
                                targetProfileId,
                                targetProfileVersion
                            )
                            .switchIfEmpty(Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "EVALUATION_PROFILE_NOT_PUBLISHED"
                            )))
                            .flatMap(publication ->
                                profileRuntime.resolveConfigurable(
                                    parent.projectId(),
                                    publication,
                                    PushProfileSemanticVersionPins.baseline(),
                                    capturedAt
                                )
                            )
                            .flatMap(runtime -> repository.findInputSnapshot(
                                        parent.id()
                                    )
                                    .switchIfEmpty(Mono.error(
                                        new PushQualityFailure(
                                            FailureKind.CONFLICT,
                                            "RESCORE_SNAPSHOT_UNAVAILABLE"
                                        )
                                    ))
                                    .flatMap(sourceSnapshot -> {
                                        Map<String, Object> inputSnapshot =
                                            rescoreInputSnapshot(
                                                parent,
                                                runId,
                                                targetProfileId,
                                                targetProfileVersion,
                                                runtime,
                                                sourceSnapshot
                                            );
                                        String inputHash = hash(
                                            canonicalBytes(inputSnapshot)
                                        );
                                        String configHash = hash(
                                            canonicalBytes(
                                                configurationSnapshot(inputSnapshot)
                                            )
                                        );
                                        return artifactStore.cloneSource(
                                                parent.projectId(),
                                                parent.id(),
                                                runId
                                            )
                                            .flatMap(stored -> {
                                                if (!parent.sourceSha256().equals(
                                                    stored.plaintextSha256()
                                                )) {
                                                    return cleanupClonedSourceAndFail(
                                                        parent.projectId(),
                                                        runId,
                                                        new IllegalStateException(
                                                            "Cloned Push Quality source hash changed"
                                                        )
                                                    );
                                                }
                                                RescoreCommit commit =
                                                    new RescoreCommit(
                                                        runId,
                                                        parent.id(),
                                                        parent.projectId(),
                                                        authorized.actorId(),
                                                        stored.locator(),
                                                        stored.plaintextSha256(),
                                                        approvalId,
                                                        idempotencyKeyHash,
                                                        capturedAt,
                                                        targetProfileId,
                                                        targetProfileVersion,
                                                        inputSnapshot,
                                                        inputHash,
                                                        configHash
                                                    );
                                                return repository.rescore(commit)
                                                    .flatMap(persisted ->
                                                        persisted.id().equals(runId)
                                                            ? Mono.just(persisted)
                                                            : cleanupClonedSourceBestEffort(
                                                            parent.projectId(),
                                                            runId
                                                        ).thenReturn(persisted))
                                                    .onErrorResume(error ->
                                                        reconcileRescoreInsertFailure(
                                                            commit,
                                                            error
                                                        ));
                                            });
                                    })
                            );
                    }));
                return telemetry.observe(
                    Operation.LIFECYCLE_COMMAND,
                    DiagnosticContext.run(
                        correlationId,
                        runId,
                        parent.projectId(),
                        targetProfileVersion,
                        Stage.START
                    ),
                    command
                );
            });
    }

    private Map<String, Object> rescoreInputSnapshot(
        Run parent,
        UUID runId,
        UUID profileId,
        int profileVersion,
        ProfileRuntimeSnapshot runtime,
        Map<String, Object> sourceSnapshot
    ) {
        Objects.requireNonNull(runtime, "profileRuntime");
        Objects.requireNonNull(sourceSnapshot, "sourceSnapshot");
        if (!Objects.equals(
            parent.projectId().toString(),
            sourceSnapshot.get("projectId")
        )
            || !Objects.equals(
            parent.sourceSha256(),
            sourceSnapshot.get("sourceSha256")
        )
            || sourceSnapshot.get("inputSchema") == null) {
            throw new PushQualityFailure(
                FailureKind.CONFLICT,
                "RESCORE_SNAPSHOT_UNAVAILABLE"
            );
        }
        Map<String, Object> snapshot = new LinkedHashMap<>(sourceSnapshot);
        snapshot.put("runId", runId.toString());
        snapshot.put("evaluationProfileId", profileId.toString());
        snapshot.put("evaluationProfileVersion", profileVersion);
        snapshot.put(
            "evaluationProfileFingerprint",
            runtime.profileConfigFingerprint()
        );
        snapshot.put("profileRuntime", runtime);
        snapshot.put(
            "profileRuntimeCommand",
            PushEvaluationSnapshotSupport.stableProfileRuntime(runtime)
        );
        snapshot.put(
            "semanticVersions",
            semanticVersions(PushProfileSemanticVersionPins.rebase(
                PushProfileSemanticVersionPins.baseline(),
                runtime
            ))
        );
        return Map.copyOf(snapshot);
    }

    private static void validateRescoreParent(Run parent) {
        if (parent.startedAt() == null
            || !List.of(
            RunStatus.COMPLETED,
            RunStatus.FAILED,
            RunStatus.CANCELLED
        ).contains(parent.status())) {
            throw new PushQualityFailure(
                FailureKind.CONFLICT,
                "RESCORE_SOURCE_NOT_TERMINAL"
            );
        }
        if (parent.sourceArtifactUri() == null
            || parent.sourceArtifactUri().isBlank()) {
            throw new PushQualityFailure(
                FailureKind.GONE,
                "SOURCE_UNAVAILABLE"
            );
        }
    }

    private Mono<Run> reconcileRescoreInsertFailure(
        RescoreCommit attempted,
        Throwable originalFailure
    ) {
        return repository.findById(attempted.runId())
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty())
            .flatMap(existing -> {
                if (existing.isPresent()
                    && exactRescore(
                    existing.get(),
                    attempted
                )) {
                    return Mono.just(existing.get());
                }
                return cleanupClonedSourceAndFail(
                    attempted.projectId(),
                    attempted.runId(),
                    originalFailure
                );
            })
            // An inconclusive reconciliation preserves the PostgreSQL clone.
            // Retention can safely reap an orphan; eager deletion could
            // corrupt a committed rescore whose acknowledgement was lost.
            .onErrorResume(reconciliationFailure -> {
                if (reconciliationFailure != originalFailure) {
                    originalFailure.addSuppressed(
                        reconciliationFailure
                    );
                }
                return Mono.error(originalFailure);
            });
    }

    private static boolean exactRescore(
        Run persisted,
        RescoreCommit attempted
    ) {
        return persisted.id().equals(attempted.runId())
            && persisted.projectId().equals(attempted.projectId())
            && persisted.ownerId().equals(attempted.ownerId())
            && Objects.equals(
            persisted.parentRunId(),
            attempted.parentRunId()
        )
            && persisted.runType() == RunType.FULL_RESCORE
            && Objects.equals(
            persisted.profileId(),
            attempted.profileId()
        )
            && persisted.profileVersion() == attempted.profileVersion()
            && Objects.equals(
            persisted.configFingerprint(),
            attempted.configFingerprint()
        )
            && Objects.equals(
            persisted.sourceArtifactUri(),
            attempted.sourceArtifactUri()
        )
            && persisted.sourceSha256().equals(
            attempted.sourceSha256()
        )
            && Objects.equals(
            persisted.idempotencyKeyHash(),
            attempted.idempotencyKeyHash()
        );
    }

    private Mono<Void> cleanupClonedSourceBestEffort(
        UUID projectId,
        UUID runId
    ) {
        return artifactStore.deleteSource(projectId, runId)
            .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Run> cleanupClonedSourceAndFail(
        UUID projectId,
        UUID runId,
        Throwable originalFailure
    ) {
        return artifactStore.deleteSource(projectId, runId)
            .onErrorResume(cleanupFailure -> {
                if (cleanupFailure != originalFailure) {
                    originalFailure.addSuppressed(cleanupFailure);
                }
                return Mono.empty();
            })
            .then(Mono.error(originalFailure));
    }

    private static Map<String, Object> configurationSnapshot(
        Map<String, Object> inputSnapshot
    ) {
        Map<String, Object> configuration = new LinkedHashMap<>();
        configuration.put(
            "schemaVersion",
            "push-evaluation-configuration-v2"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "inputSchema"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "evaluationProfileId"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "evaluationProfileVersion"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "evaluationProfileFingerprint"
        );
        configuration.put(
            "profileRuntime",
            inputSnapshot.containsKey("profileRuntimeCommand")
                ? inputSnapshot.get("profileRuntimeCommand")
                : Objects.requireNonNull(
                inputSnapshot.get("profileRuntime"),
                "Missing configuration value: profileRuntime"
            )
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "semanticVersions"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "campaignContext"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSnapshotId"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSnapshotVersion"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSnapshotHash"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSchemaVersion"
        );
        return Map.copyOf(configuration);
    }

    private static void copyRequiredConfigurationValue(
        Map<String, Object> source,
        Map<String, Object> target,
        String key
    ) {
        target.put(
            key,
            Objects.requireNonNull(
                source.get(key),
                "Missing configuration value: " + key
            )
        );
    }

    private static void copyOptionalConfigurationValue(
        Map<String, Object> source,
        Map<String, Object> target,
        String key
    ) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private static Map<String, Object> semanticVersions(
        SemanticVersionSnapshot pins
    ) {
        SemanticVersionSnapshot required = Objects.requireNonNull(
            pins,
            "semanticPins"
        );
        Map<String, Object> versions = new LinkedHashMap<>();
        versions.put("promptVersion", required.promptVersion());
        versions.put("rubricVersion", required.rubricVersion());
        versions.put(
            "modelCapabilityProfileVersion",
            required.modelCapabilityProfileVersion()
        );
        versions.put("modelFingerprint", required.modelFingerprint());
        return java.util.Collections.unmodifiableMap(versions);
    }

    private byte[] canonicalBytes(Object value) {
        try {
            return canonicalMapper.writeValueAsBytes(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not canonicalize Push Quality input", exception);
        }
    }

    private static String hash(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void requireHeader(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                name + " header is required"
            );
        }
    }

private record AuthorizedRun(Run run, String actorId) {
    }
}
