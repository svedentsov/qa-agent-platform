package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SourceToolRegistryServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-10T00:00:00Z");
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test", "alice-id", List.of(), List.of(), List.of(), List.of()
    );

    private SourceRegistryRepository repository;
    private ChatSessionService chatSessions;
    private SourceToolRegistryService service;
    private AgentRuntimeCorrelationIds correlation;

    @BeforeEach
    void setUp() {
        repository = mock(SourceRegistryRepository.class);
        chatSessions = mock(ChatSessionService.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setSourceRegistryEnabled(true);
        SourceResolutionService resolution = mock(SourceResolutionService.class);
        service = new SourceToolRegistryService(resolution, repository, chatSessions, properties);
        correlation = correlation();
        when(chatSessions.findAndVerifyOwnership(correlation.sessionId())).thenReturn(Mono.just(
                ChatSession.builder()
                        .sessionId(correlation.sessionId())
                        .userName(ALICE.username())
                        .build()
        ));
        when(repository.registeredBranchReadOnly(correlation.sessionId(), correlation.branchId()))
                .thenReturn(Mono.just(true));
    }

    @Test
    void listIsBoundedPaginatedBranchFirstAndExcludesCurrentAclFailures() {
        Fixture branchReady = fixture("branch-ready", "alice-id", correlation.branchId(), SourceLifecycleStatus.READY);
        Fixture sessionUploaded = fixture("session-uploaded", "alice-id", correlation.branchId(), SourceLifecycleStatus.UPLOADED);
        Fixture forbidden = fixture("forbidden", "bob-id", correlation.branchId(), SourceLifecycleStatus.READY);
        when(repository.loadAcceptedTurnSnapshot(
                correlation.sessionId(), correlation.branchId(), correlation.turnId()
        )).thenReturn(Mono.just(
                new SourceRegistrySnapshot(
                        List.of(branchReady.source(), sessionUploaded.source(), forbidden.source()),
                        List.of(branchReady.version(), sessionUploaded.version(), forbidden.version()),
                        List.of(sessionUploaded.binding(), forbidden.binding(), branchReady.binding())
                )
        ));

        SourceToolRegistryPage first = service.list(correlation, null, 1)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE))
                .block();
        SourceToolRegistryPage second = service.list(correlation, first.nextCursor(), 1)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE))
                .block();

        assertThat(first.items()).singleElement().satisfies(item -> {
            assertThat(item.displayName()).isEqualTo("branch-ready.txt");
            assertThat(item.activeBranch()).isTrue();
            assertThat(item.status()).isEqualTo(SourceLifecycleStatus.READY);
        });
        assertThat(first.nextCursor()).isNotBlank();
        assertThat(second.items()).singleElement().satisfies(item -> {
            assertThat(item.displayName()).isEqualTo("session-uploaded.txt");
            assertThat(item.activeBranch()).isTrue();
            assertThat(item.status()).isEqualTo(SourceLifecycleStatus.UPLOADED);
        });
        assertThat(second.nextCursor()).isNull();
        assertThat(List.of(first.items().getFirst(), second.items().getFirst()))
                .extracting(SourceToolRegistryItem::displayName)
                .doesNotContain("forbidden.txt");
    }

    @Test
    void foreignSessionIsOpaqueNotFoundWhileInternalAuditCodeRemainsForbidden() {
        when(chatSessions.findAndVerifyOwnership(correlation.sessionId()))
                .thenReturn(Mono.error(new AccessDeniedException("foreign")));

        StepVerifier.create(service.list(correlation, null, 10)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceResolutionException.class);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();
    }

    @Test
    void acceptedTurnListKeepsItsDeactivatedHistoricalBindingVisible() {
        Fixture accepted = fixture(
                "accepted-history",
                "alice-id",
                correlation.branchId(),
                SourceLifecycleStatus.READY
        );
        when(repository.loadAcceptedTurnSnapshot(
                correlation.sessionId(), correlation.branchId(), correlation.turnId()
        )).thenReturn(Mono.just(new SourceRegistrySnapshot(
                List.of(accepted.source()),
                List.of(accepted.version()),
                List.of(deactivated(accepted.binding()))
        )));

        StepVerifier.create(service.list(correlation, null, 10)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .assertNext(page -> assertThat(page.items())
                        .singleElement()
                        .satisfies(item -> assertThat(item.displayName())
                                .isEqualTo("accepted-history.txt")))
                .verifyComplete();
    }

    private Fixture fixture(
            String label,
            String owner,
            UUID branch,
            SourceLifecycleStatus status
    ) {
        UUID sourceId = id("source-" + label);
        UUID versionId = id("version-" + label);
        AgentSourceRecord source = new AgentSourceRecord(
                sourceId, owner, null, null, null, SourceAccessScope.OWNER,
                label + ".txt", SourceNameNormalizer.normalize(label + ".txt"),
                List.of(label), List.of(), versionId, NOW, NOW, null
        );
        AgentSourceVersionRecord version = new AgentSourceVersionRecord(
                versionId, sourceId, 1, "a".repeat(64), "SHA-256",
                "file:///registry/" + versionId, "text/plain", 42, status,
                null, null, NOW, NOW, status == SourceLifecycleStatus.READY ? NOW : null, null
        );
        AgentSourceBindingRecord binding = new AgentSourceBindingRecord(
                id("binding-" + label), correlation.sessionId(), branch, correlation.turnId(),
                sourceId, versionId, owner, null, null, null, SourceAccessScope.OWNER,
                SourceBindingType.EXPLICIT, label + ".txt", SourceBindingActor.USER, owner,
                true, NOW, NOW, null
        );
        return new Fixture(source, version, binding);
    }

    private static AgentSourceBindingRecord deactivated(AgentSourceBindingRecord binding) {
        return new AgentSourceBindingRecord(
                binding.bindingId(), binding.sessionId(), binding.branchId(), binding.turnId(),
                binding.sourceId(), binding.versionId(), binding.ownerId(), binding.tenantId(),
                binding.projectId(), binding.spaceId(), binding.accessScope(), binding.bindingType(),
                binding.aliasAtBindTime(), binding.boundBy(), binding.boundByActorId(), false,
                binding.createdAt(), binding.lastUsedAt(), NOW.plusSeconds(1)
        );
    }

    private static AgentRuntimeCorrelationIds correlation() {
        UUID session = UUID.randomUUID();
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                        new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                                new AgentRuntimeCorrelationIds.SessionId(session),
                                new AgentRuntimeCorrelationIds.BranchId(
                                        AgentRuntimeCorrelationIds.defaultBranchIdForSession(session)
                                ),
                                new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                        ),
                        new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                        null,
                        null
                )
                .withNewToolCallId();
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private record Fixture(
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            AgentSourceBindingRecord binding
    ) {
    }
}
