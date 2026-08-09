package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Resolves a run only from one immutable configurable profile publication. */
@Component
public final class DefaultPushProfileRuntimeSnapshotResolver
        implements PushProfileRuntimeSnapshotResolver {

    private static final String SNAPSHOT_VERSION =
            "push-profile-run-lineage-v1";

    private final PushEvaluatorProfilePublicationPort publications;
    private final PushEvaluatorProfileDefaultPort defaults;

    public DefaultPushProfileRuntimeSnapshotResolver(
            PushEvaluatorProfilePublicationPort publications,
            PushEvaluatorProfileDefaultPort defaults
    ) {
        this.publications = Objects.requireNonNull(
                publications,
                "publications"
        );
        this.defaults = Objects.requireNonNull(defaults, "defaults");
    }

    @Override
    public Mono<ProfileRuntimeSnapshot> resolve(
            UUID projectId,
            PublishedProfile profile,
            String locale,
            SemanticVersionSnapshot runtime,
            Instant capturedAt
    ) {
        Objects.requireNonNull(profile, "profile");
        return selectedPublication(projectId, profile.id(), profile.version())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Configurable evaluator profile publication is required"
                )))
                .flatMap(stored -> resolveConfigurable(
                        projectId, stored, locale, runtime, capturedAt
                ));
    }

    @Override
    public Mono<ProfileRuntimeSnapshot> resolveConfigurable(
            UUID projectId,
            StoredPublication stored,
            String locale,
            SemanticVersionSnapshot runtime,
            Instant capturedAt
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(stored, "publication");
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(capturedAt, "capturedAt");
        String normalizedLocale = locale == null ? "" : locale.trim();
        if (normalizedLocale.isEmpty()) {
            return Mono.error(new IllegalArgumentException(
                    "Profile runtime locale is required"
            ));
        }
        var publication = stored.publication();
        if (!projectId.equals(publication.projectId())
                || !publication.hasStandaloneRuntimeConfiguration()) {
            return Mono.error(new IllegalArgumentException(
                    "Configurable evaluator publication is invalid"
            ));
        }
        var configuration = publication.runtimeConfiguration();
        ProfileRuntimeSnapshot snapshot = new ProfileRuntimeSnapshot(
                SNAPSHOT_VERSION,
                publication.profileId(),
                configuration.profileFamilyId(),
                Math.toIntExact(publication.profileVersion()),
                configuration.profileSchemaVersion(),
                configuration.profileConfigFingerprint(),
                configuration.requestedAiMode(),
                configuration.requestedAiMode(),
                capturedAt,
                configuration.scorePolicy(),
                publication
        );
        return Mono.just(snapshot);
    }

    private Mono<StoredPublication> selectedPublication(
            UUID projectId,
            UUID profileId,
            long profileVersion
    ) {
        Objects.requireNonNull(projectId, "projectId");
        return defaults.findLatest(projectId)
                .flatMap(event -> publications.findById(
                        projectId, event.publicationId()
                ))
                .filter(stored -> profileId.equals(
                        stored.publication().profileId()
                ))
                .filter(stored -> profileVersion
                        == stored.publication().profileVersion())
                .filter(stored -> stored.publication()
                        .hasStandaloneRuntimeConfiguration());
    }

}
