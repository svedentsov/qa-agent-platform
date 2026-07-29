package com.svedentsov.qa.shared.security;

import com.svedentsov.qa.orchestration.retirement.LegacyHttpTrafficObservationFilter;
import com.svedentsov.qa.orchestration.security.OrchestrationAuthorizationWebFilter;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.web.RateLimitFilter;
import com.svedentsov.qa.tms.infrastructure.config.WebConfig;
import com.svedentsov.qa.shared.security.auth.ApiAwareAuthenticationEntryPoint;
import com.svedentsov.qa.shared.security.auth.JsonAccessDeniedHandler;
import com.svedentsov.qa.shared.security.auth.SecurityJsonResponseWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebFluxTest(
        controllers = JwtIdentitySecurityConfigurationWebTest.JwtRoutes.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {
                        LegacyHttpTrafficObservationFilter.class,
                        OrchestrationAuthorizationWebFilter.class,
                        GlobalExceptionHandler.class,
                        RateLimitFilter.class,
                        WebConfig.class
                }
        ),
        properties = {
                "app.security.identity.jwt.enabled=true",
                "app.integrations.neo4j.password=test-only-password"
        }
)
@Import({
        JwtIdentitySecurityConfiguration.class,
        SecurityJsonResponseWriter.class,
        ApiAwareAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class
})
class JwtIdentitySecurityConfigurationWebTest {

    private final WebTestClient client;

    @MockBean
    private ReactiveJwtDecoder jwtDecoder;

    @Autowired
    JwtIdentitySecurityConfigurationWebTest(WebTestClient client) {
        this.client = client;
    }

    @Test
    void protectedApiRequiresBearerAndReturnsJson401() {
        client.get()
                .uri("/api/v1/jwt-protected")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
    }

    @Test
    void loginAuditShellAndStaticAssetsAreNotChallengedInJwtMode() {
        client.get()
                .uri("/login")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().doesNotExist("WWW-Authenticate");

        client.get()
                .uri("/audit")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().doesNotExist("WWW-Authenticate");

        client.get()
                .uri("/assets/app.js")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().doesNotExist("WWW-Authenticate");

    }

    @RestController
    public static class JwtRoutes {

        @GetMapping("/api/v1/jwt-protected")
        String protectedApi() {
            return "protected";
        }

    }
}
