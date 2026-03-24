package com.svedentsov.rag.consciousness;

import com.svedentsov.rag.consciousness.model.EmotionEventLog;
import lombok.Builder;

import java.util.List;
import java.util.Map;

@Builder
public record Beliefs(
        AiEmotionState emotionState,
        List<Map<String, Object>> recentMemories,
        Map<String, Double> systemMetrics,
        List<EmotionEventLog> recentEvents
) {
}
