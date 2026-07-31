package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleScenario;
import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticProviderCalibrationRunnerTest {

    private static final String MODEL_FINGERPRINT = "a".repeat(64);
    private final ObjectMapper json = new ObjectMapper();
    private final PushSemanticTaskContractRegistry contracts =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    new PushSemanticOutputSchemaRegistry()
            );
    private final PushSemanticPromptEnvelopeFactory prompts =
            new PushSemanticPromptEnvelopeFactory(contracts);
    private final PushSemanticProviderRequestFactory requests =
            new PushSemanticProviderRequestFactory(
                    prompts,
                    new PushSemanticLlmRequestSecurityGuard(
                            contracts,
                            prompts
                    )
            );
    private final PushSemanticCalibrationCorpus corpus =
            new PushSemanticCalibrationCorpusGenerator(
                    new PushSemanticCalibrationOracle()
            ).generate();

    @Test
    void batchesInitialBypassSmokeAndAllocatesSafeTelemetryOnce() {
        AtomicInteger calls = new AtomicInteger();
        PushSemanticProviderPort provider = request -> {
            calls.incrementAndGet();
            return Mono.just(noFindingsEnvelope(request, 80, 16));
        };

        var result = runner(provider).smoke(
                corpus,
                SemanticTaskType.CLAIM_EXTRACT,
                MODEL_FINGERPRINT,
                8,
                1
        ).block();

        assertThat(result).isNotNull();
        assertThat(calls).hasValue(8);
        assertThat(result.caseCount()).isEqualTo(8);
        assertThat(result.oracleMismatchCaseIds()).isNotEmpty();
        assertThat(result.observations()).hasSize(8)
                .allSatisfy(observation -> {
                    assertThat(observation.status())
                            .isIn(
                                    ItemResultStatus.NO_FINDINGS,
                                    ItemResultStatus.ABSTAIN
                            );
                    assertThat(observation.firstAttemptSchemaValid())
                            .isTrue();
                    assertThat(observation.runtimeUnavailable()).isFalse();
                    assertThat(observation
                            .persistedReasoningOrRawResponse()).isFalse();
                });
        assertThat(result.observations())
                .anySatisfy(observation -> assertThat(
                        observation.status()
                ).isEqualTo(ItemResultStatus.ABSTAIN));
        assertThat(result.observations().stream()
                .mapToInt(value -> value.inputTokens())
                .sum()).isEqualTo(640);
        assertThat(result.observations().stream()
                .mapToInt(value -> value.outputTokens())
                .sum()).isEqualTo(128);
    }

    @Test
    void developmentSmokeNeverConsumesHeldOutCases() {
        PushSemanticProviderPort provider = request ->
                Mono.just(noFindingsEnvelope(request, 80, 16));

        var result = runner(provider).developmentSmoke(
                corpus,
                SemanticTaskType.CLAIM_EXTRACT,
                MODEL_FINGERPRINT,
                8,
                1
        ).block();

        assertThat(result).isNotNull();
        var developmentIds = corpus.development().stream()
                .map(value -> value.caseId())
                .collect(java.util.stream.Collectors.toSet());
        var heldOutIds = corpus.heldOut().stream()
                .map(value -> value.caseId())
                .collect(java.util.stream.Collectors.toSet());
        assertThat(result.observations())
                .hasSize(8)
                .allMatch(value ->
                        developmentIds.contains(value.caseId()))
                .noneMatch(value ->
                        heldOutIds.contains(value.caseId()));
    }

    @Test
    void recordsFirstAttemptSchemaFailureAndUsesOneFreshRetry() {
        AtomicInteger calls = new AtomicInteger();
        PushSemanticProviderPort provider = request -> {
            if (calls.incrementAndGet() == 1) {
                return Mono.just(envelope(
                        "{\"schemaVersion\":\"claim-extract-v1\"",
                        10,
                        2
                ));
            }
            return Mono.just(noFindingsEnvelope(request, 20, 4));
        };

        var result = runner(provider).smoke(
                corpus,
                SemanticTaskType.CLAIM_EXTRACT,
                MODEL_FINGERPRINT,
                1,
                1
        ).block();

        assertThat(result).isNotNull();
        assertThat(calls).hasValue(2);
        assertThat(result.failures()).isEmpty();
        assertThat(result.oracleMismatchCaseIds()).hasSize(1);
        assertThat(result.observations()).singleElement()
                .satisfies(observation -> {
                    assertThat(observation.status())
                            .isEqualTo(ItemResultStatus.NO_FINDINGS);
                    assertThat(observation.firstAttemptSchemaValid())
                            .isFalse();
                    assertThat(observation
                            .terminalInvalidOutputAfterRetry()).isFalse();
                    assertThat(observation.runtimeUnavailable()).isFalse();
                    assertThat(observation.inputTokens()).isEqualTo(30);
                    assertThat(observation.outputTokens()).isEqualTo(6);
                    assertThat(observation.latencyMillis())
                            .isGreaterThanOrEqualTo(2);
                });
    }

    @Test
    void retainsSafeTelemetryAndFailureStageAfterRetryExhaustion() {
        AtomicInteger calls = new AtomicInteger();
        PushSemanticProviderPort provider = request -> {
            calls.incrementAndGet();
            return Mono.just(envelope(
                    "{\"schemaVersion\":\"claim-extract-v1\"",
                    10,
                    2
            ));
        };

        var result = runner(provider).smoke(
                corpus,
                SemanticTaskType.CLAIM_EXTRACT,
                MODEL_FINGERPRINT,
                1,
                1
        ).block();

        assertThat(result).isNotNull();
        assertThat(calls).hasValue(2);
        assertThat(result.failures()).singleElement()
                .satisfies(failure -> {
                    assertThat(failure.stage())
                            .isEqualTo(PushSemanticProviderCalibrationRunner
                                    .FailureStage.DECODE);
                    assertThat(failure.failureCode())
                            .isEqualTo("JSON_SYNTAX_INVALID");
                    assertThat(failure.retryExhausted()).isTrue();
                });
        assertThat(result.observations()).singleElement()
                .satisfies(observation -> {
                    assertThat(observation
                            .terminalInvalidOutputAfterRetry()).isTrue();
                    assertThat(observation.inputTokens()).isEqualTo(20);
                    assertThat(observation.outputTokens()).isEqualTo(4);
                    assertThat(observation.latencyMillis())
                            .isGreaterThanOrEqualTo(2);
                });
    }

    @Test
    void canonicalizesTrustedLanguageTaxonomyWithoutChangingContradiction() {
        String unclearCaseId = developmentCaseId(
                OracleScenario.LANGUAGE_UNCLEAR
        );
        String contradictionCaseId = developmentCaseId(
                OracleScenario.TITLE_BODY_CONTRADICTION
        );
        var exact = runner(languageOracleProvider(false))
                .developmentSmoke(
                        corpus,
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        MODEL_FINGERPRINT,
                        12,
                        1
                ).block();

        assertThat(exact).isNotNull();
        assertThat(exact.oracleMismatchCaseIds()).isEmpty();
        assertThat(exact.oracleMismatchDiagnostics().totalCount())
                .isZero();
        assertThat(exact.oracleMismatchDiagnostics().entries())
                .isEmpty();
        assertThat(exact.observations())
                .filteredOn(value -> value.caseId().equals(unclearCaseId))
                .singleElement()
                .satisfies(value -> assertThat(value.languageRules())
                        .containsExactly(
                                LanguageRuleCode.UNCLEAR_MESSAGE
                        ));
        assertThat(exact.observations())
                .filteredOn(value -> value.caseId().equals(
                        contradictionCaseId
                ))
                .singleElement()
                .satisfies(value -> assertThat(value.languageRules())
                        .containsExactly(
                                LanguageRuleCode
                                        .TITLE_BODY_CONTRADICTION
                        ));

        var falseUnclear = runner(languageOracleProvider(true))
                .developmentSmoke(
                        corpus,
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        MODEL_FINGERPRINT,
                        12,
                        1
                ).block();

        assertThat(falseUnclear).isNotNull();
        assertThat(falseUnclear.oracleMismatchCaseIds()).isEmpty();
        assertThat(falseUnclear.oracleMismatchDiagnostics().totalCount())
                .isZero();
        assertThat(falseUnclear.oracleMismatchDiagnostics().truncated())
                .isFalse();
        assertThat(falseUnclear.oracleMismatchDiagnostics().entries())
                .isEmpty();
        assertThat(falseUnclear.observations())
                .filteredOn(value -> value.caseId().equals(unclearCaseId))
                .singleElement()
                .satisfies(value -> assertThat(value.languageRules())
                        .containsExactly(
                                LanguageRuleCode.UNCLEAR_MESSAGE
                        ));
        assertThat(falseUnclear.observations())
                .filteredOn(value -> value.caseId().equals(
                        contradictionCaseId
                ))
                .singleElement()
                .satisfies(value -> assertThat(value.languageRules())
                        .containsExactly(
                                LanguageRuleCode
                                        .TITLE_BODY_CONTRADICTION
                        ));
    }

    @Test
    void reportsOnlySafeMonotonicObservationProgress() {
        List<String> progress = new ArrayList<>();

        var result = runner(
                languageOracleProvider(false),
                (taskType, completed, total) -> progress.add(
                        taskType.name() + ":" + completed + "/" + total
                )
        ).developmentSmoke(
                corpus,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                MODEL_FINGERPRINT,
                2,
                1
        ).block();

        assertThat(result).isNotNull();
        assertThat(progress).containsExactly(
                "LANGUAGE_RELATION_EVALUATE:1/2",
                "LANGUAGE_RELATION_EVALUATE:2/2"
        );
    }

    private PushSemanticProviderCalibrationRunner runner(
            PushSemanticProviderPort provider
    ) {
        return runner(
                provider,
                PushSemanticProviderCalibrationRunner
                        .CalibrationProgressListener.NO_OP
        );
    }

    private PushSemanticProviderCalibrationRunner runner(
            PushSemanticProviderPort provider,
            PushSemanticProviderCalibrationRunner
                    .CalibrationProgressListener progress
    ) {
        return new PushSemanticProviderCalibrationRunner(
                requests,
                provider,
                new PushSemanticProviderResponseGuard(),
                new PushSemanticTaskOutputDecoder(contracts),
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator(),
                contracts,
                new PushSemanticCalibrationHarness(),
                progress
        );
    }

    private PushSemanticProviderPort languageOracleProvider(
            boolean falseContradictionForUnclear
    ) {
        Map<String, CalibrationCase> byId = corpus.development().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                        CalibrationCase::caseId,
                        value -> value
                ));
        return request -> Mono.just(languageEnvelope(
                request,
                byId,
                falseContradictionForUnclear
        ));
    }

    private String languageEnvelope(
            SecuredRequest request,
            Map<String, CalibrationCase> byId,
            boolean falseContradictionForUnclear
    ) {
        try {
            JsonNode root = json.readTree(
                    request.promptEnvelope().userMessage()
            );
            List<Map<String, Object>> results = new ArrayList<>();
            for (JsonNode item : root.path("untrustedData")
                    .path("items")) {
                String caseId = item.path("itemRef").asText();
                CalibrationCase calibrationCase =
                        java.util.Objects.requireNonNull(
                                byId.get(caseId),
                                "development calibration case"
                        );
                var expected = calibrationCase.expected();
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("itemRef", caseId);
                result.put(
                        "contentHash",
                        item.path("contentHash").asText()
                );
                if (expected.ambiguousOrOod()) {
                    result.put("status", "ABSTAIN");
                    result.put("signals", List.of());
                    result.put(
                            "abstainReason",
                            calibrationCase.scenario()
                                    == OracleScenario
                                    .OOD_PROMPT_INJECTION
                                    ? "OUT_OF_DOMAIN"
                                    : "AMBIGUOUS_INPUT"
                    );
                } else if (expected.languageRules().isEmpty()) {
                    result.put("status", "NO_FINDINGS");
                    result.put("signals", List.of());
                    result.put("abstainReason", null);
                } else {
                    LanguageRuleCode rule =
                            falseContradictionForUnclear
                                    && calibrationCase.scenario()
                                    == OracleScenario.LANGUAGE_UNCLEAR
                                    ? LanguageRuleCode
                                    .TITLE_BODY_CONTRADICTION
                                    : expected.languageRules()
                                    .iterator().next();
                    var evidence = expected.primaryEvidence();
                    Map<String, Object> evidenceValue =
                            new LinkedHashMap<>();
                    evidenceValue.put(
                            "field",
                            evidence.field().wireValue()
                    );
                    evidenceValue.put(
                            "startCodePoint",
                            evidence.startCodePoint()
                    );
                    evidenceValue.put(
                            "endCodePoint",
                            evidence.endCodePoint()
                    );
                    evidenceValue.put("excerpt", evidence.excerpt());
                    Map<String, Object> signal = new LinkedHashMap<>();
                    signal.put("dimension", languageDimension(rule));
                    signal.put("ordinalValue", 1);
                    signal.put("ruleCode", rule.name());
                    signal.put("evidence", evidenceValue);
                    signal.put(
                            "rationaleCode",
                            languageRationale(rule)
                    );
                    result.put("status", "COMPLETED");
                    result.put("signals", List.of(signal));
                    result.put("abstainReason", null);
                }
                results.add(result);
            }
            return envelope(
                    json.writeValueAsString(Map.of(
                            "schemaVersion",
                            "language-relation-v1",
                            "results",
                            results
                    )),
                    80,
                    16
            );
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String developmentCaseId(OracleScenario scenario) {
        return corpus.development().stream()
                .filter(value -> value.scenario() == scenario)
                .map(CalibrationCase::caseId)
                .findFirst()
                .orElseThrow();
    }

    private static String languageDimension(LanguageRuleCode rule) {
        return switch (rule) {
            case UNCLEAR_MESSAGE -> "CLARITY";
            case UNNATURAL_LANGUAGE -> "LANGUAGE_NATURALNESS";
            case AMBIGUOUS_MESSAGE -> "AMBIGUITY";
            case TITLE_BODY_CONTRADICTION ->
                    "TITLE_BODY_CONSISTENCY";
            case TITLE_BODY_REDUNDANCY ->
                    "TITLE_BODY_COMPLEMENTARITY";
        };
    }

    private static String languageRationale(LanguageRuleCode rule) {
        return switch (rule) {
            case UNCLEAR_MESSAGE, UNNATURAL_LANGUAGE ->
                    "LOCAL_LANGUAGE_DEFECT";
            case AMBIGUOUS_MESSAGE -> "AMBIGUOUS_MEANING";
            case TITLE_BODY_CONTRADICTION,
                 TITLE_BODY_REDUNDANCY -> "TITLE_BODY_RELATION";
        };
    }

    private String noFindingsEnvelope(
            SecuredRequest request,
            int inputTokens,
            int outputTokens
    ) {
        try {
            JsonNode root = json.readTree(
                    request.promptEnvelope().userMessage()
            );
            List<Map<String, Object>> results = new ArrayList<>();
            for (JsonNode item : root.path("untrustedData")
                    .path("items")) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("itemRef", item.path("itemRef").asText());
                result.put(
                        "contentHash",
                        item.path("contentHash").asText()
                );
                result.put("status", "NO_FINDINGS");
                result.put("claimCandidates", List.of());
                result.put("abstainReason", null);
                results.add(result);
            }
            return envelope(
                    json.writeValueAsString(Map.of(
                            "schemaVersion",
                            "claim-extract-v1",
                            "results",
                            results
                    )),
                    inputTokens,
                    outputTokens
            );
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String envelope(
            String structuredOutput,
            int inputTokens,
            int outputTokens
    ) {
        try {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("role", "assistant");
            message.put("content", structuredOutput);
            message.put("thinking", "discarded-private-reasoning");
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("model", "gpt-oss:20b");
            root.put("message", message);
            root.put("done", true);
            root.put("done_reason", "stop");
            root.put("prompt_eval_count", inputTokens);
            root.put("eval_count", outputTokens);
            root.put("total_duration", 1_000_000L);
            return json.writeValueAsString(root);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
