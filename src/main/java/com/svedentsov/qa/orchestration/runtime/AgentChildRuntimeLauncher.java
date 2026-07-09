package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Запускает дочерний агент через новую агентскую среду.
 */
final class AgentChildRuntimeLauncher {

    @Nullable
    private final ObjectProvider<AgentRuntimeService> runtimeServiceProvider;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final AgentChildRuntimeResultMapper childResultMapper;

    AgentChildRuntimeLauncher(
            @Nullable ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            AgentDelegationTextSanitizer textSanitizer,
            AgentChildRuntimeResultMapper childResultMapper
    ) {
        this.runtimeServiceProvider = runtimeServiceProvider;
        this.textSanitizer = textSanitizer;
        this.childResultMapper = childResultMapper;
    }

    Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            String target,
            UUID parentExecutionId,
            UUID childExecutionId,
            AgentContext childContext
    ) {
        AgentRuntimeService runtimeService = runtimeServiceProvider == null ? null : runtimeServiceProvider.getIfAvailable();
        if (runtimeService == null) {
            return Mono.just(childRuntimeUnavailable(target, parentExecutionId, childExecutionId));
        }
        return runtimeService.run(childRequest(decision, state, target), childContext, childExecutionId)
                .map(result -> childResultMapper.fromChildRuntimeResult(target, result, parentExecutionId, childExecutionId));
    }

    private AgentRuntimeObservation childRuntimeUnavailable(
            String target,
            UUID parentExecutionId,
            UUID childExecutionId
    ) {
        return new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.FAILURE,
                "Дочерняя среда выполнения агентского режима недоступна; резервный запуск через старый оркестратор отключен.",
                new AgentChildRuntimeUnavailableDetails(target, parentExecutionId, childExecutionId).toMap()
        );
    }

    private UniversalRequest childRequest(AgentRuntimeDecision decision, AgentRuntimeState state, String target) {
        UniversalRequest parent = state == null ? null : state.request();
        return new UniversalRequest(
                textSanitizer.delegatedRuntimeQuery(target, decision, state),
                sessionId(state),
                parent == null ? null : parent.parentMessageId(),
                textSanitizer.delegatedContext(target, decision, state),
                null,
                parent == null ? null : parent.ragOptions(),
                null,
                parent == null ? null : parent.fileIds(),
                parent == null ? null : parent.knowledgePageIds(),
                null,
                List.of(new AgentInvocationDto(
                        target,
                        target,
                        "Делегированный специализированный подагент",
                        null,
                        parent == null ? null : parent.modelName(),
                        null,
                        List.of(),
                        false
                )),
                parent == null ? null : parent.modelName(),
                InteractionMode.AGENT
        );
    }

    private UUID sessionId(AgentRuntimeState state) {
        if (state == null) {
            return null;
        }
        if (state.request() != null && state.request().sessionId() != null) {
            return state.request().sessionId();
        }
        return state.context() == null ? null : state.context().sessionId();
    }
}
