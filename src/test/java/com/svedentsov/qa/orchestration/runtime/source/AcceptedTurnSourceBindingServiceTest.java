package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AcceptedTurnSourceBindingServiceTest {

    private static final UUID SESSION = id("session");
    private static final UUID BRANCH = AgentRuntimeCorrelationIds.defaultBranchIdForSession(SESSION);
    private static final UUID TURN = id("turn");
    private static final UUID FILE = id("file");
    private static final UUID GENERATED_BINDING = id("generated-binding");
    private static final Instant NOW = Instant.parse("2026-07-10T08:00:00Z");
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test", "alice-id", List.of(), List.of(), List.of(), List.of()
    );

    private SourceRegistryRepository repository;
    private ChatSessionService sessions;
    private AgentWorkflowProperties properties;
    private AcceptedTurnSourceBindingService service;

    @BeforeEach
    void setUp() {
        repository = mock(SourceRegistryRepository.class);
        sessions = mock(ChatSessionService.class);
        properties = new AgentWorkflowProperties();
        properties.setSourceRegistryEnabled(true);
        service = new AcceptedTurnSourceBindingService(
                repository,
                properties,
                sessions,
                () -> NOW,
                namespace -> GENERATED_BINDING
        );

        when(sessions.findAndVerifyOwnership(SESSION)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(SESSION)
                .userName(ALICE.username())
                .build()));
        when(repository.ensureDefaultBranch(SESSION, BRANCH, ALICE.userId())).thenReturn(Mono.empty());
        when(repository.registeredActiveBranch(any(), any())).thenReturn(Mono.just(false));
        when(repository.registeredActiveBranch(SESSION, BRANCH)).thenReturn(Mono.just(true));
        when(repository.userMessageBelongsToSession(SESSION, TURN)).thenReturn(Mono.just(true));
        when(repository.lockActiveBranchBindings(SESSION, BRANCH)).thenReturn(Flux.empty());
        when(repository.lockBranchBindingsForTurn(SESSION, BRANCH, TURN)).thenReturn(Flux.empty());
        when(repository.deactivateActiveBranchBindings(any(), any(), any())).thenReturn(Mono.empty());
        when(repository.insertBindingOrigin(any(), any())).thenReturn(Mono.empty());
    }

    @Test
    void explicitFileIsPinnedAsReadyUserBindingWithCurrentAcl() {
        Fixture fixture = fixture("handbook", SourceLifecycleStatus.READY, null);
        SourceOriginLink origin = origin(FILE, fixture, "MIGRATED");
        stubOrigin(origin, fixture);
        when(repository.upsertBinding(any())).thenReturn(Mono.just(fixture.binding()));

        StepVerifier.create(call(List.of(FILE), List.of()))
                .assertNext(context -> {
                    assertThat(context.registryApplied()).isTrue();
                    assertThat(context.fileIds()).containsExactly(FILE);
                    assertThat(context.sourceHandles()).singleElement().satisfies(handle -> {
                        assertThat(handle.sourceId()).isEqualTo(fixture.source().sourceId());
                        assertThat(handle.versionId()).isEqualTo(fixture.version().versionId());
                    });
                })
                .verifyComplete();

        ArgumentCaptor<SourceBindingInsert> insert = ArgumentCaptor.forClass(SourceBindingInsert.class);
        verify(repository).upsertBinding(insert.capture());
        assertThat(insert.getValue().bindingType()).isEqualTo(SourceBindingType.EXPLICIT);
        assertThat(insert.getValue().boundBy()).isEqualTo(SourceBindingActor.USER);
        assertThat(insert.getValue().boundByActorId()).isEqualTo(ALICE.userId());
        assertThat(insert.getValue().ownerId()).isEqualTo(fixture.source().ownerId());
        assertThat(insert.getValue().versionId()).isEqualTo(fixture.version().versionId());
        assertThat(insert.getValue().bindingId()).isEqualTo(GENERATED_BINDING);
        assertThat(insert.getValue().createdAt()).isEqualTo(NOW);
        verify(repository).insertBindingOrigin(fixture.binding().bindingId(), origin);
    }

    @Test
    void acceptedTurnBindingDeclaresARequiredTransactionalBoundary() throws NoSuchMethodException {
        Transactional transactional = AcceptedTurnSourceBindingService.class
                .getMethod(
                        "bindAcceptedTurn",
                        UUID.class,
                        UUID.class,
                        UUID.class,
                        List.class,
                        List.class
                )
                .getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
    }

    @Test
    void attachmentFreeTurnKeepsPinnedVersionButFailsClosedWhenCurrentVersionMoved() {
        Fixture pinned = fixture("pinned", SourceLifecycleStatus.READY, null);
        UUID newerVersion = id("newer-version");
        AgentSourceRecord sourceWithNewCurrent = new AgentSourceRecord(
                pinned.source().sourceId(),
                pinned.source().ownerId(),
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                pinned.source().displayName(),
                pinned.source().normalizedName(),
                pinned.source().aliases(),
                pinned.source().readerIds(),
                newerVersion,
                NOW,
                NOW,
                null
        );
        AgentSourceBindingRecord prior = binding(id("prior-binding"), id("prior-turn"), pinned);
        SourceOriginLink origin = origin(FILE, pinned, "MIGRATED");
        when(repository.lockActiveBranchBindings(SESSION, BRANCH)).thenReturn(Flux.just(prior));
        when(repository.lockSourceById(pinned.source().sourceId())).thenReturn(Mono.just(sourceWithNewCurrent));
        when(repository.lockVersion(pinned.source().sourceId(), pinned.version().versionId()))
                .thenReturn(Mono.just(pinned.version()));
        when(repository.findBindingOrigins(prior.bindingId())).thenReturn(Flux.just(origin));
        when(repository.upsertBinding(any())).thenReturn(Mono.just(pinned.binding()));

        StepVerifier.create(call(List.of(), List.of()))
                .assertNext(context -> {
                    assertThat(context.sourceHandles())
                            .singleElement()
                            .satisfies(handle -> assertThat(handle.versionId())
                                    .isEqualTo(pinned.version().versionId()));
                    assertCode(
                            context.runtimeReadinessFailure(),
                            SourceFailureCode.STALE_SOURCE_VERSION
                    );
                })
                .verifyComplete();

        ArgumentCaptor<SourceBindingInsert> insert = ArgumentCaptor.forClass(SourceBindingInsert.class);
        verify(repository).upsertBinding(insert.capture());
        assertThat(insert.getValue().bindingType()).isEqualTo(SourceBindingType.INHERITED);
        assertThat(insert.getValue().versionId()).isEqualTo(pinned.version().versionId());
    }

    @Test
    void attachmentFreeTurnPreservesTypedFailureWhenInheritedSourceAccessWasRevoked() {
        Fixture revoked = fixture("revoked", SourceLifecycleStatus.READY, null, "former-reader");
        AgentSourceBindingRecord prior = binding(id("revoked-prior-binding"), id("revoked-prior-turn"), revoked);
        when(repository.lockActiveBranchBindings(SESSION, BRANCH)).thenReturn(Flux.just(prior));
        when(repository.lockSourceById(revoked.source().sourceId())).thenReturn(Mono.just(revoked.source()));

        StepVerifier.create(call(List.of(), List.of()))
                .assertNext(context -> {
                    assertThat(context.registryApplied()).isTrue();
                    assertThat(context.sourceHandles()).isEmpty();
                    assertThat(context.fileIds()).isEmpty();
                    assertThat(context.knowledgePageIds()).isEmpty();
                    assertCode(
                            context.runtimeReadinessFailure(),
                            SourceFailureCode.SOURCE_FORBIDDEN
                    );
                })
                .verifyComplete();

        verify(repository, never()).upsertBinding(any());
        verify(repository, never()).deactivateActiveBranchBindings(any(), any(), any());
    }

    @Test
    void regenerationReusesExactTurnBindingWithoutAnotherWrite() {
        Fixture fixture = fixture("regen", SourceLifecycleStatus.READY, null);
        AgentSourceBindingRecord existing = binding(id("existing"), TURN, fixture);
        SourceOriginLink origin = origin(FILE, fixture, "MIGRATED");
        when(repository.lockBranchBindingsForTurn(SESSION, BRANCH, TURN)).thenReturn(Flux.just(existing));
        when(repository.lockSourceById(fixture.source().sourceId())).thenReturn(Mono.just(fixture.source()));
        when(repository.lockVersion(fixture.source().sourceId(), fixture.version().versionId()))
                .thenReturn(Mono.just(fixture.version()));
        when(repository.findBindingOrigins(existing.bindingId())).thenReturn(Flux.just(origin));

        StepVerifier.create(call(List.of(), List.of()))
                .assertNext(context -> assertThat(context.fileIds()).containsExactly(FILE))
                .verifyComplete();

        verify(repository, never()).upsertBinding(any());
        verify(repository, never()).deactivateActiveBranchBindings(any(), any(), any());
    }

    @Test
    void regenerationCannotReplaceAnAlreadyPinnedTurn() {
        Fixture existingFixture = fixture("existing", SourceLifecycleStatus.READY, null);
        Fixture replacement = fixture("replacement", SourceLifecycleStatus.READY, null);
        AgentSourceBindingRecord existing = binding(id("existing-binding"), TURN, existingFixture);
        when(repository.lockBranchBindingsForTurn(SESSION, BRANCH, TURN)).thenReturn(Flux.just(existing));
        when(repository.lockSourceById(existingFixture.source().sourceId()))
                .thenReturn(Mono.just(existingFixture.source()));
        when(repository.lockVersion(existingFixture.source().sourceId(), existingFixture.version().versionId()))
                .thenReturn(Mono.just(existingFixture.version()));
        when(repository.findBindingOrigins(existing.bindingId())).thenReturn(Flux.just(
                origin(id("existing-file"), existingFixture, "MIGRATED")
        ));
        SourceOriginLink replacementOrigin = origin(FILE, replacement, "MIGRATED");
        stubOrigin(replacementOrigin, replacement);

        StepVerifier.create(call(List.of(FILE), List.of()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(SourceBindingValidationException.class,
                                validation -> assertThat(validation.code())
                                        .isEqualTo(SourceBindingValidationException.Code.TURN_BINDING_CONFLICT)))
                .verify();

        verify(repository, never()).upsertBinding(any());
    }

    @Test
    void revokedAclDeletedAndStaleFailWhileNotReadyVersionIsStillDurablyPinned() {
        Fixture forbidden = fixture("forbidden", SourceLifecycleStatus.READY, null, "bob-id");
        SourceOriginLink forbiddenOrigin = origin(FILE, forbidden, "MIGRATED");
        when(repository.findLegacyOrigin(SourceOriginType.FILE_METADATA, FILE))
                .thenReturn(Mono.just(forbiddenOrigin));
        when(repository.lockSourceById(forbidden.source().sourceId())).thenReturn(Mono.just(forbidden.source()));
        StepVerifier.create(call(List.of(FILE), List.of()))
                .assertNext(context -> assertCode(
                        context.runtimeReadinessFailure(), SourceFailureCode.SOURCE_FORBIDDEN
                ))
                .verifyComplete();

        Fixture uploaded = fixture("uploaded", SourceLifecycleStatus.UPLOADED, null);
        stubOrigin(origin(FILE, uploaded, "MIGRATED"), uploaded);
        when(repository.upsertBinding(any())).thenReturn(Mono.just(uploaded.binding()));
        StepVerifier.create(call(List.of(FILE), List.of()))
                .assertNext(context -> assertThat(context.sourceHandles())
                        .singleElement()
                        .satisfies(handle -> assertThat(handle.status()).isEqualTo(SourceLifecycleStatus.UPLOADED)))
                .verifyComplete();

        Fixture deleted = fixture("deleted", SourceLifecycleStatus.DELETED, NOW.plusSeconds(3));
        stubOrigin(origin(FILE, deleted, "MIGRATED"), deleted);
        StepVerifier.create(call(List.of(FILE), List.of()))
                .assertNext(context -> assertCode(
                        context.runtimeReadinessFailure(), SourceFailureCode.SOURCE_GONE
                ))
                .verifyComplete();

        Fixture stale = fixture("stale", SourceLifecycleStatus.READY, null);
        AgentSourceRecord moved = new AgentSourceRecord(
                stale.source().sourceId(), "alice-id", null, null, null, SourceAccessScope.OWNER,
                stale.source().displayName(), stale.source().normalizedName(), List.of(), List.of(), id("new-current"),
                NOW, NOW, null
        );
        when(repository.findLegacyOrigin(SourceOriginType.FILE_METADATA, FILE))
                .thenReturn(Mono.just(origin(FILE, stale, "MIGRATED")));
        when(repository.lockSourceById(stale.source().sourceId())).thenReturn(Mono.just(moved));
        StepVerifier.create(call(List.of(FILE), List.of()))
                .assertNext(context -> assertCode(
                        context.runtimeReadinessFailure(), SourceFailureCode.STALE_SOURCE_VERSION
                ))
                .verifyComplete();
    }

    @Test
    void missingRegistryOriginReturnsTypedFailureContextBeforeBindingWrites() {
        when(repository.findLegacyOrigin(SourceOriginType.FILE_METADATA, FILE)).thenReturn(Mono.empty());

        StepVerifier.create(call(List.of(FILE), List.of()))
                .assertNext(context -> {
                    assertThat(context.registryApplied()).isTrue();
                    assertThat(context.fileIds()).containsExactly(FILE);
                    assertThat(context.sourceHandles()).isEmpty();
                    assertCode(context.runtimeReadinessFailure(), SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verifyComplete();

        verify(repository).deactivateActiveBranchBindings(eq(SESSION), eq(BRANCH), any());
        verify(repository, never()).upsertBinding(any());
    }

    @Test
    void crossUserSessionAndArbitraryBranchNeverReachRegistryWrites() {
        when(sessions.findAndVerifyOwnership(SESSION)).thenReturn(Mono.error(new AccessDeniedException("foreign")));
        StepVerifier.create(call(List.of(FILE), List.of()))
                .expectErrorSatisfies(error -> assertCode(error, SourceFailureCode.SOURCE_FORBIDDEN))
                .verify();
        verify(repository, never()).ensureDefaultBranch(any(), any(), anyString());

        when(sessions.findAndVerifyOwnership(SESSION)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(SESSION).userName(ALICE.username()).build()));
        StepVerifier.create(service.bindAcceptedTurn(
                        SESSION, id("client-branch"), TURN, List.of(), List.of()
                ).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(SourceBindingValidationException.class))
                .verify();
    }

    @Test
    void persistedActiveForkIsAcceptedWithoutCreatingAClientSelectedDefaultBranch() {
        UUID fork = id("persisted-fork");
        when(repository.registeredActiveBranch(SESSION, fork)).thenReturn(Mono.just(true));
        when(repository.lockActiveBranchBindings(SESSION, fork)).thenReturn(Flux.empty());
        when(repository.lockBranchBindingsForTurn(SESSION, fork, TURN)).thenReturn(Flux.empty());

        StepVerifier.create(service.bindAcceptedTurn(
                        SESSION, fork, TURN, List.of(), List.of()
                ).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .assertNext(context -> {
                    assertThat(context.registryApplied()).isTrue();
                    assertThat(context.sourceHandles()).isEmpty();
                })
                .verifyComplete();

        verify(repository, never()).ensureDefaultBranch(SESSION, fork, ALICE.userId());
    }

    @Test
    void nullExplicitIdentifierFailsClosedBeforeAnyDatabaseAccess() {
        StepVerifier.create(service.bindAcceptedTurn(
                        SESSION, BRANCH, TURN, java.util.Arrays.asList(FILE, null), List.of()
                ).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> assertCode(error, SourceFailureCode.SOURCE_NOT_FOUND))
                .verify();

        verifyNoInteractions(repository);
        verifyNoInteractions(sessions);
    }

    @Test
    void disabledFlagPreservesLegacyIdsWithoutDatabaseOrIdentityAccess() {
        properties.setSourceRegistryEnabled(false);

        StepVerifier.create(service.bindAcceptedTurn(SESSION, BRANCH, TURN, List.of(FILE), List.of()))
                .assertNext(context -> {
                    assertThat(context.registryApplied()).isFalse();
                    assertThat(context.fileIds()).containsExactly(FILE);
                    assertThat(context.sourceHandles()).isEmpty();
                })
                .verifyComplete();

        verifyNoInteractions(repository);
        verifyNoInteractions(sessions);
    }

    private Mono<AcceptedTurnSourceContext> call(List<UUID> files, List<UUID> pages) {
        return service.bindAcceptedTurn(SESSION, BRANCH, TURN, files, pages)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE));
    }

    private void stubOrigin(SourceOriginLink origin, Fixture fixture) {
        when(repository.findLegacyOrigin(origin.originType(), origin.originId())).thenReturn(Mono.just(origin));
        when(repository.lockSourceById(fixture.source().sourceId())).thenReturn(Mono.just(fixture.source()));
        when(repository.lockVersion(fixture.source().sourceId(), fixture.version().versionId()))
                .thenReturn(Mono.just(fixture.version()));
    }

    private static void assertCode(Throwable error, SourceFailureCode code) {
        assertThat(error).isInstanceOfSatisfying(SourceResolutionException.class,
                sourceError -> assertThat(sourceError.internalCode()).isEqualTo(code));
    }

    private static Fixture fixture(String label, SourceLifecycleStatus status, Instant deletedAt) {
        return fixture(label, status, deletedAt, "alice-id");
    }

    private static Fixture fixture(
            String label,
            SourceLifecycleStatus status,
            Instant deletedAt,
            String owner
    ) {
        UUID sourceId = id("source-" + label);
        UUID versionId = id("version-" + label);
        Instant readyAt = status == SourceLifecycleStatus.READY ? NOW.plusSeconds(1) : null;
        AgentSourceVersionRecord version = new AgentSourceVersionRecord(
                versionId, sourceId, 1, "a".repeat(64), "SHA-256",
                "file:///registry/" + versionId, "text/plain", 42, status,
                null, null, NOW, NOW.plusSeconds(1), readyAt, deletedAt
        );
        AgentSourceRecord source = new AgentSourceRecord(
                sourceId, owner, null, null, null, SourceAccessScope.OWNER,
                label + ".txt", label + ".txt", List.of(), List.of(), versionId, NOW, NOW, null
        );
        AgentSourceBindingRecord binding = binding(id("binding-" + label), TURN, new Fixture(source, version, null));
        return new Fixture(source, version, binding);
    }

    private static AgentSourceBindingRecord binding(UUID bindingId, UUID turnId, Fixture fixture) {
        return new AgentSourceBindingRecord(
                bindingId, SESSION, BRANCH, turnId,
                fixture.source().sourceId(), fixture.version().versionId(), fixture.source().ownerId(),
                null, null, null, SourceAccessScope.OWNER, SourceBindingType.EXPLICIT,
                fixture.source().displayName(), SourceBindingActor.USER, fixture.source().ownerId(),
                true, NOW, NOW, null
        );
    }

    private static SourceOriginLink origin(UUID originId, Fixture fixture, String state) {
        return new SourceOriginLink(
                SourceOriginType.FILE_METADATA,
                originId,
                fixture.source().sourceId(),
                fixture.version().versionId(),
                state
        );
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
