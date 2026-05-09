package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.SignalDomainUsageMatrixResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDomainLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDomainLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.signalusage.entity.AgentOpsSignalDomain;
import com.svedentsov.qa.agentops.domain.signalusage.entity.AgentOpsSignalDomainUsageRule;
import com.svedentsov.qa.agentops.domain.signalusage.repository.AgentOpsSignalDomainRepository;
import com.svedentsov.qa.agentops.domain.signalusage.repository.AgentOpsSignalDomainUsageRuleRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalDomainUsageMatrixServiceTest {

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    @Mock
    private AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricDomainLinkRepository metricDomainLinkRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository metricRuleRepository;

    @Mock
    private AgentOpsSignalDomainRepository domainRepository;

    @Mock
    private AgentOpsSignalDomainUsageRuleRepository usageRuleRepository;

    @Mock
    private AgentOpsSignalSourceRepository signalSourceRepository;

    @Mock
    private AgentOpsAuditService auditService;

    private SignalDomainUsageMatrixService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new SignalDomainUsageMatrixService(
                rawSignalRepository,
                signalMetricLinkRepository,
                metricDefinitionRepository,
                metricDomainLinkRepository,
                metricRuleRepository,
                domainRepository,
                usageRuleRepository,
                signalSourceRepository,
                new SignalDomainUsageValidationService(),
                auditService,
                jsonService,
                new AgentOpsActorResolver(new com.svedentsov.qa.shared.security.SecurityContextAccessor("qa-test"))
        );
    }

    @Test
    void shouldCalculateRequiredHardGateOptionalAndNotUsedStatuses() {
        UUID signalId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        stubMatrixData(
                signal(signalId, true, Json.of("[]")),
                metric(metricId),
                link(signalId, metricId),
                domainLink(metricId, "security"),
                hardGateRule(metricId),
                Flux.empty()
        );

        StepVerifier.create(service.getMatrix(SignalDomainUsageMatrixQuery.builder().build()))
                .assertNext(response -> {
                    SignalDomainUsageMatrixResponse.RowDto row = response.rows().getFirst();
                    assertEquals("NOT_USED", cell(row, "universal").usageStatus());
                    assertEquals("HARD_GATE_SOURCE", cell(row, "security").usageStatus());
                    assertEquals("NOT_USED", cell(row, "finance").usageStatus());
                    assertTrue(cell(row, "security").hardGate());
                    assertFalse(cell(row, "finance").hardGate());
                    assertEquals(0, response.summary().requiredCells());
                    assertEquals(1, response.summary().hardGateCells());
                })
                .verifyComplete();
    }

    @Test
    void shouldInheritRequiredParentStatusAndMarkExplicitOverride() {
        UUID signalId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        stubMatrixData(
                signal(signalId, true, Json.of("[\"Universal\"]")),
                metric(metricId),
                link(signalId, metricId),
                domainLink(metricId, "universal"),
                includedRule(metricId),
                Flux.just(AgentOpsSignalDomainUsageRule.builder()
                        .signalId(signalId)
                        .domainCode("qa")
                        .usageStatus("OPTIONAL")
                        .overrideReason("QA treats this signal as supporting context.")
                        .changedBy("tester")
                        .build())
        );

        StepVerifier.create(service.getMatrix(SignalDomainUsageMatrixQuery.builder().build()))
                .assertNext(response -> {
                    SignalDomainUsageMatrixResponse.RowDto row = response.rows().getFirst();
                    assertEquals("REQUIRED", cell(row, "universal").usageStatus());
                    assertEquals("INHERITED", cell(row, "security").usageStatus());
                    assertTrue(cell(row, "security").inherited());
                    assertEquals("OPTIONAL", cell(row, "qa").usageStatus());
                    assertTrue(cell(row, "qa").overridden());
                    assertEquals("QA treats this signal as supporting context.", cell(row, "qa").overrideReason());
                })
                .verifyComplete();
    }

    private void stubMatrixData(
            AgentOpsRawSignal signal,
            AgentOpsMetricDefinition metric,
            AgentOpsRawSignalMetricLink link,
            AgentOpsMetricDomainLink domainLink,
            AgentOpsEvaluationModelMetricRule metricRule,
            Flux<AgentOpsSignalDomainUsageRule> usageRules
    ) {
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(signal));
        when(signalMetricLinkRepository.findAll()).thenReturn(Flux.just(link));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(metric));
        when(metricDomainLinkRepository.findAll()).thenReturn(Flux.just(domainLink));
        when(metricRuleRepository.findAll()).thenReturn(Flux.just(metricRule));
        when(domainRepository.findByActiveTrueOrderBySortOrderAscCodeAsc()).thenReturn(Flux.fromIterable(domains()));
        when(usageRuleRepository.findAll()).thenReturn(usageRules);
        when(signalSourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
    }

    private AgentOpsRawSignal signal(UUID id, boolean required, Json domains) {
        return AgentOpsRawSignal.builder()
                .id(id)
                .code("policy_violation_flag")
                .displayName("Policy Violation Flag")
                .category("security")
                .signalType("raw")
                .required(required)
                .domains(domains)
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID id) {
        return AgentOpsMetricDefinition.builder()
                .id(id)
                .code("policy_compliance")
                .name("Policy Compliance")
                .build();
    }

    private AgentOpsRawSignalMetricLink link(UUID signalId, UUID metricId) {
        return AgentOpsRawSignalMetricLink.builder()
                .id(UUID.randomUUID())
                .signalId(signalId)
                .metricId(metricId)
                .role("primary")
                .build();
    }

    private AgentOpsMetricDomainLink domainLink(UUID metricId, String domainCode) {
        return AgentOpsMetricDomainLink.builder()
                .id(UUID.randomUUID())
                .metricId(metricId)
                .domainCode(domainCode)
                .domainName(domainCode)
                .build();
    }

    private AgentOpsEvaluationModelMetricRule hardGateRule(UUID metricId) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(UUID.randomUUID())
                .metricId(metricId)
                .included(true)
                .hardGate(true)
                .build();
    }

    private AgentOpsEvaluationModelMetricRule includedRule(UUID metricId) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(UUID.randomUUID())
                .metricId(metricId)
                .included(true)
                .hardGate(false)
                .build();
    }

    private List<AgentOpsSignalDomain> domains() {
        return List.of(
                domain("universal", null, 10),
                domain("security", "universal", 20),
                domain("finance", "universal", 30),
                domain("qa", "universal", 40)
        );
    }

    private AgentOpsSignalDomain domain(String code, String parent, int sortOrder) {
        return AgentOpsSignalDomain.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(code)
                .parentDomainCode(parent)
                .sortOrder(sortOrder)
                .active(true)
                .build();
    }

    private SignalDomainUsageMatrixResponse.CellDto cell(SignalDomainUsageMatrixResponse.RowDto row, String domainCode) {
        return row.cells().stream()
                .filter(cell -> domainCode.equals(cell.domainCode()))
                .findFirst()
                .orElseThrow();
    }
}
