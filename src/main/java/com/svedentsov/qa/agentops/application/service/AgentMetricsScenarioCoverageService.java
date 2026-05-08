package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentMetricsScenarioCoverageService {

    private static final int LOAD_LIMIT = 5000;

    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    private final AgentOpsPackageScenarioRepository packageScenarioRepository;

    public Mono<CoverageSnapshot> calculate(UUID projectId, UUID modelVersionId, Instant start, Instant end) {
        return runRepository.findForCoverage(projectId, modelVersionId, toOffset(start), toOffset(end), LOAD_LIMIT)
                .collectList()
                .flatMap(this::calculate);
    }

    private Mono<CoverageSnapshot> calculate(List<AgentOpsEvaluationRun> runs) {
        if (runs == null || runs.isEmpty()) {
            return Mono.just(CoverageSnapshot.empty());
        }
        Set<UUID> packageIds = runs.stream()
                .map(AgentOpsEvaluationRun::getPackageId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (packageIds.isEmpty()) {
            return Mono.just(CoverageSnapshot.empty());
        }

        Mono<Map<UUID, Set<UUID>>> activeScenariosByPackage = Mono.zip(packageIds.stream()
                        .map(packageId -> packageScenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId)
                                .map(AgentOpsPackageScenario::getId)
                                .filter(Objects::nonNull)
                                .collect(Collectors.toSet())
                                .map(scenarioIds -> Map.entry(packageId, scenarioIds)))
                        .toList(),
                entries -> {
                    Map<UUID, Set<UUID>> result = new LinkedHashMap<>();
                    for (Object entry : entries) {
                        @SuppressWarnings("unchecked")
                        Map.Entry<UUID, Set<UUID>> typed = (Map.Entry<UUID, Set<UUID>>) entry;
                        result.put(typed.getKey(), typed.getValue());
                    }
                    return result;
                });

        Mono<Map<UUID, Set<UUID>>> coveredScenariosByRun = Mono.zip(runs.stream()
                        .map(run -> runScenarioRepository.findByRunId(run.getId())
                                .map(AgentOpsEvaluationRunScenario::getScenarioId)
                                .filter(Objects::nonNull)
                                .collect(Collectors.toSet())
                                .map(scenarioIds -> Map.entry(run.getId(), scenarioIds)))
                        .toList(),
                entries -> {
                    Map<UUID, Set<UUID>> result = new LinkedHashMap<>();
                    for (Object entry : entries) {
                        @SuppressWarnings("unchecked")
                        Map.Entry<UUID, Set<UUID>> typed = (Map.Entry<UUID, Set<UUID>>) entry;
                        result.put(typed.getKey(), typed.getValue());
                    }
                    return result;
                });

        return Mono.zip(activeScenariosByPackage, coveredScenariosByRun)
                .map(tuple -> snapshot(runs, tuple.getT1(), tuple.getT2()));
    }

    private CoverageSnapshot snapshot(
            List<AgentOpsEvaluationRun> runs,
            Map<UUID, Set<UUID>> activeScenariosByPackage,
            Map<UUID, Set<UUID>> coveredScenariosByRun
    ) {
        List<RunCoverage> runCoverages = runs.stream()
                .map(run -> runCoverage(run, activeScenariosByPackage, coveredScenariosByRun))
                .flatMap(Optional::stream)
                .toList();
        if (runCoverages.isEmpty()) {
            return CoverageSnapshot.empty();
        }
        Map<String, BigDecimal> byLevel = runCoverages.stream()
                .filter(coverage -> coverage.agentLevel() != null && !coverage.agentLevel().isBlank())
                .collect(Collectors.groupingBy(
                        coverage -> normalizeLevel(coverage.agentLevel()),
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(Collectors.toList(), this::averageCoverage)
                ));
        Map<String, BigDecimal> byAgent = runCoverages.stream()
                .filter(coverage -> coverage.agentName() != null && !coverage.agentName().isBlank())
                .collect(Collectors.groupingBy(
                        coverage -> agentKey(coverage.agentName()),
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(Collectors.toList(), this::averageCoverage)
                ));
        return new CoverageSnapshot(averageCoverage(runCoverages), byLevel, byAgent, true, runCoverages);
    }

    private Optional<RunCoverage> runCoverage(
            AgentOpsEvaluationRun run,
            Map<UUID, Set<UUID>> activeScenariosByPackage,
            Map<UUID, Set<UUID>> coveredScenariosByRun
    ) {
        Set<UUID> activeScenarios = activeScenariosByPackage.get(run.getPackageId());
        if (activeScenarios == null || activeScenarios.isEmpty()) {
            return Optional.empty();
        }
        Set<UUID> coveredScenarios = Optional.ofNullable(coveredScenariosByRun.get(run.getId())).orElse(Set.of());
        long covered = coveredScenarios.stream()
                .filter(activeScenarios::contains)
                .count();
        return Optional.of(new RunCoverage(
                run.getAgentName(),
                run.getAgentLevel(),
                firstNonNull(run.getCompletedAt(), run.getStartedAt(), run.getCreatedAt(), run.getUpdatedAt()),
                percent(covered, activeScenarios.size())
        ));
    }

    private BigDecimal averageCoverage(Collection<RunCoverage> coverages) {
        BigDecimal total = coverages.stream()
                .map(RunCoverage::coveragePercent)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long count = coverages.stream().map(RunCoverage::coveragePercent).filter(Objects::nonNull).count();
        if (count == 0) {
            return null;
        }
        return total.divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return "UNKNOWN";
        }
        String normalized = level.trim().toUpperCase(Locale.ROOT).replace("LEVEL_", "L");
        for (String knownLevel : List.of("L6", "L5", "L4", "L3", "L2")) {
            if (knownLevel.equals(normalized) || normalized.contains(knownLevel)) {
                return knownLevel;
            }
        }
        return normalized;
    }

    private String agentKey(String agentName) {
        return agentName == null ? "" : agentName.trim().toLowerCase(Locale.ROOT);
    }

    public record CoverageSnapshot(
            BigDecimal overallCoverage,
            Map<String, BigDecimal> coverageByLevel,
            Map<String, BigDecimal> coverageByAgent,
            boolean hasCoverageData,
            List<RunCoverage> runCoverages
    ) {
        static CoverageSnapshot empty() {
            return new CoverageSnapshot(null, Map.of(), Map.of(), false, List.of());
        }
    }

    public record RunCoverage(
            String agentName,
            String agentLevel,
            OffsetDateTime measuredAt,
            BigDecimal coveragePercent
    ) {
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        if (values == null) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
