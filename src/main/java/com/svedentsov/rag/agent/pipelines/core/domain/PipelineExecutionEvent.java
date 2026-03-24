package com.svedentsov.rag.agent.pipelines.core.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Событие выполнения пайплайна для SSE стриминга.
 * Используется для real-time обновлений в UI.
 */
public record PipelineExecutionEvent(
        UUID executionId,
        String pipelineName,
        EventType type,
        int stage,
        int totalStages,
        String stageName,
        double progress,
        Map<String, Object> data,
        OffsetDateTime timestamp
) {
    /**
     * Тип события выполнения.
     */
    public enum EventType {
        /**
         * Пайплайн запущен.
         */
        STARTED,

        /**
         * Этап начат.
         */
        STAGE_STARTED,

        /**
         * Этап завершен.
         */
        STAGE_COMPLETED,

        /**
         * Обновление прогресса.
         */
        PROGRESS_UPDATE,

        /**
         * Ожидание утверждения (Human-in-the-Loop).
         */
        WAITING_APPROVAL,

        /**
         * Пайплайн успешно завершен.
         */
        COMPLETED,

        /**
         * Пайплайн завершился с ошибкой.
         */
        FAILED,

        /**
         * Пайплайн отменен.
         */
        CANCELLED
    }

    /**
     * Создать событие запуска пайплайна.
     */
    public static PipelineExecutionEvent started(UUID executionId, String pipelineName) {
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.STARTED,
                0,
                0,
                "init",
                0.0,
                Map.of(),
                OffsetDateTime.now()
        );
    }

    /**
     * Создать событие начала этапа.
     */
    public static PipelineExecutionEvent stageStarted(
            UUID executionId,
            String pipelineName,
            int stage,
            int totalStages,
            String stageName) {
        double progress = totalStages > 0 ? (double) stage / totalStages * 100 : 0;
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.STAGE_STARTED,
                stage,
                totalStages,
                stageName,
                progress,
                Map.of(),
                OffsetDateTime.now()
        );
    }

    /**
     * Создать событие завершения этапа.
     */
    public static PipelineExecutionEvent stageCompleted(
            UUID executionId,
            String pipelineName,
            int stage,
            int totalStages,
            String stageName,
            Map<String, Object> data) {
        double progress = totalStages > 0 ? (double) (stage + 1) / totalStages * 100 : 100;
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.STAGE_COMPLETED,
                stage,
                totalStages,
                stageName,
                progress,
                data != null ? data : Map.of(),
                OffsetDateTime.now()
        );
    }

    /**
     * Создать событие ожидания утверждения.
     */
    public static PipelineExecutionEvent waitingApproval(
            UUID executionId,
            String pipelineName,
            UUID approvalId,
            UUID testCaseId) {
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.WAITING_APPROVAL,
                0,
                0,
                "approval",
                100.0,
                Map.of("approvalId", approvalId, "testCaseId", testCaseId),
                OffsetDateTime.now()
        );
    }

    /**
     * Создать событие успешного завершения.
     */
    public static PipelineExecutionEvent completed(
            UUID executionId,
            String pipelineName,
            Map<String, Object> results) {
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.COMPLETED,
                0,
                0,
                "done",
                100.0,
                results != null ? results : Map.of(),
                OffsetDateTime.now()
        );
    }

    /**
     * Создать событие ошибки.
     */
    public static PipelineExecutionEvent failed(
            UUID executionId,
            String pipelineName,
            String errorMessage) {
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.FAILED,
                0,
                0,
                "error",
                0.0,
                Map.of("error", errorMessage),
                OffsetDateTime.now()
        );
    }

    /**
     * Создать событие отмены.
     */
    public static PipelineExecutionEvent cancelled(UUID executionId, String pipelineName) {
        return new PipelineExecutionEvent(
                executionId,
                pipelineName,
                EventType.CANCELLED,
                0,
                0,
                "cancelled",
                0.0,
                Map.of(),
                OffsetDateTime.now()
        );
    }
}