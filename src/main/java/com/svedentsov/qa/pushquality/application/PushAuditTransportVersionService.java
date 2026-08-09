package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind.CONFLICT;

/**
 * Fail-closed path-version boundary for audit resources.
 *
 * <p>Persisted historical transport markers are normalized to V1 so reloads,
 * deep links and derived runs never require a separate public route. The
 * immutable profile is checked again when an evaluation starts.</p>
 */
@Service
public final class PushAuditTransportVersionService {

    private static final String RUN_NOT_FOUND = "Evaluation run not found";

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;

    public PushAuditTransportVersionService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.runs = Objects.requireNonNull(runs, "runs");
    }

    public Mono<Void> requireRun(UUID runId, ApiVersion expected) {
        return authorizedRun(runId)
                .flatMap(run -> version(run)
                        .flatMap(actual -> require(expected, actual)));
    }

    public Mono<Void> requireStart(
            UUID runId,
            UUID profileId,
            ApiVersion expected
    ) {
        if (profileId == null) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "EVALUATION_PROFILE_REQUIRED"
            ));
        }
        return authorizedRun(runId).flatMap(run -> version(run)
                .flatMap(actual -> require(expected, actual))
                .then(runs.findPublishedProfile(
                        run.projectId(),
                        profileId
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "EVALUATION_PROFILE_NOT_FOUND"
                )))
                .flatMap(profile -> require(expected, version(profile))));
    }

    public Flux<EvaluationProfileOption> profiles(
            UUID projectId,
            Flux<EvaluationProfileOption> source,
            ApiVersion expected
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(expected, "expected");
        return source.filterWhen(option -> runs.findPublishedProfile(
                        projectId,
                        option.id()
                )
                .map(profile -> version(profile) == expected)
                .defaultIfEmpty(false));
    }

    private Mono<Run> authorizedRun(UUID runId) {
        if (runId == null) {
            return Mono.error(new NotFoundException(RUN_NOT_FOUND));
        }
        return runs.findById(runId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        RUN_NOT_FOUND
                )))
                .flatMap(run -> authorizer.requireProjectAccess(
                                run.projectId()
                        )
                        .thenReturn(run));
    }

    private Mono<ApiVersion> version(Run run) {
        return runs.findAuditApiVersion(run.projectId(), run.id())
                .map(PushAuditTransportVersionService::parseVersion)
                .switchIfEmpty(inferLegacyVersion(run));
    }

    private Mono<ApiVersion> inferLegacyVersion(Run run) {
        if (run.profileId() == null) {
            return Mono.just(ApiVersion.V1);
        }
        return runs.findPublishedProfile(run.projectId(), run.profileId())
                .map(PushAuditTransportVersionService::version)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        RUN_NOT_FOUND
                )));
    }

    private static ApiVersion parseVersion(String value) {
        try {
            return ApiVersion.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new IllegalStateException(
                    "Stored Push audit API version is invalid",
                    error
            );
        }
    }

    private static ApiVersion version(PublishedProfile profile) {
        return ApiVersion.V1;
    }

    private static Mono<Void> require(
            ApiVersion expected,
            ApiVersion actual
    ) {
        if (actual == expected) {
            return Mono.empty();
        }
        return Mono.error(new PushQualityFailure(CONFLICT, "UPGRADE_REQUIRED"));
    }

    public enum ApiVersion {
        V1
    }
}
