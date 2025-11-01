package com.example.ragollama.consciousness.model;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.consciousness.AiEmotionState;
import com.example.ragollama.optimization.model.WorkflowNode;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/**
 * Базовый запечатанный (sealed) интерфейс для событий, транслируемых
 * в Symbiotic UI через WebSocket.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "eventType")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SystemStateEvent.EmotionStateUpdated.class, name = "EMOTION_STATE_UPDATED"),
        @JsonSubTypes.Type(value = SystemStateEvent.GoalIntentionFormed.class, name = "GOAL_INTENTION_FORMED"),
        @JsonSubTypes.Type(value = SystemStateEvent.WorkflowExecutionUpdate.class, name = "WORKFLOW_EXECUTION_UPDATE")
})
@Schema(description = "Событие изменения состояния системы для Symbiotic UI")
public sealed interface SystemStateEvent {

    /**
     * Событие обновления "эмоционального" состояния.
     *
     * @param state Полный объект состояния.
     */
    record EmotionStateUpdated(AiEmotionState state) implements SystemStateEvent {
    }

    /**
     * Событие, когда L6-ядро выбрало цель, но еще не начало ее выполнение.
     *
     * @param executionId   Уникальный ID, присвоенный этому жизненному циклу цели.
     * @param goal          Текст цели.
     * @param justification Обоснование выбора цели.
     */
    record GoalIntentionFormed(UUID executionId, String goal, String justification) implements SystemStateEvent {
    }

    /**
     * Событие, обновляющее статус выполнения рабочего процесса (workflow).
     *
     * @param executionId  ID жизненного цикла цели.
     * @param status       Текущий статус выполнения.
     * @param plan         Полный план выполнения (DAG).
     * @param activeNodeId ID узла в плане, который выполняется в данный момент (может быть null).
     */
    record WorkflowExecutionUpdate(
            UUID executionId,
            ExecutionState.Status status,
            List<WorkflowNode> plan,
            String activeNodeId
    ) implements SystemStateEvent {
    }
}
