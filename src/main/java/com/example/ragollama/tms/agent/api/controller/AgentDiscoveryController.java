package com.example.ragollama.tms.agent.api.controller;

import com.example.ragollama.tms.agent.domain.model.AgentType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * API для обнаружения и получения информации об агентах.
 * Выделен из TmsAgentController для соблюдения SRP.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Discovery", description = "API для обнаружения доступных агентов")
public class AgentDiscoveryController {

    @GetMapping
    @Operation(summary = "Получить список доступных агентов")
    public Mono<ResponseEntity<List<AgentType.AgentInfo>>> getAvailableAgents() {
        List<AgentType.AgentInfo> agents = List.of(AgentType.values()).stream()
                .map(AgentType::toAgentInfo)
                .toList();
        return Mono.just(ResponseEntity.ok(agents));
    }

    @GetMapping("/for-status/{status}")
    @Operation(summary = "Получить агентов, доступных для статуса тест-кейса")
    public Mono<ResponseEntity<List<AgentType.AgentInfo>>> getAgentsForStatus(
            @PathVariable String status) {
        List<AgentType.AgentInfo> agents = AgentType.getAgentsForStatus(status).stream()
                .map(AgentType::toAgentInfo)
                .toList();
        return Mono.just(ResponseEntity.ok(agents));
    }

    @GetMapping("/{agentName}/info")
    @Operation(summary = "Получить информацию об агенте по имени")
    public Mono<ResponseEntity<AgentType.AgentInfo>> getAgentInfo(
            @PathVariable String agentName) {
        AgentType type = AgentType.fromNameOrAlias(agentName);
        if (type == null) {
            return Mono.just(ResponseEntity.notFound().build());
        }
        return Mono.just(ResponseEntity.ok(type.toAgentInfo()));
    }
}
