package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.aiagenttesting.application.service.AgentTestbenchService;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingOverviewDtos.AgentSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingOverviewDtos.AnalyticsSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingOverviewDtos.OverviewDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingOverviewDtos.RunSummaryDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingOverviewDtos.TrendPointDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class AiAgentTestingOverviewService {

    private static final int DEFAULT_LIMIT = 12;
    private static final int MAX_LIMIT = 50;
    private static final DateTimeFormatter TREND_LABEL_FORMAT = DateTimeFormatter.ofPattern("dd.MM");

    private final AgentRegistryService agentRegistryService;
    private final AgentExecutionHistoryService historyService;
    private final AgentTestbenchService testbenchService;

    public Mono<OverviewDto> getOverview(int limit) {
        int normalizedLimit = normalizeLimit(limit);
        List<AgentDefinition> agents = new ArrayList<>(agentRegistryService.getAllAgents());

        Mono<List<AgentExecutionHistory>> historyRuns = historyService.getRecentExecutions(0, normalizedLimit)
                .collectList()
                .onErrorResume(error -> {
                    log.warn("AI Agent Testing overview: execution history is unavailable: {}", error.getMessage());
                    return Mono.just(List.of());
                });

        Mono<List<TestbenchRunDto>> testbenchRuns = testbenchService.getRuns(null, null, normalizedLimit)
                .collectList()
                .onErrorResume(error -> {
                    log.warn("AI Agent Testing overview: testbench runs are unavailable: {}", error.getMessage());
                    return Mono.just(List.of());
                });

        return Mono.zip(historyRuns, testbenchRuns)
                .map(tuple -> buildOverview(agents, tuple.getT1(), tuple.getT2(), normalizedLimit));
    }

    private OverviewDto buildOverview(
            List<AgentDefinition> agents,
            List<AgentExecutionHistory> historyRuns,
            List<TestbenchRunDto> testbenchRuns,
            int limit
    ) {
        List<UnifiedRun> runs = new ArrayList<>();
        historyRuns.stream().map(this::fromHistoryRun).forEach(runs::add);
        testbenchRuns.stream().map(this::fromTestbenchRun).forEach(runs::add);

        List<UnifiedRun> recentRuns = runs.stream()
                .sorted(this::compareStartedAtDesc)
                .limit(limit)
                .toList();

        Map<String, List<UnifiedRun>> runsByAgent = runs.stream()
                .filter(run -> run.agentName() != null)
                .collect(Collectors.groupingBy(UnifiedRun::agentName));

        List<AgentSummaryDto> agentSummaries = agents.stream()
                .map(agent -> toAgentSummary(agent, runsByAgent.getOrDefault(agent.name(), List.of())))
                .toList();

        return new OverviewDto(
                agentSummaries,
                recentRuns.stream().map(UnifiedRun::toDto).toList(),
                toAnalytics(agents.size(), runs),
                toTrend(recentRuns),
                OffsetDateTime.now()
        );
    }

    private AgentSummaryDto toAgentSummary(AgentDefinition agent, List<UnifiedRun> runs) {
        Optional<UnifiedRun> latestRun = runs.stream()
                .filter(run -> run.startedAt() != null)
                .max(Comparator.comparing(UnifiedRun::startedAt));
        long completedRuns = runs.stream().filter(run -> run.isPassed() || run.isFailed()).count();
        long passedRuns = runs.stream().filter(UnifiedRun::isPassed).count();
        AgentCategory category = agent.category();

        return new AgentSummaryDto(
                agent.name(),
                titleFromName(agent.name()),
                agent.description(),
                agent.level().name(),
                category != null ? category.name() : null,
                category != null ? category.getDisplayName() : "Без категории",
                latestRun.map(UnifiedRun::status).orElse("READY"),
                latestRun.map(UnifiedRun::startedAt).orElse(null),
                runs.size(),
                completedRuns > 0 ? roundOne(passedRuns * 100.0 / completedRuns) : null
        );
    }

    private AnalyticsSummaryDto toAnalytics(long agentsCount, List<UnifiedRun> runs) {
        long passedRuns = runs.stream().filter(UnifiedRun::isPassed).count();
        long failedRuns = runs.stream().filter(UnifiedRun::isFailed).count();
        long runningRuns = runs.stream().filter(UnifiedRun::isRunning).count();
        long testbenchRuns = runs.stream().filter(run -> "testbench".equals(run.source())).count();
        long completedRuns = passedRuns + failedRuns;
        double successRate = completedRuns > 0 ? passedRuns * 100.0 / completedRuns : 0.0;

        List<UnifiedRun> datedRuns = runs.stream()
                .filter(run -> run.startedAt() != null)
                .sorted(this::compareStartedAtDesc)
                .toList();
        int split = Math.max(1, datedRuns.size() / 2);
        List<UnifiedRun> current = datedRuns.subList(0, Math.min(split, datedRuns.size()));
        List<UnifiedRun> previous = datedRuns.size() > split ? datedRuns.subList(split, datedRuns.size()) : List.of();

        return new AnalyticsSummaryDto(
                agentsCount,
                runs.size(),
                passedRuns,
                failedRuns,
                runningRuns,
                testbenchRuns,
                roundOne(successRate),
                roundOne(successRate(current) - successRate(previous)),
                roundTwo(avgDurationSeconds(runs)),
                roundTwo(avgDurationSeconds(current) - avgDurationSeconds(previous))
        );
    }

    private List<TrendPointDto> toTrend(List<UnifiedRun> recentRuns) {
        List<UnifiedRun> chronological = recentRuns.stream()
                .sorted(this::compareStartedAtAsc)
                .toList();
        if (chronological.isEmpty()) {
            return List.of();
        }
        return chronological.stream()
                .map(run -> new TrendPointDto(
                        run.startedAt() != null ? run.startedAt().format(TREND_LABEL_FORMAT) : "прогон",
                        run.isPassed() ? 100.0 : run.isFailed() ? 0.0 : 50.0
                ))
                .toList();
    }

    private UnifiedRun fromHistoryRun(AgentExecutionHistory run) {
        String normalizedStatus = "UNKNOWN";
        if (run.getStatus() == AgentExecutionHistory.Status.SUCCESS) {
            normalizedStatus = "PASSED";
        } else if (run.getStatus() == AgentExecutionHistory.Status.FAILURE) {
            normalizedStatus = "FAILED";
        } else if (run.getStatus() == AgentExecutionHistory.Status.RUNNING) {
            normalizedStatus = "RUNNING";
        }
        return new UnifiedRun(
                run.getId() != null ? run.getId().toString() : null,
                run.getAgentName(),
                firstNonBlank(run.getSummary(), run.getPipelineName(), "Выполнение агента"),
                normalizedStatus,
                normalizedStatus,
                run.getDurationMs(),
                run.getStartedAt(),
                run.getCompletedAt(),
                "history"
        );
    }

    private UnifiedRun fromTestbenchRun(TestbenchRunDto run) {
        String status = normalizeTestbenchStatus(run.status(), run.verdict());
        return new UnifiedRun(
                run.runId() != null ? run.runId().toString() : null,
                run.agentName(),
                firstNonBlank(run.currentStage(), "Проверка сценария"),
                status,
                firstNonBlank(run.verdict(), status),
                durationMs(run),
                run.startedAt(),
                run.completedAt(),
                "testbench"
        );
    }

    private String normalizeTestbenchStatus(String status, String verdict) {
        String normalizedStatus = normalize(status);
        String normalizedVerdict = normalize(verdict);
        if ("PASS".equals(normalizedVerdict)) {
            return "PASSED";
        }
        if ("FAIL".equals(normalizedVerdict)) {
            return "FAILED";
        }
        if ("WARNING".equals(normalizedVerdict) || "WARN".equals(normalizedVerdict)) {
            return "PASSED";
        }
        if ("FAILED".equals(normalizedStatus) || "CANCELLED".equals(normalizedStatus)) {
            return "FAILED";
        }
        if ("RUNNING".equals(normalizedStatus) || "QUEUED".equals(normalizedStatus)) {
            return "RUNNING";
        }
        if ("COMPLETED".equals(normalizedStatus)) {
            return "PASSED";
        }
        return firstNonBlank(normalizedStatus, "UNKNOWN");
    }

    private Long durationMs(TestbenchRunDto run) {
        Object metricDuration = run.metrics() != null ? run.metrics().get("durationMs") : null;
        if (metricDuration instanceof Number number) {
            return number.longValue();
        }
        if (run.startedAt() != null && run.completedAt() != null) {
            return Duration.between(run.startedAt(), run.completedAt()).toMillis();
        }
        return null;
    }

    private int compareStartedAtDesc(UnifiedRun left, UnifiedRun right) {
        return compareOffsetDateTimeDesc(left.startedAt(), right.startedAt());
    }

    private int compareStartedAtAsc(UnifiedRun left, UnifiedRun right) {
        return -compareOffsetDateTimeDesc(left.startedAt(), right.startedAt());
    }

    private int compareOffsetDateTimeDesc(OffsetDateTime left, OffsetDateTime right) {
        if (left == null && right == null) {
            return 0;
        }
        if (left == null) {
            return 1;
        }
        if (right == null) {
            return -1;
        }
        return right.compareTo(left);
    }

    private double successRate(List<UnifiedRun> runs) {
        long passed = runs.stream().filter(UnifiedRun::isPassed).count();
        long failed = runs.stream().filter(UnifiedRun::isFailed).count();
        long completed = passed + failed;
        return completed > 0 ? passed * 100.0 / completed : 0.0;
    }

    private double avgDurationSeconds(List<UnifiedRun> runs) {
        return runs.stream()
                .map(UnifiedRun::durationMs)
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .average()
                .orElse(0.0) / 1000.0;
    }

    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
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

    private double roundOne(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double roundTwo(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record UnifiedRun(
            String id,
            String agentName,
            String title,
            String status,
            String verdict,
            Long durationMs,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            String source
    ) {
        boolean isPassed() {
            return "PASSED".equals(status);
        }

        boolean isFailed() {
            return "FAILED".equals(status);
        }

        boolean isRunning() {
            return "RUNNING".equals(status);
        }

        RunSummaryDto toDto() {
            return new RunSummaryDto(id, agentName, title, status, verdict, durationMs, startedAt, completedAt, source);
        }
    }
}
