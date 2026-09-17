package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.orchestration.retirement
        .LegacyHttpTrafficObservationFilter;
import com.svedentsov.qa.orchestration.security
        .OrchestrationAuthorizationWebFilter;
import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestResultService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorHistoryService;
import com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetService;
import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationRescoreService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorResultsQueryService;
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
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.UUID;

@WebFluxTest(
        controllers = {
                PushRunController.class,
                PushRowController.class,
                PushExportController.class,
                PushMetricsController.class,
                PushEvaluatorTestRunController.class,
                PushEvaluatorTestResultController.class,
                PushEvaluatorHistoryController.class,
                PushProjectSemanticBudgetController.class,
                PushGoldenExecutionIntakeController.class,
                PushGoldenExecutionIntakeAuditController.class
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
@ContextConfiguration(classes = PushApiSecurityWebTest.SliceApplication.class)
class PushApiSecurityWebTest {

    @SpringBootConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class SliceApplication {
    }

    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );

    @Autowired
    private WebTestClient client;

    @MockBean
    private ReactiveJwtDecoder jwtDecoder;
    @MockBean
    private PushEvaluationUploadService uploadService;
    @MockBean
    private PushEvaluationStartService startService;
    @MockBean
    private PushEvaluationRescoreService rescoreService;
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
    private PushEvaluatorResultsQueryService evaluatorResultsQueryService;
    @MockBean
    private PushRowEvaluationService rowEvaluationService;
    @MockBean
    private PushCorrectedRunService correctedRunService;
    @MockBean
    private PushEvaluationExportService exportService;
    @MockBean
    private PushAuditTransportVersionService transportVersionService;
    @MockBean
    private PushEvaluatorTestRunService evaluatorTestRuns;
    @MockBean
    private PushEvaluatorTestResultService evaluatorTestResults;
    @MockBean
    private PushEvaluatorHistoryService evaluatorHistory;
    @MockBean
    private PushProjectSemanticBudgetService projectBudgets;

    @MockBean
    private com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakePreparationService goldenPreparation;
    @MockBean
    private com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakeService goldenIntake;
    @MockBean
    private com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakeAuditService goldenIntakeAudit;

    @Test
    void goldenIntakeAuditRequiresAuthenticationBeforeServiceWork() {
        client.get().uri("/api/v1/projects/"+RUN_ID+"/push-quality/golden-datasets/"+RUN_ID
            +"/execution-candidates/"+RUN_ID+"/intakes").exchange().expectStatus().isUnauthorized()
            .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        org.mockito.Mockito.verifyNoInteractions(goldenIntakeAudit);
    }

    @Test
    void goldenPreviewAndCreateRequireAuthenticationForBothExecutionSources() {
        String base="/api/v1/projects/"+RUN_ID+"/push-evaluators/CHECK_CLARITY";
        for(String prefix:List.of("/executions/","/versions/"+RUN_ID+"/test-runs/")) {
            String path=base+prefix+RUN_ID+"/attempts/"+RUN_ID+"/members/member/golden-candidates";
            client.get().uri(path+"/preview?datasetId="+RUN_ID).exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
            client.post().uri(path).contentType(MediaType.APPLICATION_JSON).bodyValue(java.util.Map.of())
                .exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        }
        org.mockito.Mockito.verifyNoInteractions(goldenPreparation,goldenIntake);
    }

    @Test
    void mixedEvaluatorHistoryRequiresAuthenticationBeforeAnyServiceWork() {
        client.get().uri("/api/v1/projects/" + RUN_ID + "/push-evaluators/CHECK_CLARITY/history")
            .exchange().expectStatus().isUnauthorized()
            .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        org.mockito.Mockito.verifyNoInteractions(evaluatorHistory);
    }

    @Test
    void projectBudgetReadAndUpdateRequireAuthenticationBeforeAnyServiceWork() {
        String base = "/api/v1/projects/" + RUN_ID + "/push-quality/semantic-budget";
        client.get().uri(base).exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        client.put().uri(base).contentType(MediaType.APPLICATION_JSON).bodyValue(java.util.Map.of())
                .exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        org.mockito.Mockito.verifyNoInteractions(projectBudgets);
    }

    @Test
    void diagnosticCommandsAndStatusRequireAuthenticationBeforeAnyServiceWork() {
        String base = "/api/v1/projects/" + RUN_ID + "/push-evaluators/CHECK_CLARITY/versions/" + RUN_ID + "/test-runs";
        client.get().uri(base + "/" + RUN_ID).exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        client.get().uri(base + "/" + RUN_ID + "/results").exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        for (String suffix : List.of("", "/" + RUN_ID + "/cancel", "/" + RUN_ID + "/retry")) {
            client.post().uri(base + suffix).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once")
                    .bodyValue(java.util.Map.of()).exchange().expectStatus().isUnauthorized()
                    .expectBody().jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
        }
        org.mockito.Mockito.verifyNoInteractions(evaluatorTestRuns, evaluatorTestResults);
    }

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
