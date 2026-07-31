package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationMetrics;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistry.DecisionReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.springframework.r2dbc.core.DatabaseClient;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Collectors;

import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;

/**
 * Opt-in, one-task-at-a-time real held-out calibration and publication entry
 * point. It never publishes a degraded or uncalibrated report.
 */
public final class PushSemanticProviderHeldOutCalibrationLiveMain {

    private static final String PUBLISH_RECEIPT_ARGUMENT =
            "--publish-receipt";

    private PushSemanticProviderHeldOutCalibrationLiveMain() {
    }

    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 2
                && PUBLISH_RECEIPT_ARGUMENT.equals(arguments[0])) {
            CalibrationReport report =
                    new PushSemanticCalibrationReportReceipt().read(
                            Path.of(arguments[1])
                    );
            publish(report);
            return;
        }
        if (arguments.length != 1) {
            throw new IllegalArgumentException(
                    "exactly one semantic task type or a receipt is required"
            );
        }
        SemanticTaskType taskType = SemanticTaskType.valueOf(arguments[0]);
        String baseUrl = environment(
                "PCQG_SEMANTIC_BASE_URL",
                "http://127.0.0.1:11435"
        );
        Instant startedAt = Instant.now();
        var result = PushSemanticProviderCalibrationLiveMain.calibrate(
                baseUrl,
                taskType,
                startedAt
        );
        var report = result.report();
        System.out.println(format(
                taskType,
                startedAt,
                Instant.now(),
                result.oracleMismatchDiagnostics().totalCount(),
                report.metrics(),
                report.status().name(),
                report.failures().toString(),
                report.calibratedReliability(),
                report.reportDigest()
        ));
        result.oracleMismatchDiagnostics().entries().forEach(
                value -> System.out.println(format(value))
        );
        if (report.status() != CalibrationStatus.CALIBRATED) {
            throw new IllegalStateException(
                    "held-out calibration is not eligible for publication"
            );
        }

        Path receipt = new PushSemanticCalibrationReportReceipt().write(
                Path.of(environment(
                        "PCQG_SEMANTIC_RECEIPT_DIR",
                        ".codex-tmp/semantic-calibration-receipts"
                )),
                report
        );
        System.out.println(
                "PCQG_SEMANTIC_HELD_OUT_RECEIPT=PASS"
                        + "|task=" + taskType.name()
                        + "|reportDigest=" + report.reportDigest()
                        + "|path=" + receipt
        );
        publish(report);
    }

    private static void publish(CalibrationReport report)
            throws Exception {
        String password = Files.readString(
                Path.of(environment(
                        "PCQG_DB_PASSWORD_FILE",
                        ".secrets/db-runtime-password"
                )),
                StandardCharsets.UTF_8
        ).trim();
        if (password.isEmpty()) {
            throw new IllegalStateException(
                    "runtime database password is empty"
            );
        }
        var options = ConnectionFactoryOptions.parse(environment(
                        "PCQG_DB_R2DBC_URL",
                        "r2dbc:postgresql://127.0.0.1:5432/ragdb"
                )).mutate()
                .option(USER, environment("PCQG_DB_USERNAME", "qa_runtime"))
                .option(PASSWORD, password)
                .build();
        var registry = new PushSemanticCalibrationRegistry(
                new PostgresPushSemanticCalibrationRegistryAdapter(
                        DatabaseClient.create(
                                ConnectionFactories.get(options)
                        ),
                        new ObjectMapper().findAndRegisterModules()
                )
        );
        var stored = registry.publish(report).block(Duration.ofMinutes(1));
        var decision = registry.resolve(report.profile())
                .block(Duration.ofMinutes(1));
        if (stored == null || decision == null
                || decision.reason() != DecisionReason.CURRENT
                || decision.status() != CalibrationStatus.CALIBRATED) {
            throw new IllegalStateException(
                    "published calibration could not be resolved"
            );
        }
        System.out.println(
                "PCQG_SEMANTIC_HELD_OUT_PUBLICATION=PASS"
                        + "|task=" + report.profile().taskType().name()
                        + "|reportDigest=" + report.reportDigest()
                        + "|expiresAt=" + stored.expiresAt()
        );
    }

    static String format(
            SemanticTaskType taskType,
            Instant startedAt,
            Instant completedAt,
            int oracleMismatchCount,
            CalibrationMetrics metrics,
            String status,
            String failures,
            java.math.BigDecimal reliability,
            String reportDigest
    ) {
        return taskType.name()
                + "|split=HELD_OUT"
                + "|startedAt=" + startedAt
                + "|completedAt=" + completedAt
                + "|status=" + status
                + "|failures=" + failures
                + "|oracleMismatchCount=" + oracleMismatchCount
                + "|observationCount="
                + metrics.evaluatedObservationCount()
                + "|firstAttemptSchemaSuccess="
                + metrics.firstAttemptSchemaSuccess()
                + "|exactRepeatAgreement="
                + metrics.exactRepeatAgreement()
                + "|routingAgreement=" + metrics.routingAgreement()
                + "|timeoutRate=" + metrics.timeoutRate()
                + "|terminalInvalidOutputRate="
                + metrics.terminalInvalidOutputRate()
                + "|runtimeUnavailableRate="
                + metrics.runtimeUnavailableRate()
                + "|persistedReasoningRawResponseRate="
                + metrics.persistedReasoningRawResponseRate()
                + "|reliability=" + reliability
                + "|reportDigest=" + reportDigest;
    }

    static String format(OracleMismatchDiagnostic value) {
        return "MISMATCH|caseId=" + value.caseId()
                + "|repeat=" + value.repeatNumber()
                + "|dimensions=" + value.dimensions().stream()
                .map(Enum::name)
                .collect(Collectors.joining(",", "[", "]"))
                + "|expected=" + value.expectedSemanticCode()
                + "|actual=" + value.actualSemanticCode();
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank()
                ? fallback
                : value.trim();
    }
}
