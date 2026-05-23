package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.CitationAuditRequest;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CitationAuditServiceTest {

    @Mock
    private AgentOpsScenarioPackageRepository scenarioPackageRepository;
    @Mock
    private AgentOpsEvaluationRunRepository runRepository;
    @Mock
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    private AgentOpsJsonService jsonService;
    private CitationAuditService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new CitationAuditService(
                scenarioPackageRepository,
                runRepository,
                evidenceLinkRepository,
                evidenceArtifactRepository,
                scorecardRepository,
                jsonService
        );
    }

    @Test
    void shouldBuildRealProblemAuditRowsWithoutCitationFallbacks() {
        UUID packageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID claimLinkId = UUID.randomUUID();

        AgentOpsScenarioPackage scenarioPackage = AgentOpsScenarioPackage.builder()
                .id(packageId)
                .code("policy_lookup")
                .name("Поиск по политике")
                .active(true)
                .sortOrder(1)
                .build();
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .packageId(packageId)
                .environment("stage")
                .agentName("rag-policy")
                .modelName("gpt-4o")
                .startedAt(OffsetDateTime.parse("2026-05-22T10:00:00Z"))
                .createdAt(OffsetDateTime.parse("2026-05-22T10:00:00Z"))
                .build();
        AgentOpsEvidenceArtifact artifact = AgentOpsEvidenceArtifact.builder()
                .id(artifactId)
                .runId(runId)
                .artifactType("policy_pdf")
                .name("Политика ИБ v3.2")
                .uri("kb://policy/ib")
                .metadata(jsonService.toJson(Map.of(
                        "page", "стр. 14",
                        "documentDate", "2026-05-20T00:00:00Z",
                        "authorityLevel", "policy",
                        "version", "3.2"
                )))
                .createdAt(OffsetDateTime.parse("2026-05-20T00:00:00Z"))
                .build();
        AgentOpsEvidenceLink claimLink = AgentOpsEvidenceLink.builder()
                .id(claimLinkId)
                .runId(runId)
                .evidenceArtifactId(artifactId)
                .metricCode("unsupported_claim_rate")
                .signalCode("claim_grounding_score")
                .objectType("claim")
                .objectRef(runId + "#claim-1")
                .relationType("missing")
                .relationStatus("missing")
                .coveragePercent(BigDecimal.valueOf(35))
                .verified(false)
                .metadata(jsonService.toJson(Map.of(
                        "claimText", "Пароли сотрудников должны быть не короче 12 символов.",
                        "matchedSnippet", "Пароли должны содержать не менее 8 символов.",
                        "supportStrength", "Слабая",
                        "conflictRisk", "Высокий",
                        "confidencePercent", 82,
                        "hallucinationRiskPercent", 74,
                        "coverageReason", "Цитата не покрывает числовое ограничение.",
                        "sourceName", "Политика ИБ v3.2"
                )))
                .createdAt(OffsetDateTime.parse("2026-05-22T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-05-22T10:00:00Z"))
                .build();
        AgentOpsEvidenceLink citationLevelLink = AgentOpsEvidenceLink.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .objectType("rag_answer")
                .relationStatus("supports")
                .coveragePercent(BigDecimal.valueOf(100))
                .verified(true)
                .createdAt(OffsetDateTime.parse("2026-05-22T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-05-22T10:00:00Z"))
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .totalScore(BigDecimal.valueOf(88))
                .build();

        when(scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(Flux.just(scenarioPackage));
        when(runRepository.findForRagEvaluation(any(), any(), any(), any(), any(), any(), any(), anyInt())).thenReturn(Flux.just(run));
        when(evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)).thenReturn(Flux.just(claimLink, citationLevelLink));
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.just(artifact));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(scorecard));

        CitationAuditRequest request = new CitationAuditRequest(
                null,
                null,
                null,
                "stage",
                "policy_lookup",
                "problem",
                "all",
                Instant.parse("2026-05-19T00:00:00Z"),
                Instant.parse("2026-05-25T00:00:00Z"),
                null,
                null,
                0,
                20,
                "risk_desc"
        );

        StepVerifier.create(service.getCitationAudit(request))
                .assertNext(response -> {
                    assertEquals(1, response.claimTable().rows().size());
                    assertEquals(claimLinkId, response.claimTable().rows().get(0).linkId());
                    assertEquals("unsupported", response.claimTable().rows().get(0).tone());
                    assertEquals("high", response.claimTable().rows().get(0).riskLevel());
                    assertEquals(1, response.pageMeta().problemCount());
                    assertEquals(1, response.pageMeta().waitingReviewCount());
                    assertEquals(88.0, response.scoreSummary().score());
                    assertEquals("blocked", response.scoreSummary().qualityGateStatus());
                    assertNotNull(response.selectedClaim().assessment());
                    assertFalse(response.selectedClaim().quickActions().isEmpty());
                    assertEquals("high", response.selectedClaim().primaryCitation().diagnostics().authorityLevel());
                    assertTrue(response.selectedClaim().primaryCitation().highlightTerms().contains("пароли"));
                    assertTrue(response.filters().statusOptions().stream().anyMatch(option -> "problem".equals(option.value())));
                })
                .verifyComplete();
    }
}
