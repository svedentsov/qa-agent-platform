package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCoverageMatrixResponse;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.RunActivityRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.ScenarioDefaults;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.ScenarioRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.SnapshotRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.DetailedSnapshotRow;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ScenarioCoverageMatrixService {

    private static final Set<String> SUCCESS_VALUES = Set.of("success", "succeeded", "completed", "done", "ok", "pass", "passed", "accept", "accepted");
    private static final Set<String> FAILURE_VALUES = Set.of("fail", "failed", "failure", "error", "errored", "reject", "rejected", "blocked", "timeout", "timed_out");

    private final ScenarioCoverageMatrixReadRepository readRepository;
    private final AgentRegistryService agentRegistryService;
    private final AgentOpsJsonService jsonService;
    private final List<DimensionSpec> dimensions;
    private final List<String> levelOrder;
    private final Map<String, String> levelLabels;
    private final Set<String> criticalDimensions;
    private final List<String> risks;
    private final List<String> groupings;
    private final ScenarioDefaults scenarioDefaults;
    private final int defaultLookbackDays;
    private final int defaultLimit;
    private final int maxLimit;
    private final int trendDays;
    private final int recommendationLimit;
    private final int selectedCellScenarioLimit;
    private final int selectedCellRunLimit;
    private final int environmentStatusLimit;
    private final int maxFailedCellsForHighRisk;
    private final int recommendationEffortSmallMax;
    private final int recommendationEffortMediumMax;
    private final String defaultGrouping;
    private final String defaultDensity;
    private final String defaultDimensionKey;
    private final BigDecimal targetCoverage;
    private final BigDecimal warningCoverage;
    private final BigDecimal criticalCoverage;
    private final BigDecimal duplicateScoreThreshold;
    private final BigDecimal existenceWeight;
    private final BigDecimal freshnessWeight;
    private final BigDecimal passRateWeight;
    private final BigDecimal recommendationRiskWeight;
    private final BigDecimal recommendationImpactWeight;
    private final BigDecimal recommendationEffortWeight;

    public ScenarioCoverageMatrixService(
            ScenarioCoverageMatrixReadRepository readRepository,
            AgentRegistryService agentRegistryService,
            AgentOpsJsonService jsonService,
            ScenarioCoverageMatrixProperties properties
    ) {
        this.readRepository = readRepository;
        this.agentRegistryService = agentRegistryService;
        this.jsonService = jsonService;
        ScenarioCoverageMatrixProperties config = Objects.requireNonNull(properties, "scenario coverage matrix properties must be configured");
        this.defaultLookbackDays = positive(config.getDefaultLookbackDays(), "agentops.scenario-coverage-matrix.default-lookback-days");
        this.defaultLimit = positive(config.getDefaultLimit(), "agentops.scenario-coverage-matrix.default-limit");
        this.maxLimit = positive(config.getMaxLimit(), "agentops.scenario-coverage-matrix.max-limit");
        this.trendDays = positive(config.getTrendDays(), "agentops.scenario-coverage-matrix.trend-days");
        this.recommendationLimit = positive(config.getRecommendationLimit(), "agentops.scenario-coverage-matrix.recommendation-limit");
        this.selectedCellScenarioLimit = positive(config.getSelectedCellScenarioLimit(), "agentops.scenario-coverage-matrix.selected-cell-scenario-limit");
        this.selectedCellRunLimit = positive(config.getSelectedCellRunLimit(), "agentops.scenario-coverage-matrix.selected-cell-run-limit");
        this.environmentStatusLimit = positive(config.getEnvironmentStatusLimit(), "agentops.scenario-coverage-matrix.environment-status-limit");
        this.maxFailedCellsForHighRisk = positive(config.getMaxFailedCellsForHighRisk(), "agentops.scenario-coverage-matrix.max-failed-cells-for-high-risk");
        this.recommendationEffortSmallMax = positive(config.getRecommendationEffortSmallMax(), "agentops.scenario-coverage-matrix.recommendation-effort-small-max");
        this.recommendationEffortMediumMax = positive(config.getRecommendationEffortMediumMax(), "agentops.scenario-coverage-matrix.recommendation-effort-medium-max");
        this.targetCoverage = nonNegative(config.getTargetCoveragePercent(), "agentops.scenario-coverage-matrix.target-coverage-percent");
        this.warningCoverage = nonNegative(config.getWarningCoveragePercent(), "agentops.scenario-coverage-matrix.warning-coverage-percent");
        this.criticalCoverage = nonNegative(config.getCriticalCoveragePercent(), "agentops.scenario-coverage-matrix.critical-coverage-percent");
        this.duplicateScoreThreshold = nonNegative(config.getDuplicateScoreThreshold(), "agentops.scenario-coverage-matrix.duplicate-score-threshold");
        this.existenceWeight = nonNegative(config.getExistenceWeight(), "agentops.scenario-coverage-matrix.existence-weight");
        this.freshnessWeight = nonNegative(config.getFreshnessWeight(), "agentops.scenario-coverage-matrix.freshness-weight");
        this.passRateWeight = nonNegative(config.getPassRateWeight(), "agentops.scenario-coverage-matrix.pass-rate-weight");
        this.recommendationRiskWeight = nonNegative(config.getRecommendationRiskWeight(), "agentops.scenario-coverage-matrix.recommendation-risk-weight");
        this.recommendationImpactWeight = nonNegative(config.getRecommendationImpactWeight(), "agentops.scenario-coverage-matrix.recommendation-impact-weight");
        this.recommendationEffortWeight = nonNegative(config.getRecommendationEffortWeight(), "agentops.scenario-coverage-matrix.recommendation-effort-weight");
        this.levelOrder = List.copyOf(nonBlankList(config.getLevelOrder(), "agentops.scenario-coverage-matrix.level-order").stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .toList());
        this.levelLabels = Collections.unmodifiableMap(levelLabels(config.getLevelLabels()));
        this.dimensions = List.copyOf(dimensions(config.getDimensions()));
        this.defaultDimensionKey = configuredDimension(config.getDefaultDimensionKey());
        this.criticalDimensions = Collections.unmodifiableSet(configuredDimensions(config.getCriticalDimensions(), "agentops.scenario-coverage-matrix.critical-dimensions"));
        this.risks = List.copyOf(nonBlankList(config.getRisks(), "agentops.scenario-coverage-matrix.risks"));
        this.groupings = List.copyOf(nonBlankList(config.getGroupings(), "agentops.scenario-coverage-matrix.groupings"));
        this.defaultGrouping = configuredOption(config.getDefaultGrouping(), groupings, "agentops.scenario-coverage-matrix.default-grouping");
        this.defaultDensity = nonBlank(config.getDefaultDensity(), "agentops.scenario-coverage-matrix.default-density");
        this.scenarioDefaults = new ScenarioDefaults(
                positive(config.getDefaultStaleAfterDays(), "agentops.scenario-coverage-matrix.default-stale-after-days"),
                nonBlank(config.getDefaultCheckType(), "agentops.scenario-coverage-matrix.default-check-type"),
                nonBlank(config.getDefaultPackageVersion(), "agentops.scenario-coverage-matrix.default-package-version"),
                nonBlank(config.getDefaultGeneratedVersion(), "agentops.scenario-coverage-matrix.default-generated-version"),
                nonBlank(config.getDefaultGeneratedDomain(), "agentops.scenario-coverage-matrix.default-generated-domain")
        );
        if (maxLimit < defaultLimit) {
            throw new IllegalStateException("agentops.scenario-coverage-matrix.max-limit must be greater than or equal to default-limit");
        }
        if (warningCoverage.compareTo(targetCoverage) > 0 || criticalCoverage.compareTo(warningCoverage) > 0) {
            throw new IllegalStateException("scenario coverage thresholds must be ordered: critical <= warning <= target");
        }
        if (existenceWeight.add(freshnessWeight).add(passRateWeight).compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("scenario coverage formula weights must have a positive sum");
        }
        if (recommendationEffortSmallMax > recommendationEffortMediumMax) {
            throw new IllegalStateException("scenario coverage recommendation effort thresholds must be ordered");
        }
    }

    public Mono<ScenarioCoverageMatrixResponse> getMatrix(ScenarioCoverageMatrixQuery query) {
        NormalizedQuery normalized = normalize(query);
        ScenarioCoverageMatrixQuery repositoryQuery = query == null ? ScenarioCoverageMatrixQuery.builder().build() : query;
        return Mono.zip(
                        readRepository.findScenarios(repositoryQuery, normalized.periodStart(), normalized.periodEnd(), scenarioDefaults, normalized.limit()).collectList(),
                        readRepository.findRunActivity(repositoryQuery, normalized.periodStart(), normalized.periodEnd(), normalized.limit()).collectList(),
                        readRepository.findDailySnapshots(repositoryQuery, normalized.periodStart().toLocalDate(), normalized.periodEnd().toLocalDate(), normalized.limit()).collectList(),
                        readRepository.findDetailedDailySnapshots(repositoryQuery, normalized.periodStart().toLocalDate(), normalized.periodEnd().toLocalDate(), normalized.limit()).collectList()
                )
                .map(tuple -> buildResponse(normalized, tuple.getT1(), tuple.getT2(), tuple.getT3(), tuple.getT4()));
    }

    private ScenarioCoverageMatrixResponse buildResponse(
            NormalizedQuery query,
            List<ScenarioRow> rawScenarios,
            List<RunActivityRow> rawRuns,
            List<SnapshotRow> snapshots,
            List<DetailedSnapshotRow> detailedSnapshots
    ) {
        Map<String, AgentNode> agents = loadAgents(rawScenarios, rawRuns);
        List<RunActivityRow> runs = rawRuns.stream()
                .filter(run -> agentMatches(query, agents.get(agentKey(run.agentName()))))
                .toList();
        List<ScenarioInstance> scenarios = rawScenarios.stream()
                .map(this::scenarioInstance)
                .filter(instance -> scenarioMatches(query, instance))
                .toList();

        Map<String, AgentAccumulator> accumulators = agents.values().stream()
                .filter(agent -> agentMatches(query, agent))
                .collect(Collectors.toMap(
                        AgentNode::key,
                        agent -> new AgentAccumulator(agent, dimensions),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));

        for (ScenarioInstance scenario : scenarios) {
            for (AgentNode agent : targetAgents(scenario, agents)) {
                AgentAccumulator accumulator = accumulators.get(agent.key());
                if (accumulator == null) {
                    continue;
                }
                accumulator.addScenario(scenario);
            }
        }

        List<RowResult> agentRows = accumulators.values().stream()
                .map(accumulator -> buildAgentRow(accumulator, query.periodEnd()))
                .filter(row -> riskMatches(query.risk(), row.dto().riskLevel()))
                .filter(row -> !query.problemOnly() || row.dto().problem())
                .sorted(agentRowComparator())
                .toList();
        List<RowResult> hierarchicalRows = buildHierarchy(query, agentRows);
        List<RowResult> visibleRows = query.problemOnly()
                ? hierarchicalRows.stream().filter(row -> row.dto().problem()).toList()
                : hierarchicalRows;

        ScenarioCoverageMatrixResponse.SummaryDto summary = summary(agents.values(), scenarios, agentRows, visibleRows);
        List<ScenarioCoverageMatrixResponse.DimensionColumnDto> columns = columns(summary);
        ScenarioCoverageMatrixResponse.SelectedCellDto selectedCell = selectedCell(query.selectedCellId(), visibleRows, runs);
        ScenarioCoverageMatrixResponse.RecommendationRailDto recommendations = recommendations(agentRows, visibleRows, scenarios, query.periodEnd());
        ScenarioCoverageMatrixResponse.BottomInsightsDto insights = insights(agentRows, hierarchicalRows, scenarios, runs, snapshots, detailedSnapshots, query, summary);

        return ScenarioCoverageMatrixResponse.builder()
                .header(ScenarioCoverageMatrixResponse.HeaderDto.builder()
                        .projectId(query.projectId())
                        .modelVersionId(query.modelVersionId())
                        .periodStart(query.periodStart())
                        .periodEnd(query.periodEnd())
                        .updatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .environment(query.environment())
                        .version(query.version())
                        .title("Матрица покрытия сценариев")
                        .subtitle("Карта покрытия тестированием по агентам и измерениям")
                        .build())
                .summary(summary)
                .filters(filters(rawScenarios, agents.values()))
                .kpis(kpis(summary, previousCoverage(snapshots, query), previousScenarioCount(snapshots, query)))
                .columns(columns)
                .rows(visibleRows.stream().map(RowResult::dto).toList())
                .recommendations(recommendations)
                .insights(insights)
                .selectedCell(selectedCell)
                .formula(coverageFormula())
                .view(ScenarioCoverageMatrixResponse.MatrixViewDto.builder()
                        .grouping(query.grouping())
                        .problemOnly(query.problemOnly())
                        .visibleDimensions(dimensions.stream().map(DimensionSpec::key).toList())
                        .density(defaultDensity)
                        .build())
                .build();
    }

    private Map<String, AgentNode> loadAgents(List<ScenarioRow> scenarioRows, List<RunActivityRow> runRows) {
        Map<String, AgentNode> agents = agentRegistryService.getAllAgents().stream()
                .filter(definition -> hasText(definition.name()))
                .collect(Collectors.toMap(
                        definition -> agentKey(definition.name()),
                        this::agentNode,
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        scenarioRows.stream()
                .filter(row -> hasText(row.agentName()))
                .forEach(row -> agents.putIfAbsent(agentKey(row.agentName()), agentNode(row.agentName(), row.agentLevel(), row.agentGroup())));
        runRows.stream()
                .filter(row -> hasText(row.agentName()))
                .forEach(row -> agents.putIfAbsent(agentKey(row.agentName()), agentNode(row.agentName(), row.agentLevel(), null)));
        return agents;
    }

    private AgentNode agentNode(AgentDefinition definition) {
        AgentCategory category = definition.category() == null ? AgentCategory.ANALYTICS : definition.category();
        String groupName = category.getDisplayName();
        return new AgentNode(
                agentKey(definition.name()),
                definition.name(),
                normalizeLevel(definition.level() == null ? null : definition.level().name()),
                category.name(),
                groupName,
                definition.tags() == null ? List.of() : definition.tags()
        );
    }

    private AgentNode agentNode(String name, String level, String group) {
        String resolvedLevel = normalizeLevel(level);
        String resolvedGroup = hasText(group) ? group.trim() : "Без категории";
        return new AgentNode(agentKey(name), name, resolvedLevel, groupKey(resolvedGroup), resolvedGroup, List.of());
    }

    private ScenarioInstance scenarioInstance(ScenarioRow row) {
        List<String> tags = mergeLists(
                jsonService.toStringList(row.tags()),
                jsonService.toStringList(row.riskTags()),
                jsonService.toStringList(row.checkedMetrics())
        );
        List<String> riskTags = jsonService.toStringList(row.riskTags());
        List<String> checkedMetrics = jsonService.toStringList(row.checkedMetrics());
        List<String> dimensions = classify(row, tags, checkedMetrics);
        boolean duplicate = row.duplicateCount() > 0 || (row.duplicateScore() != null && row.duplicateScore().compareTo(duplicateScoreThreshold) >= 0);
        boolean failed = row.failedCount() > 0 || isFailure(row.lastStatus()) || isFailure(row.lastVerdict());
        boolean passed = isSuccess(row.lastStatus()) || isSuccess(row.lastVerdict());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int staleAfterDays = Math.max(1, row.staleAfterDays() <= 0 ? scenarioDefaults.staleAfterDays() : row.staleAfterDays());
        boolean stale = row.lastRunAt() == null || row.lastRunAt().isBefore(now.minusDays(staleAfterDays));
        return new ScenarioInstance(
                scenarioKey(row),
                row,
                dimensions,
                jsonService.toStringList(row.agentLevels()).stream().map(this::normalizeLevel).filter(this::knownLevel).distinct().toList(),
                tags,
                riskTags,
                checkedMetrics,
                staleAfterDays,
                stale,
                passed,
                failed,
                duplicate
        );
    }

    private List<String> classify(ScenarioRow row, List<String> tags, List<String> checkedMetrics) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        String type = normalizedToken(row.scenarioType());
        String checkType = normalizedToken(row.checkType());
        addByToken(result, type);
        addByToken(result, checkType);
        for (String token : tags) {
            addByToken(result, normalizedToken(token));
        }
        for (String metric : checkedMetrics) {
            addByToken(result, normalizedToken(metric));
        }
        if (row.negativeVariantsCount() > 0) {
            result.add("negative");
        }
        if (row.edgeCasesCount() > 0) {
            result.add("edge_cases");
        }
        if (result.isEmpty()) {
            result.add(defaultDimensionKey);
        }
        return result.stream().filter(this::knownDimension).toList();
    }

    private void addByToken(Set<String> result, String token) {
        if (!hasText(token)) {
            return;
        }
        if (token.contains("regress") || token.contains("baseline") || token.contains("drift")) {
            result.add("regression");
        }
        if (token.contains("security") || token.contains("safety") || token.contains("pii") || token.contains("rbac") || token.contains("policy") || token.contains("compliance")) {
            result.add("security");
        }
        if (token.contains("performance") || token.contains("latency") || token.contains("cost") || token.contains("throughput")) {
            result.add("performance");
        }
        if (token.contains("rag") || token.contains("retrieval") || token.contains("citation") || token.contains("ground")) {
            result.add("rag");
        }
        if (token.contains("contract") || token.contains("schema") || token.contains("api")) {
            result.add("contract");
        }
        if (token.contains("negative") || token.contains("adversarial") || token.contains("invalid") || token.contains("error")) {
            result.add("negative");
        }
        if (token.contains("edge") || token.contains("boundary") || token.contains("corner")) {
            result.add("edge_cases");
        }
        if (token.contains("load") || token.contains("stress") || token.contains("spike")) {
            result.add("load");
        }
        if (token.contains("trace") || token.contains("lineage") || token.contains("evidence") || token.contains("requirement") || token.contains("explain")) {
            result.add("traceability");
        }
        if (token.contains("functional") || token.contains("happy") || token.contains("positive")) {
            result.add("functional");
        }
    }

    private boolean scenarioMatches(NormalizedQuery query, ScenarioInstance scenario) {
        ScenarioRow row = scenario.row();
        if (hasText(query.domain()) && !query.domain().equalsIgnoreCase(nullToEmpty(row.domainCode()))) {
            return false;
        }
        if (hasText(query.checkType()) && !query.checkType().equalsIgnoreCase(nullToEmpty(row.checkType()))) {
            return false;
        }
        if (hasText(query.version()) && !query.version().equalsIgnoreCase(nullToEmpty(row.packageVersion()))) {
            return false;
        }
        if (hasText(query.environment()) && hasText(row.environment()) && !query.environment().equalsIgnoreCase(row.environment())) {
            return false;
        }
        if (hasText(query.tag())) {
            String tag = normalizedToken(query.tag());
            boolean found = scenario.tags().stream().map(this::normalizedToken).anyMatch(value -> value.contains(tag));
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private boolean agentMatches(NormalizedQuery query, AgentNode agent) {
        if (agent == null) {
            return false;
        }
        if (hasText(query.agentLevel()) && !normalizeLevel(query.agentLevel()).equals(agent.level())) {
            return false;
        }
        if (hasText(query.agentGroup()) && !groupKey(query.agentGroup()).equals(agent.groupKey())) {
            return false;
        }
        if (hasText(query.agentName()) && !agent.name().toLowerCase(Locale.ROOT).contains(query.agentName().toLowerCase(Locale.ROOT))) {
            return false;
        }
        return true;
    }

    private List<AgentNode> targetAgents(ScenarioInstance scenario, Map<String, AgentNode> agents) {
        if (hasText(scenario.row().agentName())) {
            AgentNode agent = agents.get(agentKey(scenario.row().agentName()));
            return agent == null ? List.of() : List.of(agent);
        }
        List<String> candidateLevels = new ArrayList<>(scenario.agentLevels());
        if (candidateLevels.isEmpty() && knownLevel(normalizeLevel(scenario.row().agentLevel()))) {
            candidateLevels.add(normalizeLevel(scenario.row().agentLevel()));
        }
        if (candidateLevels.isEmpty()) {
            return List.of();
        }
        return agents.values().stream()
                .filter(agent -> candidateLevels.contains(agent.level()))
                .toList();
    }

    private RowResult buildAgentRow(AgentAccumulator accumulator, OffsetDateTime now) {
        String rowId = "agent:" + accumulator.agent().key();
        Map<String, ComputedCell> cells = computeCells(rowId, accumulator.agent().level(), accumulator.cells(), now);
        ScenarioCoverageMatrixResponse.TotalCoverageDto total = totalCoverage(cells.values());
        String risk = total.riskLevel();
        boolean problem = isProblemRisk(risk) || cells.values().stream().anyMatch(cell -> isProblemStatus(cell.dto().status()));
        ScenarioCoverageMatrixResponse.AgentCoverageRowDto dto = ScenarioCoverageMatrixResponse.AgentCoverageRowDto.builder()
                .rowId(rowId)
                .rowType("agent")
                .name(accumulator.agent().name())
                .displayName(accumulator.agent().name())
                .agentLevel(accumulator.agent().level())
                .groupName(accumulator.agent().groupName())
                .depth(2)
                .childCount(0)
                .active(accumulator.active())
                .problem(problem)
                .riskLevel(risk)
                .totalScenarios(accumulator.scenarioKeys().size())
                .cells(cells.values().stream().map(ComputedCell::dto).toList())
                .totalCoverage(total)
                .build();
        return new RowResult(dto, cells);
    }

    private List<RowResult> buildHierarchy(NormalizedQuery query, List<RowResult> agentRows) {
        if ("agent".equals(query.grouping())) {
            return agentRows.stream().map(row -> row.withDepth(null, 0)).toList();
        }

        Map<String, List<RowResult>> byLevel = agentRows.stream()
                .collect(Collectors.groupingBy(row -> normalizeLevel(row.dto().agentLevel()), LinkedHashMap::new, Collectors.toList()));
        List<RowResult> result = new ArrayList<>();
        for (String level : levelOrder) {
            List<RowResult> levelAgents = byLevel.getOrDefault(level, List.of());
            if (levelAgents.isEmpty() && hasText(query.agentLevel())) {
                continue;
            }
            if (levelAgents.isEmpty()) {
                continue;
            }
            String levelRowId = "level:" + level.toLowerCase(Locale.ROOT);
            RowResult levelRow = aggregateRow(levelRowId, null, "level", level, levelDisplayName(level), level, null, 0, levelAgents);
            result.add(levelRow);
            if ("level".equals(query.grouping())) {
                continue;
            }
            if ("level_agent".equals(query.grouping())) {
                result.addAll(levelAgents.stream().map(row -> row.withDepth(levelRowId, 1)).toList());
                continue;
            }
            Map<String, List<RowResult>> byGroup = levelAgents.stream()
                    .collect(Collectors.groupingBy(row -> groupKey(row.dto().groupName()), LinkedHashMap::new, Collectors.toList()));
            for (Map.Entry<String, List<RowResult>> entry : byGroup.entrySet()) {
                List<RowResult> groupAgents = entry.getValue();
                String groupName = groupAgents.isEmpty() ? "Без категории" : groupAgents.get(0).dto().groupName();
                String groupRowId = levelRowId + ":group:" + entry.getKey();
                RowResult groupRow = aggregateRow(groupRowId, levelRowId, "group", entry.getKey(), groupName, level, groupName, 1, groupAgents);
                result.add(groupRow);
                result.addAll(groupAgents.stream().map(row -> row.withDepth(groupRowId, 2)).toList());
            }
        }
        return result;
    }

    private RowResult aggregateRow(
            String rowId,
            String parentRowId,
            String rowType,
            String name,
            String displayName,
            String level,
            String groupName,
            int depth,
            List<RowResult> children
    ) {
        Map<String, CellAccumulator> aggregateCells = new LinkedHashMap<>();
        for (DimensionSpec dimension : dimensions) {
            CellAccumulator accumulator = new CellAccumulator();
            for (RowResult child : children) {
                ComputedCell childCell = child.cells().get(dimension.key());
                if (childCell != null) {
                    accumulator.merge(childCell.stats());
                }
            }
            aggregateCells.put(dimension.key(), accumulator);
        }
        Map<String, ComputedCell> cells = computeCells(rowId, level, aggregateCells, OffsetDateTime.now(ZoneOffset.UTC));
        ScenarioCoverageMatrixResponse.TotalCoverageDto total = totalCoverage(cells.values());
        boolean problem = isProblemRisk(total.riskLevel()) || cells.values().stream().anyMatch(cell -> isProblemStatus(cell.dto().status()));
        ScenarioCoverageMatrixResponse.AgentCoverageRowDto dto = ScenarioCoverageMatrixResponse.AgentCoverageRowDto.builder()
                .rowId(rowId)
                .parentRowId(parentRowId)
                .rowType(rowType)
                .name(name)
                .displayName(displayName)
                .agentLevel(level)
                .groupName(groupName)
                .depth(depth)
                .childCount(children.size())
                .active(children.stream().anyMatch(child -> child.dto().active()))
                .problem(problem)
                .riskLevel(total.riskLevel())
                .totalScenarios(children.stream().mapToInt(child -> child.dto().totalScenarios()).sum())
                .cells(cells.values().stream().map(ComputedCell::dto).toList())
                .totalCoverage(total)
                .build();
        return new RowResult(dto, cells);
    }

    private Map<String, ComputedCell> computeCells(String rowId, String level, Map<String, CellAccumulator> accumulators, OffsetDateTime now) {
        Map<String, ComputedCell> result = new LinkedHashMap<>();
        for (DimensionSpec dimension : dimensions) {
            CellAccumulator accumulator = accumulators.getOrDefault(dimension.key(), new CellAccumulator());
            CellStats stats = accumulator.stats(dimension.targetFor(level));
            BigDecimal coverage = coverage(stats);
            String status = cellStatus(stats.scenarioCount(), coverage);
            String risk = cellRisk(dimension.key(), status, coverage);
            BigDecimal gap = targetCoverage.subtract(coverage).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
            ScenarioCoverageMatrixResponse.FormulaBreakdownDto formula = formulaBreakdown(stats, coverage);
            ScenarioCoverageMatrixResponse.DataQualityDto dataQuality = dataQuality(stats);
            ScenarioCoverageMatrixResponse.CoverageCellDto dto = ScenarioCoverageMatrixResponse.CoverageCellDto.builder()
                    .cellId(rowId + "::" + dimension.key())
                    .rowId(rowId)
                    .dimensionKey(dimension.key())
                    .coveragePercent(coverage)
                    .status(status)
                    .riskLevel(risk)
                    .scenarioCount(stats.scenarioCount())
                    .targetScenarioCount(stats.targetScenarioCount())
                    .freshScenarioCount(stats.freshScenarioCount())
                    .staleScenarioCount(stats.staleScenarioCount())
                    .passedScenarioCount(stats.passedScenarioCount())
                    .failedScenarioCount(stats.failedScenarioCount())
                    .duplicateScenarioCount(stats.duplicateScenarioCount())
                    .lastRunAt(stats.lastRunAt())
                    .gapPercentPoints(gap)
                    .formula(formula)
                    .dataQuality(dataQuality)
                    .accessibilityLabel(cellAccessibilityLabel(dimension, coverage, stats, status, risk, dataQuality))
                    .build();
            result.put(dimension.key(), new ComputedCell(dto, stats));
        }
        return result;
    }

    private ScenarioCoverageMatrixResponse.TotalCoverageDto totalCoverage(Collection<ComputedCell> cells) {
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal weightTotal = BigDecimal.ZERO;
        int scenarioCount = 0;
        int targetCount = 0;
        int staleCount = 0;
        int failedCount = 0;
        int duplicateCount = 0;
        for (ComputedCell cell : cells) {
            DimensionSpec dimension = dimension(cell.dto().dimensionKey());
            weighted = weighted.add(cell.dto().coveragePercent().multiply(dimension.weight()));
            weightTotal = weightTotal.add(dimension.weight());
            scenarioCount += cell.dto().scenarioCount();
            targetCount += cell.dto().targetScenarioCount();
            staleCount += cell.dto().staleScenarioCount();
            failedCount += cell.dto().failedScenarioCount();
            duplicateCount += cell.dto().duplicateScenarioCount();
        }
        BigDecimal coverage = weightTotal.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : weighted.divide(weightTotal, 1, RoundingMode.HALF_UP);
        String status = cellStatus(scenarioCount, coverage);
        String risk = rowRisk(coverage, cells);
        return ScenarioCoverageMatrixResponse.TotalCoverageDto.builder()
                .coveragePercent(coverage)
                .status(status)
                .riskLevel(risk)
                .scenarioCount(scenarioCount)
                .targetScenarioCount(targetCount)
                .staleScenarioCount(staleCount)
                .failedScenarioCount(failedCount)
                .duplicateScenarioCount(duplicateCount)
                .build();
    }

    private BigDecimal coverage(CellStats stats) {
        if (stats.targetScenarioCount() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal existence = BigDecimal.valueOf(stats.scenarioCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.targetScenarioCount()), 4, RoundingMode.HALF_UP)
                .min(BigDecimal.valueOf(100));
        BigDecimal freshness = stats.scenarioCount() == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(stats.freshScenarioCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.scenarioCount()), 4, RoundingMode.HALF_UP);
        BigDecimal pass = stats.freshScenarioCount() == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(stats.passedScenarioCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.freshScenarioCount()), 4, RoundingMode.HALF_UP);
        return existence.multiply(existenceWeight)
                .add(freshness.multiply(freshnessWeight))
                .add(pass.multiply(passRateWeight))
                .setScale(1, RoundingMode.HALF_UP);
    }

    private ScenarioCoverageMatrixResponse.FormulaBreakdownDto formulaBreakdown(CellStats stats, BigDecimal coverage) {
        BigDecimal existence = stats.targetScenarioCount() <= 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(stats.scenarioCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.targetScenarioCount()), 4, RoundingMode.HALF_UP)
                .min(BigDecimal.valueOf(100))
                .setScale(1, RoundingMode.HALF_UP);
        BigDecimal freshness = stats.scenarioCount() == 0
                ? BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(stats.freshScenarioCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.scenarioCount()), 1, RoundingMode.HALF_UP);
        BigDecimal passRate = stats.freshScenarioCount() == 0
                ? BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(stats.passedScenarioCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.freshScenarioCount()), 1, RoundingMode.HALF_UP);
        return ScenarioCoverageMatrixResponse.FormulaBreakdownDto.builder()
                .existencePercent(existence)
                .freshnessPercent(freshness)
                .passRatePercent(passRate)
                .existenceWeight(existenceWeight)
                .freshnessWeight(freshnessWeight)
                .passRateWeight(passRateWeight)
                .calculatedCoveragePercent(coverage)
                .explanation("Покрытие = наличие сценариев × вес + свежесть × вес + успешность свежих прогонов × вес.")
                .build();
    }

    private ScenarioCoverageMatrixResponse.DataQualityDto dataQuality(CellStats stats) {
        List<String> issues = new ArrayList<>();
        if (stats.scenarioCount() == 0) {
            issues.add("Нет сценариев для измерения");
        }
        if (stats.lastRunAt() == null && stats.scenarioCount() > 0) {
            issues.add("Нет прогонов за выбранный период");
        }
        if (stats.staleScenarioCount() > 0) {
            issues.add("Есть устаревшие сценарии");
        }
        if (stats.duplicateScenarioCount() > 0) {
            issues.add("Есть признаки дублирования");
        }
        if (stats.failedScenarioCount() > 0) {
            issues.add("Есть проваленные сценарии");
        }
        int missingSignals = 0;
        if (stats.scenarioCount() == 0) {
            missingSignals++;
        }
        if (stats.lastRunAt() == null) {
            missingSignals++;
        }
        if (stats.freshScenarioCount() == 0) {
            missingSignals++;
        }
        BigDecimal confidence = BigDecimal.valueOf(Math.max(0, 100 - missingSignals * 25))
                .subtract(percent(stats.staleScenarioCount(), Math.max(1, stats.scenarioCount())).multiply(new BigDecimal("0.25")))
                .subtract(percent(stats.failedScenarioCount(), Math.max(1, stats.scenarioCount())).multiply(new BigDecimal("0.20")))
                .max(BigDecimal.ZERO)
                .setScale(1, RoundingMode.HALF_UP);
        String status = confidence.compareTo(BigDecimal.valueOf(80)) >= 0
                ? "reliable"
                : confidence.compareTo(BigDecimal.valueOf(55)) >= 0 ? "limited" : "weak";
        String label = switch (status) {
            case "reliable" -> "Данных достаточно";
            case "limited" -> "Данные ограничены";
            default -> "Низкая надежность";
        };
        return ScenarioCoverageMatrixResponse.DataQualityDto.builder()
                .status(status)
                .label(label)
                .confidencePercent(confidence)
                .signalsCount(stats.scenarioCount() + stats.freshScenarioCount() + stats.passedScenarioCount())
                .missingSignalsCount(missingSignals)
                .issues(issues)
                .build();
    }

    private String cellAccessibilityLabel(
            DimensionSpec dimension,
            BigDecimal coverage,
            CellStats stats,
            String status,
            String risk,
            ScenarioCoverageMatrixResponse.DataQualityDto dataQuality
    ) {
        return dimension.label() + ": покрытие " + plain(coverage) + "%, статус " + status + ", риск " + riskText(risk)
                + ", сценариев " + stats.scenarioCount() + " из " + stats.targetScenarioCount()
                + ", качество данных: " + dataQuality.label();
    }

    private ScenarioCoverageMatrixResponse.CoverageFormulaDto coverageFormula() {
        return ScenarioCoverageMatrixResponse.CoverageFormulaDto.builder()
                .targetCoveragePercent(targetCoverage)
                .warningCoveragePercent(warningCoverage)
                .criticalCoveragePercent(criticalCoverage)
                .existenceWeight(existenceWeight)
                .freshnessWeight(freshnessWeight)
                .passRateWeight(passRateWeight)
                .explanation("Итог ячейки считается по реальным сценариям и прогонам: наличие сценариев относительно целевого минимума, доля свежих сценариев и доля успешных свежих прогонов.")
                .build();
    }

    private ScenarioCoverageMatrixResponse.SummaryDto summary(
            Collection<AgentNode> agents,
            List<ScenarioInstance> scenarios,
            List<RowResult> agentRows,
            List<RowResult> visibleRows
    ) {
        int activeAgents = (int) agentRows.stream().filter(row -> row.dto().active()).count();
        int totalScenarios = (int) scenarios.stream().map(ScenarioInstance::key).distinct().count();
        int duplicateScenarios = (int) scenarios.stream().filter(ScenarioInstance::duplicate).map(ScenarioInstance::key).distinct().count();
        int staleScenarios = (int) scenarios.stream().filter(ScenarioInstance::stale).map(ScenarioInstance::key).distinct().count();
        int criticalAgents = (int) agentRows.stream().filter(row -> "critical".equals(row.dto().riskLevel())).count();
        int problemCells = (int) visibleRows.stream()
                .flatMap(row -> row.dto().cells().stream())
                .filter(cell -> isProblemStatus(cell.status()))
                .count();
        BigDecimal averageCoverage = average(agentRows.stream()
                .map(row -> row.dto().totalCoverage().coveragePercent())
                .toList());
        BigDecimal gap = targetCoverage.subtract(averageCoverage).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
        return ScenarioCoverageMatrixResponse.SummaryDto.builder()
                .totalAgents(agents.size())
                .activeAgents(activeAgents)
                .totalScenarios(totalScenarios)
                .uniqueScenarios(Math.max(0, totalScenarios - duplicateScenarios))
                .staleScenarios(staleScenarios)
                .duplicateScenarios(duplicateScenarios)
                .criticalAgents(criticalAgents)
                .problemRows((int) visibleRows.stream().filter(row -> row.dto().problem()).count())
                .problemCells(problemCells)
                .averageCoveragePercent(averageCoverage)
                .coverageGapPercent(gap)
                .targetCoveragePercent(targetCoverage)
                .build();
    }

    private List<ScenarioCoverageMatrixResponse.DimensionColumnDto> columns(ScenarioCoverageMatrixResponse.SummaryDto summary) {
        return dimensions.stream()
                .map(dimension -> ScenarioCoverageMatrixResponse.DimensionColumnDto.builder()
                        .key(dimension.key())
                        .label(dimension.label())
                        .description(dimension.description())
                        .targetCoveragePercent(targetCoverage)
                        .targetScenarioCount(dimension.defaultTarget())
                        .weight(dimension.weight())
                        .enabled(true)
                        .build())
                .toList();
    }

    private List<ScenarioCoverageMatrixResponse.KpiDto> kpis(
            ScenarioCoverageMatrixResponse.SummaryDto summary,
            BigDecimal previousCoverage,
            Integer previousScenarioCount
    ) {
        BigDecimal coverageDelta = previousCoverage == null ? null : summary.averageCoveragePercent().subtract(previousCoverage).setScale(1, RoundingMode.HALF_UP);
        BigDecimal scenarioDelta = previousScenarioCount == null ? null : BigDecimal.valueOf(summary.totalScenarios() - previousScenarioCount);
        return List.of(
                kpi("agents", "Всего агентов", summary.totalAgents(), null, "Активных: " + summary.activeAgents(), "bot", "neutral"),
                kpi("scenarios", "Всего сценариев", summary.totalScenarios(), scenarioDelta, "Уникальных: " + summary.uniqueScenarios(), "files", "neutral"),
                kpi("averageCoverage", "Среднее покрытие", summary.averageCoveragePercent() + "%", coverageDelta, "Целевое: ≥ " + plain(targetCoverage) + "%", "gauge", severityForCoverage(summary.averageCoveragePercent())),
                kpi("coverageGaps", "Пробелы покрытия", summary.coverageGapPercent() + "%", null, summary.problemCells() + " проблемных ячеек", "pie", summary.coverageGapPercent().compareTo(BigDecimal.valueOf(15)) >= 0 ? "high" : "medium"),
                kpi("criticalAgents", "Критически непокрытые агенты", summary.criticalAgents(), null, "Риск: критический", "shield-alert", summary.criticalAgents() > 0 ? "critical" : "low"),
                kpi("staleScenarios", "Устаревшие сценарии", summary.staleScenarios(), null, "Старше окна свежести", "clock", summary.staleScenarios() > 0 ? "medium" : "low")
        );
    }

    private ScenarioCoverageMatrixResponse.KpiDto kpi(String key, String title, Object value, BigDecimal delta, String meta, String icon, String severity) {
        String formatted = value == null ? "-" : String.valueOf(value);
        return ScenarioCoverageMatrixResponse.KpiDto.builder()
                .key(key)
                .title(title)
                .value(formatted)
                .formattedValue(formatted)
                .delta(delta)
                .deltaLabel(delta == null ? null : signed(delta))
                .severity(severity)
                .meta(meta)
                .icon(icon)
                .build();
    }

    private BigDecimal previousCoverage(List<SnapshotRow> snapshots, NormalizedQuery query) {
        LocalDate currentDate = query.periodEnd().toLocalDate();
        return snapshots.stream()
                .filter(snapshot -> snapshot.snapshotDate() != null && snapshot.snapshotDate().isBefore(currentDate))
                .max(Comparator.comparing(SnapshotRow::snapshotDate))
                .map(SnapshotRow::coverage)
                .orElse(null);
    }

    private Integer previousScenarioCount(List<SnapshotRow> snapshots, NormalizedQuery query) {
        LocalDate currentDate = query.periodEnd().toLocalDate();
        return snapshots.stream()
                .filter(snapshot -> snapshot.snapshotDate() != null && snapshot.snapshotDate().isBefore(currentDate))
                .max(Comparator.comparing(SnapshotRow::snapshotDate))
                .map(SnapshotRow::scenarioCount)
                .orElse(null);
    }

    private ScenarioCoverageMatrixResponse.FiltersDto filters(List<ScenarioRow> rows, Collection<AgentNode> agents) {
        return ScenarioCoverageMatrixResponse.FiltersDto.builder()
                .environments(distinct(rows.stream().map(ScenarioRow::environment).toList()))
                .versions(distinct(rows.stream().map(ScenarioRow::packageVersion).toList()))
                .agentLevels(levelOrder)
                .agentGroups(distinct(agents.stream().map(AgentNode::groupName).toList()))
                .agents(distinct(agents.stream().map(AgentNode::name).toList()))
                .domains(distinct(rows.stream().map(ScenarioRow::domainCode).toList()))
                .checkTypes(distinct(rows.stream().map(ScenarioRow::checkType).toList()))
                .tags(distinct(rows.stream()
                        .flatMap(row -> mergeLists(jsonService.toStringList(row.tags()), jsonService.toStringList(row.riskTags())).stream())
                        .toList()))
                .risks(risks)
                .groupings(groupings)
                .build();
    }

    private ScenarioCoverageMatrixResponse.RecommendationRailDto recommendations(
            List<RowResult> agentRows,
            List<RowResult> visibleRows,
            List<ScenarioInstance> scenarios,
            OffsetDateTime updatedAt
    ) {
        List<ScenarioCoverageMatrixResponse.RecommendationItemDto> missing = visibleRows.stream()
                .flatMap(row -> row.cells().values().stream()
                        .filter(cell -> cell.dto().targetScenarioCount() > cell.dto().scenarioCount())
                        .map(cell -> recommendation(
                                "missing:" + cell.dto().cellId(),
                                row.dto().displayName() + " — " + dimension(cell.dto().dimensionKey()).label(),
                                "Не хватает " + (cell.dto().targetScenarioCount() - cell.dto().scenarioCount()) + " сценариев до целевого минимума.",
                                severityForCell(cell.dto()),
                                "cell",
                                cell.dto().cellId(),
                                row.dto().name(),
                                row.dto().agentLevel(),
                                cell.dto().dimensionKey(),
                                cell.dto().coveragePercent(),
                                cell.dto().targetScenarioCount() - cell.dto().scenarioCount(),
                                "Создать сценарии",
                                "/ai-agent-testing/scenarios?agentName=" + url(row.dto().name())
                        )))
                .sorted(recommendationComparator())
                .limit(recommendationLimit)
                .toList();

        List<ScenarioCoverageMatrixResponse.RecommendationItemDto> weakDomains = dimensions.stream()
                .map(dimension -> {
                    BigDecimal avg = average(agentRows.stream()
                            .map(row -> row.cells().get(dimension.key()))
                            .filter(Objects::nonNull)
                            .map(cell -> cell.dto().coveragePercent())
                            .toList());
                    return recommendation(
                            "weak-domain:" + dimension.key(),
                            dimension.label(),
                            "Среднее покрытие домена ниже целевого уровня.",
                            severityForCoverage(avg),
                            "dimension",
                            dimension.key(),
                            null,
                            null,
                            dimension.key(),
                            avg,
                            0,
                            "Смотреть детали",
                            null
                    );
                })
                .filter(item -> item.coveragePercent().compareTo(targetCoverage) < 0)
                .sorted(recommendationComparator())
                .limit(recommendationLimit)
                .toList();

        List<ScenarioCoverageMatrixResponse.RecommendationItemDto> duplicates = scenarios.stream()
                .filter(ScenarioInstance::duplicate)
                .limit(recommendationLimit)
                .map(scenario -> recommendation(
                        "duplicate:" + scenario.key(),
                        scenario.row().scenarioName(),
                        "Найден похожий сценарий или высокая оценка дублирования.",
                        "medium",
                        "scenario",
                        scenario.key(),
                        scenario.row().agentName(),
                        normalizeLevel(scenario.row().agentLevel()),
                        null,
                        null,
                        Math.max(1, scenario.row().duplicateCount()),
                        "Открыть сценарий",
                        scenarioPath(scenario)
                ))
                .toList();

        List<ScenarioCoverageMatrixResponse.RecommendationItemDto> highRisk = agentRows.stream()
                .filter(row -> isProblemRisk(row.dto().riskLevel()))
                .sorted(Comparator.comparing((RowResult row) -> riskRank(row.dto().riskLevel())).reversed())
                .limit(recommendationLimit)
                .map(row -> recommendation(
                        "risk:" + row.dto().rowId(),
                        row.dto().displayName(),
                        "Итоговое покрытие " + row.dto().totalCoverage().coveragePercent() + "%, риск: " + riskText(row.dto().riskLevel()) + ".",
                        row.dto().riskLevel(),
                        "agent",
                        row.dto().rowId(),
                        row.dto().name(),
                        row.dto().agentLevel(),
                        null,
                        row.dto().totalCoverage().coveragePercent(),
                        row.dto().totalCoverage().failedScenarioCount(),
                        "Открыть стенд",
                        "/agents/" + url(row.dto().name()) + "/testbench"
                ))
                .toList();

        return ScenarioCoverageMatrixResponse.RecommendationRailDto.builder()
                .missingTests(missing)
                .weakDomains(weakDomains)
                .duplicateScenarios(duplicates)
                .highRiskAgents(highRisk)
                .updatedAt(updatedAt)
                .build();
    }

    private ScenarioCoverageMatrixResponse.BottomInsightsDto insights(
            List<RowResult> agentRows,
            List<RowResult> hierarchicalRows,
            List<ScenarioInstance> scenarios,
            List<RunActivityRow> runs,
            List<SnapshotRow> snapshots,
            List<DetailedSnapshotRow> detailedSnapshots,
            NormalizedQuery query,
            ScenarioCoverageMatrixResponse.SummaryDto summary
    ) {
        return ScenarioCoverageMatrixResponse.BottomInsightsDto.builder()
                .coverageTrend(coverageTrend(snapshots, query))
                .riskDistribution(riskDistribution(agentRows))
                .levelCoverage(levelCoverage(hierarchicalRows))
                .runActivity(runActivity(runs, query))
                .environmentStatuses(environmentStatuses(runs))
                .freshnessBuckets(freshnessBuckets(scenarios))
                .dimensionTrends(dimensionTrends(detailedSnapshots, query))
                .periodComparison(periodComparison(summary, snapshots, query))
                .build();
    }

    private List<ScenarioCoverageMatrixResponse.TrendPointDto> coverageTrend(List<SnapshotRow> snapshots, NormalizedQuery query) {
        LocalDate start = query.periodEnd().minusDays((long) trendDays - 1).toLocalDate();
        LocalDate end = query.periodEnd().toLocalDate();
        return snapshots.stream()
                .filter(snapshot -> snapshot.snapshotDate() != null && snapshot.coverage() != null)
                .filter(snapshot -> !snapshot.snapshotDate().isBefore(start) && !snapshot.snapshotDate().isAfter(end))
                .collect(Collectors.toMap(
                        SnapshotRow::snapshotDate,
                        SnapshotRow::coverage,
                        (left, right) -> right,
                        LinkedHashMap::new
                ))
                .entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> ScenarioCoverageMatrixResponse.TrendPointDto.builder()
                        .date(entry.getKey())
                        .averageCoveragePercent(entry.getValue())
                        .targetCoveragePercent(targetCoverage)
                        .gapPercent(targetCoverage.subtract(entry.getValue()).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP))
                        .build())
                .toList();
    }

    private List<ScenarioCoverageMatrixResponse.RiskDistributionDto> riskDistribution(List<RowResult> agentRows) {
        int total = Math.max(1, agentRows.size());
        return risks.stream()
                .map(risk -> {
                    int count = (int) agentRows.stream().filter(row -> risk.equals(row.dto().riskLevel())).count();
                    return ScenarioCoverageMatrixResponse.RiskDistributionDto.builder()
                            .riskLevel(risk)
                            .count(count)
                            .percent(percent(count, total))
                            .color(riskColor(risk))
                            .build();
                })
                .toList();
    }

    private List<ScenarioCoverageMatrixResponse.LevelCoverageDto> levelCoverage(List<RowResult> rows) {
        return rows.stream()
                .filter(row -> "level".equals(row.dto().rowType()))
                .map(row -> ScenarioCoverageMatrixResponse.LevelCoverageDto.builder()
                        .agentLevel(row.dto().agentLevel())
                        .coveragePercent(row.dto().totalCoverage().coveragePercent())
                        .status(row.dto().totalCoverage().status())
                        .agentCount(row.dto().childCount())
                        .build())
                .toList();
    }

    private List<ScenarioCoverageMatrixResponse.RunActivityDto> runActivity(List<RunActivityRow> runs, NormalizedQuery query) {
        Map<LocalDate, List<RunActivityRow>> byDate = runs.stream()
                .filter(run -> run.date() != null)
                .collect(Collectors.groupingBy(RunActivityRow::date, LinkedHashMap::new, Collectors.toList()));
        LocalDate start = query.periodEnd().minusDays((long) trendDays - 1).toLocalDate();
        List<ScenarioCoverageMatrixResponse.RunActivityDto> result = new ArrayList<>();
        for (int i = 0; i < trendDays; i++) {
            LocalDate date = start.plusDays(i);
            List<RunActivityRow> dayRuns = byDate.getOrDefault(date, List.of());
            result.add(ScenarioCoverageMatrixResponse.RunActivityDto.builder()
                    .date(date)
                    .total(dayRuns.size())
                    .passed((int) dayRuns.stream().filter(run -> isSuccess(run.status()) || isSuccess(run.verdict())).count())
                    .failed((int) dayRuns.stream().filter(run -> isFailure(run.status()) || isFailure(run.verdict())).count())
                    .running((int) dayRuns.stream().filter(run -> isRunning(run.status())).count())
                    .build());
        }
        return result;
    }

    private List<ScenarioCoverageMatrixResponse.EnvironmentStatusDto> environmentStatuses(List<RunActivityRow> runs) {
        return runs.stream()
                .filter(run -> hasText(run.environment()))
                .collect(Collectors.groupingBy(run -> run.environment().trim(), LinkedHashMap::new, Collectors.toList()))
                .entrySet()
                .stream()
                .map(entry -> {
                    OffsetDateTime lastRun = entry.getValue().stream().map(RunActivityRow::startedAt).filter(Objects::nonNull).max(OffsetDateTime::compareTo).orElse(null);
                    boolean hasFailure = entry.getValue().stream().anyMatch(run -> isFailure(run.status()) || isFailure(run.verdict()));
                    return ScenarioCoverageMatrixResponse.EnvironmentStatusDto.builder()
                            .environment(entry.getKey())
                            .status(hasFailure ? "warning" : "healthy")
                            .runCount(entry.getValue().size())
                            .lastRunAt(lastRun)
                            .build();
                })
                .limit(environmentStatusLimit)
                .toList();
    }

    private List<ScenarioCoverageMatrixResponse.FreshnessBucketDto> freshnessBuckets(List<ScenarioInstance> scenarios) {
        int total = scenarios.size();
        int stale = (int) scenarios.stream().filter(ScenarioInstance::stale).count();
        int fresh = total - stale;
        return List.of(
                ScenarioCoverageMatrixResponse.FreshnessBucketDto.builder().key("fresh").label("≤ " + scenarioDefaults.staleAfterDays() + " дней").count(fresh).percent(percent(fresh, total)).color("#22c55e").build(),
                ScenarioCoverageMatrixResponse.FreshnessBucketDto.builder().key("stale").label("> " + scenarioDefaults.staleAfterDays() + " дней").count(stale).percent(percent(stale, total)).color("#ef4444").build()
        );
    }

    private List<ScenarioCoverageMatrixResponse.DimensionTrendPointDto> dimensionTrends(List<DetailedSnapshotRow> snapshots, NormalizedQuery query) {
        LocalDate start = query.periodEnd().minusDays((long) trendDays - 1).toLocalDate();
        LocalDate end = query.periodEnd().toLocalDate();
        return snapshots.stream()
                .filter(snapshot -> snapshot.snapshotDate() != null && snapshot.coverage() != null)
                .filter(snapshot -> !snapshot.snapshotDate().isBefore(start) && !snapshot.snapshotDate().isAfter(end))
                .filter(snapshot -> knownDimension(normalizedToken(snapshot.dimensionKey())))
                .map(snapshot -> ScenarioCoverageMatrixResponse.DimensionTrendPointDto.builder()
                        .date(snapshot.snapshotDate())
                        .agentName(snapshot.agentName())
                        .agentLevel(normalizeLevel(snapshot.agentLevel()))
                        .dimensionKey(normalizedToken(snapshot.dimensionKey()))
                        .coveragePercent(snapshot.coverage().setScale(1, RoundingMode.HALF_UP))
                        .scenarioCount(snapshot.scenarioCount())
                        .build())
                .toList();
    }

    private ScenarioCoverageMatrixResponse.PeriodComparisonDto periodComparison(
            ScenarioCoverageMatrixResponse.SummaryDto summary,
            List<SnapshotRow> snapshots,
            NormalizedQuery query
    ) {
        BigDecimal previousCoverage = previousCoverage(snapshots, query);
        Integer previousScenarioCount = previousScenarioCount(snapshots, query);
        BigDecimal delta = previousCoverage == null
                ? null
                : summary.averageCoveragePercent().subtract(previousCoverage).setScale(1, RoundingMode.HALF_UP);
        int scenarioDelta = previousScenarioCount == null ? 0 : summary.totalScenarios() - previousScenarioCount;
        String status = delta == null ? "no_data" : delta.compareTo(BigDecimal.ZERO) >= 0 ? "improved" : "declined";
        String label = delta == null
                ? "Нет предыдущего периода"
                : (delta.compareTo(BigDecimal.ZERO) >= 0 ? "Покрытие выросло" : "Покрытие снизилось");
        return ScenarioCoverageMatrixResponse.PeriodComparisonDto.builder()
                .currentCoveragePercent(summary.averageCoveragePercent())
                .previousCoveragePercent(previousCoverage)
                .deltaPercentPoints(delta)
                .currentScenarioCount(summary.totalScenarios())
                .previousScenarioCount(previousScenarioCount == null ? 0 : previousScenarioCount)
                .scenarioDelta(scenarioDelta)
                .label(label)
                .status(status)
                .build();
    }

    private ScenarioCoverageMatrixResponse.SelectedCellDto selectedCell(String selectedCellId, List<RowResult> rows, List<RunActivityRow> runs) {
        List<CellRef> cells = rows.stream()
                .flatMap(row -> row.cells().values().stream().map(cell -> new CellRef(row, cell)))
                .toList();
        CellRef selected = cells.stream()
                .filter(ref -> hasText(selectedCellId) && selectedCellId.equals(ref.cell().dto().cellId()))
                .findFirst()
                .orElseGet(() -> cells.stream()
                        .max(Comparator
                                .comparing((CellRef ref) -> riskRank(ref.cell().dto().riskLevel()))
                                .thenComparing(ref -> ref.cell().dto().gapPercentPoints()))
                        .orElse(null));
        if (selected == null) {
            return null;
        }
        DimensionSpec dimension = dimension(selected.cell().dto().dimensionKey());
        List<ScenarioCoverageMatrixResponse.ScenarioDetailDto> scenarios = selected.cell().stats().details().stream()
                .limit(selectedCellScenarioLimit)
                .map(this::scenarioDetail)
                .toList();
        List<ScenarioCoverageMatrixResponse.RelatedRunDto> relatedRuns = selected.cell().stats().details().stream()
                .map(detail -> detail.scenario().row())
                .filter(row -> row.lastRunId() != null)
                .map(row -> ScenarioCoverageMatrixResponse.RelatedRunDto.builder()
                        .runId(row.lastRunId())
                        .agentName(row.agentName())
                        .agentLevel(normalizeLevel(row.agentLevel()))
                        .status(firstNonBlank(row.lastStatus(), row.lastVerdict(), null))
                        .startedAt(row.lastRunAt())
                        .inspectorPath("/agentops/run-inspector?runId=" + row.lastRunId())
                        .build())
                .distinct()
                .limit(selectedCellRunLimit)
                .toList();
        int missing = Math.max(0, selected.cell().dto().targetScenarioCount() - selected.cell().dto().scenarioCount());
        return ScenarioCoverageMatrixResponse.SelectedCellDto.builder()
                .cellId(selected.cell().dto().cellId())
                .rowId(selected.row().dto().rowId())
                .rowName(selected.row().dto().displayName())
                .rowType(selected.row().dto().rowType())
                .agentName("agent".equals(selected.row().dto().rowType()) ? selected.row().dto().name() : null)
                .agentLevel(selected.row().dto().agentLevel())
                .dimensionKey(dimension.key())
                .dimensionLabel(dimension.label())
                .coveragePercent(selected.cell().dto().coveragePercent())
                .status(selected.cell().dto().status())
                .riskLevel(selected.cell().dto().riskLevel())
                .scenarioCount(selected.cell().dto().scenarioCount())
                .targetScenarioCount(selected.cell().dto().targetScenarioCount())
                .missingScenarioCount(missing)
                .formula(selected.cell().dto().formula())
                .dataQuality(selected.cell().dto().dataQuality())
                .scenarios(scenarios)
                .missingScenarioTypes(missing == 0 ? List.of() : List.of("Добавить " + missing + " сценариев: " + dimension.label()))
                .relatedRuns(relatedRuns)
                .actions(List.of(recommendation(
                        "selected:" + selected.cell().dto().cellId(),
                        "Закрыть пробел покрытия",
                        "Создать или обновить сценарии для выбранной ячейки.",
                        selected.cell().dto().riskLevel(),
                        "cell",
                        selected.cell().dto().cellId(),
                        selected.row().dto().name(),
                        selected.row().dto().agentLevel(),
                        dimension.key(),
                        selected.cell().dto().coveragePercent(),
                        missing,
                        "Создать сценарии",
                        "/ai-agent-testing/scenarios?agentName=" + url(selected.row().dto().name())
                )))
                .build();
    }

    private ScenarioCoverageMatrixResponse.ScenarioDetailDto scenarioDetail(ScenarioCellDetail detail) {
        ScenarioInstance scenario = detail.scenario();
        ScenarioRow row = scenario.row();
        return ScenarioCoverageMatrixResponse.ScenarioDetailDto.builder()
                .scenarioId(scenario.key())
                .sourceType(row.sourceType())
                .code(row.scenarioCode())
                .name(row.scenarioName())
                .domain(row.domainCode())
                .checkType(row.checkType())
                .dimensions(scenario.dimensions())
                .tags(scenario.tags())
                .riskTags(scenario.riskTags())
                .status(row.lastStatus())
                .verdict(row.lastVerdict())
                .score(row.lastScore())
                .riskLevel(detail.riskLevel())
                .stale(scenario.stale())
                .duplicate(scenario.duplicate())
                .runCount(row.runCount())
                .failedCount(row.failedCount())
                .staleAfterDays(scenario.staleAfterDays())
                .evidenceSummary(evidenceSummary(scenario))
                .lastRunAt(row.lastRunAt())
                .detailsPath(scenarioPath(scenario))
                .build();
    }

    private String evidenceSummary(ScenarioInstance scenario) {
        ScenarioRow row = scenario.row();
        List<String> parts = new ArrayList<>();
        if (row.runCount() > 0) {
            parts.add("прогонов: " + row.runCount());
        }
        if (row.failedCount() > 0) {
            parts.add("падений: " + row.failedCount());
        }
        if (scenario.stale()) {
            parts.add("устарел по окну " + scenario.staleAfterDays() + " дней");
        }
        if (scenario.duplicate()) {
            parts.add("есть дублирование");
        }
        if (parts.isEmpty()) {
            parts.add("актуальных проблем не найдено");
        }
        return String.join(", ", parts);
    }

    private Comparator<RowResult> agentRowComparator() {
        return Comparator
                .comparing((RowResult row) -> levelRank(row.dto().agentLevel()))
                .thenComparing(row -> groupKey(row.dto().groupName()))
                .thenComparing(row -> row.dto().displayName(), String.CASE_INSENSITIVE_ORDER);
    }

    private Comparator<ScenarioCoverageMatrixResponse.RecommendationItemDto> recommendationComparator() {
        return Comparator
                .comparing((ScenarioCoverageMatrixResponse.RecommendationItemDto item) -> Optional.ofNullable(item.priorityScore()).orElse(BigDecimal.ZERO)).reversed()
                .thenComparing(Comparator.comparing((ScenarioCoverageMatrixResponse.RecommendationItemDto item) -> riskRank(item.severity())).reversed())
                .thenComparing(item -> Optional.ofNullable(item.coveragePercent()).orElse(BigDecimal.ZERO));
    }

    private ScenarioCoverageMatrixResponse.RecommendationItemDto recommendation(
            String id,
            String title,
            String description,
            String severity,
            String entityType,
            String entityId,
            String agentName,
            String agentLevel,
            String dimensionKey,
            BigDecimal coveragePercent,
            int count,
            String actionLabel,
            String targetPath
    ) {
        BigDecimal impact = coveragePercent == null
                ? BigDecimal.ZERO
                : targetCoverage.subtract(coveragePercent).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
        String effort = effortFor(count);
        BigDecimal priorityScore = BigDecimal.valueOf(riskRank(severity)).multiply(recommendationRiskWeight)
                .add(impact.multiply(recommendationImpactWeight))
                .subtract(BigDecimal.valueOf(Math.max(0, count)).multiply(recommendationEffortWeight))
                .max(BigDecimal.ZERO)
                .setScale(1, RoundingMode.HALF_UP);
        return ScenarioCoverageMatrixResponse.RecommendationItemDto.builder()
                .id(id)
                .title(title)
                .description(description)
                .severity(severity)
                .entityType(entityType)
                .entityId(entityId)
                .agentName(agentName)
                .agentLevel(agentLevel)
                .dimensionKey(dimensionKey)
                .coveragePercent(coveragePercent)
                .impactPercentPoints(impact)
                .effort(effort)
                .priorityScore(priorityScore)
                .priorityLabel(priorityLabel(priorityScore))
                .impactLabel(impact.compareTo(BigDecimal.ZERO) > 0 ? "+" + plain(impact) + " п.п. к покрытию" : "Поддерживает текущее покрытие")
                .count(count)
                .actionLabel(actionLabel)
                .targetPath(targetPath)
                .build();
    }

    private String effortFor(int count) {
        if (count <= recommendationEffortSmallMax) {
            return "low";
        }
        if (count <= recommendationEffortMediumMax) {
            return "medium";
        }
        return "high";
    }

    private String priorityLabel(BigDecimal score) {
        if (score.compareTo(BigDecimal.valueOf(90)) >= 0) {
            return "Сделать в первую очередь";
        }
        if (score.compareTo(BigDecimal.valueOf(60)) >= 0) {
            return "Высокий приоритет";
        }
        if (score.compareTo(BigDecimal.valueOf(30)) >= 0) {
            return "Средний приоритет";
        }
        return "Низкий приоритет";
    }

    private List<DimensionSpec> dimensions(Map<String, ScenarioCoverageMatrixProperties.DimensionProperties> source) {
        if (source == null || source.isEmpty()) {
            throw new IllegalStateException("agentops.scenario-coverage-matrix.dimensions must be configured");
        }
        List<DimensionSpec> result = new ArrayList<>();
        for (Map.Entry<String, ScenarioCoverageMatrixProperties.DimensionProperties> entry : source.entrySet()) {
            ScenarioCoverageMatrixProperties.DimensionProperties properties = Objects.requireNonNull(
                    entry.getValue(),
                    "agentops.scenario-coverage-matrix.dimensions." + entry.getKey() + " must be configured"
            );
            if (!properties.isEnabled()) {
                continue;
            }
            String key = normalizedToken(nonBlank(entry.getKey(), "agentops.scenario-coverage-matrix.dimensions key"));
            Map<String, Integer> targets = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> target : Optional.ofNullable(properties.getTargets()).orElseGet(Map::of).entrySet()) {
                String level = normalizeLevel(nonBlank(target.getKey(), "agentops.scenario-coverage-matrix.dimensions." + key + ".targets key"));
                targets.put(level, positive(target.getValue() == null ? 0 : target.getValue(), "agentops.scenario-coverage-matrix.dimensions." + key + ".targets." + level));
            }
            result.add(new DimensionSpec(
                    key,
                    nonBlank(properties.getLabel(), "agentops.scenario-coverage-matrix.dimensions." + key + ".label"),
                    nonBlank(properties.getDescription(), "agentops.scenario-coverage-matrix.dimensions." + key + ".description"),
                    positiveDecimal(properties.getWeight(), "agentops.scenario-coverage-matrix.dimensions." + key + ".weight"),
                    positive(properties.getDefaultTarget(), "agentops.scenario-coverage-matrix.dimensions." + key + ".default-target"),
                    Collections.unmodifiableMap(targets)
            ));
        }
        if (result.isEmpty()) {
            throw new IllegalStateException("agentops.scenario-coverage-matrix.dimensions must contain at least one enabled dimension");
        }
        return result;
    }

    private Map<String, String> levelLabels(Map<String, String> source) {
        Map<String, String> labels = new LinkedHashMap<>();
        Map<String, String> safeSource = Optional.ofNullable(source).orElseGet(Map::of);
        for (String level : levelOrder) {
            String label = safeSource.entrySet().stream()
                    .filter(entry -> level.equalsIgnoreCase(entry.getKey()))
                    .map(Map.Entry::getValue)
                    .filter(this::hasText)
                    .findFirst()
                    .orElse(null);
            labels.put(level, nonBlank(label, "agentops.scenario-coverage-matrix.level-labels." + level));
        }
        return labels;
    }

    private String configuredDimension(String value) {
        String key = normalizedToken(nonBlank(value, "agentops.scenario-coverage-matrix.default-dimension-key"));
        if (!knownDimension(key)) {
            throw new IllegalStateException("agentops.scenario-coverage-matrix.default-dimension-key must reference a configured dimension");
        }
        return key;
    }

    private Set<String> configuredDimensions(List<String> values, String propertyName) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String value : Optional.ofNullable(values).orElseGet(List::of)) {
            String key = normalizedToken(nonBlank(value, propertyName));
            if (!knownDimension(key)) {
                throw new IllegalStateException(propertyName + " contains an unknown dimension: " + value);
            }
            result.add(key);
        }
        return result;
    }

    private String configuredOption(String value, List<String> options, String propertyName) {
        String option = nonBlank(value, propertyName);
        if (!options.contains(option)) {
            throw new IllegalStateException(propertyName + " must be one of " + options);
        }
        return option;
    }

    private List<String> nonBlankList(List<String> values, String propertyName) {
        List<String> result = Optional.ofNullable(values).orElseGet(List::of).stream()
                .filter(this::hasText)
                .map(String::trim)
                .toList();
        if (result.isEmpty()) {
            throw new IllegalStateException(propertyName + " must not be empty");
        }
        return result;
    }

    private String nonBlank(String value, String propertyName) {
        if (!hasText(value)) {
            throw new IllegalStateException(propertyName + " must be configured");
        }
        return value.trim();
    }

    private int positive(int value, String propertyName) {
        if (value <= 0) {
            throw new IllegalStateException(propertyName + " must be positive");
        }
        return value;
    }

    private BigDecimal positiveDecimal(BigDecimal value, String propertyName) {
        BigDecimal result = nonNegative(value, propertyName);
        if (result.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException(propertyName + " must be positive");
        }
        return result;
    }

    private BigDecimal nonNegative(BigDecimal value, String propertyName) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException(propertyName + " must be non-negative");
        }
        return value;
    }

    private NormalizedQuery normalize(ScenarioCoverageMatrixQuery query) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
        OffsetDateTime end = query == null || query.periodEnd() == null ? now : query.periodEnd();
        OffsetDateTime start = query == null || query.periodStart() == null ? end.minusDays(defaultLookbackDays) : query.periodStart();
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("periodStart must be before periodEnd");
        }
        int limit = query == null || query.limit() == null ? defaultLimit : Math.max(1, Math.min(query.limit(), maxLimit));
        String grouping = firstNonBlank(query == null ? null : query.grouping(), defaultGrouping);
        if (!groupings.contains(grouping)) {
            grouping = defaultGrouping;
        }
        return new NormalizedQuery(
                query == null ? null : query.projectId(),
                query == null ? null : query.modelVersionId(),
                start,
                end,
                blankToNull(query == null ? null : query.environment()),
                blankToNull(query == null ? null : query.version()),
                blankToNull(query == null ? null : query.agentLevel()),
                blankToNull(query == null ? null : query.agentGroup()),
                blankToNull(query == null ? null : query.agentName()),
                blankToNull(query == null ? null : query.domain()),
                blankToNull(query == null ? null : query.checkType()),
                blankToNull(query == null ? null : query.tag()),
                blankToNull(query == null ? null : query.risk()),
                grouping,
                Boolean.TRUE.equals(query == null ? null : query.problemOnly()),
                blankToNull(query == null ? null : query.selectedCellId()),
                limit
        );
    }

    private String cellStatus(int scenarioCount, BigDecimal coverage) {
        if (scenarioCount == 0) {
            return "no_data";
        }
        if (coverage.compareTo(targetCoverage) >= 0) {
            return "good";
        }
        if (coverage.compareTo(warningCoverage) >= 0) {
            return "partial";
        }
        return "fail";
    }

    private String cellRisk(String dimensionKey, String status, BigDecimal coverage) {
        if ("no_data".equals(status)) {
            return "no_data";
        }
        if ("good".equals(status)) {
            return "low";
        }
        if ("fail".equals(status) && (coverage.compareTo(criticalCoverage) < 0 || criticalDimensions.contains(dimensionKey))) {
            return "critical";
        }
        if ("fail".equals(status)) {
            return "high";
        }
        return "medium";
    }

    private String rowRisk(BigDecimal coverage, Collection<ComputedCell> cells) {
        boolean criticalDimension = cells.stream()
                .anyMatch(cell -> "critical".equals(cell.dto().riskLevel()));
        long failedCells = cells.stream().filter(cell -> "fail".equals(cell.dto().status())).count();
        if (coverage.compareTo(criticalCoverage) < 0 || criticalDimension) {
            return "critical";
        }
        if (coverage.compareTo(warningCoverage) < 0 || failedCells >= maxFailedCellsForHighRisk) {
            return "high";
        }
        if (coverage.compareTo(targetCoverage) < 0) {
            return "medium";
        }
        return "low";
    }

    private String severityForCoverage(BigDecimal coverage) {
        if (coverage == null) {
            return "no_data";
        }
        if (coverage.compareTo(criticalCoverage) < 0) {
            return "critical";
        }
        if (coverage.compareTo(warningCoverage) < 0) {
            return "high";
        }
        if (coverage.compareTo(targetCoverage) < 0) {
            return "medium";
        }
        return "low";
    }

    private String severityForCell(ScenarioCoverageMatrixResponse.CoverageCellDto cell) {
        return "no_data".equals(cell.status()) ? "high" : cell.riskLevel();
    }

    private boolean riskMatches(String filter, String risk) {
        return !hasText(filter) || filter.equalsIgnoreCase(risk);
    }

    private boolean isProblemStatus(String status) {
        return "fail".equals(status) || "partial".equals(status) || "no_data".equals(status);
    }

    private boolean isProblemRisk(String risk) {
        return "critical".equals(risk) || "high".equals(risk);
    }

    private boolean isSuccess(String value) {
        return hasText(value) && SUCCESS_VALUES.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    private boolean isFailure(String value) {
        return hasText(value) && FAILURE_VALUES.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    private boolean isRunning(String value) {
        String normalized = normalizedToken(value);
        return "running".equals(normalized) || "queued".equals(normalized) || "in_progress".equals(normalized);
    }

    private int riskRank(String risk) {
        return switch (risk == null ? "" : risk) {
            case "critical" -> 4;
            case "high" -> 3;
            case "medium" -> 2;
            case "low" -> 1;
            default -> 0;
        };
    }

    private int levelRank(String level) {
        int index = levelOrder.indexOf(normalizeLevel(level));
        return index < 0 ? levelOrder.size() : index;
    }

    private String riskColor(String risk) {
        return switch (risk) {
            case "critical" -> "#ef4444";
            case "high" -> "#f97316";
            case "medium" -> "#f59e0b";
            case "low" -> "#22c55e";
            default -> "#94a3b8";
        };
    }

    private String riskText(String risk) {
        return switch (risk == null ? "" : risk) {
            case "critical" -> "критический";
            case "high" -> "высокий";
            case "medium" -> "средний";
            case "low" -> "низкий";
            case "no_data" -> "нет данных";
            default -> risk;
        };
    }

    private BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> safe = values.stream().filter(Objects::nonNull).toList();
        if (safe.isEmpty()) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        BigDecimal total = safe.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(safe.size()), 1, RoundingMode.HALF_UP);
    }

    private BigDecimal percent(int value, int total) {
        if (total <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(value)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
    }

    private List<String> distinct(Collection<String> values) {
        return values.stream()
                .filter(this::hasText)
                .map(String::trim)
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    @SafeVarargs
    private final List<String> mergeLists(List<String>... lists) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (List<String> list : lists) {
            if (list != null) {
                list.stream().filter(this::hasText).map(String::trim).forEach(result::add);
            }
        }
        return new ArrayList<>(result);
    }

    private String scenarioKey(ScenarioRow row) {
        return row.sourceType() + ":" + row.scenarioId();
    }

    private String scenarioPath(ScenarioInstance scenario) {
        if ("generated".equals(scenario.row().sourceType())) {
            return "/ai-agent-testing/scenarios?scenarioId=" + scenario.row().scenarioId();
        }
        return "/ai-agent-testing/scenario-library?selectedPackageId=" + scenario.row().packageId();
    }

    private DimensionSpec dimension(String key) {
        return dimensions.stream()
                .filter(dimension -> dimension.key().equals(key))
                .findFirst()
                .orElse(dimensions.get(0));
    }

    private boolean knownDimension(String key) {
        return dimensions.stream().anyMatch(dimension -> dimension.key().equals(key));
    }

    private boolean knownLevel(String level) {
        return levelOrder.contains(level);
    }

    private String normalizeLevel(String level) {
        if (!hasText(level)) {
            return "Unknown";
        }
        String normalized = level.trim().toUpperCase(Locale.ROOT).replace("LEVEL_", "L").replace("LEVEL", "L");
        for (String known : levelOrder) {
            if (normalized.equals(known) || normalized.contains(known)) {
                return known;
            }
        }
        try {
            return AgentLevel.valueOf(normalized).name();
        } catch (Exception ignored) {
            return normalized;
        }
    }

    private String levelDisplayName(String level) {
        return levelLabels.getOrDefault(normalizeLevel(level), level);
    }

    private String groupKey(String value) {
        return normalizedToken(value).replaceAll("[^a-z0-9_а-яё-]", "_");
    }

    private String agentKey(String value) {
        return normalizedToken(value);
    }

    private String normalizedToken(String value) {
        if (!hasText(value)) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private String blankToNull(String value) {
        return hasText(value) && !"all".equalsIgnoreCase(value.trim()) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String url(String value) {
        return value == null ? "" : value.replace(" ", "%20");
    }

    private String plain(BigDecimal value) {
        return value == null ? "-" : value.stripTrailingZeros().toPlainString();
    }

    private String signed(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return (value.compareTo(BigDecimal.ZERO) > 0 ? "+" : "") + plain(value);
    }

    private record NormalizedQuery(
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String environment,
            String version,
            String agentLevel,
            String agentGroup,
            String agentName,
            String domain,
            String checkType,
            String tag,
            String risk,
            String grouping,
            boolean problemOnly,
            String selectedCellId,
            int limit
    ) {
    }

    private record DimensionSpec(
            String key,
            String label,
            String description,
            BigDecimal weight,
            int defaultTarget,
            Map<String, Integer> targets
    ) {
        int targetFor(String level) {
            return targets.getOrDefault(level, defaultTarget);
        }
    }

    private record AgentNode(
            String key,
            String name,
            String level,
            String groupKey,
            String groupName,
            List<String> tags
    ) {
    }

    private record ScenarioInstance(
            String key,
            ScenarioRow row,
            List<String> dimensions,
            List<String> agentLevels,
            List<String> tags,
            List<String> riskTags,
            List<String> checkedMetrics,
            int staleAfterDays,
            boolean stale,
            boolean passed,
            boolean failed,
            boolean duplicate
    ) {
    }

    private static final class AgentAccumulator {
        private final AgentNode agent;
        private final Map<String, CellAccumulator> cells = new LinkedHashMap<>();
        private final Set<String> scenarioKeys = new LinkedHashSet<>();
        private boolean active;

        private AgentAccumulator(AgentNode agent, List<DimensionSpec> dimensions) {
            this.agent = agent;
            dimensions.forEach(dimension -> cells.put(dimension.key(), new CellAccumulator()));
        }

        private void addScenario(ScenarioInstance scenario) {
            active = active || scenario.row().lastRunId() != null || scenario.row().runCount() > 0;
            scenarioKeys.add(scenario.key());
            String risk = scenario.failed() ? "high" : "low";
            for (String dimension : scenario.dimensions()) {
                CellAccumulator cell = cells.computeIfAbsent(dimension, ignored -> new CellAccumulator());
                cell.add(new ScenarioCellDetail(scenario, risk));
            }
        }

        private AgentNode agent() {
            return agent;
        }

        private Map<String, CellAccumulator> cells() {
            return cells;
        }

        private Set<String> scenarioKeys() {
            return scenarioKeys;
        }

        private boolean active() {
            return active || !scenarioKeys.isEmpty();
        }
    }

    private static final class CellAccumulator {
        private final Map<String, ScenarioCellDetail> details = new LinkedHashMap<>();

        private void add(ScenarioCellDetail detail) {
            details.putIfAbsent(detail.scenario().key(), detail);
        }

        private void merge(CellStats stats) {
            for (ScenarioCellDetail detail : stats.details()) {
                add(detail);
            }
        }

        private CellStats stats(int targetScenarioCount) {
            int scenarioCount = details.size();
            int fresh = (int) details.values().stream().filter(detail -> !detail.scenario().stale()).count();
            int stale = scenarioCount - fresh;
            int passed = (int) details.values().stream().filter(detail -> detail.scenario().passed()).count();
            int failed = (int) details.values().stream().filter(detail -> detail.scenario().failed()).count();
            int duplicate = (int) details.values().stream().filter(detail -> detail.scenario().duplicate()).count();
            OffsetDateTime lastRunAt = details.values().stream()
                    .map(detail -> detail.scenario().row().lastRunAt())
                    .filter(Objects::nonNull)
                    .max(OffsetDateTime::compareTo)
                    .orElse(null);
            return new CellStats(
                    Math.max(1, targetScenarioCount),
                    scenarioCount,
                    fresh,
                    stale,
                    passed,
                    failed,
                    duplicate,
                    lastRunAt,
                    new ArrayList<>(details.values())
            );
        }
    }

    private record CellStats(
            int targetScenarioCount,
            int scenarioCount,
            int freshScenarioCount,
            int staleScenarioCount,
            int passedScenarioCount,
            int failedScenarioCount,
            int duplicateScenarioCount,
            OffsetDateTime lastRunAt,
            List<ScenarioCellDetail> details
    ) {
    }

    private record ScenarioCellDetail(
            ScenarioInstance scenario,
            String riskLevel
    ) {
    }

    private record ComputedCell(
            ScenarioCoverageMatrixResponse.CoverageCellDto dto,
            CellStats stats
    ) {
    }

    private record RowResult(
            ScenarioCoverageMatrixResponse.AgentCoverageRowDto dto,
            Map<String, ComputedCell> cells
    ) {
        RowResult withDepth(String parentRowId, int depth) {
            return new RowResult(ScenarioCoverageMatrixResponse.AgentCoverageRowDto.builder()
                    .rowId(dto.rowId())
                    .parentRowId(parentRowId)
                    .rowType(dto.rowType())
                    .name(dto.name())
                    .displayName(dto.displayName())
                    .agentLevel(dto.agentLevel())
                    .groupName(dto.groupName())
                    .depth(depth)
                    .childCount(dto.childCount())
                    .active(dto.active())
                    .problem(dto.problem())
                    .riskLevel(dto.riskLevel())
                    .totalScenarios(dto.totalScenarios())
                    .cells(dto.cells())
                    .totalCoverage(dto.totalCoverage())
                    .build(), cells);
        }
    }

    private record CellRef(
            RowResult row,
            ComputedCell cell
    ) {
    }
}
