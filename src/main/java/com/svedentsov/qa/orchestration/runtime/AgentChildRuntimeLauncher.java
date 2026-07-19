package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.delegation.AgentDurableDelegationInvocationMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Запускает дочерний агент через новую агентскую среду.
 */
@Component
public class AgentChildRuntimeLauncher {

    @Nullable
    private final ObjectProvider<AgentRuntimeService> runtimeServiceProvider;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final AgentChildRuntimeResultMapper childResultMapper;
    @Nullable
    private final AgentContextPacketService contextPacketService;

    @Autowired
    public AgentChildRuntimeLauncher(
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            java.util.Optional<AgentContextPacketService> contextPacketService
    ) {
        this(
                runtimeServiceProvider,
                new AgentDelegationTextSanitizer(),
                new AgentChildRuntimeResultMapper(),
                contextPacketService == null ? null : contextPacketService.orElse(null));
    }

    AgentChildRuntimeLauncher(
        @Nullable ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        AgentDelegationTextSanitizer textSanitizer,
        AgentChildRuntimeResultMapper childResultMapper
    ) {
        this(runtimeServiceProvider, textSanitizer, childResultMapper, null);
    }

    AgentChildRuntimeLauncher(
        @Nullable ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        AgentDelegationTextSanitizer textSanitizer,
        AgentChildRuntimeResultMapper childResultMapper,
        @Nullable AgentContextPacketService contextPacketService
    ) {
        this.runtimeServiceProvider = runtimeServiceProvider;
        this.textSanitizer = textSanitizer;
        this.childResultMapper = childResultMapper;
        this.contextPacketService = contextPacketService;
    }

    public Mono<AgentRuntimeObservation> execute(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        AgentContext childContext
    ) {
        return Mono.defer(() -> {
            if (contextPacketService != null) {
                contextPacketService.verifyChildContext(childContext, target);
            }
            AgentRuntimeService runtimeService = runtimeServiceProvider == null ? null : runtimeServiceProvider.getIfAvailable();
            if (runtimeService == null) {
                return Mono.just(childRuntimeUnavailable(target, parentExecutionId, childExecutionId));
            }
            return runtimeService.run(childRequest(decision, state, target, childContext), childContext, childExecutionId)
                .map(result -> childResultMapper.fromChildRuntimeResult(target, result, parentExecutionId, childExecutionId));
        });
    }

    public Mono<AgentRuntimeObservation> execute(
            AgentDurableDelegationInvocationMapper.RestoredInvocation invocation
    ) {
        AgentDurableDelegationInvocationMapper.RestoredInvocation restored =
                java.util.Objects.requireNonNull(invocation, "invocation");
        return Mono.defer(() -> {
            if (contextPacketService == null) {
                return Mono.error(new IllegalStateException(
                        "durable child execution requires ContextPacket verification"));
            }
            contextPacketService.verifyChildContext(restored.context(), restored.target());
            AgentRuntimeService runtimeService = runtimeServiceProvider == null
                    ? null : runtimeServiceProvider.getIfAvailable();
            if (runtimeService == null) {
                return Mono.just(childRuntimeUnavailable(
                        restored.target(),
                        restored.parentExecutionId(),
                        restored.childExecutionId()));
            }
            return runtimeService.run(
                            restored.request(),
                            restored.context(),
                            restored.childExecutionId())
                    .map(result -> childResultMapper.fromChildRuntimeResult(
                            restored.target(),
                            result,
                            restored.parentExecutionId(),
                            restored.childExecutionId()));
        });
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

    private UniversalRequest childRequest(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        String target,
        AgentContext childContext
    ) {
        UniversalRequest parent = state == null ? null : state.request();
        boolean signedScope = childContext != null
            && childContext.payload() != null
            && childContext.payload().containsKey(AgentContextPacketService.CONTEXT_KEY);
        return new UniversalRequest(
            textSanitizer.delegatedRuntimeQuery(target, decision, state),
            sessionId(state),
            parent == null ? null : parent.parentMessageId(),
            textSanitizer.delegatedContext(target, decision, state),
            null,
            parent == null ? null : parent.ragOptions(),
            null,
            signedScope || parent == null ? null : parent.fileIds(),
            signedScope || parent == null ? null : parent.knowledgePageIds(),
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
