package com.example.ragollama.agent.registry.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.registry.AgentRegistryService;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.Map;

/**
 * Контроллер для реестра агентов в режиме "только чтение".
 * Предоставляет информацию о всех доступных в системе агентах.
 */
@RestController
@RequestMapping("/api/v1/registry/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Marketplace & Registry", description = "API для получения информации об агентах")
public class AgentRegistryController {

    private final AgentRegistryService agentRegistryService;
    private final AgentOrchestratorService orchestratorService;

    /**
     * Возвращает список всех зарегистрированных в данный момент агентов.
     *
     * @return Список определений агентов.
     */
    @GetMapping
    @Operation(summary = "Получить список всех зарегистрированных агентов")
    public Collection<AgentDefinition> listAgents() {
        return agentRegistryService.getAllAgents();
    }

    /**
     * Запускает одиночного агента в тестовом режиме с предоставленными аргументами.
     *
     * @param agentName Имя агента для запуска.
     * @param arguments Карта с аргументами для агента.
     * @return {@link Mono} с результатом работы агента.
     */
    @PostMapping("/{agentName}/test")
    @Operation(summary = "Запустить одиночного агента в тестовом режиме")
    public Mono<AgentResult> testAgent(@PathVariable String agentName, @RequestBody Map<String, Object> arguments) {
        return orchestratorService.invokeSingle(agentName, new AgentContext(arguments));
    }
}
