package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .CreateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .CreateVersionDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationState;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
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

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;

/** Authorization and concurrency coordinator for profile drafts. */
@Service
public final class PushProfileDraftService {

    private static final Pattern DRAFT_ETAG = Pattern.compile(
            "\"push-profile-draft-v1-([1-9][0-9]*)\""
    );
    private static final String DRAFT_NOT_FOUND =
            "PROFILE_DRAFT_NOT_FOUND";

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfileDraftPort drafts;
    private final PushProfilePublicationLifecyclePort lifecycle;
    private final PushProfileDraftValidator validator;
    private final PushEvaluatorVersionBindingResolver evaluatorVersions;
    private final Clock clock;

    public PushProfileDraftService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileDraftPort drafts,
            PushProfilePublicationLifecyclePort lifecycle,
            PushProfileDraftValidator validator,
            PushEvaluatorVersionBindingResolver evaluatorVersions,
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
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.evaluatorVersions = Objects.requireNonNull(
                evaluatorVersions,
                "evaluatorVersions"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<ProfileDraft> createRecommendedDraft(
            UUID projectId,
            ConfigurablePresetCode preset,
            String idempotencyKey
    ) {
        Objects.requireNonNull(preset, "preset");
        if (preset != ConfigurablePresetCode.RECOMMENDED) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "PROFILE_PRESET_NOT_IMPLEMENTED"
            );
        }
        String keyHash = idempotencyHash(idempotencyKey);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> {
                    UUID familyId = UUID.randomUUID();
                    Instant now = clock.instant();
                    return drafts.createDraft(new CreateDraftCommand(
                            UUID.randomUUID(),
                            projectId,
                            familyId,
                            "builder-v1:" + familyId,
                            PushProfileCatalogContracts
                                    .recommendedPreset(),
                            keyHash,
                            actor(identity),
                            now
                    ));
                });
    }

    public Mono<ProfileDraft> getDraft(
            UUID projectId,
            UUID draftId
    ) {
        Objects.requireNonNull(draftId, "draftId");
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .then(requireDraft(projectId, draftId));
    }

    public Mono<ProfileDraft> createDraftFromVersion(
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String idempotencyKey
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        if (version < 1) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "PROFILE_VERSION_INVALID"
            );
        }
        String keyHash = idempotencyHash(idempotencyKey);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> lifecycle.findVersion(
                                projectId,
                                profileFamilyId,
                                version
                        )
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                                FailureKind.NOT_FOUND,
                                "PROFILE_VERSION_NOT_FOUND"
                        )))
                        .flatMap(base -> lifecycle.findSnapshot(
                                        projectId,
                                        base.profileId()
                                )
                                .switchIfEmpty(Mono.error(
                                        new IllegalStateException(
                                                "Profile publication "
                                                        + "snapshot is missing"
                                        )
                                ))
                                .flatMap(snapshot -> drafts
                                        .createVersionDraft(
                                                new CreateVersionDraftCommand(
                                                        UUID.randomUUID(),
                                                        projectId,
                                                        profileFamilyId,
                                                        base.profileId(),
                                                        base.version(),
                                                        snapshot.form(),
                                                        keyHash,
                                                        PushProfilePublicationCompiler
                                                                .fingerprint(
                                                                        "CREATE_VERSION_DRAFT",
                                                                        projectId.toString(),
                                                                        profileFamilyId.toString(),
                                                                        Integer.toString(version),
                                                                        base.profileId().toString(),
                                                                        snapshot.snapshotFingerprint()
                                                                ),
                                                        actor(identity),
                                                        clock.instant()
                                                )
                                        ))));
    }

    public Mono<ProfileDraft> updateDraft(
            UUID projectId,
            UUID draftId,
            String ifMatch,
            ConfigurableProfileForm form
    ) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(form, "form");
        long expectedRevision = revision(ifMatch);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> drafts.updateDraft(
                        new UpdateDraftCommand(
                                projectId,
                                draftId,
                                expectedRevision,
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
        long expectedRevision = revision(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        String requestFingerprint = validator.requestFingerprint(
                "VALIDATE_PROFILE_DRAFT",
                draftId,
                expectedRevision
        );
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
                .flatMap(identity -> requireDraft(projectId, draftId)
                        .flatMap(draft -> validationIssues(
                                projectId,
                                draft
                        ).flatMap(issues -> {
                            boolean invalid = issues.stream().anyMatch(
                                    issue -> issue.severity()
                                            == IssueSeverity.ERROR
                            );
                            return drafts.validateDraft(
                                    new ValidateDraftCommand(
                                            projectId,
                                            draftId,
                                            expectedRevision,
                                            invalid
                                                    ? ValidationState
                                                    .INVALID
                                                    : ValidationState.VALID,
                                            issues,
                                            invalid
                                                    ? null
                                                    : validator.fingerprint(
                                                            draft.form()
                                                    ),
                                            keyHash,
                                            requestFingerprint,
                                            actor(identity),
                                            clock.instant()
                                    )
                            );
                        })))
                .switchIfEmpty(conflictOrMissing(projectId, draftId));
    }

    private Mono<List<ValidationIssue>> validationIssues(
            UUID projectId,
            ProfileDraft draft
    ) {
        List<ValidationIssue> formIssues = validator.validate(draft.form());
        if (formIssues.stream().anyMatch(issue ->
                issue.severity() == IssueSeverity.ERROR)) {
            return Mono.just(formIssues);
        }
        return evaluatorVersions.resolve(
                        projectId,
                        draft,
                        "profile-validation"
                )
                .map(ignored -> formIssues)
                .onErrorResume(PushQualityFailure.class,
                        error -> Mono.just(withBindingIssue(
                                formIssues,
                                error
                        )));
    }

    private static List<ValidationIssue> withBindingIssue(
            List<ValidationIssue> formIssues,
            PushQualityFailure error
    ) {
        List<ValidationIssue> issues = new java.util.ArrayList<>(formIssues);
        issues.add(new ValidationIssue(
                IssueSeverity.ERROR,
                error.getMessage(),
                "evaluatorBindings",
                "Одна или несколько выбранных версий проверок недоступны.",
                "Выберите существующие активные проверки и их точные версии."
        ));
        return List.copyOf(issues);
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
        String requestFingerprint = validator.requestFingerprint(
                "ABANDON_PROFILE_DRAFT",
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
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.NOT_FOUND,
                        DRAFT_NOT_FOUND
                )));
    }

    private Mono<ProfileDraft> conflictOrMissing(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .flatMap(ignored -> Mono.<ProfileDraft>error(
                        new PushQualityFailure(
                                FailureKind.PRECONDITION_FAILED,
                                "PROFILE_DRAFT_VERSION_CONFLICT"
                        )
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.NOT_FOUND,
                        DRAFT_NOT_FOUND
                )));
    }

    private static long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "PROFILE_DRAFT_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DRAFT_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "PROFILE_DRAFT_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "PROFILE_DRAFT_IF_MATCH_INVALID",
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
                    "Could not hash profile idempotency key",
                    error
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null
                && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        return "unknown";
    }
}
