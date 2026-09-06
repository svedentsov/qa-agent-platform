package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.*;

/**
 * Authorization and exact-snapshot coordinator for profile lifecycle.
 */
@Service
public class PushProfilePublicationLifecycleService {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushProfilePublicationLifecycleService.class
    );

    private static final Pattern DRAFT_ETAG = Pattern.compile(
        "\"push-profile-draft-v1-([1-9][0-9]*)\""
    );
    private static final Pattern REASON_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{0,99}"
    );
    private static final String DRAFT_NOT_FOUND =
        "PROFILE_DRAFT_NOT_FOUND";
    private static final String VERSION_NOT_FOUND =
        "PROFILE_VERSION_NOT_FOUND";

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PushPermissionPort permissions;
    private final PushProfileDraftPort drafts;
    private final PushProfilePublicationReadPort publicationReads;
    private final PushProfilePublicationCommandPort publicationCommands;
    private final PushProfilePublicationCompiler compiler;
    private final PushEvaluatorVersionBindingResolver evaluatorVersions;
    private final PushEvaluatorProfilePublicationService
        evaluatorPublications;
    private final PushEvaluatorProfileDefaultService evaluatorDefaults;
    private final Clock clock;

    public PushProfilePublicationLifecycleService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushProfileDraftPort drafts,
        PushProfilePublicationReadPort publicationReads,
        PushProfilePublicationCommandPort publicationCommands,
        PushProfilePublicationCompiler compiler,
        PushEvaluatorVersionBindingResolver evaluatorVersions,
        PushEvaluatorProfilePublicationService evaluatorPublications,
        PushEvaluatorProfileDefaultService evaluatorDefaults,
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
        this.publicationReads = Objects.requireNonNull(
            publicationReads,
            "publicationReads"
        );
        this.publicationCommands = Objects.requireNonNull(
            publicationCommands,
            "publicationCommands"
        );
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.evaluatorVersions = Objects.requireNonNull(
            evaluatorVersions,
            "evaluatorVersions"
        );
        this.evaluatorPublications = Objects.requireNonNull(
            evaluatorPublications,
            "evaluatorPublications"
        );
        this.evaluatorDefaults = Objects.requireNonNull(
            evaluatorDefaults,
            "evaluatorDefaults"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Flux<ProfileFamilySummary> families(
        UUID projectId,
        int limit,
        int offset
    ) {
        PushProfilePageWindow page = new PushProfilePageWindow(limit, offset);
        return authorize(projectId, PROFILE_READ)
            .thenMany(publicationReads.listFamilies(projectId, page));
    }

    public Flux<ProfileVersion> versions(
        UUID projectId,
        UUID profileFamilyId,
        int limit,
        int offset
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        PushProfilePageWindow page = new PushProfilePageWindow(limit, offset);
        return authorize(projectId, PROFILE_READ)
            .thenMany(publicationReads.listVersions(
                projectId,
                profileFamilyId,
                page
            ));
    }

    public Mono<ProfileVersionDetail> version(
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
        return authorize(projectId, PROFILE_READ)
            .then(publicationReads.findVersion(
                projectId,
                profileFamilyId,
                version
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                VERSION_NOT_FOUND
            )))
            .flatMap(found -> publicationReads.findSnapshot(
                    projectId,
                    found.profileId()
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Profile publication snapshot is missing"
                )))
                .map(snapshot -> new ProfileVersionDetail(
                    found,
                    snapshot.form(),
                    snapshot.formFingerprint()
                )));
    }

    @Transactional
    public Mono<ProfileVersion> publish(
        UUID projectId,
        UUID draftId,
        String ifMatch,
        String idempotencyKey
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long expectedRevision = revision(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        return authorizePublish(projectId)
            .flatMap(identity -> requireDraft(projectId, draftId)
                .flatMap(draft -> {
                    if (draft.revision() != expectedRevision) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.PRECONDITION_FAILED,
                            "PROFILE_DRAFT_VERSION_CONFLICT"
                        ));
                    }
                    var requestedBindings = draft.form()
                        .enabledEvaluatorBindings().stream()
                        .map(selection -> new
                            PushEvaluatorProfileBindingResolver
                                .RequestedBinding(
                            selection.evaluatorCode(),
                            selection
                                .evaluatorVersionId(),
                            java.util.Map.of(),
                            selection.referenceBindings(),
                            selection.referenceEntryBindings()
                        ))
                        .toList();
                    return evaluatorVersions.resolve(
                        projectId,
                        draft,
                        actor(identity)
                    ).map(versions -> compiler.compile(
                        draft,
                        versions
                    )).onErrorMap(
                        IllegalStateException.class,
                        error -> invalidGlobalPublicationStage(
                            "PROFILE_GLOBAL_BINDING_RESOLUTION_INVALID",
                            error
                        )
                    ).flatMap(snapshot -> publicationCommands.publish(
                            new PublishProfileCommand(
                                projectId,
                                draftId,
                                expectedRevision,
                                snapshot,
                                keyHash,
                                PushProfilePublicationCompiler
                                    .fingerprint(
                                        "PUBLISH_PROFILE",
                                        projectId.toString(),
                                        draftId.toString(),
                                        Long.toString(
                                            expectedRevision
                                        ),
                                        snapshot
                                            .snapshotFingerprint()
                                    ),
                                actor(identity),
                                clock.instant()
                            )
                        ).onErrorMap(
                            IllegalStateException.class,
                            error -> invalidGlobalPublicationStage(
                                "PROFILE_GLOBAL_SNAPSHOT_PERSISTENCE_INVALID",
                                error
                            )
                        )
                    ).flatMap(version -> evaluatorPublications
                        .publishBindings(
                            projectId,
                            version.profileId(),
                            version.version(),
                            requestedBindings
                        )
                        .onErrorMap(
                            IllegalStateException.class,
                            error -> invalidGlobalPublicationStage(
                                "PROFILE_GLOBAL_EVALUATOR_PUBLICATION_INVALID",
                                error
                            )
                        )
                        .thenReturn(version));
                }));
    }

    @Transactional
    public Mono<ProfileVersion> publishExactSuccessorAndMakeDefault(
        UUID projectId,
        UUID draftId,
        String ifMatch,
        String idempotencyKey,
        UUID expectedSourceProfileId,
        int expectedSourceVersion,
        String expectedSourceSnapshotDigest,
        boolean expectedSourceDefault,
        int expectedTargetVersion,
        int expectedActiveEvaluatorCount,
        String expectedActiveEvaluatorCatalogDigest,
        List<ExpectedEvaluatorHeadInput> expectedActiveEvaluatorHeads
    ) {
        Objects.requireNonNull(draftId, "draftId");
        if (!expectedSourceDefault) {
            return Mono.error(new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PROFILE_EXACT_SUCCESSOR_DEFAULT_SOURCE_REQUIRED"
            ));
        }
        long expectedRevision = revision(ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        final List<ExpectedEvaluatorHead> heads;
        try {
            heads = List.copyOf(Objects.requireNonNull(
                expectedActiveEvaluatorHeads,
                "expectedActiveEvaluatorHeads"
            )).stream().map(head -> new ExpectedEvaluatorHead(
                head.evaluatorCode(),
                head.evaluatorVersionId(),
                head.policyVersion()
            )).sorted(java.util.Comparator.comparing(
                ExpectedEvaluatorHead::evaluatorCode
            )).toList();
        } catch (IllegalArgumentException | NullPointerException error) {
            return Mono.error(new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PROFILE_EXACT_SUCCESSOR_REQUEST_INVALID",
                error
            ));
        }
        return authorizePublish(projectId)
            .flatMap(identity -> requireDraft(projectId, draftId)
                .flatMap(draft -> {
                    if (draft.revision() != expectedRevision) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.PRECONDITION_FAILED,
                            "PROFILE_DRAFT_VERSION_CONFLICT"
                        ));
                    }
                    var requestedBindings = draft.form()
                        .enabledEvaluatorBindings().stream()
                        .map(selection -> new
                            PushEvaluatorProfileBindingResolver
                                .RequestedBinding(
                            selection.evaluatorCode(),
                            selection.evaluatorVersionId(),
                            java.util.Map.of(),
                            selection.referenceBindings(),
                            selection.referenceEntryBindings()
                        ))
                        .toList();
                    return evaluatorVersions.resolve(
                        projectId,
                        draft,
                        actor(identity)
                    ).map(versions -> compiler.compile(
                        draft,
                        versions
                    )).onErrorMap(
                        IllegalStateException.class,
                        error -> invalidGlobalPublicationStage(
                            "PROFILE_GLOBAL_BINDING_RESOLUTION_INVALID",
                            error
                        )
                    ).flatMap(snapshot -> {
                        final PublishExactSuccessorCommand command;
                        try {
                            command = new PublishExactSuccessorCommand(
                                projectId,
                                draftId,
                                expectedRevision,
                                snapshot,
                                expectedSourceProfileId,
                                expectedSourceVersion,
                                expectedSourceSnapshotDigest,
                                expectedSourceDefault,
                                expectedTargetVersion,
                                expectedActiveEvaluatorCount,
                                expectedActiveEvaluatorCatalogDigest,
                                heads,
                                keyHash,
                                PushProfilePublicationCompiler.fingerprint(
                                    "PUBLISH_EXACT_SUCCESSOR_AND_DEFAULT",
                                    projectId.toString(),
                                    draftId.toString(),
                                    Long.toString(expectedRevision),
                                    String.valueOf(expectedSourceProfileId),
                                    Integer.toString(expectedSourceVersion),
                                    String.valueOf(
                                        expectedSourceSnapshotDigest
                                    ),
                                    Boolean.toString(
                                        expectedSourceDefault
                                    ),
                                    Integer.toString(expectedTargetVersion),
                                    Integer.toString(
                                        expectedActiveEvaluatorCount
                                    ),
                                    String.valueOf(
                                        expectedActiveEvaluatorCatalogDigest
                                    ),
                                    exactEvaluatorHeadsFingerprint(heads),
                                    snapshot.snapshotFingerprint()
                                ),
                                actor(identity),
                                clock.instant()
                            );
                        } catch (IllegalArgumentException
                                 | NullPointerException error) {
                            return Mono.error(new PushQualityFailure(
                                FailureKind.BAD_REQUEST,
                                "PROFILE_EXACT_SUCCESSOR_REQUEST_INVALID",
                                error
                            ));
                        }
                        return publicationCommands
                            .publishExactSuccessorAndMakeDefault(command)
                            .onErrorMap(
                                IllegalStateException.class,
                                error -> invalidGlobalPublicationStage(
                                    "PROFILE_GLOBAL_SNAPSHOT_PERSISTENCE_INVALID",
                                    error
                                )
                            );
                    }).flatMap(version -> evaluatorPublications
                        .publishBindings(
                            projectId,
                            version.profileId(),
                            version.version(),
                            requestedBindings
                        )
                        .onErrorMap(
                            IllegalStateException.class,
                            error -> invalidGlobalPublicationStage(
                                "PROFILE_GLOBAL_EVALUATOR_PUBLICATION_INVALID",
                                error
                            )
                        )
                        .then(evaluatorDefaults.selectIfNeeded(
                            projectId,
                            version.profileId(),
                            version.version()
                        ))
                        .thenReturn(version));
                }));
    }

    private static PushQualityFailure invalidGlobalPublicationStage(
        String code,
        IllegalStateException error
    ) {
        String diagnosticCode = code;
        String message = error.getMessage();
        if (message != null && message.startsWith(
            "Compiled profile snapshot cannot survive JSON storage: "
        )) {
            String failure = message.substring(
                message.lastIndexOf(':') + 1
            ).trim();
            if (failure.matches("[A-Z][A-Z0-9_]{0,99}")) {
                diagnosticCode = code + '_' + failure;
            }
        }
        LOGGER.warn(
            "Global profile publication failed at stage {}: {}",
            diagnosticCode,
            error.getMessage(),
            error
        );
        return new PushQualityFailure(
            FailureKind.UNPROCESSABLE_ENTITY,
            diagnosticCode,
            error
        );
    }

    private static String exactEvaluatorHeadsFingerprint(
        List<ExpectedEvaluatorHead> heads
    ) {
        return PushProfilePublicationCompiler.fingerprint(
            heads.stream()
                .sorted(java.util.Comparator.comparing(
                    ExpectedEvaluatorHead::evaluatorCode
                ))
                .flatMap(head -> java.util.stream.Stream.of(
                    head.evaluatorCode(),
                    head.evaluatorVersionId().toString(),
                    head.policyVersion()
                ))
                .toArray(String[]::new)
        );
    }

    @Transactional
    public Mono<ProfileVersion> makeDefault(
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
            "MAKE_PROFILE_DEFAULT",
            publicationCommands::makeDefault
        ).flatMap(selected -> evaluatorDefaults.select(
                projectId,
                selected.profileId(),
                selected.version()
            )
            .thenReturn(selected));
    }

    public Mono<ProfileVersion> retire(
        UUID projectId,
        UUID profileFamilyId,
        int version,
        String reasonCode,
        String idempotencyKey
    ) {
        return versionCommand(
            projectId,
            profileFamilyId,
            version,
            retirementReason(reasonCode),
            idempotencyKey,
            "RETIRE_PROFILE",
            publicationCommands::retire
        );
    }

    @Transactional
    public Mono<Void> removeFamily(
        UUID projectId,
        UUID profileFamilyId,
        String idempotencyKey
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        String keyHash = idempotencyHash(idempotencyKey);
        String requestFingerprint = PushProfilePublicationCompiler.fingerprint(
            "REMOVE_PROFILE_FAMILY",
            projectId.toString(),
            profileFamilyId.toString()
        );
        return authorize(projectId, PROFILE_EDIT)
            .flatMap(identity -> publicationCommands.removeFamily(
                new RemoveFamilyCommand(
                    projectId,
                    profileFamilyId,
                    keyHash,
                    requestFingerprint,
                    actor(identity),
                    clock.instant()
                )
            ));
    }

    private Mono<ProfileVersion> versionCommand(
        UUID projectId,
        UUID profileFamilyId,
        int version,
        String reasonCode,
        String idempotencyKey,
        String operation,
        java.util.function.Function<VersionCommand,
            Mono<ProfileVersion>> action
    ) {
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        if (version < 1) {
            return Mono.error(new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PROFILE_VERSION_INVALID"
            ));
        }
        String keyHash = idempotencyHash(idempotencyKey);
        String requestFingerprint = PushProfilePublicationCompiler
            .fingerprint(
                operation,
                projectId.toString(),
                profileFamilyId.toString(),
                Integer.toString(version),
                reasonCode == null ? "" : reasonCode
            );
        return authorize(projectId, PROFILE_PUBLISH)
            .flatMap(identity -> action.apply(new VersionCommand(
                projectId,
                profileFamilyId,
                version,
                reasonCode,
                keyHash,
                requestFingerprint,
                actor(identity),
                clock.instant()
            )))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                VERSION_NOT_FOUND
            )));
    }

    private Mono<PushActor> authorize(
        UUID projectId,
        String permission
    ) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission)
                .thenReturn(identity));
    }

    private Mono<PushActor> authorizePublish(UUID projectId) {
        return authorize(projectId, PROFILE_PUBLISH);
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

    private static String retirementReason(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PROFILE_RETIREMENT_REASON_REQUIRED"
            );
        }
        String normalized = value.trim().toUpperCase();
        if (!REASON_CODE.matcher(normalized).matches()) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PROFILE_RETIREMENT_REASON_INVALID"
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

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username().orElse(null) != null
            && !identity.username().orElse(null).isBlank()) {
            return identity.username().orElse(null).trim();
        }
        return "unknown";
    }

    public record ExpectedEvaluatorHeadInput(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String policyVersion
    ) {
    }
}
