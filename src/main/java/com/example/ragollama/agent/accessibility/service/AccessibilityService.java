package com.example.ragollama.agent.accessibility.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.accessibility.domain.AccessibilityAuditorAgent;
import com.example.ragollama.agent.accessibility.mappers.AccessibilityMapper;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class AccessibilityService {

    private final AgentOrchestratorService orchestratorService;
    private final AccessibilityMapper accessibilityMapper;

    public Mono<AccessibilityReport> audit(String htmlContent) {
        AgentContext context = new AgentContext(Map.of(AccessibilityAuditorAgent.HTML_CONTENT_KEY, htmlContent));
        return orchestratorService.invokeAndGetFinalResult("accessibility-audit-pipeline", context)
                .map(accessibilityMapper::toReport);
    }
}
