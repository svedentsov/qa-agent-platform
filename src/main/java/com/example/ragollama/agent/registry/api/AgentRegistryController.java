package com.example.ragollama.agent.registry.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.registry.AgentRegistryService;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.Map;

/**
 * Контроллер для динамического управления реестром агентов.
 */
@RestController
@RequestMapping("/api/v1/registry/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Marketplace & Registry", description = "API для динамического управления агентами")
public class AgentRegistryController {

    private final AgentRegistryService agentRegistryService;
    private final AgentOrchestratorService orchestratorService;

    /**
     * Регистрирует новый агент в системе "на лету".
     *
     * @param definition DTO с описанием агента.
     * @return {@link ResponseEntity} со статусом 200 OK.
     */
    @PostMapping
    @Operation(summary = "Зарегистрировать новый агент")
    public ResponseEntity<Void> registerAgent(@Valid @RequestBody AgentDefinition definition) {
        agentRegistryService.register(definition);
        return ResponseEntity.ok().build();
    }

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
     * Удаляет агент из реестра.
     *
     * @param agentName Имя агента для удаления.
     * @return {@link ResponseEntity} со статусом 204 No Content.
     */
    @DeleteMapping("/{agentName}")
    @Operation(summary = "Удалить агент из реестра")
    public ResponseEntity<Void> unregisterAgent(@PathVariable String agentName) {
        agentRegistryService.unregister(agentName);
        return ResponseEntity.noContent().build();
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
