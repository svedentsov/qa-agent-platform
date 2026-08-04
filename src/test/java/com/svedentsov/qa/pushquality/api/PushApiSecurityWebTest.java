package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.orchestration.retirement
        .LegacyHttpTrafficObservationFilter;
import com.svedentsov.qa.orchestration.security
        .OrchestrationAuthorizationWebFilter;
import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluationApplicationService;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushRowDetailService;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationService;
import com.svedentsov.qa.pushquality.application
        .PushSourceRowSummaryService;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.security.JwtIdentitySecurityConfiguration;
import com.svedentsov.qa.shared.security.auth.ApiAwareAuthenticationEntryPoint;
import com.svedentsov.qa.shared.security.auth.JsonAccessDeniedHandler;
import com.svedentsov.qa.shared.security.auth.SecurityJsonResponseWriter;
import com.svedentsov.qa.shared.web.RateLimitFilter;
import com.svedentsov.qa.tms.infrastructure.config.WebConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.UUID;

@WebFluxTest(
        controllers = {
                PushRunController.class,
                PushRowController.class,
                PushExportController.class,
                PushMetricsController.class
        },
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
class PushApiSecurityWebTest {

    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );

    @Autowired
    private WebTestClient client;

    @MockBean
    private ReactiveJwtDecoder jwtDecoder;
    @MockBean
    private PushEvaluationApplicationService applicationService;
    @MockBean
    private PushEvaluationLifecycleService lifecycleService;
    @MockBean
    private PushMetricQueryService metricQueryService;
    @MockBean
    private PushEvaluationFilterParser filterParser;
    @MockBean
    private PushRowDetailService rowDetailService;
    @MockBean
    private PushSourceRowSummaryService rowSummaryService;
    @MockBean
    private PushRowEvaluationService rowEvaluationService;
    @MockBean
    private PushCorrectedRunService correctedRunService;
    @MockBean
    private PushEvaluationExportService exportService;
    @MockBean
    private PushAuditTransportVersionService transportVersionService;

    @Test
    void everySplitControllerRemainsBehindTheJsonAuthenticationEntryPoint() {
        List<String> representativeRoutes = List.of(
                "/api/v1/push-quality/projects",
                "/api/v1/push-evaluations/" + RUN_ID + "/rows",
                "/api/v1/push-evaluations/" + RUN_ID + "/dashboard",
                "/api/v1/push-evaluations/" + RUN_ID
                        + "/export?format=annotated_csv"
        );

        representativeRoutes.forEach(route -> client.get()
                .uri(route)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("AUTHENTICATION_REQUIRED"));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/start", RUN_ID)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("AUTHENTICATION_REQUIRED");
    }
}
