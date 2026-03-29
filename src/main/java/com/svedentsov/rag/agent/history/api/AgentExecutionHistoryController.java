package com.svedentsov.rag.agent.history.api;

import com.svedentsov.rag.agent.history.AgentExecutionHistoryService;
import com.svedentsov.rag.agent.history.AgentExecutionStats;
import com.svedentsov.rag.agent.history.dto.AgentExecutionHistoryDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * REST API для работы с историей запусков агентов.
 */
@RestController
@RequestMapping("/api/v1/agent-executions")
@RequiredArgsConstructor
@Tag(name = "Agent Execution History", description = "API для работы с историей запусков AI-агентов")
public class AgentExecutionHistoryController {

    private final AgentExecutionHistoryService historyService;

    @GetMapping
    @Operation(summary = "Получить последние запуски агентов с пагинацией")
    public Flux<AgentExecutionHistoryDto> getRecentExecutions(
            @Parameter(description = "Номер страницы (начиная с 0)")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Размер страницы")
            @RequestParam(defaultValue = "20") int size) {
        return historyService.getRecentExecutions(page, size)
                .map(AgentExecutionHistoryDto::fromEntity);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить детали запуска по ID")
    public Mono<AgentExecutionHistoryDto> getById(
            @Parameter(description = "ID записи истории")
            @PathVariable UUID id) {
        return historyService.getById(id)
                .map(AgentExecutionHistoryDto::fromEntity);
    }

    @GetMapping("/agent/{agentName}")
    @Operation(summary = "Получить историю запусков конкретного агента")
    public Flux<AgentExecutionHistoryDto> getAgentHistory(
            @Parameter(description = "Имя агента")
            @PathVariable String agentName,
            @Parameter(description = "Максимальное количество записей")
            @RequestParam(defaultValue = "50") int limit) {
        return historyService.getAgentHistory(agentName, limit)
                .map(AgentExecutionHistoryDto::fromEntity);
    }

    @GetMapping("/agent/{agentName}/stats")
    @Operation(summary = "Получить статистику по агенту")
    public Mono<AgentExecutionStats> getAgentStats(
            @Parameter(description = "Имя агента")
            @PathVariable String agentName) {
        return historyService.getAgentStats(agentName);
    }

    @GetMapping("/search")
    @Operation(summary = "Поиск запусков по имени агента")
    public Flux<AgentExecutionHistoryDto> searchByAgentName(
            @Parameter(description = "Поисковый запрос")
            @RequestParam String query,
            @Parameter(description = "Максимальное количество записей")
            @RequestParam(defaultValue = "20") int limit) {
        return historyService.searchByAgentName(query, limit)
                .map(AgentExecutionHistoryDto::fromEntity);
    }

    @GetMapping("/pipeline/{executionId}")
    @Operation(summary = "Получить все запуски в рамках одного выполнения пайплайна")
    public Flux<AgentExecutionHistoryDto> getPipelineExecutionSteps(
            @Parameter(description = "ID выполнения пайплайна")
            @PathVariable UUID executionId) {
        return historyService.getPipelineExecutionSteps(executionId)
                .map(AgentExecutionHistoryDto::fromEntity);
    }

    @GetMapping("/between")
    @Operation(summary = "Получить запуски за период времени")
    public Flux<AgentExecutionHistoryDto> getExecutionsBetween(
            @Parameter(description = "Начало периода")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime start,
            @Parameter(description = "Конец периода")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime end,
            @Parameter(description = "Максимальное количество записей")
            @RequestParam(defaultValue = "100") int limit) {
        return historyService.getExecutionsBetween(start, end, limit)
                .map(AgentExecutionHistoryDto::fromEntity);
    }

    @GetMapping("/test-case/{testCaseId}")
    @Operation(summary = "Получить историю запусков для конкретного тест-кейса")
    public Flux<AgentExecutionHistoryDto> getTestCaseHistory(
            @Parameter(description = "ID тест-кейса")
            @PathVariable UUID testCaseId,
            @Parameter(description = "Номер страницы (начиная с 0)")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Размер страницы")
            @RequestParam(defaultValue = "20") int size) {
        return historyService.getTestCaseHistory(testCaseId)
                .map(AgentExecutionHistoryDto::fromEntity);
    }
}
