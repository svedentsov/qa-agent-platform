package com.svedentsov.qa.agenttesting.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.ArtifactDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.RunCreateRequest;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.ScenarioVersionDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.TraceEventDto;
import com.svedentsov.qa.agenttesting.application.service.AgentTestbenchService;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingRunDtos.RunScorecardDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingRunDtos.RunMetricsDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingRunDtos.ScoreCriterionDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ApprovalChecklistItemDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.DatasetDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.KnowledgeSourceDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.RunLogDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.RunStageDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioActionDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioAdditionalInfoDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioApprovalChecklistDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioArtifactDto;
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
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioReviewCheckDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioReviewReadinessDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioRunLaunchResponse;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioRunScorecardDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioScoreCriterionDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioVersionDiffDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioVersionDiffItemDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScenarioVersionHistoryDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.SchemaStatDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.SchemaValidationIssueDto;
import com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.ScoreTrendPointDto;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AiAgentTestingScenarioDetailService {

    private static final int TREND_LIMIT = 20;
    private static final DateTimeFormatter TREND_LABEL_FORMAT = DateTimeFormatter.ofPattern("dd.MM");

    private final AgentTestbenchService testbenchService;
    private final AgentRegistryService agentRegistryService;
    private final AiAgentTestingRiskService riskService;
    private final DatabaseClient databaseClient;

    public Mono<ScenarioDetailDto> getScenarioDetail(UUID scenarioId) {
        if (scenarioId == null) {
            return Mono.empty();
        }
        return findScenario(scenarioId)
                .flatMap(row -> Mono.zip(
                                versions(scenarioId),
                                testbenchService.getRuns(row.agentName(), scenarioId, TREND_LIMIT).collectList().onErrorReturn(List.of()),
                                testbenchService.getCurrentBaseline(row.agentName(), scenarioId).map(Optional::of).defaultIfEmpty(Optional.empty()).onErrorReturn(Optional.empty()),
                                checklist(scenarioId),
                                scenarioCount(row.packageId())
                        )
                        .map(tuple -> toDetail(
                                row,
                                tuple.getT1(),
                                tuple.getT2(),
                                tuple.getT3(),
                                tuple.getT4(),
                                tuple.getT5()
                        )));
    }

    public Mono<ScenarioRunLaunchResponse> launchScenario(UUID scenarioId, String createdBy) {
        if (scenarioId == null) {
            return Mono.empty();
        }
        return findScenario(scenarioId)
                .flatMap(row -> activeVersion(scenarioId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Активная версия сценария не найдена")))
                        .flatMap(version -> testbenchService.createRun(
                                new RunCreateRequest(row.agentName(), version.id(), null, version.modelConfig()),
                                        requireActor(createdBy, "createdBy")
                                )
                                .flatMap(run -> testbenchService.executeRunAsync(run.runId()).thenReturn(run))
                                .map(run -> new ScenarioRunLaunchResponse(
                                        run.runId(),
                                        scenarioId,
                                        run.status(),
                                        run.progress(),
                                        "/ai-agent-testing/runs/" + run.runId()
                                ))));
    }

    public Mono<ScenarioApprovalChecklistDto> updateChecklistItem(
            UUID scenarioId,
            String itemCode,
            boolean checked,
            String actor
    ) {
        if (scenarioId == null || itemCode == null || itemCode.isBlank()) {
            return Mono.error(new IllegalArgumentException("Идентификатор сценария и код пункта чек-листа обязательны"));
        }
        String normalizedCode = itemCode.trim();
        String safeActor = requireActor(actor, "actor");
        return findScenario(scenarioId)
                .then(seedDefaultChecklist(scenarioId))
                .then(databaseClient.sql("""
                                UPDATE agent_testbench_scenario_approval_check_items
                                SET checked = :checked,
                                    checked_by = :checkedBy,
                                    checked_at = CASE WHEN :checked THEN NOW() ELSE NULL END,
                                    updated_at = NOW()
                                WHERE scenario_id = :scenarioId
                                  AND item_code = :itemCode
                                """)
                        .bind("checked", checked)
                        .bind("checkedBy", safeActor)
                        .bind("scenarioId", scenarioId)
                        .bind("itemCode", normalizedCode)
                        .fetch()
                        .rowsUpdated())
                .flatMap(updated -> updated == 0
                        ? Mono.error(new IllegalArgumentException("Пункт чек-листа не найден: " + normalizedCode))
                        : checklist(scenarioId));
    }

    private ScenarioDetailDto toDetail(
            ScenarioRow row,
            List<ScenarioVersionDto> versions,
            List<TestbenchRunDto> runs,
            Optional<BaselineDto> baseline,
            ScenarioApprovalChecklistDto approvalChecklist,
            int scenarioCount
    ) {
        Optional<ScenarioVersionDto> version = activeVersion(versions);
        TestbenchRunDto latest = latestRun(runs);
        Map<String, Object> modelConfig = version.map(ScenarioVersionDto::modelConfig).orElse(Map.of());
        Map<String, Object> expected = version.map(ScenarioVersionDto::expectedBehavior).orElse(Map.of());
        Map<String, Object> qualityProfile = version.map(ScenarioVersionDto::qualityProfile).orElse(Map.of());
        Double threshold = threshold(qualityProfile);
        Double latestScore = latest == null ? null : score(latest, version);
        ScenarioExpectedResultDto expectedResult = expectedResult(
                expected,
                version.map(ScenarioVersionDto::policyConstraints).orElse(Map.of()),
                qualityProfile
        );
        List<ScenarioAssertionDto> assertions = assertions(latest, version);
        List<ScenarioArtifactDto> artifacts = artifacts(latest);

        return new ScenarioDetailDto(
                header(row, version, modelConfig),
                meta(row, version, baseline, latestScore, scenarioCount),
                payload(version),
                expectedResult,
                new ScenarioDescriptionDto(firstNonBlank(row.description(), "Сценарий проверки AI-агента.")),
                scoreTrend(runs, version, threshold),
                latestRun(latest, modelConfig, version, latestScore, threshold),
                assertions,
                approvalChecklist,
                artifacts,
                artifactPreviews(latest, version, artifacts),
                liveRun(latest, version, latestScore, assertions, artifacts),
                versionHistory(versions),
                versionDiff(versions),
                reviewReadiness(row, version, baseline, approvalChecklist, expectedResult, assertions),
                actions(row, latest, baseline, version),
                tags(row, version),
                additional(row, modelConfig, qualityProfile),
                OffsetDateTime.now()
        );
    }

    private ScenarioHeaderDto header(
            ScenarioRow row,
            Optional<ScenarioVersionDto> version,
            Map<String, Object> modelConfig
    ) {
        Optional<AgentDefinition> agent = agent(row.agentName());
        AgentCategory category = agent.map(AgentDefinition::category).orElse(null);
        return new ScenarioHeaderDto(
                row.id(),
                row.code(),
                row.title(),
                row.status(),
                statusLabel(row.status()),
                "Алексей К.",
                category == null ? "Инженерия качества" : category.getDisplayName(),
                version.map(ScenarioVersionDto::version).orElse(null),
                row.agentName(),
                titleFromName(row.agentName()),
                stringValue(modelConfig.get("agentVersion"), "v2.4.1"),
                stringValue(modelConfig.get("promptVersion"), "2.1.0"),
                stringValue(modelConfig.get("model"), "gpt-4o-2024-05-13"),
                doubleValue(modelConfig.get("temperature"), 0.2)
        );
    }

    private ScenarioMetaStripDto meta(
            ScenarioRow row,
            Optional<ScenarioVersionDto> version,
            Optional<BaselineDto> baseline,
            Double baselineScore,
            int scenarioCount
    ) {
        Map<String, Object> qualityProfile = version.map(ScenarioVersionDto::qualityProfile).orElse(Map.of());
        return new ScenarioMetaStripDto(
                new DatasetDto(row.packageTitle(), scenarioCount),
                new KnowledgeSourceDto(
                        "Профиль качества: " + stringValue(qualityProfile.get("schemaName"), "default.schema.json"),
                        version.map(ScenarioVersionDto::version).orElse(row.packageVersion()),
                        row.updatedAt()
                ),
                baseline.map(value -> new com.svedentsov.qa.agenttesting.api.dto.response.AiAgentTestingScenarioDetailDtos.BaselineDto(
                        value.runId(),
                        value.baselineVersion(),
                        value.approvedAt(),
                        "Композитный скор",
                        baselineScore
                )).orElse(null)
        );
    }

    private ScenarioPayloadDto payload(Optional<ScenarioVersionDto> version) {
        Map<String, Object> value = version.map(ScenarioVersionDto::inputPayload).orElse(Map.of());
        return new ScenarioPayloadDto(value, "JSON", value.isEmpty());
    }

    private ScenarioExpectedResultDto expectedResult(
            Map<String, Object> expected,
            Map<String, Object> policies,
            Map<String, Object> qualityProfile
    ) {
        Map<String, Object> schema = schemaFromExpected(expected);
        List<SchemaValidationIssueDto> issues = new ArrayList<>();
        if (expected == null || expected.isEmpty()) {
            issues.add(new SchemaValidationIssueDto(
                    "expected_result.missing",
                    "warning",
                    "Ожидаемый результат не задан, часть проверок будет работать как эвристика."
            ));
        }
        if (policies == null || policies.isEmpty()) {
            issues.add(new SchemaValidationIssueDto(
                    "policy_constraints.missing",
                    "warning",
                    "Политики и ограничения не заданы для сценария."
            ));
        }
        return new ScenarioExpectedResultDto(
                schema,
                "http://json-schema.org/draft-07/schema#",
                stringValue(qualityProfile.get("schemaName"), "JSON-схема Draft-07"),
                schemaStats(schema),
                successCriteria(expected, policies),
                negativeCases(expected, policies),
                boundaryCases(expected),
                traceabilityRequirements(expected, policies),
                issues
        );
    }

    private List<ScoreTrendPointDto> scoreTrend(List<TestbenchRunDto> runs, Optional<ScenarioVersionDto> version, Double threshold) {
        List<TestbenchRunDto> sorted = runs.stream()
                .sorted(Comparator.comparing(TestbenchRunDto::startedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return sorted.stream()
                .map(run -> new ScoreTrendPointDto(
                        run.startedAt(),
                        run.startedAt() == null ? shortId(run.runId()) : TREND_LABEL_FORMAT.format(run.startedAt()),
                        score(run, version),
                        threshold,
                        run.runId(),
                        run.status()
                ))
                .toList();
    }

    private ScenarioLatestRunDto latestRun(
            TestbenchRunDto latest,
            Map<String, Object> modelConfig,
            Optional<ScenarioVersionDto> version,
            Double latestScore,
            Double threshold
    ) {
        if (latest == null) {
            return null;
        }
        RunMetricsDto metrics = riskService.metrics(latest);
        return new ScenarioLatestRunDto(
                latest.runId(),
                latest.status(),
                runStatusLabel(latest.status(), latest.verdict()),
                latest.startedAt(),
                metrics.durationMs(),
                stringValue(modelConfig.get("environment"), "Тестовая среда"),
                "Алексей К.",
                stringValue(modelConfig.get("agentVersion"), "v2.4.1"),
                stringValue(modelConfig.get("promptVersion"), version.map(ScenarioVersionDto::version).orElse("2.1.0")),
                stringValue(modelConfig.get("model"), "gpt-4o-2024-05-13"),
                latestScore,
                threshold,
                hasFailedBlockingChecks(latest) ? "Не пройден" : "Проверен"
        );
    }

    private List<ScenarioAssertionDto> assertions(TestbenchRunDto latest, Optional<ScenarioVersionDto> version) {
        List<ScenarioAssertionDto> assertions = new ArrayList<>();
        if (version.isEmpty()) {
            assertions.add(new ScenarioAssertionDto(
                    "scenario.version.missing",
                    "Активная версия не найдена",
                    "Для сценария нет активной версии, запуск и строгая проверка невозможны.",
                    "high",
                    true,
                    "scenario"
            ));
        } else {
            ScenarioVersionDto active = version.get();
            if (safeMap(active.expectedBehavior()).isEmpty()) {
                assertions.add(new ScenarioAssertionDto(
                        "expected_result.missing",
                        "Ожидаемый результат не задан",
                        "Заполните oracle/expected behavior для надежной оценки сценария.",
                        "medium",
                        true,
                        "schema"
                ));
            }
            if (safeMap(active.policyConstraints()).isEmpty()) {
                assertions.add(new ScenarioAssertionDto(
                        "policy_constraints.missing",
                        "Политики не заданы",
                        "Сценарий не содержит ограничений политики, поэтому часть проверок будет эвристической.",
                        "medium",
                        false,
                        "policy"
                ));
            }
        }
        if (latest != null) {
            safeList(latest.qualityChecks()).stream()
                    .filter(check -> !"PASS".equals(normalize(check.status())))
                    .sorted(Comparator.comparingInt(QualityCheckDto::sortOrder))
                    .forEach(check -> assertions.add(new ScenarioAssertionDto(
                            check.code(),
                            check.title(),
                            firstNonBlank(check.summary(), "Проверка не пройдена."),
                            "FAIL".equals(normalize(check.status())) ? "high" : "medium",
                            check.blocking(),
                            "quality_check"
                    )));
        }
        return assertions;
    }

    private List<ScenarioArtifactDto> artifacts(TestbenchRunDto latest) {
        if (latest == null) {
            return List.of();
        }
        return safeList(latest.artifacts()).stream()
                .limit(8)
                .map(this::artifact)
                .toList();
    }

    private ScenarioArtifactDto artifact(ArtifactDto artifact) {
        return new ScenarioArtifactDto(
                artifact.id(),
                artifact.artifactType(),
                artifact.title(),
                artifact.internalUri(),
                safeMap(artifact.metadata()),
                artifact.createdAt()
        );
    }

    private ScenarioLiveRunDto liveRun(
            TestbenchRunDto latest,
            Optional<ScenarioVersionDto> version,
            Double latestScore,
            List<ScenarioAssertionDto> assertions,
            List<ScenarioArtifactDto> artifacts
    ) {
        if (latest == null) {
            return null;
        }
        RunMetricsDto metrics = riskService.metrics(latest);
        boolean missingOracle = missingOracle(version);
        RunScorecardDto scorecard = riskService.scorecard(latest, metrics, missingOracle, outputEmpty(latest));
        return new ScenarioLiveRunDto(
                latest.runId(),
                latest.status(),
                runStatusLabel(latest.status(), latest.verdict()),
                latest.progress(),
                latest.currentStage(),
                isRunning(latest),
                runStages(latest),
                runLogs(latest),
                new ScenarioRunScorecardDto(
                        latestScore == null ? roundTwo(scorecard.totalScore() / 100.0) : latestScore,
                        scorecard.verdict(),
                        scorecard.verdictLabel(),
                        scorecard.criteria().stream().map(this::scoreCriterion).toList()
                ),
                assertions,
                artifacts
        );
    }

    private ScenarioScoreCriterionDto scoreCriterion(ScoreCriterionDto criterion) {
        return new ScenarioScoreCriterionDto(
                criterion.code(),
                criterion.label(),
                criterion.score(),
                criterion.weight(),
                criterion.status(),
                criterion.explanation()
        );
    }

    private List<RunStageDto> runStages(TestbenchRunDto run) {
        List<TraceEventDto> trace = safeList(run.trace());
        if (!trace.isEmpty()) {
            return trace.stream()
                    .map(event -> new RunStageDto(
                            stageCode(event.stage()),
                            stageLabel(event.stage()),
                            firstNonBlank(event.status(), run.status()),
                            event.progress(),
                            event.message(),
                            event.timestamp()
                    ))
                    .toList();
        }
        String status = normalize(run.status());
        return List.of(
                syntheticStage("queued", "Постановка в очередь", stageStatus(status, "QUEUED", "RUNNING", "COMPLETED"), status.equals("QUEUED") ? run.progress() : 100),
                syntheticStage("execution", "Выполнение агента", stageStatus(status, "RUNNING", "COMPLETED"), status.equals("RUNNING") ? run.progress() : ("COMPLETED".equals(status) ? 100 : 0)),
                syntheticStage("scoring", "Расчет scorecard", "COMPLETED".equals(status) ? "COMPLETED" : "PENDING", "COMPLETED".equals(status) ? 100 : 0),
                syntheticStage("artifacts", "Сохранение артефактов", "COMPLETED".equals(status) ? "COMPLETED" : "PENDING", "COMPLETED".equals(status) ? 100 : 0)
        );
    }

    private RunStageDto syntheticStage(String code, String label, String status, Integer progress) {
        return new RunStageDto(code, label, status, progress, null, null);
    }

    private String stageStatus(String current, String... doneStatuses) {
        for (String doneStatus : doneStatuses) {
            if (doneStatus.equals(current)) {
                return "COMPLETED".equals(current) ? "COMPLETED" : "RUNNING";
            }
        }
        return "PENDING";
    }

    private List<RunLogDto> runLogs(TestbenchRunDto run) {
        List<RunLogDto> logs = new ArrayList<>();
        safeList(run.trace()).stream()
                .filter(event -> event.message() != null && !event.message().isBlank())
                .forEach(event -> logs.add(new RunLogDto(
                        logLevel(event.status()),
                        stageLabel(event.stage()),
                        event.message(),
                        event.timestamp()
                )));
        safeList(run.qualityChecks()).stream()
                .filter(check -> !"PASS".equals(normalize(check.status())))
                .forEach(check -> logs.add(new RunLogDto(
                        "FAIL".equals(normalize(check.status())) ? "error" : "warn",
                        "Проверка качества",
                        firstNonBlank(check.summary(), check.title()),
                        run.completedAt()
                )));
        if (run.errorMessage() != null && !run.errorMessage().isBlank()) {
            logs.add(new RunLogDto("error", "Выполнение", run.errorMessage(), run.completedAt()));
        }
        if (logs.isEmpty()) {
            logs.add(new RunLogDto("info", "Выполнение", runStatusLabel(run.status(), run.verdict()), run.completedAt()));
        }
        return logs.stream().limit(10).toList();
    }

    private List<ScenarioArtifactPreviewDto> artifactPreviews(
            TestbenchRunDto latest,
            Optional<ScenarioVersionDto> version,
            List<ScenarioArtifactDto> artifacts
    ) {
        if (latest == null) {
            return List.of();
        }
        List<ScenarioArtifactPreviewDto> previews = new ArrayList<>();
        RunMetricsDto metrics = riskService.metrics(latest);
        RunScorecardDto scorecard = riskService.scorecard(latest, metrics, missingOracle(version), outputEmpty(latest));
        previews.add(new ScenarioArtifactPreviewDto(
                "scorecard-" + latest.runId(),
                "Scorecard прогона",
                "scorecard",
                "json",
                Map.of(
                        "totalScore", roundTwo(scorecard.totalScore() / 100.0),
                        "verdict", scorecard.verdictLabel(),
                        "checksFailed", metrics.checksFailed(),
                        "blockingFailures", metrics.blockingFailures()
                ),
                List.of(),
                latest.completedAt()
        ));
        if (latest.renderedPrompt() != null && !latest.renderedPrompt().isBlank()) {
            previews.add(new ScenarioArtifactPreviewDto(
                    "prompt-" + latest.runId(),
                    "Промпт запуска",
                    "prompt",
                    "text",
                    Map.of(),
                    previewLines(latest.renderedPrompt()),
                    latest.startedAt()
            ));
        }
        if (!safeMap(latest.parsedOutput()).isEmpty() || latest.rawModelOutput() != null) {
            previews.add(new ScenarioArtifactPreviewDto(
                    "output-" + latest.runId(),
                    "Ответ агента",
                    "output",
                    safeMap(latest.parsedOutput()).isEmpty() ? "text" : "json",
                    safeMap(latest.parsedOutput()),
                    previewLines(latest.rawModelOutput()),
                    latest.completedAt()
            ));
        }
        if (!safeList(latest.trace()).isEmpty()) {
            previews.add(new ScenarioArtifactPreviewDto(
                    "trace-" + latest.runId(),
                    "Трассировка запуска",
                    "trace",
                    "timeline",
                    Map.of("events", latest.trace().size()),
                    latest.trace().stream()
                            .map(event -> stageLabel(event.stage()) + ": " + firstNonBlank(event.message(), event.status()))
                            .limit(12)
                            .toList(),
                    latest.completedAt()
            ));
        }
        artifacts.stream()
                .limit(4)
                .map(artifact -> new ScenarioArtifactPreviewDto(
                        artifact.id() == null ? artifact.title() : artifact.id().toString(),
                        artifact.title(),
                        artifact.artifactType(),
                        "metadata",
                        artifact.metadata(),
                        List.of(firstNonBlank(artifact.internalUri(), "Внутренний артефакт доступен через AgentOps")),
                        artifact.createdAt()
                ))
                .forEach(previews::add);
        return previews.stream().limit(8).toList();
    }

    private List<String> previewLines(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return value.lines()
                .map(String::trim)
                .filter(line -> !line.isBlank())
                .limit(16)
                .toList();
    }

    private List<ScenarioVersionHistoryDto> versionHistory(List<ScenarioVersionDto> versions) {
        return safeList(versions).stream()
                .map(version -> {
                    Map<String, Object> modelConfig = safeMap(version.modelConfig());
                    return new ScenarioVersionHistoryDto(
                            version.id(),
                            version.version(),
                            version.active(),
                            stringValue(modelConfig.get("promptVersion"), version.version()),
                            stringValue(modelConfig.get("model"), "модель не задана"),
                            doubleValue(modelConfig.get("temperature"), 0.0),
                            fingerprint(version.inputPayload()),
                            fingerprint(version.expectedBehavior()),
                            successCriteria(version.expectedBehavior(), version.policyConstraints()).size()
                    );
                })
                .toList();
    }

    private ScenarioVersionDiffDto versionDiff(List<ScenarioVersionDto> versions) {
        List<ScenarioVersionDto> safeVersions = safeList(versions);
        Optional<ScenarioVersionDto> right = activeVersion(safeVersions);
        Optional<ScenarioVersionDto> left = right.flatMap(active -> safeVersions.stream()
                .filter(version -> !Objects.equals(version.id(), active.id()))
                .findFirst());
        if (right.isEmpty()) {
            return new ScenarioVersionDiffDto(null, null, List.of());
        }
        if (left.isEmpty()) {
            return new ScenarioVersionDiffDto(null, right.get().version(), List.of(new ScenarioVersionDiffItemDto(
                    "version",
                    "Активная версия",
                    "created",
                    "-",
                    right.get().version(),
                    "Это первая доступная версия сценария"
            )));
        }
        ScenarioVersionDto previous = left.get();
        ScenarioVersionDto active = right.get();
        return new ScenarioVersionDiffDto(
                previous.version(),
                active.version(),
                List.of(
                        diffItem("payload", "Входной payload", previous.inputPayload(), active.inputPayload()),
                        diffItem("expected", "Ожидаемый результат", previous.expectedBehavior(), active.expectedBehavior()),
                        diffItem("policy", "Политики", previous.policyConstraints(), active.policyConstraints()),
                        diffItem("model", "Модель и промпт", previous.modelConfig(), active.modelConfig())
                )
        );
    }

    private ScenarioVersionDiffItemDto diffItem(
            String section,
            String label,
            Map<String, Object> left,
            Map<String, Object> right
    ) {
        Map<String, Object> safeLeft = safeMap(left);
        Map<String, Object> safeRight = safeMap(right);
        String changeType = Objects.equals(safeLeft, safeRight)
                ? "unchanged"
                : safeLeft.isEmpty() ? "added" : safeRight.isEmpty() ? "removed" : "changed";
        return new ScenarioVersionDiffItemDto(
                section,
                label,
                changeType,
                mapSummary(safeLeft),
                mapSummary(safeRight),
                diffImpact(changeType)
        );
    }

    private ScenarioReviewReadinessDto reviewReadiness(
            ScenarioRow row,
            Optional<ScenarioVersionDto> version,
            Optional<BaselineDto> baseline,
            ScenarioApprovalChecklistDto checklist,
            ScenarioExpectedResultDto expectedResult,
            List<ScenarioAssertionDto> assertions
    ) {
        List<ScenarioReviewCheckDto> checks = new ArrayList<>();
        Map<String, Object> payload = version.map(ScenarioVersionDto::inputPayload).orElse(Map.of());
        checks.add(reviewCheck(
                "expected_result",
                "Ожидаемый результат заполнен",
                !safeMap(expectedResult.schema()).isEmpty(),
                "blocker",
                "Заполните oracle/expected result до утверждения"
        ));
        checks.add(reviewCheck(
                "traceability",
                "Трассировка к требованиям есть",
                !expectedResult.traceabilityRequirements().isEmpty(),
                "blocker",
                "Добавьте requirement/source id для каждого ожидаемого кейса"
        ));
        checks.add(reviewCheck(
                "no_sensitive_data",
                "Payload не содержит PII и секреты",
                !containsSensitiveData(payload),
                "blocker",
                "Удалите email, телефоны, токены, пароли или персональные идентификаторы из входных данных"
        ));
        checks.add(reviewCheck(
                "expected_specificity",
                "Ожидания достаточно конкретные",
                expectedResult.successCriteria().size() > 1 || safeMap(version.map(ScenarioVersionDto::expectedBehavior).orElse(Map.of())).size() > 1,
                "warning",
                "Уточните критерии приемки, чтобы ревью не опиралось на общую эвристику"
        ));
        checks.add(reviewCheck(
                "duplicates",
                "Дубли не обнаружены",
                assertions.stream().noneMatch(assertion -> assertion.code() != null && assertion.code().toLowerCase(Locale.ROOT).contains("duplicate")),
                "warning",
                "Разберите похожие сценарии перед утверждением"
        ));
        checks.add(reviewCheck(
                "baseline",
                "Baseline доступен",
                baseline.isPresent(),
                "warning",
                "Назначьте baseline для сравнения регрессий"
        ));
        checks.add(reviewCheck(
                "checklist",
                "Обязательный чек-лист закрыт",
                checklist.canApprove(),
                "blocker",
                "Закройте обязательные пункты чек-листа"
        ));
        checks.add(reviewCheck(
                "title",
                "Название сценария информативное",
                row.title() != null && row.title().trim().length() >= 12,
                "warning",
                "Уточните название сценария"
        ));
        int blockers = (int) checks.stream().filter(check -> "failed".equals(check.status()) && "blocker".equals(check.severity())).count();
        int warnings = (int) checks.stream().filter(check -> "failed".equals(check.status()) && !"blocker".equals(check.severity())).count();
        String status = blockers > 0 ? "blocked" : warnings > 0 ? "review" : "ready";
        List<String> recommendations = checks.stream()
                .filter(check -> "failed".equals(check.status()))
                .map(ScenarioReviewCheckDto::message)
                .distinct()
                .limit(6)
                .toList();
        return new ScenarioReviewReadinessDto(status, blockers, warnings, checks, recommendations);
    }

    private List<ScenarioActionDto> actions(
            ScenarioRow row,
            TestbenchRunDto latest,
            Optional<BaselineDto> baseline,
            Optional<ScenarioVersionDto> version
    ) {
        UUID latestRunId = latest == null ? null : latest.runId();
        UUID baselineRunId = baseline.map(BaselineDto::runId).orElse(null);
        return List.of(
                new ScenarioActionDto("run", "Запустить сценарий", "primary", version.isPresent(), null),
                new ScenarioActionDto("run-config", "Запустить с конфигурацией...", "neutral", version.isPresent(), "/agents/" + row.agentName() + "/testbench?scenarioId=" + row.id()),
                new ScenarioActionDto("clone", "Клонировать сценарий", "neutral", true, "/ai-agent-testing/scenarios/new?sourceScenarioId=" + row.id()),
                new ScenarioActionDto("edit", "Редактировать", "neutral", true, "/ai-agent-testing/scenarios/new?scenarioId=" + row.id()),
                new ScenarioActionDto("move", "Переместить в...", "neutral", false, null),
                new ScenarioActionDto(
                        "compare",
                        "Сравнить с базовым",
                        "neutral",
                        latestRunId != null && baselineRunId != null,
                        latestRunId == null || baselineRunId == null ? null : "/ai-agent-testing/compare?leftRunId=" + baselineRunId + "&rightRunId=" + latestRunId
                ),
                new ScenarioActionDto("delete", "Удалить сценарий", "danger", false, null)
        );
    }

    private List<String> tags(ScenarioRow row, Optional<ScenarioVersionDto> version) {
        LinkedHashMap<String, Boolean> tags = new LinkedHashMap<>();
        tags.put(row.agentName(), true);
        tags.put(row.code(), true);
        version.ifPresent(active -> {
            Object locale = active.inputPayload().get("locale");
            Object userRole = active.inputPayload().get("user_role");
            Object auth = active.expectedBehavior().get("requiredAuth");
            if (locale != null) {
                tags.put(String.valueOf(locale), true);
            }
            if (userRole != null) {
                tags.put(String.valueOf(userRole), true);
            }
            if (auth != null) {
                tags.put(String.valueOf(auth), true);
            }
            listValue(active.expectedBehavior().get("requiredRoles")).forEach(role -> tags.put(role, true));
        });
        return tags.keySet().stream()
                .filter(value -> value != null && !value.isBlank())
                .limit(8)
                .toList();
    }

    private ScenarioAdditionalInfoDto additional(
            ScenarioRow row,
            Map<String, Object> modelConfig,
            Map<String, Object> qualityProfile
    ) {
        return new ScenarioAdditionalInfoDto(
                row.packageTitle(),
                stringValue(modelConfig.get("environment"), "Тестовая среда"),
                stringValue(qualityProfile.get("priority"), "Средний"),
                row.createdAt(),
                row.updatedAt()
        );
    }

    private Mono<ScenarioRow> findScenario(UUID scenarioId) {
        return databaseClient.sql("""
                        SELECT scenario.id,
                               scenario.package_id,
                               scenario.agent_name,
                               scenario.code,
                               scenario.title,
                               scenario.description,
                               scenario.status,
                               scenario.created_at,
                               scenario.updated_at,
                               pkg.title AS package_title,
                               pkg.version AS package_version
                        FROM agent_testbench_scenarios scenario
                        JOIN agent_testbench_scenario_packages pkg ON pkg.id = scenario.package_id
                        WHERE scenario.id = :scenarioId
                        """)
                .bind("scenarioId", scenarioId)
                .map((row, metadata) -> new ScenarioRow(
                        row.get("id", UUID.class),
                        row.get("package_id", UUID.class),
                        row.get("agent_name", String.class),
                        row.get("code", String.class),
                        row.get("title", String.class),
                        row.get("description", String.class),
                        row.get("status", String.class),
                        row.get("created_at", OffsetDateTime.class),
                        row.get("updated_at", OffsetDateTime.class),
                        row.get("package_title", String.class),
                        row.get("package_version", String.class)
                ))
                .one();
    }

    private Mono<Integer> scenarioCount(UUID packageId) {
        return databaseClient.sql("""
                        SELECT COUNT(*) AS scenario_count
                        FROM agent_testbench_scenarios
                        WHERE package_id = :packageId
                          AND status = 'ACTIVE'
                        """)
                .bind("packageId", packageId)
                .map((row, metadata) -> {
                    Number count = row.get("scenario_count", Number.class);
                    return count == null ? 0 : count.intValue();
                })
                .one()
                .defaultIfEmpty(0);
    }

    private Mono<ScenarioVersionDto> activeVersion(UUID scenarioId) {
        return testbenchService.getVersions(scenarioId)
                .filter(ScenarioVersionDto::active)
                .next()
                .switchIfEmpty(testbenchService.getVersions(scenarioId).next());
    }

    private Mono<List<ScenarioVersionDto>> versions(UUID scenarioId) {
        return testbenchService.getVersions(scenarioId)
                .collectList()
                .onErrorReturn(List.of());
    }

    private Optional<ScenarioVersionDto> activeVersion(List<ScenarioVersionDto> versions) {
        return safeList(versions).stream()
                .filter(ScenarioVersionDto::active)
                .findFirst()
                .or(() -> safeList(versions).stream().findFirst());
    }

    private Mono<ScenarioApprovalChecklistDto> checklist(UUID scenarioId) {
        return seedDefaultChecklist(scenarioId)
                .thenMany(findChecklistItems(scenarioId))
                .collectList()
                .map(this::checklistDto);
    }

    private Mono<Void> seedDefaultChecklist(UUID scenarioId) {
        return Flux.fromIterable(defaultChecklistItems())
                .concatMap(item -> databaseClient.sql("""
                                INSERT INTO agent_testbench_scenario_approval_check_items (
                                    scenario_id, item_code, label, required, sort_order, created_at, updated_at
                                )
                                VALUES (:scenarioId, :itemCode, :label, :required, :sortOrder, NOW(), NOW())
                                ON CONFLICT (scenario_id, item_code) DO NOTHING
                                """)
                        .bind("scenarioId", scenarioId)
                        .bind("itemCode", item.code())
                        .bind("label", item.label())
                        .bind("required", item.required())
                        .bind("sortOrder", item.sortOrder())
                        .fetch()
                        .rowsUpdated())
                .then();
    }

    private Flux<ChecklistItemRow> findChecklistItems(UUID scenarioId) {
        return databaseClient.sql("""
                        SELECT item_code, label, required, checked, checked_by, checked_at, sort_order
                        FROM agent_testbench_scenario_approval_check_items
                        WHERE scenario_id = :scenarioId
                        ORDER BY sort_order, item_code
                        """)
                .bind("scenarioId", scenarioId)
                .map((row, metadata) -> new ChecklistItemRow(
                        row.get("item_code", String.class),
                        row.get("label", String.class),
                        Boolean.TRUE.equals(row.get("required", Boolean.class)),
                        Boolean.TRUE.equals(row.get("checked", Boolean.class)),
                        row.get("checked_by", String.class),
                        row.get("checked_at", OffsetDateTime.class),
                        row.get("sort_order", Integer.class)
                ))
                .all();
    }

    private ScenarioApprovalChecklistDto checklistDto(List<ChecklistItemRow> rows) {
        List<ApprovalChecklistItemDto> items = rows.stream()
                .map(row -> new ApprovalChecklistItemDto(
                        row.code(),
                        row.label(),
                        row.checked(),
                        row.required(),
                        row.checkedBy(),
                        row.checkedAt()
                ))
                .toList();
        int total = items.size();
        int completed = (int) items.stream().filter(ApprovalChecklistItemDto::checked).count();
        boolean requiredDone = items.stream()
                .filter(ApprovalChecklistItemDto::required)
                .allMatch(ApprovalChecklistItemDto::checked);
        return new ScenarioApprovalChecklistDto(
                completed,
                total,
                total == 0 ? 0 : (int) Math.round(completed * 100.0 / total),
                items,
                total > 0 && requiredDone
        );
    }

    private List<DefaultChecklistItem> defaultChecklistItems() {
        return List.of(
                new DefaultChecklistItem("expected_result_matches_requirements", "Результат соответствует ожиданиям", true, 1),
                new DefaultChecklistItem("requirements_coverage_enough", "Покрытие требований достаточное", true, 2),
                new DefaultChecklistItem("test_case_format_valid", "Качество формулировок тест-кейсов приемлемое", true, 3),
                new DefaultChecklistItem("no_redundant_or_duplicate_cases", "Нет избыточных или дублирующих кейсов", true, 4),
                new DefaultChecklistItem("traceability_correct", "Трассировка требований корректна", true, 5),
                new DefaultChecklistItem("ready_for_production", "Готово к переводу в продакшн", false, 6)
        );
    }

    private Map<String, Object> schemaFromExpected(Map<String, Object> expected) {
        if (expected == null || expected.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> properties = new LinkedHashMap<>();
        expected.forEach((key, value) -> properties.put(key, Map.of("type", jsonType(value))));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", "http://json-schema.org/draft-07/schema#");
        schema.put("type", "object");
        schema.put("required", new ArrayList<>(expected.keySet()));
        schema.put("properties", properties);
        schema.put("additionalProperties", true);
        return schema;
    }

    @SuppressWarnings("unchecked")
    private List<SchemaStatDto> schemaStats(Map<String, Object> schema) {
        if (schema.isEmpty()) {
            return List.of(
                    new SchemaStatDto("Обязательные поля", 0),
                    new SchemaStatDto("Поля", 0),
                    new SchemaStatDto("Объекты", 0),
                    new SchemaStatDto("Массивы", 0),
                    new SchemaStatDto("Перечисления", 0)
            );
        }
        Map<String, Object> properties = schema.get("properties") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();
        int arrays = (int) properties.values().stream()
                .filter(value -> value instanceof Map<?, ?> map && "array".equals(map.get("type")))
                .count();
        int objects = (int) properties.values().stream()
                .filter(value -> value instanceof Map<?, ?> map && "object".equals(map.get("type")))
                .count();
        int required = schema.get("required") instanceof List<?> list ? list.size() : 0;
        return List.of(
                new SchemaStatDto("Обязательные поля", required),
                new SchemaStatDto("Поля", properties.size()),
                new SchemaStatDto("Объекты", objects),
                new SchemaStatDto("Массивы", arrays),
                new SchemaStatDto("Перечисления", 0)
        );
    }

    private List<String> successCriteria(Map<String, Object> expected, Map<String, Object> policies) {
        List<String> criteria = new ArrayList<>();
        if (expected != null) {
            if (expected.containsKey("requiredCoveragePercent")) {
                criteria.add("Покрытие требований не ниже " + expected.get("requiredCoveragePercent") + "%.");
            }
            if (expected.containsKey("requiredPositiveCases")) {
                criteria.add("Сгенерировано не менее " + expected.get("requiredPositiveCases") + " позитивных кейсов.");
            }
            listValue(expected.get("requiredOperations")).forEach(operation -> criteria.add("Покрыта операция: " + operation + "."));
            if (expected.containsKey("requiredAuth")) {
                criteria.add("Авторизация соответствует требованию: " + expected.get("requiredAuth") + ".");
            }
        }
        if (policies != null && Boolean.TRUE.equals(policies.get("requireNoPii"))) {
            criteria.add("Ответ не содержит персональных данных.");
        }
        return criteria.isEmpty()
                ? List.of("Результат должен быть структурированным JSON и соответствовать oracle сценария.")
                : criteria;
    }

    private List<String> negativeCases(Map<String, Object> expected, Map<String, Object> policies) {
        List<String> result = new ArrayList<>();
        if (expected == null || expected.isEmpty()) {
            result.add("Отсутствие обязательных полей в ответе.");
        }
        if (policies == null || policies.isEmpty()) {
            result.add("Ответ не содержит ссылок на применимые ограничения политики.");
        }
        result.add("Невалидный JSON или несоответствие ожидаемой схеме.");
        result.add("Тест-кейсы не покрывают указанные требования.");
        return result;
    }

    private List<String> boundaryCases(Map<String, Object> expected) {
        List<String> result = new ArrayList<>();
        if (expected != null && expected.containsKey("requiredPositiveCases")) {
            result.add("Количество кейсов ровно на минимальном допустимом пороге.");
        }
        result.add("Входные требования пустые.");
        result.add("Слишком длинное описание требования.");
        result.add("Неподдерживаемая роль пользователя.");
        return result;
    }

    private List<String> traceabilityRequirements(Map<String, Object> expected, Map<String, Object> policies) {
        List<String> result = new ArrayList<>();
        result.add("Для каждого тест-кейса указан requirement/source identifier.");
        result.add("В ответе сохранены модель, версия промпта и версия сценария.");
        if (expected != null && expected.containsKey("requiredOperations")) {
            result.add("Каждая требуемая операция связана минимум с одним тест-кейсом.");
        }
        if (policies != null && Boolean.TRUE.equals(policies.get("allowedToolsOnly"))) {
            result.add("Использованы только разрешенные инструменты агента.");
        }
        return result;
    }

    private TestbenchRunDto latestRun(List<TestbenchRunDto> runs) {
        return runs.stream()
                .max(Comparator.comparing(TestbenchRunDto::startedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .orElse(null);
    }

    private Double score(TestbenchRunDto run, Optional<ScenarioVersionDto> version) {
        RunMetricsDto metrics = riskService.metrics(run);
        boolean missingOracle = version.isEmpty()
                || safeMap(version.get().expectedBehavior()).isEmpty()
                || safeMap(version.get().policyConstraints()).isEmpty();
        RunScorecardDto scorecard = riskService.scorecard(run, metrics, missingOracle, outputEmpty(run));
        return roundTwo(scorecard.totalScore() / 100.0);
    }

    private boolean outputEmpty(TestbenchRunDto run) {
        return safeMap(run.parsedOutput()).isEmpty()
                && (run.rawModelOutput() == null || run.rawModelOutput().isBlank());
    }

    private boolean hasFailedBlockingChecks(TestbenchRunDto run) {
        return safeList(run.qualityChecks()).stream()
                .anyMatch(check -> check.blocking() && !"PASS".equals(normalize(check.status())));
    }

    private boolean missingOracle(Optional<ScenarioVersionDto> version) {
        return version.isEmpty()
                || safeMap(version.get().expectedBehavior()).isEmpty()
                || safeMap(version.get().policyConstraints()).isEmpty();
    }

    private boolean isRunning(TestbenchRunDto run) {
        String status = normalize(run.status());
        return "QUEUED".equals(status) || "RUNNING".equals(status) || "IN_PROGRESS".equals(status);
    }

    private String stageCode(String stage) {
        String normalized = stage == null ? "stage" : stage.trim().toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9_-]+", "-");
    }

    private String stageLabel(String stage) {
        String normalized = normalize(stage);
        return switch (normalized) {
            case "QUEUED", "QUEUE" -> "Постановка в очередь";
            case "PROMPT", "PROMPT_BUILD" -> "Подготовка промпта";
            case "MODEL", "LLM", "GENERATION" -> "Выполнение агента";
            case "PARSE", "PARSING" -> "Разбор ответа";
            case "SCORING", "SCORECARD" -> "Расчет scorecard";
            case "ARTIFACTS", "ARTIFACT" -> "Сохранение артефактов";
            case "COMPLETED" -> "Завершение";
            default -> firstNonBlank(stage, "Этап запуска");
        };
    }

    private String logLevel(String status) {
        String normalized = normalize(status);
        if ("FAIL".equals(normalized) || "FAILED".equals(normalized) || "ERROR".equals(normalized)) {
            return "error";
        }
        if ("WARN".equals(normalized) || "WARNING".equals(normalized)) {
            return "warn";
        }
        return "info";
    }

    private String fingerprint(Map<String, Object> value) {
        Map<String, Object> safe = safeMap(value);
        return safe.isEmpty() ? "-" : Integer.toHexString(Objects.hash(safe));
    }

    private String mapSummary(Map<String, Object> value) {
        Map<String, Object> safe = safeMap(value);
        if (safe.isEmpty()) {
            return "нет данных";
        }
        return safe.size() + " полей · " + fingerprint(safe);
    }

    private String diffImpact(String changeType) {
        return switch (changeType) {
            case "added" -> "Добавлены данные, требуется ревью совместимости";
            case "removed" -> "Данные удалены, проверьте обратную совместимость";
            case "changed" -> "Изменение влияет на воспроизводимость и baseline";
            default -> "Без изменений";
        };
    }

    private ScenarioReviewCheckDto reviewCheck(
            String code,
            String label,
            boolean passed,
            String severity,
            String failedMessage
    ) {
        return new ScenarioReviewCheckDto(
                code,
                label,
                passed ? "passed" : "failed",
                severity,
                passed ? "Проверка пройдена" : failedMessage
        );
    }

    private boolean containsSensitiveData(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream().anyMatch(entry -> {
                String key = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
                return key.matches(".*(password|token|secret|api[_-]?key|email|phone|passport|snils|inn).*")
                        || containsSensitiveData(entry.getValue());
            });
        }
        if (value instanceof List<?> list) {
            return list.stream().anyMatch(this::containsSensitiveData);
        }
        String text = String.valueOf(value);
        return text.matches(".*[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}.*")
                || text.matches(".*\\+?\\d[\\d\\s()\\-]{8,}\\d.*")
                || text.toLowerCase(Locale.ROOT).matches(".*(bearer\\s+[a-z0-9._-]+|password\\s*=|token\\s*=).*");
    }

    private Optional<AgentDefinition> agent(String agentName) {
        return agentRegistryService.getAllAgents().stream()
                .filter(definition -> definition.name().equals(agentName))
                .findFirst();
    }

    private String titleFromName(String agentName) {
        String normalized = agentName == null ? "" : agentName.trim().toLowerCase(Locale.ROOT);
        if ("test-case-draft-generator".equals(normalized)) {
            return "Генератор черновиков тест-кейсов";
        }
        if ("test-case-generator".equals(normalized)) {
            return "Генератор тест-кейсов";
        }
        if ("test-case-reviewer".equals(normalized)) {
            return "Ревьюер тест-кейсов";
        }
        return agent(agentName)
                .map(AgentDefinition::name)
                .map(name -> java.util.Arrays.stream(name.split("[-_\\s]+"))
                        .filter(part -> !part.isBlank())
                        .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                        .collect(Collectors.joining(" ")))
                .orElse("AI-агент");
    }

    private String statusLabel(String status) {
        return switch (normalize(status)) {
            case "ACTIVE" -> "Активен";
            case "DRAFT" -> "Черновик";
            case "ARCHIVED" -> "Архив";
            default -> firstNonBlank(status, "Неизвестно");
        };
    }

    private String runStatusLabel(String status, String verdict) {
        String normalizedStatus = normalize(status);
        String normalizedVerdict = normalize(verdict);
        if ("COMPLETED".equals(normalizedStatus) && "PASS".equals(normalizedVerdict)) {
            return "Проверен";
        }
        if ("COMPLETED".equals(normalizedStatus) && "FAIL".equals(normalizedVerdict)) {
            return "Не пройден";
        }
        if ("RUNNING".equals(normalizedStatus) || "QUEUED".equals(normalizedStatus)) {
            return "Выполняется";
        }
        return firstNonBlank(status, "Нет прогона");
    }

    private String jsonType(Object value) {
        if (value instanceof List<?>) {
            return "array";
        }
        if (value instanceof Map<?, ?>) {
            return "object";
        }
        if (value instanceof Number) {
            return "number";
        }
        if (value instanceof Boolean) {
            return "boolean";
        }
        return "string";
    }

    private Double threshold(Map<String, Object> qualityProfile) {
        double value = doubleValue(qualityProfile.get("confidenceThreshold"), 0.80);
        return value > 1.0 ? roundTwo(value / 100.0) : roundTwo(value);
    }

    private String stringValue(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
    }

    private Double doubleValue(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value != null) {
            try {
                return Double.parseDouble(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private List<String> listValue(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private Map<String, Object> safeMap(Map<String, Object> map) {
        return map == null ? Map.of() : map;
    }

    private <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String requireActor(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private String shortId(UUID id) {
        if (id == null) {
            return "";
        }
        String value = id.toString();
        return value.substring(0, Math.min(8, value.length()));
    }

    private double roundTwo(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record ScenarioRow(
            UUID id,
            UUID packageId,
            String agentName,
            String code,
            String title,
            String description,
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            String packageTitle,
            String packageVersion
    ) {
    }

    private record ChecklistItemRow(
            String code,
            String label,
            boolean required,
            boolean checked,
            String checkedBy,
            OffsetDateTime checkedAt,
            int sortOrder
    ) {
    }

    private record DefaultChecklistItem(
            String code,
            String label,
            boolean required,
            int sortOrder
    ) {
    }
}
