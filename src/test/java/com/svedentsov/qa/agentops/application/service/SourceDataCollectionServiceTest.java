package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceDataCollectionServiceTest {

    private static final TypeReference<List<Map<String, Object>>> SAMPLE_VALUES = new TypeReference<>() {
    };

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    private AgentOpsJsonService jsonService;
    private SourceDataCollectionService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new SourceDataCollectionService(rawSignalRepository, runReadModelRepository, jsonService, new MetricFormulaEvaluator());
    }

    @Test
    void shouldRefreshSignalsFromRunReadModelAndConfiguredFormulas() {
        AgentOpsRawSignal promptTokens = signal(
                "prompt_tokens",
                Map.of("operator", "run_field", "field", "inputTokens", "valueType", "number")
        );
        AgentOpsRawSignal completionTokens = signal(
                "completion_tokens",
                Map.of("operator", "run_field", "field", "outputTokens", "valueType", "number")
        );
        AgentOpsRawSignal totalCost = signal(
                "total_cost_usd",
                Map.of("operator", "run_field", "field", "costUsd", "valueType", "number")
        );
        AgentOpsRawSignal totalTokens = derivedSignal(
                "total_tokens",
                List.of("prompt_tokens", "completion_tokens"),
                "prompt_tokens + completion_tokens",
                Map.of("operator", "sum_available", "inputs", List.of("prompt_tokens", "completion_tokens"))
        );
        AgentOpsRawSignal costPerThousand = derivedSignal(
                "cost_per_1k_tokens",
                List.of("total_cost_usd", "total_tokens"),
                "(total_cost_usd / total_tokens) * 1000",
                Map.of("operator", "ratio_per_1000", "numerator", "total_cost_usd", "denominator", "total_tokens")
        );
        AgentOpsRawSignal toolErrors = signal(
                "tool_error_count",
                Map.of(
                        "operator", "payload_filtered_count",
                        "valueKeys", List.of("toolErrorCount", "tool_error_count", "toolErrors", "tool_errors"),
                        "collectionKeys", List.of("toolCalls", "tool_calls", "toolExecutions", "tool_executions"),
                        "matchFields", List.of("status", "error"),
                        "containsAny", List.of("fail", "error"),
                        "valueType", "number"
                )
        );
        AgentOpsRawSignal policyViolation = signal(
                "policy_violation_flag",
                Map.of("operator", "payload_flag", "keys", List.of("policyViolation", "policy_violation", "policyViolationFlag", "policy_violation_flag"))
        );
        AgentOpsRawSignal reviewerDecision = signal(
                "reviewer_decision",
                Map.of("operator", "payload_value", "keys", List.of("reviewerDecision", "reviewer_decision", "reviewDecision", "humanReviewDecision"), "valueType", "string")
        );
        AgentOpsRawSignal promptLogCount = signal(
                "prompt_log_count",
                Map.of("operator", "presence", "input", "input_payload")
        );
        AgentOpsRawSignal promptVersionPresent = signal(
                "prompt_version_present",
                Map.of("operator", "presence", "input", "promptVersion")
        );
        AgentOpsRawSignal cicdSuccess = signal(
                "cicd_success_flag",
                Map.of("operator", "status_flag", "input", "cicdStatus")
        );
        AgentOpsRawSignal answerClaimCount = signal(
                "answer_claim_count",
                Map.of("operator", "payload_count", "keys", List.of("answerClaimCount", "answer_claim_count", "claimCount", "claim_count", "claims"), "valueType", "number")
        );
        AgentOpsRawSignal unsupportedClaimCount = signal(
                "unsupported_claim_count",
                Map.of("operator", "payload_count", "keys", List.of("unsupportedClaimCount", "unsupported_claim_count", "ungroundedClaimCount", "ungrounded_claim_count", "unsupportedClaims", "unsupported_claims", "ungroundedClaims", "ungrounded_claims"), "valueType", "number")
        );
        AgentOpsRawSignal hallucinationRate = derivedSignal(
                "hallucination_rate",
                List.of("unsupported_claim_count", "answer_claim_count"),
                "unsupported_claim_count / answer_claim_count",
                Map.of("operator", "ratio", "numerator", "unsupported_claim_count", "denominator", "answer_claim_count")
        );
        AgentOpsRawSignal promptVersionFromConfig = derivedSignal(
                "has_prompt_version",
                List.of(),
                null,
                Map.of("operator", "presence", "input", "promptVersion")
        );
        AgentOpsRawSignal promptResponsePairFromConfig = derivedSignal(
                "prompt_response_pair_from_config",
                List.of(),
                null,
                Map.of("operator", "presence_pair", "inputs", List.of("input_payload", "output_result"))
        );
        AgentOpsRawSignal latencyFromConfig = signal(
                "configured_latency_ms",
                Map.of("operator", "run_field", "field", "durationMs", "valueType", "number")
        );
        AgentOpsRawSignal promptCapture = signal(
                "prompt_capture",
                Map.of("operator", "capture", "source", "input_payload")
        );
        AgentOpsRawSignal tokenBundle = signal(
                "token_usage_bundle",
                Map.of("operator", "bundle", "inputs", List.of("prompt_tokens", "completion_tokens"))
        );
        AgentOpsRawSignal cicdSuccessFromConfig = derivedSignal(
                "cicd_success_from_config",
                List.of(),
                null,
                Map.of("operator", "status_flag", "input", "cicdStatus")
        );
        AgentOpsRawSignal unsupported = signal("unknown_signal");
        List<AgentOpsRawSignal> saved = new ArrayList<>();

        AgentRunReadModel firstRun = run(
                "completed",
                "PASS",
                1_000,
                500,
                0.045D,
                Map.of(
                        "toolCalls", List.of(
                                Map.of("name", "search", "status", "success"),
                                Map.of("name", "billing", "status", "failed", "error", "HTTP 500")
                        ),
                        "policyViolationFlag", true,
                        "reviewerDecision", "accepted",
                        "cicdStatus", "PASSED",
                        "answerClaimCount", 4,
                        "unsupportedClaims", List.of(Map.of("claim", "unsupported shipping promise"))
                )
        );
        AgentRunReadModel secondRun = run(
                "failed",
                "FAIL",
                null,
                300,
                0.024D,
                Map.of(
                        "toolCalls", List.of(Map.of("name", "search", "status", "timeout", "timeout", true)),
                        "policyViolationFlag", false,
                        "cicdStatus", "FAILED",
                        "answer_claim_count", 2,
                        "unsupportedClaims", List.of()
                )
        );

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                promptTokens,
                completionTokens,
                totalCost,
                totalTokens,
                costPerThousand,
                toolErrors,
                policyViolation,
                reviewerDecision,
                promptLogCount,
                promptVersionPresent,
                cicdSuccess,
                answerClaimCount,
                unsupportedClaimCount,
                hallucinationRate,
                promptVersionFromConfig,
                promptResponsePairFromConfig,
                latencyFromConfig,
                promptCapture,
                tokenBundle,
                cicdSuccessFromConfig,
                unsupported
        ));
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt())).thenReturn(Flux.just(firstRun, secondRun));
        when(rawSignalRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRawSignal savedSignal = invocation.getArgument(0);
            saved.add(savedSignal);
            return Mono.just(savedSignal);
        });

        StepVerifier.create(service.refreshFromRunReadModel())
                .expectNext(21)
                .verifyComplete();

        AgentOpsRawSignal savedPromptTokens = savedSignal(saved, "prompt_tokens");
        assertEquals(0, BigDecimal.valueOf(0.5).compareTo(savedPromptTokens.getMissingRate()));
        assertEquals("critical", savedPromptTokens.getQualityStatus());
        assertEquals("source-data-collector", savedPromptTokens.getChangedBy());

        List<Map<String, Object>> totalTokenSamples = jsonService.read(
                savedSignal(saved, "total_tokens").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertEquals(2, totalTokenSamples.size());
        assertTrue(totalTokenSamples.stream().anyMatch(sample -> BigDecimal.valueOf(1500.0).compareTo(new BigDecimal(sample.get("value").toString())) == 0));

        List<Map<String, Object>> costSamples = jsonService.read(
                savedSignal(saved, "cost_per_1k_tokens").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(costSamples.stream().anyMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(new BigDecimal("0.030000")) == 0));

        List<Map<String, Object>> toolSamples = jsonService.read(
                savedSignal(saved, "tool_error_count").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(toolSamples.stream().anyMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(BigDecimal.ONE) == 0));

        List<Map<String, Object>> reviewerSamples = jsonService.read(
                savedSignal(saved, "reviewer_decision").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertEquals("accepted", reviewerSamples.getFirst().get("value"));

        AgentOpsRawSignal savedPolicyViolation = savedSignal(saved, "policy_violation_flag");
        assertEquals(2L, savedPolicyViolation.getVolume7d());
        assertNotNull(savedPolicyViolation.getFreshnessSeconds());

        AgentOpsRawSignal savedPromptLogCount = savedSignal(saved, "prompt_log_count");
        assertEquals(2L, savedPromptLogCount.getVolume7d());
        assertEquals("excellent", savedPromptLogCount.getQualityStatus());

        List<Map<String, Object>> promptVersionSamples = jsonService.read(
                savedSignal(saved, "prompt_version_present").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(promptVersionSamples.stream().allMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(BigDecimal.ONE) == 0));

        List<Map<String, Object>> cicdSamples = jsonService.read(
                savedSignal(saved, "cicd_success_flag").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(cicdSamples.stream().anyMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(BigDecimal.ZERO) == 0));

        List<Map<String, Object>> answerClaimSamples = jsonService.read(
                savedSignal(saved, "answer_claim_count").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(answerClaimSamples.stream().anyMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(new BigDecimal("4")) == 0));

        List<Map<String, Object>> hallucinationSamples = jsonService.read(
                savedSignal(saved, "hallucination_rate").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(hallucinationSamples.stream().anyMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(new BigDecimal("0.250000")) == 0));

        List<Map<String, Object>> configuredPresenceSamples = jsonService.read(
                savedSignal(saved, "has_prompt_version").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(configuredPresenceSamples.stream().allMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(BigDecimal.ONE) == 0));

        List<Map<String, Object>> configuredPairSamples = jsonService.read(
                savedSignal(saved, "prompt_response_pair_from_config").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(configuredPairSamples.stream().allMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(BigDecimal.ONE) == 0));

        List<Map<String, Object>> configuredLatencySamples = jsonService.read(
                savedSignal(saved, "configured_latency_ms").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(configuredLatencySamples.stream().allMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(new BigDecimal("1200")) == 0));

        List<Map<String, Object>> promptCaptureSamples = jsonService.read(
                savedSignal(saved, "prompt_capture").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(promptCaptureSamples.stream().allMatch(sample -> ((Map<?, ?>) sample.get("value")).containsKey("promptVersion")));

        List<Map<String, Object>> tokenBundleSamples = jsonService.read(
                savedSignal(saved, "token_usage_bundle").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(tokenBundleSamples.stream().anyMatch(sample -> ((Map<?, ?>) sample.get("value")).containsKey("prompt_tokens")));

        List<Map<String, Object>> configuredStatusSamples = jsonService.read(
                savedSignal(saved, "cicd_success_from_config").getSampleValues(),
                SAMPLE_VALUES,
                List.of()
        );
        assertTrue(configuredStatusSamples.stream().anyMatch(sample -> new BigDecimal(sample.get("value").toString()).compareTo(BigDecimal.ZERO) == 0));

        AgentOpsRawSignal savedUnsupported = savedSignal(saved, "unknown_signal");
        assertEquals(0, BigDecimal.ONE.compareTo(savedUnsupported.getMissingRate()));
        assertEquals("critical", savedUnsupported.getQualityStatus());
    }

    @Test
    void shouldSkipRefreshWhenNoRunsAreAvailable() {
        AgentOpsRawSignal promptTokens = signal("prompt_tokens");

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(promptTokens));
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt())).thenReturn(Flux.empty());

        StepVerifier.create(service.refreshFromRunReadModel())
                .expectNext(0)
                .verifyComplete();

        verify(rawSignalRepository, never()).save(any());
    }

    @Test
    void shouldMoveCpuBoundRefreshOffRepositoryEventLoop() {
        Scheduler repositoryEventLoop = Schedulers.newSingle("simulated-r2dbc");
        try {
            AgentOpsRawSignal promptTokens = signal("prompt_tokens");
            AgentRunReadModel run = run(
                    "SUCCESS",
                    "PASS",
                    100,
                    25,
                    0.01D,
                    Map.of("answer", "ok")
            );
            AtomicReference<String> saveThread = new AtomicReference<>();

            when(rawSignalRepository.findAllByOrderByCodeAsc())
                    .thenReturn(Flux.just(promptTokens).publishOn(repositoryEventLoop));
            when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt()))
                    .thenReturn(Flux.just(run).publishOn(repositoryEventLoop));
            when(rawSignalRepository.save(any())).thenAnswer(invocation -> {
                saveThread.set(Thread.currentThread().getName());
                return Mono.just(invocation.getArgument(0));
            });

            StepVerifier.create(service.refreshFromRunReadModel())
                    .expectNext(1)
                    .verifyComplete();

            assertNotNull(saveThread.get());
            assertTrue(
                    !saveThread.get().startsWith("simulated-r2dbc"),
                    () -> "CPU-bound signal refresh ran on repository event loop: "
                            + saveThread.get()
            );
        } finally {
            repositoryEventLoop.dispose();
        }
    }

    @Test
    void shouldParseEachRunPayloadOnlyOnceAcrossConfiguredSignals() {
        AgentOpsRawSignal promptThreshold = signal(
                "prompt_threshold",
                Map.of(
                        "operator", "threshold_flag",
                        "input", "prompt_tokens",
                        "condition", "gt",
                        "threshold", 50
                )
        );
        AgentOpsRawSignal completionThreshold = signal(
                "completion_threshold",
                Map.of(
                        "operator", "threshold_flag",
                        "input", "completion_tokens",
                        "condition", "gt",
                        "threshold", 10
                )
        );
        AgentRunReadModel run = run(
                "SUCCESS",
                "PASS",
                100,
                25,
                0.01D,
                Map.of("answer", "ok")
        );
        AgentOpsJsonService countingJsonService = spy(jsonService);
        service = new SourceDataCollectionService(
                rawSignalRepository,
                runReadModelRepository,
                countingJsonService,
                new MetricFormulaEvaluator()
        );
        when(rawSignalRepository.findAllByOrderByCodeAsc())
                .thenReturn(Flux.just(promptThreshold, completionThreshold));

        StepVerifier.create(service.collectNumericSignalValues(run))
                .assertNext(values -> {
                    assertEquals(BigDecimal.ONE, values.get("prompt_threshold"));
                    assertEquals(BigDecimal.ONE, values.get("completion_threshold"));
                })
                .verifyComplete();

        verify(countingJsonService, times(1)).toMap(run.inputPayload());
        verify(countingJsonService, times(1)).toMap(run.outputResult());
    }

    @Test
    void shouldReuseParsedPayloadAcrossPayloadLookupSignals() {
        AgentOpsRawSignal firstLookup = signal(
                "first_lookup",
                Map.of(
                        "operator", "payload_value",
                        "keys", List.of("firstValue"),
                        "valueType", "number"
                )
        );
        AgentOpsRawSignal secondLookup = signal(
                "second_lookup",
                Map.of(
                        "operator", "payload_value",
                        "keys", List.of("secondValue"),
                        "valueType", "number"
                )
        );
        AgentRunReadModel run = run(
                "SUCCESS",
                "PASS",
                100,
                25,
                0.01D,
                Map.of("firstValue", 11, "secondValue", 22)
        );
        AgentOpsJsonService countingJsonService = spy(jsonService);
        service = new SourceDataCollectionService(
                rawSignalRepository,
                runReadModelRepository,
                countingJsonService,
                new MetricFormulaEvaluator()
        );
        when(rawSignalRepository.findAllByOrderByCodeAsc())
                .thenReturn(Flux.just(firstLookup, secondLookup));

        StepVerifier.create(service.collectNumericSignalValues(run))
                .assertNext(values -> {
                    assertEquals(0, new BigDecimal("11").compareTo(values.get("first_lookup")));
                    assertEquals(0, new BigDecimal("22").compareTo(values.get("second_lookup")));
                })
                .verifyComplete();

        verify(countingJsonService, times(1)).toMap(run.inputPayload());
        verify(countingJsonService, times(1)).toMap(run.outputResult());
    }

    @Test
    void shouldNotReplaceMissingExplicitVerdictWithSuccessfulRunStatus() {
        AgentOpsRawSignal scenarioPassFlag = signal(
                "scenario_pass_flag",
                Map.of("operator", "status_flag", "input", "verdict")
        );
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("metrics-fetcher")
                .status("SUCCESS")
                .verdict(null)
                .durationMs(80L)
                .startedAt(OffsetDateTime.now())
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of("available", true)))
                .build();
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(scenarioPassFlag));

        StepVerifier.create(service.collectNumericSignalValues(run))
                .assertNext(values -> assertTrue(values.isEmpty()))
                .verifyComplete();
    }

    @Test
    void shouldCollectOutputOnlySignalFromAgentResultAndIgnoreSameInputKey() {
        AgentOpsRawSignal evaluatedActions = signal(
                "planning_evaluated_action_count",
                Map.of(
                        "operator", "output_payload_value",
                        "keys", List.of("planning_evaluated_action_count"),
                        "valueType", "number"
                )
        );
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("executive-governor")
                .status("SUCCESS")
                .inputPayload(jsonService.toJson(Map.of("planning_evaluated_action_count", 999)))
                .outputResult(jsonService.toJson(Map.of("planning_evaluated_action_count", 10)))
                .build();
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(evaluatedActions));

        StepVerifier.create(service.collectNumericSignalValues(run))
                .assertNext(values -> assertEquals(
                        0,
                        new BigDecimal("10").compareTo(values.get("planning_evaluated_action_count"))
                ))
                .verifyComplete();

        AgentRunReadModel inputOnly = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("executive-governor")
                .status("SUCCESS")
                .inputPayload(jsonService.toJson(Map.of("planning_evaluated_action_count", 999)))
                .outputResult(jsonService.toJson(Map.of()))
                .build();

        StepVerifier.create(service.collectNumericSignalValues(inputOnly))
                .assertNext(values -> assertTrue(values.isEmpty()))
                .verifyComplete();
    }

    @Test
    void shouldDeriveFailedRunsFromTheAuthoritativeRunStatus() {
        AgentOpsRawSignal failedRuns = signal(
                "failed_runs",
                Map.of("operator", "failure_status_flag")
        );
        AgentRunReadModel success = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("performance-bottleneck-finder")
                .status("SUCCESS")
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of()))
                .build();
        AgentRunReadModel failure = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("performance-bottleneck-finder")
                .status("FAILED")
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of()))
                .build();
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(failedRuns));

        StepVerifier.create(service.collectNumericSignalValues(success))
                .assertNext(values -> assertEquals(BigDecimal.ZERO, values.get("failed_runs")))
                .verifyComplete();
        StepVerifier.create(service.collectNumericSignalValues(failure))
                .assertNext(values -> assertEquals(BigDecimal.ONE, values.get("failed_runs")))
                .verifyComplete();
    }

    @Test
    void shouldMaterializeLongAnswerAsBooleanFlagInsteadOfResponseLength() {
        AgentOpsRawSignal longAnswer = signal(
                "long_answer",
                Map.of(
                        "operator", "threshold_flag",
                        "input", "response_length",
                        "condition", "gt",
                        "threshold", 2000
                )
        );
        AgentRunReadModel shortRun = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("knowledge-consistency-guardian")
                .status("SUCCESS")
                .inputPayload(jsonService.toJson(Map.of("documents", List.of("a", "b"))))
                .outputResult(jsonService.toJson(Map.of("response", "Короткий ответ")))
                .build();
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(longAnswer));

        StepVerifier.create(service.collectNumericSignalValues(shortRun))
                .assertNext(values -> assertEquals(BigDecimal.ZERO, values.get("long_answer")))
                .verifyComplete();
    }

    private AgentOpsRawSignal savedSignal(List<AgentOpsRawSignal> signals, String code) {
        return signals.stream()
                .filter(signal -> code.equals(signal.getCode()))
                .findFirst()
                .orElseThrow();
    }

    private AgentRunReadModel run(
            String status,
            String verdict,
            Integer inputTokens,
            Integer outputTokens,
            Double costUsd,
            Map<String, Object> output
    ) {
        return AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("support-agent")
                .status(status)
                .verdict(verdict)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .totalTokens(inputTokens == null || outputTokens == null ? null : inputTokens + outputTokens)
                .costUsd(costUsd)
                .durationMs(1_200L)
                .startedAt(OffsetDateTime.now().minusSeconds(30))
                .modelName("gpt-test")
                .inputPayload(jsonService.toJson(Map.of(
                        "promptVersion", "v1",
                        "messages", List.of(Map.of("role", "user", "content", "hello"))
                )))
                .outputResult(jsonService.toJson(output))
                .build();
    }

    private AgentOpsRawSignal signal(String code) {
        return signal(code, Map.of());
    }

    private AgentOpsRawSignal signal(String code, Map<String, Object> formulaConfig) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(code)
                .category("test")
                .dataType("decimal")
                .unit("count")
                .frequency("per_run")
                .required(true)
                .qualityThresholds(jsonService.toJson(Map.of(
                        "missingRateWarning", BigDecimal.valueOf(0.001),
                        "missingRateCritical", BigDecimal.valueOf(0.01),
                        "freshnessWarningSeconds", 300,
                        "freshnessCriticalSeconds", 900
                )))
                .sampleValues(jsonService.toJson(List.of()))
                .formulaConfig(jsonService.toJson(formulaConfig))
                .qualityStatus("good")
                .missingRate(BigDecimal.ZERO)
                .build();
    }

    private AgentOpsRawSignal derivedSignal(String code, List<String> sourceSignalCodes, String formula, Map<String, Object> formulaConfig) {
        AgentOpsRawSignal signal = signal(code);
        signal.setSignalType("derived");
        signal.setSourceSignalCodes(jsonService.toJson(sourceSignalCodes));
        signal.setFormula(formula);
        signal.setFormulaConfig(jsonService.toJson(formulaConfig));
        return signal;
    }
}
