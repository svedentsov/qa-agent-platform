package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultPort.DefaultEvent;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_PUBLISH;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;

/**
 * Explicit selection of the current evaluator default without mutating legacy defaults.
 */
@Service
public final class PushEvaluatorProfileDefaultService {

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PushPermissionPort permissions;
    private final PushEvaluatorProfilePublicationPort publications;
    private final PushEvaluatorProfileDefaultPort defaults;
    private final Clock clock;

    public PushEvaluatorProfileDefaultService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushEvaluatorProfilePublicationPort publications,
        PushEvaluatorProfileDefaultPort defaults,
        Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(projectAuthorizer, "projectAuthorizer");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.publications = Objects.requireNonNull(publications, "publications");
        this.defaults = Objects.requireNonNull(defaults, "defaults");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<DefaultSelection> select(
        UUID projectId,
        UUID profileId,
        long profileVersion
    ) {
        return select(projectId, profileId, profileVersion, false);
    }

    public Mono<DefaultSelection> selectIfNeeded(
        UUID projectId,
        UUID profileId,
        long profileVersion
    ) {
        return select(projectId, profileId, profileVersion, true);
    }

    private Mono<DefaultSelection> select(
        UUID projectId,
        UUID profileId,
        long profileVersion,
        boolean idempotent
    ) {
        if (profileId == null || profileVersion < 1) {
            return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PROFILE_EVALUATOR_DEFAULT_TARGET_INVALID"
            ));
        }
        return authorize(projectId, PROFILE_PUBLISH)
            .flatMap(identity -> publications.find(projectId, profileId, profileVersion)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.NOT_FOUND,
                    "PROFILE_EVALUATOR_PUBLICATION_NOT_FOUND"
                )))
                .flatMap(this::requireStandalone)
                .flatMap(publication -> (idempotent
                    ? defaults.appendIfChanged(
                    projectId,
                    publication.id(),
                    actor(identity),
                    clock.instant()
                )
                    : defaults.append(
                    projectId,
                    publication.id(),
                    actor(identity),
                    clock.instant()
                )).map(event -> new DefaultSelection(
                    event,
                    publication
                ))));
    }

    public Mono<DefaultSelection> current(UUID projectId) {
        return authorize(projectId, PROFILE_READ)
            .then(defaults.findLatest(projectId))
            .flatMap(event -> publications.findById(projectId, event.publicationId())
                .flatMap(this::requireStandalone)
                .map(publication -> new DefaultSelection(event, publication)))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PROFILE_EVALUATOR_DEFAULT_NOT_FOUND"
            )));
    }

    private Mono<StoredPublication> requireStandalone(
        StoredPublication publication
    ) {
        if (publication.publication().hasStandaloneRuntimeConfiguration()) {
            return Mono.just(publication);
        }
        return Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
            "PROFILE_EVALUATOR_RUNTIME_CONFIGURATION_REQUIRED"
        ));
    }

    private Mono<PushActor> authorize(UUID projectId, String permission) {
        if (projectId == null) {
            return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST, "PROJECT_ID_REQUIRED"
            ));
        }
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission).thenReturn(identity));
    }

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) return identity.userId().trim();
        if (identity.username().orElse(null) != null && !identity.username().orElse(null).isBlank())
            return identity.username().orElse(null).trim();
        return "unknown";
    }

    public record DefaultSelection(DefaultEvent event, StoredPublication publication) {
        public DefaultSelection {
            Objects.requireNonNull(event, "event");
            Objects.requireNonNull(publication, "publication");
        }
    }
}
