package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.application.IamSelfService;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.shared.security.auth.AuthSessionResponse;
import com.svedentsov.qa.shared.security.auth.AuthUser;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/me")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class IamSelfController {

    private final IamSelfService selfService;
    private final ServerSecurityContextRepository securityContextRepository;
    private final ServerCsrfTokenRepository csrfTokenRepository;

    public IamSelfController(
            IamSelfService selfService,
            ServerSecurityContextRepository securityContextRepository,
            ServerCsrfTokenRepository csrfTokenRepository
    ) {
        this.selfService = selfService;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    @PatchMapping
    public Mono<AuthSessionResponse> updateProfile(
            @Valid @RequestBody SelfProfileUpdateRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        preventCaching(exchange);
        return selfService.updateProfile(
                        principal,
                        request.displayName(),
                        correlationId(exchange, "profile-update-"),
                        remoteAddress(exchange)
                )
                .flatMap(displayName -> {
                    IamUserPrincipal refreshedPrincipal = principal.withDisplayName(displayName);
                    UsernamePasswordAuthenticationToken refreshedAuthentication =
                            UsernamePasswordAuthenticationToken.authenticated(
                                    refreshedPrincipal,
                                    null,
                                    refreshedPrincipal.getAuthorities()
                            );
                    refreshedAuthentication.setDetails(authentication.getDetails());
                    return securityContextRepository.save(
                                    exchange,
                                    new SecurityContextImpl(refreshedAuthentication)
                            )
                            .thenReturn(new AuthSessionResponse(AuthUser.from(refreshedAuthentication)));
                });
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> changePassword(
            @Valid @RequestBody PasswordChangeRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        return selfService.changePassword(
                        principal,
                        request.currentPassword(),
                        request.newPassword(),
                        correlationId(exchange, "password-change-"),
                        remoteAddress(exchange)
                )
                .then(securityContextRepository.save(exchange, null))
                .then(csrfTokenRepository.saveToken(exchange, null))
                .then(exchange.getSession().flatMap(WebSession::invalidate));
    }

    private IamUserPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof IamUserPrincipal principal)) {
            throw new IamApiException(
                    HttpStatus.FORBIDDEN,
                    "IAM_TRUSTED_PRINCIPAL_REQUIRED",
                    "A trusted database-backed human identity is required."
            );
        }
        return principal;
    }

    private String correlationId(ServerWebExchange exchange, String prefix) {
        String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        if (correlationId == null || correlationId.isBlank()) {
            return prefix + UUID.randomUUID();
        }
        String trimmed = correlationId.trim();
        return trimmed.length() <= 100 ? trimmed : trimmed.substring(0, 100);
    }

    private void preventCaching(ServerWebExchange exchange) {
        exchange.getResponse().getHeaders().setCacheControl("no-store");
        exchange.getResponse().getHeaders().setPragma("no-cache");
    }

    private String remoteAddress(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null) {
            return "unknown";
        }
        InetAddress address = remote.getAddress();
        return address == null ? remote.getHostString() : address.getHostAddress();
    }
}
