package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;

@Component
public final class SpringQaAssistantAccessGuard implements QaAssistantAccessGuard {

    private final OrchestrationResourceScopeAuthorizer authorizer;

    public SpringQaAssistantAccessGuard(OrchestrationResourceScopeAuthorizer authorizer) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
    }

    @Override
    public Mono<Void> verify(AssistantScope scope) {
        return authorizer.verify(scope.tenantId(), scope.projectId(), scope.sessionId());
    }
}
