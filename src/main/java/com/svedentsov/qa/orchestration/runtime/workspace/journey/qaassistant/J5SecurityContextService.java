package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.ApiRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.ArtifactCoordinates;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.InputMode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.PreparedSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.SourceView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityContextProfileCatalog;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityContextProfileCatalog.ProfileView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.DataScope;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Prepares the complete J5 input without accepting any runner or environment coordinate. */
@Service
public final class J5SecurityContextService {

    private final J5SecurityContextRepository repository;
    private final J5SecurityContextProfileCatalog profiles;
    private final J5SecurityContextCanonicalizer canonicalizer;
    private final SecurityContextAccessor securityContext;
    private final OrchestrationIdSource ids;
    private final Clock clock;

    public J5SecurityContextService(
            J5SecurityContextRepository repository,
            J5SecurityContextProfileCatalog profiles,
            J5SecurityContextCanonicalizer canonicalizer,
            SecurityContextAccessor securityContext,
            OrchestrationIdSource ids,
            Clock clock
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.canonicalizer = Objects.requireNonNull(canonicalizer, "canonicalizer");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.ids = Objects.requireNonNull(ids, "ids");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<List<ProfileView>> profiles(AssistantScope scope) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        return Mono.fromSupplier(() -> profiles.available(
                dataScope(exactScope), exactScope.projectId(), clock.instant()));
    }

    public Mono<List<SourceView>> sources(AssistantScope scope) {
        return repository.sources(Objects.requireNonNull(scope, "scope"))
                .collectList();
    }

    public Mono<CaptureView> create(AssistantScope scope, ApiRequest request) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        ApiRequest value = Objects.requireNonNull(request, "request");
        Instant now = clock.instant();
        J5SecurityContextProfileCatalog.PreparedProfile profile = profiles.resolve(
                value.profileId(), dataScope(exactScope), exactScope.projectId(), now,
                value.mode() == InputMode.INLINE);
        Mono<PreparedSource> prepared = value.mode() == InputMode.INLINE
                ? Mono.fromSupplier(() -> canonicalizer.inline(value.inlineInput(), now))
                : repository.source(exactScope, value.sourceId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J5_CONTEXT_STORED_SOURCE_NOT_FOUND")))
                .map(canonicalizer::stored);
        return trustedActor().flatMap(actor -> prepared.flatMap(source -> {
            if (source.observedAt().isAfter(now)) {
                return Mono.error(new SecurityException("J5_CONTEXT_SOURCE_FROM_FUTURE"));
            }
            return repository.create(command(
                    exactScope, value, profile, source, actor));
        }));
    }

    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return repository.find(
                Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    private CreateCommand command(
            AssistantScope scope,
            ApiRequest request,
            J5SecurityContextProfileCatalog.PreparedProfile profile,
            PreparedSource source,
            String actor
    ) {
        return new CreateCommand(
                ids.next("j5-context-capture"),
                ids.next("j5-context-run"),
                coordinates("openapi"), coordinates("code"),
                coordinates("policy"), coordinates("environment"),
                scope,
                profile.view().profileId(), profile.view().label(),
                profile.view().inlineInputAllowed(), request.mode(),
                request.sourceId(), source,
                profile.environmentPayload(), profile.environmentHash(),
                actor, request.idempotencyKey());
    }

    private ArtifactCoordinates coordinates(String kind) {
        return new ArtifactCoordinates(
                ids.next("j5-context-" + kind + "-step"),
                ids.next("j5-context-" + kind + "-task"),
                ids.next("j5-context-" + kind + "-artifact"),
                ids.next("j5-context-" + kind + "-receipt"),
                ids.next("j5-context-" + kind + "-evidence"));
    }

    private DataScope dataScope(AssistantScope scope) {
        return new DataScope(
                scope.tenantId(), scope.projectId().toString(), scope.workspaceId());
    }

    private Mono<String> trustedActor() {
        return securityContext.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = hasText(identity.userId())
                            ? identity.userId() : identity.username();
                    return hasText(actor) ? Mono.just(actor.strip()) : Mono.empty();
                })
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "QA_ASSISTANT_TRUSTED_J5_CONTEXT_ACTOR_REQUIRED")));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
