package com.svedentsov.qa.agenttesting.api.controller;

import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.CapabilityDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDiagnosticsDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDryRunDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanRequest;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.StructureOverviewDto;
import com.svedentsov.qa.agenttesting.application.service.AiAgentTestingStructureService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/ai-agent-testing")
@RequiredArgsConstructor
@Tag(name = "Структура тестирования AI-агентов", description = "Архитектура, возможности и детерминированные планы тестирования")
public class AiAgentTestingStructureController {

    private final AiAgentTestingStructureService structureService;

    @GetMapping("/structure")
    @Operation(summary = "Получить структуру модуля тестирования AI-агентов")
    public StructureOverviewDto getStructure() {
        return structureService.overview();
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Получить зарегистрированные навыки и инструменты тестирования AI-агентов")
    public List<CapabilityDto> getCapabilities() {
        return structureService.capabilities();
    }

    @GetMapping("/execution-diagnostics")
    @Operation(summary = "Получить runtime-диагностику выполнения тестирования AI-агентов")
    public ExecutionDiagnosticsDto getExecutionDiagnostics() {
        return structureService.diagnostics();
    }

    @PostMapping("/execution-plan")
    @Operation(summary = "Построить детерминированный план проверки качества для агентского сценария")
    public ExecutionPlanDto buildExecutionPlan(@RequestBody ExecutionPlanRequest request) {
        return structureService.plan(request);
    }

    @PostMapping("/dry-run")
    @Operation(summary = "Запустить детерминированные навыки тестирования AI-агентов на переданных данных")
    public Mono<ExecutionDryRunDto> dryRun(@RequestBody ExecutionPlanRequest request) {
        return structureService.dryRun(request);
    }
}
