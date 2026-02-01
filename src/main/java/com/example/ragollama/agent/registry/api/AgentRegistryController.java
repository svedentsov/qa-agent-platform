package com.example.ragollama.agent.registry.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.registry.AgentRegistryService;
import com.example.ragollama.agent.registry.api.dto.AgentTestRequest;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/registry/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Marketplace & Registry", description = "API для получения информации об агентах")
public class AgentRegistryController {

    private final AgentRegistryService agentRegistryService;
    private final AgentOrchestratorService orchestratorService;

    @GetMapping
    @Operation(summary = "Получить список всех зарегистрированных агентов")
    public Flux<AgentDefinition> listAgents() {
        return Flux.fromIterable(agentRegistryService.getAllAgents());
    }

    @PostMapping("/{agentName}/test")
    @Operation(summary = "Запустить одиночного агента в тестовом режиме")
    public Mono<AgentResult> testAgent(@PathVariable String agentName, @RequestBody @Valid AgentTestRequest request) {
        return orchestratorService.invokeSingle(agentName, new AgentContext(request.arguments()));
    }
}
