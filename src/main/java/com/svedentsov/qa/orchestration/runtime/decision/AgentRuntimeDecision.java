package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeProviderUsage;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Решение планировщика о следующем шаге агентской среды.
 *
 * <p>Решение является контрактом между планировщиком и движком выполнения: тип
 * определяет действие, цель указывает конкретную возможность или агента,
 * аргументы несут типозависимые параметры, обоснование объясняет выбор для трассы.
 * Все новые поля должны быть безопасны для сохраненной трассы после редактирования чувствительных данных.</p>
 */
public record AgentRuntimeDecision(
        AgentRuntimeDecisionType type,
        String target,
        Map<String, Object> arguments,
        String rationale,
        AgentRuntimeProviderUsage providerUsage
) {

    public AgentRuntimeDecision(
            AgentRuntimeDecisionType type,
            String target,
            Map<String, Object> arguments,
            String rationale
    ) {
        this(type, target, arguments, rationale, null);
    }

    public AgentRuntimeDecision {
        if (type == null) {
            throw new IllegalArgumentException("Нужно указать тип решения агентского режима");
        }
        target = normalize(target);
        arguments = AgentRuntimeImmutableMaps.copyNestedNullableValues(arguments);
        rationale = normalize(rationale);
    }

    public AgentRuntimeDecision withProviderUsage(AgentRuntimeProviderUsage usage) {
        if (usage == null) {
            return this;
        }
        return new AgentRuntimeDecision(type, target, arguments, rationale, usage);
    }

    public static AgentRuntimeDecision finalAnswer(String answer) {
        return finalAnswer(answer, List.of());
    }

    public static AgentRuntimeDecision finalAnswer(String answer, List<UUID> usedEvidenceIds) {
        return new AgentRuntimeDecision(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                null,
                AgentRuntimeFinalAnswerArguments.fromAnswer(answer, usedEvidenceIds).toMap(),
                "Финальный ответ"
        );
    }

    public static AgentRuntimeDecision capabilitySearch(Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.CAPABILITY_SEARCH, "CAPABILITY_SEARCH", arguments, rationale);
    }

    public static AgentRuntimeDecision capabilityDescribe(String capabilityName, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.CAPABILITY_DESCRIBE, capabilityName, Map.of(), rationale);
    }

    public static AgentRuntimeDecision sessionSearch(Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.SESSION_SEARCH, "SESSION_SEARCH", arguments, rationale);
    }

    public static AgentRuntimeDecision skillView(String skillName, Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.SKILL_VIEW, skillName, arguments, rationale);
    }

    public static AgentRuntimeDecision memoryPropose(Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.MEMORY_PROPOSE, "MEMORY_PROPOSE", arguments, rationale);
    }

    public static AgentRuntimeDecision skillUpdatePropose(String skillName, Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE, skillName, arguments, rationale);
    }

    public static AgentRuntimeDecision callAgent(String agentName, Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.CALL_AGENT, agentName, arguments, rationale);
    }

    public static AgentRuntimeDecision delegateTask(String agentName, Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.DELEGATE_TASK, agentName, arguments, rationale);
    }

    public static AgentRuntimeDecision callPipeline(String pipelineName, Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.CALL_PIPELINE, pipelineName, arguments, rationale);
    }

    public static AgentRuntimeDecision deterministicCommand(Map<String, Object> command, String rationale) {
        return new AgentRuntimeDecision(
                AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                "DETERMINISTIC_COMMAND",
                command == null ? Map.of() : command,
                rationale
        );
    }

    public static AgentRuntimeDecision callRag(Map<String, Object> arguments, String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.CALL_RAG, "CALL_RAG", arguments, rationale);
    }

    public static AgentRuntimeDecision controlledStop(String rationale) {
        return new AgentRuntimeDecision(AgentRuntimeDecisionType.CONTROLLED_STOP, null, Map.of(), rationale);
    }

    /**
     * Returns a controlled terminal response with explicit user-facing text.
     *
     * <p>This is intentionally separate from {@link #finalAnswer(String)}: a clarification or
     * safe stop is not a successful grounded answer and therefore must not be promoted to
     * {@code COMPLETED} merely because it contains useful text.</p>
     */
    public static AgentRuntimeDecision controlledStopWithAnswer(String answer, String rationale) {
        String normalizedAnswer = normalize(answer);
        return new AgentRuntimeDecision(
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                null,
                normalizedAnswer == null ? Map.of() : Map.of("answer", normalizedAnswer),
                rationale
        );
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
