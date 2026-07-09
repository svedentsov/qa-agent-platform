package com.svedentsov.qa.agent.security.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.security.api.dto.SecurityScanRequest;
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
@RequestMapping("/api/v1/agents/security")
@RequiredArgsConstructor
@Tag(name = "Security Agents", description = "API для оркестрации сканирований безопасности")
public class SecurityAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/full-scan")
    @Operation(summary = "Провести полный аудит безопасности (SAST, RBAC, PII)")
    public Mono<List<AgentResult>> runFullSecurityScan(@Valid @RequestBody SecurityScanRequest request) {
        return orchestratorService.runPipeline("full-security-audit-pipeline", request.toAgentContext());
    }

    @PostMapping("/generate-rbac-fuzz-tests")
    @Operation(summary = "Сгенерировать Fuzzing-тесты для проверки RBAC",
            description = "Анализирует изменения в коде, извлекает правила RBAC, генерирует атакующие персоны и создает код теста для симуляции IDOR-атаки.")
    public Mono<List<AgentResult>> generateRbacFuzzTests(@Valid @RequestBody SecurityScanRequest request) {
        return orchestratorService.runPipeline("rbac-fuzzing-pipeline", request.toAgentContext());
    }
}
