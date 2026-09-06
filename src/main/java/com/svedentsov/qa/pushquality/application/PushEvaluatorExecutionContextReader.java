package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;

/**
 * Reads immutable execution authority without publishing, resolving a default,
 * or reconstructing an executable publication from a profile snapshot.
 */
@Service
public final class PushEvaluatorExecutionContextReader {

    public enum Source {EVALUATOR_PUBLICATION, PROFILE_SNAPSHOT}

    /**
     * Internal read model: callers must project only their allowed fields.
     */
    public record Context(
        Source source,
        UUID projectId,
        UUID profileId,
        UUID profileFamilyId,
        long profileVersion,
        String profileFingerprint,
        UUID publicationId,
        UUID snapshotId,
        Publication publication,
        PublicationSnapshot snapshot,
        String unavailableReason
    ) {
        public Context {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileId, "profileId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(profileFingerprint, "profileFingerprint");
        }

        /**
         * Must precede global material/reference reads for an evaluator URL.
         */
        public void requireExactEvaluator(String evaluatorCode, UUID versionId) {
            if (evaluatorCode == null || versionId == null) {
                throw new PushQualityFailure(BAD_REQUEST,
                    "EVALUATOR_EXECUTION_CONTEXT_TARGET_INVALID");
            }
            String code = evaluatorCode.trim().toUpperCase(Locale.ROOT);
            boolean matches = publication != null
                ? publication.bindings().stream().anyMatch(binding ->
                                                           code.equals(binding.evaluatorCode())
                                                           && versionId.equals(binding.evaluatorVersionId()))
                : snapshot != null
                  && snapshot.form().enabledEvaluatorBindings().stream().anyMatch(
                selection -> code.equals(selection.evaluatorCode())
                             && versionId.equals(selection.evaluatorVersionId()))
                  && snapshot.resolvedEvaluators().stream().anyMatch(
                binding -> code.equals(binding.evaluatorCode())
                           && binding.versionBinding() != null
                           && versionId.equals(binding.versionBinding()
                    .evaluatorVersionId()));
            if (!matches) {
                throw new PushQualityFailure(UNPROCESSABLE_ENTITY,
                    "VERSION_NOT_BOUND");
            }
        }
    }

    private final PushProjectScopeAuthorizer authorizer;
    private final PushPermissionPort permissions;
    private final PushRunRepositoryPort profiles;
    private final PushProfilePublicationReadPort profilePublications;
    private final PushEvaluatorProfilePublicationPort evaluatorPublications;

    public PushEvaluatorExecutionContextReader(
        PushProjectScopeAuthorizer authorizer,
        PushPermissionPort permissions,
        PushRunRepositoryPort profiles,
        PushProfilePublicationReadPort profilePublications,
        PushEvaluatorProfilePublicationPort evaluatorPublications
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.profilePublications = Objects.requireNonNull(
            profilePublications,
            "profilePublications"
        );
        this.evaluatorPublications = Objects.requireNonNull(
            evaluatorPublications,
            "evaluatorPublications"
        );
    }

    public Mono<Context> read(
        UUID projectId,
        UUID profileIdOrFamilyId,
        long profileVersion
    ) {
        if (projectId == null || profileIdOrFamilyId == null
            || profileVersion < 1 || profileVersion > Integer.MAX_VALUE) {
            return Mono.error(new PushQualityFailure(BAD_REQUEST,
                "EVALUATOR_EXECUTION_CONTEXT_PROFILE_INVALID"));
        }
        return Mono.defer(() -> authorizer.requireProjectAccess(projectId))
            .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND,
                "EVALUATOR_EXECUTION_CONTEXT_NOT_FOUND")))
            .flatMap(identity -> permissions.require(PROFILE_READ)
                .then(Mono.defer(() -> resolveProfile(
                    projectId, profileIdOrFamilyId, (int) profileVersion))))
            .flatMap(profile -> readPublication(projectId, profile))
            .onErrorMap(IllegalArgumentException.class, error ->
                new PushQualityFailure(UNPROCESSABLE_ENTITY,
                    "EVALUATOR_EXECUTION_CONTEXT_INVALID", error))
            .onErrorMap(IllegalStateException.class, error ->
                new PushQualityFailure(UNPROCESSABLE_ENTITY,
                    "EVALUATOR_EXECUTION_CONTEXT_INVALID", error));
    }

    private Mono<PublishedProfile> resolveProfile(
        UUID projectId, UUID coordinate, int ordinal
    ) {
        return profiles.findPublishedProfile(projectId, coordinate)
            .map(profile -> requireProfile(projectId, coordinate, ordinal,
                null, profile))
            .switchIfEmpty(Mono.defer(() -> profilePublications.findVersion(
                    projectId, coordinate, ordinal)
                .flatMap(version -> resolveFamilyVersion(
                    projectId, coordinate, ordinal, version))))
            .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND,
                "EVALUATOR_EXECUTION_CONTEXT_PROFILE_NOT_FOUND")));
    }

    private Mono<PublishedProfile> resolveFamilyVersion(
        UUID projectId, UUID familyId, int ordinal, ProfileVersion version
    ) {
        if (!familyId.equals(version.profileFamilyId())
            || ordinal != version.version()) {
            return invalidContext();
        }
        return profiles.findPublishedProfile(projectId, version.profileId())
            .map(profile -> {
                PublishedProfile exact = requireProfile(projectId,
                    version.profileId(), ordinal, familyId, profile);
                if (!version.configFingerprint().equals(
                    exact.configFingerprint())) {
                    throw invalidContextFailure();
                }
                return exact;
            });
    }

    private static PublishedProfile requireProfile(
        UUID projectId, UUID profileId, int ordinal, UUID familyId,
        PublishedProfile profile
    ) {
        if (!projectId.equals(profile.projectId())
            || !profileId.equals(profile.id())
            || ordinal != profile.version()
            || familyId != null && !familyId.equals(profile.profileFamilyId())) {
            throw invalidContextFailure();
        }
        return profile;
    }

    private Mono<Context> readPublication(UUID projectId, PublishedProfile profile) {
        // New rows use concrete IDs. Historic family-coordinate publications
        // may be read only after that family + ordinal resolved authoritatively.
        return evaluatorPublications.find(
            projectId,
            profile.id(),
            profile.version()
        )
            .flatMap(stored -> fromPublication(profile, profile.id(), stored))
            .switchIfEmpty(Mono.defer(() -> profile.id().equals(
                profile.profileFamilyId()) ? Mono.empty()
                : evaluatorPublications.find(
                    projectId,
                    profile.profileFamilyId(),
                    profile.version())
                .flatMap(stored -> fromPublication(profile,
                    profile.profileFamilyId(), stored))))
            .switchIfEmpty(Mono.defer(() -> profilePublications.findSnapshot(
                    projectId, profile.id())
                .flatMap(snapshot -> fromSnapshot(profile, snapshot))))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "EVALUATOR_EXECUTION_CONTEXT_PUBLICATION_UNAVAILABLE")));
    }

    private Mono<Context> fromPublication(
        PublishedProfile profile, UUID storedProfileCoordinate,
        StoredPublication stored
    ) {
        Publication publication = stored.publication();
        var runtime = publication.runtimeConfiguration();
        if (!profile.projectId().equals(publication.projectId())
            || !storedProfileCoordinate.equals(publication.profileId())
            || profile.version() != publication.profileVersion()
            || !profile.profileFamilyId().equals(runtime.profileFamilyId())
            || !profile.configFingerprint().equals(runtime.profileConfigFingerprint())
            || !profile.profileSchemaVersion().equals(runtime.profileSchemaVersion())
            || !profile.requestedAiMode().equals(runtime.requestedAiMode())
            || !Objects.equals(profile.scorePolicy(), runtime.scorePolicy())) {
            return invalidContext();
        }
        return Mono.just(new Context(Source.EVALUATOR_PUBLICATION,
            profile.projectId(), profile.id(), profile.profileFamilyId(),
            profile.version(), runtime.profileConfigFingerprint(), stored.id(),
            null, publication, null,
            publication.hasStandaloneRuntimeConfiguration() ? null
                : "EVALUATOR_PUBLICATION_PROMPT_LINEAGE_UNAVAILABLE"));
    }

    private Mono<Context> fromSnapshot(
        PublishedProfile profile, PublicationSnapshot snapshot
    ) {
        if (!profile.configFingerprint().equals(snapshot.snapshotFingerprint())
            || !profile.profileSchemaVersion().equals(snapshot.profileSchemaVersion())) {
            return invalidContext();
        }
        return Mono.just(new Context(Source.PROFILE_SNAPSHOT,
            profile.projectId(), profile.id(), profile.profileFamilyId(),
            profile.version(), snapshot.snapshotFingerprint(), null, null,
            null, snapshot, "PROFILE_SNAPSHOT_EXECUTION_LINEAGE_UNAVAILABLE"));
    }

    private static <T> Mono<T> invalidContext() {
        return Mono.error(invalidContextFailure());
    }

    private static PushQualityFailure invalidContextFailure() {
        return new PushQualityFailure(UNPROCESSABLE_ENTITY,
            "EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
    }
}
