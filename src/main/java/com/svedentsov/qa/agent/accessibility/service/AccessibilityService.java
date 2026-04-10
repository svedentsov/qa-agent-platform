package com.svedentsov.qa.agent.accessibility.service;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.accessibility.domain.AccessibilityAuditorAgent;
import com.svedentsov.qa.agent.accessibility.mappers.AccessibilityMapper;
import com.svedentsov.qa.agent.accessibility.model.AccessibilityReport;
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
