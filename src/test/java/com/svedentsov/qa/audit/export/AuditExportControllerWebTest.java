package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.security.AuditQueryRateLimiter;
import com.svedentsov.qa.audit.security.AuditRecentAuthenticationPolicy;
import com.svedentsov.qa.audit.security.AuditScopeAuthorizer;
import com.svedentsov.qa.iam.api.IamAdminPermission;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditExportControllerWebTest {

    private static final UUID JOB_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("AUDIT_EXPORT")
    );

    @Test
    void createRequiresLiveExportScopeAndRecentAuthenticationAndNeverPutsTokenInUrl() {
        Fixture fixture = fixture(Mono.just(SCOPE), Mono.empty());
        when(fixture.exports.create(any(), any())).thenReturn(Mono.just(
                new AuditExportApiDtos.Created(JOB_ID, AuditExportStatus.PENDING, "one-time-token", NOW,
                        NOW.plusSeconds(900))
        ));

        fixture.client.post().uri("/api/v1/audit/exports")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"format\":\"CSV\",\"timezone\":\"UTC\"}")
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectHeader().value("Location", value -> assertThat(value)
                        .isEqualTo("/api/v1/audit/exports/" + JOB_ID)
                        .doesNotContain("one-time-token"))
                .expectBody()
                .jsonPath("$.downloadToken").isEqualTo("one-time-token");

        verify(fixture.recent).require(null);
        verify(fixture.exports).create(any(), any());
    }

    @Test
    void revokedPermissionStopsDownloadBeforeTokenOrArtifactAccess() {
        Fixture fixture = fixture(Mono.error(AuditQueryException.accessDenied()), Mono.empty());

        fixture.client.get().uri("/api/v1/audit/exports/" + JOB_ID + "/download")
                .header(AuditExportController.DOWNLOAD_TOKEN_HEADER, "a".repeat(43))
                .exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED");

        verify(fixture.exports, never()).download(any(), any(), any());
    }

    @Test
    void mutationAndDownloadContractsDeclareCriticalPermissionAndFreshAuthentication() throws Exception {
        Method create = AuditExportController.class.getMethod(
                "create", AuditExportApiDtos.CreateRequest.class, Authentication.class
        );
        Method download = AuditExportController.class.getMethod(
                "download", String.class, String.class, Authentication.class
        );
        for (Method method : List.of(create, download)) {
            IamAdminPermission permission = method.getAnnotation(IamAdminPermission.class);
            assertThat(permission.value()).isEqualTo(IamPermissionCatalog.AUDIT_EXPORT);
            assertThat(permission.freshAuthentication()).isTrue();
        }
    }

    private static Fixture fixture(Mono<AuditAuthorizedScope> scope, Mono<Void> recentDecision) {
        AuditExportService exports = mock(AuditExportService.class);
        AuditScopeAuthorizer scopes = mock(AuditScopeAuthorizer.class);
        AuditRecentAuthenticationPolicy recent = mock(AuditRecentAuthenticationPolicy.class);
        Authentication authentication = mock(Authentication.class);
        when(scopes.requireExportScope()).thenReturn(scope);
        when(recent.require(any())).thenReturn(recentDecision);
        AuditExportController controller = new AuditExportController(
                exports, scopes, recent,
                new AuditQueryRateLimiter(false, 100, 10, Duration.ofMinutes(1), 100,
                        java.time.Clock.systemUTC())
        );
        WebTestClient client = WebTestClient.bindToController(controller)
                .controllerAdvice(new AuditExportExceptionHandler())
                .webFilter((exchange, chain) -> chain.filter(exchange)
                        .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication)))
                .build();
        return new Fixture(exports, recent, authentication, client);
    }

    private record Fixture(
            AuditExportService exports,
            AuditRecentAuthenticationPolicy recent,
            Authentication authentication,
            WebTestClient client
    ) {
    }
}
