package com.svedentsov.qa.agent.compliance.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.compliance.api.dto.ComplianceEvidenceRequest;
import com.svedentsov.qa.agent.compliance.api.dto.PrivacyCheckRequest;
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
@RequestMapping("/api/v1/agents/compliance")
@RequiredArgsConstructor
@Tag(name = "Compliance Agents", description = "API для автоматизации сбора доказательств и проверок")
public class ComplianceAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/check-privacy")
    @Operation(summary = "Проверить код на соответствие политикам конфиденциальности")
    public Mono<List<AgentResult>> checkPrivacyCompliance(@Valid @RequestBody PrivacyCheckRequest request) {
        return orchestratorService.runPipeline("privacy-compliance-check-pipeline", request.toAgentContext());
    }

    @PostMapping("/gather-evidence")
    @Operation(summary = "Собрать доказательства для аудита соответствия")
    public Mono<List<AgentResult>> gatherComplianceEvidence(@Valid @RequestBody ComplianceEvidenceRequest request) {
        return orchestratorService.runPipeline("compliance-evidence-gathering-pipeline", request.toAgentContext());
    }
}
