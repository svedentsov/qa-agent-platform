package com.svedentsov.qa.aiagenttesting.api.controller;

import com.svedentsov.qa.aiagenttesting.application.dto.AiAgentTestingStructureDtos.CapabilityDto;
import com.svedentsov.qa.aiagenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDryRunDto;
import com.svedentsov.qa.aiagenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanDto;
import com.svedentsov.qa.aiagenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanRequest;
import com.svedentsov.qa.aiagenttesting.application.dto.AiAgentTestingStructureDtos.StructureOverviewDto;
import com.svedentsov.qa.aiagenttesting.application.service.AiAgentTestingStructureService;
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
@Tag(name = "AI Agent Testing Structure", description = "Architecture, capabilities, and deterministic testing plans")
public class AiAgentTestingStructureController {

    private final AiAgentTestingStructureService structureService;

    @GetMapping("/structure")
    @Operation(summary = "Get AI Agent Testing module structure")
    public StructureOverviewDto getStructure() {
        return structureService.overview();
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get registered AI Agent Testing skills and tools")
    public List<CapabilityDto> getCapabilities() {
        return structureService.capabilities();
    }

    @PostMapping("/execution-plan")
    @Operation(summary = "Build deterministic quality execution plan for an agent scenario")
    public ExecutionPlanDto buildExecutionPlan(@RequestBody ExecutionPlanRequest request) {
        return structureService.plan(request);
    }

    @PostMapping("/dry-run")
    @Operation(summary = "Run deterministic AI Agent Testing skills against provided payloads")
    public Mono<ExecutionDryRunDto> dryRun(@RequestBody ExecutionPlanRequest request) {
        return structureService.dryRun(request);
    }
}
