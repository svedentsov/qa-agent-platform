package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityCheckRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityProfileRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityViolationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
class SignalQualityCheckServiceTest {

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;
    @Mock
    private AgentOpsRunLineageEventRepository lineageEventRepository;
    @Mock
    private AgentOpsSignalQualityRuleRepository ruleRepository;
    @Mock
    private AgentOpsSignalQualityProfileRepository profileRepository;
    @Mock
    private AgentOpsSignalQualityCheckRepository checkRepository;
    @Mock
    private AgentOpsSignalQualityViolationRepository violationRepository;
    @Mock
    private SignalMetricMappingService signalMetricMappingService;
    @Mock
    private RunSignalValueService runSignalValueService;
    @Mock
    private SignalQualityRuleEngine ruleEngine;
    @Mock
    private SignalQualityResponseMapper responseMapper;
    @Mock
    private AgentOpsActorResolver actorResolver;
    @Mock
    private ScoringRuleResolver scoringRuleResolver;
    @Spy
    private AgentOpsJsonService jsonService = new AgentOpsJsonService(
            new ObjectMapper().findAndRegisterModules()
    );

    @InjectMocks
    private SignalQualityCheckService service;

    @Test
    void shouldExcludeQualityRulesForMetricsOutsideSelectedEvaluationModel() {
        AgentOpsSignalQualityRule citationRule = rule(
                "citation_required",
                List.of("citation_coverage")
        );
        AgentOpsSignalQualityRule latencyRule = rule(
                "latency_non_negative",
                List.of("p95_latency_sec")
        );
        AgentOpsSignalQualityRule globalRule = rule("runtime_status_present", List.of());

        List<AgentOpsSignalQualityRule> filtered = service.filterRulesForModel(
                List.of(citationRule, latencyRule, globalRule),
                List.of(ScoringMetricRule.builder().metricCode("p95_latency_sec").build())
        );

        assertEquals(
                List.of("latency_non_negative", "runtime_status_present"),
                filtered.stream().map(AgentOpsSignalQualityRule::getCode).toList()
        );
    }

    private AgentOpsSignalQualityRule rule(String code, List<String> metricCodes) {
        return AgentOpsSignalQualityRule.builder()
                .code(code)
                .metricCodes(jsonService.toJson(metricCodes))
                .enabled(true)
                .build();
    }
}
