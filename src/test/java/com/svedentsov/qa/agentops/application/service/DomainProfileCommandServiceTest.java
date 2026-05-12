package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.DomainProfileCreateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfileAgentTypeRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationRuleEnvironmentOverrideRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class DomainProfileCommandServiceTest {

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
    private AgentOpsActorResolver actorResolver;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private AgentOpsJsonService jsonService;

    @Mock
    private DomainProfileQueryService queryService;

    private DomainProfileCommandService service;

    @BeforeEach
    void setUp() {
        service = new DomainProfileCommandService(
                modelRepository,
                versionRepository,
                groupRuleRepository,
                ruleRepository,
                agentTypeRepository,
                overrideRepository,
                actorResolver,
                auditService,
                jsonService,
                queryService
        );
    }

    @Test
    void shouldRejectProfileWithoutName() {
        StepVerifier.create(service.createProfile(DomainProfileCreateRequest.builder()
                        .domainCode("rag")
                        .name(" ")
                        .build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Название профиля обязательно"))
                .verify();
    }

    @Test
    void shouldRejectEnvironmentOverrideWithoutRuleId() {
        StepVerifier.create(service.upsertEnvironmentOverride(UUID.randomUUID(), DomainProfileEnvironmentOverrideRequest.builder()
                        .environment("Prod")
                        .build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Идентификатор правила обязателен"))
                .verify();
    }

    @Test
    void shouldRejectEnvironmentOverrideWithoutEnvironment() {
        DomainProfileEnvironmentOverrideRequest request = DomainProfileEnvironmentOverrideRequest.builder()
                .ruleId(UUID.randomUUID())
                .environment(" ")
                .build();

        assertThatThrownBy(() -> service.upsertEnvironmentOverride(UUID.randomUUID(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Среда обязательна");
    }
}
