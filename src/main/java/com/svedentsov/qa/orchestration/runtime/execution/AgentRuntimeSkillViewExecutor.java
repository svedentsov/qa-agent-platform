package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeSkillViewArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Исполняет возможность {@code SKILL_VIEW}.
 *
 * <p>Исполнитель отделяет чтение навыка от общего фасада выполнения: проверяет
 * доступность навыка в каталоге возможностей с областью доступа, ищет владельца-пользовательского
 * агента, поднимает встроенный или сохраненный навык и формирует очищенное наблюдение.</p>
 */
final class AgentRuntimeSkillViewExecutor {

    private static final int MAX_SKILL_PROMPT_CHARS = 80_000;
    private static final int MAX_SKILL_FILE_CHARS = 12_000;

    private final SkillRuntimeService skillRuntimeService;

    AgentRuntimeSkillViewExecutor(SkillRuntimeService skillRuntimeService) {
        this.skillRuntimeService = skillRuntimeService;
    }

    Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        String target = AgentRuntimeSkillViewArguments.from(decision).target();
        if (!hasText(target)) {
            return Mono.just(failure(
                    decision,
                    "SKILL_VIEW",
                    "Нужно указать целевой навык.",
                    AgentRuntimeSkillViewFailureDetails.missingTarget().toMap()
            ));
        }

        AgentCapability capability = scopedSkillCapability(state == null ? null : state.catalog(), target);
        if (capability == null) {
            return Mono.just(failure(
                    decision,
                    "SKILL_VIEW",
                    "Целевой навык недоступен в текущем каталоге.",
                    AgentRuntimeSkillViewFailureDetails.unavailableTarget(target).toMap()
            ));
        }

        AgentInvocationDto ownerMention = skillOwnerMention(state, capability);
        if (ownerMention == null) {
            return Mono.just(failure(
                    decision,
                    "SKILL_VIEW",
                    "В состоянии среды выполнения отсутствует упоминание пользовательского агента-владельца.",
                    AgentRuntimeSkillViewFailureDetails.missingOwner(capability.name()).toMap()
            ));
        }

        SkillInvocationDto inlineSkill = findInlineSkill(ownerMention, capability);
        if (inlineSkill != null && hasText(inlineSkill.skillMd())) {
            return Mono.just(skillLoadedObservation(capability, ownerMention, inlineSkill, decision));
        }

        if (skillRuntimeService == null) {
            return Mono.just(failure(
                    decision,
                    "SKILL_VIEW",
                    "Сервис навыков среды выполнения недоступен.",
                    AgentRuntimeSkillViewFailureDetails
                            .serviceUnavailable(capability.name(), customAgentCapabilityName(ownerMention))
                            .toMap()
            ));
        }

        String skillId = selectedSkillId(capability);
        if (!hasText(skillId)) {
            return Mono.just(failure(
                    decision,
                    "SKILL_VIEW",
                    "Идентификатор выбранного навыка отсутствует.",
                    AgentRuntimeSkillViewFailureDetails
                            .missingSkillId(capability.name(), customAgentCapabilityName(ownerMention))
                            .toMap()
            ));
        }

        return skillRuntimeService.resolveForAgent(
                        ownerMention.id(),
                        List.of(skillId),
                        List.of(),
                        taskId
                )
                .map(UniversalAssistantContractMapper::toLegacySkillInvocations)
                .flatMap(skills -> {
                    SkillInvocationDto skill = findSkill(skills, capability);
                    if (skill == null) {
                        return Mono.just(failure(
                                decision,
                                "SKILL_VIEW",
                                "Не удалось разрешить выбранный навык.",
                                AgentRuntimeSkillViewFailureDetails
                                        .skillResolutionMiss(capability.name(), skillId, customAgentCapabilityName(ownerMention))
                                        .toMap()
                        ));
                    }
                    return Mono.just(skillLoadedObservation(capability, ownerMention, skill, decision));
                })
                .onErrorResume(error -> Mono.just(failure(
                        decision,
                        "SKILL_VIEW",
                        errorMessage(error),
                        AgentRuntimeSkillViewFailureDetails
                                .executionError(capability.name(), skillId, customAgentCapabilityName(ownerMention), error)
                                .toMap()
                )));
    }

    private AgentCapability scopedSkillCapability(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || !hasText(target)) {
            return null;
        }
        return allCapabilities(catalog)
                .filter(capability -> matchesSkillCapability(capability, target))
                .findFirst()
                .orElse(null);
    }

    private Stream<AgentCapability> allCapabilities(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return Stream.empty();
        }
        return Stream.concat(catalog.visible().stream(), catalog.deferrable().stream());
    }

    private boolean matchesSkillCapability(AgentCapability capability, String target) {
        if (capability == null || !hasText(target)) {
            return false;
        }
        if (capability.type() != AgentCapabilityType.SKILL
                || capability.requiresApproval()
                || !capability.availability().isAvailable()) {
            return false;
        }
        String normalizedTarget = target.trim();
        String skillId = selectedSkillId(capability);
        Object name = capability.metadata().get("name");
        return normalizedTarget.equals(capability.name())
                || capability.name().equals("skill:" + normalizedTarget)
                || normalizedTarget.equals(skillId)
                || normalizedTarget.equals(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(name));
    }

    private AgentInvocationDto skillOwnerMention(AgentRuntimeState state, AgentCapability capability) {
        if (state == null || state.request() == null || state.request().agentMentions() == null) {
            return null;
        }
        return state.request().agentMentions().stream()
                .filter(mention -> mention != null && mention.isCustomAgent())
                .filter(mention -> ownsSkill(mention, capability))
                .findFirst()
                .orElse(null);
    }

    private boolean ownsSkill(AgentInvocationDto mention, AgentCapability capability) {
        String ownerAgent = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                capability.metadata().get("ownerAgent")
        );
        if (hasText(ownerAgent)) {
            return ownerAgent.equals(customAgentCapabilityName(mention))
                    || ownerAgent.equals(mention.id())
                    || ownerAgent.equals(mention.name());
        }
        return findInlineSkill(mention, capability) != null
                || (mention.skillIds() != null && mention.skillIds().stream()
                .filter(skillId -> skillId != null)
                .anyMatch(skillId -> skillId.trim().equals(selectedSkillId(capability))));
    }

    private SkillInvocationDto findInlineSkill(AgentInvocationDto mention, AgentCapability capability) {
        if (mention == null || mention.skills() == null || mention.skills().isEmpty()) {
            return null;
        }
        return findSkill(mention.skills(), capability);
    }

    private SkillInvocationDto findSkill(List<SkillInvocationDto> skills, AgentCapability capability) {
        if (skills == null || skills.isEmpty()) {
            return null;
        }
        return skills.stream()
                .filter(skill -> skillMatches(skill, capability))
                .findFirst()
                .orElse(null);
    }

    private boolean skillMatches(SkillInvocationDto skill, AgentCapability capability) {
        if (skill == null || capability == null) {
            return false;
        }
        String skillId = selectedSkillId(capability);
        return matchesSkillToken(skill.id(), skillId)
                || matchesSkillToken(skill.name(), skillId)
                || matchesSkillToken(skill.id(), capability.name())
                || matchesSkillToken(skill.name(), capability.name());
    }

    private boolean matchesSkillToken(String rawValue, String rawTarget) {
        if (!hasText(rawValue) || !hasText(rawTarget)) {
            return false;
        }
        String value = rawValue.trim();
        String target = rawTarget.trim();
        return value.equals(target)
                || ("skill:" + value).equals(target)
                || value.equals(target.startsWith("skill:") ? target.substring("skill:".length()) : target);
    }

    private String selectedSkillId(AgentCapability capability) {
        if (capability == null) {
            return "";
        }
        Object id = capability.metadata().get("id");
        String idValue = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(id);
        if (hasText(idValue)) {
            return idValue.trim();
        }
        String capabilityName = capability.name();
        if (hasText(capabilityName) && capabilityName.startsWith("skill:")) {
            return capabilityName.substring("skill:".length()).trim();
        }
        return "";
    }

    private AgentRuntimeObservation skillLoadedObservation(
            AgentCapability capability,
            AgentInvocationDto ownerMention,
            SkillInvocationDto skill,
            AgentRuntimeDecision decision
    ) {
        Map<String, Object> details = new java.util.LinkedHashMap<>(
                AgentRuntimeSkillViewDetails.from(capability, ownerMention, skill).toMap()
        );
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        if (arguments.booleanValue("terminalAnswer")) {
            details.put("terminalAnswer", true);
            details.put("terminalAnswerReason", AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                    arguments.stringValue("terminalAnswerReason"),
                    "SKILL_VIEW_SUCCESS"
            ));
        }
        String displayName = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(skill.name(), skill.id(), capability.name());
        displayName = displayName == null ? "" : displayName;
        String traceMessage = "Навык " + displayName + " загружен для планировщика. Содержимое скрыто из трассы.";
        return new AgentRuntimeObservation(
                "SKILL_VIEW",
                AgentRuntimeObservation.Status.SUCCESS,
                "Навык " + displayName + " загружен для планировщика.",
                details,
                "tool",
                capability.name(),
                traceMessage,
                renderSkillForPlanner(skill)
        );
    }

    private String renderSkillForPlanner(SkillInvocationDto skill) {
        StringBuilder builder = new StringBuilder();
        builder.append("Содержимое навыка загружено для этого хода среды выполнения.\n");
        appendSkillLine(builder, "ID навыка", skill.id());
        appendSkillLine(builder, "Название", skill.name());
        appendSkillLine(builder, "Описание", skill.description());
        appendSkillLine(builder, "Версия", skill.version());
        appendSkillLine(builder, "ID версии", skill.versionId());
        appendSkillLine(builder, "Хэш содержимого", skill.contentHash());
        appendSkillLine(builder, "Валидация", skill.validationStatus());
        appendSkillLine(builder, "Тип источника", skill.sourceType());
        builder.append("\nSKILL.md:\n");
        appendBudgeted(builder, safeText(skill.skillMd()), MAX_SKILL_PROMPT_CHARS - builder.length());

        List<SkillInvocationFileDto> files = skill.filesOrEmpty();
        if (!files.isEmpty() && builder.length() < MAX_SKILL_PROMPT_CHARS) {
            builder.append("\n\nСопутствующие файлы:\n");
            for (SkillInvocationFileDto file : files) {
                if (file == null) {
                    continue;
                }
                if (builder.length() >= MAX_SKILL_PROMPT_CHARS) {
                    builder.append("- Дополнительные файлы пропущены: достигнут лимит контекста навыка.\n");
                    break;
                }
                builder.append("- `").append(safeText(file.path())).append("`");
                if (hasText(file.sha256())) {
                    builder.append(" (sha256: ").append(file.sha256().trim()).append(")");
                }
                builder.append('\n');
                String content = safeText(file.contentText());
                if (hasText(content)) {
                    builder.append("```").append(languageHint(file.path())).append('\n');
                    appendBudgeted(
                            builder,
                            content,
                            Math.min(MAX_SKILL_FILE_CHARS, MAX_SKILL_PROMPT_CHARS - builder.length())
                    );
                    builder.append("\n```\n");
                }
            }
        }
        return builder.toString().trim();
    }

    private void appendSkillLine(StringBuilder builder, String label, String value) {
        if (hasText(value)) {
            builder.append(label).append(": ").append(value.trim()).append('\n');
        }
    }

    private void appendBudgeted(StringBuilder builder, String content, int remainingBudget) {
        if (remainingBudget <= 0) {
            builder.append("[содержимое пропущено]");
            return;
        }
        if (content.length() <= remainingBudget) {
            builder.append(content);
            return;
        }
        builder.append(content, 0, Math.max(0, remainingBudget));
        builder.append("\n[содержимое обрезано]");
    }

    private String languageHint(String path) {
        String normalized = safeText(path).toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".json")) {
            return "json";
        }
        if (normalized.endsWith(".yml") || normalized.endsWith(".yaml")) {
            return "yaml";
        }
        if (normalized.endsWith(".java")) {
            return "java";
        }
        if (normalized.endsWith(".ts")) {
            return "typescript";
        }
        if (normalized.endsWith(".tsx")) {
            return "tsx";
        }
        if (normalized.endsWith(".md")) {
            return "markdown";
        }
        return "";
    }

    private String customAgentCapabilityName(AgentInvocationDto mention) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(mention.id(), mention.name(), "custom-agent");
    }

    private AgentRuntimeObservation failure(
            AgentRuntimeDecision decision,
            String capabilityName,
            String summary,
            Map<String, Object> details
    ) {
        Map<String, Object> result = new java.util.LinkedHashMap<>(details == null ? Map.of() : details);
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        if (arguments.booleanValue("terminalAnswer")) {
            result.put("terminalAnswer", true);
            result.put("terminalAnswerReason", AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                    arguments.stringValue("terminalFailureReason"),
                    "SKILL_VIEW_FAILURE"
            ));
        }
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                result
        );
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
