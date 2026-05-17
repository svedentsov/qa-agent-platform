package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.application.config.AgentOpsAlertingProperties;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository.AlertDashboardRow;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsEvaluationAlertsDashboardServiceTest {

    private static final UUID ALERT_WITH_CONTEXT = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID ALERT_WITHOUT_CONTEXT = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 5, 17, 12, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private AgentOpsEvaluationAlertsReadRepository readRepository;

    private AgentOpsEvaluationAlertsDashboardService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsEvaluationAlertsDashboardService(
                readRepository,
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules()),
                new AgentOpsAlertingProperties()
        );
    }

    @Test
    void shouldNotInventGeneralDomainForMissingRuntimeContext() {
        AlertDashboardRow contextual = row(ALERT_WITH_CONTEXT, "support-agent", "hallucination_risk",
                "customer_support", "Customer Support", "staging", "refund_flow");
        AlertDashboardRow missingContext = row(ALERT_WITHOUT_CONTEXT, "billing-agent", "latency_p95",
                null, null, null, null);

        when(readRepository.findAlertRows(
                isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                any(OffsetDateTime.class), any(OffsetDateTime.class), anyInt()
        )).thenReturn(Flux.just(contextual, missingContext), Flux.empty());
        when(readRepository.findRecentAcknowledgements(isNull(), isNull(), anyInt())).thenReturn(Flux.empty());
        when(readRepository.findEscalationSteps(isNull(), isNull())).thenReturn(Flux.empty());
        when(readRepository.findRecentIncidents(isNull(), isNull(), anyInt())).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        null,
                        null,
                        "15m",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0,
                        25
                ))
                .assertNext(response -> {
                    assertThat(response.activeAlerts()).hasSize(2);
                    var alertWithoutContext = response.activeAlerts().stream()
                            .filter(alert -> ALERT_WITHOUT_CONTEXT.equals(alert.id()))
                            .findFirst()
                            .orElseThrow();
                    assertThat(alertWithoutContext.domainCode()).isNull();
                    assertThat(alertWithoutContext.domainName()).isNull();
                    assertThat(alertWithoutContext.environment()).isNull();
                    assertThat(alertWithoutContext.scenarioPackageCode()).isNull();

                    assertThat(response.domainDistribution())
                            .extracting(item -> item.domainCode())
                            .containsExactly("customer_support");
                    assertThat(response.filters().domains())
                            .extracting(item -> item.value())
                            .containsExactly("customer_support");
                    assertThat(response.operationalMetrics().topNoisyDomains())
                            .extracting(item -> item.code())
                            .containsExactly("customer_support");
                })
                .verifyComplete();
    }

    private AlertDashboardRow row(
            UUID id,
            String agentName,
            String metricCode,
            String domainCode,
            String domainName,
            String environment,
            String scenarioPackageCode
    ) {
        return new AlertDashboardRow(
                id,
                "evaluation_metric_rule",
                "warning",
                null,
                null,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "metric_rule",
                null,
                metricCode,
                null,
                agentName,
                "L3",
                metricCode,
                "Оповещение по метрике",
                Json.of("""
                        {
                          "observedCount": 1,
                          "contextComplete": false,
                          "missingContextKeys": []
                        }
                        """),
                metricCode,
                metricCode,
                0.42,
                0.2,
                "> 0.2",
                "active",
                null,
                null,
                null,
                null,
                null,
                0,
                null,
                null,
                null,
                false,
                null,
                "dedupe-" + id,
                false,
                15,
                null,
                environment,
                scenarioPackageCode,
                scenarioPackageCode,
                domainCode,
                domainName,
                NOW.minusMinutes(2),
                null,
                null,
                null,
                null,
                NOW.minusMinutes(2),
                NOW.minusMinutes(1),
                null,
                null
        );
    }
}
