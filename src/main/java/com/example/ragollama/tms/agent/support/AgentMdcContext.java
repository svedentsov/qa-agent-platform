package com.example.ragollama.tms.agent.support;

import org.slf4j.MDC;
import reactor.core.publisher.Signal;
import reactor.core.publisher.SignalType;
import reactor.util.context.Context;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Утилитный класс для управления MDC контекстом в реактивных цепочках.
 * <p>
 * Обеспечивает трассировку запросов через:
 * - traceId — уникальный идентификатор запроса
 * - agentName — имя агента
 * - skillName — имя skill
 * - projectId — ID проекта
 * <p>
 * Использование:
 * <pre>
 * Mono.deferContextual(ctx -> {
 *     AgentMdcContext.setMdc(traceId, agentName, null, projectId);
 *     return doExecute()
 *         .doOnEach(AgentMdcContext.logOnNext(v -> log.info("Result: {}", v)))
 *         .doOnEach(AgentMdcContext.logOnError(e -> log.error("Error: {}", e.getMessage())))
 *         .doFinally(signal -> AgentMdcContext.clearMdc());
 * }).contextWrite(AgentMdcContext.createContext(traceId, agentName, null, projectId));
 * </pre>
 */
public final class AgentMdcContext {

    public static final String TRACE_ID = "traceId";
    public static final String AGENT_NAME = "agentName";
    public static final String SKILL_NAME = "skillName";
    public static final String PROJECT_ID = "projectId";
    public static final String TEST_CASE_ID = "testCaseId";

    private AgentMdcContext() {
    }

    /**
     * Создаёт новый traceId (короткий UUID).
     */
    public static String generateTraceId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Создаёт контекст Reactor с MDC данными.
     */
    public static Context createContext(String traceId, String agentName, String skillName, String projectId) {
        return Context.of(
                TRACE_ID, traceId != null ? traceId : generateTraceId(),
                AGENT_NAME, agentName != null ? agentName : "",
                SKILL_NAME, skillName != null ? skillName : "",
                PROJECT_ID, projectId != null ? projectId : ""
        );
    }

    /**
     * Возвращает текущий traceId из MDC или создаёт новый.
     */
    public static String currentTraceId() {
        String traceId = MDC.get(TRACE_ID);
        if (traceId == null || traceId.isBlank()) {
            traceId = generateTraceId();
            MDC.put(TRACE_ID, traceId);
        }
        return traceId;
    }

    /**
     * Устанавливает MDC контекст для синхронного кода.
     */
    public static void setMdc(String traceId, String agentName, String skillName, String projectId) {
        if (traceId != null) MDC.put(TRACE_ID, traceId);
        if (agentName != null) MDC.put(AGENT_NAME, agentName);
        if (skillName != null) MDC.put(SKILL_NAME, skillName);
        if (projectId != null) MDC.put(PROJECT_ID, projectId);
    }

    /**
     * Очищает MDC контекст.
     */
    public static void clearMdc() {
        MDC.clear();
    }

    /**
     * Восстанавливает MDC контекст из Reactor ContextView.
     * Используется внутри Mono.deferContextual для восстановления MDC в асинхронных операциях.
     */
    public static void restoreFromContext(reactor.util.context.ContextView contextView) {
        putMdcFromContextView(contextView);
    }

    /**
     * Consumer для логирования в doOnNext с MDC контекстом.
     */
    public static <T> Consumer<Signal<T>> logOnNext(Consumer<T> logger) {
        return signal -> {
            if (signal.getType() == SignalType.ON_NEXT) {
                putMdcFromContextView(signal.getContextView());
                try {
                    logger.accept(signal.get());
                } finally {
                    MDC.clear();
                }
            }
        };
    }

    /**
     * Consumer для логирования в doOnError с MDC контекстом.
     */
    public static <T> Consumer<Signal<T>> logOnError(Consumer<Throwable> logger) {
        return signal -> {
            if (signal.getType() == SignalType.ON_ERROR) {
                putMdcFromContextView(signal.getContextView());
                try {
                    logger.accept(signal.getThrowable());
                } finally {
                    MDC.clear();
                }
            }
        };
    }

    /**
     * Извлекает MDC данные из Reactor ContextView.
     */
    private static void putMdcFromContextView(reactor.util.context.ContextView contextView) {
        contextView.getOrEmpty(TRACE_ID).ifPresent(v -> MDC.put(TRACE_ID, v.toString()));
        contextView.getOrEmpty(AGENT_NAME).ifPresent(v -> MDC.put(AGENT_NAME, v.toString()));
        contextView.getOrEmpty(SKILL_NAME).ifPresent(v -> MDC.put(SKILL_NAME, v.toString()));
        contextView.getOrEmpty(PROJECT_ID).ifPresent(v -> MDC.put(PROJECT_ID, v.toString()));
        contextView.getOrEmpty(TEST_CASE_ID).ifPresent(v -> MDC.put(TEST_CASE_ID, v.toString()));
    }
}
