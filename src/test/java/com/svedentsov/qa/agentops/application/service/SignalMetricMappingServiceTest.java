package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.SignalMetricMappingExplainRequest;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalMetricMappingServiceTest {

    @Mock
    private AgentOpsRawSignalRepository signalRepository;

    @Mock
    private AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private ScoringRuleResolver scoringRuleResolver;

    private AgentOpsJsonService jsonService;
    private SignalMetricMappingService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new SignalMetricMappingService(
                signalRepository,
                signalMetricLinkRepository,
                metricDefinitionRepository,
                metricGroupRepository,
                runReadModelRepository,
                scoringRuleResolver,
                new MetricFormulaEvaluator(),
                new MetricNormalizationService(),
                new MetricThresholdEvaluator(),
                jsonService
        );
    }

    @Test
    void shouldBuildSelectedHallucinationChainWithScoreImpact() {
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsRawSignal unsupportedClaims = rawSignal("unsupported_claim_count", "Unsupported Claims");
        AgentOpsRawSignal answerClaims = rawSignal("answer_claim_count", "Answer Claims");
        AgentOpsRawSignal hallucinationRate = derivedSignal(
                "hallucination_rate",
                "Hallucination Rate",
                List.of("unsupported_claim_count", "answer_claim_count"),
                "unsupported_claim_count / answer_claim_count",
                Map.of(
                        "operator", "ratio",
                        "numerator", "unsupported_claim_count",
                        "denominator", "answer_claim_count"
                )
        );
        AgentOpsMetricGroup quality = metricGroup("quality", "Quality");
        AgentOpsMetricDefinition hallucinationRisk = metric(
                "hallucination_risk",
                "Hallucination Risk",
                quality.getId(),
                true,
                Map.of("thresholdBands", List.of(
                        band("excellent", "Отлично", null, "0.05", "positive", "100", false),
                        band("good", "Хорошо", "0.05", "0.15", "positive", "50", false),
                        band("warning", "Требует внимания", "0.15", "0.30", "warning", "0", false),
                        band("bad", "Плохо", "0.30", null, "negative", "-100", true)
                ))
        );
        AgentOpsRawSignalMetricLink link = link(hallucinationRate.getId(), hallucinationRisk.getId());
        ScoringMetricRule rule = ScoringMetricRule.builder()
                .metricId(hallucinationRisk.getId())
                .groupId(quality.getId())
                .metricCode("hallucination_risk")
                .metricName("Hallucination Risk")
                .groupCode("quality")
                .groupName("Quality")
                .unit("ratio")
                .direction(MetricDirection.LOWER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(25))
                .minValue(BigDecimal.ZERO)
                .targetValue(new BigDecimal("0.05"))
                .warnThreshold(new BigDecimal("0.15"))
                .failThreshold(new BigDecimal("0.30"))
                .aggregation("avg")
                .normalization("min_max_inverse")
                .hardGate(true)
                .build();

        when(signalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(answerClaims, hallucinationRate, unsupportedClaims));
        when(signalMetricLinkRepository.findAll()).thenReturn(Flux.just(link));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(hallucinationRisk));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(quality));
        when(scoringRuleResolver.resolve(modelVersionId)).thenReturn(Mono.just(List.of(rule)));

        StepVerifier.create(service.explain(
                        "hallucination_rate__hallucination_risk",
                        new SignalMetricMappingExplainRequest(
                                modelVersionId,
                                null,
                                null,
                                null,
                                null,
                                Map.of(
                                        "unsupported_claim_count", BigDecimal.valueOf(7),
                                        "answer_claim_count", BigDecimal.valueOf(23)
                                ),
                                Map.of()
                        )
                ))
                .assertNext(chain -> {
                    assertEquals("hallucination_rate__hallucination_risk", chain.mappingId());
                    assertEquals(4, chain.chain().size());
                    assertEquals("unsupported_claim_count / answer_claim_count", chain.equation());
                    assertEquals(new BigDecimal("0.304348"), chain.runExample().value());
                    assertEquals("FAIL", chain.scoreImpact().status());
                    assertEquals(new BigDecimal("0.2500"), chain.scoreImpact().weight());
                    assertEquals(new BigDecimal("-0.2500"), chain.scoreImpact().impactDelta());
                    assertTrue(chain.thresholdBands().stream()
                            .anyMatch(band -> "bad".equals(band.code()) && band.matched() && band.hardGate()));
                    assertTrue(chain.meaning().contains("контроля качества"));
                    assertFalse(chain.recommendations().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldFilterMappingsOnBackend() {
        AgentOpsRawSignal latency = rawSignal("latency_ms", "Latency");
        AgentOpsMetricGroup performance = metricGroup("performance", "Performance");
        AgentOpsMetricDefinition p95Latency = metric("p95_latency_sec", "P95 Latency", performance.getId(), false, Map.of());
        AgentOpsMetricDefinition unrelated = metric("determinism", "Determinism", performance.getId(), false, Map.of());

        when(signalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(latency));
        when(signalMetricLinkRepository.findAll()).thenReturn(Flux.just(
                link(latency.getId(), p95Latency.getId()),
                link(latency.getId(), unrelated.getId())
        ));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(p95Latency, unrelated));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(performance));

        StepVerifier.create(service.getMappings(
                        "latency",
                        "performance",
                        "Infra",
                        "active",
                        false,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0,
                        10,
                        "metric"
                ))
                .assertNext(response -> {
                    assertEquals(1, response.items().size());
                    assertEquals("latency_ms__p95_latency_sec", response.items().getFirst().mappingId());
                    assertEquals(2, response.summary().totalMappings());
                    assertEquals(1, response.pageMeta().total());
                    assertNotNull(response.selectedChain());
                })
                .verifyComplete();
    }

    @Test
    void shouldSuppressRawLinksCoveredByDerivedChain() {
        AgentOpsRawSignal unsupportedClaims = rawSignal("unsupported_claim_count", "Unsupported Claims");
        AgentOpsRawSignal answerClaims = rawSignal("answer_claim_count", "Answer Claims");
        AgentOpsRawSignal hallucinationRate = derivedSignal(
                "hallucination_rate",
                "Hallucination Rate",
                List.of("unsupported_claim_count", "answer_claim_count"),
                "unsupported_claim_count / answer_claim_count",
                Map.of(
                        "operator", "ratio",
                        "numerator", "unsupported_claim_count",
                        "denominator", "answer_claim_count"
                )
        );
        AgentOpsMetricGroup quality = metricGroup("quality", "Quality");
        AgentOpsMetricDefinition hallucinationRisk = metric("hallucination_risk", "Hallucination Risk", quality.getId(), true, Map.of());

        when(signalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(answerClaims, hallucinationRate, unsupportedClaims));
        when(signalMetricLinkRepository.findAll()).thenReturn(Flux.just(
                link(hallucinationRate.getId(), hallucinationRisk.getId()),
                link(unsupportedClaims.getId(), hallucinationRisk.getId()),
                link(answerClaims.getId(), hallucinationRisk.getId())
        ));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(hallucinationRisk));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(quality));

        StepVerifier.create(service.getMappings(
                        null,
                        null,
                        null,
                        null,
                        false,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0,
                        10,
                        "metric"
                ))
                .assertNext(response -> {
                    assertEquals(1, response.items().size());
                    assertEquals(1, response.pageMeta().total());
                    assertEquals(1, response.summary().totalMappings());
                    assertEquals("hallucination_rate__hallucination_risk", response.items().getFirst().mappingId());
                    assertEquals(2, response.items().getFirst().rawSignals().size());
                    assertTrue(response.items().getFirst().rawSignals().stream()
                            .anyMatch(signal -> "unsupported_claim_count".equals(signal.code())));
                    assertTrue(response.items().getFirst().rawSignals().stream()
                            .anyMatch(signal -> "answer_claim_count".equals(signal.code())));
                })
                .verifyComplete();
    }

    private AgentOpsRawSignal rawSignal(String code, String displayName) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(displayName)
                .category("quality")
                .signalType("raw")
                .status("active")
                .dataType("decimal")
                .unit("count")
                .domains(jsonService.toJson(List.of("QA")))
                .build();
    }

    private AgentOpsRawSignal derivedSignal(
            String code,
            String displayName,
            List<String> sourceCodes,
            String formula,
            Map<String, Object> formulaConfig
    ) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(displayName)
                .category("quality")
                .signalType("derived")
                .status("active")
                .dataType("decimal")
                .unit("ratio")
                .domains(jsonService.toJson(List.of("QA", "Safety")))
                .sourceSignalCodes(jsonService.toJson(sourceCodes))
                .formula(formula)
                .formulaConfig(jsonService.toJson(formulaConfig))
                .build();
    }

    private AgentOpsMetricGroup metricGroup(String code, String name) {
        return AgentOpsMetricGroup.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .displayNameEn(name)
                .displayNameRu(name)
                .sortOrder(10)
                .build();
    }

    private AgentOpsMetricDefinition metric(
            String code,
            String name,
            UUID groupId,
            boolean hardGate,
            Map<String, Object> formulaConfig
    ) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .groupId(groupId)
                .unit(code.contains("latency") ? "sec" : "ratio")
                .direction(code.contains("latency") || code.contains("risk") ? "lower_is_better" : "higher_is_better")
                .defaultAggregation("avg")
                .formula(code)
                .formulaConfig(jsonService.toJson(formulaConfig))
                .normalization("min_max_inverse")
                .passThreshold(new BigDecimal("0.05"))
                .warnThreshold(new BigDecimal("0.15"))
                .failThreshold(new BigDecimal("0.30"))
                .defaultHardGate(hardGate)
                .status("active")
                .active(true)
                .domains(jsonService.toJson(List.of(code.contains("latency") ? "Infra" : "Safety")))
                .build();
    }

    private AgentOpsRawSignalMetricLink link(UUID signalId, UUID metricId) {
        return AgentOpsRawSignalMetricLink.builder()
                .id(UUID.randomUUID())
                .signalId(signalId)
                .metricId(metricId)
                .role("primary")
                .confidence(new BigDecimal("0.95"))
                .build();
    }

    private Map<String, Object> band(
            String code,
            String label,
            String minInclusive,
            String maxInclusive,
            String level,
            String scoreImpactPercent,
            boolean hardGate
    ) {
        Map<String, Object> band = new LinkedHashMap<>();
        band.put("code", code);
        band.put("label", label);
        band.put("minInclusive", minInclusive);
        band.put("maxInclusive", maxInclusive);
        band.put("level", level);
        band.put("scoreImpactPercent", scoreImpactPercent);
        band.put("hardGate", hardGate);
        return band;
    }
}
