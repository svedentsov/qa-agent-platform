package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.BuilderCatalog;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CreateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationState;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;

/**
 * Project/capability boundary and optimistic concurrency coordinator for the
 * profile builder management API.
 */
@Service
public final class PushProfileBuilderService {

    private static final Pattern DRAFT_ETAG = Pattern.compile(
            "\"push-profile-draft-([1-9][0-9]*)\""
    );
    private static final String DRAFT_NOT_FOUND =
            "Push evaluation profile draft not found";
    private static final String PROFILE_NOT_FOUND =
            "Push evaluation profile version not found";

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfileBuilderPort drafts;
    private final PushProfileBuilderCompiler compiler;
    private final PushProfilePromptSnapshotResolver promptSnapshots;
    private final Clock clock;

    public PushProfileBuilderService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileBuilderPort drafts,
            PushProfileBuilderCompiler compiler,
            PushProfilePromptSnapshotResolver promptSnapshots,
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
        this.promptSnapshots = Objects.requireNonNull(
                promptSnapshots,
                "promptSnapshots"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<BuilderCatalog> catalog(UUID projectId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .thenReturn(compiler.catalog());
    }

    public Flux<ProfileFamilySummary> families(
            UUID projectId,
            int limit,
            int offset
    ) {
        PushProfilePageWindow page = new PushProfilePageWindow(limit, offset);
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .thenMany(drafts.listFamilies(projectId, page));
    }

    public Mono<ProfileDraft> createDraft(
            UUID projectId,
            PresetCode presetCode,
            UUID baseProfileId,
            String idempotencyKey
    ) {
        Objects.requireNonNull(presetCode, "presetCode");
        String keyHash = idempotencyHash(idempotencyKey);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> {
                    Instant now = clock.instant();
                    if (baseProfileId == null) {
                        UUID familyId = UUID.randomUUID();
                        return drafts.createDraft(new CreateDraftCommand(
                                UUID.randomUUID(),
                                projectId,
                                familyId,
                                null,
                                "builder:" + familyId,
                                compiler.preset(presetCode),
                                keyHash,
                                actor(identity),
                                now
                        ));
                    }
                    return drafts.findPublishedBase(projectId, baseProfileId)
                            .switchIfEmpty(Mono.error(
                                    new NotFoundException(PROFILE_NOT_FOUND)
                            ))
                            .flatMap(base -> drafts.cloneDraft(
                                    new CreateDraftCommand(
                                            UUID.randomUUID(),
                                            projectId,
                                            base.profileFamilyId(),
                                            base.profileId(),
                                            "builder:"
                                                    + base.profileFamilyId(),
                                            base.form(),
                                            keyHash,
                                            actor(identity),
                                            now
                                    )
                            ));
                });
    }

    public Mono<ProfileDraft> getDraft(UUID projectId, UUID draftId) {
        Objects.requireNonNull(draftId, "draftId");
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .then(requireDraft(projectId, draftId));
    }

    public Mono<ProfileDraft> updateDraft(
            UUID projectId,
            UUID draftId,
            String ifMatch,
            ProfileForm form
    ) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(form, "form");
        long revision = revision(ifMatch);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> drafts.updateDraft(
                        new UpdateDraftCommand(
                                projectId,
                                draftId,
                                revision,
                                form,
                                actor(identity),
                                clock.instant()
                        )
                ))
                .switchIfEmpty(conflictOrMissing(projectId, draftId));
    }

    public Mono<ProfileDraft> validateDraft(
            UUID projectId,
            UUID draftId,
            String ifMatch,
            String idempotencyKey
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long revision = revision(ifMatch);
        String requestFingerprint = idempotencyHash(idempotencyKey);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> requireDraft(projectId, draftId)
                        .flatMap(draft -> {
                            if (draft.revision() != revision) {
                                return draftConflict();
                            }
                            return promptSnapshots.resolve(projectId, draft)
                                    .flatMap(promptBundle -> {
                                        List<ValidationIssue> issues =
                                                compiler.validate(
                                                        draft.form(),
                                                        promptBundle
                                                );
                                        boolean invalid = issues.stream()
                                                .anyMatch(issue ->
                                                        issue.severity()
                                                                == IssueSeverity.ERROR);
                                        String fingerprint = invalid
                                                ? null
                                                : compiler.fingerprint(
                                                        draft.form(),
                                                        promptBundle
                                                );
                                        return drafts.validateDraft(
                                                new ValidateDraftCommand(
                                                        projectId,
                                                        draftId,
                                                        revision,
                                                        invalid
                                                                ? ValidationState.INVALID
                                                                : ValidationState.VALID,
                                                        issues,
                                                        fingerprint,
                                                        requestFingerprint,
                                                        actor(identity),
                                                        clock.instant()
                                                )
                                        );
                                    });
                        }))
                .switchIfEmpty(conflictOrMissing(projectId, draftId));
    }

    public Mono<ProfileDraft> abandonDraft(
            UUID projectId,
            UUID draftId,
            String ifMatch,
            String idempotencyKey
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long expectedRevision = revision(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        String requestFingerprint = compiler.requestFingerprint(
                "ABANDON_DRAFT",
                draftId,
                expectedRevision
        );
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> drafts.abandonDraft(
                        new AbandonDraftCommand(
                                projectId,
                                draftId,
                                expectedRevision,
                                keyHash,
                                requestFingerprint,
                                actor(identity),
                                clock.instant()
                        )
                ))
                .switchIfEmpty(conflictOrMissing(projectId, draftId));
    }

    private Mono<RequestIdentity> authorize(
            UUID projectId,
            String permission
    ) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(permission)
                        .thenReturn(identity));
    }

    private Mono<ProfileDraft> requireDraft(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
    }

    private Mono<ProfileDraft> conflictOrMissing(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .flatMap(ignored -> draftConflict())
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
    }

    private static Mono<ProfileDraft> draftConflict() {
        return Mono.error(new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "DRAFT_VERSION_CONFLICT"
        ));
    }

    private static long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "DRAFT_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DRAFT_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "DRAFT_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "DRAFT_IF_MATCH_INVALID",
                    error
            );
        }
    }

    private static String idempotencyHash(String key) {
        if (key == null || key.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "IDEMPOTENCY_KEY_INVALID"
            );
        }
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            normalized.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not hash Push profile idempotency key",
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
}
