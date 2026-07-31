package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpusGenerator;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationOracle;
import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOutputValidator;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderCalibrationRunner;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderCalibrationRunner.OracleMismatchDiagnostics;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderCalibrationRunner.CalibrationTaskRun;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderCalibrationRunner.CalibrationSmokeRun;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderRequestFactory;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderResponseGuard;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskOutputDecoder;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Container entry point for the opt-in live calibration smoke.
 */
public final class PushSemanticProviderCalibrationLiveMain {

    static final int MAX_DEVELOPMENT_SMOKE_CASES = 12;

    private PushSemanticProviderCalibrationLiveMain() {
    }

    public static void main(String[] arguments) {
        String baseUrl = arguments.length == 0
                ? "http://ollama:11434"
                : arguments[0];
        List<SemanticTaskType> selectedTasks = arguments.length < 2
                ? List.of(SemanticTaskType.values())
                : Arrays.stream(arguments)
                .skip(1)
                .map(SemanticTaskType::valueOf)
                .toList();
        List<TaskEvidence> evidence = run(baseUrl, selectedTasks);
        for (TaskEvidence value : evidence) {
            System.out.println(format(value));
        }
        if (evidence.stream().anyMatch(value -> !value.valid())) {
            throw new IllegalStateException(
                    "one or more live semantic task smokes failed"
            );
        }
        System.out.println("PCQG_SEMANTIC_LIVE_SMOKE=PASS");
    }

    static String format(TaskEvidence value) {
        return value.taskType().name()
                + "|split=DEVELOPMENT"
                + "|status=" + value.status()
                + "|valid=" + value.valid()
                + "|oracleConformant="
                + value.oracleConformant()
                + "|firstAttemptSchemaValid="
                + value.firstAttemptSchemaValid()
                + "|firstAttemptFailureCodes="
                + value.firstAttemptFailureCodes()
                + "|timeout=" + value.timeout()
                + "|terminalInvalid=" + value.terminalInvalid()
                + "|runtimeUnavailable="
                + value.runtimeUnavailable()
                + "|failureStage=" + value.failureStage()
                + "|failureCode=" + value.failureCode()
                + "|caseIds=" + value.caseIds()
                + "|oracleMismatchCaseIds="
                + value.oracleMismatchCaseIds()
                + "|oracleMismatchDiagnostics="
                + oracleMismatchDiagnostics(
                        value.oracleMismatchDiagnostics()
                )
                + "|semanticCodes=" + value.semanticCodes()
                + "|inputTokens=" + value.inputTokens()
                + "|outputTokens=" + value.outputTokens()
                + "|latencyMillis=" + value.latencyMillis();
    }

    static List<TaskEvidence> run(String baseUrl) {
        return run(baseUrl, List.of(SemanticTaskType.values()));
    }

    static List<TaskEvidence> run(
            String baseUrl,
            List<SemanticTaskType> selectedTasks
    ) {
        return run(baseUrl, selectedTasks, 1, 1);
    }

    static List<TaskEvidence> run(
            String baseUrl,
            List<SemanticTaskType> selectedTasks,
            int maximumCases,
            int repeatCount
    ) {
        if (maximumCases < 1
                || maximumCases > MAX_DEVELOPMENT_SMOKE_CASES
                || repeatCount < 1 || repeatCount > 3) {
            throw new IllegalArgumentException(
                    "live development smoke bounds are invalid"
            );
        }
        LiveRuntime runtime = runtime(baseUrl);
        var corpus = new PushSemanticCalibrationCorpusGenerator(
                new PushSemanticCalibrationOracle()
        ).generate();
        List<TaskEvidence> evidence = new ArrayList<>();
        for (SemanticTaskType taskType : List.copyOf(selectedTasks)) {
            var smoke = runtime.runner().developmentSmoke(
                    corpus,
                    taskType,
                    runtime.modelFingerprint(),
                    maximumCases,
                    repeatCount
            ).block(Duration.ofMinutes(20));
            if (smoke == null || smoke.observations().isEmpty()) {
                throw new IllegalStateException(
                        "live smoke coverage failed for " + taskType
                );
            }
            var observations = smoke.observations();
            boolean oracleConformant =
                    smoke.oracleMismatchCaseIds().isEmpty();
            boolean valid = observations.stream().allMatch(
                    observation -> !observation.runtimeUnavailable()
                            && !observation
                            .terminalInvalidOutputAfterRetry()
                            && !observation
                            .persistedReasoningOrRawResponse()
                            && observation.inputTokens() > 0
                            && observation.outputTokens() > 0
                            && observation.latencyMillis() > 0
            )
                    && oracleConformant
                    && smoke.failures().isEmpty();
            List<String> statuses = observations.stream()
                    .map(value -> value.status().name())
                    .distinct()
                    .sorted()
                    .toList();
            evidence.add(new TaskEvidence(
                    taskType,
                    statuses.size() == 1
                            ? statuses.getFirst()
                            : "MIXED:" + String.join(",", statuses),
                    valid,
                    oracleConformant,
                    observations.stream().allMatch(
                            value -> value.firstAttemptSchemaValid()
                    ),
                    observations.stream()
                            .map(value -> value
                                    .firstAttemptFailureCode())
                            .filter(java.util.Objects::nonNull)
                            .distinct()
                            .sorted()
                            .toList(),
                    observations.stream().anyMatch(
                            value -> value.timeout()
                    ),
                    observations.stream().anyMatch(
                            value -> value
                                    .terminalInvalidOutputAfterRetry()
                    ),
                    observations.stream().anyMatch(
                            value -> value.runtimeUnavailable()
                    ),
                    smoke.failures().isEmpty()
                            ? "NONE"
                            : smoke.failures().getFirst()
                            .stage().name(),
                    smoke.failures().isEmpty()
                            ? "NONE"
                            : smoke.failures().getFirst()
                            .failureCode(),
                    observations.stream()
                            .map(value -> value.caseId())
                            .distinct()
                            .sorted()
                            .toList(),
                    smoke.oracleMismatchCaseIds(),
                    smoke.oracleMismatchDiagnostics(),
                    semanticCodes(observations),
                    Math.toIntExact(observations.stream()
                            .mapToLong(value -> value.inputTokens())
                            .sum()),
                    Math.toIntExact(observations.stream()
                            .mapToLong(value -> value.outputTokens())
                            .sum()),
                    observations.stream()
                            .mapToLong(value -> value.latencyMillis())
                            .sum()
            ));
        }
        return List.copyOf(evidence);
    }

    static CalibrationTaskRun calibrate(
            String baseUrl,
            SemanticTaskType taskType,
            Instant evaluatedAt
    ) {
        LiveRuntime runtime = runtime(baseUrl);
        CalibrationTaskRun result = runtime.runner().calibrate(
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate(),
                taskType,
                runtime.modelFingerprint(),
                evaluatedAt
        ).block(Duration.ofHours(12));
        if (result == null) {
            throw new IllegalStateException(
                    "held-out calibration returned no report"
            );
        }
        return result;
    }

    static CalibrationSmokeRun heldOutSmoke(
            String baseUrl,
            SemanticTaskType taskType,
            int maximumCases,
            int repeatCount
    ) {
        LiveRuntime runtime = runtime(baseUrl);
        CalibrationSmokeRun result = runtime.runner().smoke(
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate(),
                taskType,
                runtime.modelFingerprint(),
                maximumCases,
                repeatCount
        ).block(Duration.ofHours(1));
        if (result == null) {
            throw new IllegalStateException(
                    "held-out smoke returned no result"
            );
        }
        return result;
    }

    private static LiveRuntime runtime(String baseUrl) {
        WebClient client = WebClient.builder()
                .baseUrl(baseUrl)
                .codecs(configurer -> configurer.defaultCodecs()
                        .maxInMemorySize(262_144))
                .build();
        var capability = new PushSemanticOllamaCapabilityProbe(
                new HttpPushSemanticRuntimeCapabilityAdapter(client)
        ).probe().block(Duration.ofMinutes(2));
        if (capability == null || !capability.compatible()) {
            throw new IllegalStateException(
                    "pinned capability mismatch: " + capability
            );
        }
        var contracts = new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
        var prompts = new PushSemanticPromptEnvelopeFactory(contracts);
        var runner = new PushSemanticProviderCalibrationRunner(
                new PushSemanticProviderRequestFactory(
                        prompts,
                        new PushSemanticLlmRequestSecurityGuard(
                                contracts,
                                prompts
                        )
                ),
                new HttpPushSemanticProviderAdapter(
                        client,
                        new PushSemanticProviderConfiguration
                                .PushSemanticProviderSettings(
                                Duration.ofMinutes(10),
                                262_144
                        )
                ),
                new PushSemanticProviderResponseGuard(),
                new PushSemanticTaskOutputDecoder(contracts),
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator(),
                contracts,
                new PushSemanticCalibrationHarness(),
                PushSemanticProviderCalibrationLiveMain::progress
        );
        return new LiveRuntime(
                runner,
                capability.runtimeFingerprint()
        );
    }

    private static void progress(
            SemanticTaskType taskType,
            int completedObservations,
            int totalObservations
    ) {
        if (completedObservations == totalObservations
                || completedObservations == 1
                || completedObservations % 25 == 0) {
            System.out.println(
                    "PCQG_SEMANTIC_PROGRESS"
                            + "|task=" + taskType.name()
                            + "|completed=" + completedObservations
                            + "|total=" + totalObservations
            );
        }
    }

    static String semanticCodes(
            com.svedentsov.qa.pushquality.application
                    .PushSemanticCalibrationHarness
                    .CalibrationObservation observation
    ) {
        List<String> values = new ArrayList<>();
        values.add("status:" + observation.status().name());
        observation.claimTypes().stream().sorted()
                .forEach(value -> values.add("claim:" + value));
        observation.languageRules().stream()
                .map(Enum::name).sorted()
                .forEach(value -> values.add("language:" + value));
        observation.toneCategories().stream()
                .map(Enum::name).sorted()
                .forEach(value -> values.add("tone:" + value));
        if (observation.verificationDecision() != null) {
            values.add("decision:"
                    + observation.verificationDecision().name());
        }
        if (observation.remediationStatus() != null) {
            values.add("remediationStatus:"
                    + observation.remediationStatus().name());
        }
        if (observation.remediationAction() != null) {
            values.add("remediationAction:"
                    + observation.remediationAction().name());
        }
        observation.remediationTargets().stream()
                .map(Enum::name).sorted()
                .forEach(value -> values.add("target:" + value));
        if (observation.primaryEvidence() != null) {
            var evidence = observation.primaryEvidence();
            values.add("evidence:" + evidence.field().name()
                    + ":" + evidence.startCodePoint()
                    + "-" + evidence.endCodePoint()
                    + ":length="
                    + evidence.excerpt().codePointCount(
                    0,
                    evidence.excerpt().length()
            ));
        }
        return String.join(",", values);
    }

    private static String semanticCodes(
            List<com.svedentsov.qa.pushquality.application
                    .PushSemanticCalibrationHarness
                    .CalibrationObservation> observations
    ) {
        if (observations.size() == 1) {
            return semanticCodes(observations.getFirst());
        }
        return observations.stream()
                .sorted(java.util.Comparator
                        .comparing(value -> value.caseId()))
                .map(value -> value.caseId()
                        + "#r" + value.repeatNumber()
                        + "[firstSchema="
                        + value.firstAttemptSchemaValid()
                        + ",failure="
                        + (value.firstAttemptFailureCode() == null
                        ? "NONE"
                        : value.firstAttemptFailureCode())
                        + "]"
                        + "{" + semanticCodes(value) + "}")
                .collect(java.util.stream.Collectors.joining(";"));
    }

    private static String oracleMismatchDiagnostics(
            OracleMismatchDiagnostics diagnostics
    ) {
        String entries = diagnostics.entries().stream()
                .map(value -> value.caseId()
                        + "#r" + value.repeatNumber()
                        + ":" + value.dimensions().stream()
                        .map(Enum::name)
                        .collect(java.util.stream.Collectors.joining(
                                "+",
                                "[",
                                "]"
                        ))
                        + "{" + value.expectedSemanticCode()
                        + "=>" + value.actualSemanticCode() + "}")
                .collect(java.util.stream.Collectors.joining(
                        ";",
                        "[",
                        "]"
                ));
        return "total:" + diagnostics.totalCount()
                + ",truncated:" + diagnostics.truncated()
                + ",entries:" + entries;
    }

    record TaskEvidence(
            SemanticTaskType taskType,
            String status,
            boolean valid,
            boolean oracleConformant,
            boolean firstAttemptSchemaValid,
            List<String> firstAttemptFailureCodes,
            boolean timeout,
            boolean terminalInvalid,
            boolean runtimeUnavailable,
            String failureStage,
            String failureCode,
            List<String> caseIds,
            List<String> oracleMismatchCaseIds,
            OracleMismatchDiagnostics oracleMismatchDiagnostics,
            String semanticCodes,
            int inputTokens,
            int outputTokens,
            long latencyMillis
    ) {

        TaskEvidence {
            caseIds = List.copyOf(caseIds);
            firstAttemptFailureCodes = List.copyOf(
                    firstAttemptFailureCodes
            );
            oracleMismatchCaseIds = List.copyOf(
                    oracleMismatchCaseIds
            );
            oracleMismatchDiagnostics =
                    java.util.Objects.requireNonNull(
                            oracleMismatchDiagnostics,
                            "oracleMismatchDiagnostics"
                    );
        }
    }

    private record LiveRuntime(
            PushSemanticProviderCalibrationRunner runner,
            String modelFingerprint
    ) {
    }
}
