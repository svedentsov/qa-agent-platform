package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentAsyncDelegationRegistryTest {

    @Test
    void registersCompletesAndListsBackgroundDelegationHandles() {
        AgentAsyncDelegationRegistry registry = registry(2);
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                parentExecutionId,
                childExecutionId,
                "read-only-checklist",
                "Run background checklist",
                Map.of("notificationPolicy", "append_late_result_to_parent_chat")
        );

        assertThat(registration.accepted()).isTrue();
        assertThat(registration.entry().status()).isEqualTo(AgentAsyncDelegationRegistry.Status.RUNNING);
        assertThat(registry.listByParent(parentExecutionId)).hasSize(1);

        registry.complete(
                registration.entry().handleId(),
                new AgentRuntimeObservation(
                        "subagent:read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Checklist completed",
                        Map.of()
                )
        );

        assertThat(registry.find(registration.entry().handleId()))
                .hasValueSatisfying(entry -> {
                    assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.SUCCEEDED);
                    assertThat(entry.resultSummaryPreview()).isEqualTo("Checklist completed");
                    assertThat(entry.metadata()).containsEntry("rawPromptIncluded", false);
                });
    }

    @Test
    void redactsMetadataBeforeHandleCanBeExposedThroughApi() {
        AgentAsyncDelegationRegistry registry = registry(2);
        String secret = "TOKEN_SECRET_ASYNC_METADATA_20260630";
        UUID sessionId = UUID.randomUUID();

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                Map.of(
                        "sessionId", sessionId,
                        "authorization", "Bearer " + secret,
                        "debug", Map.of("rawPrompt", "prompt token=" + secret),
                        "inputRefCount", 2
                )
        );

        assertThat(registration.entry().metadata())
                .containsEntry("sessionId", sessionId)
                .containsEntry("authorization", AgentRuntimeRedactor.REDACTED)
                .containsEntry("inputRefCount", 2)
                .containsEntry("rawPromptIncluded", false);
        assertThat(registration.entry().metadata().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void snapshotsNestedMetadataBeforeHandleCanBeExposedThroughApi() {
        AgentAsyncDelegationRegistry registry = registry(2);
        Map<String, Object> debug = new LinkedHashMap<>();
        debug.put("status", "initial");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("debug", debug);

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                metadata
        );
        debug.put("status", "mutated");

        Map<String, Object> exportedMetadata = registration.entry().metadata();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDebug = (Map<String, Object>) exportedMetadata.get("debug");
        assertThat(exportedDebug).containsEntry("status", "initial");
        assertThatThrownBy(() -> exportedMetadata.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDebug.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void registersTypedBackgroundDelegationMetadataAtRegistryBoundary() {
        AgentAsyncDelegationRegistry registry = registry(2);
        UUID sessionId = UUID.randomUUID();
        String secret = "TOKEN_SECRET_TYPED_ASYNC_METADATA_20260630";

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                new AgentBackgroundDelegationMetadataDetails(
                        2,
                        true,
                        3,
                        42,
                        sessionId,
                        "approval token=" + secret
                )
        );

        assertThat(registration.accepted()).isTrue();
        assertThat(registration.entry().metadata())
                .containsEntry("background", true)
                .containsEntry("reentryExpected", true)
                .containsEntry("delegationDepth", 2)
                .containsEntry("approvalSatisfied", true)
                .containsEntry("inputRefCount", 3)
                .containsEntry("subtaskLength", 42)
                .containsEntry("notificationPolicy", "append_late_result_to_parent_chat")
                .containsEntry("rawPromptIncluded", false)
                .containsEntry("sessionId", sessionId.toString());
        assertThat(registration.entry().metadata().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void redactsTargetSubtaskSummaryAndFailureReasonBeforeHandleCanBeExposed() {
        AgentAsyncDelegationRegistry registry = registry(2);
        String secret = "TOKEN_SECRET_ASYNC_HANDLE_PREVIEW_20260630";
        AgentAsyncDelegationRegistry.Registration completed = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist token=" + secret,
                "Run background checklist token=" + secret,
                Map.of()
        );
        AgentAsyncDelegationRegistry.Registration cancelled = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "root-cause-analyzer",
                "Cancel background checklist",
                Map.of()
        );

        registry.complete(
                completed.entry().handleId(),
                new AgentRuntimeObservation(
                        "subagent:read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Checklist completed token=" + secret,
                        Map.of()
                )
        );
        registry.cancel(cancelled.entry().handleId(), "User stopped background child token=" + secret);

        assertThat(registry.find(completed.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.toString())
                        .doesNotContain(secret)
                        .contains(AgentRuntimeRedactor.REDACTED));
        assertThat(registry.find(cancelled.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.failureReason())
                        .doesNotContain(secret)
                        .contains(AgentRuntimeRedactor.REDACTED));
    }

    @Test
    void rejectsWhenParentCapacityIsExhaustedAndKeepsRejectedHandle() {
        AgentAsyncDelegationRegistry registry = registry(1);
        UUID parentExecutionId = UUID.randomUUID();

        AgentAsyncDelegationRegistry.Registration first = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "First",
                Map.of()
        );
        AgentAsyncDelegationRegistry.Registration second = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Second",
                Map.of()
        );

        assertThat(first.accepted()).isTrue();
        assertThat(second.accepted()).isFalse();
        assertThat(second.rejectionReason()).isEqualTo("BACKGROUND_CAPACITY_EXCEEDED");
        assertThat(second.entry().status()).isEqualTo(AgentAsyncDelegationRegistry.Status.REJECTED);
        assertThat(registry.listByParent(parentExecutionId)).hasSize(2);
    }

    @Test
    void cancelsRunningHandleWithoutRemovingAuditEntry() {
        AgentAsyncDelegationRegistry registry = registry();
        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                Map.of()
        );

        registry.cancel(registration.entry().handleId(), "User stopped background child");

        assertThat(registry.find(registration.entry().handleId()))
                .hasValueSatisfying(entry -> {
                    assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.CANCELLED);
                    assertThat(entry.failureReason()).isEqualTo("User stopped background child");
                });
    }

    @Test
    void cancelSignalCompletesWhenRunningHandleIsCancelled() {
        AgentAsyncDelegationRegistry registry = registry();
        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                Map.of()
        );

        StepVerifier.create(registry.cancelSignal(registration.entry().handleId()))
                .then(() -> registry.cancel(registration.entry().handleId(), "User stopped background child"))
                .verifyComplete();
    }

    @Test
    void cancelSignalCompletesForAlreadyCancelledHandle() {
        AgentAsyncDelegationRegistry registry = registry();
        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                Map.of()
        );

        registry.cancel(registration.entry().handleId(), "User stopped background child");

        StepVerifier.create(registry.cancelSignal(registration.entry().handleId()))
                .verifyComplete();
    }

    @Test
    void interruptAllCancelsRunningHandlesForParentOnly() {
        AgentAsyncDelegationRegistry registry = registry(4);
        UUID parentExecutionId = UUID.randomUUID();
        UUID otherParentExecutionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Registration first = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "First",
                Map.of()
        );
        AgentAsyncDelegationRegistry.Registration second = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Second",
                Map.of()
        );
        AgentAsyncDelegationRegistry.Registration other = registry.register(
                otherParentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Other",
                Map.of()
        );

        assertThat(registry.interruptAll(parentExecutionId, "Interrupt parent background children"))
                .extracting(AgentAsyncDelegationRegistry.Entry::handleId)
                .containsExactlyInAnyOrder(first.entry().handleId(), second.entry().handleId());
        assertThat(registry.find(first.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.CANCELLED));
        assertThat(registry.find(second.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.CANCELLED));
        assertThat(registry.find(other.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.RUNNING));
    }

    @Test
    void sessionIsolationMatchesStringAndUuidMetadataValues() {
        AgentAsyncDelegationRegistry registry = registry(4);
        UUID parentExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Registration currentSession = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Current",
                Map.of("sessionId", sessionId)
        );
        AgentAsyncDelegationRegistry.Registration otherSession = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Other",
                Map.of("sessionId", otherSessionId.toString())
        );

        assertThat(registry.listByParent(parentExecutionId, sessionId))
                .extracting(AgentAsyncDelegationRegistry.Entry::handleId)
                .containsExactly(currentSession.entry().handleId());

        assertThat(registry.interruptAll(parentExecutionId, sessionId, "Interrupt current session"))
                .extracting(AgentAsyncDelegationRegistry.Entry::handleId)
                .containsExactly(currentSession.entry().handleId());
        assertThat(registry.find(currentSession.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.CANCELLED));
        assertThat(registry.find(otherSession.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.RUNNING));
    }

    @Test
    void prunesOnlyTerminalHandlesBeforeCutoff() {
        AgentAsyncDelegationRegistry registry = registry(4);
        UUID parentExecutionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Registration completed = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "read-only-checklist",
                "Completed",
                Map.of()
        );
        AgentAsyncDelegationRegistry.Registration running = registry.register(
                parentExecutionId,
                UUID.randomUUID(),
                "root-cause-analyzer",
                "Still running",
                Map.of()
        );
        AgentAsyncDelegationRegistry.Registration cancelled = registry.register(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Cancelled",
                Map.of()
        );
        registry.complete(
                completed.entry().handleId(),
                new AgentRuntimeObservation(
                        "subagent:read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Done",
                        Map.of()
                )
        );
        registry.cancel(cancelled.entry().handleId(), "Cancelled by test");

        int removed = registry.pruneTerminalBefore(
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.DEFAULT_TIME.plusSeconds(1));

        assertThat(removed).isEqualTo(2);
        assertThat(registry.find(completed.entry().handleId())).isEmpty();
        assertThat(registry.find(cancelled.entry().handleId())).isEmpty();
        assertThat(registry.find(running.entry().handleId()))
                .hasValueSatisfying(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.RUNNING));
    }

    @Test
    void usesInjectedTimeAndIdentifierForEveryStateChange() {
        Instant fixedTime = Instant.parse("2026-07-12T09:15:00Z");
        UUID fixedHandleId = UUID.fromString("00000000-0000-0000-0000-000000000042");
        AgentAsyncDelegationRegistry registry = new AgentAsyncDelegationRegistry(
                1,
                () -> fixedTime,
                namespace -> fixedHandleId);

        AgentAsyncDelegationRegistry.Registration registration = registry.register(
                UUID.randomUUID(), UUID.randomUUID(), "read-only-checklist", "Run", Map.of());
        AgentAsyncDelegationRegistry.Entry completed = registry.complete(
                fixedHandleId,
                new AgentRuntimeObservation(
                        "subagent:read-only-checklist",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Done",
                        Map.of()))
                .orElseThrow();

        assertThat(registration.entry().handleId()).isEqualTo(fixedHandleId);
        assertThat(registration.entry().createdAt()).isEqualTo(fixedTime);
        assertThat(registration.entry().updatedAt()).isEqualTo(fixedTime);
        assertThat(completed.updatedAt()).isEqualTo(fixedTime);
    }

    private static AgentAsyncDelegationRegistry registry() {
        return registry(4);
    }

    private static AgentAsyncDelegationRegistry registry(int maxRunningPerParent) {
        return new AgentAsyncDelegationRegistry(
                maxRunningPerParent,
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.fixedTime(),
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.sequentialIds());
    }
}
