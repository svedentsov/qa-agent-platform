package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Сервис делегирования задач подагентам.
 *
 * <p>Отвечает за запуск дочерней агентской среды, ограничение глубины делегирования,
 * leaf-политику, запись дочерних траекторий, фоновый повторный вход результата в чат
 * и ограниченное параллельное разветвление. Класс пока содержит несколько
 * ответственностей и должен быть разрезан на сервисы запуска, фонового выполнения,
 * параллельного выполнения, траекторий и санитарной обработки в рамках плана рефакторинга.</p>
 */
@Service
public class AgentSubtaskService {

    public static final String DELEGATED_RUNTIME_KEY = "agentRuntimeDelegated";
    public static final String DELEGATION_DEPTH_KEY = "agentRuntimeDelegationDepth";
    public static final String MAX_DELEGATION_DEPTH_KEY = "agentRuntimeMaxDelegationDepth";
    public static final String DELEGATED_APPROVAL_SATISFIED_KEY = "agentRuntimeDelegatedApprovalSatisfied";
    public static final String DELEGATED_APPROVAL_TARGET_KEY = "agentRuntimeDelegatedApprovalTarget";
    public static final String DELEGATED_APPROVAL_ID_KEY = "agentRuntimeDelegatedApprovalId";

    private static final int MAX_DELEGATION_DEPTH = 1;
    private static final int MAX_PARALLEL_DELEGATIONS = 4;
    private final AgentDelegationPolicy delegationPolicy;
    private final AgentDelegationTextSanitizer textSanitizer = new AgentDelegationTextSanitizer();
    private final AgentChildRuntimeResultMapper childResultMapper = new AgentChildRuntimeResultMapper();
    private final AgentChildTrajectoryRecorder childTrajectoryRecorder;
    private final AgentChildRuntimeLauncher childRuntimeLauncher;
    private final AgentChildContextFactory childContextFactory;
    private final AgentBackgroundDelegationService backgroundDelegationService;
    private final AgentParallelDelegationService parallelDelegationService;

    @Autowired
    public AgentSubtaskService(
            AgentPipelineExecutionService orchestratorService,
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
            AgentAsyncDelegationRegistry asyncDelegationRegistry,
            AgentDelegationPolicy delegationPolicy
    ) {
        AgentAsyncDelegationRegistry resolvedAsyncDelegationRegistry = asyncDelegationRegistry == null
                ? new AgentAsyncDelegationRegistry()
                : asyncDelegationRegistry;
        this.delegationPolicy = delegationPolicy == null ? new AgentDelegationPolicy() : delegationPolicy;
        this.childTrajectoryRecorder = new AgentChildTrajectoryRecorder(trajectoryService, textSanitizer, childResultMapper);
        this.childRuntimeLauncher = new AgentChildRuntimeLauncher(runtimeServiceProvider, textSanitizer, childResultMapper);
        this.childContextFactory = new AgentChildContextFactory(this.delegationPolicy, textSanitizer, MAX_DELEGATION_DEPTH);
        this.parallelDelegationService = new AgentParallelDelegationService(
                this.delegationPolicy,
                textSanitizer,
                childRuntimeLauncher,
                childTrajectoryRecorder,
                childContextFactory,
                MAX_DELEGATION_DEPTH,
                MAX_PARALLEL_DELEGATIONS
        );
        this.backgroundDelegationService = new AgentBackgroundDelegationService(
                resolvedAsyncDelegationRegistry,
                backgroundChildResultReentryService,
                this.delegationPolicy,
                textSanitizer,
                childRuntimeLauncher,
                childTrajectoryRecorder,
                childContextFactory,
                MAX_DELEGATION_DEPTH
        );
    }

    public AgentSubtaskService(
            AgentPipelineExecutionService orchestratorService,
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
            AgentAsyncDelegationRegistry asyncDelegationRegistry
    ) {
        this(orchestratorService, runtimeServiceProvider, trajectoryService, backgroundChildResultReentryService, asyncDelegationRegistry, new AgentDelegationPolicy());
    }

    public AgentSubtaskService(
            AgentPipelineExecutionService orchestratorService,
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService
    ) {
        this(orchestratorService, runtimeServiceProvider, trajectoryService, backgroundChildResultReentryService, new AgentAsyncDelegationRegistry(), new AgentDelegationPolicy());
    }

    public AgentSubtaskService(
            AgentPipelineExecutionService orchestratorService,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this(orchestratorService, null, trajectoryService, null, new AgentAsyncDelegationRegistry(), new AgentDelegationPolicy());
    }

    public AgentSubtaskService(
            AgentPipelineExecutionService orchestratorService,
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this(orchestratorService, runtimeServiceProvider, trajectoryService, null, new AgentAsyncDelegationRegistry(), new AgentDelegationPolicy());
    }

    /**
     * Запускает синхронное делегирование: родительский ход ждет итог дочерней
     * агентской среды и получает одно наблюдение.
     */
    public Mono<AgentRuntimeObservation> delegate(AgentRuntimeDecision decision, AgentRuntimeState state, UUID parentExecutionId) {
        return delegate(decision, state, parentExecutionId, false, null);
    }

    /**
     * Запускает синхронное делегирование с учетом уже удовлетворенного approval.
     *
     * <p>Используется при resume после подтверждения, чтобы дочерний агент не
     * создавал повторный approval для того же целевого действия.</p>
     */
    public Mono<AgentRuntimeObservation> delegate(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        String target = decision == null ? null : decision.target();
        if (!hasText(target)) {
            return Mono.just(failure(
                    "DELEGATE_TASK",
                    "Нужно указать целевого подагента.",
                    AgentSubtaskFailureDetails.missingTarget().toMap()
            ));
        }
        Optional<AgentRuntimeObservation> policyBlock = delegationPolicy.denyIfBlocked(decision, state, parentExecutionId, false, false);
        if (policyBlock.isPresent()) {
            return Mono.just(policyBlock.get());
        }
        if (AgentRuntimeDelegationDepth.from(state) >= MAX_DELEGATION_DEPTH) {
            return Mono.just(failure(
                    "DELEGATE_TASK",
                    "Достигнут лимит глубины вложенного делегирования подагентам.",
                    AgentSubtaskFailureDetails
                            .maxDepth(target, parentExecutionId, AgentRuntimeDelegationDepth.from(state), MAX_DELEGATION_DEPTH)
                            .toMap()
            ));
        }
        UUID childExecutionId = UUID.randomUUID();
        AgentContext childContext = childContextFactory.create(decision, state, parentExecutionId, childExecutionId, approvalSatisfied, approvalId);
        return childRuntimeLauncher.execute(decision, state, target, parentExecutionId, childExecutionId, childContext)
                .flatMap(observation -> childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                        .thenReturn(observation))
                .onErrorResume(error -> {
                    AgentRuntimeObservation observation = failure(
                            "subagent:" + target,
                            errorMessage(error),
                            AgentSubtaskFailureDetails
                                    .childExecutionError(target, parentExecutionId, childExecutionId, error)
                                    .toMap()
                    );
                    return childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                            .thenReturn(observation);
                });
    }

    /**
     * Запускает дочернюю агентскую среду в фоне и сразу возвращает родителю долговременный
     * дескриптор.
     *
     * <p>Поздний результат публикуется отдельным сообщением в исходный чат.
     * Реестр сейчас хранится в памяти, поэтому критичные production-сценарии должны
     * перейти на долговременное хранилище или явно принимать потерю состояния при
     * рестарте.</p>
     */
    public Mono<AgentRuntimeObservation> delegateInBackground(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        return backgroundDelegationService.delegate(decision, state, parentExecutionId, approvalSatisfied, approvalId);
    }

    /**
     * Выполняет ограниченное параллельное разветвление по нескольким подагентам и
     * собирает агрегированное наблюдение для родительской агентской среды.
     */
    public Mono<AgentRuntimeObservation> delegateParallel(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        return parallelDelegationService.delegate(decision, state, parentExecutionId, approvalSatisfied, approvalId);
    }

    private AgentRuntimeObservation failure(String capabilityName, String summary, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
