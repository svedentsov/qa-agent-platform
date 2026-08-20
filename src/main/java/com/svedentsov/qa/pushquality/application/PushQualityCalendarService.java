package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendPoint;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Anomaly;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.AppliedFilters;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarMetric;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarRequest;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Capabilities;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Counts;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Day;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.MetricBand;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.MetricDefinition;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.MetricValue;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.RunScope;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Series;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.SeriesPoint;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Signal;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.WeekdaySummary;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.Window;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE;
import static com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.ANOMALY_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CONTRACT_VERSION;

/**
 * Builds one coherent, project-scoped read model for the quality calendar.
 */
@Service
public final class PushQualityCalendarService {

    private static final int MAX_HISTORY_PAGES = 10;
    private static final int DECIMAL_SCALE = 4;
    private static final Set<String> ACTIVE_STATUSES = Set.of(
        "UPLOADED",
        "VALIDATING",
        "EVALUATING",
        "AGGREGATING"
    );
    private static final Set<String> FAILED_STATUSES = Set.of(
        "FAILED",
        "CANCELLED"
    );

    private final PushProjectScopeAuthorizer authorizer;
    private final PushEvaluationQueryPort evaluations;
    private final PushMetricQueryService metrics;
    private final Clock clock;

    public PushQualityCalendarService(
        PushProjectScopeAuthorizer authorizer,
        PushEvaluationQueryPort evaluations,
        PushMetricQueryService metrics,
        Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<CalendarResponse> calendar(
        UUID projectId,
        CalendarRequest request
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(request, "request");
        ZoneId zone = zone(request.timeZone());
        Instant generatedAt = clock.instant();
        LocalDate toDate = generatedAt.atZone(zone).toLocalDate();
        LocalDate fromDate = toDate.minusDays(request.windowDays() - 1L);
        Instant from = fromDate.atStartOfDay(zone).toInstant();
        Instant to = generatedAt;

        Mono<HistorySlice> history = history(projectId);
        Mono<Series> series = series(
            projectId,
            request.metric(),
            from,
            to
        );

        return authorizer.requireProjectAccess(projectId)
            .then(Mono.zip(history, series))
            .map(tuple -> response(
                projectId,
                request,
                zone,
                fromDate,
                toDate,
                generatedAt,
                tuple.getT1(),
                tuple.getT2()
            ));
    }

    private Mono<HistorySlice> history(UUID projectId) {
        return evaluations.findHistory(
                projectId,
                0,
                HISTORY_MAX_PAGE_SIZE,
                V1.name()
            )
            .flatMap(first -> {
                int pageCount = (int) Math.min(
                    first.totalPages(),
                    MAX_HISTORY_PAGES
                );
                if (pageCount <= 1) {
                    return Mono.just(new HistorySlice(
                        first.items(),
                        first.totalPages() > MAX_HISTORY_PAGES
                    ));
                }
                return Flux.range(1, pageCount - 1)
                    .concatMap(page -> evaluations.findHistory(
                        projectId,
                        page,
                        HISTORY_MAX_PAGE_SIZE,
                        V1.name()
                    ))
                    .map(RunHistoryPage::items)
                    .collectList()
                    .map(pages -> {
                        List<RunHistoryItem> items = new ArrayList<>(
                            first.items()
                        );
                        pages.forEach(items::addAll);
                        return new HistorySlice(
                            items,
                            first.totalPages() > MAX_HISTORY_PAGES
                        );
                    });
            });
    }

    private Mono<Series> series(
        UUID projectId,
        CalendarMetric metric,
        Instant from,
        Instant to
    ) {
        return switch (metric) {
            case OVERALL_SCORE -> metricTrend(
                projectId,
                "batch_quality_score",
                from,
                to,
                metric
            );
            case NEAR_DUPLICATE_RATE -> metricTrend(
                projectId,
                "near_duplicate_rate",
                from,
                to,
                metric
            );
            case REVIEW_BLOCK_RATE -> Mono.zip(
                trends(projectId, "review_rows", from, to),
                trends(projectId, "blocked_rows", from, to),
                trends(projectId, "total_rows", from, to)
            ).map(tuple -> reviewBlockSeries(
                tuple.getT1(),
                tuple.getT2(),
                tuple.getT3()
            ));
            case EXECUTION_COMPLETENESS -> trends(
                projectId,
                "batch_quality_score",
                from,
                to
            ).map(response -> metadataSeries(response, metric));
        };
    }

    private Mono<Series> metricTrend(
        UUID projectId,
        String metricKey,
        Instant from,
        Instant to,
        CalendarMetric calendarMetric
    ) {
        return trends(projectId, metricKey, from, to)
            .map(response -> valueSeries(response, calendarMetric));
    }

    private Mono<TrendResponse> trends(
        UUID projectId,
        String metricKey,
        Instant from,
        Instant to
    ) {
        return metrics.trends(
            projectId,
            metricKey,
            null,
            from,
            to,
            V1
        );
    }

    private static Series valueSeries(
        TrendResponse response,
        CalendarMetric calendarMetric
    ) {
        MetricDefinition definition = definition(calendarMetric);
        Map<UUID, SeriesPoint> points = response.points().stream()
            .collect(Collectors.toMap(
                TrendPoint::runId,
                point -> new SeriesPoint(
                    point.runId(),
                    point.occurredAt(),
                    point.segment(),
                    point.populationFingerprint(),
                    metricValue(
                        point.metric(),
                        definition,
                        calendarMetric == CalendarMetric.NEAR_DUPLICATE_RATE
                    )
                ),
                (left, right) -> right,
                LinkedHashMap::new
            ));
        return new Series(points, definition);
    }

    private static Series metadataSeries(
        TrendResponse response,
        CalendarMetric calendarMetric
    ) {
        MetricDefinition definition = definition(calendarMetric);
        Map<UUID, SeriesPoint> points = response.points().stream()
            .collect(Collectors.toMap(
                TrendPoint::runId,
                point -> new SeriesPoint(
                    point.runId(),
                    point.occurredAt(),
                    point.segment(),
                    point.populationFingerprint(),
                    MetricValue.empty("VALUE_FROM_HISTORY")
                ),
                (left, right) -> right,
                LinkedHashMap::new
            ));
        return new Series(points, definition);
    }

    private static Series reviewBlockSeries(
        TrendResponse reviews,
        TrendResponse blocks,
        TrendResponse totals
    ) {
        MetricDefinition definition = definition(
            CalendarMetric.REVIEW_BLOCK_RATE
        );
        Map<UUID, TrendPoint> reviewByRun = index(reviews);
        Map<UUID, TrendPoint> blockByRun = index(blocks);
        Map<UUID, SeriesPoint> points = new LinkedHashMap<>();
        for (TrendPoint totalPoint : totals.points()) {
            TrendPoint reviewPoint = reviewByRun.get(totalPoint.runId());
            TrendPoint blockPoint = blockByRun.get(totalPoint.runId());
            MetricValue value = combinedRate(
                reviewPoint == null ? null : reviewPoint.metric(),
                blockPoint == null ? null : blockPoint.metric(),
                totalPoint.metric(),
                definition
            );
            points.put(totalPoint.runId(), new SeriesPoint(
                totalPoint.runId(),
                totalPoint.occurredAt(),
                totalPoint.segment(),
                totalPoint.populationFingerprint(),
                value
            ));
        }
        return new Series(points, definition);
    }

    private static Map<UUID, TrendPoint> index(TrendResponse response) {
        return response.points().stream().collect(Collectors.toMap(
            TrendPoint::runId,
            Function.identity(),
            (left, right) -> right
        ));
    }

    private static MetricValue combinedRate(
        MetricResult reviews,
        MetricResult blocks,
        MetricResult totals,
        MetricDefinition definition
    ) {
        BigDecimal review = scalar(reviews);
        BigDecimal block = scalar(blocks);
        BigDecimal total = scalar(totals);
        if (review == null || block == null || total == null) {
            return MetricValue.empty("METRIC_NOT_AVAILABLE");
        }
        if (total.signum() == 0) {
            return MetricValue.empty("EMPTY_POPULATION");
        }
        BigDecimal numerator = review.add(block);
        BigDecimal value = numerator
            .multiply(BigDecimal.valueOf(100))
            .divide(total, DECIMAL_SCALE, RoundingMode.HALF_UP);
        return available(
            value,
            numerator.longValue(),
            total.longValue(),
            definition
        );
    }

    private static MetricValue metricValue(
        MetricResult metric,
        MetricDefinition definition,
        boolean ratioToPercent
    ) {
        BigDecimal value = scalar(metric);
        if (value == null) {
            String reason = metric == null
                ? "METRIC_NOT_AVAILABLE"
                : Objects.requireNonNullElse(
                metric.reasonCode(),
                "METRIC_NOT_AVAILABLE"
            );
            String status = metric == null ? "N/A" : metric.status();
            return new MetricValue(
                status,
                null,
                payloadLong(metric, "numerator"),
                payloadLong(metric, "denominator"),
                "missing",
                reason
            );
        }
        BigDecimal display = ratioToPercent
            ? value.multiply(BigDecimal.valueOf(100))
            : value;
        return available(
            display,
            payloadLong(metric, "numerator"),
            payloadLong(metric, "denominator"),
            definition
        );
    }

    private static MetricValue available(
        BigDecimal value,
        Long numerator,
        Long denominator,
        MetricDefinition definition
    ) {
        BigDecimal rounded = value.setScale(
            definition.precision(),
            RoundingMode.HALF_UP
        );
        return new MetricValue(
            "AVAILABLE",
            rounded,
            numerator,
            denominator,
            band(rounded, definition.bands()),
            null
        );
    }

    private static BigDecimal scalar(MetricResult metric) {
        if (metric == null || metric.payload() == null) {
            return null;
        }
        return decimal(metric.payload().get("value"));
    }

    private static Long payloadLong(MetricResult metric, String key) {
        if (metric == null || metric.payload() == null) {
            return null;
        }
        BigDecimal value = decimal(metric.payload().get(key));
        return value == null ? null : value.longValue();
    }

    private static BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static CalendarResponse response(
        UUID projectId,
        CalendarRequest request,
        ZoneId zone,
        LocalDate fromDate,
        LocalDate toDate,
        Instant generatedAt,
        HistorySlice history,
        Series series
    ) {
        List<RunHistoryItem> filtered = history.items().stream()
            .filter(item -> included(item, request.runScope()))
            .filter(item -> {
                LocalDate date = occurredAt(item)
                    .atZone(zone)
                    .toLocalDate();
                return !date.isBefore(fromDate) && !date.isAfter(toDate);
            })
            .sorted(Comparator.comparing(
                PushQualityCalendarService::occurredAt
            ))
            .toList();
        List<RunProjection> projections = projections(
            filtered,
            series,
            request.metric()
        );
        Map<LocalDate, List<RunProjection>> byDate = projections.stream()
            .collect(Collectors.groupingBy(
                projection -> projection.run().occurredAt()
                    .atZone(zone)
                    .toLocalDate(),
                LinkedHashMap::new,
                Collectors.toList()
            ));
        List<Day> days = fromDate.datesUntil(toDate.plusDays(1))
            .map(date -> day(date, byDate.getOrDefault(date, List.of())))
            .toList();
        List<WeekdaySummary> weekdaySummary = weekdaySummary(days);
        List<Anomaly> anomalies = anomalies(days);
        Instant watermark = filtered.stream()
            .map(RunHistoryItem::updatedAt)
            .max(Comparator.naturalOrder())
            .orElse(generatedAt);
        String token = snapshotToken(
            projectId,
            request,
            fromDate,
            toDate,
            watermark,
            projections
        );
        int activeRuns = (int) projections.stream()
            .filter(projection -> ACTIVE_STATUSES.contains(
                projection.run().status()
            ))
            .count();
        List<String> completenessReasons = history.partial()
            ? List.of("HISTORY_PAGE_LIMIT")
            : List.of();
        return new CalendarResponse(
            CONTRACT_VERSION,
            ANOMALY_POLICY_VERSION,
            token,
            projectId,
            generatedAt,
            watermark,
            new Window(
                fromDate,
                toDate,
                zone.getId(),
                DayOfWeek.MONDAY.name()
            ),
            new AppliedFilters(
                request.runScope().name().toLowerCase(Locale.ROOT),
                request.metric().id()
            ),
            series.definition(),
            days,
            weekdaySummary,
            anomalies,
            new Counts(
                projections.size(),
                (int) days.stream().filter(day -> day.runCount() > 0).count(),
                anomalies.size(),
                activeRuns
            ),
            new Capabilities(
                false,
                false,
                false,
                false,
                java.util.Arrays.stream(CalendarMetric.values())
                    .map(CalendarMetric::id)
                    .toList()
            ),
            history.partial() ? "PARTIAL" : "COMPLETE",
            completenessReasons
        );
    }

    private static List<RunProjection> projections(
        List<RunHistoryItem> history,
        Series series,
        CalendarMetric calendarMetric
    ) {
        List<RunBase> bases = history.stream()
            .map(item -> {
                SeriesPoint point = series.points().get(item.runId());
                MetricValue metric = calendarMetric
                    == CalendarMetric.EXECUTION_COMPLETENESS
                    ? completeness(item, series.definition())
                    : point == null
                    ? fallbackMetric(item, calendarMetric, series.definition())
                    : point.metric();
                return new RunBase(item, point, metric);
            })
            .sorted(Comparator.comparing(base -> occurredAt(base.item())))
            .toList();
        Map<String, RunBase> previousBySegment = new HashMap<>();
        List<RunProjection> result = new ArrayList<>();
        for (RunBase base : bases) {
            Comparison comparison = comparison(
                base,
                previousBySegment.get(segment(base))
            );
            if (base.metric().value() != null && segment(base) != null) {
                previousBySegment.put(segment(base), base);
            }
            RunHistoryItem item = base.item();
            Run run = new Run(
                item.runId(),
                item.sourceFilename(),
                item.status().name(),
                item.runType().name(),
                occurredAt(item),
                item.totalRows(),
                item.processedRows(),
                item.completedChecks(),
                item.totalChecks(),
                item.totalScore(),
                item.verdict() == null ? null : item.verdict().name(),
                segment(base),
                base.metric(),
                comparison.delta(),
                comparison.status(),
                comparison.reasons(),
                "/api/v1/push-evaluations/" + item.runId()
            );
            result.add(new RunProjection(
                run,
                signals(run, series.definition())
            ));
        }
        return List.copyOf(result);
    }

    private static MetricValue fallbackMetric(
        RunHistoryItem item,
        CalendarMetric metric,
        MetricDefinition definition
    ) {
        if (metric == CalendarMetric.OVERALL_SCORE
            && item.totalScore() != null) {
            return available(
                BigDecimal.valueOf(item.totalScore()),
                null,
                null,
                definition
            );
        }
        return MetricValue.empty("METRIC_NOT_AVAILABLE");
    }

    private static MetricValue completeness(
        RunHistoryItem item,
        MetricDefinition definition
    ) {
        if (item.totalChecks() == 0) {
            return MetricValue.empty("NO_EXPECTED_CHECKS");
        }
        BigDecimal value = BigDecimal.valueOf(item.completedChecks())
            .multiply(BigDecimal.valueOf(100))
            .divide(
                BigDecimal.valueOf(item.totalChecks()),
                DECIMAL_SCALE,
                RoundingMode.HALF_UP
            );
        return available(
            value,
            item.completedChecks(),
            item.totalChecks(),
            definition
        );
    }

    private static Comparison comparison(
        RunBase current,
        RunBase previous
    ) {
        if (current.metric().value() == null) {
            return new Comparison(
                null,
                "NOT_AVAILABLE",
                List.of("METRIC_NOT_AVAILABLE")
            );
        }
        if (segment(current) == null) {
            return new Comparison(
                null,
                "NOT_AVAILABLE",
                List.of("UNKNOWN_SEGMENT")
            );
        }
        if (previous == null) {
            return new Comparison(
                null,
                "NO_BASELINE",
                List.of("FIRST_IN_SEGMENT")
            );
        }
        String currentPopulation = population(current);
        String previousPopulation = population(previous);
        if (currentPopulation == null
            || previousPopulation == null
            || !currentPopulation.equals(previousPopulation)) {
            return new Comparison(
                null,
                "INCOMPATIBLE",
                List.of("POPULATION_DIFFERENT")
            );
        }
        return new Comparison(
            current.metric().value().subtract(previous.metric().value()),
            "COMPARABLE",
            List.of()
        );
    }

    private static String segment(RunBase base) {
        return base.point() == null ? null : base.point().segment();
    }

    private static String population(RunBase base) {
        return base.point() == null
            ? null
            : base.point().populationFingerprint();
    }

    private static List<Signal> signals(
        Run run,
        MetricDefinition definition
    ) {
        List<Signal> result = new ArrayList<>();
        if ("FAILED".equals(run.status())) {
            result.add(signal(
                "RUN_FAILED",
                "danger",
                "Запуск завершился ошибкой"
            ));
        } else if ("CANCELLED".equals(run.status())) {
            result.add(signal(
                "RUN_CANCELLED",
                "warning",
                "Запуск отменён"
            ));
        }
        if ("BLOCK".equals(run.verdict())) {
            result.add(signal(
                "SYSTEM_BLOCK",
                "danger",
                "Аудит заблокирован"
            ));
        } else if ("REVIEW".equals(run.verdict())
            || "WARN".equals(run.verdict())) {
            result.add(signal(
                "REVIEW_REQUIRED",
                "warning",
                "Нужна проверка"
            ));
        }
        if (run.totalChecks() > 0
            && run.completedChecks() < run.totalChecks()
            && !ACTIVE_STATUSES.contains(run.status())) {
            result.add(signal(
                "EXECUTION_INCOMPLETE",
                "warning",
                "Проверки выполнены не полностью"
            ));
        }
        if (run.delta() != null && regression(
            run.delta(),
            definition
        )) {
            result.add(signal(
                "METRIC_REGRESSION",
                "warning",
                "Метрика ухудшилась"
            ));
        }
        return List.copyOf(result);
    }

    private static boolean regression(
        BigDecimal delta,
        MetricDefinition definition
    ) {
        return "HIGHER_IS_BETTER".equals(definition.direction())
            ? delta.compareTo(definition.regressionThreshold()) <= 0
            : delta.compareTo(definition.regressionThreshold()) >= 0;
    }

    private static Signal signal(
        String code,
        String severity,
        String label
    ) {
        return new Signal(code, severity, label, 1);
    }

    private static Day day(
        LocalDate date,
        List<RunProjection> projections
    ) {
        List<RunProjection> ordered = projections.stream()
            .sorted(Comparator.comparing(
                (RunProjection projection) -> projection.run().occurredAt()
            ).reversed())
            .toList();
        Run primary = ordered.stream()
            .map(RunProjection::run)
            .filter(run -> "COMPLETED".equals(run.status()))
            .filter(run -> run.metric().value() != null)
            .findFirst()
            .orElseGet(() -> ordered.isEmpty()
                ? null
                : ordered.getFirst().run());
        List<Signal> signals = mergeSignals(ordered);
        Set<String> segments = ordered.stream()
            .map(projection -> projection.run().segment())
            .filter(Objects::nonNull)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        if (segments.size() > 1) {
            List<Signal> withSegment = new ArrayList<>(signals);
            withSegment.add(new Signal(
                "SEGMENT_CHANGED",
                "informative",
                "В этот день есть разные сегменты",
                segments.size()
            ));
            signals = List.copyOf(withSegment);
        }
        return new Day(
            date,
            ordered.isEmpty() ? "NO_RUN" : "OBSERVED",
            ordered.size(),
            (int) ordered.stream().filter(projection ->
                "COMPLETED".equals(projection.run().status())).count(),
            (int) ordered.stream().filter(projection ->
                ACTIVE_STATUSES.contains(projection.run().status())).count(),
            (int) ordered.stream().filter(projection ->
                FAILED_STATUSES.contains(projection.run().status())).count(),
            segments.size(),
            primary == null ? null : primary.runId(),
            primary == null
                ? MetricValue.empty("NO_RUN")
                : primary.metric(),
            signals,
            ordered.stream().map(RunProjection::run).toList()
        );
    }

    private static List<Signal> mergeSignals(
        List<RunProjection> projections
    ) {
        Map<String, SignalAggregate> aggregates = new LinkedHashMap<>();
        projections.stream()
            .flatMap(projection -> projection.signals().stream())
            .forEach(signal -> aggregates.compute(
                signal.code(),
                (code, current) -> current == null
                    ? new SignalAggregate(
                    signal.severity(),
                    signal.label(),
                    signal.count()
                )
                    : current.increment(signal.count())
            ));
        return aggregates.entrySet().stream()
            .map(entry -> new Signal(
                entry.getKey(),
                entry.getValue().severity(),
                entry.getValue().label(),
                entry.getValue().count()
            ))
            .sorted(Comparator
                .comparingInt((Signal signal) -> severity(signal.severity()))
                .reversed()
                .thenComparing(Signal::code))
            .toList();
    }

    private static List<WeekdaySummary> weekdaySummary(List<Day> days) {
        Map<DayOfWeek, List<Day>> grouped = days.stream()
            .collect(Collectors.groupingBy(
                day -> day.date().getDayOfWeek(),
                () -> new EnumMap<>(DayOfWeek.class),
                Collectors.toList()
            ));
        List<WeekdaySummary> result = new ArrayList<>();
        for (DayOfWeek dayOfWeek : DayOfWeek.values()) {
            List<Day> values = grouped.getOrDefault(dayOfWeek, List.of());
            List<BigDecimal> metrics = values.stream()
                .map(Day::metric)
                .map(MetricValue::value)
                .filter(Objects::nonNull)
                .toList();
            BigDecimal average = metrics.isEmpty()
                ? null
                : metrics.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(
                    BigDecimal.valueOf(metrics.size()),
                    2,
                    RoundingMode.HALF_UP
                );
            result.add(new WeekdaySummary(
                dayOfWeek,
                (int) values.stream().filter(day -> day.runCount() > 0).count(),
                values.stream().mapToInt(Day::runCount).sum(),
                average,
                signalDays(values, "REVIEW_REQUIRED"),
                signalDays(values, "SYSTEM_BLOCK"),
                signalDays(values, "EXECUTION_INCOMPLETE")
            ));
        }
        return List.copyOf(result);
    }

    private static int signalDays(List<Day> days, String code) {
        return (int) days.stream()
            .filter(day -> day.signals().stream()
                .anyMatch(signal -> code.equals(signal.code())))
            .count();
    }

    private static List<Anomaly> anomalies(List<Day> days) {
        return days.stream()
            .filter(day -> day.signals().stream().anyMatch(signal ->
                severity(signal.severity()) >= severity("warning")))
            .map(day -> {
                Signal primary = day.signals().stream()
                    .max(Comparator
                        .comparingInt((Signal signal) ->
                            severity(signal.severity()))
                        .thenComparing(Signal::code))
                    .orElseThrow();
                Run run = day.runs().stream()
                    .filter(value -> value.runId().equals(day.primaryRunId()))
                    .findFirst()
                    .orElseGet(() -> day.runs().getFirst());
                return new Anomaly(
                    day.date(),
                    primary.code(),
                    primary.severity(),
                    primary.label(),
                    run.runId(),
                    run.segment(),
                    run.delta(),
                    Math.max(0, day.signals().size() - 1)
                );
            })
            .sorted(Comparator
                .comparingInt((Anomaly anomaly) ->
                    severity(anomaly.severity()))
                .reversed()
                .thenComparing(Anomaly::date, Comparator.reverseOrder()))
            .toList();
    }

    private static MetricDefinition definition(CalendarMetric metric) {
        return switch (metric) {
            case OVERALL_SCORE -> new MetricDefinition(
                metric.id(),
                metric.label(),
                metric.unit(),
                metric.direction(),
                metric.precision(),
                "Строки с рассчитанной оценкой",
                List.of(
                    band("risk", "0", "80", "0–79"),
                    band("watch", "80", "95", "80–94"),
                    band("good", "95", "99", "95–98"),
                    band("excellent", "99", null, "99–100")
                ),
                BigDecimal.valueOf(-1)
            );
            case REVIEW_BLOCK_RATE, NEAR_DUPLICATE_RATE ->
                new MetricDefinition(
                    metric.id(),
                    metric.label(),
                    metric.unit(),
                    metric.direction(),
                    metric.precision(),
                    "Eligible строки",
                    List.of(
                        band("excellent", "0", "1", "0–0,9%"),
                        band("good", "1", "3", "1–2,9%"),
                        band("watch", "3", "8", "3–7,9%"),
                        band("risk", "8", null, "≥ 8%")
                    ),
                    BigDecimal.ONE
                );
            case EXECUTION_COMPLETENESS -> new MetricDefinition(
                metric.id(),
                metric.label(),
                metric.unit(),
                metric.direction(),
                metric.precision(),
                "Выполненные / ожидаемые проверки",
                List.of(
                    band("risk", "0", "80", "0–79%"),
                    band("watch", "80", "95", "80–94%"),
                    band("good", "95", "100", "95–99%"),
                    band("excellent", "100", null, "100%")
                ),
                BigDecimal.valueOf(-1)
            );
        };
    }

    private static MetricBand band(
        String id,
        String from,
        String to,
        String label
    ) {
        return new MetricBand(
            id,
            from == null ? null : new BigDecimal(from),
            to == null ? null : new BigDecimal(to),
            label
        );
    }

    private static String band(
        BigDecimal value,
        List<MetricBand> bands
    ) {
        return bands.stream()
            .filter(candidate ->
                (candidate.fromInclusive() == null
                    || value.compareTo(candidate.fromInclusive()) >= 0)
                    && (candidate.toExclusive() == null
                    || value.compareTo(candidate.toExclusive()) < 0))
            .map(MetricBand::id)
            .findFirst()
            .orElse("missing");
    }

    private static boolean included(
        RunHistoryItem item,
        RunScope scope
    ) {
        boolean correction = "ROW_CORRECTION".equals(
            item.runType().name()
        );
        return switch (scope) {
            case BATCH -> !correction;
            case ALL -> true;
            case CORRECTIONS -> correction;
        };
    }

    private static Instant occurredAt(RunHistoryItem item) {
        return item.completedAt() == null
            ? item.updatedAt()
            : item.completedAt();
    }

    private static int severity(String value) {
        return switch (value) {
            case "danger" -> 3;
            case "warning" -> 2;
            case "informative" -> 1;
            default -> 0;
        };
    }

    private static ZoneId zone(String value) {
        try {
            return ZoneId.of(value);
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException(
                "Некорректная IANA timeZone",
                invalid
            );
        }
    }

    private static String snapshotToken(
        UUID projectId,
        CalendarRequest request,
        LocalDate from,
        LocalDate to,
        Instant watermark,
        List<RunProjection> runs
    ) {
        String material = String.join(
            "|",
            projectId.toString(),
            request.runScope().name(),
            request.metric().id(),
            request.timeZone(),
            from.toString(),
            to.toString(),
            watermark.toString(),
            Integer.toString(runs.size()),
            runs.stream()
                .map(projection -> projection.run().runId().toString())
                .collect(Collectors.joining(","))
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(material.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                "SHA-256 is unavailable",
                exception
            );
        }
    }

    private record HistorySlice(
        List<RunHistoryItem> items,
        boolean partial
    ) {

        private HistorySlice {
            items = List.copyOf(items == null ? List.of() : items);
        }
    }

    private record RunBase(
        RunHistoryItem item,
        SeriesPoint point,
        MetricValue metric
    ) {
    }

    private record Comparison(
        BigDecimal delta,
        String status,
        List<String> reasons
    ) {
    }

    private record RunProjection(
        Run run,
        List<Signal> signals
    ) {
    }

    private record SignalAggregate(
        String severity,
        String label,
        int count
    ) {

        private SignalAggregate increment(int amount) {
            return new SignalAggregate(
                severity,
                label,
                count + amount
            );
        }
    }
}
