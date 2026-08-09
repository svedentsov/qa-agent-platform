package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort
        .StoredPublication;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_PUBLISH;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;

/**
 * Authorizes and persists an exact evaluator evaluator plan.  The resulting row is
 * append-only: replaying the same publication is allowed by the port, while a
 * different publication for the same profile version is rejected.
 */
@Service
public final class PushEvaluatorProfilePublicationService {

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorProfilePublicationCompiler compiler;
    private final PushEvaluatorProfileBindingResolver bindings;
    private final PushEvaluatorPromptLineageCompiler evaluatorPrompts;
    private final PushRunRepositoryPort profiles;
    private final PushProfilePublicationLifecyclePort profileLifecycle;
    private final PushEvaluatorProfilePublicationPort publications;
    private final Clock clock;

    @Autowired
    public PushEvaluatorProfilePublicationService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushEvaluatorProfilePublicationCompiler compiler,
            PushEvaluatorProfileBindingResolver bindings,
            PushEvaluatorPromptLineageCompiler evaluatorPrompts,
            PushRunRepositoryPort profiles,
            PushProfilePublicationLifecyclePort profileLifecycle,
            PushEvaluatorProfilePublicationPort publications,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer, "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.evaluatorPrompts = Objects.requireNonNull(
                evaluatorPrompts,
                "evaluatorPrompts"
        );
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.profileLifecycle = Objects.requireNonNull(
                profileLifecycle, "profileLifecycle"
        );
        this.publications = Objects.requireNonNull(publications, "publications");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Publishes exact evaluator-version pins from the profile snapshot. */
    public Mono<StoredPublication> publishBindings(
            UUID projectId,
            UUID profileId,
            long profileVersion,
            List<PushEvaluatorProfileBindingResolver.RequestedBinding>
                    requestedBindings
    ) {
        requireProfile(profileId, profileVersion);
        if (requestedBindings == null || requestedBindings.isEmpty()) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROFILE_EVALUATOR_EVALUATORS_REQUIRED"
            ));
        }
        return authorize(projectId, PUSH_QUALITY_PROFILE_PUBLISH)
                .switchIfEmpty(missingPublicationStage(
                        "PROFILE_V1_AUTHORIZATION_CONTEXT_NOT_FOUND"
                ))
                .flatMap(identity -> bindings.resolveRequested(
                                projectId, List.copyOf(requestedBindings)
                        )
                        .onErrorMap(
                                IllegalArgumentException.class,
                                error -> invalidPublicationStage(
                                        "PROFILE_V1_EVALUATOR_BINDINGS_INVALID",
                                        error
                                )
                        )
                        .switchIfEmpty(missingPublicationStage(
                                "PROFILE_V1_EVALUATOR_BINDINGS_NOT_FOUND"
                        ))
                        .flatMap(resolved -> compile(
                                        projectId,
                                        profileId,
                                        profileVersion,
                                        resolved
                                )
                                .onErrorMap(
                                        IllegalArgumentException.class,
                                        error -> invalidPublicationStage(
                                                "PROFILE_V1_RUNTIME_CONFIGURATION_INVALID",
                                                error
                                        )
                                )
                                .switchIfEmpty(missingPublicationStage(
                                        "PROFILE_V1_RUNTIME_SOURCE_NOT_FOUND"
                                )))
                        .flatMap(publication -> publications.append(
                                        publication, actor(identity)
                                )
                                .switchIfEmpty(missingPublicationStage(
                                "PROFILE_V1_PUBLICATION_NOT_STORED"
                                ))));
    }

    private static <T> Mono<T> missingPublicationStage(String code) {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                code
        ));
    }

    private static PushQualityFailure invalidPublicationStage(
            String code,
            IllegalArgumentException error
    ) {
        return new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                code,
                error
        );
    }

    private Mono<com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication> compile(
            UUID projectId,
            UUID profileId,
            long profileVersion,
            List<com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorProfileContracts.EvaluatorBinding> resolved
    ) {
        return findPublishedProfile(projectId, profileId, profileVersion)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "PROFILE_EVALUATOR_RUNTIME_SOURCE_NOT_FOUND"
                )))
                .flatMap(profile -> compile(
                        projectId,
                        profileId,
                        profileVersion,
                        resolved,
                        profile
                ));
    }

    private Mono<com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication> compile(
            UUID projectId,
            UUID profileId,
            long profileVersion,
            List<com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorProfileContracts.EvaluatorBinding> resolved,
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                    .PublishedProfile profile
    ) {
        if (profile.version() != profileVersion) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                    "PROFILE_EVALUATOR_PROFILE_VERSION_MISMATCH"
            ));
        }
        try {
            RuntimeConfiguration runtime = RuntimeConfiguration.from(profile);
            return evaluatorPrompts.capture(projectId, resolved)
                    .map(runtime::withEvaluatorPromptLineage)
                    .defaultIfEmpty(runtime)
                    .map(pinned -> compiler.compileBindings(
                            projectId,
                            profileId,
                            profileVersion,
                            resolved,
                            pinned,
                            clock.instant()
                    ));
        } catch (IllegalArgumentException error) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                    "PROFILE_EVALUATOR_RUNTIME_CONFIGURATION_INVALID",
                    error
            ));
        }
    }

    public Mono<StoredPublication> find(
            UUID projectId,
            UUID profileId,
            long profileVersion
    ) {
        requireProfile(profileId, profileVersion);
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .then(publications.find(projectId, profileId, profileVersion))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.NOT_FOUND,
                        "PROFILE_EVALUATOR_PUBLICATION_NOT_FOUND"
                )));
    }

    /**
     * Existing V1 clients pass the concrete immutable profile-version ID,
     * while profile workspace URLs identify the profile family plus its
     * version number. Accept both representations and always resolve the
     * concrete runtime profile before compiling the publication.
     */
    private Mono<com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
            .PublishedProfile> findPublishedProfile(
            UUID projectId,
            UUID profileFamilyId,
            long profileVersion
    ) {
        final int exactVersion;
        try {
            exactVersion = Math.toIntExact(profileVersion);
        } catch (ArithmeticException error) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROFILE_EVALUATOR_VERSION_INVALID",
                    error
            ));
        }
        Mono<com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                .PublishedProfile> resolvedByFamily = profileLifecycle
                .findVersion(projectId, profileFamilyId, exactVersion)
                .flatMap(version -> profiles.findPublishedProfile(
                        projectId, version.profileId()
                ));
        return profiles.findPublishedProfile(projectId, profileFamilyId)
                .switchIfEmpty(resolvedByFamily)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "PROFILE_V1_PROFILE_VERSION_NOT_FOUND"
                )));
    }

    private Mono<RequestIdentity> authorize(UUID projectId, String permission) {
        if (projectId == null) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROJECT_ID_REQUIRED"
            ));
        }
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(permission)
                        .thenReturn(identity));
    }

    private static void requireProfile(UUID profileId, long profileVersion) {
        if (profileId == null) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROFILE_EVALUATOR_ID_REQUIRED"
            );
        }
        if (profileVersion < 1) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROFILE_EVALUATOR_VERSION_INVALID"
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
