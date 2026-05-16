package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.SignalQualityRuleUpsertRequest;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleGroupRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalQualityRuleCommandServiceTest {

    @Mock
    private AgentOpsSignalQualityRuleRepository ruleRepository;

    @Mock
    private AgentOpsSignalQualityRuleGroupRepository groupRepository;

    @Mock
    private AgentOpsEvaluationDomainRepository domainRepository;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    private SignalQualityRuleCommandService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new SignalQualityRuleCommandService(
                ruleRepository,
                groupRepository,
                domainRepository,
                auditService,
                actorResolver,
                jsonService,
                new SignalQualityResponseMapper(jsonService)
        );
    }

    @Test
    void shouldCreateRuleWithoutSyntheticGroupWhenGroupIsNotSelected() {
        SignalQualityRuleUpsertRequest request = new SignalQualityRuleUpsertRequest(
                "Latency Present",
                "Latency is present",
                null,
                "latency_ms",
                "must_be_present",
                Map.of(),
                "critical",
                "block_metric_calculation",
                "customer-support",
                null,
                List.of("p95_latency_sec"),
                true,
                "qa-user"
        );

        when(actorResolver.resolve("qa-user")).thenReturn(Mono.just("qa-user"));
        when(ruleRepository.findByCode("latency_present")).thenReturn(Mono.empty());
        when(domainRepository.findByCode("customer-support")).thenReturn(Mono.just(AgentOpsEvaluationDomain.builder()
                .id(UUID.randomUUID())
                .code("customer-support")
                .build()));
        when(ruleRepository.save(any(AgentOpsSignalQualityRule.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditService.record(eq(null), eq("signal_quality_rule"), any(), eq("create"), eq("qa-user"), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.createRule(request))
                .assertNext(response -> {
                    org.assertj.core.api.Assertions.assertThat(response.groupId()).isNull();
                    org.assertj.core.api.Assertions.assertThat(response.groupCode()).isNull();
                    org.assertj.core.api.Assertions.assertThat(response.groupName()).isNull();
                    org.assertj.core.api.Assertions.assertThat(response.domain()).isEqualTo("customer-support");
                })
                .verifyComplete();

        verify(groupRepository, never()).findById(any(UUID.class));
    }
}
