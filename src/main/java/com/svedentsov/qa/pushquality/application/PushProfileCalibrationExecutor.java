package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort
        .ClaimedCalibrationJob;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort
        .CompleteCalibrationCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness
        .CalibrationMetrics;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness
        .CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner
        .CalibrationSmokeRun;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner
        .CalibrationTaskRun;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationAggregate;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .DiagnosticCount;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .JobStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.DEVELOPMENT_CASES;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.DEVELOPMENT_REPEATS;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.REPORT_VALIDITY;

/** Executes one claimed prompt check and persists only safe aggregates. */
@Component
public final class PushProfileCalibrationExecutor {

    private static final int MAX_DIAGNOSTIC_CODES = 32;

    private final PushProfileCalibrationPort jobs;
    private final PushProfilePromptMaterialResolver materials;
    private final PushSemanticCalibrationCorpusGenerator corpora;
    private final PushSemanticProviderCalibrationRunner runner;
    private final Clock clock;

    public PushProfileCalibrationExecutor(
            PushProfileCalibrationPort jobs,
            PushProfilePromptMaterialResolver materials,
            PushSemanticCalibrationCorpusGenerator corpora,
            PushSemanticProviderCalibrationRunner runner,
            Clock clock
    ) {
        this.jobs = Objects.requireNonNull(jobs, "jobs");
        this.materials = Objects.requireNonNull(materials, "materials");
        this.corpora = Objects.requireNonNull(corpora, "corpora");
        this.runner = Objects.requireNonNull(runner, "runner");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<CalibrationJobView> execute(
            ClaimedCalibrationJob claimed
    ) {
        CalibrationJobView job = claimed.job();
        PushSemanticCalibrationCorpus corpus = corpora.generate();
        if (!corpus.manifest().corpusVersion().equals(job.corpusVersion())
                || !corpus.manifest().manifestDigest().equals(
                job.corpusManifestDigest()
        )
                || !corpus.manifest().oracleVersion().equals(
                job.oracleVersion()
        )) {
            return fail(claimed, "CALIBRATION_CORPUS_MISMATCH");
        }
        return materials.resolve(job.projectId(), job.prompt())
                .flatMap(instruction -> job.kind() == CheckKind.ACCEPTANCE
                        ? jobs.markExposed(claimed, clock.instant())
                        .then(runner.calibrate(
                                corpus,
                                job.prompt().taskType(),
                                job.modelRuntimeFingerprint(),
                                clock.instant(),
                                instruction,
                                (task, completed, total) -> jobs.progress(
                                        claimed,
                                        completed,
                                        total,
                                        clock.instant()
                                )
                        ))
                        .flatMap(result -> completeAcceptance(
                                claimed,
                                result
                        ))
                        : runner.developmentSmoke(
                                corpus,
                                job.prompt().taskType(),
                                job.modelRuntimeFingerprint(),
                                DEVELOPMENT_CASES,
                                DEVELOPMENT_REPEATS,
                                instruction,
                                (task, completed, total) -> jobs.progress(
                                        claimed,
                                        completed,
                                        total,
                                        clock.instant()
                                )
                        ).flatMap(result -> completeDevelopment(
                                claimed,
                                result
                        )))
                .onErrorResume(error -> fail(
                        claimed,
                        executionFailureCode(error)
                ));
    }

    private Mono<CalibrationJobView> completeDevelopment(
            ClaimedCalibrationJob claimed,
            CalibrationSmokeRun result
    ) {
        CalibrationAggregate aggregate = developmentAggregate(result);
        boolean passed = result.failures().isEmpty()
                && aggregate.firstAttemptSchemaSuccess()
                .compareTo(BigDecimal.ONE) == 0
                && aggregate.timeoutRate().signum() == 0
                && aggregate.runtimeUnavailableRate().signum() == 0;
        Instant completedAt = clock.instant();
        return jobs.complete(new CompleteCalibrationCommand(
                claimed,
                passed ? JobStatus.PASSED : JobStatus.FAILED,
                aggregate,
                passed ? null : "DEVELOPMENT_CHECK_FAILED",
                completedAt,
                null
        ));
    }

    private Mono<CalibrationJobView> completeAcceptance(
            ClaimedCalibrationJob claimed,
            CalibrationTaskRun result
    ) {
        boolean calibrated = result.report().status()
                == CalibrationStatus.CALIBRATED;
        Instant completedAt = clock.instant();
        return jobs.complete(new CompleteCalibrationCommand(
                claimed,
                calibrated ? JobStatus.PASSED : JobStatus.FAILED,
                acceptanceAggregate(result),
                calibrated ? null : "QUALITY_THRESHOLDS_NOT_MET",
                completedAt,
                calibrated ? completedAt.plus(REPORT_VALIDITY) : null
        ));
    }

    private Mono<CalibrationJobView> fail(
            ClaimedCalibrationJob claimed,
            String failureCode
    ) {
        return jobs.complete(new CompleteCalibrationCommand(
                claimed,
                JobStatus.FAILED,
                null,
                failureCode,
                clock.instant(),
                null
        ));
    }

    private static CalibrationAggregate developmentAggregate(
            CalibrationSmokeRun run
    ) {
        List<CalibrationObservation> observations = run.observations();
        Map<String, Integer> diagnostics = new LinkedHashMap<>();
        run.failures().forEach(failure -> diagnostics.merge(
                safeCode(failure.failureCode()),
                1,
                Integer::sum
        ));
        if (run.oracleMismatchDiagnostics().totalCount() > 0) {
            diagnostics.put(
                    "ORACLE_MISMATCH",
                    run.oracleMismatchDiagnostics().totalCount()
            );
        }
        return new CalibrationAggregate(
                observations.size(),
                run.oracleMismatchDiagnostics().totalCount(),
                rate(observations.stream()
                        .filter(CalibrationObservation
                                ::firstAttemptSchemaValid)
                        .count(), observations.size()),
                rate(observations.stream()
                        .filter(CalibrationObservation::timeout)
                        .count(), observations.size()),
                rate(observations.stream()
                                .filter(CalibrationObservation
                                        ::runtimeUnavailable)
                                .count(),
                        observations.size()),
                null,
                null,
                observations.stream()
                        .mapToLong(CalibrationObservation::inputTokens)
                        .sum(),
                observations.stream()
                        .mapToLong(CalibrationObservation::outputTokens)
                        .sum(),
                p95(observations),
                null,
                diagnosticCounts(diagnostics)
        );
    }

    private static CalibrationAggregate acceptanceAggregate(
            CalibrationTaskRun run
    ) {
        CalibrationMetrics metrics = run.report().metrics();
        Map<String, Integer> diagnostics = new LinkedHashMap<>();
        run.report().failures().forEach(failure -> diagnostics.merge(
                safeCode(failure),
                1,
                Integer::sum
        ));
        if (run.oracleMismatchDiagnostics().totalCount() > 0) {
            diagnostics.put(
                    "ORACLE_MISMATCH",
                    run.oracleMismatchDiagnostics().totalCount()
            );
        }
        return new CalibrationAggregate(
                metrics.evaluatedObservationCount(),
                run.oracleMismatchDiagnostics().totalCount(),
                metrics.firstAttemptSchemaSuccess(),
                metrics.timeoutRate(),
                metrics.runtimeUnavailableRate(),
                metrics.weightedKappa(),
                run.report().calibratedReliability(),
                metrics.inputTokenCount(),
                metrics.outputTokenCount(),
                metrics.p95LatencyMillis(),
                run.report().reportDigest(),
                diagnosticCounts(diagnostics)
        );
    }

    private static List<DiagnosticCount> diagnosticCounts(
            Map<String, Integer> values
    ) {
        return values.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .limit(MAX_DIAGNOSTIC_CODES)
                .map(entry -> new DiagnosticCount(
                        entry.getKey(),
                        entry.getValue()
                ))
                .toList();
    }

    private static BigDecimal rate(long numerator, long denominator) {
        if (denominator < 1) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(numerator)
                .divide(
                        BigDecimal.valueOf(denominator),
                        6,
                        RoundingMode.HALF_UP
                );
    }

    private static long p95(List<CalibrationObservation> observations) {
        List<Long> values = observations.stream()
                .map(CalibrationObservation::latencyMillis)
                .sorted(Comparator.naturalOrder())
                .toList();
        if (values.isEmpty()) {
            return 0;
        }
        int index = Math.max(
                0,
                (int) Math.ceil(values.size() * 0.95d) - 1
        );
        return values.get(index);
    }

    private static String executionFailureCode(Throwable error) {
        if (error instanceof PushSemanticProviderPort.ProviderCallException
                provider) {
            return "PROVIDER_" + provider.failure().name();
        }
        if (error instanceof IllegalStateException) {
            return "CALIBRATION_STATE_INVALID";
        }
        return "CALIBRATION_EXECUTION_FAILED";
    }

    private static String safeCode(String value) {
        String normalized = value == null
                ? "UNKNOWN_DIAGNOSTIC"
                : value.toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (normalized.length() < 2) {
            normalized = "UNKNOWN_DIAGNOSTIC";
        }
        if (!Character.isLetter(normalized.charAt(0))) {
            normalized = "D_" + normalized;
        }
        return normalized.substring(0, Math.min(96, normalized.length()));
    }
}
