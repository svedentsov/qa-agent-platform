package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationIdentity;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.RowCreateScope;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.RowEvaluationScope;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetailSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.*;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationKind.*;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.identity;

/**
 * Authorized command facade for immutable individual row revisions.
 */
@Service
public final class PushRowEvaluationService {

    private static final int MAX_FIELD_BYTES = 32_768;
    private static final int MAX_IDEMPOTENCY_KEY_CHARS = 200;
    private static final String ROW_NOT_FOUND =
        "Push evaluation row not found";

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushRowDetailPort details;
    private final PushArtifactStorePort artifacts;
    private final PushRowEvaluationCommandPort evaluations;
    private final PushEvaluationContextReader contexts;
    private final Clock clock;

    @Autowired
    public PushRowEvaluationService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushRowDetailPort details,
        PushArtifactStorePort artifacts,
        PushRowEvaluationCommandPort evaluations,
        PushEvaluationContextReader contexts
    ) {
        this(
            authorizer,
            runs,
            details,
            artifacts,
            evaluations,
            contexts,
            Clock.systemUTC()
        );
    }

    PushRowEvaluationService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushRowDetailPort details,
        PushArtifactStorePort artifacts,
        PushRowEvaluationCommandPort evaluations,
        PushEvaluationContextReader contexts,
        Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.details = Objects.requireNonNull(details, "details");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.evaluations = Objects.requireNonNull(
            evaluations,
            "evaluations"
        );
        this.contexts = Objects.requireNonNull(
            contexts,
            "contexts"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Resource> create(
        UUID runId,
        UUID rowId,
        String ifMatch,
        String idempotencyKey,
        Request request
    ) {
        long expectedRowVersion = rowVersion(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        Request normalized = normalize(request);
        return authorized(runId)
            .flatMap(scope -> {
                String requestFingerprint = createFingerprint(
                    scope.run().projectId(),
                    runId,
                    rowId,
                    normalized
                );
                OperationIdentity operation = identity(
                    ROW_EVALUATION_CREATE,
                    new RowCreateScope(
                        scope.run().projectId(),
                        runId,
                        rowId
                    ),
                    idempotencyKey,
                    keyHash,
                    requestFingerprint
                );
                ReplayQuery replay = new ReplayQuery(
                    scope.run().projectId(),
                    runId,
                    rowId,
                    operation.idempotencyKeyHash(),
                    operation.requestFingerprint(),
                    operation.generation()
                );
                return evaluations.findReplay(replay)
                    .switchIfEmpty(Mono.defer(() -> createNew(
                        scope,
                        rowId,
                        expectedRowVersion,
                        operation.idempotencyKeyHash(),
                        operation.requestFingerprint(),
                        operation.generation(),
                        normalized
                    )));
            })
            .onErrorMap(
                NotFoundException.class,
                ignored -> notFound()
            );
    }

    public Mono<Resource> retry(
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId,
        String idempotencyKey
    ) {
        if (rowId == null || rowEvaluationId == null) {
            return Mono.error(notFound());
        }
        String keyHash = idempotencyHash(idempotencyKey);
        return authorized(runId)
            .flatMap(scope -> {
                String requestFingerprint = retryFingerprint(
                    scope.run().projectId(),
                    runId,
                    rowId,
                    rowEvaluationId
                );
                OperationIdentity operation = identity(
                    ROW_TECHNICAL_RETRY,
                    new RowEvaluationScope(
                        scope.run().projectId(),
                        runId,
                        rowId,
                        rowEvaluationId
                    ),
                    idempotencyKey,
                    keyHash,
                    requestFingerprint
                );
                return evaluations.retry(new RetryCommand(
                    scope.run().projectId(),
                    runId,
                    rowId,
                    rowEvaluationId,
                    operation.idempotencyKeyHash(),
                    operation.requestFingerprint(),
                    operation.generation(),
                    scope.actorId(),
                    clock.instant()
                ));
            })
            .switchIfEmpty(Mono.error(notFound()))
            .onErrorMap(
                NotFoundException.class,
                ignored -> notFound()
            );
    }

    public Mono<Resource> cancel(
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId,
        String idempotencyKey
    ) {
        if (rowId == null || rowEvaluationId == null) {
            return Mono.error(notFound());
        }
        String keyHash = idempotencyHash(idempotencyKey);
        return authorized(runId)
            .flatMap(scope -> {
                String requestFingerprint = cancelFingerprint(
                    scope.run().projectId(),
                    runId,
                    rowId,
                    rowEvaluationId
                );
                OperationIdentity operation = identity(
                    ROW_EVALUATION_CANCEL,
                    new RowEvaluationScope(
                        scope.run().projectId(),
                        runId,
                        rowId,
                        rowEvaluationId
                    ),
                    idempotencyKey,
                    keyHash,
                    requestFingerprint
                );
                return evaluations.cancel(new CancelCommand(
                    scope.run().projectId(),
                    runId,
                    rowId,
                    rowEvaluationId,
                    operation.idempotencyKeyHash(),
                    operation.requestFingerprint(),
                    operation.generation(),
                    scope.actorId(),
                    clock.instant()
                ));
            })
            .switchIfEmpty(Mono.error(notFound()))
            .onErrorMap(
                NotFoundException.class,
                ignored -> notFound()
            );
    }

    private Mono<Resource> createNew(
        AuthorizedRun scope,
        UUID rowId,
        long expectedRowVersion,
        String keyHash,
        String requestFingerprint,
        long operationGeneration,
        Request request
    ) {
        if (rowId == null) {
            return Mono.error(notFound());
        }
        if (!terminalSourceRun(scope.run().status())) {
            return conflict("SOURCE_RUN_NOT_COMPLETED");
        }
        return details.find(
                scope.run().projectId(),
                scope.run().id(),
                rowId,
                null
            )
            .switchIfEmpty(Mono.error(notFound()))
            .flatMap(snapshot -> validateSource(snapshot)
                .then(Mono.defer(() -> {
                    if (request.mode()
                        == EvaluationMode.SAME_CONTENT) {
                        return admit(
                            scope,
                            rowId,
                            expectedRowVersion,
                            keyHash,
                            requestFingerprint,
                            operationGeneration,
                            request,
                            null
                        );
                    }
                    return contentRevision(
                        scope,
                        snapshot,
                        request
                    ).flatMap(contentRevision -> admit(
                        scope,
                        rowId,
                        expectedRowVersion,
                        keyHash,
                        requestFingerprint,
                        operationGeneration,
                        request,
                        contentRevision
                    ));
                })));
    }

    private static boolean terminalSourceRun(RunStatus status) {
        return status == RunStatus.COMPLETED
            || status == RunStatus.FAILED
            || status == RunStatus.CANCELLED;
    }

    private Mono<Resource> admit(
        AuthorizedRun scope,
        UUID rowId,
        long expectedRowVersion,
        String keyHash,
        String requestFingerprint,
        long operationGeneration,
        Request request,
        ContentRevisionDraft contentRevision
    ) {
        return frozenSemanticVersions(scope)
            .flatMap(snapshot -> evaluations.create(
                new CreateCommand(
                    scope.run().projectId(),
                    scope.run().id(),
                    rowId,
                    expectedRowVersion,
                    keyHash,
                    requestFingerprint,
                    operationGeneration,
                    request.mode(),
                    request.semanticCachePolicy(),
                    auditReasonReference(request.reason()),
                    scope.actorId(),
                    clock.instant(),
                    snapshot,
                    contentRevision
                )
            ));
    }

    private Mono<SemanticVersionSnapshot> frozenSemanticVersions(
        AuthorizedRun scope
    ) {
        Run run = scope.run();
        return contexts.loadCompletedEvaluationContext(run.projectId(), run.id())
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                "ROW_EVALUATION_CONTEXT_NOT_FOUND"
            )))
            .map(context -> {
                if (!run.id().equals(context.runId())
                    || !run.projectId().equals(context.projectId())
                    || run.profileVersion() != context.profileVersion()
                    || context.batchSemantic() == null) {
                    throw new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "ROW_EVALUATION_CONTEXT_MISMATCH"
                    );
                }
                // The worker executes this same immutable profile snapshot.
                // A fresh global model probe is not its inference identity.
                return context.batchSemantic().versions();
            });
    }

    private Mono<Void> validateSource(RowDetailSnapshot snapshot) {
        if (snapshot.sourceState() != SourceState.AVAILABLE
            || snapshot.storedContentVisibility()
            != ContentVisibility.AVAILABLE) {
            return Mono.error(new PushQualityFailure(
                FailureKind.GONE,
                "SOURCE_EXPIRED"
            ));
        }
        if (snapshot.evaluationStatus() != RowEvaluationStatus.COMPLETED
            && snapshot.evaluationStatus() != RowEvaluationStatus.CANCELLED) {
            return conflict("SOURCE_ROW_EVALUATION_NOT_COMPLETED");
        }
        if (!snapshot.rowEvaluationId().equals(
            snapshot.latestRowEvaluationId()
        )) {
            return conflict("HISTORICAL_REVISION_IMMUTABLE");
        }
        return Mono.empty();
    }

    private Mono<ContentRevisionDraft> contentRevision(
        AuthorizedRun scope,
        RowDetailSnapshot snapshot,
        Request request
    ) {
        NormalizedContent content = request.editedContent();
        String contentHash =
            PushContentFingerprints.normalizedContentHash(content);
        if (contentHash.equals(snapshot.contentHash())) {
            return conflict("EDITED_CONTENT_UNCHANGED");
        }
        UUID contentRevisionId = UUID.randomUUID();
        return artifacts.storeNormalizedRow(
                scope.run().projectId(),
                scope.run().id(),
                contentRevisionId,
                content
            )
            .map(stored -> new ContentRevisionDraft(
                contentRevisionId,
                contentHash,
                stored.locator()
            ));
    }

    private Mono<AuthorizedRun> authorized(UUID runId) {
        if (runId == null) {
            return Mono.error(notFound());
        }
        return runs.findById(runId)
            .switchIfEmpty(Mono.error(notFound()))
            .flatMap(run -> authorizer.requireProjectAccess(
                    run.projectId()
                )
                .map(identity -> new AuthorizedRun(
                    run,
                    actor(identity)
                )));
    }

    static Request normalize(Request request) {
        Objects.requireNonNull(request, "request");
        if (request.mode() == EvaluationMode.SAME_CONTENT) {
            return request;
        }
        String title = nfc(request.title());
        String description = nfc(request.description());
        String insightTitle = nfc(request.insightTitle());
        String insightDescription = nfc(request.insightDescription());
        requireFieldBytes(title, "title");
        requireFieldBytes(description, "description");
        PushCandidateInputContract.validateInsightTitle(insightTitle, 1);
        PushCandidateInputContract.validateInsightDescription(
            insightDescription,
            1
        );
        return new Request(
            request.mode(),
            request.semanticCachePolicy(),
            title,
            description,
            insightTitle,
            insightDescription,
            request.reason()
        );
    }

    static long rowVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_REQUIRED,
                "If-Match row version is required"
            );
        }
        String normalized = ifMatch.trim();
        if (normalized.startsWith("W/")) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "Weak row ETag is not supported"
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
        if (normalized.startsWith("push-row-")) {
            normalized = normalized.substring("push-row-".length());
        }
        try {
            long version = Long.parseLong(normalized);
            if (version < 0) {
                throw new NumberFormatException("negative");
            }
            return version;
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "If-Match row version is invalid"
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

    private static String createFingerprint(
        UUID projectId,
        UUID runId,
        UUID rowId,
        Request request
    ) {
        String contentHash = request.mode() == EvaluationMode.EDITED_CONTENT
            ? PushContentFingerprints.normalizedContentHash(
            request.editedContent()
        )
            : "SAME_CONTENT";
        return framedDigest(
            "CREATE",
            projectId.toString(),
            String.valueOf(runId),
            String.valueOf(rowId),
            request.mode().name(),
            request.semanticCachePolicy().name(),
            contentHash,
            request.reason()
        );
    }

    private static String retryFingerprint(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID evaluationId
    ) {
        return framedDigest(
            "TECHNICAL_RETRY",
            projectId.toString(),
            runId.toString(),
            rowId.toString(),
            evaluationId.toString()
        );
    }

    private static String cancelFingerprint(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID evaluationId
    ) {
        return framedDigest(
            "CANCEL",
            projectId.toString(),
            runId.toString(),
            rowId.toString(),
            evaluationId.toString()
        );
    }

    private static String nfc(String value) {
        return Normalizer.normalize(
            Objects.requireNonNull(value, "content"),
            Normalizer.Form.NFC
        );
    }

    private static void requireFieldBytes(String value, String field) {
        int bytes = value.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 1 || bytes > MAX_FIELD_BYTES) {
            throw new IllegalArgumentException(
                field + " must contain 1.." + MAX_FIELD_BYTES
                    + " UTF-8 bytes"
            );
        }
    }

    private static String actor(PushActor identity) {
        String value = identity.userId();
        if (value == null || value.isBlank()) {
            value = identity.username().orElse(null);
        }
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.UNAUTHORIZED,
                "Trusted actor identity is required"
            );
        }
        return value.trim();
    }

    private static String framedDigest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = Objects.requireNonNull(value, "fingerprint")
                    .getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(bytes.length)
                    .array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint row evaluation command",
                error
            );
        }
    }

    private static String digest(String value) {
        return framedDigest("IDEMPOTENCY_KEY", value);
    }

    private static String auditReasonReference(String reason) {
        return "USER_REASON_SHA256:"
            + framedDigest("ROW_EVALUATION_REASON", reason);
    }

    private static <T> Mono<T> conflict(String code) {
        return Mono.error(new PushQualityFailure(
            FailureKind.CONFLICT,
            code
        ));
    }

    private static NotFoundException notFound() {
        return new NotFoundException(ROW_NOT_FOUND);
    }

    private record AuthorizedRun(Run run, String actorId) {
    }
}
