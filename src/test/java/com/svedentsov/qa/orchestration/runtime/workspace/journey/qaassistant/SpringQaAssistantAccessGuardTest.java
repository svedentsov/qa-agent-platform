package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpringQaAssistantAccessGuardTest {

    @Test
    void delegatesTheExactAssistantScopeToTheServerAuthorizer() {
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        QaAssistantContracts.AssistantScope scope = QaAssistantTestFixtures.scope();
        when(authorizer.verify(scope.tenantId(), scope.projectId(), scope.sessionId())).thenReturn(Mono.empty());

        StepVerifier.create(new SpringQaAssistantAccessGuard(authorizer).verify(scope))
                .verifyComplete();

        verify(authorizer).verify(scope.tenantId(), scope.projectId(), scope.sessionId());
    }

    @Test
    void rejectsConstructionWithoutTheServerAuthorizer() {
        assertThatThrownBy(() -> new SpringQaAssistantAccessGuard(null))
                .isInstanceOf(NullPointerException.class);
    }
}
