package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.List;
import java.util.Map;
import java.util.UUID;
/**
 * Нормализованные аргументы DTO-решения, пришедшего от нативного для модели планировщика.
 *
 * <p>Provider JSON может содержать null-значения и alias-ключи. Этот record
 * оставляет мапперу только неизменяемую {@code Map} и типизированные методы чтения для
 * проверок, сохраняя прежнюю семантику: null-ключи и null-значения
 * отбрасываются до построения {@link AgentRuntimeDecision}.</p>
 */
record AgentRuntimePlannerDecisionArguments(Map<String, Object> values) {

    AgentRuntimePlannerDecisionArguments {
        values = safe(values);
    }

    static AgentRuntimePlannerDecisionArguments from(AgentRuntimePlannerDecisionDto dto) {
        return new AgentRuntimePlannerDecisionArguments(dto == null ? null : dto.arguments());
    }

    String finalAnswerCandidate() {
        Object answer = values.get("answer");
        if (answer == null) {
            answer = values.get("response");
        }
        if (answer == null) {
            answer = values.get("finalAnswer");
        }
        if (answer == null) {
            answer = values.get("final_answer");
        }
        if (answer == null) {
            answer = values.get("content");
        }
        if (answer == null) {
            answer = values.get("text");
        }
        if (answer == null) {
            answer = values.get("solution");
        }
        if (answer == null) {
            answer = values.get("result");
        }
        if (answer == null) {
            answer = values.get("output");
        }
        String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(answer);
        return value == null ? "" : value;
    }

    List<UUID> finalAnswerUsedEvidenceIds() {
        Object raw = values.get(AgentRuntimeFinalAnswerArguments.USED_EVIDENCE_IDS_ARGUMENT);
        if (raw == null) {
            raw = values.get("used_evidence_ids");
        }
        return AgentRuntimeFinalAnswerArguments.parseUsedEvidenceIds(raw);
    }

    String stringValue(String key) {
        if (key == null) {
            return null;
        }
        Object value = values.get(key);
        return normalized(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value));
    }

    private static Map<String, Object> safe(Map<String, Object> raw) {
        return AgentRuntimeImmutableMaps.copyNestedNonNullValues(raw);
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

