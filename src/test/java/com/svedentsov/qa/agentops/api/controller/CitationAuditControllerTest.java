package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.CitationAuditRequest;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.CitationAuditService;
import com.svedentsov.qa.agentops.application.service.EvidenceTraceService;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CitationAuditControllerTest {

    @Mock
    private CitationAuditService citationAuditService;
    @Mock
    private EvidenceTraceService evidenceTraceService;
    @Mock
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    @Mock
    private AgentOpsPermissionService permissionService;

    private CitationAuditController controller;

    @BeforeEach
    void setUp() {
        controller = new CitationAuditController(
                citationAuditService,
                evidenceTraceService,
                evidenceLinkRepository,
                permissionService
        );
    }

    @Test
    void shouldRequireViewPermissionAndPassReadFilters() {
        UUID projectId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-19T00:00:00Z");
        Instant end = Instant.parse("2026-05-25T23:59:59Z");
        CitationAuditResponse response = CitationAuditResponse.builder()
                .header(CitationAuditResponse.HeaderDto.builder()
                        .title("Аудит цитирований")
                        .totalAnswers(0)
                        .totalClaims(0)
                        .build())
                .filters(CitationAuditResponse.FilterOptionsDto.builder()
                        .answerOptions(List.of())
                        .statusOptions(List.of())
                        .reviewerOptions(List.of())
                        .environmentOptions(List.of())
                        .modelOptions(List.of())
                        .build())
                .scenarioTabs(List.of())
                .kpis(List.of())
                .claimTable(CitationAuditResponse.ClaimTableDto.builder()
                        .columns(List.of())
                        .rows(List.of())
                        .pagination(CitationAuditResponse.PaginationDto.builder().offset(0).limit(20).returned(0).total(0).hasMore(false).build())
                        .legend(List.of())
                        .build())
                .scoreSummary(CitationAuditResponse.ScoreSummaryDto.builder().score(0.0).maxScore(100.0).contributions(List.of()).build())
                .pageMeta(CitationAuditResponse.PageMetaDto.builder()
                        .warnings(List.of())
                        .topProblemSources(List.of())
                        .debug(Map.of())
                        .build())
                .build();

        when(permissionService.require("AGENTOPS_VIEW")).thenReturn(Mono.empty());
        when(citationAuditService.getCitationAudit(any(CitationAuditRequest.class))).thenReturn(Mono.just(response));

        StepVerifier.create(controller.getCitationAudit(
                        projectId,
                        "rag",
                        null,
                        "stage",
                        "policy_lookup",
                        "problem",
                        "all",
                        start,
                        end,
                        null,
                        "password",
                        10,
                        50,
                        "risk_desc"
                ))
                .assertNext(entity -> {
                    assertEquals(200, entity.getStatusCode().value());
                    assertNotNull(entity.getBody());
                })
                .verifyComplete();

        verify(permissionService).require("AGENTOPS_VIEW");
        ArgumentCaptor<CitationAuditRequest> captor = ArgumentCaptor.forClass(CitationAuditRequest.class);
        verify(citationAuditService).getCitationAudit(captor.capture());
        CitationAuditRequest request = captor.getValue();
        assertEquals(projectId, request.projectId());
        assertEquals("rag", request.agentName());
        assertEquals("stage", request.environment());
        assertEquals("policy_lookup", request.scenarioPackageCode());
        assertEquals("problem", request.status());
        assertEquals(start, request.start());
        assertEquals(end, request.end());
        assertEquals("password", request.query());
        assertEquals(10, request.offset());
        assertEquals(50, request.limit());
    }
}
