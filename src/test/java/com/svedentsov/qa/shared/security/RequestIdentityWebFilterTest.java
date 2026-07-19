package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdentityWebFilterTest {

    @Test
    void fixedServerPrincipalOverridesAllBrowserIdentityAndAuthorityHeaders() {
        RequestIdentityWebFilter filter = new RequestIdentityWebFilter();
        ReflectionTestUtils.setField(filter, "fixedPrincipalEnabled", true);
        ReflectionTestUtils.setField(filter, "defaultUsername", "fixed@example.test");
        ReflectionTestUtils.setField(filter, "defaultUserId", "fixed-1");
        ReflectionTestUtils.setField(filter, "fallbackRoles", List.of("ROLE_QA"));
        ReflectionTestUtils.setField(filter, "fallbackPermissions", List.of("AGENTOPS_VIEW"));
        ReflectionTestUtils.setField(filter, "fallbackProjectIds", List.of("project-a"));
        ReflectionTestUtils.setField(filter, "fallbackTenantIds", List.of("tenant-a"));
        org.springframework.web.server.ServerWebExchange exchange = MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/")
                        .header("X-User-Name", "attacker@example.test")
                        .header("X-User-Id", "attacker")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-User-Permissions", "AGENT_RUNTIME_APPROVAL_REVIEW")
                        .header("X-Authorized-Project-Ids", "all-projects")
                        .build()
        );
        AtomicReference<RequestIdentity> seen = new AtomicReference<>();
        WebFilterChain chain = ignored -> Mono.deferContextual(context -> {
            seen.set(context.get(RequestIdentity.CONTEXT_KEY));
            return Mono.empty();
        });

        filter.filter(exchange, chain).block();

        assertThat(seen.get()).isEqualTo(RequestIdentity.serverFixed(
                "fixed@example.test",
                "fixed-1",
                List.of("ROLE_QA"),
                List.of("AGENTOPS_VIEW"),
                List.of("project-a"),
                List.of("tenant-a")
        ));
    }

    @Test
    void ordinaryHeaderIdentityRemainsExplicitlyUntrustedForWorkflowAuthority() {
        RequestIdentityWebFilter filter = new RequestIdentityWebFilter();
        ReflectionTestUtils.setField(filter, "fixedPrincipalEnabled", false);
        ReflectionTestUtils.setField(filter, "defaultUsername", "");
        ReflectionTestUtils.setField(filter, "defaultUserId", "");
        ReflectionTestUtils.setField(filter, "fallbackRoles", List.of());
        ReflectionTestUtils.setField(filter, "fallbackPermissions", List.of());
        ReflectionTestUtils.setField(filter, "fallbackProjectIds", List.of());
        ReflectionTestUtils.setField(filter, "fallbackTenantIds", List.of());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/")
                        .header("X-User-Name", "attacker@example.test")
                        .header("X-User-Roles", "ADMIN")
                        .build()
        );
        AtomicReference<RequestIdentity> seen = new AtomicReference<>();
        AtomicReference<org.springframework.http.HttpHeaders> seenHeaders = new AtomicReference<>();

        filter.filter(exchange, filteredExchange -> Mono.deferContextual(context -> {
            seen.set(context.get(RequestIdentity.CONTEXT_KEY));
            seenHeaders.set(filteredExchange.getRequest().getHeaders());
            return Mono.empty();
        })).block();

        assertThat(seen.get().trustLevel()).isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
        assertThat(seen.get().trustedForWorkflow()).isFalse();
        assertThat(seen.get().authorities()).isEmpty();
        assertThat(seen.get().projectIds()).isEmpty();
        assertThat(seen.get().tenantIds()).isEmpty();
        assertThat(seenHeaders.get().getFirst("X-User-Name")).isNull();
        assertThat(seenHeaders.get().getFirst("X-User-Roles")).isNull();
    }

    @Test
    void verifiedJwtClaimsProduceTrustedIdentity() {
        RequestIdentityWebFilter filter = new RequestIdentityWebFilter();
        ReflectionTestUtils.setField(filter, "fixedPrincipalEnabled", false);
        ReflectionTestUtils.setField(filter, "defaultUsername", "");
        Jwt jwt = Jwt.withTokenValue("verified-token")
                .header("alg", "RS256")
                .subject("user-42")
                .claim("preferred_username", "qa.lead@example.test")
                .claim("roles", List.of("qa"))
                .claim("permissions", List.of("agentops_view"))
                .claim("project_ids", List.of("project-a"))
                .claim("tenant_ids", List.of("tenant-a"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("SCOPE_openid")),
                "qa.lead@example.test"
        );
        authentication.setAuthenticated(true);
        org.springframework.web.server.ServerWebExchange exchange = MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/").build()
        ).mutate().principal(Mono.just(authentication)).build();
        AtomicReference<RequestIdentity> seen = new AtomicReference<>();

        filter.filter(exchange, ignored -> Mono.deferContextual(context -> {
            seen.set(context.get(RequestIdentity.CONTEXT_KEY));
            return Mono.empty();
        })).block();

        assertThat(seen.get().trustLevel()).isEqualTo(RequestIdentity.TrustLevel.AUTHENTICATED);
        assertThat(seen.get().trustedForWorkflow()).isTrue();
        assertThat(seen.get().roles()).containsExactly("ROLE_QA");
        assertThat(seen.get().permissions()).containsExactly("AGENTOPS_VIEW");
        assertThat(seen.get().projectIds()).containsExactly("project-a");
        assertThat(seen.get().tenantIds()).containsExactly("tenant-a");
    }

    @Test
    void sessionPrincipalSeparatesServerRolesAndPermissions() {
        RequestIdentityWebFilter filter = new RequestIdentityWebFilter();
        ReflectionTestUtils.setField(filter, "fixedPrincipalEnabled", false);
        ReflectionTestUtils.setField(filter, "defaultUsername", "");
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                "qa.lead@example.test",
                null,
                List.of(
                        new SimpleGrantedAuthority("ROLE_ADMIN"),
                        new SimpleGrantedAuthority("AGENTOPS_VIEW")
                )
        );
        org.springframework.web.server.ServerWebExchange exchange = MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/")
                        .header("X-User-Name", "attacker@example.test")
                        .header("X-User-Id", "attacker-id")
                        .header("X-User-Roles", "ROLE_SUPER_ADMIN")
                        .header("X-User-Permissions", "EVERYTHING")
                        .build()
        ).mutate().principal(Mono.just(authentication)).build();
        AtomicReference<RequestIdentity> seen = new AtomicReference<>();
        AtomicReference<org.springframework.http.HttpHeaders> seenHeaders = new AtomicReference<>();

        filter.filter(exchange, filteredExchange -> Mono.deferContextual(context -> {
            seen.set(context.get(RequestIdentity.CONTEXT_KEY));
            seenHeaders.set(filteredExchange.getRequest().getHeaders());
            return Mono.empty();
        })).block();

        assertThat(seen.get().trustLevel()).isEqualTo(RequestIdentity.TrustLevel.AUTHENTICATED);
        assertThat(seen.get().roles()).containsExactly("ROLE_ADMIN");
        assertThat(seen.get().permissions()).containsExactly("AGENTOPS_VIEW");
        assertThat(seenHeaders.get().getFirst("X-User-Name")).isEqualTo("qa.lead@example.test");
        assertThat(seenHeaders.get().getFirst("X-User-Id")).isEqualTo("qa.lead@example.test");
        assertThat(seenHeaders.get().getFirst("X-User-Roles")).isEqualTo("ROLE_ADMIN");
        assertThat(seenHeaders.get().getFirst("X-User-Permissions")).isEqualTo("AGENTOPS_VIEW");
    }
}
