package com.svedentsov.qa.shared.security;

import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Component
@Order(0)
public class RequestIdentityWebFilter implements WebFilter {

    private static final String USER_NAME_HEADER = "X-User-Name";
    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String USER_ROLES_HEADER = "X-User-Roles";
    private static final String USER_PERMISSIONS_HEADER = "X-User-Permissions";
    private static final String PROJECT_IDS_HEADER = "X-Project-Ids";
    private static final String TENANT_IDS_HEADER = "X-Tenant-Ids";
    private static final List<String> LEGACY_IDENTITY_HEADERS = List.of(
            USER_NAME_HEADER,
            USER_ID_HEADER,
            USER_ROLES_HEADER,
            USER_PERMISSIONS_HEADER,
            PROJECT_IDS_HEADER,
            TENANT_IDS_HEADER,
            "X-Authorized-Project-Ids",
            "X-Authorized-Tenant-Ids"
    );

    @Value("${app.security.identity.fallback-username:}")
    private String defaultUsername;

    @Value("${app.security.identity.fallback-user-id:}")
    private String defaultUserId;

    @Value("${app.security.identity.fixed-principal-enabled:false}")
    private boolean fixedPrincipalEnabled;

    @Value("${app.security.identity.fallback-roles:}")
    private List<String> fallbackRoles;

    @Value("${app.security.identity.fallback-permissions:}")
    private List<String> fallbackPermissions;

    @Value("${app.security.identity.fallback-project-ids:}")
    private List<String> fallbackProjectIds;

    @Value("${app.security.identity.fallback-tenant-ids:}")
    private List<String> fallbackTenantIds;

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        if (fixedPrincipalEnabled) {
            return continueWith(chain, exchange, RequestIdentity.serverFixed(
                    defaultUsername,
                    defaultUserId,
                    fallbackRoles,
                    fallbackPermissions,
                    fallbackProjectIds,
                    fallbackTenantIds
            ));
        }
        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .cast(Authentication.class)
                .filter(authentication -> authentication.isAuthenticated()
                        && !(authentication instanceof AnonymousAuthenticationToken))
                .map(this::fromAuthentication)
                .switchIfEmpty(Mono.fromSupplier(() -> new RequestIdentity(
                        null, null, List.of(), List.of(), List.of(), List.of(),
                        RequestIdentity.TrustLevel.CLIENT_ASSERTED
                )))
                .flatMap(identity -> continueWith(chain, exchange, identity));
    }

    private Mono<Void> continueWith(WebFilterChain chain, ServerWebExchange exchange, RequestIdentity identity) {
        ServerWebExchange authoritativeExchange = exchange.mutate()
                .request(request -> request.headers(headers -> {
                    LEGACY_IDENTITY_HEADERS.forEach(headers::remove);
                    if (!identity.trustedForWorkflow()) {
                        return;
                    }
                    setHeader(headers, USER_NAME_HEADER, identity.username());
                    setHeader(headers, USER_ID_HEADER, identity.userId());
                    setHeader(headers, USER_ROLES_HEADER, identity.roles());
                    setHeader(headers, USER_PERMISSIONS_HEADER, identity.permissions());
                    setHeader(headers, PROJECT_IDS_HEADER, identity.projectIds());
                    setHeader(headers, TENANT_IDS_HEADER, identity.tenantIds());
                }))
                .build();
        return chain.filter(authoritativeExchange)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private void setHeader(org.springframework.http.HttpHeaders headers, String name, String value) {
        if (value != null && !value.isBlank()) {
            headers.set(name, value.trim());
        }
    }

    private void setHeader(org.springframework.http.HttpHeaders headers, String name, List<String> values) {
        if (values != null && !values.isEmpty()) {
            headers.set(name, String.join(",", values));
        }
    }

    private RequestIdentity fromAuthentication(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            Map<String, Object> claims = jwtAuthentication.getToken().getClaims();
            String username = firstText(stringClaim(claims, "preferred_username"), authentication.getName());
            String userId = firstText(stringClaim(claims, "sub"), username);
            return RequestIdentity.authenticated(
                    username,
                    userId,
                    stringListClaim(claims, "roles"),
                    stringListClaim(claims, "permissions"),
                    stringListClaim(claims, "project_ids"),
                    stringListClaim(claims, "tenant_ids")
            );
        }
        if (authentication.getPrincipal() instanceof IamUserPrincipal principal) {
            return RequestIdentity.authenticated(
                    principal.getUsername(),
                    principal.userId().toString(),
                    principal.roles(),
                    principal.permissions().stream().sorted().toList(),
                    principal.projectIds(),
                    List.of()
            );
        }
        List<String> authorities = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority != null && !authority.isBlank())
                .toList();
        return RequestIdentity.authenticated(
                authentication.getName(),
                authentication.getName(),
                authorities.stream().filter(authority -> authority.startsWith("ROLE_")).toList(),
                authorities.stream().filter(authority -> !authority.startsWith("ROLE_")).toList(),
                List.of(),
                List.of()
        );
    }

    private List<String> stringListClaim(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        if (value instanceof List<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private String stringClaim(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        return value == null ? null : String.valueOf(value);
    }

    private String firstText(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }
}
