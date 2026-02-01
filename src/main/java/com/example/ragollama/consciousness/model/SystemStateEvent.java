package com.example.ragollama.consciousness.model;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.consciousness.AiEmotionState;
import com.example.ragollama.optimization.model.WorkflowNode;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "eventType")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SystemStateEvent.EmotionStateUpdated.class, name = "EMOTION_STATE_UPDATED"),
        @JsonSubTypes.Type(value = SystemStateEvent.GoalIntentionFormed.class, name = "GOAL_INTENTION_FORMED"),
        @JsonSubTypes.Type(value = SystemStateEvent.WorkflowExecutionUpdate.class, name = "WORKFLOW_EXECUTION_UPDATE")
})
@Schema(description = "Событие изменения состояния системы для Symbiotic UI")
public sealed interface SystemStateEvent {

    record EmotionStateUpdated(AiEmotionState state) implements SystemStateEvent {
    }

    record GoalIntentionFormed(UUID executionId, String goal, String justification) implements SystemStateEvent {
    }

    record WorkflowExecutionUpdate(
            UUID executionId,
            ExecutionState.Status status,
            List<WorkflowNode> plan,
            String activeNodeId
    ) implements SystemStateEvent {
    }
}
