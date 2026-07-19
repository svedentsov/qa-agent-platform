package com.svedentsov.qa.orchestration.doctor;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentDoctorControllerBoundaryTest {
    private final AgentDoctorService service = mock(AgentDoctorService.class);
    private final OrchestrationResourceScopeAuthorizer authorizer =
        mock(OrchestrationResourceScopeAuthorizer.class);
    private final AgentDoctorController controller = new AgentDoctorController(service, authorizer);

    @Test
    void runScanAuthorizesNullAndExplicitProjectScopes() {
        when(authorizer.verifyStringScopes(null, null, null)).thenReturn(Mono.empty());
        when(authorizer.verifyStringScopes(null, "project", null)).thenReturn(Mono.empty());
        when(service.runScan(null)).thenReturn(Mono.empty());
        AgentDoctorApiDtos.RunHealthScanRequest request = new AgentDoctorApiDtos.RunHealthScanRequest(
            "agent", "mode", "project", Instant.EPOCH, Instant.EPOCH.plusSeconds(1), true);
        when(service.runScan(request)).thenReturn(Mono.empty());

        controller.runScan(null).block();
        controller.runScan(request).block();

        verify(authorizer).verifyStringScopes(null, null, null);
        verify(authorizer).verifyStringScopes(null, "project", null);
    }

    @Test
    void authenticatedActorRejectsMissingUntrustedAndNamelessIdentities() {
        assertThatThrownBy(() -> actor(null)).isInstanceOf(AccessDeniedException.class);

        ContextView absent = mock(ContextView.class);
        when(absent.hasKey(RequestIdentity.CONTEXT_KEY)).thenReturn(false);
        assertThatThrownBy(() -> actor(absent)).isInstanceOf(AccessDeniedException.class);

        RequestIdentity untrusted = identity(false, "user", "id");
        assertThatThrownBy(() -> actor(context(untrusted))).isInstanceOf(AccessDeniedException.class);

        RequestIdentity nullNames = identity(true, null, null);
        assertThatThrownBy(() -> actor(context(nullNames))).isInstanceOf(AccessDeniedException.class);
        RequestIdentity blankNames = identity(true, " ", " ");
        assertThatThrownBy(() -> actor(context(blankNames))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void authenticatedActorPrefersUserIdAndFallsBackToUsername() {
        assertThat(actor(context(identity(true, "username", "user-id")))).isEqualTo("user-id");
        assertThat(actor(context(identity(true, "username", null)))).isEqualTo("username");
        assertThat(actor(context(identity(true, "username", " ")))).isEqualTo("username");
    }

    private RequestIdentity identity(boolean trusted, String username, String userId) {
        RequestIdentity identity = mock(RequestIdentity.class);
        when(identity.trustedForWorkflow()).thenReturn(trusted);
        when(identity.username()).thenReturn(username);
        when(identity.userId()).thenReturn(userId);
        return identity;
    }

    private ContextView context(RequestIdentity identity) {
        ContextView context = mock(ContextView.class);
        when(context.hasKey(RequestIdentity.CONTEXT_KEY)).thenReturn(true);
        when(context.get(RequestIdentity.CONTEXT_KEY)).thenReturn(identity);
        return context;
    }

    private String actor(ContextView context) {
        try {
            Method method = AgentDoctorController.class.getDeclaredMethod("authenticatedActor", ContextView.class);
            method.setAccessible(true);
            return (String) method.invoke(controller, context);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
