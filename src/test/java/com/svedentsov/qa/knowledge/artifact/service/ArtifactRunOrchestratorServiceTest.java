package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactContract;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactContractRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidatorRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactRunOrchestratorServiceTest {

    private static final String USERNAME = "qa-lead";

    @Mock
    private AgentTemplateRepository templateRepository;

    @Mock
    private ArtifactContractRepository contractRepository;

    @Mock
    private ArtifactSkillRepository skillRepository;

    @Mock
    private ArtifactValidatorRepository validatorRepository;

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactRunEventRepository eventRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private ArtifactRunPreviewService previewService;

    private ArtifactRunOrchestratorService service;
    private ArtifactJsonMapper jsonMapper;
    private ArtifactDtoMapper dtoMapper;

    @BeforeEach
    void setUp() {
        jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        dtoMapper = new ArtifactDtoMapper(jsonMapper);
        service = new ArtifactRunOrchestratorService(
                templateRepository,
                contractRepository,
                skillRepository,
                validatorRepository,
                runRepository,
                eventRepository,
                knowledgePageRepository,
                securityContextAccessor,
                jsonMapper,
                dtoMapper,
                previewService
        );
    }

    @Test
    void enqueuePreviewCreatesQueuedRunWithSnapshotsAndRequestOptions() {
        UUID templateId = UUID.randomUUID();
        UUID contractId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactRunPreviewRequest request = request(pageId, "request-1");
        stubCatalog(templateId, contractId, pageId);
        when(runRepository.findFirstByTemplateIdAndIdempotencyKey(templateId, "request-1")).thenReturn(Mono.empty());
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            run.setId(runId);
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });

        StepVerifier.create(service.enqueuePreview(templateId, request))
                .assertNext(run -> {
                    assertThat(run.id()).isEqualTo(runId);
                    assertThat(run.status()).isEqualTo(ArtifactRun.STATUS_QUEUED);
                    assertThat(run.idempotencyKey()).isEqualTo("request-1");
                    assertThat(run.requestOptions()).containsEntry("forceDecomposition", true);
                    assertThat(run.requestOptions()).containsEntry("idempotencyKey", "request-1");
                    assertThat(run.requestOptions()).containsKey("decompositionConfig");
                })
                .verifyComplete();

        ArgumentCaptor<ArtifactRun> runCaptor = ArgumentCaptor.forClass(ArtifactRun.class);
        verify(runRepository).save(runCaptor.capture());
        ArtifactRun savedRun = runCaptor.getValue();
        assertThat(savedRun.getStatus()).isEqualTo(ArtifactRun.STATUS_QUEUED);
        Map<String, Object> requestOptions = jsonMapper.toMap(savedRun.getRequestOptionsJson());
        assertThat(requestOptions).containsEntry("forceDecomposition", true);
        assertThat(requestOptions.get("decompositionConfig")).isInstanceOf(Map.class);
        assertThat(requestOptions.get("decompositionConfig").toString()).contains("documentStructureAnalyst");
        assertThat(jsonMapper.toObject(savedRun.getSkillSnapshotJson()).toString()).contains("table-writer");
        assertThat(jsonMapper.toObject(savedRun.getValidatorSnapshotJson()).toString()).contains("required-fields");
        assertThat(jsonMapper.toMap(savedRun.getContractSnapshotJson())).containsEntry("schemaVersion", "1.0");
        assertThat(jsonMapper.toMap(savedRun.getContractSnapshotJson())).containsKey("jsonSchema");

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        verify(eventRepository, org.mockito.Mockito.times(4)).save(eventCaptor.capture());
        assertThat(eventCaptor.getAllValues().stream().map(ArtifactRunEvent::getStage))
                .containsExactly("RUN_CREATED", "SOURCE_REQUESTED", "SKILL_SELECTION", "CONTRACT_BINDING");
    }

    @Test
    void enqueuePreviewRejectsContractWithoutJsonSchemaProperties() {
        UUID templateId = UUID.randomUUID();
        UUID contractId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        ArtifactRunPreviewRequest request = request(pageId, "request-no-schema");
        stubCatalog(templateId, contractId, pageId, false);
        when(runRepository.findFirstByTemplateIdAndIdempotencyKey(templateId, "request-no-schema")).thenReturn(Mono.empty());

        StepVerifier.create(service.enqueuePreview(templateId, request))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(IllegalStateException.class);
                    assertThat(error.getMessage()).contains("schema coverage gate failed");
                    assertThat(error.getMessage()).contains("jsonSchema.properties");
                })
                .verify();

        verify(runRepository, never()).save(any(ArtifactRun.class));
        verify(eventRepository, never()).save(any(ArtifactRunEvent.class));
    }

    @Test
    void previewEnqueuesAndExecutesQueuedRun() {
        UUID templateId = UUID.randomUUID();
        UUID contractId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactRunPreviewRequest request = request(pageId, "request-2");
        stubCatalog(templateId, contractId, pageId);
        when(runRepository.findFirstByTemplateIdAndIdempotencyKey(templateId, "request-2")).thenReturn(Mono.empty());
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            run.setId(runId);
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });
        ArtifactRun queuedRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .build();
        ArtifactRunPreviewResponse response = new ArtifactRunPreviewResponse(
                dtoMapper.toDto(queuedRun),
                null,
                List.of(),
                List.of(),
                List.of()
        );
        when(previewService.executeQueuedRun(runId)).thenReturn(Mono.just(response));

        StepVerifier.create(service.preview(templateId, request))
                .expectNext(response)
                .verifyComplete();

        verify(previewService).executeQueuedRun(runId);
    }

    @Test
    void resumeFailedRunRequeuesSameRunAndKeepsRunId() {
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactRun failedRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_FAILED)
                .qualityStatus(ArtifactRun.QUALITY_FAIL)
                .qualityScore(0.15d)
                .errorMessage("LLM timeout")
                .build();
        when(runRepository.findById(runId)).thenReturn(Mono.just(failedRun));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });

        StepVerifier.create(service.resume(runId))
                .assertNext(run -> {
                    assertThat(run.id()).isEqualTo(runId);
                    assertThat(run.status()).isEqualTo(ArtifactRun.STATUS_QUEUED);
                    assertThat(run.errorMessage()).isNull();
                    assertThat(run.qualityStatus()).isNull();
                    assertThat(run.qualityScore()).isNull();
                })
                .verifyComplete();

        ArgumentCaptor<ArtifactRun> runCaptor = ArgumentCaptor.forClass(ArtifactRun.class);
        verify(runRepository).save(runCaptor.capture());
        assertThat(runCaptor.getValue().getStatus()).isEqualTo(ArtifactRun.STATUS_QUEUED);
        assertThat(runCaptor.getValue().getErrorMessage()).isNull();

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        verify(eventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getStage()).isEqualTo("RESUME_REQUESTED");
    }

    @Test
    void cancelRunMarksQueuedRunCancelledWithoutArtifact() {
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactRun queuedRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_QUEUED)
                .build();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(runRepository.findById(runId)).thenReturn(Mono.just(queuedRun));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });

        StepVerifier.create(service.cancelRun(runId))
                .assertNext(run -> {
                    assertThat(run.id()).isEqualTo(runId);
                    assertThat(run.status()).isEqualTo(ArtifactRun.STATUS_CANCELLED);
                    assertThat(run.errorMessage()).isEqualTo("Cancelled by user.");
                    assertThat(run.completedAt()).isNotNull();
                })
                .verifyComplete();

        ArgumentCaptor<ArtifactRun> runCaptor = ArgumentCaptor.forClass(ArtifactRun.class);
        verify(runRepository).save(runCaptor.capture());
        assertThat(runCaptor.getValue().getStatus()).isEqualTo(ArtifactRun.STATUS_CANCELLED);

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        verify(eventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getStage()).isEqualTo("CANCEL_REQUESTED");
    }

    private void stubCatalog(UUID templateId, UUID contractId, UUID pageId) {
        stubCatalog(templateId, contractId, pageId, true);
    }

    private void stubCatalog(UUID templateId, UUID contractId, UUID pageId, boolean withContractSchema) {
        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("Table description page")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .artifactContractId(contractId)
                .inputPolicyJson(Json.of("""
                        {
                          "decompositionConfig": {
                            "schema": "knowledge-decomposition-config/v1",
                            "agents": {
                              "documentStructureAnalyst": true
                            }
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .schemaVersion("1.0")
                .jsonSchemaJson(Json.of(withContractSchema ? """
                        {
                          "properties": {
                            "tableName": { "type": "string" },
                            "businessPurpose": { "type": "string" }
                          },
                          "required": ["tableName"]
                        }
                        """ : "{}"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Payments")
                .content("Payments table")
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(UUID.randomUUID())
                .key("table-writer")
                .name("Table writer")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        ArtifactValidator validator = ArtifactValidator.builder()
                .id(UUID.randomUUID())
                .key("required-fields")
                .name("Required fields")
                .blocking(true)
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(contractRepository.findById(contractId)).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(validator));
    }

    private ArtifactRunPreviewRequest request(UUID pageId, String idempotencyKey) {
        return new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of(
                        "forceDecomposition", true,
                        "idempotencyKey", idempotencyKey
                )
        );
    }
}
