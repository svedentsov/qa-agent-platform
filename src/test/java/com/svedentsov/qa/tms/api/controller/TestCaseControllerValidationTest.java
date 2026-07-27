package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.agent.dashboard.domain.TokenUsageService;
import com.svedentsov.qa.tms.agent.api.controller.AgentExceptionHandler;
import com.svedentsov.qa.tms.api.dto.ImportTestCasesRequest;
import com.svedentsov.qa.tms.api.dto.QuickEditDto;
import com.svedentsov.qa.tms.application.service.BulkOperationService;
import com.svedentsov.qa.tms.application.service.CloneService;
import com.svedentsov.qa.tms.application.service.FilterService;
import com.svedentsov.qa.tms.application.service.FavoriteService;
import com.svedentsov.qa.tms.application.service.LabelService;
import com.svedentsov.qa.tms.application.service.TestCaseApprovalService;
import com.svedentsov.qa.tms.application.service.TestCaseAnalyticsService;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.application.service.TestCaseImportExportService;
import com.svedentsov.qa.tms.application.service.WorkflowQueryService;
import com.svedentsov.qa.tms.infrastructure.security.CurrentUserResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCaseControllerValidationTest {

    private static final String ACTOR_ID = "40000000-0000-0000-0000-000000000097";

    @Mock
    private TestCaseCrudService testCaseCrudService;

    @Mock
    private FavoriteService favoriteService;

    @Mock
    private FilterService filterService;

    @Mock
    private LabelService labelService;

    @Mock
    private BulkOperationService bulkOperationService;

    @Mock
    private TestCaseImportExportService testCaseImportExportService;

    @Mock
    private TestCaseAnalyticsService analyticsService;

    @Mock
    private CloneService cloneService;

    @Mock
    private WorkflowQueryService workflowQueryService;

    @Mock
    private TestCaseApprovalService approvalService;

    @Mock
    private TokenUsageService tokenUsageService;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                ACTOR_ID, null, List.of()
        );
        TestCaseController controller = new TestCaseController(
                testCaseCrudService,
                favoriteService,
                filterService,
                labelService,
                bulkOperationService,
                testCaseImportExportService,
                analyticsService,
                cloneService,
                workflowQueryService,
                approvalService,
                tokenUsageService
        );
        webTestClient = WebTestClient.bindToController(controller)
                .controllerAdvice(new AgentExceptionHandler())
                .argumentResolvers(configurer -> configurer.addCustomResolver(new CurrentUserResolver()))
                .webFilter((exchange, chain) -> chain.filter(exchange.mutate()
                        .principal(Mono.just(authentication))
                        .build()))
                .build();
    }

    @Test
    void shouldHideArchivedTestCasesByDefault() {
        UUID projectId = UUID.randomUUID();
        when(testCaseCrudService.getTestCasesByProject(projectId, false)).thenReturn(Flux.empty());

        webTestClient.get()
                .uri("/api/v1/tms/projects/{projectId}/test-cases", projectId)
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("[]");

        verify(testCaseCrudService).getTestCasesByProject(projectId, false);
    }

    @Test
    void shouldIncludeArchivedTestCasesWhenRequested() {
        UUID projectId = UUID.randomUUID();
        when(testCaseCrudService.getTestCasesByProject(projectId, true)).thenReturn(Flux.empty());

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/tms/projects/{projectId}/test-cases")
                        .queryParam("includeArchived", true)
                        .build(projectId))
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("[]");

        verify(testCaseCrudService).getTestCasesByProject(projectId, true);
    }

    @Test
    void shouldRejectQuickEditWithUnsupportedField() {
        UUID testCaseId = UUID.randomUUID();

        when(cloneService.quickEdit(any(QuickEditDto.QuickEditRequest.class), anyString()))
                .thenAnswer(invocation -> {
                    QuickEditDto.QuickEditRequest request = invocation.getArgument(0);
                    return Mono.error(new IllegalArgumentException(
                            "Unsupported quick edit field: " + request.field()
                    ));
                });

        webTestClient.patch()
                .uri("/api/v1/tms/quick-edit")
                .header("X-User-Name", "spoofed-client-actor")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "testCaseId": "%s",
                          "field": "unsupported-field",
                          "newValue": "value"
                        }
                        """.formatted(testCaseId))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectQuickEditWithNullField() {
        UUID testCaseId = UUID.randomUUID();

        webTestClient.patch()
                .uri("/api/v1/tms/quick-edit")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "testCaseId": "%s",
                          "newValue": "value"
                        }
                        """.formatted(testCaseId))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectBulkOperationWithMissingOperationType() {
        UUID projectId = UUID.randomUUID();

        webTestClient.post()
                .uri("/api/v1/tms/projects/{projectId}/bulk", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "targetIds": ["%s"],
                          "operationConfig": {}
                        }
                        """.formatted(UUID.randomUUID()))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectBulkOperationWithEmptyTargetIds() {
        UUID projectId = UUID.randomUUID();

        webTestClient.post()
                .uri("/api/v1/tms/projects/{projectId}/bulk", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "operationType": "ARCHIVE",
                          "targetIds": [],
                          "operationConfig": {}
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectImportTestCasesWithMalformedCsvAndMapPathProjectId() {
        UUID projectId = UUID.randomUUID();
        UUID requestProjectId = UUID.randomUUID();
        String malformedCsv = "id,title,description,type,priority,status\n1,Smoke,desc,POSITIVE,MEDIUM,DRAFT";

        when(testCaseImportExportService.importTestCases(any(ImportTestCasesRequest.class), anyString()))
                .thenReturn(Mono.error(new IllegalArgumentException(
                        "Invalid CSV row 2: expected at least 12 columns, got 6"
                )));

        webTestClient.post()
                .uri("/api/v1/tms/projects/{projectId}/test-cases/import", projectId)
                .header("X-User-Name", "spoofed-client-actor")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "projectId", requestProjectId.toString(),
                        "format", "CSV",
                        "content", malformedCsv
                ))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");

        ArgumentCaptor<ImportTestCasesRequest> captor = ArgumentCaptor.forClass(ImportTestCasesRequest.class);
        verify(testCaseImportExportService).importTestCases(captor.capture(), eq(ACTOR_ID));

        assertEquals(projectId, captor.getValue().projectId());
    }
}
