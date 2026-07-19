package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.MetricTemplateApplyRequest;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriclibrary.entity.AgentOpsMetricLibraryTemplate;
import com.svedentsov.qa.agentops.domain.metriclibrary.repository.AgentOpsMetricLibraryTemplateRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class MetricLibraryServiceTest {

    @Mock
    private AgentOpsMetricLibraryTemplateRepository templateRepository;

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsAuditService auditService;

    private MetricLibraryService service;
    private AgentOpsJsonService jsonService;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new MetricLibraryService(
                templateRepository,
                modelRepository,
                versionRepository,
                ruleRepository,
                jsonService,
                auditService,
                authenticatedActorResolver(),
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                )
        );
        ReflectionTestUtils.setField(service, "defaultScoringFormula", "weighted_sum");
    }

    @Test
    void shouldReturnActiveTemplatesWithParsedJsonConfig() {
        when(templateRepository.findByStatusOrderByRecommendedDescUpdatedAtDesc("active"))
                .thenReturn(Flux.just(template(UUID.randomUUID(), UUID.randomUUID())));

        StepVerifier.create(service.getTemplates().collectList())
                .assertNext(templates -> {
                    assertEquals(1, templates.size());
                    var template = templates.getFirst();
                    assertEquals("enterprise_default", template.code());
                    assertEquals(List.of("chat", "rag"), template.supportedAgentTypes());
                    assertEquals(50, template.templateConfig().get("qualityWeight"));
                })
                .verifyComplete();
    }

    @Test
    void shouldApplyTemplateAsPublishedModelAndCopyRules() {
        UUID templateId = UUID.randomUUID();
        UUID sourceVersionId = UUID.randomUUID();
        UUID savedModelId = UUID.randomUUID();
        UUID savedVersionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template(templateId, sourceVersionId)));
        when(modelRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsEvaluationModel model = invocation.getArgument(0);
            if (model.getId() == null) {
                model.setId(savedModelId);
                model.setCreatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"));
                model.setUpdatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"));
            }
            return Mono.just(model);
        });
        when(versionRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsEvaluationModelVersion version = invocation.getArgument(0);
            version.setId(savedVersionId);
            version.setCreatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"));
            version.setUpdatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"));
            return Mono.just(version);
        });
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(sourceVersionId)).thenReturn(Flux.just(
                AgentOpsEvaluationModelMetricRule.builder()
                        .id(UUID.randomUUID())
                        .modelVersionId(sourceVersionId)
                        .metricId(metricId)
                        .groupId(groupId)
                        .weightPercent(BigDecimal.valueOf(100))
                        .minValue(BigDecimal.ZERO)
                        .targetValue(BigDecimal.valueOf(90))
                        .warnThreshold(BigDecimal.valueOf(70))
                        .failThreshold(BigDecimal.valueOf(50))
                        .aggregation("AVG")
                        .hardGate(true)
                        .included(true)
                        .sortOrder(1)
                        .build()
        ));
        when(ruleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> Flux.fromIterable(invocation.getArgument(0)));
        when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        MetricTemplateApplyRequest request = MetricTemplateApplyRequest.builder()
                .modelName("  Production Model  ")
                .createdBy("  qa-lead  ")
                .publish(true)
                .build();

        StepVerifier.create(service.applyTemplate(templateId, request))
                .assertNext(response -> {
                    assertEquals(savedModelId, response.id());
                    assertEquals("Production Model", response.name());
                    assertEquals("active", response.status());
                    assertEquals(savedVersionId, response.publishedVersionId());
                })
                .verifyComplete();

        ArgumentCaptor<AgentOpsEvaluationModelVersion> versionCaptor = ArgumentCaptor.forClass(AgentOpsEvaluationModelVersion.class);
        verify(versionRepository).save(versionCaptor.capture());
        assertEquals(savedModelId, versionCaptor.getValue().getModelId());
        assertEquals("published", versionCaptor.getValue().getStatus());
        assertEquals(ACTOR_ID, versionCaptor.getValue().getCreatedBy());
        assertNotNull(versionCaptor.getValue().getPublishedAt());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<AgentOpsEvaluationModelMetricRule>> rulesCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(ruleRepository).saveAll(rulesCaptor.capture());
        AgentOpsEvaluationModelMetricRule copiedRule = rulesCaptor.getValue().iterator().next();
        assertEquals(savedVersionId, copiedRule.getModelVersionId());
        assertEquals(metricId, copiedRule.getMetricId());
        assertEquals(groupId, copiedRule.getGroupId());
    }

    @Test
    void shouldReturnErrorWhenTemplateDoesNotExist() {
        UUID templateId = UUID.randomUUID();
        when(templateRepository.findById(templateId)).thenReturn(Mono.empty());

        StepVerifier.create(service.applyTemplate(templateId, MetricTemplateApplyRequest.builder().build()))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    private AgentOpsMetricLibraryTemplate template(UUID templateId, UUID sourceVersionId) {
        return AgentOpsMetricLibraryTemplate.builder()
                .id(templateId)
                .code("enterprise_default")
                .name("Enterprise Default")
                .description("Balanced template")
                .status("active")
                .version("1.0.0")
                .recommended(true)
                .supportedAgentTypes(Json.of("[\"chat\",\"rag\"]"))
                .templateConfig(Json.of("""
                        {
                          "sourceModelVersionId": "%s",
                          "qualityWeight": 50
                        }
                        """.formatted(sourceVersionId)))
                .createdAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .build();
    }
}
