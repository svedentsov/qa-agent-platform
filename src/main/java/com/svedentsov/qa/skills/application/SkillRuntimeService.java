package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.assistant.contract.AssistantAgentInvocation;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SkillRuntimeService {

    private final SkillService skillService;
    private final SkillValidationService validationService;
    private final List<SkillRuntimeVersionSelector> versionSelectors;

    public Mono<List<AssistantAgentInvocation>> hydrateAgents(List<AssistantAgentInvocation> agents, UUID runId) {
        if (agents == null || agents.isEmpty()) {
            return Mono.just(List.of());
        }
        return Flux.fromIterable(agents)
                .concatMap(agent -> resolveForAgent(agent.id(), agent.skillIds(), agent.skills(), runId)
                        .map(agent::withResolvedSkills))
                .collectList();
    }

    public Mono<List<AssistantSkillInvocation>> resolveForAgent(
            String agentId,
            List<String> skillIds,
            List<AssistantSkillInvocation> inlineSkills,
            UUID runId
    ) {
        if (skillIds != null && !skillIds.isEmpty()) {
            return resolvePersisted(skillIds, agentId, runId);
        }
        if (agentId != null && !agentId.isBlank()) {
            return resolvePersisted(List.of(), agentId, runId)
                    .flatMap(resolved -> resolved.isEmpty()
                            ? Mono.just(validateInlineSkills(inlineSkills))
                            : Mono.just(resolved));
        }
        return Mono.just(validateInlineSkills(inlineSkills));
    }

    private Mono<List<AssistantSkillInvocation>> resolvePersisted(
            List<String> skillIds,
            String agentId,
            UUID runId
    ) {
        return skillService.resolveSkillInvocationsUnrecorded(skillIds, agentId)
                .flatMap(skills -> selectRuntimeVersions(skills, agentId, runId))
                .flatMap(skills -> skillService.recordRunSnapshots(runId, agentId, skills)
                        .thenReturn(skills));
    }

    private Mono<List<AssistantSkillInvocation>> selectRuntimeVersions(
            List<AssistantSkillInvocation> skills,
            String agentId,
            UUID runId
    ) {
        if (versionSelectors == null || versionSelectors.isEmpty() || skills == null || skills.isEmpty()) {
            return Mono.just(skills == null ? List.of() : List.copyOf(skills));
        }
        if (versionSelectors.size() != 1) {
            return Mono.error(new IllegalStateException(
                    "Для выбора версии навыка должна быть ровно одна серверная реализация"));
        }
        if (runId == null) {
            return Mono.error(new IllegalArgumentException(
                    "runId обязателен для проверяемого выбора версии навыка"));
        }
        SkillRuntimeVersionSelector selector = versionSelectors.getFirst();
        return Flux.fromIterable(skills)
                .concatMap(skill -> selector.select(
                                new SkillRuntimeVersionSelector.SelectionRequest(agentId, runId, skill))
                        .switchIfEmpty(Mono.just(skill)))
                .collectList();
    }

    private List<AssistantSkillInvocation> validateInlineSkills(List<AssistantSkillInvocation> skills) {
        if (skills == null || skills.isEmpty()) {
            return List.of();
        }
        return skills.stream()
                .filter(skill -> skill != null && skill.skillMd() != null && !skill.skillMd().isBlank())
                .limit(20)
                .peek(skill -> {
                    SkillValidationService.SkillValidation validation = validationService.validateSkillMd(skill.skillMd());
                    if (validation.invalid()) {
                        throw new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Inline skill '%s' is invalid: %s".formatted(skill.name(), String.join(" ", validation.messages()))
                        );
                    }
                })
                .toList();
    }
}
