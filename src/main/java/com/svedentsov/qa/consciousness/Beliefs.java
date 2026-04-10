package com.svedentsov.qa.consciousness;

import com.svedentsov.qa.consciousness.model.EmotionEventLog;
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
