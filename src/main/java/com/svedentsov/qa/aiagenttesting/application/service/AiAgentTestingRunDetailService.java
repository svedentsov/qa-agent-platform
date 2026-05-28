package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ArtifactDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.RunCreateRequest;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ScenarioDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ScenarioPackageDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ScenarioVersionDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TraceEventDto;
import com.svedentsov.qa.aiagenttesting.application.service.AgentTestbenchService;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.AgentIdentityDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ArtifactSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.BaselineSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ComparisonSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.PromptSnapshotDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.QualityCheckDetailDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RecommendationDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunCompareDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunComparisonDeltaDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunComparisonSideDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunDetailDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunIdentityDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunInputDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunMetricsDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunOutputDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunRiskDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunScorecardDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ScenarioCatalogDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ScenarioIdentityDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ScenarioPackageSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ScenarioSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.TraceEventDetailDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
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
public class AiAgentTestingRunDetailService {

    private static final int SCENARIO_RUN_LIMIT = 50;

    private final AgentTestbenchService testbenchService;
    private final AgentRegistryService agentRegistryService;
    private final AiAgentTestingRiskService riskService;

    public Mono<RunDetailDto> getRunDetail(UUID runId) {
        return testbenchService.getRun(runId)
                .flatMap(run -> Mono.zip(
                                optionalVersion(run.scenarioVersionId()),
                                optionalScenario(run)
                        )
                        .map(tuple -> toDetail(run, tuple.getT1(), tuple.getT2())));
    }

    public Mono<RunCompareDto> compareRuns(UUID leftRunId, UUID rightRunId) {
        return Mono.zip(getRunDetail(leftRunId), getRunDetail(rightRunId))
                .map(tuple -> {
                    RunDetailDto left = tuple.getT1();
                    RunDetailDto right = tuple.getT2();
                    List<RunComparisonDeltaDto> deltas = buildDeltas(left, right);
                    return new RunCompareDto(
                            side(left),
                            side(right),
                            deltas,
                            comparisonSummary(deltas, left, right),
                            OffsetDateTime.now()
                    );
                });
    }

    public Mono<ScenarioCatalogDto> getScenarioCatalog(String agentName) {
        return testbenchService.getPackages(blankToNull(agentName))
                .flatMap(pkg -> testbenchService.getScenarios(pkg.id(), blankToNull(agentName))
                        .flatMap(scenario -> scenarioSummary(pkg, scenario))
                        .collectList()
                        .map(scenarios -> packageSummary(pkg, scenarios)))
                .collectList()
                .map(packages -> new ScenarioCatalogDto(packages, OffsetDateTime.now()));
    }

    public Mono<TestbenchRunDto> rerun(UUID sourceRunId, String createdBy) {
        return testbenchService.getRun(sourceRunId)
                .flatMap(sourceRun -> {
                    Map<String, Object> modelConfig = modelConfig(sourceRun, Optional.empty());
                    RunCreateRequest request = new RunCreateRequest(
                            sourceRun.agentName(),
                            sourceRun.scenarioVersionId(),
                            sourceRun.inputPayload(),
                            modelConfig
                    );
                    return testbenchService.createRun(request, createdBy)
                            .doOnNext(newRun -> testbenchService.executeRunAsync(newRun.runId()));
                });
    }

    public Mono<BaselineDto> approveBaseline(UUID runId, String approvedBy) {
        return testbenchService.approveBaseline(runId, approvedBy);
    }

    private RunDetailDto toDetail(
            TestbenchRunDto run,
            Optional<ScenarioVersionDto> version,
            Optional<ScenarioContext> scenarioContext
    ) {
        RunMetricsDto metrics = riskService.metrics(run);
        boolean missingOracle = isEmpty(version.map(ScenarioVersionDto::expectedBehavior).orElse(Map.of()))
                || isEmpty(version.map(ScenarioVersionDto::policyConstraints).orElse(Map.of()));
        RunOutputDto output = output(run);
        RunScorecardDto scorecard = riskService.scorecard(run, metrics, missingOracle, output.empty());
        RunRiskDto risk = riskService.risk(run, metrics, scorecard, missingOracle);
        RecommendationDto recommendation = riskService.recommendation(risk, scorecard);

        return new RunDetailDto(
                new RunIdentityDto(
                        run.runId(),
                        run.runSetId(),
                        run.status(),
                        run.verdict(),
                        run.progress(),
                        run.currentStage(),
                        run.startedAt(),
                        run.completedAt(),
                        metrics.durationMs(),
                        run.errorMessage()
                ),
                scenario(run, version, scenarioContext),
                agent(run.agentName()),
                new RunInputDto(
                        safeMap(run.inputPayload()),
                        version.map(ScenarioVersionDto::expectedBehavior).orElse(Map.of()),
                        version.map(ScenarioVersionDto::policyConstraints).orElse(Map.of()),
                        modelConfig(run, version)
                ),
                new PromptSnapshotDto(run.renderedPrompt(), run.renderedPrompt() != null && !run.renderedPrompt().isBlank()),
                output,
                metrics,
                scorecard,
                risk,
                safeList(run.qualityChecks()).stream().map(this::qualityCheck).toList(),
                safeList(run.trace()).stream().map(this::traceEvent).toList(),
                safeList(run.artifacts()).stream().map(this::artifact).toList(),
                baseline(run.baseline()),
                recommendation,
                OffsetDateTime.now()
        );
    }

    private Mono<Optional<ScenarioVersionDto>> optionalVersion(UUID versionId) {
        if (versionId == null) {
            return Mono.just(Optional.empty());
        }
        return testbenchService.getVersion(versionId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());
    }

    private Mono<Optional<ScenarioContext>> optionalScenario(TestbenchRunDto run) {
        if (run.scenarioId() == null) {
            return Mono.just(Optional.empty());
        }
        return testbenchService.getPackages(run.agentName())
                .flatMap(pkg -> testbenchService.getScenarios(pkg.id(), run.agentName())
                        .filter(scenario -> run.scenarioId().equals(scenario.id()))
                        .next()
                        .map(scenario -> new ScenarioContext(pkg, scenario)))
                .next()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());
    }

    private ScenarioIdentityDto scenario(
            TestbenchRunDto run,
            Optional<ScenarioVersionDto> version,
            Optional<ScenarioContext> context
    ) {
        ScenarioDto scenario = context.map(ScenarioContext::scenario).orElse(null);
        ScenarioPackageDto pkg = context.map(ScenarioContext::scenarioPackage).orElse(null);
        return new ScenarioIdentityDto(
                run.scenarioId(),
                run.scenarioVersionId(),
                version.map(ScenarioVersionDto::version).orElse(null),
                scenario == null ? null : scenario.code(),
                scenario == null ? "Сценарий " + shortId(run.scenarioId()) : scenario.title(),
                pkg == null ? null : pkg.title()
        );
    }

    private AgentIdentityDto agent(String agentName) {
        Optional<AgentDefinition> definition = agentRegistryService.getAllAgents().stream()
                .filter(agent -> agent.name().equals(agentName))
                .findFirst();
        AgentCategory category = definition.map(AgentDefinition::category).orElse(null);
        return new AgentIdentityDto(
                agentName,
                titleFromName(agentName),
                definition.map(AgentDefinition::description).orElse(""),
                definition.map(agent -> agent.level().name()).orElse(""),
                category == null ? null : category.name(),
                category == null ? "Без категории" : category.getDisplayName()
        );
    }

    private RunOutputDto output(TestbenchRunDto run) {
        Map<String, Object> parsedOutput = safeMap(run.parsedOutput());
        int itemCount = parsedItemCount(parsedOutput);
        boolean empty = (run.rawModelOutput() == null || run.rawModelOutput().isBlank()) && parsedOutput.isEmpty();
        return new RunOutputDto(run.rawModelOutput(), parsedOutput, itemCount, empty);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> modelConfig(TestbenchRunDto run, Optional<ScenarioVersionDto> version) {
        if (version.isPresent() && !isEmpty(version.get().modelConfig())) {
            return version.get().modelConfig();
        }
        Object modelConfig = safeMap(run.metrics()).get("modelConfig");
        if (modelConfig instanceof Map<?, ?> map) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            map.forEach((key, value) -> normalized.put(String.valueOf(key), value));
            return normalized;
        }
        return Map.of();
    }

    private int parsedItemCount(Map<String, Object> parsedOutput) {
        if (parsedOutput.get("testCases") instanceof List<?> list) {
            return list.size();
        }
        if (parsedOutput.get("items") instanceof List<?> list) {
            return list.size();
        }
        if (parsedOutput.get("draftItems") instanceof List<?> list) {
            return list.size();
        }
        return parsedOutput.isEmpty() ? 0 : parsedOutput.size();
    }

    private QualityCheckDetailDto qualityCheck(QualityCheckDto check) {
        return new QualityCheckDetailDto(
                check.code(),
                check.title(),
                check.status(),
                check.blocking(),
                check.summary(),
                safeMap(check.details()),
                check.sortOrder()
        );
    }

    private TraceEventDetailDto traceEvent(TraceEventDto event) {
        return new TraceEventDetailDto(
                event.stage(),
                event.status(),
                event.progress(),
                event.message(),
                event.timestamp()
        );
    }

    private ArtifactSummaryDto artifact(ArtifactDto artifact) {
        return new ArtifactSummaryDto(
                artifact.id(),
                artifact.artifactType(),
                artifact.title(),
                artifact.internalUri(),
                safeMap(artifact.metadata()),
                artifact.createdAt()
        );
    }

    private BaselineSummaryDto baseline(BaselineDto baseline) {
        if (baseline == null) {
            return null;
        }
        return new BaselineSummaryDto(
                baseline.id(),
                baseline.runId(),
                baseline.baselineVersion(),
                baseline.status(),
                baseline.approvedBy(),
                baseline.approvedAt()
        );
    }

    private Mono<ScenarioSummaryDto> scenarioSummary(ScenarioPackageDto pkg, ScenarioDto scenario) {
        Mono<Optional<ScenarioVersionDto>> activeVersion = testbenchService.getVersions(scenario.id())
                .filter(ScenarioVersionDto::active)
                .next()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());
        Mono<List<TestbenchRunDto>> runs = testbenchService.getRuns(scenario.agentName(), scenario.id(), SCENARIO_RUN_LIMIT)
                .collectList()
                .onErrorReturn(List.of());
        Mono<Optional<BaselineDto>> baseline = testbenchService.getCurrentBaseline(scenario.agentName(), scenario.id())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());

        return Mono.zip(activeVersion, runs, baseline)
                .map(tuple -> {
                    Optional<ScenarioVersionDto> version = tuple.getT1();
                    List<TestbenchRunDto> runList = tuple.getT2();
                    Optional<BaselineDto> baselineValue = tuple.getT3();
                    TestbenchRunDto latest = runList.stream()
                            .max(Comparator.comparing(TestbenchRunDto::startedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                            .orElse(null);
                    long completed = runList.stream().filter(this::isCompleted).count();
                    long passed = runList.stream().filter(this::isPassed).count();
                    Double successRate = completed == 0 ? null : roundOne(passed * 100.0 / completed);
                    String riskLevel = latest == null
                            ? null
                            : riskService.risk(latest, riskService.metrics(latest),
                                    riskService.scorecard(latest, riskService.metrics(latest), missingOracle(version), output(latest).empty()),
                                    missingOracle(version)).level();

                    return new ScenarioSummaryDto(
                            scenario.id(),
                            scenario.code(),
                            scenario.title(),
                            scenario.agentName(),
                            version.map(ScenarioVersionDto::id).orElse(null),
                            version.map(ScenarioVersionDto::version).orElse(null),
                            latest == null ? null : latest.runId(),
                            latest == null ? null : latest.verdict(),
                            riskLevel,
                            baselineValue.map(BaselineDto::runId).orElse(null),
                            runList.size(),
                            successRate,
                            version.map(v -> !isEmpty(v.expectedBehavior()) && !isEmpty(v.policyConstraints())).orElse(false)
                    );
                });
    }

    private ScenarioPackageSummaryDto packageSummary(ScenarioPackageDto pkg, List<ScenarioSummaryDto> scenarios) {
        return new ScenarioPackageSummaryDto(
                pkg.id(),
                pkg.code(),
                pkg.title(),
                pkg.version(),
                pkg.description(),
                pkg.status(),
                scenarios
        );
    }

    private boolean missingOracle(Optional<ScenarioVersionDto> version) {
        return version.isEmpty() || isEmpty(version.get().expectedBehavior()) || isEmpty(version.get().policyConstraints());
    }

    private boolean isCompleted(TestbenchRunDto run) {
        return "COMPLETED".equals(normalize(run.status()));
    }

    private boolean isPassed(TestbenchRunDto run) {
        String verdict = normalize(run.verdict());
        return "PASS".equals(verdict) || "PASSED".equals(verdict) || "SUCCESS".equals(verdict);
    }

    private RunComparisonSideDto side(RunDetailDto detail) {
        return new RunComparisonSideDto(
                detail.run().id(),
                detail.scenario() == null ? detail.agent().title() : detail.scenario().title(),
                detail.agent().name(),
                detail.run().status(),
                detail.run().verdict(),
                detail.scorecard().totalScore(),
                detail.risk().level(),
                detail.metrics().durationMs(),
                detail.metrics().totalTokens(),
                detail.metrics().estimatedCostUsd()
        );
    }

    private List<RunComparisonDeltaDto> buildDeltas(RunDetailDto left, RunDetailDto right) {
        List<RunComparisonDeltaDto> deltas = new ArrayList<>();
        deltas.add(numericDelta("score", "Общая оценка", left.scorecard().totalScore(), right.scorecard().totalScore(), true, "Более высокая оценка означает более качественный прогон"));
        deltas.add(textDelta("verdict", "Вердикт", left.run().verdict(), right.run().verdict(), "Изменение итогового вердикта"));
        deltas.add(textDelta("risk", "Уровень риска", left.risk().level(), right.risk().level(), "Изменение уровня риска"));
        deltas.add(numericDelta("performance", "Задержка", toDouble(left.metrics().durationMs()), toDouble(right.metrics().durationMs()), false, "Меньшая задержка лучше"));
        deltas.add(numericDelta("cost", "Всего токенов", toDouble(left.metrics().totalTokens()), toDouble(right.metrics().totalTokens()), false, "Меньший расход токенов лучше"));
        deltas.add(numericDelta("cost", "Стоимость", left.metrics().estimatedCostUsd(), right.metrics().estimatedCostUsd(), false, "Меньшая расчетная стоимость лучше"));
        deltas.add(numericDelta("quality", "Проваленные проверки", toDouble(left.metrics().checksFailed()), toDouble(right.metrics().checksFailed()), false, "Меньше проваленных проверок лучше"));
        deltas.add(numericDelta("quality", "Блокирующие проверки", toDouble(left.metrics().blockingFailures()), toDouble(right.metrics().blockingFailures()), false, "Меньше блокирующих проверок лучше"));
        deltas.add(numericDelta("trace", "События трассировки", toDouble(left.metrics().traceEvents()), toDouble(right.metrics().traceEvents()), true, "Больше событий трассировки улучшает аудит"));
        qualityCheckDiffs(left, right).forEach(deltas::add);
        return deltas;
    }

    private List<RunComparisonDeltaDto> qualityCheckDiffs(RunDetailDto left, RunDetailDto right) {
        Map<String, String> leftFailed = failedCheckMap(left);
        Map<String, String> rightFailed = failedCheckMap(right);
        List<String> codes = new ArrayList<>();
        leftFailed.keySet().stream().filter(code -> !rightFailed.containsKey(code)).forEach(codes::add);
        rightFailed.keySet().stream().filter(code -> !leftFailed.containsKey(code)).forEach(codes::add);
        return codes.stream()
                .distinct()
                .sorted()
                .limit(8)
                .map(code -> {
                    boolean fixed = leftFailed.containsKey(code) && !rightFailed.containsKey(code);
                    boolean newFailure = !leftFailed.containsKey(code) && rightFailed.containsKey(code);
                    return new RunComparisonDeltaDto(
                            "assertions",
                            "Проверка: " + code,
                            leftFailed.getOrDefault(code, "PASS"),
                            rightFailed.getOrDefault(code, "PASS"),
                            fixed ? "improved" : newFailure ? "degraded" : "changed",
                            fixed ? "positive" : newFailure ? "negative" : "attention",
                            fixed ? "Проверка исправлена относительно baseline" : "Появилась новая проблема относительно baseline"
                    );
                })
                .toList();
    }

    private Map<String, String> failedCheckMap(RunDetailDto detail) {
        return detail.qualityChecks().stream()
                .filter(check -> !"PASS".equals(normalize(check.status())))
                .collect(Collectors.toMap(
                        QualityCheckDetailDto::code,
                        check -> firstNonBlank(check.summary(), check.title(), check.status()),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private RunComparisonDeltaDto numericDelta(
            String group,
            String label,
            Double left,
            Double right,
            boolean higherIsBetter,
            String explanation
    ) {
        String direction = "unchanged";
        String severity = "neutral";
        if (left != null && right != null && Double.compare(left, right) != 0) {
            boolean improved = higherIsBetter ? right > left : right < left;
            direction = improved ? "improved" : "degraded";
            severity = improved ? "positive" : "negative";
        }
        return new RunComparisonDeltaDto(
                group,
                label,
                formatNumber(left),
                formatNumber(right),
                direction,
                severity,
                explanation
        );
    }

    private RunComparisonDeltaDto textDelta(String group, String label, String left, String right, String explanation) {
        boolean changed = !Objects.equals(normalize(left), normalize(right));
        return new RunComparisonDeltaDto(
                group,
                label,
                firstNonBlank(left, "-"),
                firstNonBlank(right, "-"),
                changed ? "changed" : "unchanged",
                changed ? "attention" : "neutral",
                explanation
        );
    }

    private ComparisonSummaryDto comparisonSummary(List<RunComparisonDeltaDto> deltas, RunDetailDto left, RunDetailDto right) {
        int improved = (int) deltas.stream().filter(delta -> "improved".equals(delta.direction())).count();
        int degraded = (int) deltas.stream().filter(delta -> "degraded".equals(delta.direction())).count();
        int unchanged = (int) deltas.stream().filter(delta -> "unchanged".equals(delta.direction())).count();
        String verdict = degraded > improved ? "REGRESSION" : improved > degraded ? "IMPROVEMENT" : "STABLE";
        String title = switch (verdict) {
            case "REGRESSION" -> "Есть ухудшения";
            case "IMPROVEMENT" -> "Есть улучшения";
            default -> "Существенных изменений нет";
        };
        String message = "Сравнение прогонов " + shortId(left.run().id()) + " и " + shortId(right.run().id())
                + ": улучшений " + improved + ", ухудшений " + degraded + ".";
        return new ComparisonSummaryDto(verdict, title, message, improved, degraded, unchanged);
    }

    private Double toDouble(Number number) {
        return number == null ? null : number.doubleValue();
    }

    private String formatNumber(Double value) {
        return value == null ? "-" : String.valueOf(roundTwo(value));
    }

    private String titleFromName(String agentName) {
        if (agentName == null || agentName.isBlank()) {
            return "Агент";
        }
        return java.util.Arrays.stream(agentName.split("[-_\\s]+"))
                .filter(part -> !part.isBlank())
                .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                .collect(Collectors.joining(" "));
    }

    private String shortId(UUID id) {
        if (id == null) {
            return "";
        }
        String text = id.toString();
        return text.substring(0, Math.min(8, text.length()));
    }

    private boolean isEmpty(Map<String, Object> map) {
        return map == null || map.isEmpty();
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

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private double roundOne(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double roundTwo(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record ScenarioContext(
            ScenarioPackageDto scenarioPackage,
            ScenarioDto scenario
    ) {
    }
}
