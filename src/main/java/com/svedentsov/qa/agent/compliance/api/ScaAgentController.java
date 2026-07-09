package com.svedentsov.qa.agent.compliance.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.compliance.api.dto.ScaRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/agents/sca")
@RequiredArgsConstructor
@Tag(name = "SCA Agents", description = "API для анализа лицензий и уязвимостей зависимостей")
public class ScaAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/scan-licenses")
    @Operation(summary = "Проверить лицензии зависимостей на соответствие политике")
    public Mono<List<AgentResult>> scanLicenses(@Valid @RequestBody ScaRequest request) {
        return orchestratorService.runPipeline("sca-compliance-pipeline", request.toAgentContext());
    }
}
