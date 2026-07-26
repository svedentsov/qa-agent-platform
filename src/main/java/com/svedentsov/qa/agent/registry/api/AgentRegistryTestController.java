package com.svedentsov.qa.agent.registry.api;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.api.dto.AgentTestRequest;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/registry/agents")
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.security",
        name = "agent-test-endpoint-enabled",
        havingValue = "true"
)
public class AgentRegistryTestController {

    private static final String AGENT_MODE = "AGENT";

    private final AgentRegistryService agentRegistryService;
    private final AgentPipelineExecutionService orchestratorService;
    private final PermissionDecisionService permissionDecisionService;
    private final SecurityContextAccessor securityContextAccessor;
    private final WorkflowAclGrantResolver workflowAclGrantResolver;
    private final AgentExecutionSafetyPolicy safetyPolicy;

    @PostMapping("/{agentName}/test")
    @Operation(summary = "Запустить безопасного одиночного агента в административном тестовом режиме")
    public Mono<AgentResult> testAgent(
            @Parameter(description = "Имя агента")
            @PathVariable String agentName,
            @RequestBody @Valid AgentTestRequest request
    ) {
        return permissionDecisionService.require(IamPermissionCatalog.ORCHESTRATION_ADMIN)
                .then(Mono.defer(securityContextAccessor::getCurrentTrustedIdentity))
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "Для тестового запуска требуется доверенная пользовательская identity"
                )))
                .flatMap(identity -> Mono.justOrEmpty(agentRegistryService.getDefinition(agentName))
                        .switchIfEmpty(Mono.error(new AccessDeniedException(
                                "Агент недоступен для прямого тестового запуска"
                        )))
                        .flatMap(definition -> {
                            if (safetyPolicy.requiresControlledExecution(definition)) {
                                return Mono.error(new AccessDeniedException(
                                        "Агент с контролируемыми эффектами нельзя запускать через универсальный test-endpoint"
                                ));
                            }
                            return orchestratorService.runSingleAgent(
                                    agentName,
                                    authoritativeContext(request.arguments(), identity)
                            );
                        }));
    }

    private AgentContext authoritativeContext(Map<String, Object> arguments, RequestIdentity identity) {
        AgentContext secured = WorkflowSecurityContext.applyAuthoritativeIdentity(
                new AgentContext(arguments),
                identity,
                workflowAclGrantResolver.resolve(identity)
        );
        Map<String, Object> payload = new LinkedHashMap<>(secured.payload());
        payload.put("mode", AGENT_MODE);
        return new AgentContext(secured.sessionId(), secured.traceId(), payload);
    }
}
