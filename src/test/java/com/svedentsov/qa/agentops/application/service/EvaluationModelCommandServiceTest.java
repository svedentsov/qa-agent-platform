package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationModelCommandServiceTest {

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private EvaluationModelValidationService validationService;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private ModelValidationRunService validationRunService;

    @Mock
    private MetricsHubSnapshotService metricsHubSnapshotService;

    private EvaluationModelCommandService service;

    @BeforeEach
    void setUp() {
        service = new EvaluationModelCommandService(
                modelRepository,
                versionRepository,
                ruleRepository,
                validationService,
                auditService,
                validationRunService,
                metricsHubSnapshotService
        );
    }

    @Test
    void shouldRejectPublishWhenLiveValidationFails() {
        UUID versionId = UUID.randomUUID();
        when(validationService.validate(versionId)).thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("invalid")
                .totalWeightPercent(BigDecimal.valueOf(90))
                .errors(List.of("Included metric weights must sum to 100.000%"))
                .warnings(List.of())
                .build()));
        when(validationRunService.recordValidation(any(), eq("system"))).thenReturn(Mono.empty());

        StepVerifier.create(service.publish(versionId))
                .expectErrorMatches(error ->
                        error instanceof IllegalArgumentException
                                && error.getMessage().contains("Model version is invalid"))
                .verify();

        verify(versionRepository, never()).findById(versionId);
    }
}
