package com.svedentsov.qa.agenttesting.api.controller;

import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ApprovalChecklistItemDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.DatasetDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.KnowledgeSourceDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioActionDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioAdditionalInfoDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioApprovalChecklistDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioArtifactPreviewDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioAssertionDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioDescriptionDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioDetailDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioExpectedResultDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioHeaderDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioLatestRunDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioLiveRunDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioMetaStripDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioPayloadDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioReviewReadinessDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioRunLaunchResponse;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioRunScorecardDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioVersionDiffDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioVersionHistoryDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.SchemaStatDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScoreTrendPointDto;
import com.svedentsov.qa.agenttesting.api.dto.request.ScenarioApprovalChecklistUpdateRequest;
import com.svedentsov.qa.agenttesting.application.service.AiAgentTestingOverviewService;
import com.svedentsov.qa.agenttesting.application.service.AiAgentTestingRunDetailService;
import com.svedentsov.qa.agenttesting.application.service.AiAgentTestingScenarioDetailService;
import com.svedentsov.qa.tms.infrastructure.security.CurrentUserResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAgentTestingControllerScenarioDetailTest {

    private static final String ACTOR_ID = "40000000-0000-0000-0000-000000000098";

    private WebTestClient webTestClient;

    @Mock
    private AiAgentTestingOverviewService overviewService;

    @Mock
    private AiAgentTestingRunDetailService runDetailService;

    @Mock
    private AiAgentTestingScenarioDetailService scenarioDetailService;

    @BeforeEach
    void setUp() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                ACTOR_ID, null, List.of()
        );
        webTestClient = WebTestClient
                .bindToController(new AiAgentTestingController(
                        overviewService,
                        runDetailService,
                        scenarioDetailService
                ))
                .argumentResolvers(configurer -> configurer.addCustomResolver(new CurrentUserResolver()))
                .webFilter((exchange, chain) -> chain.filter(exchange.mutate()
                        .principal(Mono.just(authentication))
                        .build()))
                .build();
    }

    @Test
    void shouldReturnScenarioDetail() {
        UUID scenarioId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(scenarioDetailService.getScenarioDetail(eq(scenarioId)))
                .thenReturn(Mono.just(detail(scenarioId, runId)));

        webTestClient.get()
                .uri("/api/v1/ai-agent-testing/scenarios/{scenarioId}/detail", scenarioId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.scenarioId").isEqualTo(scenarioId.toString())
                .jsonPath("$.header.title").isEqualTo("Генерация черновика тест-кейса")
                .jsonPath("$.meta.dataset.title").isEqualTo("Регрессионный набор")
                .jsonPath("$.payload.value.feature").isEqualTo("Авторизация")
                .jsonPath("$.scoreTrend[0].score").isEqualTo(0.82)
                .jsonPath("$.latestRun.runId").isEqualTo(runId.toString())
                .jsonPath("$.approvalChecklist.progressPercent").isEqualTo(50)
                .jsonPath("$.artifactPreviews[0].title").isEqualTo("Scorecard прогона")
                .jsonPath("$.liveRun.runId").isEqualTo(runId.toString())
                .jsonPath("$.liveRun.scorecard.totalScore").isEqualTo(0.82)
                .jsonPath("$.versions[0].version").isEqualTo("1.3.0")
                .jsonPath("$.versionDiff.rightVersion").isEqualTo("1.3.0")
                .jsonPath("$.reviewReadiness.status").isEqualTo("blocked")
                .jsonPath("$.actions[0].code").isEqualTo("run");

        verify(scenarioDetailService).getScenarioDetail(scenarioId);
    }

    @Test
    void shouldReturnNotFoundWhenScenarioDetailIsMissing() {
        UUID scenarioId = UUID.randomUUID();
        when(scenarioDetailService.getScenarioDetail(eq(scenarioId)))
                .thenReturn(Mono.empty());

        webTestClient.get()
                .uri("/api/v1/ai-agent-testing/scenarios/{scenarioId}/detail", scenarioId)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void shouldLaunchScenarioRun() {
        UUID scenarioId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(scenarioDetailService.launchScenario(eq(scenarioId), eq(ACTOR_ID)))
                .thenReturn(Mono.just(new ScenarioRunLaunchResponse(
                        runId,
                        scenarioId,
                        "QUEUED",
                        0,
                        "/ai-agent-testing/runs/" + runId
                )));

        webTestClient.post()
                .uri("/api/v1/ai-agent-testing/scenarios/{scenarioId}/runs", scenarioId)
                .header("X-User-Id", "spoofed-client-actor")
                .exchange()
                .expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.scenarioId").isEqualTo(scenarioId.toString())
                .jsonPath("$.status").isEqualTo("QUEUED")
                .jsonPath("$.runDetailPath").isEqualTo("/ai-agent-testing/runs/" + runId);

        verify(scenarioDetailService).launchScenario(scenarioId, ACTOR_ID);
    }

    @Test
    void shouldUpdateChecklistItem() {
        UUID scenarioId = UUID.randomUUID();
        String itemCode = "expected_result_matches_requirements";
        ScenarioApprovalChecklistDto checklist = checklist(true);
        when(scenarioDetailService.updateChecklistItem(eq(scenarioId), eq(itemCode), eq(true), eq(ACTOR_ID)))
                .thenReturn(Mono.just(checklist));

        webTestClient.patch()
                .uri("/api/v1/ai-agent-testing/scenarios/{scenarioId}/approval-checklist/{itemCode}", scenarioId, itemCode)
                .header("X-User-Id", "spoofed-client-actor")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new ScenarioApprovalChecklistUpdateRequest(true))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.completed").isEqualTo(1)
                .jsonPath("$.total").isEqualTo(2)
                .jsonPath("$.progressPercent").isEqualTo(50)
                .jsonPath("$.items[0].checked").isEqualTo(true);

        verify(scenarioDetailService).updateChecklistItem(scenarioId, itemCode, true, ACTOR_ID);
    }

    @Test
    void shouldReturnBadRequestForUnknownChecklistItem() {
        UUID scenarioId = UUID.randomUUID();
        String itemCode = "unknown";
        when(scenarioDetailService.updateChecklistItem(eq(scenarioId), eq(itemCode), eq(true), eq(ACTOR_ID)))
                .thenReturn(Mono.error(new IllegalArgumentException("Unknown checklist item")));

        webTestClient.patch()
                .uri("/api/v1/ai-agent-testing/scenarios/{scenarioId}/approval-checklist/{itemCode}", scenarioId, itemCode)
                .header("X-User-Id", "spoofed-client-actor")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new ScenarioApprovalChecklistUpdateRequest(true))
                .exchange()
                .expectStatus().isBadRequest();
    }

    private ScenarioDetailDto detail(UUID scenarioId, UUID runId) {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-24T10:15:30Z");
        return new ScenarioDetailDto(
                new ScenarioHeaderDto(
                        scenarioId,
                        "SCN-000142",
                        "Генерация черновика тест-кейса",
                        "ACTIVE",
                        "Активен",
                        "Алексей К.",
                        "Инженерия качества",
                        "1.3.0",
                        "test-case-draft-generator",
                        "Генератор черновиков тест-кейсов",
                        "v2.4.1",
                        "2.1.0",
                        "gpt-4o-2024-05-13",
                        0.2
                ),
                new ScenarioMetaStripDto(
                        new DatasetDto("Регрессионный набор", 1248),
                        new KnowledgeSourceDto("QA Knowledge Base", "v1.7", now.minusDays(12)),
                        null
                ),
                new ScenarioPayloadDto(
                        Map.of(
                                "feature", "Авторизация",
                                "description", "Пользователь может войти по email и паролю."
                        ),
                        "JSON",
                        false
                ),
                new ScenarioExpectedResultDto(
                        Map.of(
                                "$schema", "http://json-schema.org/draft-07/schema#",
                                "type", "object"
                        ),
                        "http://json-schema.org/draft-07/schema#",
                        "JSON-схема Draft-07",
                        List.of(new SchemaStatDto("Поля", 2)),
                        List.of("Сгенерированный JSON валиден."),
                        List.of("Отсутствуют обязательные поля."),
                        List.of("Слишком длинное описание требования."),
                        List.of("У каждого тест-кейса есть идентификатор требования."),
                        List.of()
                ),
                new ScenarioDescriptionDto("Scenario detail page data."),
                List.of(new ScoreTrendPointDto(
                        now.minusDays(1),
                        "23.05",
                        0.82,
                        0.80,
                        runId,
                        "COMPLETED"
                )),
                new ScenarioLatestRunDto(
                        runId,
                        "COMPLETED",
                        "Проверен",
                        now.minusMinutes(5),
                        18000L,
                        "Тестовая среда",
                        "Алексей К.",
                        "v2.4.1",
                        "2.1.0",
                        "gpt-4o-2024-05-13",
                        0.82,
                        0.80,
                        "Проверен"
                ),
                List.of(new ScenarioAssertionDto(
                        "expected_result.missing",
                        "Ожидаемый результат",
                        "Should not be empty.",
                        "high",
                        true,
                        "schema"
                )),
                checklist(true),
                List.of(),
                List.of(new ScenarioArtifactPreviewDto(
                        "scorecard-" + runId,
                        "Scorecard прогона",
                        "scorecard",
                        "json",
                        Map.of("totalScore", 0.82),
                        List.of(),
                        now
                )),
                new ScenarioLiveRunDto(
                        runId,
                        "COMPLETED",
                        "Проверен",
                        100,
                        "Завершение",
                        false,
                        List.of(),
                        List.of(),
                        new ScenarioRunScorecardDto(0.82, "PASS", "Пройден", List.of()),
                        List.of(),
                        List.of()
                ),
                List.of(new ScenarioVersionHistoryDto(
                        UUID.randomUUID(),
                        "1.3.0",
                        true,
                        "2.1.0",
                        "gpt-4o-2024-05-13",
                        0.2,
                        "payload",
                        "expected",
                        1
                )),
                new ScenarioVersionDiffDto(null, "1.3.0", List.of()),
                new ScenarioReviewReadinessDto("blocked", 1, 0, List.of(), List.of("Закрыть чек-лист")),
                List.of(new ScenarioActionDto("run", "Запустить сценарий", "primary", true, null)),
                List.of("authentication", "draft"),
                new ScenarioAdditionalInfoDto("QAE Platform", "Тестовая среда", "Средний", now.minusDays(2), now),
                now
        );
    }

    private ScenarioApprovalChecklistDto checklist(boolean firstChecked) {
        OffsetDateTime checkedAt = firstChecked ? OffsetDateTime.parse("2026-05-24T10:30:00Z") : null;
        return new ScenarioApprovalChecklistDto(
                firstChecked ? 1 : 0,
                2,
                firstChecked ? 50 : 0,
                List.of(
                        new ApprovalChecklistItemDto(
                                "expected_result_matches_requirements",
                                "Результат соответствует ожиданиям",
                                firstChecked,
                                true,
                                firstChecked ? "qa-lead" : null,
                                checkedAt
                        ),
                        new ApprovalChecklistItemDto(
                                "requirements_coverage_enough",
                                "Покрытие требований достаточное",
                                false,
                                true,
                                null,
                                null
                        )
                ),
                false
        );
    }
}
