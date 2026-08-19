package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.iam.application.IamAdminService;
import com.svedentsov.qa.iam.application.IamSelfService;
import com.svedentsov.qa.iam.application.LoginThrottleAdministrationService;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.orchestration.retirement.LegacyHttpTrafficObservationFilter;
import com.svedentsov.qa.orchestration.security.OrchestrationAuthorizationWebFilter;
import com.svedentsov.qa.pushquality.api.PushAuditApiVersionWebFilter;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.security.CsrfTokenCookieWebFilter;
import com.svedentsov.qa.shared.security.RequestIdentityWebFilter;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.SessionIdentitySecurityConfiguration;
import com.svedentsov.qa.shared.security.auth.ApiAwareAuthenticationEntryPoint;
import com.svedentsov.qa.shared.security.auth.JsonAccessDeniedHandler;
import com.svedentsov.qa.shared.security.auth.SecurityJsonResponseWriter;
import com.svedentsov.qa.shared.web.RateLimitFilter;
import com.svedentsov.qa.tms.infrastructure.config.WebConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@WebFluxTest(
        controllers = {
                IamAdminController.class,
                IamSelfController.class,
                LoginThrottleAdminController.class
        },
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {
                        LegacyHttpTrafficObservationFilter.class,
                        OrchestrationAuthorizationWebFilter.class,
                        PushAuditApiVersionWebFilter.class,
                        GlobalExceptionHandler.class,
                        RateLimitFilter.class,
                        WebConfig.class
                }
        ),
        properties = {
                "app.security.identity.jwt.enabled=false",
                "app.security.identity.fixed-principal-enabled=false",
                "app.integrations.neo4j.password=test-only-password"
        }
)
@Import({
        SessionIdentitySecurityConfiguration.class,
        CsrfTokenCookieWebFilter.class,
        RequestIdentityWebFilter.class,
        SecurityContextAccessor.class,
        PermissionDecisionService.class,
        SecurityJsonResponseWriter.class,
        ApiAwareAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class,
        IamAdminHttpSecurityWebTest.TestBeans.class
})
class IamAdminHttpSecurityWebTest {

    private static final String TEST_IDENTITY_HEADER = "X-Test-Server-Identity";
    private static final UUID ADMIN_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("60000000-0000-0000-0000-000000000002");
    private static final String USER_PASSWORD = "irrelevant-in-header-backed-test";

    private final WebTestClient client;
    private final IamAdminService adminService;
    private final IamSelfService selfService;
    private final LoginThrottleAdministrationService loginThrottleAdministration;

    @Autowired
    IamAdminHttpSecurityWebTest(
            WebTestClient client,
            IamAdminService adminService,
            IamSelfService selfService,
            LoginThrottleAdministrationService loginThrottleAdministration
    ) {
        this.client = client;
        this.adminService = adminService;
        this.selfService = selfService;
        this.loginThrottleAdministration = loginThrottleAdministration;
    }

    @BeforeEach
    void resetService() {
        reset(adminService);
        reset(selfService);
        reset(loginThrottleAdministration);
    }

    @Test
    void authenticatedUserCanUpdateOnlyOwnProfileWithCsrf() {
        ResponseCookie csrf = csrf("ADMIN");
        when(selfService.updateProfile(
                any(IamUserPrincipal.class), eq("Updated Self"), anyString(), anyString()
        )).thenReturn(Mono.just("Updated Self"));

        client.patch()
                .uri("/api/v1/users/me")
                .header(TEST_IDENTITY_HEADER, "USER")
                .cookie(csrf.getName(), csrf.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("displayName", "Updated Self"))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
                .expectBody()
                .jsonPath("$.user.userId").isEqualTo(USER_ID.toString())
                .jsonPath("$.user.displayName").isEqualTo("Updated Self");

        verify(selfService).updateProfile(
                any(IamUserPrincipal.class), eq("Updated Self"), anyString(), anyString()
        );
    }

    @Test
    void selfProfileMutationRejectsMissingCsrfBeforeServiceInvocation() {
        client.patch()
                .uri("/api/v1/users/me")
                .header(TEST_IDENTITY_HEADER, "USER")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("displayName", "Updated Self"))
                .exchange()
                .expectStatus().isForbidden();

        verifyNoInteractions(selfService);
    }

    @Test
    void serviceIdentityCannotUseHumanSelfService() {
        ResponseCookie csrf = csrf("ADMIN");

        client.patch()
                .uri("/api/v1/users/me")
                .header(TEST_IDENTITY_HEADER, "SERVICE")
                .cookie(csrf.getName(), csrf.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("displayName", "Service Impersonation"))
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.code").isEqualTo("IAM_TRUSTED_PRINCIPAL_REQUIRED");

        verifyNoInteractions(selfService);
    }

    @Test
    void anonymousAdminApiReturnsJson401BeforeAnyApplicationServiceCall() {
        client.get()
                .uri("/api/v1/admin/users")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");

        verifyNoInteractions(adminService);
        verifyNoInteractions(loginThrottleAdministration);
    }

    @Test
    void userCannotUseArbitraryUserUuidAndLegacyHeadersCannotElevateIt() {
        UUID target = UUID.randomUUID();

        client.get()
                .uri("/api/v1/admin/users/{id}", target)
                .header(TEST_IDENTITY_HEADER, "USER_IAM")
                .header("X-User-Roles", "ROLE_ADMIN")
                .header("X-User-Permissions", IamPermissionCatalog.IAM_USERS_VIEW)
                .exchange()
                .expectStatus().isForbidden();

        verifyNoInteractions(adminService);
    }

    @Test
    void serviceIdentityCannotEnterBrowserIamEvenWithAdminAuthorities() {
        client.get()
                .uri("/api/v1/admin/users")
                .header(TEST_IDENTITY_HEADER, "SERVICE")
                .exchange()
                .expectStatus().isForbidden();

        verifyNoInteractions(adminService);
    }

    @Test
    void adminCanReadControlPlaneButUserCannotListIt() {
        when(adminService.listUsers(any()))
                .thenReturn(Mono.just(new IamAdminDtos.UserPage(List.of(), 0, 25, 0, 0)));

        client.get()
                .uri("/api/v1/admin/users")
                .header(TEST_IDENTITY_HEADER, "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL, value ->
                        assertThat(value).contains("no-store"))
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(0);

        verify(adminService).listUsers(any());

        reset(adminService);
        client.get()
                .uri("/api/v1/admin/users")
                .header(TEST_IDENTITY_HEADER, "USER")
                .exchange()
                .expectStatus().isForbidden();
        verifyNoInteractions(adminService);
    }

    @Test
    void authenticatedAdminMutationStillRequiresCsrfBeforeServiceInvocation() {
        UUID target = UUID.randomUUID();
        Map<String, Object> body = Map.of(
                "displayName", "Updated User",
                "email", "updated@example.test",
                "status", "ACTIVE",
                "version", 1,
                "reason", "security matrix"
        );

        client.patch()
                .uri("/api/v1/admin/users/{id}", target)
                .header(TEST_IDENTITY_HEADER, "ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.code").isEqualTo("ACCESS_DENIED");

        verifyNoInteractions(adminService);
    }

    @Test
    void validCsrfAndAdminPrincipalReachExactlyTheRequestedMutation() {
        UUID target = UUID.randomUUID();
        IamAdminDtos.UserDetail detail = userDetail(target);
        ResponseCookie csrf = csrf("ADMIN");
        when(adminService.updateUser(eq(target), any(UpdateUserRequest.class), any(IamAdminService.Actor.class)))
                .thenReturn(Mono.just(detail));

        client.patch()
                .uri("/api/v1/admin/users/{id}", target)
                .header(TEST_IDENTITY_HEADER, "ADMIN")
                .cookie(csrf.getName(), csrf.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "displayName", "Updated User",
                        "email", "updated@example.test",
                        "status", "ACTIVE",
                        "version", 1,
                        "reason", "approved change"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(target.toString())
                .jsonPath("$.displayName").isEqualTo("Updated User");

        verify(adminService).updateUser(
                eq(target), any(UpdateUserRequest.class), any(IamAdminService.Actor.class));
    }

    @Test
    void everyAdminRouteRejectsAnonymousUserInjectedIamAndServicePrincipalsBeforeService() {
        ResponseCookie csrf = csrf("ADMIN");

        assertControlPlaneDenied(null, csrf, HttpStatus.UNAUTHORIZED);
        assertControlPlaneDenied("USER", csrf, HttpStatus.FORBIDDEN);
        assertControlPlaneDenied("USER_IAM", csrf, HttpStatus.FORBIDDEN);
        assertControlPlaneDenied("SERVICE", csrf, HttpStatus.FORBIDDEN);

        verifyNoInteractions(adminService);
        verifyNoInteractions(loginThrottleAdministration);
    }

    @Test
    void adminWithValidCsrfCanReachEveryControlPlaneHandler() {
        ResponseCookie csrf = csrf("ADMIN");
        UUID userId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        Instant expiresAt = Instant.parse("2026-07-17T00:00:00Z");
        IamAdminDtos.UserDetail detail = userDetail(userId);
        IamAdminDtos.RoleSummary role = new IamAdminDtos.RoleSummary(
                roleId, "CUSTOM", "Custom", "Custom role",
                false, false, true, false,
                Set.of(IamPermissionCatalog.PLATFORM_USE), 1, 1, 1
        );
        when(adminService.listUsers(any()))
                .thenReturn(Mono.just(new IamAdminDtos.UserPage(List.of(), 0, 25, 0, 0)));
        when(adminService.createUser(any(CreateUserRequest.class), any(IamAdminService.Actor.class)))
                .thenReturn(Mono.just(new IamAdminDtos.CreatedUser(detail, "temporary-secret", expiresAt)));
        when(adminService.getUser(userId)).thenReturn(Mono.just(detail));
        when(adminService.updateUser(eq(userId), any(UpdateUserRequest.class), any(IamAdminService.Actor.class)))
                .thenReturn(Mono.just(detail));
        when(adminService.deleteUser(
                eq(userId), any(DeleteUserRequest.class), any(IamAdminService.Actor.class), any(IamUserPrincipal.class)))
                .thenReturn(Mono.empty());
        when(adminService.replaceAccess(
                eq(userId), any(UpdateUserAccessRequest.class), any(IamAdminService.Actor.class), any(IamUserPrincipal.class)))
                .thenReturn(Mono.just(detail));
        when(adminService.resetTemporaryPassword(
                eq(userId), any(), any(IamAdminService.Actor.class), any(IamUserPrincipal.class)))
                .thenReturn(Mono.just(new IamAdminDtos.TemporaryPassword("temporary-secret", expiresAt)));
        when(adminService.revokeSessions(eq(userId), any(), any(IamAdminService.Actor.class)))
                .thenReturn(Mono.empty());
        IamAdminDtos.ProjectMembership membership =
                new IamAdminDtos.ProjectMembership(
                        membershipId,
                        projectId,
                        userId,
                        "member",
                        "Member",
                        ADMIN_ID,
                        "approved",
                        Instant.parse("2026-07-16T00:00:00Z"),
                        null,
                        null,
                        null,
                        1
                );
        IamAdminDtos.ProjectMembershipMutation membershipMutation =
                new IamAdminDtos.ProjectMembershipMutation(membership, true);
        when(adminService.listProjectMemberships(projectId, false))
                .thenReturn(Mono.just(List.of(membership)));
        when(adminService.grantProjectMembership(
                eq(projectId), eq(userId), any(GrantProjectMembershipRequest.class),
                any(IamAdminService.Actor.class), any(IamUserPrincipal.class)))
                .thenReturn(Mono.just(membershipMutation));
        when(adminService.revokeProjectMembership(
                eq(projectId), eq(membershipId), any(RevokeProjectMembershipRequest.class),
                any(IamAdminService.Actor.class), any(IamUserPrincipal.class)))
                .thenReturn(Mono.just(membershipMutation));
        when(adminService.listRoles()).thenReturn(Mono.just(List.of(role)));
        when(adminService.getRole(roleId)).thenReturn(Mono.just(role));
        when(adminService.replaceRolePermissions(
                eq(roleId), any(UpdateRolePermissionsRequest.class), any(IamAdminService.Actor.class)))
                .thenReturn(Mono.just(new IamAdminDtos.RoleImpact(role, 1, true)));
        when(adminService.listPermissions()).thenReturn(Mono.just(List.of()));
        when(loginThrottleAdministration.reset(anyString(), anyString(), any()))
                .thenReturn(Mono.empty());

        exchange(HttpMethod.GET, "/api/v1/admin/users", "ADMIN", csrf, null, HttpStatus.OK);
        exchange(HttpMethod.POST, "/api/v1/admin/users", "ADMIN", csrf, createBody(), HttpStatus.CREATED);
        exchange(HttpMethod.GET, "/api/v1/admin/users/" + userId, "ADMIN", csrf, null, HttpStatus.OK);
        exchange(HttpMethod.PATCH, "/api/v1/admin/users/" + userId, "ADMIN", csrf, updateBody(), HttpStatus.OK);
        exchange(HttpMethod.DELETE, "/api/v1/admin/users/" + userId, "ADMIN_FRESH", csrf,
                Map.of("version", 1, "reason", "approved"), HttpStatus.NO_CONTENT);
        exchange(HttpMethod.PUT, "/api/v1/admin/users/" + userId + "/access", "ADMIN", csrf,
                accessBody(roleId), HttpStatus.OK);
        exchange(HttpMethod.POST, "/api/v1/admin/users/" + userId + "/temporary-password", "ADMIN", csrf,
                Map.of("reason", "approved"), HttpStatus.OK);
        exchange(HttpMethod.POST, "/api/v1/admin/users/" + userId + "/sessions/revoke", "ADMIN", csrf,
                Map.of("reason", "approved"), HttpStatus.NO_CONTENT);
        exchange(HttpMethod.GET, "/api/v1/admin/projects/" + projectId + "/memberships",
                "ADMIN", csrf, null, HttpStatus.OK);
        exchange(HttpMethod.PUT,
                "/api/v1/admin/projects/" + projectId + "/memberships/" + userId,
                "ADMIN_FRESH", csrf, Map.of("reason", "approved"), HttpStatus.OK);
        exchange(HttpMethod.DELETE,
                "/api/v1/admin/projects/" + projectId + "/memberships/" + membershipId,
                "ADMIN_FRESH", csrf,
                Map.of("revision", 1, "reason", "approved"), HttpStatus.OK);
        exchange(HttpMethod.GET, "/api/v1/admin/roles", "ADMIN", csrf, null, HttpStatus.OK);
        exchange(HttpMethod.GET, "/api/v1/admin/roles/" + roleId, "ADMIN", csrf, null, HttpStatus.OK);
        exchange(HttpMethod.PUT, "/api/v1/admin/roles/" + roleId + "/permissions", "ADMIN", csrf,
                rolePermissionsBody(), HttpStatus.OK);
        exchange(HttpMethod.GET, "/api/v1/admin/permissions", "ADMIN", csrf, null, HttpStatus.OK);
        exchange(HttpMethod.POST, "/api/v1/admin/login-throttle/reset", "ADMIN_FRESH", csrf,
                Map.of("username", "target.user", "reason", "approved"),
                HttpStatus.NO_CONTENT);
    }

    private void assertControlPlaneDenied(
            String identity,
            ResponseCookie csrf,
            HttpStatus expectedStatus
    ) {
        UUID userId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        exchange(HttpMethod.GET, "/api/v1/admin/users", identity, csrf, null, expectedStatus);
        exchange(HttpMethod.POST, "/api/v1/admin/users", identity, csrf, createBody(), expectedStatus);
        exchange(HttpMethod.GET, "/api/v1/admin/users/" + userId, identity, csrf, null, expectedStatus);
        exchange(HttpMethod.PATCH, "/api/v1/admin/users/" + userId, identity, csrf, updateBody(), expectedStatus);
        exchange(HttpMethod.DELETE, "/api/v1/admin/users/" + userId, identity, csrf,
                Map.of("version", 1, "reason", "test"), expectedStatus);
        exchange(HttpMethod.PUT, "/api/v1/admin/users/" + userId + "/access", identity, csrf,
                accessBody(roleId), expectedStatus);
        exchange(HttpMethod.POST, "/api/v1/admin/users/" + userId + "/temporary-password", identity, csrf,
                Map.of("reason", "test"), expectedStatus);
        exchange(HttpMethod.POST, "/api/v1/admin/users/" + userId + "/sessions/revoke", identity, csrf,
                Map.of("reason", "test"), expectedStatus);
        exchange(HttpMethod.GET, "/api/v1/admin/projects/" + projectId + "/memberships",
                identity, csrf, null, expectedStatus);
        exchange(HttpMethod.PUT,
                "/api/v1/admin/projects/" + projectId + "/memberships/" + userId,
                identity, csrf, Map.of("reason", "test"), expectedStatus);
        exchange(HttpMethod.DELETE,
                "/api/v1/admin/projects/" + projectId + "/memberships/" + membershipId,
                identity, csrf, Map.of("revision", 1, "reason", "test"), expectedStatus);
        exchange(HttpMethod.GET, "/api/v1/admin/roles", identity, csrf, null, expectedStatus);
        exchange(HttpMethod.GET, "/api/v1/admin/roles/" + roleId, identity, csrf, null, expectedStatus);
        exchange(HttpMethod.PUT, "/api/v1/admin/roles/" + roleId + "/permissions", identity, csrf,
                rolePermissionsBody(), expectedStatus);
        exchange(HttpMethod.GET, "/api/v1/admin/permissions", identity, csrf, null, expectedStatus);
        exchange(HttpMethod.POST, "/api/v1/admin/login-throttle/reset", identity, csrf,
                Map.of("username", "target.user", "reason", "test"), expectedStatus);
    }

    private void exchange(
            HttpMethod method,
            String uri,
            String identity,
            ResponseCookie csrf,
            Object body,
            HttpStatus expectedStatus
    ) {
        WebTestClient.RequestBodySpec request = client.method(method).uri(uri);
        if (identity != null) {
            request.header(TEST_IDENTITY_HEADER, identity);
        }
        if (csrf != null) {
            request.cookie(csrf.getName(), csrf.getValue())
                    .header("X-XSRF-TOKEN", csrf.getValue());
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).bodyValue(body);
        }
        request.exchange().expectStatus().isEqualTo(expectedStatus);
    }

    private Map<String, Object> createBody() {
        return Map.of(
                "username", "new.user",
                "displayName", "New User",
                "email", "new.user@example.test",
                "reason", "approved"
        );
    }

    private Map<String, Object> updateBody() {
        return Map.of(
                "displayName", "Updated User",
                "email", "updated@example.test",
                "status", "ACTIVE",
                "version", 1,
                "reason", "approved"
        );
    }

    private Map<String, Object> accessBody(UUID roleId) {
        return Map.of(
                "roleIds", List.of(roleId.toString()),
                "directPermissions", List.of(),
                "version", 1,
                "reason", "approved",
                "confirmed", true
        );
    }

    private Map<String, Object> rolePermissionsBody() {
        return Map.of(
                "permissions", List.of(IamPermissionCatalog.PLATFORM_USE),
                "version", 1,
                "reason", "approved"
        );
    }

    private ResponseCookie csrf(String identity) {
        when(adminService.listUsers(any()))
                .thenReturn(Mono.just(new IamAdminDtos.UserPage(List.of(), 0, 25, 0, 0)));
        EntityExchangeResult<byte[]> bootstrap = client.get()
                .uri("/api/v1/admin/users")
                .header(TEST_IDENTITY_HEADER, identity)
                .exchange()
                .expectStatus().isOk()
                .expectCookie().exists("XSRF-TOKEN")
                .expectBody()
                .returnResult();
        ResponseCookie cookie = bootstrap.getResponseCookies().getFirst("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        reset(adminService);
        return cookie;
    }

    private IamAdminDtos.UserDetail userDetail(UUID id) {
        return new IamAdminDtos.UserDetail(
                id,
                "updated.user",
                "Updated User",
                "updated@example.test",
                "ACTIVE",
                false,
                List.of(),
                Set.of(),
                List.of(),
                Instant.parse("2026-07-16T00:00:00Z"),
                Instant.parse("2026-07-16T00:00:00Z"),
                2
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {

        @Bean
        IamAdminService iamAdminService() {
            return mock(IamAdminService.class);
        }

        @Bean
        IamSelfService iamSelfService() {
            return mock(IamSelfService.class);
        }

        @Bean
        LoginThrottleAdministrationService loginThrottleAdministrationService() {
            return mock(LoginThrottleAdministrationService.class);
        }

        @Bean
        IamSecurityProperties iamSecurityProperties() {
            return new IamSecurityProperties();
        }

        @Bean
        IamIdentityRepository iamIdentityRepository() {
            return mock(IamIdentityRepository.class);
        }

        @Bean
        IamSecurityMetrics iamSecurityMetrics() {
            IamSecurityMetrics metrics = mock(IamSecurityMetrics.class);
            when(metrics.trackAdminMutation(anyString(), any(Mono.class)))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            return metrics;
        }

        @Bean
        AuditRuntimeSourceReceiptWriter auditRuntimeSourceReceiptWriter() {
            return AuditRuntimeSourceReceiptWriter.noopForIsolatedTests();
        }

        @Bean
        AuthorizationDeniedCanonicalAuditProducer authorizationDeniedCanonicalAuditProducer() {
            return AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests();
        }

        @Bean
        ReactiveUserDetailsService unusedReactiveUserDetailsService() {
            return username -> Mono.empty();
        }

        @Bean
        @Primary
        ServerSecurityContextRepository headerBackedSecurityContextRepository() {
            return new ServerSecurityContextRepository() {
                @Override
                public Mono<Void> save(ServerWebExchange exchange, SecurityContext context) {
                    return Mono.empty();
                }

                @Override
                public Mono<SecurityContext> load(ServerWebExchange exchange) {
                    String identity = exchange.getRequest().getHeaders().getFirst(TEST_IDENTITY_HEADER);
                    if ("ADMIN".equals(identity)) {
                        return Mono.just(context(principal(true, false)));
                    }
                    if ("ADMIN_FRESH".equals(identity)) {
                        return Mono.just(context(principal(
                                true, false, Instant.now()
                        )));
                    }
                    if ("USER".equals(identity)) {
                        return Mono.just(context(principal(false, false)));
                    }
                    if ("USER_IAM".equals(identity)) {
                        return Mono.just(context(principal(false, true)));
                    }
                    if ("SERVICE".equals(identity)) {
                        return Mono.just(serviceContext());
                    }
                    return Mono.empty();
                }
            };
        }

        private SecurityContext context(IamUserPrincipal principal) {
            Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                    principal, null, principal.getAuthorities());
            return new SecurityContextImpl(authentication);
        }

        private SecurityContext serviceContext() {
            List<GrantedAuthority> authorities = List.of(
                    new SimpleGrantedAuthority("ROLE_ADMIN"),
                    new SimpleGrantedAuthority(IamPermissionCatalog.IAM_USERS_VIEW)
            );
            Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                    "scheduler-service", null, authorities);
            return new SecurityContextImpl(authentication);
        }

        private IamUserPrincipal principal(boolean admin, boolean injectedIamPermissions) {
            return principal(
                    admin,
                    injectedIamPermissions,
                    Instant.parse("2026-07-16T00:00:00Z")
            );
        }

        private IamUserPrincipal principal(
                boolean admin,
                boolean injectedIamPermissions,
                Instant now
        ) {
            UUID id = admin ? ADMIN_ID : USER_ID;
            List<String> roles = List.of(admin ? "ROLE_ADMIN" : "ROLE_USER");
            Set<String> permissions = admin
                    ? IamPermissionCatalog.humanAdminWildcard()
                    : injectedIamPermissions
                    ? Set.of(
                            IamPermissionCatalog.PLATFORM_USE,
                            IamPermissionCatalog.IAM_USERS_VIEW,
                            IamPermissionCatalog.IAM_USERS_MANAGE,
                            IamPermissionCatalog.IAM_ROLES_VIEW,
                            IamPermissionCatalog.IAM_ROLES_MANAGE
                    )
                    : IamPermissionCatalog.defaultUserPermissions();
            List<GrantedAuthority> authorities = java.util.stream.Stream.concat(
                            roles.stream(), permissions.stream())
                    .map(SimpleGrantedAuthority::new)
                    .map(GrantedAuthority.class::cast)
                    .toList();
            return new IamUserPrincipal(
                    id,
                    IamAccountType.HUMAN,
                    IamIdentitySource.LOCAL,
                    admin ? "admin" : "user",
                    admin ? "Admin" : "User",
                    admin ? "admin@example.test" : "user@example.test",
                    "{noop}" + USER_PASSWORD,
                    IamUserStatus.ACTIVE,
                    true,
                    false,
                    null,
                    null,
                    admin ? "admin-stamp" : "user-stamp",
                    now,
                    now,
                    roles,
                    permissions,
                    authorities
            );
        }
    }
}
