package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSecurityExecution;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionRequest;

/**
 * Durable reservation around the one external J5 effect.
 * A request is frozen before the external call and its handle is recoverable after restart.
 */
public interface SecurityExecutionAttemptRepository {

    Mono<Attempt> reserve(SecurityExecutionRequest request, Instant reservedAt);

    Mono<Attempt> recordHandle(
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle,
        Instant recordedAt
    );

    Mono<Attempt> recordOfficial(
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle,
        AuthoritativeSecurityExecution official,
        Instant recordedAt
    );

    Mono<Attempt> findByHandle(SecurityExecutionHandle handle);

    enum State {
        RESERVED,
        HANDLE_RECORDED,
        OFFICIAL_RECORDED
    }

    record Attempt(
        SecurityExecutionRequest request,
        State state,
        Optional<SecurityExecutionHandle> handle,
        Optional<AuthoritativeSecurityExecution> official,
        Instant createdAt,
        Instant updatedAt
    ) {
        public Attempt {
            request = Objects.requireNonNull(request, "request");
            state = Objects.requireNonNull(state, "state");
            handle = handle == null ? Optional.empty() : handle;
            official = official == null ? Optional.empty() : official;
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
            if (updatedAt.isBefore(createdAt)
                || (state == State.RESERVED && (handle.isPresent() || official.isPresent()))
                || (state == State.HANDLE_RECORDED && (handle.isEmpty() || official.isPresent()))
                || (state == State.OFFICIAL_RECORDED && (handle.isEmpty() || official.isEmpty()))) {
                throw new IllegalArgumentException("J5_EXECUTION_ATTEMPT_SHAPE_INVALID");
            }
        }
    }
}
