package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExtraction;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Проверяет DTO решения планировщика и преобразует его в решение агентской среды.
 */
final class AgentRuntimePlannerDecisionMapper {

    private final AgentRuntimePlannerCapabilityLookup capabilityLookup;

    AgentRuntimePlannerDecisionMapper(AgentRuntimePlannerCapabilityLookup capabilityLookup) {
        this.capabilityLookup = capabilityLookup == null ? new AgentRuntimePlannerCapabilityLookup() : capabilityLookup;
    }

    AgentRuntimeDecision toDecision(AgentRuntimePlannerDecisionDto dto, AgentCapabilityCatalog catalog) {
        if (dto == null || dto.type() == null || dto.type().isBlank()) {
            throw repair(
                    "Планировщик вернул пустой тип решения.",
                    AgentRuntimePlannerDecisionRepairDetails.emptyType(allowedDecisionTypes()).toMap()
            );
        }
        AgentRuntimeDecisionType type = decisionType(dto.type(), catalog);
        AgentRuntimePlannerDecisionArguments plannerArguments = AgentRuntimePlannerDecisionArguments.from(dto);
        Map<String, Object> arguments = plannerArguments.values();
        return switch (type) {
            case FINAL_ANSWER -> {
                String answer = plannerArguments.finalAnswerCandidate();
                if (answer == null || answer.isBlank() || thinkingOnly(answer)) {
                    throw repair(
                            "Планировщик вернул финальный ответ без пригодного текста ответа.",
                            AgentRuntimePlannerDecisionRepairDetails.finalAnswerMissing(arguments).toMap()
                    );
                }
                if (looksLikeToolCallAsData(answer)) {
                    throw repair(
                            "Планировщик вернул вызов инструмента как текст финального ответа вместо нативного вызова инструмента.",
                            AgentRuntimePlannerDecisionRepairDetails.toolCallAsData(answer).toMap()
                    );
                }
                AgentRuntimeFinalAnswerArguments finalAnswerArguments;
                try {
                    finalAnswerArguments = AgentRuntimeFinalAnswerArguments.fromAnswer(
                            answer,
                            plannerArguments.finalAnswerUsedEvidenceIds()
                    );
                } catch (IllegalArgumentException error) {
                    throw repair(
                            "Planner returned an invalid used-evidence manifest for FINAL_ANSWER.",
                            AgentRuntimePlannerDecisionRepairDetails.invalidUsedEvidenceManifest(arguments).toMap()
                    );
                }
                Map<String, Object> canonicalArguments = new LinkedHashMap<>(arguments);
                canonicalArguments.remove("used_evidence_ids");
                canonicalArguments.putAll(finalAnswerArguments.toMap());
                yield new AgentRuntimeDecision(
                        AgentRuntimeDecisionType.FINAL_ANSWER,
                        null,
                        canonicalArguments,
                        dto.rationale()
                );
            }
            case CAPABILITY_SEARCH -> AgentRuntimeDecision.capabilitySearch(arguments, dto.rationale());
            case SESSION_SEARCH -> AgentRuntimeDecision.sessionSearch(arguments, dto.rationale());
            case MEMORY_PROPOSE -> AgentRuntimeDecision.memoryPropose(arguments, dto.rationale());
            case SKILL_UPDATE_PROPOSE -> {
                String target = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        normalized(dto.target()),
                        plannerArguments.stringValue("skillId"),
                        plannerArguments.stringValue("id"),
                        plannerArguments.stringValue("name")
                );
                yield AgentRuntimeDecision.skillUpdatePropose(target, arguments, dto.rationale());
            }
            case CAPABILITY_DESCRIBE -> {
                String target = normalized(dto.target());
                if (!capabilityLookup.knownCapability(catalog, target)) {
                    throw repair(
                            "Планировщик выбрал неизвестную возможность для описания: " + target,
                            AgentRuntimePlannerDecisionRepairDetails
                                    .unknownTarget("CAPABILITY_DESCRIBE", target, capabilityLookup.knownCapabilityNames(catalog))
                                    .toMap()
                    );
                }
                yield AgentRuntimeDecision.capabilityDescribe(target, dto.rationale());
            }
            case SKILL_VIEW -> {
                String target = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        normalized(dto.target()),
                        plannerArguments.stringValue("id"),
                        plannerArguments.stringValue("skillId"),
                        plannerArguments.stringValue("name")
                );
                String skillTarget = capabilityLookup.knownSkillCapabilityName(catalog, target);
                if (skillTarget == null) {
                    throw repair(
                            "Планировщик выбрал недоступный навык агентского режима: " + target,
                            AgentRuntimePlannerDecisionRepairDetails
                                    .unknownTarget("SKILL_VIEW", target, capabilityLookup.knownSkillNames(catalog))
                                    .toMap()
                    );
                }
                yield AgentRuntimeDecision.skillView(skillTarget, arguments, dto.rationale());
            }
            case CALL_AGENT -> {
                String target = normalized(dto.target());
                if (!capabilityLookup.knownAgentTarget(catalog, target)) {
                    throw repair(
                            "Планировщик выбрал недоступного или невыполнимого агента: " + target,
                            AgentRuntimePlannerDecisionRepairDetails
                                    .unknownTarget("CALL_AGENT", target, capabilityLookup.executableAgentNames(catalog))
                                    .toMap()
                    );
                }
                yield AgentRuntimeDecision.callAgent(target, arguments, dto.rationale());
            }
            case DELEGATE_TASK -> {
                String target = normalized(dto.target());
                if (!capabilityLookup.knownAgentTarget(catalog, target)) {
                    throw repair(
                            "Планировщик выбрал недоступного или невыполнимого подагента: " + target,
                            AgentRuntimePlannerDecisionRepairDetails
                                    .unknownTarget("DELEGATE_TASK", target, capabilityLookup.executableAgentNames(catalog))
                                    .toMap()
                    );
                }
                yield AgentRuntimeDecision.delegateTask(target, arguments, dto.rationale());
            }
            case CALL_PIPELINE -> {
                String target = normalized(dto.target());
                if (!capabilityLookup.knownPipelineTarget(catalog, target)) {
                    throw repair(
                            "Планировщик выбрал недоступный или невыполнимый конвейер: " + target,
                            AgentRuntimePlannerDecisionRepairDetails
                                    .unknownTarget("CALL_PIPELINE", target, capabilityLookup.executablePipelineNames(catalog))
                                    .toMap()
                    );
                }
                yield AgentRuntimeDecision.callPipeline(target, arguments, dto.rationale());
            }
            case CALL_RAG -> AgentRuntimeDecision.callRag(arguments, dto.rationale());
            case SOURCE_LIST, SOURCE_RESOLVE, SOURCE_READ, SOURCE_SEARCH -> new AgentRuntimeDecision(
                    type,
                    type.name(),
                    arguments,
                    dto.rationale()
            );
            case DETERMINISTIC_COMMAND -> {
                try {
                    yield AgentRuntimeDecision.deterministicCommand(
                            DeterministicCommandExtraction.fromMap(arguments).toMap(),
                            dto.rationale()
                    );
                } catch (RuntimeException error) {
                    throw repair(
                            "Planner returned an invalid deterministic command payload.",
                            Map.of(
                                    "decisionType", AgentRuntimeDecisionType.DETERMINISTIC_COMMAND.name(),
                                    "errorType", error.getClass().getSimpleName()
                            )
                    );
                }
            }
            case CONTROLLED_STOP -> AgentRuntimeDecision.controlledStop(dto.rationale());
        };
    }

    private AgentRuntimeDecisionType decisionType(String rawType, AgentCapabilityCatalog catalog) {
        String normalized = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        try {
            return AgentRuntimeDecisionType.valueOf(normalized);
        } catch (IllegalArgumentException error) {
            String safelyRepaired = normalized.replace('-', '_').replace(' ', '_');
            if (!safelyRepaired.equals(normalized)) {
                try {
                    return AgentRuntimeDecisionType.valueOf(safelyRepaired);
                } catch (IllegalArgumentException ignored) {
                    // Переход к обычной ошибке восстановления с исходным значением.
                }
            }
            throw repair(
                    "Планировщик вернул неизвестный тип решения: " + rawType,
                    typeLooksLikeTarget(rawType, catalog)
                            ? AgentRuntimePlannerDecisionRepairDetails
                            .typeFieldContainsTarget(rawType, allowedDecisionTypes())
                            .toMap()
                            : AgentRuntimePlannerDecisionRepairDetails
                            .unknownDecisionType(rawType, allowedDecisionTypes())
                            .toMap()
            );
        }
    }

    private boolean typeLooksLikeTarget(String rawType, AgentCapabilityCatalog catalog) {
        String target = normalized(rawType);
        return capabilityLookup.knownCapability(catalog, target);
    }

    private List<String> allowedDecisionTypes() {
        return Arrays.stream(AgentRuntimeDecisionType.values())
                .map(Enum::name)
                .toList();
    }

    private boolean thinkingOnly(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("<thinking")
                || normalized.startsWith("thinking:")
                || normalized.equals("think")
                || normalized.equals("thinking")
                || normalized.contains("i should call a tool")
                || normalized.contains("i need to use a tool");
    }

    private boolean looksLikeToolCallAsData(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        boolean jsonLike = normalized.contains("{") || normalized.contains("[");
        return jsonLike && AgentRuntimeProviderDecisionAdapter.containsSerializedToolCall(value);
    }

    private String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private AgentRuntimePlannerRepairException repair(String summary, Map<String, Object> details) {
        return new AgentRuntimePlannerRepairException(summary, details);
    }
}

