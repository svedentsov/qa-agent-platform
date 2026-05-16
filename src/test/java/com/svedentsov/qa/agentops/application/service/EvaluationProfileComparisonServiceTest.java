package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfileAgentTypeRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationRuleEnvironmentOverrideRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationProfileComparisonServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("95000000-0000-0000-0000-000000000001");
    private static final UUID BASE_MODEL_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID BASE_VERSION_ID = UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final UUID SECURITY_MODEL_ID = UUID.fromString("93000000-0000-0000-0000-000000000001");
    private static final UUID SECURITY_VERSION_ID = UUID.fromString("93000000-0000-0000-0000-000000000002");
    private static final UUID RUN_ID = UUID.fromString("95000000-0000-0000-0000-000000000002");
    private static final UUID SCORECARD_ID = UUID.fromString("95000000-0000-0000-0000-000000000003");

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;
    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;
    @Mock
    private AgentOpsEvaluationProfileAgentTypeRepository agentTypeRepository;
    @Mock
    private AgentOpsEvaluationRuleEnvironmentOverrideRepository overrideRepository;
    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository metricRuleRepository;
    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;
    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentOpsScenarioPackageRepository scenarioPackageRepository;
    @Mock
    private ScoringRuleResolver scoringRuleResolver;
    @Mock
    private ScoringEngine scoringEngine;
    @Mock
    private ScoringSimulationResponseMapper scoringResponseMapper;
    @Mock
    private ScoreVerdictThresholdService verdictThresholdService;
    @Mock
    private ScoringSettingsResolver scoringSettingsResolver;
    @Mock
    private FormulaScoringService formulaScoringService;

    private EvaluationProfileComparisonService service;

    @BeforeEach
    void setUp() {
        service = new EvaluationProfileComparisonService(
                versionRepository,
                modelRepository,
                agentTypeRepository,
                overrideRepository,
                metricRuleRepository,
                groupRuleRepository,
                scorecardRepository,
                metricResultRepository,
                runReadModelRepository,
                scenarioPackageRepository,
                scoringRuleResolver,
                scoringEngine,
                scoringResponseMapper,
                verdictThresholdService,
                scoringSettingsResolver,
                formulaScoringService,
                new AgentOpsJsonService(new ObjectMapper())
        );
    }

    @Test
    void shouldUseLatestProjectRunWhenRunIdIsNotProvided() {
        AgentOpsEvaluationModel baseModel = model(BASE_MODEL_ID, "Универсальный", "universal-default", "universal");
        AgentOpsEvaluationModel securityModel = model(SECURITY_MODEL_ID, "Агент безопасности", "security-agent", "security");
        AgentOpsEvaluationModelVersion baseVersion = version(BASE_VERSION_ID, BASE_MODEL_ID, "3.2.1");
        AgentOpsEvaluationModelVersion securityVersion = version(SECURITY_VERSION_ID, SECURITY_MODEL_ID, "2.4.0");
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(SCORECARD_ID)
                .projectId(PROJECT_ID)
                .modelVersionId(BASE_VERSION_ID)
                .runId(RUN_ID)
                .agentName("policy-agent")
                .agentLevel("L3")
                .verdict("pass")
                .calculatedAt(OffsetDateTime.parse("2026-05-15T12:00:00Z"))
                .build();

        when(versionRepository.findById(BASE_VERSION_ID)).thenReturn(Mono.just(baseVersion));
        when(versionRepository.findById(SECURITY_VERSION_ID)).thenReturn(Mono.just(securityVersion));
        when(modelRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(baseModel, securityModel));
        when(agentTypeRepository.findByModelIds(any(UUID[].class))).thenReturn(Flux.empty());
        when(scoringRuleResolver.resolveGroupRules(any())).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolve(any())).thenReturn(Mono.just(List.of()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(any())).thenReturn(Flux.empty());
        when(metricRuleRepository.findByModelVersionIdOrderBySortOrderAsc(any())).thenReturn(Flux.empty());
        when(scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(scorecardRepository.findRecentWithRunId(eq(PROJECT_ID), anyInt())).thenReturn(Flux.just(scorecard));
        when(scorecardRepository.findRecentWithRunIdForModelVersions(isNull(), any(UUID[].class), anyInt())).thenReturn(Flux.empty());
        when(scorecardRepository.findRecentWithRunId(isNull(), anyInt())).thenReturn(Flux.empty());
        when(metricResultRepository.findByScorecardId(SCORECARD_ID)).thenReturn(Flux.just(metricResult("policy_compliance", "Соблюдение политик", "compliance", BigDecimal.valueOf(0.94))));
        when(runReadModelRepository.findRunById(RUN_ID, PROJECT_ID)).thenReturn(Mono.empty());
        when(verdictThresholdService.resolve(any())).thenReturn(new ScoreVerdictThresholds(BigDecimal.valueOf(80), BigDecimal.valueOf(65), BigDecimal.valueOf(50)));
        when(scoringSettingsResolver.resolve(any())).thenReturn(ScoringSettings.defaults());
        when(scoringEngine.calculate(any(), anyList(), anyMap(), any(), any())).thenReturn(scoringResult());
        when(formulaScoringService.applyFormula(any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(scoringResponseMapper.map(any(), any(), eq(RUN_ID))).thenAnswer(invocation -> {
            AgentOpsEvaluationModelVersion currentVersion = invocation.getArgument(0);
            BigDecimal score = currentVersion.getId().equals(SECURITY_VERSION_ID) ? BigDecimal.valueOf(92) : BigDecimal.valueOf(84);
            return simulation(currentVersion.getId(), score);
        });

        EvaluationProfileComparisonResponse response = service.compare(
                PROJECT_ID,
                List.of(BASE_VERSION_ID, SECURITY_VERSION_ID),
                BASE_VERSION_ID,
                null,
                null,
                false,
                false
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.runExample()).isNotNull();
        assertThat(response.runExample().runId()).isEqualTo(RUN_ID);
        assertThat(response.warnings()).anySatisfy(warning ->
                assertThat(warning).contains("ID запуска не указан").contains(RUN_ID.toString())
        );
        assertThat(response.scores())
                .extracting(EvaluationProfileComparisonResponse.ProfileScoreDto::modelVersionId)
                .containsExactly(BASE_VERSION_ID, SECURITY_VERSION_ID);
        assertThat(response.scores())
                .filteredOn(score -> SECURITY_VERSION_ID.equals(score.modelVersionId()))
                .first()
                .extracting(EvaluationProfileComparisonResponse.ProfileScoreDto::totalScore)
                .satisfies(score -> assertThat((BigDecimal) score).isEqualByComparingTo(BigDecimal.valueOf(92)));
    }

    private AgentOpsEvaluationModel model(UUID id, String name, String profileCode, String domainCode) {
        return AgentOpsEvaluationModel.builder()
                .id(id)
                .projectId(PROJECT_ID)
                .name(name)
                .description(name)
                .status("active")
                .profileCode(profileCode)
                .domainCode(domainCode)
                .publishedVersionId(profileCode.equals("security-agent") ? SECURITY_VERSION_ID : BASE_VERSION_ID)
                .build();
    }

    private AgentOpsEvaluationModelVersion version(UUID id, UUID modelId, String version) {
        return AgentOpsEvaluationModelVersion.builder()
                .id(id)
                .modelId(modelId)
                .version(version)
                .status("published")
                .build();
    }

    private AgentOpsMetricResult metricResult(String code, String name, String groupCode, BigDecimal rawValue) {
        return AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(SCORECARD_ID)
                .modelVersionId(BASE_VERSION_ID)
                .projectId(PROJECT_ID)
                .metricCode(code)
                .metricName(name)
                .groupCode(groupCode)
                .rawValue(rawValue)
                .normalizedScore(BigDecimal.valueOf(94))
                .build();
    }

    private ScoringResult scoringResult() {
        return ScoringResult.builder()
                .modelVersionId(BASE_VERSION_ID)
                .totalScore(BigDecimal.valueOf(84))
                .verdict(ScoreVerdict.PASS)
                .groupScores(List.of())
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();
    }

    private ScoringSimulationResponse simulation(UUID versionId, BigDecimal totalScore) {
        return ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .sourceRunId(RUN_ID)
                .totalScore(totalScore)
                .verdict("pass")
                .groupScores(List.of())
                .metricScores(List.of(ScoringSimulationResponse.MetricScoreDto.builder()
                        .metricCode("policy_compliance")
                        .metricName("Соблюдение политик")
                        .rawValue(BigDecimal.valueOf(0.94))
                        .normalizedScore(totalScore)
                        .build()))
                .hardGateResults(List.of())
                .build();
    }
}
