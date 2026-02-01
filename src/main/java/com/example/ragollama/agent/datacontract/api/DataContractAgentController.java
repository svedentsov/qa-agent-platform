package com.example.ragollama.agent.datacontract.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.datacontract.api.dto.DataContractRequest;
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
@RequestMapping("/api/v1/agents/contracts")
@RequiredArgsConstructor
@Tag(name = "Data Contract Agents", description = "API для проверки совместимости DTO")
public class DataContractAgentController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/enforce")
    @Operation(summary = "Проверить DTO на наличие ломающих изменений")
    public Mono<List<AgentResult>> enforceDataContract(@Valid @RequestBody DataContractRequest request) {
        return orchestratorService.invoke("data-contract-enforcement-pipeline", request.toAgentContext());
    }
}
