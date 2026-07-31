package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistryPort.StoredCalibrationReport;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Backend-owned calibration authority with exact profile matching and aging.
 */
@Component
public final class PushSemanticCalibrationRegistry {

    public static final String VERSION =
            "push-semantic-calibration-registry-v1";
    public static final Duration MAX_PROFILE_AGE = Duration.ofDays(90);

    private final PushSemanticCalibrationRegistryPort reports;
    private final Clock clock;

    @Autowired
    public PushSemanticCalibrationRegistry(
            PushSemanticCalibrationRegistryPort reports
    ) {
        this(reports, Clock.systemUTC());
    }

    PushSemanticCalibrationRegistry(
            PushSemanticCalibrationRegistryPort reports,
            Clock clock
    ) {
        this.reports = Objects.requireNonNull(reports, "reports");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<StoredCalibrationReport> publish(
            CalibrationReport report
    ) {
        CalibrationReport required = Objects.requireNonNull(
                report,
                "report"
        );
        StoredCalibrationReport candidate =
                new StoredCalibrationReport(
                        required,
                        required.evaluatedAt().plus(MAX_PROFILE_AGE)
                );
        return reports.putIfAbsent(candidate)
                .map(stored -> {
                    if (!stored.equals(candidate)) {
                        throw new IllegalStateException(
                                "calibration report digest collision"
                        );
                    }
                    return stored;
                });
    }

    public Mono<RegistryDecision> resolve(
            CalibrationProfileKey profile
    ) {
        CalibrationProfileKey required = Objects.requireNonNull(
                profile,
                "profile"
        );
        Instant now = clock.instant();
        return reports.findLatest(required)
                .map(stored -> decision(required, stored, now))
                .defaultIfEmpty(missing(required));
    }

    public Mono<BundleDecision> resolveAll(
            List<CalibrationProfileKey> profiles
    ) {
        List<CalibrationProfileKey> required = List.copyOf(
                Objects.requireNonNull(profiles, "profiles")
        );
        if (required.size() != SemanticTaskType.values().length
                || required.stream()
                .map(CalibrationProfileKey::taskType)
                .distinct().count() != SemanticTaskType.values().length
                || required.stream()
                .map(CalibrationProfileKey::profileVersion)
                .distinct().count() != 1) {
            return Mono.error(new IllegalArgumentException(
                    "calibration bundle requires one exact profile per task"
            ));
        }
        return reactor.core.publisher.Flux.fromIterable(required)
                .concatMap(this::resolve)
                .collectList()
                .map(PushSemanticCalibrationRegistry::bundle);
    }

    private static RegistryDecision decision(
            CalibrationProfileKey profile,
            StoredCalibrationReport stored,
            Instant now
    ) {
        CalibrationReport report = stored.report();
        if (!now.isBefore(stored.expiresAt())) {
            return new RegistryDecision(
                    profile,
                    receipt(
                            profile,
                            CalibrationStatus.UNCALIBRATED,
                            null
                    ),
                    GatingMode.ADVISORY_ONLY,
                    DecisionReason.EXPIRED,
                    report.reportDigest(),
                    report.evaluatedAt(),
                    stored.expiresAt()
            );
        }
        DecisionReason reason = switch (report.status()) {
            case CALIBRATED -> DecisionReason.CURRENT;
            case DEGRADED -> DecisionReason.DEGRADED;
            case UNCALIBRATED -> DecisionReason.UNDERPOWERED;
            case NOT_APPLICABLE -> throw new IllegalStateException(
                    "model calibration report cannot be not-applicable"
            );
        };
        return new RegistryDecision(
                profile,
                receipt(
                        profile,
                        report.status(),
                        report.calibratedReliability()
                ),
                report.gatingMode(),
                reason,
                report.reportDigest(),
                report.evaluatedAt(),
                stored.expiresAt()
        );
    }

    private static RegistryDecision missing(
            CalibrationProfileKey profile
    ) {
        return new RegistryDecision(
                profile,
                receipt(
                        profile,
                        CalibrationStatus.UNCALIBRATED,
                        null
                ),
                GatingMode.ADVISORY_ONLY,
                DecisionReason.MISSING,
                null,
                null,
                null
        );
    }

    private static PushSemanticCalibrationReceipt receipt(
            CalibrationProfileKey profile,
            CalibrationStatus status,
            BigDecimal reliability
    ) {
        return new PushSemanticCalibrationReceipt(
                new CalibrationMetadata(
                        status,
                        reliability,
                        profile.profileVersion()
                )
        );
    }

    private static BundleDecision bundle(
            List<RegistryDecision> decisions
    ) {
        EnumMap<SemanticTaskType, RegistryDecision> byTask =
                new EnumMap<>(SemanticTaskType.class);
        for (RegistryDecision decision : decisions) {
            byTask.put(
                    decision.profile().taskType(),
                    decision
            );
        }
        CalibrationStatus status;
        if (decisions.stream().anyMatch(value ->
                value.status() == CalibrationStatus.UNCALIBRATED)) {
            status = CalibrationStatus.UNCALIBRATED;
        } else if (decisions.stream().anyMatch(value ->
                value.status() == CalibrationStatus.DEGRADED)) {
            status = CalibrationStatus.DEGRADED;
        } else {
            status = CalibrationStatus.CALIBRATED;
        }
        BigDecimal reliability = status == CalibrationStatus.UNCALIBRATED
                ? null
                : decisions.stream()
                .map(RegistryDecision::reliability)
                .filter(Objects::nonNull)
                .min(BigDecimal::compareTo)
                .orElse(null);
        String profileVersion = decisions.getFirst()
                .profile().profileVersion();
        PushSemanticCalibrationReceipt receipt =
                new PushSemanticCalibrationReceipt(
                        new CalibrationMetadata(
                                status,
                                reliability,
                                profileVersion
                        )
                );
        return new BundleDecision(
                receipt,
                status == CalibrationStatus.CALIBRATED
                        ? GatingMode.AUTOMATIC_GATE_ELIGIBLE
                        : GatingMode.ADVISORY_ONLY,
                byTask
        );
    }

    public record RegistryDecision(
            CalibrationProfileKey profile,
            PushSemanticCalibrationReceipt receipt,
            GatingMode gatingMode,
            DecisionReason reason,
            String reportDigest,
            Instant evaluatedAt,
            Instant expiresAt
    ) {

        public RegistryDecision {
            profile = Objects.requireNonNull(profile, "profile");
            receipt = Objects.requireNonNull(receipt, "receipt");
            gatingMode = Objects.requireNonNull(
                    gatingMode,
                    "gatingMode"
            );
            reason = Objects.requireNonNull(reason, "reason");
            if ((reportDigest == null) != (evaluatedAt == null)
                    || (reportDigest == null) != (expiresAt == null)) {
                throw new IllegalArgumentException(
                        "calibration report provenance is incomplete"
                );
            }
        }

        public CalibrationStatus status() {
            return receipt.metadata().calibrationStatus();
        }

        public BigDecimal reliability() {
            return receipt.metadata().calibratedReliability();
        }
    }

    public record BundleDecision(
            PushSemanticCalibrationReceipt receipt,
            GatingMode gatingMode,
            Map<SemanticTaskType, RegistryDecision> taskDecisions
    ) {

        public BundleDecision {
            receipt = Objects.requireNonNull(receipt, "receipt");
            gatingMode = Objects.requireNonNull(
                    gatingMode,
                    "gatingMode"
            );
            taskDecisions = Map.copyOf(taskDecisions);
            if (taskDecisions.size()
                    != SemanticTaskType.values().length) {
                throw new IllegalArgumentException(
                        "calibration bundle task coverage is incomplete"
                );
            }
        }
    }

    public enum DecisionReason {
        CURRENT,
        MISSING,
        EXPIRED,
        DEGRADED,
        UNDERPOWERED
    }
}
