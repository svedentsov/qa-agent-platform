package com.example.ragollama.agent.registry.api;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.registry.AgentRegistryService;
import com.example.ragollama.agent.registry.api.dto.AgentTestRequest;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/registry/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Marketplace & Registry", description = "API для получения информации об агентах")
public class AgentRegistryController {

    private final AgentRegistryService agentRegistryService;
    private final AgentOrchestratorService orchestratorService;

    @GetMapping
    @Operation(summary = "Получить список всех зарегистрированных агентов")
    public Flux<AgentDefinition> listAgents(
            @Parameter(description = "Фильтр по категории") 
            @RequestParam(required = false) AgentCategory category,
            @Parameter(description = "Фильтр по уровню")
            @RequestParam(required = false) String level,
            @Parameter(description = "Поиск по имени или описанию")
            @RequestParam(required = false) String query
    ) {
        var agents = agentRegistryService.getAllAgents();
        
        if (category != null) {
            agents = agents.stream()
                    .filter(a -> a.category() == category)
                    .toList();
        }
        
        if (level != null && !level.isEmpty()) {
            agents = agents.stream()
                    .filter(a -> a.level().name().equals(level))
                    .toList();
        }
        
        if (query != null && !query.isEmpty()) {
            String lowerQuery = query.toLowerCase();
            agents = agents.stream()
                    .filter(a -> a.name().toLowerCase().contains(lowerQuery) ||
                                 a.description().toLowerCase().contains(lowerQuery))
                    .toList();
        }
        
        return Flux.fromIterable(agents);
    }

    @GetMapping("/{agentName}")
    @Operation(summary = "Получить информацию об агенте по имени")
    public Mono<AgentDefinition> getAgent(
            @Parameter(description = "Имя агента")
            @PathVariable String agentName) {
        return Mono.justOrEmpty(agentRegistryService.getAgent(agentName)
                .flatMap(agent -> agentRegistryService.getAllAgents().stream()
                        .filter(def -> def.name().equals(agentName))
                        .findFirst()));
    }

    @GetMapping("/categories")
    @Operation(summary = "Получить список всех категорий агентов")
    public Flux<CategoryInfo> listCategories() {
        Map<AgentCategory, Long> counts = agentRegistryService.getAgentCountByCategory();
        return Flux.fromArray(AgentCategory.values())
                .map(cat -> new CategoryInfo(
                        cat.name(),
                        cat.getDisplayName(),
                        cat.getDescription(),
                        cat.getColor(),
                        cat.getIcon(),
                        counts.getOrDefault(cat, 0L)
                ));
    }

    @GetMapping("/categories/{category}")
    @Operation(summary = "Получить агентов по категории")
    public Flux<AgentDefinition> getAgentsByCategory(
            @Parameter(description = "Категория агентов")
            @PathVariable AgentCategory category) {
        return Flux.fromIterable(agentRegistryService.getAgentsByCategory(category));
    }

    @GetMapping("/stats")
    @Operation(summary = "Получить статистику по агентам")
    public Mono<AgentStats> getAgentStats() {
        var agents = agentRegistryService.getAllAgents();
        Map<AgentCategory, Long> byCategory = agentRegistryService.getAgentCountByCategory();
        
        Map<String, Long> byLevel = agents.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        a -> a.level().name(),
                        java.util.stream.Collectors.counting()
                ));
        
        long requiresApproval = agents.stream()
                .filter(AgentDefinition::requiresApproval)
                .count();
        
        return Mono.just(new AgentStats(
                agents.size(),
                byCategory,
                byLevel,
                requiresApproval
        ));
    }

    @PostMapping("/{agentName}/test")
    @Operation(summary = "Запустить одиночного агента в тестовом режиме")
    public Mono<AgentResult> testAgent(
            @Parameter(description = "Имя агента")
            @PathVariable String agentName, 
            @RequestBody @Valid AgentTestRequest request) {
        return orchestratorService.invokeSingle(agentName, new AgentContext(request.arguments()));
    }

    /**
     * Информация о категории для API.
     */
    public record CategoryInfo(
            String name,
            String displayName,
            String description,
            String color,
            String icon,
            long agentCount
    ) {}

    /**
     * Статистика по агентам.
     */
    public record AgentStats(
            long totalAgents,
            Map<AgentCategory, Long> byCategory,
            Map<String, Long> byLevel,
            long requiresApprovalCount
    ) {}
}
