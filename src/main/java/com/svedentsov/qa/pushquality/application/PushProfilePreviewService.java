package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.PreviewArtifactCoordinate;
import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.StoredPreviewArtifact;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewPayloadCodec
        .PrivatePreviewContent;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewRequest;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ProfilePreview;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .SyntheticExample;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .SyntheticPreviewCatalog;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.DISCLAIMER;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.PRIVATE_RETENTION;

/** Project-scoped coordinator for synthetic and private example previews. */
@Service
public final class PushProfilePreviewService {

    private static final Pattern DRAFT_ETAG = Pattern.compile(
            "\"push-profile-draft-([1-9][0-9]*)\""
    );
    private static final Duration EXECUTION_TIMEOUT = Duration.ofSeconds(8);
    private static final String DRAFT_NOT_FOUND =
            "Push evaluation profile draft not found";

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfileBuilderPort drafts;
    private final PushProfileBuilderCompiler compiler;
    private final PushProfilePreviewCatalog catalog;
    private final PushProfilePreviewEvaluator evaluator;
    private final PushProfilePreviewPayloadCodec payloadCodec;
    private final PushProfilePreviewArtifactPort artifacts;
    private final PushProfilePreviewPort previews;
    private final Clock clock;

    public PushProfilePreviewService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileBuilderPort drafts,
            PushProfileBuilderCompiler compiler,
            PushProfilePreviewCatalog catalog,
            PushProfilePreviewEvaluator evaluator,
            PushProfilePreviewPayloadCodec payloadCodec,
            PushProfilePreviewArtifactPort artifacts,
            PushProfilePreviewPort previews,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
        this.drafts = Objects.requireNonNull(drafts, "drafts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.payloadCodec = Objects.requireNonNull(
                payloadCodec,
                "payloadCodec"
        );
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.previews = Objects.requireNonNull(previews, "previews");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<SyntheticPreviewCatalog> catalog(
            UUID projectId,
            UUID draftId
    ) {
        Objects.requireNonNull(draftId, "draftId");
        return authorize(projectId)
                .then(requireEditableDraft(projectId, draftId))
                .map(draft -> new SyntheticPreviewCatalog(
                        CONTRACT_VERSION,
                        CATALOG_VERSION,
                        draft.id(),
                        draft.revision(),
                        catalog.examples(),
                        DISCLAIMER
                ));
    }

    public Mono<ProfilePreview> preview(
            UUID projectId,
            UUID draftId,
            String ifMatch,
            String idempotencyKey,
            PreviewRequest request
    ) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(request, "request");
        long expectedRevision = revision(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        return authorize(projectId)
                .flatMap(identity -> requireEditableDraft(projectId, draftId)
                        .flatMap(draft -> {
                            if (draft.revision() != expectedRevision) {
                                return draftConflict();
                            }
                            return baseForm(draft)
                                    .flatMap(base -> execute(
                                            draft,
                                            base,
                                            request,
                                            keyHash,
                                            actor(identity)
                                    ));
                        }));
    }

    private Mono<ProfilePreview> execute(
            ProfileDraft draft,
            ProfileForm baseForm,
            PreviewRequest request,
            String keyHash,
            String actorId
    ) {
        return Mono.defer(() -> {
            UUID previewId = UUID.randomUUID();
            Instant requestedAt = clock.instant();
            PreviewMaterial material = material(
                    draft,
                    request,
                    previewId,
                    requestedAt
            );
            PushProfilePreviewPort.StartPreviewCommand command =
                    new PushProfilePreviewPort.StartPreviewCommand(
                            previewId,
                            draft.projectId(),
                            draft.id(),
                            draft.revision(),
                            draft.profileFamilyId(),
                            request.mode(),
                            CATALOG_VERSION,
                            material.example() == null
                                    ? null
                                    : material.example().id(),
                            material.coordinate(),
                            material.storedArtifact(),
                            material.expiresAt(),
                            keyHash,
                            requestFingerprint(
                                    draft,
                                    request,
                                    material
                            ),
                            actorId,
                            requestedAt
                    );
            Mono<ProfilePreview> result = previews.reserve(command)
                    .flatMap(reservation -> reservation.created()
                            ? executeReserved(
                            draft,
                            baseForm,
                            material,
                            requestedAt
                    )
                            : Mono.just(Objects.requireNonNull(
                            reservation.completedResult(),
                            "completedResult"
                    )));
            return material.privatePayload() == null
                    ? result
                    : result.doFinally(ignored -> Arrays.fill(
                            material.privatePayload(),
                            (byte) 0
                    ));
        });
    }

    private Mono<ProfilePreview> executeReserved(
            ProfileDraft draft,
            ProfileForm baseForm,
            PreviewMaterial material,
            Instant requestedAt
    ) {
        return material.privatePayload() == null
                ? executeSynthetic(draft, baseForm, material, requestedAt)
                : executePrivate(draft, baseForm, material, requestedAt);
    }

    private Mono<ProfilePreview> executeSynthetic(
            ProfileDraft draft,
            ProfileForm baseForm,
            PreviewMaterial material,
            Instant requestedAt
    ) {
        SyntheticExample example = Objects.requireNonNull(
                material.example(),
                "example"
        );
        return Mono.fromCallable(() -> evaluator.evaluate(
                        material.previewId(),
                        draft,
                        baseForm,
                        PreviewMode.SYNTHETIC,
                        example,
                        example.source().title(),
                        example.source().description(),
                        clock.instant(),
                        null,
                        null
                ))
                .timeout(EXECUTION_TIMEOUT)
                .flatMap(result -> previews.complete(
                        new PushProfilePreviewPort.CompletePreviewCommand(
                                material.previewId(),
                                draft.projectId(),
                                result,
                                clock.instant(),
                                null
                        )
                ))
                .onErrorResume(error -> fail(
                        draft,
                        material,
                        error,
                        null
                ));
    }

    private Mono<ProfilePreview> executePrivate(
            ProfileDraft draft,
            ProfileForm baseForm,
            PreviewMaterial material,
            Instant requestedAt
    ) {
        PreviewArtifactCoordinate coordinate = Objects.requireNonNull(
                material.coordinate(),
                "coordinate"
        );
        StoredPreviewArtifact expected = Objects.requireNonNull(
                material.storedArtifact(),
                "storedArtifact"
        );
        byte[] payload = Objects.requireNonNull(
                material.privatePayload(),
                "privatePayload"
        );
        return artifacts.store(coordinate, payload)
                .flatMap(stored -> {
                    if (!stored.equals(expected)) {
                        return Mono.error(new IllegalStateException(
                                "Preview artifact metadata mismatch"
                        ));
                    }
                    return artifacts.read(coordinate, stored)
                            .flatMap(plaintext -> Mono.fromCallable(() -> {
                                        try {
                                            return payloadCodec.decode(
                                                    plaintext
                                            );
                                        } finally {
                                            Arrays.fill(
                                                    plaintext,
                                                    (byte) 0
                                            );
                                        }
                                    }))
                            .flatMap(content -> artifacts.delete(
                                            coordinate,
                                            stored
                                    )
                                    .then(Mono.defer(() -> {
                                        Instant deletedAt = clock.instant();
                                        ProfilePreview result =
                                                evaluatePrivate(
                                                        draft,
                                                        baseForm,
                                                        material,
                                                        content,
                                                        deletedAt
                                                );
                                        return previews.complete(
                                                new PushProfilePreviewPort
                                                        .CompletePreviewCommand(
                                                        material.previewId(),
                                                        draft.projectId(),
                                                        result,
                                                        clock.instant(),
                                                        deletedAt
                                                )
                                        );
                                    })));
                })
                .timeout(EXECUTION_TIMEOUT)
                .onErrorResume(error -> cleanupAndFail(
                        draft,
                        material,
                        error
                ));
    }

    private ProfilePreview evaluatePrivate(
            ProfileDraft draft,
            ProfileForm baseForm,
            PreviewMaterial material,
            PrivatePreviewContent content,
            Instant deletedAt
    ) {
        return evaluator.evaluate(
                material.previewId(),
                draft,
                baseForm,
                PreviewMode.PRIVATE,
                null,
                content.title(),
                content.description(),
                clock.instant(),
                material.expiresAt(),
                deletedAt
        );
    }

    private Mono<ProfilePreview> cleanupAndFail(
            ProfileDraft draft,
            PreviewMaterial material,
            Throwable error
    ) {
        PreviewArtifactCoordinate coordinate = Objects.requireNonNull(
                material.coordinate(),
                "coordinate"
        );
        StoredPreviewArtifact stored = Objects.requireNonNull(
                material.storedArtifact(),
                "storedArtifact"
        );
        Throwable mapped = publicFailure(error);
        return artifacts.delete(coordinate, stored)
                .then(Mono.defer(() -> {
                    Instant deletedAt = clock.instant();
                    return previews.fail(failure(
                            draft,
                            material,
                            error,
                            deletedAt
                    ));
                }))
                .onErrorResume(cleanupError -> previews.fail(failure(
                        draft,
                        material,
                        error,
                        null
                )))
                .then(Mono.error(mapped));
    }

    private Mono<ProfilePreview> fail(
            ProfileDraft draft,
            PreviewMaterial material,
            Throwable error,
            Instant inputDeletedAt
    ) {
        Throwable mapped = publicFailure(error);
        return previews.fail(failure(
                        draft,
                        material,
                        error,
                        inputDeletedAt
                ))
                .then(Mono.error(mapped));
    }

    private PushProfilePreviewPort.FailPreviewCommand failure(
            ProfileDraft draft,
            PreviewMaterial material,
            Throwable error,
            Instant inputDeletedAt
    ) {
        return new PushProfilePreviewPort.FailPreviewCommand(
                material.previewId(),
                draft.projectId(),
                failureCode(error),
                clock.instant(),
                inputDeletedAt
        );
    }

    private PreviewMaterial material(
            ProfileDraft draft,
            PreviewRequest request,
            UUID previewId,
            Instant requestedAt
    ) {
        if (request.mode() == PreviewMode.SYNTHETIC) {
            SyntheticExample example = catalog.find(
                            request.syntheticExampleId()
                    )
                    .orElseThrow(() -> new PushQualityFailure(
                            PushQualityFailure.FailureKind.BAD_REQUEST,
                            "SYNTHETIC_PREVIEW_EXAMPLE_UNKNOWN"
                    ));
            return new PreviewMaterial(
                    previewId,
                    example,
                    null,
                    null,
                    null,
                    null
            );
        }
        byte[] payload = payloadCodec.encode(
                request.title(),
                request.description()
        );
        UUID artifactId = UUID.randomUUID();
        PreviewArtifactCoordinate coordinate =
                new PreviewArtifactCoordinate(
                        draft.projectId(),
                        draft.id(),
                        previewId,
                        artifactId
                );
        StoredPreviewArtifact stored = new StoredPreviewArtifact(
                coordinate.locator(),
                sha256(payload),
                payload.length
        );
        return new PreviewMaterial(
                previewId,
                null,
                coordinate,
                stored,
                payload,
                requestedAt.plus(PRIVATE_RETENTION)
        );
    }

    private Mono<ProfileForm> baseForm(ProfileDraft draft) {
        if (draft.baseProfileId() == null) {
            return Mono.just(compiler.preset(draft.form().presetCode()));
        }
        return drafts.findPublishedBase(
                        draft.projectId(),
                        draft.baseProfileId()
                )
                .map(base -> base.form())
                .defaultIfEmpty(compiler.preset(
                        draft.form().presetCode()
                ));
    }

    private Mono<RequestIdentity> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(
                                PUSH_QUALITY_PROFILE_EDIT
                        )
                        .thenReturn(identity));
    }

    private Mono<ProfileDraft> requireEditableDraft(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )))
                .flatMap(draft -> draft.status() == DraftStatus.DRAFT
                        ? Mono.just(draft)
                        : Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "PROFILE_DRAFT_NOT_EDITABLE"
                )));
    }

    private static Mono<ProfilePreview> draftConflict() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                "DRAFT_VERSION_CONFLICT"
        ));
    }

    private static long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                    "DRAFT_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DRAFT_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                    "DRAFT_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                    "DRAFT_IF_MATCH_INVALID",
                    error
            );
        }
    }

    private static String idempotencyHash(String key) {
        if (key == null || key.isBlank()) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                    "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "IDEMPOTENCY_KEY_INVALID"
            );
        }
        return sha256(normalized.getBytes(StandardCharsets.UTF_8));
    }

    private static String requestFingerprint(
            ProfileDraft draft,
            PreviewRequest request,
            PreviewMaterial material
    ) {
        String source = request.mode() == PreviewMode.SYNTHETIC
                ? material.example().id()
                : material.storedArtifact().plaintextSha256();
        return sha256(("push-profile-preview-request-v1\n"
                + draft.projectId() + "\n"
                + draft.id() + "\n"
                + draft.revision() + "\n"
                + request.mode() + "\n"
                + source).getBytes(StandardCharsets.UTF_8));
    }

    private static String failureCode(Throwable error) {
        return error instanceof TimeoutException
                ? "PROFILE_PREVIEW_TIMEOUT"
                : "PROFILE_PREVIEW_EXECUTION_FAILED";
    }

    private static Throwable publicFailure(Throwable error) {
        if (error instanceof PushQualityFailure) {
            return error;
        }
        return new PushQualityFailure(
                error instanceof TimeoutException
                        ? PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE
                        : PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE,
                failureCode(error),
                error
        );
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not hash profile preview metadata",
                    error
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        return "unknown";
    }

    private record PreviewMaterial(
            UUID previewId,
            SyntheticExample example,
            PreviewArtifactCoordinate coordinate,
            StoredPreviewArtifact storedArtifact,
            byte[] privatePayload,
            Instant expiresAt
    ) {
    }
}
