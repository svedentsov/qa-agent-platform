package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-produced source context for one accepted USER turn. Source handles are canonical; legacy
 * ids are retained only so the v1 RAG path can dual-read during rollout.
 */
public record AcceptedTurnSourceContext(
        List<UUID> fileIds,
        List<UUID> knowledgePageIds,
        List<SourceHandle> sourceHandles,
        boolean registryApplied,
        SourceResolutionException resolutionFailure
) {

    public static final String CONTEXT_BOUND_SOURCES = "agentRuntimeBoundSources";
    public static final String CONTEXT_GROUNDING_REQUIRED = "agentRuntimeSourceGroundingRequired";

    public AcceptedTurnSourceContext {
        fileIds = immutableDistinct(fileIds);
        knowledgePageIds = immutableDistinct(knowledgePageIds);
        sourceHandles = Collections.unmodifiableList(new ArrayList<>(
                sourceHandles == null ? List.of() : sourceHandles
        ));
    }

    public AcceptedTurnSourceContext(
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            List<SourceHandle> sourceHandles,
            boolean registryApplied
    ) {
        this(fileIds, knowledgePageIds, sourceHandles, registryApplied, null);
    }

    public static AcceptedTurnSourceContext disabled(
            List<UUID> fileIds,
            List<UUID> knowledgePageIds
    ) {
        return new AcceptedTurnSourceContext(fileIds, knowledgePageIds, List.of(), false, null);
    }

    public static AcceptedTurnSourceContext rejected(
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            SourceResolutionException failure
    ) {
        return new AcceptedTurnSourceContext(
                fileIds,
                knowledgePageIds,
                List.of(),
                true,
                Objects.requireNonNull(failure, "failure")
        );
    }

    public static AcceptedTurnSourceContext empty(boolean registryApplied) {
        return new AcceptedTurnSourceContext(List.of(), List.of(), List.of(), registryApplied, null);
    }

    public boolean groundingRequired() {
        return !sourceHandles.isEmpty() || !fileIds.isEmpty() || !knowledgePageIds.isEmpty();
    }

    /**
     * Binding is allowed before ingestion finishes, but execution must report a typed non-success
     * until every pinned version is READY. The accepted USER message and binding are already
     * durable by the time this is evaluated.
     */
    public SourceResolutionException runtimeReadinessFailure() {
        if (resolutionFailure != null) {
            return resolutionFailure;
        }
        for (SourceHandle handle : sourceHandles) {
            if (handle.status() == SourceLifecycleStatus.READY) {
                continue;
            }
            SourceFailureCode code = handle.status() == SourceLifecycleStatus.DELETED
                    ? SourceFailureCode.SOURCE_GONE
                    : handle.failureCode() == null
                            ? SourceFailureCode.SOURCE_NOT_READY
                            : handle.failureCode();
            return new SourceResolutionException(code, handle.sourceId());
        }
        return null;
    }

    /** Adds only server-authorized compatibility ids; every other request field is preserved. */
    public UniversalRequest applyTo(UniversalRequest request) {
        Objects.requireNonNull(request, "request");
        if (!registryApplied || !groundingRequired()) {
            return request;
        }
        return new UniversalRequest(
                request.query(),
                request.sessionId(),
                request.parentMessageId(),
                request.context(),
                request.history(),
                request.ragOptions(),
                request.openApiSource(),
                fileIds.isEmpty() ? null : fileIds,
                knowledgePageIds.isEmpty() ? null : knowledgePageIds,
                request.promptUsages(),
                request.agentMentions(),
                request.modelName(),
                request.mode(),
                request.clientTurnId()
        );
    }

    /** Adds only server-authorized source ids to the neutral assistant command. */
    public AssistantTurnRequest applyTo(AssistantTurnRequest request) {
        Objects.requireNonNull(request, "request");
        if (!registryApplied || !groundingRequired()) {
            return request;
        }
        return new AssistantTurnRequest(
            request.query(),
            request.sessionId(),
            request.parentMessageId(),
            request.context(),
            request.history(),
            request.ragOptions(),
            request.openApiSource(),
            fileIds.isEmpty() ? null : fileIds,
            knowledgePageIds.isEmpty() ? null : knowledgePageIds,
            request.promptUsages(),
            request.agentMentions(),
            request.modelName(),
            request.mode(),
            request.clientTurnId()
        );
    }

    private static List<UUID> immutableDistinct(List<UUID> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).distinct().toList();
    }
}
