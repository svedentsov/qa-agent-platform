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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SourceResolutionServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-09T12:00:00Z");
    private static final UUID SESSION = id("session");
    private static final UUID BRANCH = AgentRuntimeCorrelationIds.defaultBranchIdForSession(SESSION);
    private static final UUID NON_AUTHORITATIVE_BRANCH = id("non-authoritative-branch");
    private static final UUID TURN = id("turn");
    private static final UUID GENERATED_BINDING = id("generated-binding");
    private static final String OWNER = "alice-id";
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test",
            OWNER,
            List.of(),
            List.of(),
            List.of(),
            List.of()
    );

    private SourceRegistryRepository repository;
    private ChatSessionService chatSessionService;
    private AgentWorkflowProperties properties;
    private SourceResolutionService service;

    @BeforeEach
    void setUp() {
        repository = mock(SourceRegistryRepository.class);
        chatSessionService = mock(ChatSessionService.class);
        properties = new AgentWorkflowProperties();
        properties.setSourceRegistryEnabled(true);
        service = new SourceResolutionService(
                repository,
                properties,
                chatSessionService,
                () -> NOW,
                namespace -> GENERATED_BINDING
        );
        when(chatSessionService.findAndVerifyOwnership(SESSION)).thenReturn(Mono.just(
                ChatSession.builder().sessionId(SESSION).userName(ALICE.username()).build()
        ));
        when(repository.ensureDefaultBranch(SESSION, BRANCH, OWNER)).thenReturn(Mono.empty());
        when(repository.registeredActiveBranch(SESSION, BRANCH)).thenReturn(Mono.just(true));
        when(repository.registeredActiveBranch(SESSION, NON_AUTHORITATIVE_BRANCH)).thenReturn(Mono.just(false));
        when(repository.registeredActiveBranchReadOnly(SESSION, BRANCH)).thenReturn(Mono.just(true));
        when(repository.registeredActiveBranchReadOnly(SESSION, NON_AUTHORITATIVE_BRANCH)).thenReturn(Mono.just(false));
        when(repository.registeredBranchReadOnly(SESSION, BRANCH)).thenReturn(Mono.just(true));
        when(repository.registeredBranchReadOnly(SESSION, NON_AUTHORITATIVE_BRANCH)).thenReturn(Mono.just(false));
    }

    @Test
    void resolvesOnlyAfterSessionOwnershipCheck() {
        Fixture fixture = fixture("handbook", OWNER);
        when(repository.loadActiveSessionSnapshot(SESSION)).thenReturn(Mono.just(new SourceRegistrySnapshot(
                List.of(fixture.source()),
                List.of(fixture.version()),
                List.of(fixture.binding())
        )));

        StepVerifier.create(service.resolve(new SourceResolutionRequest(
                        SESSION,
                        BRANCH,
                        null,
                        null,
                        null
                )).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .assertNext(handle -> assertThat(handle.sourceId()).isEqualTo(fixture.source().sourceId()))
                .verifyComplete();

        verify(chatSessionService).findAndVerifyOwnership(SESSION);
        verify(repository).loadActiveSessionSnapshot(SESSION);
    }

    @Test
    void acceptedTurnUsesRegisteredExactBranchSnapshotEvenAfterBranchSwitch() {
        Fixture fixture = fixture("accepted-before-switch", OWNER);
        when(repository.loadAcceptedTurnSnapshot(SESSION, BRANCH, TURN)).thenReturn(Mono.just(
                new SourceRegistrySnapshot(
                        List.of(fixture.source()),
                        List.of(fixture.version()),
                        List.of(fixture.binding())
                )
        ));

        StepVerifier.create(service.resolve(new SourceResolutionRequest(
                        SESSION,
                        BRANCH,
                        TURN,
                        fixture.source().sourceId(),
                        fixture.version().versionId(),
                        null
                )).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .assertNext(handle -> assertThat(handle.sourceId()).isEqualTo(fixture.source().sourceId()))
                .verifyComplete();

        verify(repository).registeredBranchReadOnly(SESSION, BRANCH);
        verify(repository).loadAcceptedTurnSnapshot(SESSION, BRANCH, TURN);
        verify(repository, never()).loadActiveSessionSnapshot(SESSION);
    }

    @Test
    void resolveUsesRepeatableReadForItsSequentialRegistrySnapshot() throws NoSuchMethodException {
        Transactional transactional = SourceResolutionService.class
                .getMethod("resolve", SourceResolutionRequest.class)
                .getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.readOnly()).isTrue();
        assertThat(transactional.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
    }

    @Test
    void resolveRejectsBranchThatIsNotRegisteredInTheOwnedSession() {
        StepVerifier.create(service.resolve(new SourceResolutionRequest(
                        SESSION,
                        NON_AUTHORITATIVE_BRANCH,
                        null,
                        null,
                        null
                )).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceBindingValidationException.class);
                    assertThat(((SourceBindingValidationException) error).code())
                            .isEqualTo(SourceBindingValidationException.Code.BRANCH_NOT_IN_SESSION);
                })
                .verify();

        verify(repository, never()).loadActiveSessionSnapshot(any());
    }

    @Test
    void crossUserSessionIsMaskedAndRegistryIsNeverRead() {
        when(chatSessionService.findAndVerifyOwnership(SESSION))
                .thenReturn(Mono.error(new AccessDeniedException("foreign session")));

        StepVerifier.create(service.resolve(new SourceResolutionRequest(
                        SESSION,
                        BRANCH,
                        null,
                        null,
                        null
                )).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceResolutionException.class);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verify(repository, never()).loadActiveSessionSnapshot(any());
    }

    @Test
    void crossUserSessionCannotReceiveBindingEvenForAnOtherwiseAuthorizedSource() {
        Fixture fixture = fixture("handbook", OWNER);
        when(chatSessionService.findAndVerifyOwnership(SESSION))
                .thenReturn(Mono.error(new AccessDeniedException("foreign session")));

        StepVerifier.create(service.bind(new SourceBindingRequest(
                                SESSION,
                                BRANCH,
                                TURN,
                                fixture.source().sourceId(),
                                fixture.version().versionId(),
                                null
                        ))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verify(repository, never()).userMessageBelongsToSession(any(), any());
        verify(repository, never()).lockSourceById(any());
        verify(repository, never()).upsertBinding(any());
    }

    @Test
    void publicBindDerivesUserActorAndExplicitKindAndCopiesCurrentLogicalAcl() {
        Fixture fixture = fixture("handbook", OWNER);
        when(repository.userMessageBelongsToSession(SESSION, TURN)).thenReturn(Mono.just(true));
        when(repository.lockSourceById(fixture.source().sourceId())).thenReturn(Mono.just(fixture.source()));
        when(repository.lockVersion(fixture.source().sourceId(), fixture.version().versionId()))
                .thenReturn(Mono.just(fixture.version()));
        when(repository.upsertBinding(any())).thenReturn(Mono.just(fixture.binding()));

        SourceBindingRequest request = new SourceBindingRequest(
                SESSION,
                BRANCH,
                TURN,
                fixture.source().sourceId(),
                null,
                " handbook alias "
        );
        StepVerifier.create(service.bind(request)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .assertNext(handle -> assertThat(handle.versionId()).isEqualTo(fixture.version().versionId()))
                .verifyComplete();

        ArgumentCaptor<SourceBindingInsert> captor = ArgumentCaptor.forClass(SourceBindingInsert.class);
        verify(repository).upsertBinding(captor.capture());
        SourceBindingInsert insert = captor.getValue();
        assertThat(insert.bindingType()).isEqualTo(SourceBindingType.EXPLICIT);
        assertThat(insert.boundBy()).isEqualTo(SourceBindingActor.USER);
        assertThat(insert.boundByActorId()).isEqualTo(OWNER);
        assertThat(insert.aliasAtBindTime()).isEqualTo("handbook alias");
        assertThat(insert.ownerId()).isEqualTo(fixture.source().ownerId());
        assertThat(insert.accessScope()).isEqualTo(fixture.source().accessScope());
        assertThat(insert.versionId()).isEqualTo(fixture.source().currentVersionId());
        assertThat(insert.bindingId()).isEqualTo(GENERATED_BINDING);
        assertThat(insert.createdAt()).isEqualTo(NOW);
        verify(repository).userMessageBelongsToSession(SESSION, TURN);
    }

    @Test
    void nonAuthoritativeBranchFailsBeforeTurnLookupSourceLockOrWrite() {
        Fixture fixture = fixture("handbook", OWNER);

        StepVerifier.create(service.bind(new SourceBindingRequest(
                                SESSION,
                                NON_AUTHORITATIVE_BRANCH,
                                TURN,
                                fixture.source().sourceId(),
                                fixture.version().versionId(),
                                null
                        ))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceBindingValidationException.class);
                    assertThat(((SourceBindingValidationException) error).code())
                            .isEqualTo(SourceBindingValidationException.Code.BRANCH_NOT_IN_SESSION);
                })
                .verify();

        verify(repository, never()).userMessageBelongsToSession(any(), any());
        verify(repository, never()).lockSourceById(any());
        verify(repository, never()).upsertBinding(any());
    }

    @Test
    void phantomTurnFailsBeforeSourceLockOrWrite() {
        Fixture fixture = fixture("handbook", OWNER);
        when(repository.userMessageBelongsToSession(SESSION, TURN)).thenReturn(Mono.just(false));

        StepVerifier.create(service.bind(new SourceBindingRequest(
                                SESSION,
                                BRANCH,
                                TURN,
                                fixture.source().sourceId(),
                                fixture.version().versionId(),
                                null
                        ))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceBindingValidationException.class);
                    assertThat(((SourceBindingValidationException) error).code())
                            .isEqualTo(SourceBindingValidationException.Code.TURN_NOT_IN_SESSION);
                })
                .verify();

        verify(repository, never()).lockSourceById(any());
        verify(repository, never()).upsertBinding(any());
    }

    @Test
    void bindReauthorizesCurrentSourceInsteadOfTrustingCallerOrOldBinding() {
        Fixture forbidden = fixture("secret", "bob-id");
        when(repository.userMessageBelongsToSession(SESSION, TURN)).thenReturn(Mono.just(true));
        when(repository.lockSourceById(forbidden.source().sourceId())).thenReturn(Mono.just(forbidden.source()));

        StepVerifier.create(service.bind(new SourceBindingRequest(
                                SESSION,
                                BRANCH,
                                TURN,
                                forbidden.source().sourceId(),
                                forbidden.version().versionId(),
                                null
                        ))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verify(repository, never()).lockVersion(any(), any());
        verify(repository, never()).upsertBinding(any());
    }

    @Test
    void disabledFeatureAndMissingIdentityFailBeforeSessionOrDatabaseAccess() {
        properties.setSourceRegistryEnabled(false);

        StepVerifier.create(service.resolve(new SourceResolutionRequest(
                        SESSION,
                        BRANCH,
                        null,
                        null,
                        null
                )))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("disabled"))
                .verify();
        verifyNoInteractions(repository);
        verifyNoInteractions(chatSessionService);

        properties.setSourceRegistryEnabled(true);
        StepVerifier.create(service.resolve(new SourceResolutionRequest(
                        SESSION,
                        BRANCH,
                        null,
                        null,
                        null
                )))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();
        verifyNoInteractions(repository);
        verifyNoInteractions(chatSessionService);
    }

    private static Fixture fixture(String label, String owner) {
        UUID sourceId = id("source-" + label);
        UUID versionId = id("version-" + label);
        AgentSourceRecord source = new AgentSourceRecord(
                sourceId,
                owner,
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                label + ".txt",
                label + ".txt",
                List.of(label + ".txt"),
                List.of(),
                versionId,
                NOW,
                NOW,
                null
        );
        AgentSourceVersionRecord version = new AgentSourceVersionRecord(
                versionId,
                sourceId,
                1,
                "a".repeat(64),
                "SHA-256",
                "file:///registry/" + versionId,
                "text/plain",
                42,
                SourceLifecycleStatus.READY,
                null,
                null,
                NOW,
                NOW,
                NOW,
                null
        );
        AgentSourceBindingRecord binding = new AgentSourceBindingRecord(
                id("binding-" + label),
                SESSION,
                BRANCH,
                TURN,
                sourceId,
                versionId,
                owner,
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                SourceBindingType.EXPLICIT,
                label + ".txt",
                SourceBindingActor.USER,
                owner,
                true,
                NOW,
                NOW,
                null
        );
        return new Fixture(source, version, binding);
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
