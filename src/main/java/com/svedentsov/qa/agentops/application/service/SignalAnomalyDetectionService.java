package com.svedentsov.qa.agentops.application.service;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class SignalAnomalyDetectionService {

    private static final int DEFAULT_MIN_SAMPLE_COUNT = 5;
    private static final double DEFAULT_WARNING_Z = 2.0d;
    private static final double DEFAULT_CRITICAL_Z = 3.0d;
    private static final double DEFAULT_EWMA_ALPHA = 0.35d;

    public SignalDetectionResult detect(
            String signalCode,
            String displayName,
            String unit,
            String direction,
            List<SignalSample> currentSamples,
            List<SignalSample> baselineSamples
    ) {
        DetectionConfig config = DetectionConfig.defaults();
        List<SignalSample> current = sortedNumeric(currentSamples);
        List<SignalSample> baseline = sortedNumeric(baselineSamples);
        List<BigDecimal> baselineValues = baseline.stream()
                .map(SignalSample::value)
                .filter(Objects::nonNull)
                .toList();
        if (baselineValues.size() < config.minimumSampleCount()) {
            baselineValues = current.stream()
                    .map(SignalSample::value)
                    .filter(Objects::nonNull)
                    .toList();
        }
        if (current.isEmpty() || baselineValues.size() < config.minimumSampleCount()) {
            return insufficient(signalCode, displayName, unit, direction, current, baseline, config);
        }

        Stats stats = stats(baselineValues);
        double stddev = stats.stddev() <= 0.000001d ? 0.000001d : stats.stddev();
        double ewma = stats.mean();
        List<SignalPoint> points = new ArrayList<>();
        for (SignalSample sample : current) {
            double value = sample.value().doubleValue();
            ewma = config.ewmaAlpha() * value + (1 - config.ewmaAlpha()) * ewma;
            double signedZ = (value - stats.mean()) / stddev;
            double degradationZ = degradationZ(signedZ, direction);
            double driftScore = (ewma - stats.mean()) / stddev;
            String severity = severity(degradationZ, Math.abs(degradationZ(driftScore, direction)), config);
            boolean anomalous = !"none".equals(severity);
            points.add(new SignalPoint(
                    sample.timestamp(),
                    sample.value(),
                    bd(stats.expectedMin()),
                    bd(stats.expectedMax()),
                    bd(signedZ),
                    bd(driftScore),
                    severity,
                    anomalous,
                    sample.runId()
            ));
        }

        List<AnomalyWindow> windows = windows(points, direction);
        SignalPoint latest = points.get(points.size() - 1);
        String status = status(points, windows);
        String severity = highestSeverity(points, latest.driftScore(), direction);
        return new SignalDetectionResult(
                signalCode,
                displayName,
                unit,
                normalizeDirection(direction),
                latest.value(),
                bd(stats.mean()),
                bd(stats.expectedMin()),
                bd(stats.expectedMax()),
                latest.zScore(),
                latest.driftScore(),
                severity,
                status,
                current.size(),
                baselineValues.size(),
                points,
                windows,
                config,
                "ok"
        );
    }

    private SignalDetectionResult insufficient(
            String signalCode,
            String displayName,
            String unit,
            String direction,
            List<SignalSample> current,
            List<SignalSample> baseline,
            DetectionConfig config
    ) {
        BigDecimal latest = current.isEmpty() ? null : current.get(current.size() - 1).value();
        List<SignalPoint> points = current.stream()
                .map(sample -> new SignalPoint(
                        sample.timestamp(),
                        sample.value(),
                        null,
                        null,
                        null,
                        null,
                        "none",
                        false,
                        sample.runId()
                ))
                .toList();
        return new SignalDetectionResult(
                signalCode,
                displayName,
                unit,
                normalizeDirection(direction),
                latest,
                null,
                null,
                null,
                null,
                null,
                "none",
                "insufficient_data",
                current.size(),
                baseline.size(),
                points,
                List.of(),
                config,
                "insufficient_data"
        );
    }

    private List<SignalSample> sortedNumeric(List<SignalSample> samples) {
        return safeList(samples).stream()
                .filter(sample -> sample != null && sample.value() != null)
                .sorted(Comparator.comparing(SignalSample::timestamp, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private Stats stats(List<BigDecimal> values) {
        double mean = values.stream()
                .mapToDouble(BigDecimal::doubleValue)
                .average()
                .orElse(0.0d);
        double variance = values.stream()
                .mapToDouble(value -> Math.pow(value.doubleValue() - mean, 2))
                .average()
                .orElse(0.0d);
        double stddev = Math.sqrt(variance);
        return new Stats(mean, stddev, mean - (DEFAULT_WARNING_Z * stddev), mean + (DEFAULT_WARNING_Z * stddev));
    }

    private double degradationZ(double signedZ, String direction) {
        return "higher_is_better".equals(normalizeDirection(direction)) ? -signedZ : signedZ;
    }

    private String severity(double degradationZ, double driftZ, DetectionConfig config) {
        if (degradationZ >= config.zScoreCriticalThreshold()) {
            return "critical";
        }
        if (degradationZ >= config.zScoreWarningThreshold()) {
            return "high";
        }
        if (driftZ >= 1.5d) {
            return "medium";
        }
        if (degradationZ >= 1.0d) {
            return "low";
        }
        return "none";
    }

    private List<AnomalyWindow> windows(List<SignalPoint> points, String direction) {
        List<AnomalyWindow> windows = new ArrayList<>();
        List<SignalPoint> buffer = new ArrayList<>();
        for (SignalPoint point : points) {
            if (point.anomalous()) {
                buffer.add(point);
            } else {
                flushWindow(windows, buffer, false, direction);
            }
        }
        flushWindow(windows, buffer, true, direction);
        return windows;
    }

    private void flushWindow(List<AnomalyWindow> windows, List<SignalPoint> buffer, boolean active, String direction) {
        if (buffer.isEmpty()) {
            return;
        }
        SignalPoint peak = buffer.stream()
                .max(Comparator.comparing(point -> Math.abs(degradationZ(
                        point.zScore() == null ? 0.0d : point.zScore().doubleValue(),
                        direction
                ))))
                .orElse(buffer.get(buffer.size() - 1));
        windows.add(new AnomalyWindow(
                buffer.get(0).timestamp(),
                buffer.get(buffer.size() - 1).timestamp(),
                peak.value(),
                peak.zScore(),
                highestSeverity(buffer, null, direction),
                active ? "active" : "resolved",
                buffer.size()
        ));
        buffer.clear();
    }

    private String status(List<SignalPoint> points, List<AnomalyWindow> windows) {
        if (points.isEmpty()) {
            return "no_data";
        }
        if (windows.stream().anyMatch(window -> "active".equals(window.status()))) {
            return "active";
        }
        if (!windows.isEmpty()) {
            return "resolved";
        }
        if (points.stream().anyMatch(point -> "medium".equals(point.severity()))) {
            return "watching";
        }
        return "normal";
    }

    private String highestSeverity(List<SignalPoint> points, BigDecimal latestDriftScore, String direction) {
        String highest = points.stream()
                .map(SignalPoint::severity)
                .max(Comparator.comparingInt(this::severityRank))
                .orElse("none");
        if ("none".equals(highest) && latestDriftScore != null
                && Math.abs(degradationZ(latestDriftScore.doubleValue(), direction)) >= 1.5d) {
            return "medium";
        }
        return highest;
    }

    private int severityRank(String severity) {
        return switch (normalize(severity)) {
            case "critical" -> 4;
            case "high" -> 3;
            case "medium" -> 2;
            case "low" -> 1;
            default -> 0;
        };
    }

    private BigDecimal bd(double value) {
        if (!Double.isFinite(value)) {
            return null;
        }
        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }

    private String normalizeDirection(String direction) {
        String normalized = normalize(direction);
        return normalized.isBlank() ? "lower_is_better" : normalized;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private List<SignalSample> safeList(List<SignalSample> samples) {
        return samples == null ? List.of() : samples;
    }

    public record SignalSample(
            OffsetDateTime timestamp,
            BigDecimal value,
            java.util.UUID runId
    ) {
    }

    public record SignalPoint(
            OffsetDateTime timestamp,
            BigDecimal value,
            BigDecimal expectedMin,
            BigDecimal expectedMax,
            BigDecimal zScore,
            BigDecimal driftScore,
            String severity,
            boolean anomalous,
            java.util.UUID runId
    ) {
    }

    public record AnomalyWindow(
            OffsetDateTime startedAt,
            OffsetDateTime endedAt,
            BigDecimal peakValue,
            BigDecimal zScore,
            String severity,
            String status,
            long sampleCount
    ) {
    }

    public record SignalDetectionResult(
            String signalCode,
            String displayName,
            String unit,
            String direction,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            BigDecimal expectedMin,
            BigDecimal expectedMax,
            BigDecimal zScore,
            BigDecimal driftScore,
            String severity,
            String status,
            long sampleCount,
            long baselineSampleCount,
            List<SignalPoint> points,
            List<AnomalyWindow> windows,
            DetectionConfig config,
            String dataStatus
    ) {
    }

    public record DetectionConfig(
            int minimumSampleCount,
            double zScoreWarningThreshold,
            double zScoreCriticalThreshold,
            double ewmaAlpha
    ) {

        public static DetectionConfig defaults() {
            return new DetectionConfig(
                    DEFAULT_MIN_SAMPLE_COUNT,
                    DEFAULT_WARNING_Z,
                    DEFAULT_CRITICAL_Z,
                    DEFAULT_EWMA_ALPHA
            );
        }
    }

    private record Stats(
            double mean,
            double stddev,
            double expectedMin,
            double expectedMax
    ) {
    }
}
