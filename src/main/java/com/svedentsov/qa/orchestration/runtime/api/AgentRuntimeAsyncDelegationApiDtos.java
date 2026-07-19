package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationCancellationOutcome;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.api.AgentRuntimeApiSupport.humanReadableRuntimePreview;

/**
 * DTO HTTP API для наблюдения и управления фоновыми дочерними запусками.
 */
public final class AgentRuntimeAsyncDelegationApiDtos {

    private AgentRuntimeAsyncDelegationApiDtos() {
    }

    /**
     * Хранит компактный набор данных Decision Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record DecisionRequest(
            @Deprecated(forRemoval = false)
            String actorUserId,
            @Deprecated(forRemoval = false)
            String actor,
            String comment,
            String reason
    ) {
    }

    public record CancellationResult(
            String outcome,
            @JsonUnwrapped
            Entry delegation
    ) {
        public static CancellationResult durable(
                DelegationCancellationOutcome outcome,
                DelegationHandle handle
        ) {
            return new CancellationResult(outcome.name(), Entry.from(handle));
        }

        public static CancellationResult legacy(AgentAsyncDelegationRegistry.Entry entry) {
            return new CancellationResult("REQUESTED", Entry.from(entry));
        }
    }

    /**
     * Хранит компактный набор данных Entry, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Entry(
            UUID handleId,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            String subtaskPreview,
            String status,
            Instant createdAt,
            Instant updatedAt,
            Map<String, Object> metadata,
            String resultSummaryPreview,
            String failureReason
        ) {
        public Entry {
            metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(publicMetadata(metadata));
        }

        public static Entry from(AgentAsyncDelegationRegistry.Entry entry) {
            return new Entry(
                    entry.handleId(),
                    entry.parentExecutionId(),
                    entry.childExecutionId(),
                    AgentRuntimeRedactor.redactText(entry.target()),
                    humanReadableRuntimePreview(entry.subtaskPreview()),
                    entry.status().name(),
                    entry.createdAt(),
                    entry.updatedAt(),
                    entry.metadata(),
                    AgentRuntimeRedactor.redactText(entry.resultSummaryPreview()),
                    AgentRuntimeRedactor.redactText(entry.failureReason())
            );
        }

        public static Entry from(DelegationHandle handle) {
            Map<String, Object> metadata = new java.util.LinkedHashMap<>();
            metadata.put("durable", true);
            metadata.put("delegationKey", handle.delegationKey());
            metadata.put("kind", handle.kind().name());
            metadata.put("sessionId", handle.parent().sessionId().toString());
            metadata.put("branchId", handle.parent().branchId().toString());
            metadata.put("turnId", handle.parent().turnId().toString());
            metadata.put("parentRunId", handle.parent().parentRunId().toString());
            metadata.put("taskId", handle.parent().taskId().toString());
            metadata.put("attemptCount", handle.attemptCount());
            metadata.put("maxAttempts", handle.maxAttempts());
            return new Entry(
                    handle.handleId(),
                    handle.parent().parentExecutionId(),
                    handle.topology().childExecutionId(),
                    AgentRuntimeRedactor.redactText(handle.target()),
                    humanReadableRuntimePreview(handle.target()),
                    handle.status().name(),
                    handle.createdAt(),
                    handle.updatedAt(),
                    metadata,
                    "",
                    ""
            );
        }

        private static Map<String, Object> publicMetadata(Map<String, Object> source) {
            Map<String, Object> metadata = new java.util.LinkedHashMap<>(
                    source == null ? Map.of() : source);
            metadata.remove(AgentDurableContextPacketSnapshot.METADATA_KEY);
            metadata.entrySet().removeIf(entry -> {
                String key = entry.getKey() == null ? "" : entry.getKey().toLowerCase(java.util.Locale.ROOT);
                return key.contains("contextpacket")
                        || key.contains("signature")
                        || key.contains("canonicaljson");
            });
            return AgentRuntimeRedactor.redactMap(metadata);
        }
    }

    /**
     * Хранит компактный набор данных Process Entry, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ProcessEntry(
            UUID processId,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            String status,
            Instant createdAt,
            Instant updatedAt,
            boolean readOnly,
            boolean redacted,
            String outputPreview,
            ProcessLinks links
    ) {
        public static ProcessEntry from(AgentAsyncDelegationRegistry.Entry entry) {
            return new ProcessEntry(
                    entry.handleId(),
                    entry.parentExecutionId(),
                    entry.childExecutionId(),
                    AgentRuntimeRedactor.redactText(entry.target()),
                    entry.status().name(),
                    entry.createdAt(),
                    entry.updatedAt(),
                    true,
                    true,
                    AgentRuntimeRedactor.redactText(AgentRuntimeRequestInputValues.firstNonBlank(
                            entry.resultSummaryPreview(),
                            entry.failureReason(),
                            entry.subtaskPreview()
                    )),
                    ProcessLinks.from(entry)
            );
        }

        public static ProcessEntry from(DelegationHandle handle) {
            return new ProcessEntry(
                    handle.handleId(),
                    handle.parent().parentExecutionId(),
                    handle.topology().childExecutionId(),
                    AgentRuntimeRedactor.redactText(handle.target()),
                    handle.status().name(),
                    handle.createdAt(),
                    handle.updatedAt(),
                    true,
                    true,
                    AgentRuntimeRedactor.redactText(handle.target()),
                    ProcessLinks.from(handle)
            );
        }
    }

    /**
     * Хранит компактный набор данных Process Links, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ProcessLinks(
            String parentExecutionId,
            String childExecutionId,
            String handleId
    ) {
        static ProcessLinks from(AgentAsyncDelegationRegistry.Entry entry) {
            return new ProcessLinks(
                    uuid(entry == null ? null : entry.parentExecutionId()),
                    uuid(entry == null ? null : entry.childExecutionId()),
                    uuid(entry == null ? null : entry.handleId())
            );
        }

        static ProcessLinks from(DelegationHandle handle) {
            return new ProcessLinks(
                    uuid(handle == null ? null : handle.parent().parentExecutionId()),
                    uuid(handle == null ? null : handle.topology().childExecutionId()),
                    uuid(handle == null ? null : handle.handleId())
            );
        }

        private static String uuid(UUID value) {
            return value == null ? "" : value.toString();
        }
    }
}
