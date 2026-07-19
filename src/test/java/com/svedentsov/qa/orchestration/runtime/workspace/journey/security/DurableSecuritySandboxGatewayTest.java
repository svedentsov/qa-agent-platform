package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionAttemptRepository.Attempt;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionAttemptRepository.State;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSecurityExecution;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionRequest;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DurableSecuritySandboxGatewayTest {

    @Test
    void reservesBeforeStartRecoversHandleAndRereadsOfficialResultOnReplay() {
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(
            SecurityJourneyTestFixtures.approved(false));
        InMemoryAttempts attempts = new InMemoryAttempts();
        FakeRunner runner = new FakeRunner(request);
        DurableSecuritySandboxGateway gateway = new DurableSecuritySandboxGateway(
            attempts, runner, Clock.fixed(
                SecurityJourneyTestFixtures.NOW.plusSeconds(20), ZoneOffset.UTC));

        SecurityExecutionHandle firstHandle = gateway.start(request).block();
        SecurityExecutionHandle replayHandle = gateway.start(request).block();
        AuthoritativeSecurityExecution firstOfficial = gateway.fetchOfficial(firstHandle).block();
        AuthoritativeSecurityExecution replayOfficial = gateway.fetchOfficial(firstHandle).block();

        assertEquals(firstHandle, replayHandle);
        assertEquals(firstOfficial, replayOfficial);
        assertEquals(1, runner.starts.get());
        assertEquals(2, runner.officialReads.get());
        assertEquals(State.OFFICIAL_RECORDED, attempts.values.get(request.requestId()).state());
    }

    private static final class FakeRunner implements SecuritySandboxExecutionPort {
        private final AtomicInteger starts = new AtomicInteger();
        private final AtomicInteger officialReads = new AtomicInteger();
        private final SecurityExecutionRequest request;
        private final SecurityExecutionHandle handle;
        private final AuthoritativeSecurityExecution official;

        private FakeRunner(SecurityExecutionRequest request) {
            this.request = request;
            this.handle = SecurityJourneyTestFixtures.handle(request);
            this.official = SecurityJourneyTestFixtures.authoritative(
                SecurityJourneyTestFixtures.approved(false), request, handle,
                "", false, java.util.List.of());
        }

        @Override
        public Mono<SecurityExecutionHandle> startIdempotent(SecurityExecutionRequest request) {
            starts.incrementAndGet();
            if (!this.request.equals(request)) return Mono.error(new AssertionError("request"));
            return Mono.just(handle);
        }

        @Override
        public Mono<AuthoritativeSecurityExecution> fetchOfficial(
            SecurityExecutionHandle handle
        ) {
            int read = officialReads.incrementAndGet();
            if (!this.handle.equals(handle)) return Mono.error(new AssertionError("handle"));
            return Mono.just(new AuthoritativeSecurityExecution(
                official.handle(), official.binding(), official.executedScenarioIds(),
                official.scenarioResults(), official.sastReport(), official.outcome(),
                official.resultDigest(), official.evidence(), official.startedAt(),
                official.finishedAt(), official.fetchedAt().plusSeconds(read - 1L)));
        }
    }

    private static final class InMemoryAttempts implements SecurityExecutionAttemptRepository {
        private final Map<java.util.UUID, Attempt> values = new LinkedHashMap<>();

        @Override
        public Mono<Attempt> reserve(SecurityExecutionRequest request, Instant at) {
            Attempt existing = values.get(request.requestId());
            if (existing != null) {
                if (!existing.request().equals(request)) {
                    return Mono.error(new IllegalStateException("idempotency conflict"));
                }
                return Mono.just(existing);
            }
            Attempt created = new Attempt(
                request, State.RESERVED, Optional.empty(), Optional.empty(), at, at);
            values.put(request.requestId(), created);
            return Mono.just(created);
        }

        @Override
        public Mono<Attempt> recordHandle(
            SecurityExecutionRequest request,
            SecurityExecutionHandle handle,
            Instant at
        ) {
            Attempt current = values.get(request.requestId());
            if (current == null || !current.request().equals(request)) return Mono.empty();
            Attempt next = new Attempt(
                request, State.HANDLE_RECORDED, Optional.of(handle), Optional.empty(),
                current.createdAt(), at);
            values.put(request.requestId(), next);
            return Mono.just(next);
        }

        @Override
        public Mono<Attempt> recordOfficial(
            SecurityExecutionRequest request,
            SecurityExecutionHandle handle,
            AuthoritativeSecurityExecution official,
            Instant at
        ) {
            Attempt current = values.get(request.requestId());
            Attempt next = new Attempt(
                request, State.OFFICIAL_RECORDED, Optional.of(handle), Optional.of(official),
                current.createdAt(), at);
            values.put(request.requestId(), next);
            return Mono.just(next);
        }

        @Override
        public Mono<Attempt> findByHandle(SecurityExecutionHandle handle) {
            return Mono.justOrEmpty(values.values().stream()
                .filter(value -> value.handle().filter(handle::equals).isPresent())
                .findFirst());
        }
    }
}
