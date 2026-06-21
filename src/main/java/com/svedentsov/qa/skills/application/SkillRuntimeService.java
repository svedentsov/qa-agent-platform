package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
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

    public Mono<List<AgentInvocationDto>> hydrateAgents(List<AgentInvocationDto> agents, UUID runId) {
        if (agents == null || agents.isEmpty()) {
            return Mono.just(List.of());
        }
        return Flux.fromIterable(agents)
                .concatMap(agent -> resolveForAgent(agent.id(), agent.skillIds(), agent.skills(), runId)
                        .map(agent::withResolvedSkills))
                .collectList();
    }

    public Mono<List<SkillInvocationDto>> resolveForAgent(
            String agentId,
            List<String> skillIds,
            List<SkillInvocationDto> inlineSkills,
            UUID runId
    ) {
        if (skillIds != null && !skillIds.isEmpty()) {
            return skillService.resolveSkillInvocations(skillIds, agentId, runId);
        }
        if (agentId != null && !agentId.isBlank()) {
            return skillService.resolveSkillInvocations(List.of(), agentId, runId)
                    .flatMap(resolved -> resolved.isEmpty()
                            ? Mono.just(validateInlineSkills(inlineSkills))
                            : Mono.just(resolved));
        }
        return Mono.just(validateInlineSkills(inlineSkills));
    }

    private List<SkillInvocationDto> validateInlineSkills(List<SkillInvocationDto> skills) {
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
