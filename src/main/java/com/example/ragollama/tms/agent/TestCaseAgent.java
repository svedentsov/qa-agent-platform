package com.example.ragollama.tms.agent;

import com.example.ragollama.agent.*;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService.EventBuilder;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService.EventType;
import com.example.ragollama.tms.agent.support.AgentMdcContext;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Базовый абстрактный класс для AI-агентов, работающих с тест-кейсами.
 * Обеспечивает общую функциональность: публикация событий, обработка ошибок, метрики.
 */
@RequiredArgsConstructor
public abstract class TestCaseAgent implements QaAgent {

    protected static final Logger log = LoggerFactory.getLogger(TestCaseAgent.class);
    protected final AgentCollaborationEventService eventService;

    /**
     * Возвращает метаданные агента.
     */
    public abstract AgentMetadata getMetadata();

    /**
     * Возвращает описание агента из метаданных.
     */
    @Override
    public String getDescription() {
        AgentMetadata meta = getMetadata();
        return meta != null ? meta.description() : "";
    }

    /**
     * Проверяет, может ли агент обработать данный контекст.
     * По умолчанию проверяет наличие testCaseId в контексте.
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return extractTestCaseId(context) != null
                || context.getInput("testCaseId") != null
                || context.getInput("testCase") != null;
    }

    /**
     * Возвращает имя агента для логирования и событий.
     * Переопределяет default метод из QaAgent.
     */
    @Override
    public String getName() {
        AgentMetadata meta = getMetadata();
        if (meta != null && !meta.name().isEmpty()) {
            return meta.name();
        }
        // Если имя не указано в метаданных, выводим из имени класса
        return generateNameFromClass();
    }

    /**
     * Возвращает имя агента (алиас для getName()).
     */
    public String getAgentName() {
        return getName();
    }

    /**
     * Генерирует имя из имени класса.
     */
    private String generateNameFromClass() {
        String className = this.getClass().getSimpleName();
        // Убираем суффикс "Agent" если есть
        String name;
        if (className.endsWith("Agent")) {
            name = className.substring(0, className.length() - 5);
        } else {
            name = className;
        }
        // Конвертируем CamelCase в kebab-case
        return name.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase();
    }

    /**
     * Возвращает уровень агента (L2-L6).
     */
    public AgentLevel getAgentLevel() {
        return getMetadata().level();
    }

    /**
     * Выполняет основную логику агента.
     *
     * @param context контекст выполнения с входными данными
     * @return результат выполнения агента
     */
    protected abstract Mono<AgentResult> doExecute(AgentContext context);

    /**
     * Точка входа для выполнения агента с публикацией событий и MDC контекстом.
     */
    public Mono<AgentResult> execute(AgentContext context) {
        String agentName = getAgentName();
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);
        String traceId = context.traceId() != null ? context.traceId() : AgentMdcContext.generateTraceId();

        return Mono.deferContextual(ctx -> {
            AgentMdcContext.setMdc(traceId, agentName, null, projectId != null ? projectId.toString() : null);
            log.info("Starting agent for testCase: {}", testCaseId);

            // Публикуем событие начала выполнения
            EventBuilder eventBuilder = eventService.eventBuilder()
                    .eventType(EventType.AGENT_STARTED)
                    .agentName(agentName)
                    .description("Agent " + agentName + " started");

            if (testCaseId != null) {
                eventBuilder.testCaseId(testCaseId);
            }
            if (projectId != null) {
                eventBuilder.projectId(projectId);
            }

            return eventService.publishEvent(eventBuilder.build())
                    .flatMap(startEvent -> doExecute(context)
                            .doOnEach(AgentMdcContext.logOnNext(result -> 
                                log.info("Agent completed with status: {}", result.status())))
                            .doOnEach(AgentMdcContext.logOnError(error -> 
                                log.error("Agent failed: {}", error.getMessage())))
                            .flatMap(result -> publishCompletionEvent(result, testCaseId, projectId))
                            .onErrorResume(error -> publishFailureEvent(error, testCaseId, projectId)
                                    .then(Mono.just(AgentResult.failure(agentName, error.getMessage()))))
                    )
                    .doFinally(signal -> AgentMdcContext.clearMdc());
        }).contextWrite(AgentMdcContext.createContext(traceId, agentName, null, projectId != null ? projectId.toString() : null));
    }

    /**
     * Публикует прогресс выполнения (для долгих операций).
     */
    protected Mono<Void> publishProgress(int progress, String description, UUID testCaseId, UUID projectId) {
        EventBuilder builder = eventService.eventBuilder()
                .eventType(EventType.AGENT_PROGRESS)
                .agentName(getAgentName())
                .progress(progress)
                .description(description);

        if (testCaseId != null) {
            builder.testCaseId(testCaseId);
        }
        if (projectId != null) {
            builder.projectId(projectId);
        }

        return eventService.publishEvent(builder.build()).then();
    }


    public String[] getCategories() {
        return getMetadata().categories();
    }

    // ==================== Protected Helper Methods ====================

    private Mono<AgentResult> publishCompletionEvent(AgentResult result, UUID testCaseId, UUID projectId) {
        EventBuilder builder = eventService.eventBuilder()
                .eventType(EventType.AGENT_COMPLETED)
                .agentName(getAgentName())
                .description("Agent " + getAgentName() + " completed")
                .result(result);

        if (testCaseId != null) {
            builder.testCaseId(testCaseId);
        }
        if (projectId != null) {
            builder.projectId(projectId);
        }

        return eventService.publishEvent(builder.build())
                .thenReturn(result);
    }

    private Mono<Void> publishFailureEvent(Throwable error, UUID testCaseId, UUID projectId) {
        EventBuilder builder = eventService.eventBuilder()
                .eventType(EventType.AGENT_FAILED)
                .agentName(getAgentName())
                .description("Agent " + getAgentName() + " failed: " + error.getMessage())
                .error(error.getMessage());

        if (testCaseId != null) {
            builder.testCaseId(testCaseId);
        }
        if (projectId != null) {
            builder.projectId(projectId);
        }

        return eventService.publishEvent(builder.build()).then();
    }

    protected UUID extractTestCaseId(AgentContext context) {
        Object id = context.getInput("testCaseId");
        if (id instanceof UUID uuid) {
            return uuid;
        }
        if (id instanceof String str) {
            try {
                return UUID.fromString(str);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    protected UUID extractProjectId(AgentContext context) {
        Object id = context.getInput("projectId");
        if (id instanceof UUID uuid) {
            return uuid;
        }
        if (id instanceof String str) {
            try {
                return UUID.fromString(str);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    // ==================== Helper Methods ====================

    /**
     * Создаёт успешный результат с данными.
     */
    protected AgentResult success(Object data) {
        Map<String, Object> output = new HashMap<>();
        output.put("data", data);
        return AgentResult.success(getAgentName(), output);
    }

    /**
     * Создаёт успешный результат с метриками.
     */
    protected AgentResult success(Object data, Map<String, Object> metrics) {
        Map<String, Object> output = new HashMap<>();
        output.put("data", data);
        output.put("metrics", metrics);
        return AgentResult.success(getAgentName(), output);
    }

    /**
     * Создаёт результат с предупреждениями.
     */
    protected AgentResult successWithWarnings(Object data, String... warnings) {
        Map<String, Object> output = new HashMap<>();
        output.put("data", data);
        output.put("warnings", warnings);
        return AgentResult.success(getAgentName(), output);
    }

    /**
     * Создаёт результат, требующий утверждения.
     */
    protected AgentResult pendingApproval(Object data, String approvalMessage) {
        Map<String, Object> output = new HashMap<>();
        output.put("data", data);
        output.put("approvalRequired", true);
        output.put("approvalMessage", approvalMessage);
        return AgentResult.pending(getAgentName(), output);
    }
}