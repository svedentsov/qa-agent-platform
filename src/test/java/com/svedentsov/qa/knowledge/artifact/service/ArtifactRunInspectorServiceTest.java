package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactCitationRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactRunInspectorServiceTest {

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactRepository artifactRepository;

    @Mock
    private ArtifactValidationResultRepository validationResultRepository;

    @Mock
    private ArtifactCitationRepository citationRepository;

    @Mock
    private ArtifactRunEventRepository eventRepository;

    private ArtifactRunInspectorService service;

    @BeforeEach
    void setUp() {
        ArtifactJsonMapper jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        service = new ArtifactRunInspectorService(
                runRepository,
                artifactRepository,
                validationResultRepository,
                citationRepository,
                eventRepository,
                jsonMapper,
                new ArtifactDtoMapper(jsonMapper)
        );
    }

    @Test
    void inspectReturnsTraceSummaryAndStageDurations() {
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-06-12T10:00:00Z");
        OffsetDateTime completedAt = startedAt.plusSeconds(3);
        ArtifactRun run = ArtifactRun.builder()
                .id(runId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .startedAt(startedAt)
                .completedAt(completedAt)
                .contractSnapshotJson(Json.of("""
                        {
                          "jsonSchema": {
                            "properties": {
                              "tableName": { "type": "string" },
                              "columns": { "type": "array" }
                            }
                          }
                        }
                        """))
                .skillSnapshotJson(Json.of("""
                        [
                          {
                            "key": "table-writer",
                            "outputContract": "{\\"payloadSchema\\":{\\"properties\\":{\\"businessPurpose\\":{\\"type\\":\\"string\\"}}}}"
                          }
                        ]
                        """))
                .validatorSnapshotJson(Json.of("""
                        [
                          { "key": "required-fields", "blocking": true },
                          { "key": "format-contract", "blocking": false }
                        ]
                        """))
                .build();
        Artifact artifact = Artifact.builder()
                .id(artifactId)
                .runId(runId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .payloadJson(Json.of("{\"tableName\":\"payments\"}"))
                .build();
        ArtifactValidationResult validationResult = ArtifactValidationResult.builder()
                .runId(runId)
                .artifactId(artifactId)
                .validatorKey("required-fields")
                .status(ArtifactValidationResult.STATUS_PASS)
                .severity(ArtifactValidationResult.SEVERITY_HIGH)
                .blocking(true)
                .build();
        ArtifactCitation citation = ArtifactCitation.builder()
                .id(UUID.randomUUID())
                .artifactId(artifactId)
                .artifactFieldPath("tableName")
                .sourceType("PAGE")
                .confidence(0.95d)
                .build();
        ArtifactRunEvent created = event(runId, "RUN_CREATED", startedAt, "{}");
        ArtifactRunEvent binding = event(runId, "CONTRACT_BINDING", startedAt.plusSeconds(1), "{\"schemaVersion\":\"1.0.0\"}");
        ArtifactRunEvent golden = event(runId, "GOLDEN_EVALUATION", startedAt.plusSeconds(3), "{\"verdict\":\"PASS\",\"score\":1.0}");

        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)).thenReturn(Mono.just(artifact));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.just(validationResult));
        when(citationRepository.findByArtifactIdOrderByArtifactFieldPathAsc(artifactId)).thenReturn(Flux.just(citation));
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.just(created, binding, golden));

        StepVerifier.create(service.inspect(runId))
                .assertNext(inspector -> {
                    assertThat(inspector.run().id()).isEqualTo(runId);
                    assertThat(inspector.artifact().id()).isEqualTo(artifactId);
                    assertThat(inspector.validationResults()).hasSize(1);
                    assertThat(inspector.citations()).hasSize(1);
                    assertThat(inspector.events()).hasSize(3);
                    assertThat(inspector.traceSummary().responseFormat()).isEqualTo("json_schema");
                    assertThat(inspector.traceSummary().contractFieldCount()).isEqualTo(2);
                    assertThat(inspector.traceSummary().skillOutputContractCount()).isEqualTo(1);
                    assertThat(inspector.traceSummary().blockingValidatorCount()).isEqualTo(1);
                    assertThat(inspector.traceSummary().goldenVerdict()).isEqualTo("PASS");
                    assertThat(inspector.traceSummary().goldenScore()).isEqualTo(1.0d);
                    assertThat(inspector.traceSummary().totalDurationMs()).isEqualTo(3000L);
                    assertThat(inspector.stageTimeline().get(1).durationFromPreviousMs()).isEqualTo(1000L);
                    assertThat(inspector.stageTimeline().get(1).durationToNextMs()).isEqualTo(2000L);
                })
                .verifyComplete();
    }

    private ArtifactRunEvent event(UUID runId, String stage, OffsetDateTime createdAt, String payload) {
        return ArtifactRunEvent.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .stage(stage)
                .status(ArtifactRunEvent.STATUS_COMPLETED)
                .message(stage)
                .payloadJson(Json.of(payload))
                .createdAt(createdAt)
                .build();
    }
}
