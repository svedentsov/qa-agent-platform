package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfileAgentTypeRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationRuleEnvironmentOverrideRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDomainLinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DomainProfileQueryServiceTest {

    @Mock
    private AgentOpsEvaluationDomainRepository domainRepository;

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationProfileAgentTypeRepository agentTypeRepository;

    @Mock
    private AgentOpsEvaluationRuleEnvironmentOverrideRepository overrideRepository;

    @Mock
    private AgentOpsMetricDomainLinkRepository metricDomainLinkRepository;

    @Mock
    private EvaluationModelQueryService evaluationModelQueryService;

    @Mock
    private AgentRegistryService agentRegistryService;

    private DomainProfileQueryService service;

    @BeforeEach
    void setUp() {
        service = new DomainProfileQueryService(
                domainRepository,
                modelRepository,
                versionRepository,
                groupRuleRepository,
                ruleRepository,
                agentTypeRepository,
                overrideRepository,
                metricDomainLinkRepository,
                evaluationModelQueryService,
                agentRegistryService,
                new DomainProfileConflictService(),
                new DomainProfilePreviewService()
        );
    }

    @Test
    void shouldReturnEmptyWorkspaceWithRequestedDomainAndEnvironment() {
        UUID projectId = UUID.randomUUID();
        when(domainRepository.findActive()).thenReturn(Flux.just(AgentOpsEvaluationDomain.builder()
                .id(UUID.randomUUID())
                .code("rag")
                .name("RAG")
                .status("active")
                .build()));
        when(modelRepository.findDomainProfiles(projectId, null)).thenReturn(Flux.empty());
        when(overrideRepository.findDistinctEnvironments()).thenReturn(Flux.just("Prod"));
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(new AgentDefinition(
                "rag-test-data-generator",
                "Генератор тестовых данных RAG",
                "com.example.Agent",
                AgentLevel.L3,
                AgentCategory.TESTING,
                List.of("rag"),
                null,
                null,
                null,
                null
        )));

        StepVerifier.create(service.getWorkspace(projectId, "RAG", null, "Stage"))
                .assertNext(workspace -> {
                    assertThat(workspace.selectedDomainCode()).isEqualTo("rag");
                    assertThat(workspace.selectedEnvironment()).isEqualTo("Stage");
                    assertThat(workspace.environments()).containsExactly("Prod", "Stage");
                    assertThat(workspace.profiles()).isEmpty();
                    assertThat(workspace.matrix().totals().metricCount()).isZero();
                    assertThat(workspace.inspector().supportedAgentTypes())
                            .extracting(DomainProfilesWorkspaceResponse.SupportedAgentTypeDto::name)
                            .containsExactly("rag-test-data-generator");
                    assertThat(workspace.preview()).containsEntry("профиль", null);
                })
                .verifyComplete();
    }
}
