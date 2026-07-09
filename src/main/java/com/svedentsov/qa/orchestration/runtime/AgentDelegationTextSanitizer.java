package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDelegationArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.List;

/**
 * Нормализует пользовательский текст перед передачей в дочернюю агентскую среду.
 */
final class AgentDelegationTextSanitizer {

    String delegatedRuntimeQuery(String target, AgentRuntimeDecision decision, AgentRuntimeState state) {
        return "используй вызов целевого агента "
                + target
                + "\n\nЗадача: "
                + delegatedTaskText(decision, state);
    }

    String delegatedTaskText(AgentRuntimeDecision decision, AgentRuntimeState state) {
        String value = sanitizedSubtask(decision, state);
        return value
                .replaceAll("(?i)\\bdelegate_task\\b", "назначенная задача")
                .replaceAll("(?i)\\bdelegate\\s+task\\b", "назначенная задача")
                .replaceAll("(?i)\\basync\\s+delegation\\b", "фоновая проверка")
                .replaceAll("(?i)\\bdelegation\\b", "поручение")
                .replaceAll("(?i)\\bdelegated\\s+subagent\\b", "назначенный исполнитель")
                .replaceAll("(?i)\\bsubagent\\b", "исполнитель")
                .replaceAll("(?i)\\basync\\s+delegate\\b", "фоновая проверка")
                .replaceAll("(?i)\\basync\\s+subagent\\b", "фоновая проверка")
                .replaceAll("(?i)\\bbackground\\s+child\\b", "фоновая проверка")
                .replaceAll("(?i)\\bbackground\\s+result\\b", "фоновый результат")
                .replaceAll("(?i)\\blate\\s+background\\b", "поздняя фоновая проверка")
                .replaceAll("(?i)\\blate\\s+result\\b", "поздний результат")
                .replaceAll("(?i)\\bresult\\s+re-?entry\\b", "возврат результата")
                .replaceAll("(?i)\\btarget\\s+[\\w.-]+\\b", "цель")
                .trim();
    }

    String sanitizedSubtask(AgentRuntimeDecision decision, AgentRuntimeState state) {
        return sanitizeDelegationControlText(subtask(decision, state));
    }

    String delegatedContext(String target, AgentRuntimeDecision decision, AgentRuntimeState state) {
        return "Делегированная специализированная задача только для чтения. Целевой подагент: "
                + target
                + ". Родительская трасса: "
                + (state == null || state.context() == null ? "" : state.context().traceId())
                + ". Обоснование: "
                + (decision == null || decision.rationale() == null ? "" : decision.rationale());
    }

    List<?> inputRefs(AgentRuntimeDecision decision) {
        return AgentRuntimeDelegationArguments.from(decision).inputRefs();
    }

    private String sanitizeDelegationControlText(String value) {
        String sanitized = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(value, "");
        sanitized = sanitized
                .replaceFirst("(?is)^\\s*(?:use|используй|выполни)?\\s*(?:parallel\\s+|параллельное\\s+|параллельно\\s+)?(?:delegate_task|delegate\\s+task|delegation|delegate|delegated\\s+subagent|subagent|делегирование|поручение|подагент)\\b\\s*", "")
                .replaceFirst("(?is)^\\s*(?:targets?|цели?)\\s*[:=]?\\s*[^;\\n.]+[;:.]?\\s*", "")
                .replaceFirst("(?is)^\\s*(?:target|agent|подагент|агент|цель)\\s*[:=]?\\s*[\\w.-]+\\s*", "")
                .replaceFirst("(?is)^\\s*(?:for|для)\\s+", "")
                .trim();
        return hasText(sanitized)
                ? sanitized
                : AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(value, "Выполни делегированную QA-подзадачу.");
    }

    private String subtask(AgentRuntimeDecision decision, AgentRuntimeState state) {
        return AgentRuntimeDelegationArguments.from(decision)
                .subtaskTaskOrQuery(requestQuery(state), "Выполни делегированную QA-подзадачу.");
    }

    private String requestQuery(AgentRuntimeState state) {
        return state == null || state.request() == null ? null : state.request().query();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
