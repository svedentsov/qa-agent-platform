package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationStep;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationStepRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsAlertEscalationProcessorTest {

    private static final UUID ALERT_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID CHAIN_ID = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 5, 16, 9, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private AgentAlertRepository alertRepository;

    @Mock
    private AgentOpsEscalationStepRepository stepRepository;

    @Mock
    private AgentOpsAlertEventActionRepository actionRepository;

    @Mock
    private AgentOpsAlertNotificationService notificationService;

    private AgentOpsAlertEscalationProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new AgentOpsAlertEscalationProcessor(
                alertRepository,
                stepRepository,
                actionRepository,
                notificationService,
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules())
        );
    }

    @Test
    void shouldExecuteNextEscalationStepAndScheduleFollowingStep() {
        AgentAlert alert = AgentAlert.builder()
                .id(ALERT_ID)
                .status("ACTIVE")
                .escalationChainId(CHAIN_ID)
                .escalationStepNumber(0)
                .build();
        AtomicReference<Collection<String>> notifiedTargets = new AtomicReference<>();

        when(stepRepository.findByChainIdOrderBySortOrderAscStepNumberAsc(CHAIN_ID))
                .thenReturn(Flux.just(step(1, "#qa-alerts", 0, false), step(2, "owner", 15, true)));
        when(notificationService.notifyTargets(eq(alert), any(Collection.class), eq("escalation_step_1")))
                .thenAnswer(invocation -> {
                    notifiedTargets.set(invocation.getArgument(1));
                    return Mono.empty();
                });
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(processor.processAlert(alert, NOW))
                .expectNext(1)
                .verifyComplete();

        assertEquals(1, alert.getEscalationStepNumber());
        assertEquals(NOW, alert.getLastEscalatedAt());
        assertEquals(NOW.plusMinutes(15), alert.getNextEscalationAt());
        assertFalse(alert.isEscalationCompleted());
        assertNotNull(notifiedTargets.get());
        assertEquals("#qa-alerts", notifiedTargets.get().iterator().next());
        verify(alertRepository).save(alert);
    }

    private AgentOpsEscalationStep step(int number, String target, int waitMinutes, boolean terminal) {
        return AgentOpsEscalationStep.builder()
                .chainId(CHAIN_ID)
                .stepNumber(number)
                .title("Шаг " + number)
                .targetType("channel")
                .target(target)
                .waitMinutes(waitMinutes)
                .actionType("notify")
                .terminal(terminal)
                .sortOrder(number * 10)
                .build();
    }
}
