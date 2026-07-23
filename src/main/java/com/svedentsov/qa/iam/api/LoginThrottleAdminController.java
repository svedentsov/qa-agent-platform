package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.application.LoginThrottleAdministrationService;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/login-throttle")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public final class LoginThrottleAdminController {

    private final LoginThrottleAdministrationService administration;
    private final PermissionDecisionService permissions;
    private final IamSecurityProperties securityProperties;
    private final IamSecurityMetrics metrics;

    public LoginThrottleAdminController(
            LoginThrottleAdministrationService administration,
            PermissionDecisionService permissions,
            IamSecurityProperties securityProperties,
            IamSecurityMetrics metrics
    ) {
        this.administration = administration;
        this.permissions = permissions;
        this.securityProperties = securityProperties;
        this.metrics = metrics;
    }

    @PostMapping("/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @IamAdminPermission(
            value = IamPermissionCatalog.IAM_USERS_MANAGE,
            freshAuthentication = true
    )
    public Mono<Void> reset(
            @Valid @RequestBody LoginThrottleResetRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        requireFresh(principal);
        String correlationId = correlationId(exchange);
        Mono<Void> operation = permissions
                .requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> administration.reset(
                        request.username(),
                        request.reason(),
                        new LoginThrottleAdministrationService.Actor(
                                principal.userId(), correlationId
                        )
                )));
        return metrics.trackAdminMutation("reset_login_throttle", operation);
    }

    private IamUserPrincipal principal(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof IamUserPrincipal principal)) {
            throw new IamApiException(
                    HttpStatus.FORBIDDEN,
                    "IAM_TRUSTED_PRINCIPAL_REQUIRED",
                    "A trusted database-backed administrator identity is required."
            );
        }
        return principal;
    }

    private void requireFresh(IamUserPrincipal principal) {
        Instant authenticatedAt = principal.authenticatedAt();
        if (authenticatedAt == null || authenticatedAt.isBefore(
                Instant.now().minus(securityProperties.getRecentAuthenticationWindow())
        )) {
            throw new IamApiException(
                    HttpStatus.FORBIDDEN,
                    "RECENT_AUTH_REQUIRED",
                    "Recent authentication is required for this operation."
            );
        }
    }

    private String correlationId(ServerWebExchange exchange) {
        String value = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        if (value == null || value.isBlank()) {
            return "login-throttle-reset-" + UUID.randomUUID();
        }
        String trimmed = value.trim();
        return trimmed.length() <= 100 ? trimmed : trimmed.substring(0, 100);
    }
}
