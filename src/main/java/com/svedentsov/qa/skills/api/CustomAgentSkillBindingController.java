package com.svedentsov.qa.skills.api;

import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillBindingResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.UpdateAgentSkillBindingsRequest;
import com.svedentsov.qa.skills.application.SkillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/v1/custom-agents/{agentId}/skills")
@RequiredArgsConstructor
@Tag(name = "Custom Agent Skill Bindings", description = "Persisted skill bindings for builder-created agents")
public class CustomAgentSkillBindingController {

    private final SkillService skillService;

    @GetMapping
    @Operation(summary = "List skills attached to a custom agent")
    public Flux<SkillBindingResponse> list(@PathVariable String agentId) {
        return skillService.getAgentBindings(agentId);
    }

    @PutMapping
    @Operation(summary = "Replace custom agent skill bindings")
    public Flux<SkillBindingResponse> replace(
            @PathVariable String agentId,
            @Valid @RequestBody UpdateAgentSkillBindingsRequest request
    ) {
        return skillService.replaceAgentBindings(agentId, request.skills());
    }
}
