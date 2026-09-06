package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PushEvaluatorMetadataHistoryServiceTest {
    private static final UUID PROJECT = UUID.fromString("10000000-0000-4000-8000-000000000071");
    private static final String CODE = "HISTORY_TEST";
    private static final Instant ORIGINAL = Instant.parse("2026-09-08T08:00:00.123456Z");
    private static final Instant RECREATED = ORIGINAL.plusSeconds(1);
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushGlobalEvaluatorPort definitions = mock(PushGlobalEvaluatorPort.class);
    private final PushEvaluatorMetadataHistoryPort history = mock(PushEvaluatorMetadataHistoryPort.class);
    private final PushEvaluatorMetadataHistoryService service = new PushEvaluatorMetadataHistoryService(projects, permissions, definitions, history);

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("reader", java.util.Optional.ofNullable("reader@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(definitions.findDefinition(CODE)).thenReturn(Mono.just(definition(ORIGINAL)));
        when(history.recordingStartedAt()).thenReturn(Mono.just(ORIGINAL.minusSeconds(1)));
        when(history.list(CODE, ORIGINAL, Long.MAX_VALUE, 2)).thenReturn(Flux.just(change(3), change(2)));
    }

    @Test
    void firstPagePinsExactIncarnationAndRechecksAfterReading() {
        var page = service.read(PROJECT, CODE, null, 1, null).block();
        assertThat(page.definitionCreatedAt()).isEqualTo(ORIGINAL);
        assertThat(page.items()).extracting(PushEvaluatorMetadataHistoryPort.Change::definitionRevision).containsExactly(3L);
        assertThat(page.nextBeforeRevision()).isEqualTo(3L);
        verify(history).list(CODE, ORIGINAL, Long.MAX_VALUE, 2);
        verify(definitions, times(2)).findDefinition(CODE);
    }

    @Test
    void nextPageRequiresIncarnationBeforeAnyRead() {
        failure(() -> service.read(PROJECT, CODE, 3L, 1, null).block(), PushQualityFailure.FailureKind.BAD_REQUEST);
        verifyNoInteractions(projects, permissions, definitions, history);
    }

    @Test
    void nextPageBindsOriginalIncarnationAndExclusiveRevision() {
        when(history.list(CODE, ORIGINAL, 3L, 2)).thenReturn(Flux.just(change(2)));
        var page = service.read(PROJECT, CODE, 3L, 1, ORIGINAL).block();
        assertThat(page.definitionCreatedAt()).isEqualTo(ORIGINAL);
        assertThat(page.items()).extracting(PushEvaluatorMetadataHistoryPort.Change::definitionRevision).containsExactly(2L);
        assertThat(page.nextBeforeRevision()).isNull();
        verify(history).list(CODE, ORIGINAL, 3L, 2);
    }

    @Test
    void staleCursorCannotReadTheRecreatedDefinitionsHistory() {
        when(definitions.findDefinition(CODE)).thenReturn(Mono.just(definition(RECREATED)));
        failure(() -> service.read(PROJECT, CODE, 3L, 1, ORIGINAL).block(), PushQualityFailure.FailureKind.CONFLICT);
        verifyNoInteractions(history);
    }

    @Test
    void replacementBetweenDefinitionAndHistoryCompletionRejectsEvenFirstPage() {
        when(definitions.findDefinition(CODE)).thenReturn(Mono.just(definition(ORIGINAL)), Mono.just(definition(RECREATED)));
        failure(() -> service.read(PROJECT, CODE, null, 1, null).block(), PushQualityFailure.FailureKind.CONFLICT);
        verify(history).list(CODE, ORIGINAL, Long.MAX_VALUE, 2);
        verify(history, never()).list(CODE, RECREATED, Long.MAX_VALUE, 2);
    }

    @Test
    void deletionDuringHistoryReadDoesNotReturnAnOrphanPage() {
        when(definitions.findDefinition(CODE)).thenReturn(Mono.just(definition(ORIGINAL)), Mono.empty());
        failure(() -> service.read(PROJECT, CODE, null, 1, null).block(), PushQualityFailure.FailureKind.CONFLICT);
    }

    @Test
    void deletedPinnedIdentityIsConflictButUnknownFirstPageIsNotFound() {
        when(definitions.findDefinition(CODE)).thenReturn(Mono.empty());
        failure(() -> service.read(PROJECT, CODE, 3L, 1, ORIGINAL).block(), PushQualityFailure.FailureKind.CONFLICT);
        failure(() -> service.read(PROJECT, CODE, null, 1, null).block(), PushQualityFailure.FailureKind.NOT_FOUND);
        verifyNoInteractions(history);
    }

    @Test
    void permissionDenialPrecedesIdentityAndHistoryReads() {
        var denied = new IllegalStateException("permission denied");
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(denied));
        assertThatThrownBy(() -> service.read(PROJECT, CODE, 3L, 1, ORIGINAL).block()).isSameAs(denied);
        verifyNoInteractions(definitions, history);
    }

    private static void failure(Runnable action, PushQualityFailure.FailureKind kind) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(PushQualityFailure.class, failure -> {
            assertThat(failure.kind()).isEqualTo(kind);
            if (kind == PushQualityFailure.FailureKind.CONFLICT)
                assertThat(failure.code()).isEqualTo("EVALUATOR_METADATA_HISTORY_IDENTITY_CHANGED");
        });
    }

    private static StoredGlobalEvaluatorDefinition definition(Instant createdAt) {
        return new StoredGlobalEvaluatorDefinition(CODE, "STYLE", "Current", "Description", LifecycleState.DRAFT,
            3, null, null, "author", createdAt, "author", createdAt.plusSeconds(1));
    }

    private static PushEvaluatorMetadataHistoryPort.Change change(long revision) {
        return new PushEvaluatorMetadataHistoryPort.Change(revision, "Before", "Before description", "After", "After description", "author", ORIGINAL.plusSeconds(1));
    }
}
