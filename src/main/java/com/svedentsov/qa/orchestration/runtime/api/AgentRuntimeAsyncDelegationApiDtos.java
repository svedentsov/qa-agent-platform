package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;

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
            String actorUserId,
            String actor,
            String comment,
            String reason
    ) {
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
            metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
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

        private static String uuid(UUID value) {
            return value == null ? "" : value.toString();
        }
    }
}
