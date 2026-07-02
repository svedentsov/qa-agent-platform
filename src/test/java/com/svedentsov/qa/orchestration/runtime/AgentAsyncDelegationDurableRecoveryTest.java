package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentAsyncDelegationDurableRecoveryTest {

    @Mock
    private AgentAsyncDelegationRepository repository;

    @Test
    void durableMetadataKeepsOnlySessionScopeAndAuditFlags() {
        UUID sessionId = UUID.randomUUID();
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(AgentAsyncDelegationMetadata.SESSION_ID, sessionId.toString());
        raw.put("rawPrompt", "secret prompt");
        raw.put(AgentAsyncDelegationMetadata.RAW_PROMPT_INCLUDED, true);
        raw.put(AgentAsyncDelegationMetadata.DURABLE_STORAGE, false);

        AgentAsyncDelegationMetadata metadata = AgentAsyncDelegationMetadata.from(raw);

        assertThat(metadata.sessionId()).isEqualTo(sessionId);
        assertThat(metadata.rawPromptIncluded()).isFalse();
        assertThat(metadata.durableStorage()).isTrue();
        assertThat(metadata.toMap())
                .containsEntry(AgentAsyncDelegationMetadata.SESSION_ID, sessionId)
                .containsEntry(AgentAsyncDelegationMetadata.RAW_PROMPT_INCLUDED, false)
                .containsEntry(AgentAsyncDelegationMetadata.DURABLE_STORAGE, true)
                .doesNotContainKey("rawPrompt");
    }

    @Test
    void durableMetadataIgnoresInvalidSessionId() {
        AgentAsyncDelegationMetadata metadata = AgentAsyncDelegationMetadata.from(Map.of(
                AgentAsyncDelegationMetadata.SESSION_ID, "not-a-uuid"
        ));

        assertThat(metadata.sessionId()).isNull();
        assertThat(metadata.toMap())
                .containsEntry(AgentAsyncDelegationMetadata.RAW_PROMPT_INCLUDED, false)
                .containsEntry(AgentAsyncDelegationMetadata.DURABLE_STORAGE, true)
                .doesNotContainKey(AgentAsyncDelegationMetadata.SESSION_ID);
    }

    @Test
    void persistsRegisteredAndCompletedHandles() {
        when(repository.upsert(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        )).thenReturn(Mono.just(1));
        AgentAsyncDelegationRegistry registry = new AgentAsyncDelegationRegistry(2, repository);
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                parentExecutionId,
                childExecutionId,
                "read-only-checklist",
                "Run background checklist",
                Map.of("sessionId", sessionId)
        );
        registry.complete(
                registration.entry().handleId(),
                new AgentRuntimeObservation(
                        "subagent:read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Checklist completed",
                        Map.of()
                )
        );

        ArgumentCaptor<String> statusCaptor = ArgumentCaptor.forClass(String.class);
        verify(repository, atLeastOnce()).upsert(
                eq(registration.entry().handleId()),
                eq(parentExecutionId),
                eq(childExecutionId),
                eq(sessionId),
                eq("read-only-checklist"),
                eq("Run background checklist"),
                statusCaptor.capture(),
                any(),
                any(),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class)
        );
        assertThat(statusCaptor.getAllValues()).contains("RUNNING", "SUCCEEDED");
    }

    @Test
    void persistsOnlyRedactedHandlePreviewFields() {
        when(repository.upsert(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        )).thenReturn(Mono.just(1));
        AgentAsyncDelegationRegistry registry = new AgentAsyncDelegationRegistry(2, repository);
        String secret = "TOKEN_SECRET_ASYNC_DURABLE_PREVIEW_20260630";

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist token=" + secret,
                "Run background checklist token=" + secret,
                Map.of()
        );
        registry.complete(
                registration.entry().handleId(),
                new AgentRuntimeObservation(
                        "subagent:read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Checklist completed token=" + secret,
                        Map.of()
                )
        );

        ArgumentCaptor<String> targetCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> subtaskCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> resultCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> failureCaptor = ArgumentCaptor.forClass(String.class);
        verify(repository, atLeastOnce()).upsert(
                any(),
                any(),
                any(),
                any(),
                targetCaptor.capture(),
                subtaskCaptor.capture(),
                any(),
                resultCaptor.capture(),
                failureCaptor.capture(),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class)
        );

        String persistedText = targetCaptor.getAllValues()
                + " " + subtaskCaptor.getAllValues()
                + " " + resultCaptor.getAllValues()
                + " " + failureCaptor.getAllValues();
        assertThat(persistedText)
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void recoversRunningDurableHandlesAsFailedAfterRestart() {
        UUID handleId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentAsyncDelegationRecord running = AgentAsyncDelegationRecord.builder()
                .handleId(handleId)
                .parentExecutionId(parentExecutionId)
                .childExecutionId(childExecutionId)
                .sessionId(sessionId)
                .target("root-cause-analyzer")
                .subtaskPreview("Analyze failed deployment")
                .status("RUNNING")
                .resultSummaryPreview("")
                .failureReason("")
                .createdAt(OffsetDateTime.parse("2026-06-30T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-06-30T10:01:00Z"))
                .build();
        when(repository.findRunningRestartCandidates()).thenReturn(Flux.just(running));
        when(repository.upsert(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        )).thenReturn(Mono.just(1));
        AgentAsyncDelegationRegistry registry = new AgentAsyncDelegationRegistry(2, repository);

        registry.recoverDurableAsyncDelegationsOnStartup();

        assertThat(registry.find(handleId))
                .hasValueSatisfying(entry -> {
                    assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.FAILED);
                    assertThat(entry.parentExecutionId()).isEqualTo(parentExecutionId);
                    assertThat(entry.metadata()).containsEntry("sessionId", sessionId);
                    assertThat(entry.metadata()).containsEntry("rawPromptIncluded", false);
                    assertThat(entry.failureReason()).contains("перезапущено");
                });
        assertThat(registry.listByParent(parentExecutionId, sessionId))
                .extracting(AgentAsyncDelegationRegistry.Entry::handleId)
                .containsExactly(handleId);
        verify(repository).upsert(
                eq(handleId),
                eq(parentExecutionId),
                eq(childExecutionId),
                eq(sessionId),
                eq("root-cause-analyzer"),
                eq("Analyze failed deployment"),
                eq("FAILED"),
                eq("Фоновая дочерняя задача не завершена из-за рестарта приложения."),
                eq("Приложение было перезапущено до завершения фоновой дочерней задачи."),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class)
        );
    }
}
