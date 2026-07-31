package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .AdmissionCommand;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CorrectionSource;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.Request;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .CorrectedRunScope;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationIdentity;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .MINIMUM_RETENTION_BUDGET;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationKind.CORRECTED_RUN_CREATE;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .identity;

/**
 * Authorized, idempotent admission facade for one-row corrected full-batch
 * evaluations.
 */
@Service
public final class PushCorrectedRunService {

    private static final int MAX_IDEMPOTENCY_KEY_CHARS = 200;
    private static final int MAX_REASON_CHARS = 1_000;

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushArtifactStorePort artifacts;
    private final PushCorrectedRunPort correctedRuns;
    private final PushCorrectedRunAuditPort audit;
    private final Clock clock;

    @Autowired
    public PushCorrectedRunService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs,
            PushArtifactStorePort artifacts,
            PushCorrectedRunPort correctedRuns,
            PushCorrectedRunAuditPort audit
    ) {
        this(
                authorizer,
                runs,
                artifacts,
                correctedRuns,
                audit,
                Clock.systemUTC()
        );
    }

    PushCorrectedRunService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs,
            PushArtifactStorePort artifacts,
            PushCorrectedRunPort correctedRuns,
            PushCorrectedRunAuditPort audit,
            Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.correctedRuns = Objects.requireNonNull(
                correctedRuns,
                "correctedRuns"
        );
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<CreatedRun> create(
            UUID parentRunId,
            UUID sourceRowId,
            String ifMatch,
            String idempotencyKey,
            Request request
    ) {
        if (parentRunId == null || sourceRowId == null) {
            return Mono.error(notFound());
        }
        long expectedDecisionVersion = decisionVersion(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        Request normalized = normalize(request);
        return runs.findById(parentRunId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(parent -> authorizer.requireProjectAccess(
                                parent.projectId()
                        )
                        .map(identity -> new AuthorizedRun(
                                parent,
                                actor(identity)
                        )))
                .flatMap(scope -> {
                    String reasonFingerprint = digest(
                            normalized.reason()
                    );
                    String requestFingerprint = framedDigest(
                            "PUSH_CORRECTED_RUN_V1",
                            scope.run().projectId().toString(),
                            parentRunId.toString(),
                            sourceRowId.toString(),
                            normalized.rowEvaluationId().toString(),
                            Long.toString(expectedDecisionVersion),
                            reasonFingerprint
                    );
                    OperationIdentity operation = identity(
                            CORRECTED_RUN_CREATE,
                            new CorrectedRunScope(
                                    scope.run().projectId(),
                                    parentRunId,
                                    sourceRowId,
                                    normalized.rowEvaluationId()
                            ),
                            idempotencyKey,
                            keyHash,
                            requestFingerprint
                    );
                    ReplayQuery replay = new ReplayQuery(
                            scope.run().projectId(),
                            scope.actorId(),
                            parentRunId,
                            sourceRowId,
                            normalized.rowEvaluationId(),
                            expectedDecisionVersion,
                            operation.idempotencyKeyHash(),
                            operation.requestFingerprint(),
                            operation.generation()
                    );
                    return correctedRuns.findReplay(replay)
                            .switchIfEmpty(Mono.defer(() -> admitNew(
                                    scope,
                                    replay,
                                    reasonFingerprint
                            )))
                            .flatMap(created -> audit(created, replay));
                })
                .onErrorMap(
                        NotFoundException.class,
                        ignored -> notFound()
                );
    }

    private Mono<CreatedRun> admitNew(
            AuthorizedRun scope,
            ReplayQuery replay,
            String reasonFingerprint
    ) {
        validateParentBeforeClone(scope.run());
        UUID childRunId = UUID.randomUUID();
        UUID correctionArtifactId = UUID.randomUUID();
        Instant requestedAt = clock.instant();
        return correctedRuns.findCorrectionSource(
                        scope.run().projectId(),
                        scope.run().id(),
                        replay.sourceRowId(),
                        replay.rowEvaluationId()
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.UNPROCESSABLE_ENTITY,
                        "EDITED_COMPLETED_REVISION_REQUIRED"
                )))
                .flatMap(source -> prepareArtifacts(
                        scope,
                        replay,
                        reasonFingerprint,
                        childRunId,
                        correctionArtifactId,
                        requestedAt,
                        source
                ))
                .flatMap(command -> correctedRuns.admit(command)
                        .flatMap(created ->
                                created.runId().equals(childRunId)
                                    ? Mono.just(created)
                                    : cleanupBestEffort(
                                            command.projectId(),
                                            childRunId,
                                            correctionArtifactId
                                    ).thenReturn(created))
                        .onErrorResume(error -> reconcile(
                                command,
                                error
                        )));
    }

    private Mono<AdmissionCommand> prepareArtifacts(
            AuthorizedRun scope,
            ReplayQuery replay,
            String reasonFingerprint,
            UUID childRunId,
            UUID correctionArtifactId,
            Instant requestedAt,
            CorrectionSource source
    ) {
        Mono<AdmissionCommand> preparation = Mono.defer(() -> {
            validateCorrectionSource(source, requestedAt);
            return artifacts.readContentRevision(
                            scope.run().projectId(),
                            scope.run().id(),
                            source.encryptedArtifactLocator()
                    )
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                            FailureKind.GONE,
                            "SOURCE_EXPIRED"
                    )))
                    .flatMap(content -> {
                        String contentHash =
                                PushContentFingerprints
                                        .normalizedContentHash(content);
                        if (!source.contentHash().equals(contentHash)) {
                            return Mono.error(new IllegalStateException(
                                    "Selected Push Quality content hash changed"
                            ));
                        }
                        return artifacts.cloneSource(
                                        scope.run().projectId(),
                                        scope.run().id(),
                                        childRunId
                                )
                                .flatMap(storedSource -> {
                                    if (!scope.run().sourceSha256().equals(
                                            storedSource.plaintextSha256()
                                    )) {
                                        return Mono.error(
                                                new IllegalStateException(
                                                        "Cloned Push Quality "
                                                                + "source hash "
                                                                + "changed"
                                                )
                                        );
                                    }
                                    return artifacts.storeNormalizedRow(
                                                    scope.run().projectId(),
                                                    childRunId,
                                                    correctionArtifactId,
                                                    content
                                            )
                                            .map(storedCorrection -> {
                                                String expectedLocator =
                                                        correctionArtifactLocator(
                                                                scope.run()
                                                                        .projectId(),
                                                                childRunId,
                                                                correctionArtifactId
                                                        );
                                                if (!expectedLocator.equals(
                                                        storedCorrection
                                                                .locator()
                                                )) {
                                                    throw new IllegalStateException(
                                                            "Child correction "
                                                                    + "artifact "
                                                                    + "locator "
                                                                    + "changed"
                                                    );
                                                }
                                                return new AdmissionCommand(
                                                        childRunId,
                                                        scope.run().id(),
                                                        scope.run().projectId(),
                                                        replay.sourceRowId(),
                                                        replay.rowEvaluationId(),
                                                        UUID.randomUUID(),
                                                        correctionArtifactId,
                                                        scope.actorId(),
                                                        storedSource.locator(),
                                                        storedSource
                                                                .plaintextSha256(),
                                                        storedCorrection
                                                                .locator(),
                                                        storedCorrection
                                                                .plaintextSha256(),
                                                        source.contentHash(),
                                                        source.retentionDeadline(),
                                                        replay
                                                                .expectedParentDecisionVersion(),
                                                        replay
                                                                .idempotencyKeyHash(),
                                                         replay
                                                                 .requestFingerprint(),
                                                         reasonFingerprint,
                                                         replay
                                                                 .operationGeneration(),
                                                         requestedAt
                                                );
                                            });
                                });
                    });
        });
        return preparation.onErrorResume(error -> cleanupAndFail(
                scope.run().projectId(),
                childRunId,
                correctionArtifactId,
                error
        ));
    }

    private Mono<CreatedRun> reconcile(
            AdmissionCommand attempted,
            Throwable originalFailure
    ) {
        return correctedRuns.findReplay(attempted.replayQuery())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isEmpty()) {
                        return cleanupAndFail(
                                attempted.projectId(),
                                attempted.childRunId(),
                                attempted.correctionArtifactId(),
                                originalFailure
                        );
                    }
                    CreatedRun replay = existing.get();
                    if (replay.runId().equals(attempted.childRunId())) {
                        return Mono.just(replay);
                    }
                    return cleanupBestEffort(
                            attempted.projectId(),
                            attempted.childRunId(),
                            attempted.correctionArtifactId()
                    ).thenReturn(replay);
                })
                // A failed reconciliation preserves the encrypted clone. A
                // committed admission must never lose its source because the
                // acknowledgement path was inconclusive.
                .onErrorResume(reconciliationFailure -> {
                    if (reconciliationFailure != originalFailure) {
                        originalFailure.addSuppressed(
                                reconciliationFailure
                        );
                    }
                    return Mono.error(originalFailure);
                });
    }

    private Mono<CreatedRun> audit(
            CreatedRun created,
            ReplayQuery replay
    ) {
        return audit.correctedRunAdmitted(
                        new PushCorrectedRunAuditPort.Event(
                                replay.projectId(),
                                created.runId(),
                                replay.parentRunId(),
                                replay.sourceRowId(),
                                replay.rowEvaluationId(),
                                replay.actorId(),
                                created.admittedAt()
                        )
                )
                .thenReturn(created);
    }

    private Mono<Void> cleanupBestEffort(
            UUID projectId,
            UUID runId,
            UUID correctionArtifactId
    ) {
        return cleanupArtifacts(projectId, runId, correctionArtifactId)
                .onErrorResume(ignored -> Mono.empty());
    }

    private <T> Mono<T> cleanupAndFail(
            UUID projectId,
            UUID runId,
            UUID correctionArtifactId,
            Throwable failure
    ) {
        return cleanupArtifacts(projectId, runId, correctionArtifactId)
                .onErrorResume(cleanupFailure -> {
                    if (cleanupFailure != failure) {
                        failure.addSuppressed(cleanupFailure);
                    }
                    return Mono.empty();
                })
                .then(Mono.error(failure));
    }

    private Mono<Void> cleanupArtifacts(
            UUID projectId,
            UUID runId,
            UUID correctionArtifactId
    ) {
        return Mono.whenDelayError(
                Mono.defer(() -> artifacts.deleteSource(projectId, runId)),
                Mono.defer(() -> artifacts.deleteNormalizedRows(
                        projectId,
                        runId,
                        List.of(correctionArtifactId)
                ))
        ).then();
    }

    private static void validateCorrectionSource(
            CorrectionSource source,
            Instant requestedAt
    ) {
        if (!source.available()) {
            throw new PushQualityFailure(
                    FailureKind.GONE,
                    "SOURCE_EXPIRED"
            );
        }
        Instant minimumDeadline = requestedAt.plus(
                MINIMUM_RETENTION_BUDGET
        );
        if (source.retentionDeadline().isBefore(minimumDeadline)) {
            throw new PushQualityFailure(
                    FailureKind.GONE,
                    "SOURCE_RETENTION_WINDOW_TOO_SHORT"
            );
        }
    }

    private static String correctionArtifactLocator(
            UUID projectId,
            UUID childRunId,
            UUID correctionArtifactId
    ) {
        return "pushquality://projects/"
                + projectId
                + "/runs/"
                + childRunId
                + "/normalized/"
                + correctionArtifactId;
    }

    private static void validateParentBeforeClone(Run parent) {
        if (parent.status() != RunStatus.COMPLETED
                || parent.startedAt() == null) {
            throw new PushQualityFailure(
                    FailureKind.CONFLICT,
                    "CORRECTED_RUN_PARENT_NOT_COMPLETED"
            );
        }
        if (parent.sourceArtifactUri() == null
                || parent.sourceArtifactUri().isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.GONE,
                    "SOURCE_EXPIRED"
            );
        }
    }

    static Request normalize(Request request) {
        Objects.requireNonNull(request, "request");
        String reason = Normalizer.normalize(
                request.reason().trim(),
                Normalizer.Form.NFC
        );
        if (reason.isBlank() || reason.length() > MAX_REASON_CHARS) {
            throw new IllegalArgumentException(
                    "reason must contain 1..1000 characters"
            );
        }
        return new Request(request.rowEvaluationId(), reason);
    }

    static long decisionVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "If-Match parent decision version is required"
            );
        }
        String normalized = ifMatch.trim();
        if (normalized.startsWith("W/")) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "Weak parent decision ETag is not supported"
            );
        }
        if (normalized.length() >= 2
                && normalized.startsWith("\"")
                && normalized.endsWith("\"")) {
            normalized = normalized.substring(
                    1,
                    normalized.length() - 1
            );
        }
        for (String prefix : new String[]{
                "push-decision-",
                "push-evaluation-decision-"
        }) {
            if (normalized.startsWith(prefix)) {
                normalized = normalized.substring(prefix.length());
                break;
            }
        }
        try {
            long value = Long.parseLong(normalized);
            if (value < 0) {
                throw new NumberFormatException("negative");
            }
            return value;
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "If-Match parent decision version is invalid"
            );
        }
    }

    static String idempotencyHash(String rawKey) {
        if (rawKey == null
                || rawKey.isBlank()
                || rawKey.length() > MAX_IDEMPOTENCY_KEY_CHARS
                || rawKey.codePoints().anyMatch(Character::isISOControl)) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "Idempotency-Key must contain 1..200 safe characters"
            );
        }
        return digest(rawKey.trim());
    }

    private static String framedDigest(String... values) {
        MessageDigest digest = sha256Digest();
        for (String value : values) {
            byte[] bytes = Objects.requireNonNull(value, "fingerprint part")
                    .getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(bytes.length)
                    .array());
            digest.update(bytes);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String digest(String value) {
        return HexFormat.of().formatHex(
                sha256Digest().digest(value.getBytes(StandardCharsets.UTF_8))
        );
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        throw notFound();
    }

    private static PushQualityFailure notFound() {
        return new PushQualityFailure(
                FailureKind.NOT_FOUND,
                "Evaluation run not found"
        );
    }

    private record AuthorizedRun(Run run, String actorId) {
    }
}
