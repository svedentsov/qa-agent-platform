package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertActionRequest;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsIncident;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsIncidentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class AgentOpsIncidentServiceTest {

    private static final UUID ALERT_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID PROJECT_ID = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID MODEL_VERSION_ID = UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final OffsetDateTime TRIGGERED_AT = OffsetDateTime.of(2026, 5, 17, 9, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private AgentAlertRepository alertRepository;

    @Mock
    private AgentOpsIncidentRepository incidentRepository;

    @Mock
    private AgentOpsAlertEventActionRepository actionRepository;

    private AgentOpsIncidentService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsIncidentService(
                alertRepository,
                incidentRepository,
                actionRepository,
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules()),
                authenticatedActorResolver()
        );
    }

    @Test
    void shouldCreateIncidentFromAlertAndRecordAction() {
        AtomicReference<AgentOpsIncident> savedIncident = new AtomicReference<>();
        AtomicReference<AgentOpsAlertEventAction> savedAction = new AtomicReference<>();
        when(alertRepository.findById(ALERT_ID)).thenReturn(Mono.just(alert()));
        when(incidentRepository.findByAlertId(ALERT_ID)).thenReturn(Mono.empty());
        when(incidentRepository.maxSequenceForPrefix("INC-20260517-")).thenReturn(Mono.just(0));
        when(incidentRepository.save(any(AgentOpsIncident.class))).thenAnswer(invocation -> {
            AgentOpsIncident incident = invocation.getArgument(0);
            savedIncident.set(incident);
            return Mono.just(incident);
        });
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> {
            AgentOpsAlertEventAction action = invocation.getArgument(0);
            savedAction.set(action);
            return Mono.just(action);
        });

        StepVerifier.create(service.createFromAlert(ALERT_ID, AgentOpsAlertActionRequest.builder()
                        .actor("qa-owner")
                        .comment("Критичный сбой качества")
                        .assignee("qa-lead")
                        .build()))
                .expectNextMatches(response -> "INC-20260517-0001".equals(response.code())
                        && ALERT_ID.equals(response.alertId())
                        && "critical".equals(response.severity()))
                .verifyComplete();

        verify(incidentRepository).save(any(AgentOpsIncident.class));
        verify(actionRepository).save(any(AgentOpsAlertEventAction.class));
        StepVerifier.create(Mono.just(savedIncident.get()))
                .expectNextMatches(incident -> "qa-lead".equals(incident.getAssignedTo())
                        && "Критичный сбой качества".equals(incident.getSummary()))
                .verifyComplete();
        org.junit.jupiter.api.Assertions.assertEquals(ACTOR_ID, savedAction.get().getActor());
    }

    @Test
    void shouldReturnExistingIncidentForSameAlert() {
        AgentOpsIncident existing = AgentOpsIncident.builder()
                .id(UUID.randomUUID())
                .incidentKey("INC-20260517-0007")
                .alertId(ALERT_ID)
                .severity("critical")
                .status("open")
                .title("Existing")
                .openedAt(TRIGGERED_AT)
                .build();
        when(alertRepository.findById(ALERT_ID)).thenReturn(Mono.just(alert()));
        when(incidentRepository.findByAlertId(ALERT_ID)).thenReturn(Mono.just(existing));
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.createFromAlert(ALERT_ID, AgentOpsAlertActionRequest.builder().actor("qa-owner").build()))
                .expectNextMatches(response -> "INC-20260517-0007".equals(response.code()))
                .verifyComplete();

        verify(incidentRepository, never()).save(any(AgentOpsIncident.class));
        verify(actionRepository).save(any(AgentOpsAlertEventAction.class));
    }

    private AgentAlert alert() {
        return AgentAlert.builder()
                .id(ALERT_ID)
                .projectId(PROJECT_ID)
                .modelVersionId(MODEL_VERSION_ID)
                .alertType("evaluation_metric_rule")
                .severity("critical")
                .sourceType("metric_rule")
                .sourceCode("hallucination_risk")
                .title("Риск галлюцинаций")
                .message("Метрика превысила порог")
                .metricName("Риск галлюцинаций")
                .routingTarget("qa-oncall")
                .triggeredAt(TRIGGERED_AT)
                .build();
    }
}
