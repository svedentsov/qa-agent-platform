package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.ProfileVersionView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfilePromptContentView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfileVersionDetailView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.VersionCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_PUBLISH;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;

/** Capability and validation boundary for immutable profile lifecycle. */
@Service
public final class PushProfileLifecycleService {

    private static final Pattern DRAFT_ETAG = Pattern.compile(
            "\"push-profile-draft-([1-9][0-9]*)\""
    );
    private static final Pattern REASON_CODE = Pattern.compile(
            "[A-Z][A-Z0-9_]{0,99}"
    );
    private static final String DRAFT_NOT_FOUND =
            "Push evaluation profile draft not found";
    private static final String FAMILY_NOT_FOUND =
            "Push evaluation profile family not found";
    private static final String VERSION_NOT_FOUND =
            "Push evaluation profile version not found";

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfileBuilderPort drafts;
    private final PushProfileLifecyclePort lifecycle;
    private final PushProfileBuilderCompiler compiler;
    private final PushProfilePromptSnapshotResolver promptSnapshots;
    private final PushProfilePromptMaterialResolver promptMaterials;
    private final Clock clock;

    public PushProfileLifecycleService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileBuilderPort drafts,
            PushProfileLifecyclePort lifecycle,
            PushProfileBuilderCompiler compiler,
            PushProfilePromptSnapshotResolver promptSnapshots,
            PushProfilePromptMaterialResolver promptMaterials,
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
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.promptSnapshots = Objects.requireNonNull(
                promptSnapshots,
                "promptSnapshots"
        );
        this.promptMaterials = Objects.requireNonNull(
                promptMaterials,
                "promptMaterials"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Flux<ProfileVersionView> versions(
            UUID projectId,
            UUID profileFamilyId,
            int limit,
            int offset
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        PushProfilePageWindow page = new PushProfilePageWindow(limit, offset);
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .then(familyExists(projectId, profileFamilyId))
                .thenMany(lifecycle.listVersions(
                        projectId,
                        profileFamilyId,
                        page
                ));
    }

    public Mono<ProfileVersionDetailView> version(
            UUID projectId,
            UUID profileFamilyId,
            int version
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        if (version < 1) {
            return Mono.error(new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "PROFILE_VERSION_INVALID"
            ));
        }
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .then(familyExists(projectId, profileFamilyId))
                .then(lifecycle.findVersion(
                        projectId,
                        profileFamilyId,
                        version
                ))
                .switchIfEmpty(Mono.error(new NotFoundException(
                        VERSION_NOT_FOUND
                )))
                .flatMap(found -> detail(projectId, found));
    }

    private Mono<ProfileVersionDetailView> detail(
            UUID projectId,
            ProfileVersionView version
    ) {
        if (!version.exactPromptLineage()) {
            return Mono.just(unavailable(version));
        }
        return drafts.findPublishedBase(projectId, version.profileId())
                .flatMap(base -> Flux.fromIterable(version.prompts())
                        .concatMap(metadata -> promptMaterials.resolve(
                                projectId,
                                new PromptBinding(
                                        SemanticTaskType.valueOf(
                                                metadata.checkType().taskType()
                                        ),
                                        metadata.source(),
                                        metadata.promptVersionId(),
                                        metadata.promptVersion(),
                                        metadata.builtInVersion(),
                                        metadata.promptDigest(),
                                        metadata.protection()
                                )
                        ).map(material -> new ProfilePromptContentView(
                                metadata,
                                material.rawInstruction()
                        )))
                        .collectList()
                        .map(prompts -> new ProfileVersionDetailView(
                                version,
                                true,
                                null,
                                base.form(),
                                prompts
                        )))
                .switchIfEmpty(Mono.fromSupplier(() -> unavailable(version)));
    }

    private static ProfileVersionDetailView unavailable(
            ProfileVersionView version
    ) {
        return new ProfileVersionDetailView(
                version,
                false,
                "LEGACY_PROFILE_CONTENT_UNAVAILABLE",
                null,
                java.util.List.of()
        );
    }

    public Mono<ProfileVersionView> publish(
            UUID projectId,
            UUID draftId,
            String ifMatch,
            String idempotencyKey
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long expectedRevision = revision(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        return authorize(projectId, PUSH_QUALITY_PROFILE_PUBLISH)
                .flatMap(identity -> requireDraft(projectId, draftId)
                        .flatMap(draft -> promptSnapshots.resolve(
                                projectId,
                                draft
                        ).flatMap(prompts -> {
                            boolean invalid = compiler.validate(
                                            draft.form(),
                                            prompts
                                    ).stream()
                                    .anyMatch(issue -> issue.severity()
                                            == IssueSeverity.ERROR);
                            if (invalid) {
                                return Mono.error(new PushQualityFailure(
                                        FailureKind.UNPROCESSABLE_ENTITY,
                                        "PROFILE_VALIDATION_FAILED"
                                ));
                            }
                            var compiled = compiler.compile(
                                    draft.form(),
                                    prompts
                            );
                            String requestFingerprint = fingerprint(
                                    "PUBLISH",
                                    projectId.toString(),
                                    draftId.toString(),
                                    Long.toString(expectedRevision),
                                    compiled.configFingerprint()
                            );
                            return lifecycle.publish(
                                    new PublishProfileCommand(
                                            projectId,
                                            draftId,
                                            expectedRevision,
                                            draft.form(),
                                            compiled,
                                            keyHash,
                                            requestFingerprint,
                                            actor(identity),
                                            clock.instant()
                                    )
                            );
                        })))
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
    }

    public Mono<ProfileVersionView> makeDefault(
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String idempotencyKey
    ) {
        return versionCommand(
                projectId,
                profileFamilyId,
                version,
                null,
                idempotencyKey,
                "MAKE_DEFAULT",
                lifecycle::makeDefault
        );
    }

    public Mono<ProfileVersionView> retire(
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String reasonCode,
            String idempotencyKey
    ) {
        String reason = retirementReason(reasonCode);
        return versionCommand(
                projectId,
                profileFamilyId,
                version,
                reason,
                idempotencyKey,
                "RETIRE",
                lifecycle::retire
        );
    }

    private Mono<ProfileVersionView> versionCommand(
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String reasonCode,
            String idempotencyKey,
            String operation,
            java.util.function.Function<VersionCommand,
                    Mono<ProfileVersionView>> action
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        if (version < 1) {
            return Mono.error(new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "PROFILE_VERSION_INVALID"
            ));
        }
        String keyHash = idempotencyHash(idempotencyKey);
        String requestFingerprint = fingerprint(
                operation,
                projectId.toString(),
                profileFamilyId.toString(),
                Integer.toString(version),
                reasonCode == null ? "" : reasonCode
        );
        return authorize(projectId, PUSH_QUALITY_PROFILE_PUBLISH)
                .flatMap(identity -> familyExists(
                        projectId,
                        profileFamilyId
                ).then(Mono.defer(() -> action.apply(new VersionCommand(
                        projectId,
                        profileFamilyId,
                        version,
                        reasonCode,
                        keyHash,
                        requestFingerprint,
                        actor(identity),
                        clock.instant()
                )))))
                .switchIfEmpty(Mono.error(new NotFoundException(
                        VERSION_NOT_FOUND
                )));
    }

    private Mono<RequestIdentity> authorize(UUID projectId, String permission) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(permission)
                        .thenReturn(identity));
    }

    private Mono<Void> familyExists(UUID projectId, UUID familyId) {
        return drafts.familyExists(projectId, familyId)
                .filter(Boolean.TRUE::equals)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        FAMILY_NOT_FOUND
                )))
                .then();
    }

    private Mono<ProfileDraft> requireDraft(UUID projectId, UUID draftId) {
        return drafts.findDraft(projectId, draftId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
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

    private static String retirementReason(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "RETIREMENT_REASON_REQUIRED"
            );
        }
        String normalized = value.trim().toUpperCase();
        if (!REASON_CODE.matcher(normalized).matches()) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "RETIREMENT_REASON_INVALID"
            );
        }
        return normalized;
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
        return fingerprint(normalized);
    }

    private static String fingerprint(String... values) {
        try {
            String value = String.join("\n", values);
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            value.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint Push profile lifecycle command",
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
