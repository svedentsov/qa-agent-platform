package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SourceTombstoneLookupServiceTest {

    private static final UUID PAGE_ID = UUID.randomUUID();
    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final Instant CREATED_AT = Instant.parse("2026-07-20T10:00:00Z");
    private static final RequestIdentity OWNER = new RequestIdentity(
            "owner@example.test",
            "owner@example.test",
            List.of(),
            List.of()
    );
    private static final RequestIdentity FOREIGN = new RequestIdentity(
            "foreign@example.test",
            "foreign@example.test",
            List.of(),
            List.of()
    );

    private SourceRegistryRepository repository;
    private SourceTombstoneLookupService service;

    @BeforeEach
    void setUp() {
        repository = mock(SourceRegistryRepository.class);
        service = new SourceTombstoneLookupService(repository);
        when(repository.findLegacyOrigin(SourceOriginType.KNOWLEDGE_PAGE, PAGE_ID))
                .thenReturn(Mono.just(new SourceOriginLink(
                        SourceOriginType.KNOWLEDGE_PAGE,
                        PAGE_ID,
                        SOURCE_ID,
                        VERSION_ID,
                        "RECONCILED"
                )));
    }

    @Test
    void ownerSeesGoneForDeletedSourceTombstone() {
        when(repository.findSourceById(SOURCE_ID)).thenReturn(Mono.just(source(
                "owner@example.test",
                CREATED_AT.plusSeconds(60)
        )));

        StepVerifier.create(withIdentity(service.classifyMissingKnowledgePage(PAGE_ID), OWNER))
                .expectNext(SourceFailureCode.SOURCE_GONE)
                .verifyComplete();
    }

    @Test
    void foreignCallerIsDeniedBeforeDeletionStateIsDisclosed() {
        when(repository.findSourceById(SOURCE_ID)).thenReturn(Mono.just(source(
                "owner@example.test",
                CREATED_AT.plusSeconds(60)
        )));

        StepVerifier.create(withIdentity(service.classifyMissingKnowledgePage(PAGE_ID), FOREIGN))
                .expectNext(SourceFailureCode.SOURCE_FORBIDDEN)
                .verifyComplete();
    }

    @Test
    void unknownPageRemainsNotFound() {
        UUID unknownPageId = UUID.randomUUID();
        when(repository.findLegacyOrigin(SourceOriginType.KNOWLEDGE_PAGE, unknownPageId))
                .thenReturn(Mono.empty());

        StepVerifier.create(withIdentity(service.classifyMissingKnowledgePage(unknownPageId), OWNER))
                .expectNext(SourceFailureCode.SOURCE_NOT_FOUND)
                .verifyComplete();
    }

    @Test
    void missingRequestIdentityFailsClosed() {
        StepVerifier.create(service.classifyMissingKnowledgePage(PAGE_ID))
                .expectNext(SourceFailureCode.SOURCE_FORBIDDEN)
                .verifyComplete();
    }

    private static AgentSourceRecord source(String owner, Instant deletedAt) {
        return new AgentSourceRecord(
                SOURCE_ID,
                owner,
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                "Manual page",
                "manual page",
                List.of(),
                List.of(),
                VERSION_ID,
                CREATED_AT,
                deletedAt == null ? CREATED_AT : deletedAt,
                deletedAt
        );
    }

    private static <T> Mono<T> withIdentity(Mono<T> result, RequestIdentity identity) {
        return result.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }
}
