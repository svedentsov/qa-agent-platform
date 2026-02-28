package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.AgentResult.Status;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.AgentApprovalWorkflow;
import com.example.ragollama.testcases.domain.repository.AgentApprovalWorkflowRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сервис оркестрации AI-агентов для тест-кейсов.
 * Управляет выполнением, координацией и workflow агентов.
 * 
 * Возможности:
 * - Запуск отдельных агентов
 * - Последовательное выполнение цепочек агентов
 * - Параллельное выполнение независимых агентов
 * - Управление workflow с human-in-the-loop
 * - Автоматическое назначение агентов
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseAgentOrchestrator {

    private final AgentCollaborationEventService eventService;
    private final AgentApprovalWorkflowRepository workflowRepository;
    private final Map<String, QaAgent> agents = new ConcurrentHashMap<>();

    // Режимы выполнения
    public enum ExecutionMode {
        AUTO,           // Полностью автоматический
        SEMI_AUTO,      // С утверждением критических решений
        MANUAL_APPROVAL // Требует утверждения каждого шага
    }

    // Типы workflow
    public enum WorkflowType {
        FULL_REVIEW,        // Полный анализ: review + similarity + priority
        QUICK_CHECK,        // Быстрая проверка: review only
        DUPLICATE_SCAN,     // Поиск дубликатов: similarity only
        PRIORITY_ANALYSIS,  // Анализ приоритета: priority only
        GENERATION_PIPELINE // Генерация + ревью + детализация
    }

    /**
     * Регистрирует агента в оркестраторе.
     */
    public void registerAgent(QaAgent agent) {
        String name = agent.getName();
        agents.put(name, agent);
        log.info("Registered agent: {} (requiresApproval: {})", 
                name, agent.requiresApproval());
    }

    /**
     * Запускает отдельного агента.
     */
    public Mono<AgentResult> runAgent(String agentName, AgentContext context) {
        QaAgent agent = agents.get(agentName);
        if (agent == null) {
            return Mono.just(new AgentResult(
                agentName,
                Status.FAILURE,
                "Agent not found: " + agentName,
                Map.of("error", "Agent not found")
            ));
        }

        return agent.execute(context);
    }

    /**
     * Запускает workflow с несколькими агентами.
     */
    public Mono<WorkflowResult> runWorkflow(
            WorkflowType workflowType,
            UUID testCaseId,
            UUID projectId,
            ExecutionMode mode,
            Map<String, Object> input) {
        
        log.info("Starting workflow {} for testCase {} with mode {}", 
                workflowType, testCaseId, mode);

        WorkflowContext context = new WorkflowContext();
        context.setWorkflowType(workflowType);
        context.setTestCaseId(testCaseId);
        context.setProjectId(projectId);
        context.setExecutionMode(mode);
        context.setInput(input != null ? input : new HashMap<>());

        return switch (workflowType) {
            case FULL_REVIEW -> executeFullReview(context);
            case QUICK_CHECK -> executeQuickCheck(context);
            case DUPLICATE_SCAN -> executeDuplicateScan(context);
            case PRIORITY_ANALYSIS -> executePriorityAnalysis(context);
            case GENERATION_PIPELINE -> executeGenerationPipeline(context);
        };
    }

    /**
     * Полный анализ: review → similarity → priority
     */
    private Mono<WorkflowResult> executeFullReview(WorkflowContext context) {
        List<WorkflowStep> steps = new ArrayList<>();
        Map<String, Object> results = new LinkedHashMap<>();

        return runAgentAndCollectResult("test-case-reviewer", context, steps, results, "review")
                .flatMap(res -> runAgentAndCollectResult("test-case-similarity", context, steps, results, "similarity"))
                .flatMap(res -> runAgentAndCollectResult("test-case-prioritizer", context, steps, results, "priority"))
                .then(Mono.fromSupplier(() -> buildWorkflowResult(context, steps, results)));
    }

    /**
     * Быстрая проверка: только review
     */
    private Mono<WorkflowResult> executeQuickCheck(WorkflowContext context) {
        List<WorkflowStep> steps = new ArrayList<>();
        Map<String, Object> results = new LinkedHashMap<>();

        return runAgentAndCollectResult("test-case-reviewer", context, steps, results, "review")
                .then(Mono.fromSupplier(() -> buildWorkflowResult(context, steps, results)));
    }

    /**
     * Поиск дубликатов: только similarity
     */
    private Mono<WorkflowResult> executeDuplicateScan(WorkflowContext context) {
        List<WorkflowStep> steps = new ArrayList<>();
        Map<String, Object> results = new LinkedHashMap<>();

        return runAgentAndCollectResult("test-case-similarity", context, steps, results, "similarity")
                .then(Mono.fromSupplier(() -> buildWorkflowResult(context, steps, results)));
    }

    /**
     * Анализ приоритета: только priority
     */
    private Mono<WorkflowResult> executePriorityAnalysis(WorkflowContext context) {
        List<WorkflowStep> steps = new ArrayList<>();
        Map<String, Object> results = new LinkedHashMap<>();

        return runAgentAndCollectResult("test-case-prioritizer", context, steps, results, "priority")
                .then(Mono.fromSupplier(() -> buildWorkflowResult(context, steps, results)));
    }

    /**
     * Пайплайн генерации: генерация → ревью → детализация
     */
    private Mono<WorkflowResult> executeGenerationPipeline(WorkflowContext context) {
        List<WorkflowStep> steps = new ArrayList<>();
        Map<String, Object> results = new LinkedHashMap<>();

        // TODO: Добавить генерацию тест-кейсов когда будет агент
        // Пока используем только review

        return runAgentAndCollectResult("test-case-reviewer", context, steps, results, "review")
                .then(Mono.fromSupplier(() -> buildWorkflowResult(context, steps, results)));
    }

    /**
     * Запускает агента и собирает результат.
     */
    private Mono<AgentResult> runAgentAndCollectResult(
            String agentName,
            WorkflowContext context,
            List<WorkflowStep> steps,
            Map<String, Object> results,
            String resultKey) {
        
        return runAgentWithContext(agentName, context)
                .map(ctx -> {
                    Object result = ctx.getResults().get(agentName);
                    if (result instanceof AgentResult ar) {
                        steps.add(new WorkflowStep(agentName, 
                                ar.status().name(),
                                System.currentTimeMillis()));
                        results.put(resultKey, ar);
                        return ar;
                    }
                    return AgentResult.failure(agentName, "No result from agent");
                });
    }

    /**
     * Запускает агента с контекстом workflow.
     */
    private Mono<WorkflowContext> runAgentWithContext(String agentName, WorkflowContext context) {
        QaAgent agent = agents.get(agentName);
        if (agent == null) {
            return Mono.just(context);
        }

        // Строим payload для агента
        Map<String, Object> payload = new HashMap<>();
        payload.put("testCaseId", context.getTestCaseId());
        payload.put("projectId", context.getProjectId());
        if (context.getInput() != null) {
            payload.putAll(context.getInput());
        }
        if (context.getResults() != null) {
            payload.putAll(context.getResults());
        }

        AgentContext agentContext = AgentContext.builder()
                .payload(payload)
                .build();

        // Проверяем, требует ли агент утверждения
        if (agent.requiresApproval() && context.getExecutionMode() != ExecutionMode.AUTO) {
            return runAgentWithApproval(agent, agentContext, context);
        }

        return agent.execute(agentContext)
                .map(result -> {
                    context.addResult(agentName, result);
                    return context;
                });
    }

    /**
     * Запускает агента с ожиданием утверждения.
     */
    private Mono<WorkflowContext> runAgentWithApproval(
            QaAgent agent,
            AgentContext agentContext,
            WorkflowContext workflowContext) {
        
        // Создаём workflow для утверждения
        AgentApprovalWorkflow approval = new AgentApprovalWorkflow();
        approval.setId(UUID.randomUUID());
        approval.setTestCaseId(workflowContext.getTestCaseId());
        approval.setProjectId(workflowContext.getProjectId());
        approval.setWorkflowType(AgentApprovalWorkflow.WorkflowType.REVIEW.name());
        approval.setRequestingAgent(agent.getName());
        approval.setApprovalType("MANUAL");
        approval.setStatus(AgentApprovalWorkflow.Status.PENDING.name());
        approval.setPriority(1);
        approval.setCreatedAt(OffsetDateTime.now());
        approval.setUpdatedAt(OffsetDateTime.now());

        return workflowRepository.save(approval)
                .flatMap(saved -> {
                    // Публикуем событие о необходимости утверждения
                    return eventService.publishEvent(
                            eventService.eventBuilder()
                                    .eventType(AgentCollaborationEventService.EventType.WORKFLOW_PENDING)
                                    .agentName(agent.getName())
                                    .testCaseId(workflowContext.getTestCaseId())
                                    .projectId(workflowContext.getProjectId())
                                    .description("Waiting for approval: " + agent.getName())
                                    .data(Map.of("workflowId", saved.getId()))
                                    .build()
                    ).then(Mono.just(workflowContext));
                });
    }

    /**
     * Параллельный запуск нескольких агентов.
     */
    public Mono<Map<String, AgentResult>> runAgentsParallel(
            List<String> agentNames,
            AgentContext context) {
        
        List<Mono<Map.Entry<String, AgentResult>>> agentRuns = agentNames.stream()
                .filter(agents::containsKey)
                .map(name -> agents.get(name).execute(context)
                        .map(result -> Map.entry(name, result)))
                .toList();

        return Flux.merge(agentRuns)
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
    }

    /**
     * Возвращает список доступных агентов.
     */
    public List<AgentInfo> getAvailableAgents() {
        return agents.values().stream()
                .map(agent -> {
                    AgentMetadata meta = agent.getClass().getAnnotation(AgentMetadata.class);
                    String name = agent.getName();
                    String description = agent.getDescription();
                    String level = meta != null ? meta.level().name() : "L2";
                    String[] categories = meta != null ? meta.categories() : new String[0];
                    boolean requiresApproval = agent.requiresApproval();
                    return new AgentInfo(
                            name,
                            description,
                            level,
                            categories,
                            requiresApproval
                    );
                })
                .sorted(Comparator.comparing(AgentInfo::getName))
                .toList();
    }

    /**
     * Возвращает агентов, доступных для определённого статуса тест-кейса.
     */
    public List<AgentInfo> getAgentsForStatus(String testCaseStatus) {
        return agents.values().stream()
                .filter(agent -> isAgentAvailableForStatus(agent, testCaseStatus))
                .map(agent -> {
                    AgentMetadata meta = agent.getClass().getAnnotation(AgentMetadata.class);
                    String name = agent.getName();
                    String description = agent.getDescription();
                    String level = meta != null ? meta.level().name() : "L2";
                    String[] categories = meta != null ? meta.categories() : new String[0];
                    boolean requiresApproval = agent.requiresApproval();
                    return new AgentInfo(
                            name,
                            description,
                            level,
                            categories,
                            requiresApproval
                    );
                })
                .sorted(Comparator.comparing(AgentInfo::getName))
                .toList();
    }

    private boolean isAgentAvailableForStatus(QaAgent agent, String status) {
        // Определяем доступность агента в зависимости от статуса
        // Это можно расширить через конфигурацию
        return switch (status) {
            case "DRAFT", "DETAILING", "EDITING" -> 
                    List.of("test-case-reviewer", "test-case-similarity", "test-case-prioritizer")
                            .contains(agent.getName());
            case "PENDING_APPROVAL" -> 
                    List.of("test-case-reviewer").contains(agent.getName());
            case "APPROVED", "ACTIVE" -> 
                    agents.containsKey(agent.getName());
            default -> true;
        };
    }

    private WorkflowResult buildWorkflowResult(
            WorkflowContext context,
            List<WorkflowStep> steps,
            Map<String, Object> results) {
        
        WorkflowResult result = new WorkflowResult();
        result.setWorkflowType(context.getWorkflowType());
        result.setTestCaseId(context.getTestCaseId());
        result.setProjectId(context.getProjectId());
        result.setExecutionMode(context.getExecutionMode());
        result.setSteps(steps);
        result.setResults(results);
        result.setSuccess(steps.stream().allMatch(s -> "SUCCESS".equals(s.getStatus())));
        result.setCompletedAt(OffsetDateTime.now());

        // Генерируем рекомендации
        result.setRecommendations(generateRecommendations(results));

        return result;
    }

    private List<String> generateRecommendations(Map<String, Object> results) {
        List<String> recommendations = new ArrayList<>();

        // Анализируем результаты review
        Object reviewResult = results.get("review");
        if (reviewResult instanceof AgentResult rr && rr.details() != null) {
            Map<String, Object> data = rr.details();
            if (data.containsKey("overallScore")) {
                Integer overallScore = (Integer) data.get("overallScore");
                if (overallScore != null && overallScore < 5) {
                    recommendations.add("Качество тест-кейса низкое. Рекомендуется доработка.");
                }
            }
        }

        // Анализируем результаты similarity
        Object similarityResult = results.get("similarity");
        if (similarityResult instanceof AgentResult sr && sr.details() != null) {
            Map<String, Object> data = sr.details();
            if (data.containsKey("potentialDuplicates")) {
                Long duplicateCount = (Long) data.get("potentialDuplicates");
                if (duplicateCount != null && duplicateCount > 0) {
                    recommendations.add("Обнаружены потенциальные дубликаты. Проверьте необходимость тест-кейса.");
                }
            }
        }

        // Анализируем результаты priority
        Object priorityResult = results.get("priority");
        if (priorityResult instanceof AgentResult pr && pr.details() != null) {
            Map<String, Object> data = pr.details();
            if (data.containsKey("changeNeeded")) {
                Boolean changeNeeded = (Boolean) data.get("changeNeeded");
                if (Boolean.TRUE.equals(changeNeeded)) {
                    recommendations.add("Рекомендуется изменить приоритет тест-кейса.");
                }
            }
        }

        return recommendations;
    }

    // ==================== Inner Classes ====================

    @lombok.Data
    public static class WorkflowContext {
        private WorkflowType workflowType;
        private UUID testCaseId;
        private UUID projectId;
        private ExecutionMode executionMode;
        private Map<String, Object> input = new HashMap<>();
        private Map<String, Object> results = new LinkedHashMap<>();

        public void addResult(String key, Object value) {
            results.put(key, value);
        }
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    public static class WorkflowStep {
        private String agentName;
        private String status;
        private long timestamp;
    }

    @lombok.Data
    public static class WorkflowResult {
        private WorkflowType workflowType;
        private UUID testCaseId;
        private UUID projectId;
        private ExecutionMode executionMode;
        private List<WorkflowStep> steps;
        private Map<String, Object> results;
        private boolean success;
        private OffsetDateTime completedAt;
        private List<String> recommendations;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    public static class AgentInfo {
        private String name;
        private String description;
        private String level;
        private String[] categories;
        private boolean requiresApproval;
    }
}