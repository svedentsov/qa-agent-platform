package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenDatasetDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenValidationExpectationDto;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactGoldenEvaluationServiceTest {

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactRepository artifactRepository;

    @Mock
    private ArtifactValidationResultRepository validationResultRepository;

    @Mock
    private ArtifactRunEventRepository runEventRepository;

    @Mock
    private ArtifactGoldenDatasetCatalogService datasetCatalogService;

    private ArtifactGoldenEvaluationService service;
    private ArtifactJsonMapper jsonMapper;

    @BeforeEach
    void setUp() {
        jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        service = new ArtifactGoldenEvaluationService(
                runRepository,
                artifactRepository,
                validationResultRepository,
                runEventRepository,
                datasetCatalogService,
                jsonMapper
        );
    }

    @Test
    void evaluateRunReturnsPassAndPersistsGoldenEvaluationEvent() {
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        ArtifactRun run = ArtifactRun.builder()
                .id(runId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .qualityStatus(ArtifactRun.QUALITY_PASS_WITH_WARNINGS)
                .qualityScore(0.88)
                .build();
        Artifact artifact = Artifact.builder()
                .id(artifactId)
                .runId(runId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .payloadJson(Json.of("""
                        {
                          "tableName": "payments",
                          "businessPurpose": "Payments table stores captured payment operations.",
                          "columns": [
                            {"name": "payment_id", "type": "UUID", "description": "Unique payment identifier.", "sourceCitationIds": []}
                          ],
                          "openQuestions": [],
                          "sourceCitationIds": []
                        }
                        """))
                .renderedMarkdown("# payments\n\nPayments table stores captured payment operations.\n\npayment_id - Unique payment identifier.")
                .build();

        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)).thenReturn(Mono.just(artifact));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.just(
                validation(runId, artifactId, "required-fields-validator", ArtifactValidationResult.STATUS_PASS, ArtifactValidationResult.SEVERITY_HIGH, true, null),
                validation(runId, artifactId, "format-contract-validator", ArtifactValidationResult.STATUS_WARN, ArtifactValidationResult.SEVERITY_MEDIUM, false, "renderedMarkdown")
        ));
        when(datasetCatalogService.loadDatasets()).thenReturn(List.of(dataset()));
        when(runEventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });

        StepVerifier.create(service.evaluateRun(runId, "table-description-page-payments"))
                .assertNext(evaluation -> {
                    assertThat(evaluation.verdict()).isEqualTo("PASS");
                    assertThat(evaluation.score()).isEqualTo(1.0);
                    assertThat(evaluation.missingPayloadKeys()).isEmpty();
                    assertThat(evaluation.changedPayloadKeys()).isEmpty();
                    assertThat(evaluation.missingValidationResults()).isEmpty();
                    assertThat(evaluation.changedValidationResults()).isEmpty();
                })
                .verifyComplete();

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        verify(runEventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getStage()).isEqualTo("GOLDEN_EVALUATION");
        assertThat(eventCaptor.getValue().getStatus()).isEqualTo(ArtifactRunEvent.STATUS_COMPLETED);
        assertThat(jsonMapper.toMap(eventCaptor.getValue().getPayloadJson())).containsEntry("verdict", "PASS");
    }

    private ArtifactGoldenDatasetDto dataset() {
        return new ArtifactGoldenDatasetDto(
                "table-description-page-payments",
                "Table description page: payments",
                "TABLE_DESCRIPTION_PAGE",
                Map.of("title", "Table: payments"),
                Map.of(
                        "tableName", "payments",
                        "businessPurpose", "Payments table stores captured payment operations.",
                        "columns", List.of(Map.of(
                                "name", "payment_id",
                                "type", "UUID",
                                "description", "Unique payment identifier."
                        )),
                        "openQuestions", List.of()
                ),
                List.of("payments", "Payments table stores captured payment operations.", "payment_id", "Unique payment identifier."),
                List.of(
                        new ArtifactGoldenValidationExpectationDto(
                                "required-fields-validator",
                                ArtifactValidationResult.STATUS_PASS,
                                ArtifactValidationResult.SEVERITY_HIGH,
                                true,
                                null
                        ),
                        new ArtifactGoldenValidationExpectationDto(
                                "format-contract-validator",
                                ArtifactValidationResult.STATUS_WARN,
                                ArtifactValidationResult.SEVERITY_MEDIUM,
                                false,
                                "renderedMarkdown"
                        )
                ),
                Map.of(
                        "status", ArtifactRun.STATUS_PREVIEW_READY,
                        "qualityStatus", ArtifactRun.QUALITY_PASS_WITH_WARNINGS,
                        "qualityScore", 0.88
                )
        );
    }

    private ArtifactValidationResult validation(
            UUID runId,
            UUID artifactId,
            String validatorKey,
            String status,
            String severity,
            boolean blocking,
            String fieldPath) {

        return ArtifactValidationResult.builder()
                .runId(runId)
                .artifactId(artifactId)
                .validatorKey(validatorKey)
                .status(status)
                .severity(severity)
                .blocking(blocking)
                .fieldPath(fieldPath)
                .build();
    }
}
