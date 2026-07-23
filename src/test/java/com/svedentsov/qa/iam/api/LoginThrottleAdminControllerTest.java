package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.application.LoginThrottleAdministrationService;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.Authentication;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LoginThrottleAdminControllerTest {

    @Test
    void resetRequiresAdminPermissionAndPassesOnlyTrustedActorCoordinates() {
        LoginThrottleAdministrationService administration = mock(
                LoginThrottleAdministrationService.class
        );
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        LoginThrottleAdminController controller = new LoginThrottleAdminController(
                administration,
                permissions,
                new IamSecurityProperties(),
                new IamSecurityMetrics(registry)
        );
        UUID actorId = UUID.randomUUID();
        IamUserPrincipal principal = principal(actorId, Instant.now());
        Authentication authentication = authentication(principal);
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE))
                .thenReturn(Mono.empty());
        when(administration.reset(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.empty());

        controller.reset(
                new LoginThrottleResetRequest("target.user", "Verified support request"),
                authentication,
                MockServerWebExchange.from(MockServerHttpRequest
                        .post("/api/v1/admin/login-throttle/reset")
                        .header("X-Correlation-ID", "support-42")
                        .build())
        ).block();

        ArgumentCaptor<LoginThrottleAdministrationService.Actor> actor =
                ArgumentCaptor.forClass(LoginThrottleAdministrationService.Actor.class);
        verify(administration).reset(
                org.mockito.ArgumentMatchers.eq("target.user"),
                org.mockito.ArgumentMatchers.eq("Verified support request"),
                actor.capture()
        );
        assertThat(actor.getValue().userId()).isEqualTo(actorId);
        assertThat(actor.getValue().correlationId()).isEqualTo("support-42");
        assertThat(registry.counter(
                "iam.admin.mutations",
                "action", "reset_login_throttle",
                "outcome", "success"
        ).count()).isEqualTo(1.0d);
    }

    @Test
    void staleAdministratorCannotResetThrottleState() {
        LoginThrottleAdministrationService administration = mock(
                LoginThrottleAdministrationService.class
        );
        LoginThrottleAdminController controller = new LoginThrottleAdminController(
                administration,
                mock(PermissionDecisionService.class),
                new IamSecurityProperties(),
                new IamSecurityMetrics(new SimpleMeterRegistry())
        );
        Authentication authentication = authentication(principal(
                UUID.randomUUID(), Instant.now().minusSeconds(600)
        ));

        assertThatThrownBy(() -> controller.reset(
                new LoginThrottleResetRequest("target.user", "support"),
                authentication,
                MockServerWebExchange.from(MockServerHttpRequest
                        .post("/api/v1/admin/login-throttle/reset").build())
        )).isInstanceOf(IamApiException.class)
                .extracting(error -> ((IamApiException) error).code())
                .isEqualTo("RECENT_AUTH_REQUIRED");
        verifyNoInteractions(administration);
    }

    @Test
    void endpointContractRequiresFreshUserManagementPermission() throws Exception {
        Method endpoint = LoginThrottleAdminController.class.getDeclaredMethod(
                "reset",
                LoginThrottleResetRequest.class,
                Authentication.class,
                org.springframework.web.server.ServerWebExchange.class
        );
        IamAdminPermission policy = endpoint.getAnnotation(IamAdminPermission.class);

        assertThat(policy).isNotNull();
        assertThat(policy.value()).isEqualTo(IamPermissionCatalog.IAM_USERS_MANAGE);
        assertThat(policy.freshAuthentication()).isTrue();
    }

    private IamUserPrincipal principal(UUID userId, Instant authenticatedAt) {
        IamUserPrincipal principal = mock(IamUserPrincipal.class);
        when(principal.userId()).thenReturn(userId);
        when(principal.authenticatedAt()).thenReturn(authenticatedAt);
        return principal;
    }

    private Authentication authentication(IamUserPrincipal principal) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(principal);
        return authentication;
    }
}
