package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionAttemptRepository.Attempt;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSecurityExecution;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionRequest;

/**
 * Reserves the external effect before execution, reuses its official handle on replay and
 * always rereads the result from the authoritative runner before returning it to J5.
 */
public final class DurableSecuritySandboxGateway implements SecuritySandboxGateway {

    private final SecurityExecutionAttemptRepository attempts;
    private final SecuritySandboxExecutionPort runner;
    private final Clock clock;

    public DurableSecuritySandboxGateway(
        SecurityExecutionAttemptRepository attempts,
        SecuritySandboxExecutionPort runner,
        Clock clock
    ) {
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.runner = Objects.requireNonNull(runner, "runner");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<SecurityExecutionHandle> start(SecurityExecutionRequest request) {
        SecurityExecutionRequest value = Objects.requireNonNull(request, "request");
        return attempts.reserve(value, now())
            .flatMap(attempt -> attempt.handle().map(Mono::just)
                .orElseGet(() -> startAndRecord(value)))
            .flatMap(handle -> exactHandle(value, handle)
                ? Mono.just(handle)
                : Mono.error(new SecurityException("J5_SANDBOX_HANDLE_BINDING_INVALID")));
    }

    @Override
    public Mono<AuthoritativeSecurityExecution> fetchOfficial(SecurityExecutionHandle handle) {
        SecurityExecutionHandle value = Objects.requireNonNull(handle, "handle");
        return attempts.findByHandle(value)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_SANDBOX_DURABLE_HANDLE_MISSING")))
            .flatMap(attempt -> rereadAndRecord(attempt, value));
    }

    private Mono<SecurityExecutionHandle> startAndRecord(SecurityExecutionRequest request) {
        Mono<SecurityExecutionHandle> started = runner.startIdempotent(request);
        if (started == null) {
            return Mono.error(new IllegalStateException("J5_SANDBOX_RUNNER_INVALID"));
        }
        return started
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "SECURITY_SANDBOX_RUN_NOT_ACCEPTED")))
            .flatMap(handle -> {
                if (!exactHandle(request, handle)) {
                    return Mono.error(new SecurityException(
                        "J5_SANDBOX_HANDLE_BINDING_INVALID"));
                }
                return attempts.recordHandle(request, handle, now())
                    .map(recorded -> recorded.handle().orElseThrow(() ->
                        new IllegalStateException("J5_SANDBOX_HANDLE_NOT_DURABLE")));
            });
    }

    private Mono<AuthoritativeSecurityExecution> rereadAndRecord(
        Attempt attempt,
        SecurityExecutionHandle handle
    ) {
        if (!attempt.handle().filter(handle::equals).isPresent()
            || !exactHandle(attempt.request(), handle)) {
            return Mono.error(new SecurityException("J5_SANDBOX_DURABLE_HANDLE_MISMATCH"));
        }
        Mono<AuthoritativeSecurityExecution> fetched = runner.fetchOfficial(handle);
        if (fetched == null) {
            return Mono.error(new IllegalStateException("J5_SANDBOX_OFFICIAL_READER_INVALID"));
        }
        return fetched
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "SECURITY_OFFICIAL_RECEIPT_MISSING")))
            .flatMap(official -> {
                if (!handle.equals(official.handle())
                    || !attempt.request().binding().equals(official.binding())) {
                    return Mono.error(new SecurityException(
                        "J5_SANDBOX_OFFICIAL_RESULT_BINDING_INVALID"));
                }
                if (attempt.official().isPresent()) {
                    AuthoritativeSecurityExecution durable = attempt.official().orElseThrow();
                    return sameOfficialResult(durable, official)
                        ? Mono.just(durable)
                        : Mono.error(new SecurityException(
                            "J5_SANDBOX_OFFICIAL_RESULT_REPLAY_MISMATCH"));
                }
                return attempts.recordOfficial(
                        attempt.request(), handle, official, now())
                    .map(recorded -> recorded.official().orElseThrow(() ->
                        new IllegalStateException("J5_SANDBOX_OFFICIAL_RESULT_NOT_DURABLE")));
            });
    }

    private boolean sameOfficialResult(
        AuthoritativeSecurityExecution durable,
        AuthoritativeSecurityExecution reread
    ) {
        return durable.handle().equals(reread.handle())
            && durable.binding().equals(reread.binding())
            && durable.executedScenarioIds().equals(reread.executedScenarioIds())
            && durable.scenarioResults().equals(reread.scenarioResults())
            && durable.sastReport().equals(reread.sastReport())
            && durable.outcome() == reread.outcome()
            && durable.resultDigest().equals(reread.resultDigest())
            && durable.evidence().equals(reread.evidence())
            && durable.startedAt().equals(reread.startedAt())
            && durable.finishedAt().equals(reread.finishedAt())
            && !reread.fetchedAt().isBefore(durable.fetchedAt());
    }

    private boolean exactHandle(
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle
    ) {
        return request.binding().bindingHash().equals(handle.requestBindingHash())
            && !handle.acceptedAt().isBefore(request.requestedAt());
    }

    private Instant now() {
        return clock.instant();
    }
}
