package com.example.ragollama.agent.executive.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.executive.api.dto.PolicyGuardianRequest;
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
@RequestMapping("/api/v1/governance")
@RequiredArgsConstructor
@Tag(name = "Governance Agents", description = "API для запуска комплексных проверок соответствия")
public class PolicyGuardianController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/enforce-policies")
    @Operation(summary = "Проверить изменения на соответствие всем политикам (Quality Gate)")
    public Mono<List<AgentResult>> enforcePolicies(@Valid @RequestBody PolicyGuardianRequest request) {
        return orchestratorService.invoke("policy-and-safety-governor-pipeline", request.toAgentContext());
    }
}
