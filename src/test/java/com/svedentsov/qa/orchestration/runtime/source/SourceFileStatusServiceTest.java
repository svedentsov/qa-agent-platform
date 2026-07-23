package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SourceFileStatusServiceTest {

    private static final UUID FILE_ID = UUID.randomUUID();
    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final Instant CREATED_AT = Instant.parse("2026-07-09T10:00:00Z");
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test",
            "alice@example.test",
            List.of(),
            List.of()
    );

    private SourceRegistryRepository repository;
    private SourceFileStatusService service;

    @BeforeEach
    void setUp() {
        repository = mock(SourceRegistryRepository.class);
        service = new SourceFileStatusService(repository);
        when(repository.findLegacyOrigin(SourceOriginType.FILE_METADATA, FILE_ID))
                .thenReturn(Mono.just(new SourceOriginLink(
                        SourceOriginType.FILE_METADATA,
                        FILE_ID,
                        SOURCE_ID,
                        VERSION_ID,
                        "MIGRATED"
                )));
    }

    @Test
    void returnsStorageSafeCurrentVersionForAuthorizedOwner() {
        AgentSourceRecord source = source("alice@example.test", VERSION_ID);
        AgentSourceVersionRecord version = version(SOURCE_ID, VERSION_ID);
        when(repository.findSourceById(SOURCE_ID)).thenReturn(Mono.just(source));
        when(repository.findVersionById(VERSION_ID)).thenReturn(Mono.just(version));

        StepVerifier.create(service.findCurrentForFile(FILE_ID)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .assertNext(status -> {
                    assertThat(status.versionNumber()).isEqualTo(3L);
                    assertThat(status.handle().sourceId()).isEqualTo(SOURCE_ID);
                    assertThat(status.handle().versionId()).isEqualTo(VERSION_ID);
                    assertThat(status.handle().status()).isEqualTo(SourceLifecycleStatus.READY);
                    assertThat(status.handle().contentHash()).isEqualTo("a".repeat(64));
                })
                .verifyComplete();
    }

    @Test
    void hidesRegistryStatusWhenCurrentAclDoesNotAuthorizeCaller() {
        when(repository.findSourceById(SOURCE_ID))
                .thenReturn(Mono.just(source("bob@example.test", VERSION_ID)));

        StepVerifier.create(service.findCurrentForFile(FILE_ID)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .verifyComplete();
    }

    @Test
    void failsClosedWithoutRequestIdentity() {
        StepVerifier.create(service.findCurrentForFile(FILE_ID))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && "Request identity is required".equals(error.getMessage()))
                .verify();
    }

    @Test
    void doesNotReturnVersionBelongingToAnotherSource() {
        when(repository.findSourceById(SOURCE_ID))
                .thenReturn(Mono.just(source("alice@example.test", VERSION_ID)));
        when(repository.findVersionById(VERSION_ID))
                .thenReturn(Mono.just(version(UUID.randomUUID(), VERSION_ID)));

        StepVerifier.create(service.findCurrentForFile(FILE_ID)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .verifyComplete();
    }

    private static AgentSourceRecord source(String owner, UUID currentVersionId) {
        return new AgentSourceRecord(
                SOURCE_ID,
                owner,
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                "requirements.md",
                "requirements.md",
                List.of(),
                List.of(),
                currentVersionId,
                CREATED_AT,
                CREATED_AT,
                null
        );
    }

    private static AgentSourceVersionRecord version(UUID sourceId, UUID versionId) {
        return new AgentSourceVersionRecord(
                versionId,
                sourceId,
                3L,
                "a".repeat(64),
                "SHA-256",
                "file:///internal/artifacts/requirements.md",
                "text/markdown",
                42L,
                SourceLifecycleStatus.READY,
                null,
                null,
                CREATED_AT,
                CREATED_AT,
                CREATED_AT,
                null
        );
    }
}
