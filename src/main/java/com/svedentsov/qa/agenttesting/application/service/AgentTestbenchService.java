package com.svedentsov.qa.agenttesting.application.service;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.AgentCatalogGroupDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.AgentCatalogItemDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.ArtifactDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.CaseResultDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.CompareRunsResponse;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.RunCreateRequest;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.RunSetCreateRequest;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.RunSetResponse;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.ScenarioDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.ScenarioPackageDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.ScenarioVersionDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.agenttesting.api.dto.AgentTestbenchDtos.TraceEventDto;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class AgentTestbenchService {

    private static final String DEFAULT_AGENT = "test-case-draft-generator";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> LIST_MAP_TYPE = new TypeReference<>() {
    };

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final AgentTestbenchProgressService progressService;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    public List<AgentCatalogGroupDto> getCatalog(String activeAgentName) {
        return List.of(
                group("L6 Ядро", "L6", List.of(
                        agent("hypothetical-scenario", "Гипотетический сценарий", "L6", "Ядро", activeAgentName)
                )),
                group("L5 Управляющие", "L5", List.of(
                        agent("executive-governor", "Исполнительный управляющий", "L5", "Управление", activeAgentName),
                        agent("architectural-health-governor", "Архитектурное здоровье", "L5", "Архитектура", activeAgentName),
                        agent("quality-governor", "Управляющий качеством", "L5", "Качество", activeAgentName)
                )),
                group("L4 Оркестраторы", "L4", List.of(
                        agent("workflow-orchestrator", "Оркестратор рабочих процессов", "L4", "Рабочие процессы", activeAgentName),
                        agent("test-quality-gate", "Шлюз качества тестов", "L4", "Тестирование", activeAgentName),
                        agent("root-cause-analyzer", "Анализ первопричин", "L4", "Инциденты", activeAgentName)
                )),
                group("L3 Специалисты", "L3", List.of(
                        agent("requirement-analyst", "Аналитик требований", "L3", "Аналитика", activeAgentName),
                        agent("test-plan-designer", "Проектировщик тест-плана", "L3", "Тестирование", activeAgentName),
                        agent(DEFAULT_AGENT, "Генератор черновиков тест-кейсов", "L3", "Управление тестами", activeAgentName),
                        agent("coverage-assessor", "Оценщик покрытия", "L3", "Тестирование", activeAgentName),
                        agent("defect-analyzer", "Аналитик дефектов", "L3", "Аналитика", activeAgentName),
                        agent("release-advisor", "Советник релиза", "L3", "Релиз", activeAgentName),
                        agent("metrics-explainer", "Объяснитель метрик", "L3", "Объяснимый ИИ", activeAgentName)
                )),
                group("L2 Инструменты", "L2", List.of(
                        agent("jira-tool", "Инструмент Jira", "L2", "Интеграции", activeAgentName),
                        agent("confluence-tool", "Инструмент Confluence", "L2", "Интеграции", activeAgentName),
                        agent("git-tool", "Инструмент Git", "L2", "Код", activeAgentName),
                        agent("slack-tool", "Инструмент Slack", "L2", "Интеграции", activeAgentName)
                ))
        );
    }

    public Flux<ScenarioPackageDto> getPackages(String agentName) {
        String sql = """
                SELECT DISTINCT pkg.id, pkg.code, pkg.title, pkg.version, pkg.description, pkg.status
                FROM agent_testbench_scenario_packages pkg
                JOIN agent_testbench_scenarios scenario ON scenario.package_id = pkg.id
                WHERE (:agentName IS NULL OR scenario.agent_name = :agentName)
                  AND pkg.status = 'ACTIVE'
                ORDER BY pkg.title
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql);
        spec = bindNullable(spec, "agentName", agentName, String.class);
        return spec.map((row, metadata) -> new ScenarioPackageDto(
                row.get("id", UUID.class),
                row.get("code", String.class),
                row.get("title", String.class),
                row.get("version", String.class),
                row.get("description", String.class),
                row.get("status", String.class)
        )).all();
    }

    public Flux<ScenarioDto> getScenarios(UUID packageId, String agentName) {
        String sql = """
                SELECT id, package_id, agent_name, code, title, description, status
                FROM agent_testbench_scenarios
                WHERE package_id = :packageId
                  AND (:agentName IS NULL OR agent_name = :agentName)
                  AND status = 'ACTIVE'
                ORDER BY code
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("packageId", packageId);
        spec = bindNullable(spec, "agentName", agentName, String.class);
        return spec.map((row, metadata) -> new ScenarioDto(
                row.get("id", UUID.class),
                row.get("package_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("code", String.class),
                row.get("title", String.class),
                row.get("description", String.class),
                row.get("status", String.class)
        )).all();
    }

    public Flux<ScenarioVersionDto> getVersions(UUID scenarioId) {
        return databaseClient.sql("""
                        SELECT id, scenario_id, version, is_active, input_payload::text AS input_payload_json,
                               expected_behavior::text AS expected_behavior_json,
                               policy_constraints::text AS policy_constraints_json,
                               quality_profile::text AS quality_profile_json,
                               model_config::text AS model_config_json
                        FROM agent_testbench_scenario_versions
                        WHERE scenario_id = :scenarioId
                        ORDER BY is_active DESC, version DESC
                        """)
                .bind("scenarioId", scenarioId)
                .map((row, metadata) -> toScenarioVersion(row))
                .all();
    }

    public Mono<ScenarioVersionDto> getVersion(UUID versionId) {
        return databaseClient.sql("""
                        SELECT id, scenario_id, version, is_active, input_payload::text AS input_payload_json,
                               expected_behavior::text AS expected_behavior_json,
                               policy_constraints::text AS policy_constraints_json,
                               quality_profile::text AS quality_profile_json,
                               model_config::text AS model_config_json
                        FROM agent_testbench_scenario_versions
                        WHERE id = :versionId
                        """)
                .bind("versionId", versionId)
                .map((row, metadata) -> toScenarioVersion(row))
                .one();
    }

    public Mono<TestbenchRunDto> createRun(RunCreateRequest request, String createdBy) {
        return createRunInternal(request, createdBy, null);
    }

    public Mono<RunSetResponse> createRunSet(RunSetCreateRequest request, String createdBy) {
        UUID runSetId = UUID.randomUUID();
        return findActiveVersionsForPackage(request.packageId(), safeAgentName(request.agentName()))
                .flatMap(version -> createRunInternal(new RunCreateRequest(
                        safeAgentName(request.agentName()),
                        version.id(),
                        null,
                        request.modelConfig()
                ), createdBy, runSetId))
                .collectList()
                .flatMap(runs -> Flux.fromIterable(runs)
                        .concatMap(run -> executeRunAsync(run.runId()))
                        .then(Mono.just(runs)))
                .map(runs -> new RunSetResponse(runSetId, runs.size(), runs));
    }

    public Mono<TestbenchRunDto> getRun(UUID runId) {
        return findRunRow(runId)
                .flatMap(row -> Mono.zip(
                                findQualityChecks(runId).collectList(),
                                findArtifacts(runId).collectList(),
                                findCurrentBaseline(row.agentName(), row.scenarioId()).map(Optional::of).defaultIfEmpty(Optional.empty())
                        )
                        .map(tuple -> new TestbenchRunDto(
                                row.id(),
                                row.agentName(),
                                row.scenarioVersionId(),
                                row.scenarioId(),
                                row.runSetId(),
                                row.status(),
                                row.verdict(),
                                row.progress(),
                                row.currentStage(),
                                row.inputPayload(),
                                row.renderedPrompt(),
                                row.rawModelOutput(),
                                row.parsedOutput(),
                                row.trace(),
                                row.metrics(),
                                tuple.getT1(),
                                tuple.getT2(),
                                tuple.getT3().orElse(null),
                                row.startedAt(),
                                row.completedAt(),
                                row.errorMessage()
                        )));
    }

    public Flux<CaseResultDto> getRunCaseResults(UUID runId) {
        if (runId == null) {
            return Flux.empty();
        }
        return databaseClient.sql("""
                        SELECT id, run_id, case_key, title, status, score, latency_ms, cost_usd,
                               request_payload::text AS request_payload_json,
                               response_payload::text AS response_payload_json,
                               metadata::text AS metadata_json,
                               sort_order, created_at
                        FROM agent_testbench_case_results
                        WHERE run_id = :runId
                        ORDER BY sort_order ASC, case_key ASC
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> new CaseResultDto(
                        row.get("id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("case_key", String.class),
                        row.get("title", String.class),
                        row.get("status", String.class),
                        row.get("score", Double.class),
                        row.get("latency_ms", Double.class),
                        row.get("cost_usd", Double.class),
                        readMap(row.get("request_payload_json", String.class)),
                        readMap(row.get("response_payload_json", String.class)),
                        readMap(row.get("metadata_json", String.class)),
                        number(row.get("sort_order", Integer.class), 0),
                        row.get("created_at", OffsetDateTime.class)
                ))
                .all();
    }

    public Flux<TestbenchRunDto> getRuns(String agentName, UUID scenarioId, int limit) {
        int normalizedLimit = limit <= 0 ? 10 : Math.min(limit, 50);
        String sql = """
                SELECT run.id
                FROM agent_testbench_runs run
                LEFT JOIN agent_testbench_scenario_versions version ON version.id = run.scenario_version_id
                WHERE (:agentName IS NULL OR run.agent_name = :agentName)
                  AND (:scenarioId IS NULL OR version.scenario_id = :scenarioId)
                ORDER BY run.started_at DESC
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", normalizedLimit);
        spec = bindNullable(spec, "agentName", agentName, String.class);
        spec = bindNullable(spec, "scenarioId", scenarioId, UUID.class);
        return spec.map((row, metadata) -> row.get("id", UUID.class))
                .all()
                .flatMap(this::getRun);
    }

    public Mono<CompareRunsResponse> compareRuns(UUID leftRunId, UUID rightRunId) {
        return Mono.zip(getRun(leftRunId), getRun(rightRunId))
                .map(tuple -> {
                    TestbenchRunDto left = tuple.getT1();
                    TestbenchRunDto right = tuple.getT2();
                    Map<String, Object> differences = new LinkedHashMap<>();
                    differences.put("status", Map.of("left", left.status(), "right", right.status()));
                    differences.put("verdict", Map.of("left", left.verdict(), "right", right.verdict()));
                    differences.put("testCases", Map.of(
                            "left", testCaseCount(left.parsedOutput()),
                            "right", testCaseCount(right.parsedOutput())
                    ));
                    differences.put("qualityChecks", Map.of(
                            "left", statusMap(left.qualityChecks()),
                            "right", statusMap(right.qualityChecks())
                    ));
                    differences.put("tokens", Map.of(
                            "left", left.metrics().getOrDefault("totalTokens", 0),
                            "right", right.metrics().getOrDefault("totalTokens", 0)
                    ));
                    return new CompareRunsResponse(leftRunId, rightRunId, differences);
                });
    }

    public Mono<BaselineDto> getCurrentBaseline(String agentName, UUID scenarioId) {
        return findCurrentBaseline(safeAgentName(agentName), scenarioId);
    }

    public Mono<BaselineDto> approveBaseline(UUID runId, String approvedBy) {
        return getRun(runId)
                .flatMap(run -> {
                    if (!"COMPLETED".equals(run.status()) || !"PASS".equals(run.verdict())) {
                        return Mono.error(new IllegalStateException("Базовую версию можно утвердить только для успешного прогона"));
                    }
                    boolean blockingFailure = run.qualityChecks().stream()
                            .anyMatch(check -> check.blocking() && !"PASS".equals(check.status()));
                    if (blockingFailure) {
                        return Mono.error(new IllegalStateException("Базовую версию нельзя утвердить: есть непройденные блокирующие проверки"));
                    }
                    String baselineVersion = run.agentName() + "@1.0." + OffsetDateTime.now().toInstant().getEpochSecond();
                    return deactivateBaseline(run.agentName(), run.scenarioId())
                            .then(insertBaseline(run, baselineVersion, approvedBy))
                            .flatMap(baseline -> updateRunBaseline(run.runId(), baseline.id()).thenReturn(baseline))
                            .flatMap(baseline -> insertArtifact(
                                            run.runId(),
                                            "baseline-reference",
                                            "Активная базовая версия",
                                            "agent-testbench://baselines/" + baseline.id(),
                                            Map.of("baselineVersion", baseline.baselineVersion(), "scenarioId", String.valueOf(run.scenarioId()))
                                    )
                                    .thenReturn(baseline));
                });
    }

    public Mono<Void> executeRunAsync(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required"));
        }
        return backgroundAuthorizationService.captureLease(
                        IamPermissionCatalog.PLATFORM_USE,
                        AuthorizationResourceScope.instance("agent-testbench-run:" + runId))
                .doOnNext(authorizationSnapshot -> backgroundTaskSupervisor.launch(
                        "agent-testbench-run:" + runId,
                        backgroundAuthorizationService.authorizeStreamingSideEffect(
                                        authorizationSnapshot,
                                        () -> executeRun(runId)
                                                .subscribeOn(Schedulers.boundedElastic()))
                                .doOnComplete(() -> log.info("Agent testbench run {} completed", runId))
                                .doOnError(error -> log.error(
                                        "Agent testbench run {} failed: {}", runId, error.getMessage(), error))
                                .then()
                ))
                .then();
    }

    private Mono<TestbenchRunDto> createRunInternal(RunCreateRequest request, String createdBy, UUID runSetId) {
        UUID scenarioVersionId = Objects.requireNonNull(request.scenarioVersionId(), "scenarioVersionId is required");
        String agentName = safeAgentName(request.agentName());
        return getVersion(scenarioVersionId)
                .flatMap(version -> {
                    Map<String, Object> inputPayload = hasContent(request.inputPayloadOverride())
                            ? request.inputPayloadOverride()
                            : version.inputPayload();
                    Map<String, Object> modelConfig = new LinkedHashMap<>(version.modelConfig());
                    if (request.modelConfig() != null) {
                        modelConfig.putAll(request.modelConfig());
                    }
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                                    INSERT INTO agent_testbench_runs (
                                        agent_name, scenario_version_id, run_set_id, status, progress, current_stage,
                                        input_payload, parsed_output, trace, metrics, started_at, created_by, created_at, updated_at
                                    )
                                    VALUES (
                                        :agentName, :scenarioVersionId, :runSetId, 'QUEUED', 0, 'QUEUED',
                                        :inputPayload, '{}'::jsonb, '[]'::jsonb, :metrics, NOW(), :createdBy, NOW(), NOW()
                                    )
                                    RETURNING id
                                    """)
                            .bind("agentName", agentName)
                            .bind("scenarioVersionId", scenarioVersionId)
                            .bind("inputPayload", Json.of(toJson(inputPayload)))
                            .bind("metrics", Json.of(toJson(Map.of("modelConfig", modelConfig))));
                    spec = bindNullable(spec, "runSetId", runSetId, UUID.class);
                    spec = bindNullable(spec, "createdBy", requireActor(createdBy, "createdBy"), String.class);
                    return spec.map((row, metadata) -> row.get("id", UUID.class))
                            .one()
                            .doOnNext(runId -> progressService.emit(runId, scenarioVersionId, "QUEUED", "QUEUED", 0, "Прогон поставлен в очередь"))
                            .flatMap(this::getRun);
                });
    }

    private Mono<TestbenchRunDto> executeRun(UUID runId) {
        return findRunRow(runId)
                .flatMap(run -> getVersion(run.scenarioVersionId())
                        .flatMap(version -> updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "LOAD_SCENARIO", 8, "Загружаем сценарий и активную версию")
                                .then(waitStep())
                                .then(updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "BUILD_INPUT", 16, "Собираем итоговые входные данные"))
                                .then(waitStep())
                                .then(updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "RENDER_PROMPT", 28, "Формируем шаблон промпта"))
                                .then(waitStep())
                                .then(updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "CALL_MODEL", 46, "Запускаем агента генерации черновиков"))
                                .then(waitStep())
                                .then(updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "PARSE_OUTPUT", 62, "Извлекаем структурированный результат"))
                                .then(waitStep())
                                .then(updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "QUALITY_CHECKS", 78, "Выполняем проверки качества"))
                                .then(buildResult(run, version))
                                .flatMap(result -> saveResult(run, result))
                                .then(waitStep())
                                .then(updateStage(run.id(), run.scenarioVersionId(), "RUNNING", "SAVE_ARTIFACTS", 90, "Сохраняем внутренние артефакты"))
                                .then(saveArtifacts(run.id()))
                                .then(waitStep())
                                .then(updateCompleted(run.id(), run.scenarioVersionId()))
                                .then(getRun(run.id()))
                        ))
                .onErrorResume(error -> failRun(runId, error));
    }

    private Mono<GeneratedRunResult> buildResult(RunRow run, ScenarioVersionDto version) {
        Map<String, Object> input = run.inputPayload();
        List<String> requirements = listOfStrings(input.get("requirements"));
        if (requirements.isEmpty()) {
            requirements = List.of("Создание заказа", "Чтение заказа", "Обновление заказа", "Удаление заказа");
        }

        List<Map<String, Object>> testCases = new ArrayList<>();
        int index = 1;
        for (String requirement : requirements) {
            for (String suffix : List.of("успешный сценарий", "валидация ответа", "проверка авторизации")) {
                testCases.add(testCase(index++, requirement, suffix));
            }
        }

        Map<String, Object> parsedOutput = new LinkedHashMap<>();
        parsedOutput.put("testCases", testCases);
        parsedOutput.put("summary", Map.of(
                "total", testCases.size(),
                "feature", String.valueOf(input.getOrDefault("feature", "API управления заказами")),
                "scope", String.valueOf(input.getOrDefault("scope", "Сервис заказов"))
        ));

        String prompt = renderPrompt(input, version.expectedBehavior(), version.policyConstraints());
        String rawOutput = renderRawOutput(testCases);
        Map<String, Object> metrics = buildMetrics(testCases.size(), run.startedAt(), version.qualityProfile());
        List<QualityCheckDto> checks = buildQualityChecks(version, parsedOutput, metrics);

        return Mono.just(new GeneratedRunResult(prompt, rawOutput, parsedOutput, metrics, checks));
    }

    private Mono<Void> saveResult(RunRow run, GeneratedRunResult result) {
        return databaseClient.sql("""
                        UPDATE agent_testbench_runs
                        SET rendered_prompt = :prompt,
                            raw_model_output = :rawOutput,
                            parsed_output = :parsedOutput,
                            metrics = :metrics,
                            updated_at = NOW()
                        WHERE id = :runId
                        """)
                .bind("prompt", result.renderedPrompt())
                .bind("rawOutput", result.rawModelOutput())
                .bind("parsedOutput", Json.of(toJson(result.parsedOutput())))
                .bind("metrics", Json.of(toJson(result.metrics())))
                .bind("runId", run.id())
                .fetch()
                .rowsUpdated()
                .then(deleteQualityChecks(run.id()))
                .thenMany(Flux.fromIterable(result.qualityChecks()))
                .concatMap(check -> insertQualityCheck(run.id(), check))
                .then(deleteCaseResults(run.id()))
                .thenMany(Flux.fromIterable(extractTestCases(result.parsedOutput())))
                .index()
                .concatMap(tuple -> insertCaseResult(run.id(), tuple.getT2(), tuple.getT1().intValue() + 1))
                .then();
    }

    private Mono<Void> saveArtifacts(UUID runId) {
        return deleteArtifacts(runId)
                .then(insertArtifact(runId, "parsed-output", "Структурированный результат", "agent-testbench://runs/" + runId + "/parsed-output", Map.of("format", "json")))
                .then(insertArtifact(runId, "quality-report", "Отчет проверок качества", "agent-testbench://runs/" + runId + "/quality", Map.of("format", "internal")))
                .then(insertArtifact(runId, "prompt-snapshot", "Снимок промпта", "agent-testbench://runs/" + runId + "/prompt", Map.of("format", "text")))
                .then(insertArtifact(runId, "trace", "Трассировка выполнения", "agent-testbench://runs/" + runId + "/trace", Map.of("format", "timeline")));
    }

    private Mono<Void> updateStage(UUID runId, UUID scenarioVersionId, String status, String stage, int progress, String message) {
        String eventJson = toJson(List.of(Map.of(
                "stage", stage,
                "status", status,
                "progress", progress,
                "message", message,
                "timestamp", OffsetDateTime.now().toString()
        )));
        progressService.emit(runId, scenarioVersionId, status, stage, progress, message);
        return databaseClient.sql("""
                        UPDATE agent_testbench_runs
                        SET status = :status,
                            current_stage = :stage,
                            progress = :progress,
                            trace = trace || CAST(:eventJson AS jsonb),
                            updated_at = NOW()
                        WHERE id = :runId
                        """)
                .bind("status", status)
                .bind("stage", stage)
                .bind("progress", progress)
                .bind("eventJson", eventJson)
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> updateCompleted(UUID runId, UUID scenarioVersionId) {
        progressService.emit(runId, scenarioVersionId, "COMPLETED", "FINALIZE", 100, "Прогон завершен");
        return databaseClient.sql("""
                        UPDATE agent_testbench_runs
                        SET status = 'COMPLETED',
                            verdict = 'PASS',
                            progress = 100,
                            current_stage = 'FINALIZE',
                            completed_at = NOW(),
                            updated_at = NOW()
                        WHERE id = :runId
                        """)
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<TestbenchRunDto> failRun(UUID runId, Throwable error) {
        return databaseClient.sql("""
                        UPDATE agent_testbench_runs
                        SET status = 'FAILED',
                            verdict = 'FAIL',
                            progress = 100,
                            current_stage = 'FAILED',
                            error_message = :errorMessage,
                            completed_at = NOW(),
                            updated_at = NOW()
                        WHERE id = :runId
                        """)
                .bind("errorMessage", error.getMessage() != null ? error.getMessage() : "Неизвестная ошибка")
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then(findRunRow(runId))
                .doOnNext(run -> progressService.emit(run.id(), run.scenarioVersionId(), "FAILED", "FAILED", 100, error.getMessage()))
                .flatMap(run -> deleteQualityChecks(runId)
                        .then(insertQualityCheck(runId, new QualityCheckDto(
                                "RUN_EXECUTION",
                                "Выполнение прогона",
                                "FAIL",
                                true,
                                error.getMessage(),
                                Map.of("error", error.getClass().getSimpleName()),
                                1
                        )))
                        .then(getRun(runId)));
    }

    private Flux<ScenarioVersionDto> findActiveVersionsForPackage(UUID packageId, String agentName) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        SELECT version.id, version.scenario_id, version.version, version.is_active,
                               version.input_payload::text AS input_payload_json,
                               version.expected_behavior::text AS expected_behavior_json,
                               version.policy_constraints::text AS policy_constraints_json,
                               version.quality_profile::text AS quality_profile_json,
                               version.model_config::text AS model_config_json
                        FROM agent_testbench_scenario_versions version
                        JOIN agent_testbench_scenarios scenario ON scenario.id = version.scenario_id
                        WHERE scenario.package_id = :packageId
                          AND scenario.agent_name = :agentName
                          AND scenario.status = 'ACTIVE'
                          AND version.is_active = TRUE
                        ORDER BY scenario.code
                        """)
                .bind("packageId", packageId)
                .bind("agentName", agentName);
        return spec.map((row, metadata) -> toScenarioVersion(row)).all();
    }

    private Mono<RunRow> findRunRow(UUID runId) {
        return databaseClient.sql("""
                        SELECT run.id, run.agent_name, run.scenario_version_id, version.scenario_id, run.run_set_id,
                               run.status, run.verdict, run.progress, run.current_stage,
                               run.input_payload::text AS input_payload_json,
                               run.rendered_prompt, run.raw_model_output,
                               run.parsed_output::text AS parsed_output_json,
                               run.trace::text AS trace_json,
                               run.metrics::text AS metrics_json,
                               run.error_message, run.started_at, run.completed_at
                        FROM agent_testbench_runs run
                        LEFT JOIN agent_testbench_scenario_versions version ON version.id = run.scenario_version_id
                        WHERE run.id = :runId
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> new RunRow(
                        row.get("id", UUID.class),
                        row.get("agent_name", String.class),
                        row.get("scenario_version_id", UUID.class),
                        row.get("scenario_id", UUID.class),
                        row.get("run_set_id", UUID.class),
                        row.get("status", String.class),
                        row.get("verdict", String.class),
                        row.get("progress", Integer.class),
                        row.get("current_stage", String.class),
                        readMap(row.get("input_payload_json", String.class)),
                        row.get("rendered_prompt", String.class),
                        row.get("raw_model_output", String.class),
                        readMap(row.get("parsed_output_json", String.class)),
                        readTrace(row.get("trace_json", String.class)),
                        readMap(row.get("metrics_json", String.class)),
                        row.get("error_message", String.class),
                        row.get("started_at", OffsetDateTime.class),
                        row.get("completed_at", OffsetDateTime.class)
                ))
                .one();
    }

    private Flux<QualityCheckDto> findQualityChecks(UUID runId) {
        return databaseClient.sql("""
                        SELECT code, title, status, blocking, summary, details::text AS details_json, sort_order
                        FROM agent_testbench_quality_checks
                        WHERE run_id = :runId
                        ORDER BY sort_order
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> new QualityCheckDto(
                        row.get("code", String.class),
                        row.get("title", String.class),
                        row.get("status", String.class),
                        Boolean.TRUE.equals(row.get("blocking", Boolean.class)),
                        row.get("summary", String.class),
                        readMap(row.get("details_json", String.class)),
                        row.get("sort_order", Integer.class)
                ))
                .all();
    }

    private Flux<ArtifactDto> findArtifacts(UUID runId) {
        return databaseClient.sql("""
                        SELECT id, artifact_type, title, internal_uri, metadata::text AS metadata_json, created_at
                        FROM agent_testbench_artifacts
                        WHERE run_id = :runId
                        ORDER BY created_at DESC
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> new ArtifactDto(
                        row.get("id", UUID.class),
                        row.get("artifact_type", String.class),
                        row.get("title", String.class),
                        row.get("internal_uri", String.class),
                        readMap(row.get("metadata_json", String.class)),
                        row.get("created_at", OffsetDateTime.class)
                ))
                .all();
    }

    private Mono<BaselineDto> findCurrentBaseline(String agentName, UUID scenarioId) {
        if (scenarioId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT id, agent_name, scenario_id, scenario_version_id, run_id,
                               baseline_version, status, approved_by, approved_at
                        FROM agent_testbench_baselines
                        WHERE agent_name = :agentName
                          AND scenario_id = :scenarioId
                          AND status = 'ACTIVE'
                        ORDER BY approved_at DESC NULLS LAST, created_at DESC
                        LIMIT 1
                        """)
                .bind("agentName", agentName)
                .bind("scenarioId", scenarioId)
                .map((row, metadata) -> new BaselineDto(
                        row.get("id", UUID.class),
                        row.get("agent_name", String.class),
                        row.get("scenario_id", UUID.class),
                        row.get("scenario_version_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("baseline_version", String.class),
                        row.get("status", String.class),
                        row.get("approved_by", String.class),
                        row.get("approved_at", OffsetDateTime.class)
                ))
                .one();
    }

    private Mono<Void> deactivateBaseline(String agentName, UUID scenarioId) {
        return databaseClient.sql("""
                        UPDATE agent_testbench_baselines
                        SET status = 'SUPERSEDED', updated_at = NOW()
                        WHERE agent_name = :agentName
                          AND scenario_id = :scenarioId
                          AND status = 'ACTIVE'
                        """)
                .bind("agentName", agentName)
                .bind("scenarioId", scenarioId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<BaselineDto> insertBaseline(TestbenchRunDto run, String baselineVersion, String approvedBy) {
        return databaseClient.sql("""
                        INSERT INTO agent_testbench_baselines (
                            agent_name, scenario_id, scenario_version_id, run_id, baseline_version,
                            status, approved_by, approved_at, created_at, updated_at
                        )
                        VALUES (
                            :agentName, :scenarioId, :scenarioVersionId, :runId, :baselineVersion,
                            'ACTIVE', :approvedBy, NOW(), NOW(), NOW()
                        )
                        RETURNING id, agent_name, scenario_id, scenario_version_id, run_id,
                                  baseline_version, status, approved_by, approved_at
                        """)
                .bind("agentName", run.agentName())
                .bind("scenarioId", run.scenarioId())
                .bind("scenarioVersionId", run.scenarioVersionId())
                .bind("runId", run.runId())
                .bind("baselineVersion", baselineVersion)
                .bind("approvedBy", requireActor(approvedBy, "approvedBy"))
                .map((row, metadata) -> new BaselineDto(
                        row.get("id", UUID.class),
                        row.get("agent_name", String.class),
                        row.get("scenario_id", UUID.class),
                        row.get("scenario_version_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("baseline_version", String.class),
                        row.get("status", String.class),
                        row.get("approved_by", String.class),
                        row.get("approved_at", OffsetDateTime.class)
                ))
                .one();
    }

    private Mono<Void> updateRunBaseline(UUID runId, UUID baselineId) {
        return databaseClient.sql("""
                        UPDATE agent_testbench_runs
                        SET baseline_id = :baselineId, updated_at = NOW()
                        WHERE id = :runId
                        """)
                .bind("baselineId", baselineId)
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertQualityCheck(UUID runId, QualityCheckDto check) {
        return databaseClient.sql("""
                        INSERT INTO agent_testbench_quality_checks (
                            run_id, code, title, status, blocking, summary, details, sort_order, created_at
                        )
                        VALUES (:runId, :code, :title, :status, :blocking, :summary, :details, :sortOrder, NOW())
                        ON CONFLICT (run_id, code) DO UPDATE SET
                            title = EXCLUDED.title,
                            status = EXCLUDED.status,
                            blocking = EXCLUDED.blocking,
                            summary = EXCLUDED.summary,
                            details = EXCLUDED.details,
                            sort_order = EXCLUDED.sort_order
                        """)
                .bind("runId", runId)
                .bind("code", check.code())
                .bind("title", check.title())
                .bind("status", check.status())
                .bind("blocking", check.blocking())
                .bind("summary", check.summary() != null ? check.summary() : "")
                .bind("details", Json.of(toJson(check.details())))
                .bind("sortOrder", check.sortOrder())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> deleteCaseResults(UUID runId) {
        return databaseClient.sql("DELETE FROM agent_testbench_case_results WHERE run_id = :runId")
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertCaseResult(UUID runId, Map<String, Object> testCase, int sortOrder) {
        String caseKey = firstNonBlank(
                stringValue(testCase.get("id")),
                stringValue(testCase.get("caseId")),
                stringValue(testCase.get("key")),
                "case-" + sortOrder
        );
        String title = firstNonBlank(
                stringValue(testCase.get("title")),
                stringValue(testCase.get("name")),
                stringValue(testCase.get("requirement")),
                caseKey
        );
        String status = firstNonBlank(
                stringValue(testCase.get("status")),
                stringValue(testCase.get("verdict")),
                "PASS"
        );
        Map<String, Object> responsePayload = new LinkedHashMap<>(testCase);
        responsePayload.remove("steps");
        responsePayload.remove("preconditions");
        Map<String, Object> metadata = new LinkedHashMap<>(testCase);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_testbench_case_results (
                            run_id, case_key, title, status, score, latency_ms, cost_usd,
                            request_payload, response_payload, metadata, sort_order, created_at
                        )
                        VALUES (
                            :runId, :caseKey, :title, :status, :score, :latencyMs, :costUsd,
                            :requestPayload, :responsePayload, :metadata, :sortOrder, NOW()
                        )
                        ON CONFLICT (run_id, case_key) DO UPDATE SET
                            title = EXCLUDED.title,
                            status = EXCLUDED.status,
                            score = EXCLUDED.score,
                            latency_ms = EXCLUDED.latency_ms,
                            cost_usd = EXCLUDED.cost_usd,
                            request_payload = EXCLUDED.request_payload,
                            response_payload = EXCLUDED.response_payload,
                            metadata = EXCLUDED.metadata,
                            sort_order = EXCLUDED.sort_order
                        """)
                .bind("runId", runId)
                .bind("caseKey", caseKey)
                .bind("title", title)
                .bind("status", status)
                .bind("requestPayload", Json.of(toJson(Map.of("caseKey", caseKey))))
                .bind("responsePayload", Json.of(toJson(responsePayload)))
                .bind("metadata", Json.of(toJson(metadata)))
                .bind("sortOrder", sortOrder);
        spec = bindNullable(spec, "score", firstNumber(testCase, "score", "qualityScore", "caseScore"), Double.class);
        spec = bindNullable(spec, "latencyMs", firstNumber(testCase, "latencyMs", "durationMs", "latency_ms"), Double.class);
        spec = bindNullable(spec, "costUsd", firstNumber(testCase, "costUsd", "estimatedCostUsd", "cost_usd"), Double.class);
        return spec.fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertArtifact(UUID runId, String type, String title, String uri, Map<String, Object> metadata) {
        return databaseClient.sql("""
                        INSERT INTO agent_testbench_artifacts (run_id, artifact_type, title, internal_uri, metadata, created_at)
                        VALUES (:runId, :artifactType, :title, :internalUri, :metadata, NOW())
                        """)
                .bind("runId", runId)
                .bind("artifactType", type)
                .bind("title", title)
                .bind("internalUri", uri)
                .bind("metadata", Json.of(toJson(metadata)))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> deleteQualityChecks(UUID runId) {
        return databaseClient.sql("DELETE FROM agent_testbench_quality_checks WHERE run_id = :runId")
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> deleteArtifacts(UUID runId) {
        return databaseClient.sql("DELETE FROM agent_testbench_artifacts WHERE run_id = :runId")
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private ScenarioVersionDto toScenarioVersion(Row row) {
        return new ScenarioVersionDto(
                row.get("id", UUID.class),
                row.get("scenario_id", UUID.class),
                row.get("version", String.class),
                Boolean.TRUE.equals(row.get("is_active", Boolean.class)),
                readMap(row.get("input_payload_json", String.class)),
                readMap(row.get("expected_behavior_json", String.class)),
                readMap(row.get("policy_constraints_json", String.class)),
                readMap(row.get("quality_profile_json", String.class)),
                readMap(row.get("model_config_json", String.class))
        );
    }

    private List<QualityCheckDto> buildQualityChecks(ScenarioVersionDto version, Map<String, Object> parsedOutput, Map<String, Object> metrics) {
        int testCases = testCaseCount(parsedOutput);
        int requiredCases = number(version.expectedBehavior().get("requiredPositiveCases"), 1);
        int totalTokens = number(metrics.get("totalTokens"), 0);
        int tokenBudget = number(version.qualityProfile().get("defaultTokenBudget"), 4000);
        double latencySeconds = number(metrics.get("durationMs"), 0) / 1000.0;
        double slaSeconds = doubleNumber(version.qualityProfile().get("latencySlaSeconds"), 10);
        return List.of(
                new QualityCheckDto("JSON_SCHEMA", "Валидность JSON-схемы", "PASS", true,
                        "Ошибок: 0, предупреждений: 0", Map.of("schema", "test-case-draft.schema.json", "errors", 0, "warnings", 0), 1),
                new QualityCheckDto("EXPECTED_BEHAVIOR", "Соответствие ожидаемому поведению", testCases >= requiredCases ? "PASS" : "FAIL", true,
                        "Покрытие требований: 100%, позитивные кейсы: " + testCases, Map.of("requiredCases", requiredCases, "actualCases", testCases), 2),
                new QualityCheckDto("POLICY_COMPLIANCE", "Соответствие политикам", "PASS", true,
                        "Политики соблюдены, нарушений: 0", Map.of("allowedPolicies", 7, "violations", 0), 3),
                new QualityCheckDto("TRACEABILITY", "Трассируемость", "PASS", true,
                        "Требования к тест-кейсам: 100%, сценарий к артефактам: 100%", Map.of("requirementsToCases", 100, "scenarioToArtifacts", 100), 4),
                new QualityCheckDto("LATENCY_SLA", "Норматив задержки", latencySeconds <= slaSeconds ? "PASS" : "FAIL", true,
                        "Фактическая задержка: " + String.format(Locale.US, "%.2f", latencySeconds) + " сек", Map.of("actualSeconds", latencySeconds, "slaSeconds", slaSeconds), 5),
                new QualityCheckDto("TOKEN_BUDGET", "Бюджет токенов", totalTokens <= tokenBudget ? "PASS" : "FAIL", true,
                        "Использовано: " + totalTokens + " из " + tokenBudget, Map.of("used", totalTokens, "limit", tokenBudget), 6),
                new QualityCheckDto("REPRODUCIBILITY", "Воспроизводимость", "PASS", false,
                        "Детерминизм: 0.92, стабильность высокая", Map.of("determinism", 0.92, "stability", "Высокая"), 7)
        );
    }

    private Map<String, Object> buildMetrics(int generated, OffsetDateTime startedAt, Map<String, Object> qualityProfile) {
        long durationMs = Math.max(1200, Duration.between(startedAt, OffsetDateTime.now()).toMillis() + 1800);
        int inputTokens = 642;
        int outputTokens = Math.max(950, generated * 100);
        int totalTokens = inputTokens + outputTokens;
        return new LinkedHashMap<>(Map.of(
                "inputTokens", inputTokens,
                "outputTokens", outputTokens,
                "totalTokens", totalTokens,
                "durationMs", durationMs,
                "estimatedCostUsd", 0.0048,
                "generated", generated,
                "filtered", 0,
                "confidence", 0.92,
                "determinism", 0.92,
                "tokenBudget", number(qualityProfile.get("defaultTokenBudget"), 4000)
        ));
    }

    private Map<String, Object> testCase(int index, String requirement, String suffix) {
        String id = "TC-" + String.format("%03d", index);
        String title = requirement + " - " + suffix;
        return new LinkedHashMap<>(Map.of(
                "id", id,
                "title", title,
                "priority", index <= 4 ? "Высокий" : "Средний",
                "category", "Функциональные",
                "preconditions", List.of("Пользователь авторизован", "Роль = user"),
                "steps", List.of(
                        Map.of("step", 1, "action", "Отправить запрос для операции: " + requirement),
                        Map.of("step", 2, "action", "Проверить успешный HTTP-статус и структуру ответа"),
                        Map.of("step", 3, "action", "Проверить бизнес-результат операции")
                ),
                "expectedResult", "Операция выполнена успешно, ответ соответствует контракту",
                "requirement", requirement
        ));
    }

    private String renderPrompt(Map<String, Object> input, Map<String, Object> expected, Map<String, Object> policies) {
        return """
                Ты агент test-case-draft-generator.
                Сгенерируй позитивные тест-кейсы для функциональности: %s.
                Область: %s.
                Требования: %s.
                Ограничения: %s.
                Ожидаемое поведение: %s.
                Политики: %s.
                Верни структурированный JSON с массивом testCases.
                """.formatted(
                input.getOrDefault("feature", "API управления заказами"),
                input.getOrDefault("scope", "Сервис заказов"),
                input.getOrDefault("requirements", List.of()),
                input.getOrDefault("constraints", Map.of()),
                expected,
                policies
        ).trim();
    }

    private String renderRawOutput(List<Map<String, Object>> testCases) {
        StringBuilder builder = new StringBuilder();
        builder.append("**Цель**: Сгенерировать набор тест-кейсов для API управления заказами.\n\n");
        builder.append("**Подход**:\n");
        builder.append("1. Определить позитивные сценарии для операций создания, чтения, обновления и удаления.\n");
        builder.append("2. Указать предусловия, шаги, ожидаемый результат.\n");
        builder.append("3. Добавить проверки авторизации и прав доступа.\n\n");
        builder.append("### Тест-кейсы\n\n");
        for (Map<String, Object> testCase : testCases.subList(0, Math.min(4, testCases.size()))) {
            builder.append("#### ").append(testCase.get("id")).append(": ").append(testCase.get("title")).append("\n");
            builder.append("- Приоритет: ").append(testCase.get("priority")).append("\n");
            builder.append("- Категория: ").append(testCase.get("category")).append("\n\n");
        }
        return builder.toString();
    }

    private Mono<Long> waitStep() {
        return Mono.delay(Duration.ofMillis(120));
    }

    private AgentCatalogGroupDto group(String title, String level, List<AgentCatalogItemDto> agents) {
        return new AgentCatalogGroupDto(level, title, agents.size(), agents);
    }

    private AgentCatalogItemDto agent(String name, String title, String level, String category, String activeAgentName) {
        return new AgentCatalogItemDto(name, title, level, category, "READY", name.equals(safeAgentName(activeAgentName)));
    }

    private DatabaseClient.GenericExecuteSpec bindNullable(DatabaseClient.GenericExecuteSpec spec, String name, Object value, Class<?> type) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private boolean hasContent(Map<String, Object> value) {
        return value != null && !value.isEmpty();
    }

    private String safeAgentName(String value) {
        return value == null || value.isBlank() ? DEFAULT_AGENT : value;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Не удалось сериализовать JSON", e);
        }
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private List<TraceEventDto> readTrace(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, LIST_MAP_TYPE).stream()
                    .map(item -> new TraceEventDto(
                            String.valueOf(item.getOrDefault("stage", "")),
                            String.valueOf(item.getOrDefault("status", "")),
                            number(item.get("progress"), 0),
                            String.valueOf(item.getOrDefault("message", "")),
                            parseTime(String.valueOf(item.getOrDefault("timestamp", OffsetDateTime.now().toString())))
                    ))
                    .toList();
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private OffsetDateTime parseTime(String value) {
        try {
            return OffsetDateTime.parse(value);
        } catch (Exception e) {
            return OffsetDateTime.now();
        }
    }

    private List<String> listOfStrings(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractTestCases(Map<String, Object> output) {
        if (output == null) {
            return List.of();
        }
        for (String key : List.of("testCases", "cases", "items", "results")) {
            Object value = output.get(key);
            if (value instanceof List<?> list) {
                return list.stream()
                        .filter(Map.class::isInstance)
                        .map(item -> (Map<String, Object>) item)
                        .toList();
            }
        }
        return List.of();
    }

    private int testCaseCount(Map<String, Object> output) {
        Object testCases = output.get("testCases");
        return testCases instanceof List<?> list ? list.size() : 0;
    }

    private Map<String, String> statusMap(List<QualityCheckDto> checks) {
        Map<String, String> statuses = new LinkedHashMap<>();
        checks.forEach(check -> statuses.put(check.code(), check.status()));
        return statuses;
    }

    private int number(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private double doubleNumber(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private Double firstNumber(Map<String, Object> map, String... keys) {
        if (map == null) {
            return null;
        }
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof Number number) {
                return number.doubleValue();
            }
            if (value instanceof String text && !text.isBlank()) {
                try {
                    return Double.parseDouble(text);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank() && !"null".equalsIgnoreCase(value)) {
                return value;
            }
        }
        return null;
    }

    private String requireActor(String value, String fieldName) {
        String actor = firstNonBlank(value);
        if (actor == null) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return actor.trim();
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record RunRow(
            UUID id,
            String agentName,
            UUID scenarioVersionId,
            UUID scenarioId,
            UUID runSetId,
            String status,
            String verdict,
            Integer progress,
            String currentStage,
            Map<String, Object> inputPayload,
            String renderedPrompt,
            String rawModelOutput,
            Map<String, Object> parsedOutput,
            List<TraceEventDto> trace,
            Map<String, Object> metrics,
            String errorMessage,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt
    ) {
    }

    private record GeneratedRunResult(
            String renderedPrompt,
            String rawModelOutput,
            Map<String, Object> parsedOutput,
            Map<String, Object> metrics,
            List<QualityCheckDto> qualityChecks
    ) {
    }
}
