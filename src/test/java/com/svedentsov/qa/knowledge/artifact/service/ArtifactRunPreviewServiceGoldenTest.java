package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactContract;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRevision;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkillVersion;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactValidationResultDto;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactCitationRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactContractRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillVersionRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidatorRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionPreviewService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.JsonSchemaResponseFormat;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactRunPreviewServiceGoldenTest {

    private static final String FIXTURE_PATH = "/knowledge/artifact/golden/table-description-page-payments.json";
    private static final String USERNAME = "qa-lead";

    @Mock
    private AgentTemplateRepository templateRepository;

    @Mock
    private ArtifactContractRepository contractRepository;

    @Mock
    private ArtifactSkillRepository skillRepository;

    @Mock
    private ArtifactSkillVersionRepository skillVersionRepository;

    @Mock
    private ArtifactValidatorRepository validatorRepository;

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactRunEventRepository eventRepository;

    @Mock
    private ArtifactRepository artifactRepository;

    @Mock
    private ArtifactCitationRepository citationRepository;

    @Mock
    private ArtifactValidationResultRepository validationResultRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private KnowledgeDecompositionRunRepository decompositionRunRepository;

    @Mock
    private KnowledgeDecompositionPreviewService decompositionPreviewService;

    @Mock
    private KnowledgeAnalysisFragmentRepository fragmentRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private ArtifactRevisionService revisionService;

    @Mock
    private UnifiedLlmClient llmClient;

    private ObjectMapper objectMapper;
    private ArtifactJsonMapper jsonMapper;
    private JsonExtractorUtil jsonExtractorUtil;
    private ArtifactRunPreviewService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        jsonMapper = new ArtifactJsonMapper(objectMapper);
        jsonExtractorUtil = new JsonExtractorUtil(objectMapper);
        ArtifactDtoMapper dtoMapper = new ArtifactDtoMapper(jsonMapper);
        service = new ArtifactRunPreviewService(
                templateRepository,
                contractRepository,
                skillRepository,
                skillVersionRepository,
                validatorRepository,
                runRepository,
                eventRepository,
                artifactRepository,
                citationRepository,
                validationResultRepository,
                knowledgePageRepository,
                decompositionRunRepository,
                decompositionPreviewService,
                fragmentRepository,
                securityContextAccessor,
                jsonMapper,
                dtoMapper,
                revisionService,
                llmClient,
                jsonExtractorUtil
        );
        lenient().when(runRepository.findById(any(UUID.class))).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(0);
            return Mono.just(ArtifactRun.builder()
                    .id(runId)
                    .status(ArtifactRun.STATUS_RUNNING)
                    .build());
        });
        lenient().when(runRepository.completeRunningRun(any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.just(1));
    }

    @Test
    void generationContractUsesCanonicalPayloadCollectionsForAllArtifactTypes() throws Exception {
        for (Map.Entry<String, String> expected : canonicalCollections().entrySet()) {
            Map<String, Object> contract = invokeGenerationContract(expected.getKey());

            assertThat(contract)
                    .containsEntry("contractVersion", "artifact-generation-v2")
                    .containsEntry("primaryCollection", expected.getValue())
                    .containsEntry("collectionField", expected.getValue());
            assertThat(listValue(contract.get("requiredTopLevelFields")))
                    .as(expected.getKey())
                    .contains(expected.getValue());
        }
    }

    @Test
    void generationContractDefinesItemFieldsAndSourceKindsForAllArtifactTypes() throws Exception {
        for (String artifactType : canonicalCollections().keySet()) {
            Map<String, Object> contract = invokeGenerationContract(artifactType);

            assertThat(listValue(contract.get("requiredItemFields")))
                    .as(artifactType + " requiredItemFields")
                    .isNotEmpty()
                    .contains("sourceCitationIds");
            assertThat(listValue(contract.get("allowedSourceKinds")))
                    .as(artifactType + " allowedSourceKinds")
                    .isNotEmpty();
            assertThat(listValue(contract.get("groundingRules")))
                    .as(artifactType + " groundingRules")
                    .isNotEmpty();
        }
    }

    @Test
    void generationContractIncludesFewShotExamplesForProblematicArtifactTypes() throws Exception {
        for (String artifactType : List.of(
                "TABLE_DESCRIPTION_PAGE",
                "API_PAGE",
                "CONFIGURATIONS_PAGE",
                "DATA_CONTRACTS_PAGE",
                "DOMAIN_ENTITIES_PAGE")) {

            Map<String, Object> contract = invokeGenerationContract(artifactType);
            String collectionField = String.valueOf(contract.get("collectionField"));
            List<Object> examples = listValue(contract.get("fewShotExamples"));

            assertThat(examples)
                    .as(artifactType + " fewShotExamples")
                    .isNotEmpty();
            assertThat(examples)
                    .allSatisfy(example -> assertThat(mapValue(example).get("payload"))
                            .as(artifactType + " few-shot payload")
                            .isInstanceOf(Map.class));
            assertThat(examples)
                    .anySatisfy(example -> assertThat(mapValue(mapValue(example).get("payload")))
                            .containsKey(collectionField));
        }
    }

    @Test
    void parseLlmBuiltArtifactRendersMarkdownWhenResponseOnlyContainsPayload() throws Exception {
        String llmResponse = """
                {
                  "payload": {
                    "tableName": "payments_payload_only",
                    "businessPurpose": "Хранит платежные операции из биллинга.",
                    "sourceSystem": "billing",
                    "columns": [
                      {
                        "name": "payment_id",
                        "type": "UUID",
                        "required": true,
                        "description": "Идентификатор платежа.",
                        "businessMeaning": "Связывает запись с платежной операцией."
                      }
                    ],
                    "keys": [],
                    "relations": [],
                    "validationRules": [],
                    "usageExamples": [],
                    "risks": [],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  }
                }
                """;

        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "parseLlmBuiltArtifact",
                String.class,
                KnowledgePage.class,
                List.class
        );
        method.setAccessible(true);
        Object built = method.invoke(service, llmResponse, KnowledgePage.builder()
                .id(UUID.fromString("22222222-2222-2222-2222-222222222222"))
                .title("Описание платежей")
                .content("Таблица платежей")
                .build(), List.of());
        Method markdownMethod = built.getClass().getDeclaredMethod("markdown");
        markdownMethod.setAccessible(true);

        assertThat((String) markdownMethod.invoke(built))
                .contains("# Описание таблицы: payments_payload_only")
                .contains("## Назначение")
                .contains("| payment_id | UUID | да | Идентификатор платежа.")
                .contains("## Источники")
                .contains("Описание платежей");
    }

    @Test
    void previewMatchesTableDescriptionPageGoldenDataset() throws Exception {
        Map<String, Object> fixture = loadFixture();
        Map<String, Object> sourcePageFixture = mapValue(fixture.get("sourcePage"));
        UUID templateId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID pageId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID contractId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID skillId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID skillVersionId = UUID.fromString("88888888-8888-8888-8888-888888888888");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("Описание таблицы")
                .artifactType(stringValue(fixture.get("artifactType")))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title(stringValue(sourcePageFixture.get("title")))
                .content(stringValue(sourcePageFixture.get("content")))
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("table-description-writer")
                .name("Table description writer")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Generate the artifact strictly from source fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String llmResponse = llmResponseFromFixture(fixture, "page-" + pageId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.fromIterable(validators()));
        when(decompositionPreviewService.previewPage(eq(pageId), any())).thenReturn(Mono.empty());
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(2048)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 210, 120)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.fromString("44444444-4444-4444-4444-444444444444"));
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.fromString("55555555-5555-5555-5555-555555555555"));
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder()
                        .id(UUID.fromString("66666666-6666-6666-6666-666666666666"))
                        .build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> assertMatchesFixture(response, fixture))
                .verifyComplete();
    }

    @Test
    void previewRepairsStructurallyInvalidLlmJsonOnceBeforeFailingGeneration() throws Exception {
        Map<String, Object> fixture = loadFixture();
        UUID templateId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID pageId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID contractId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID skillId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID skillVersionId = UUID.fromString("88888888-8888-8888-8888-888888888888");
        Map<String, Object> sourcePageFixture = mapValue(fixture.get("sourcePage"));

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("Страница описания таблицы")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title(stringValue(sourcePageFixture.get("title")))
                .content(stringValue(sourcePageFixture.get("content")))
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("table-description-writer")
                .name("Table description writer")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Generate the artifact strictly from source fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String repairedLlmResponse = llmResponseFromFixture(fixture, "page-" + pageId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.fromIterable(validators()));
        when(decompositionPreviewService.previewPage(eq(pageId), any())).thenReturn(Mono.empty());
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(2048)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse("{\"payload\":", 100, 50)));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-json-repair-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(2048)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(repairedLlmResponse, 30, 40)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.fromString("44444444-4444-4444-4444-444444444444"));
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.fromString("55555555-5555-5555-5555-555555555555"));
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertMatchesFixture(response, fixture);
                    assertThat(response.run().tokenInput()).isEqualTo(130L);
                    assertThat(response.run().tokenOutput()).isEqualTo(90L);
                })
                .verifyComplete();

        verify(eventRepository, atLeast(1)).save(eventCaptor.capture());
        assertThat(eventCaptor.getAllValues())
                .anySatisfy(event -> {
                    assertThat(event.getStage()).isEqualTo("ARTIFACT_JSON_REPAIR");
                    assertThat(event.getStatus()).isEqualTo(ArtifactRunEvent.STATUS_COMPLETED);
                    assertThat(jsonMapper.toMap(event.getPayloadJson()))
                            .containsEntry("attempts", 1)
                            .containsEntry("artifactType", "TABLE_DESCRIPTION_PAGE");
                });
    }

    @Test
    void previewUsesActiveSkillVersionsAndConfiguredLlmForArtifactGeneration() {
        UUID templateId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID pageId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID contractId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID skillId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID skillVersionId = UUID.fromString("88888888-8888-8888-8888-888888888888");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("Описание таблицы")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0")
                .jsonSchemaJson(Json.of("""
                        {
                          "required": ["tableName", "businessPurpose", "columns", "openQuestions", "sourceCitationIds"],
                          "properties": {
                            "tableName": { "type": "string" },
                            "businessPurpose": { "type": "string" },
                            "sourceSystem": { "type": "string" },
                            "columns": {
                              "type": "array",
                              "items": {
                                "type": "object",
                                "properties": {
                                  "name": { "type": "string" },
                                  "type": { "type": "string" },
                                  "required": { "type": "boolean" },
                                  "description": { "type": "string" },
                                  "businessMeaning": { "type": "string" },
                                  "constraints": { "type": "array" },
                                  "examples": { "type": "array" },
                                  "sourceCitationIds": { "type": "array" }
                                }
                              }
                            },
                            "keys": { "type": "array" },
                            "relations": { "type": "array" },
                            "validationRules": { "type": "array" },
                            "usageExamples": { "type": "array" },
                            "risks": { "type": "array" },
                            "openQuestions": { "type": "array" },
                            "sourceCitationIds": { "type": "array" }
                          }
                        }
                        """))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Описание платежей")
                .content("Таблица payments содержит payment_id UUID и status TEXT.")
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("table-description-writer")
                .name("Автор описания таблицы")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{\"requires\":[\"sourceFragments\"]}"))
                .outputContractJson(Json.of("""
                        {
                          "patchFields": ["payload", "markdown", "citations"],
                          "payloadSchema": {
                            "properties": {
                              "sourceSystem": {
                                "type": "string",
                                "description": "Source system identified by the artifact skill."
                              }
                            },
                            "required": ["sourceSystem"]
                          }
                        }
                        """))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("2.0.0")
                .instruction("Сформируй описание таблицы строго по источнику.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "tableName": "payments_from_llm",
                    "businessPurpose": "LLM сформировал назначение таблицы платежей по источнику.",
                    "sourceSystem": "billing",
                    "columns": [
                      {
                        "name": "payment_id",
                        "type": "UUID",
                        "required": true,
                        "description": "Идентификатор платежа из источника.",
                        "businessMeaning": "Связывает платеж с операцией.",
                        "constraints": [],
                        "examples": [],
                        "sourceCitationIds": []
                      }
                    ],
                    "keys": [],
                    "relations": [],
                    "validationRules": [],
                    "usageExamples": [],
                    "risks": [],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "markdown": "# Описание таблицы: payments_from_llm\\n\\n## Назначение\\n\\nLLM сформировал назначение таблицы платежей по источнику.\\n\\n## Колонки\\n\\n| Колонка | Тип | Обязательная | Описание | Бизнес-смысл |\\n|---|---|---|---|---|\\n| payment_id | UUID | да | Идентификатор платежа из источника. | Связывает платеж с операцией. |\\n\\n## Ключи и связи\\n\\nКлючи и связи не указаны.\\n\\n## Ограничения и правила\\n\\nОграничения не указаны.\\n\\n## Примеры использования\\n\\nПримеры не указаны.\\n\\n## Риски\\n\\nРиски не указаны.\\n\\n## Открытые вопросы\\n\\nОткрытых вопросов нет.\\n\\n## Источники\\n\\n- source",
                  "citations": [
                    { "fieldPath": "tableName", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "businessPurpose", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "columns[0].name", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "columns[0].description", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(sourceFragmentId, sourceFragmentId, sourceFragmentId, sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true)
        ));
        when(decompositionPreviewService.previewPage(eq(pageId), any())).thenReturn(Mono.empty());
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                any(LlmRequestOptions.class)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 321, 123)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.fromString("44444444-4444-4444-4444-444444444444"));
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.fromString("55555555-5555-5555-5555-555555555555"));
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of("llm", Map.of(
                        "provider", "OPENAI",
                        "model", "real-artifact-model",
                        "maxOutputTokens", 2048
                ))
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().payload()).containsEntry("tableName", "payments_from_llm");
                    assertThat(response.artifact().renderedMarkdown()).contains("LLM сформировал");
                    assertThat(response.run().tokenInput()).isEqualTo(321L);
                    assertThat(response.run().tokenOutput()).isEqualTo(123L);
                    assertThat(response.citations()).hasSize(4);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();

        ArgumentCaptor<LlmRequestOptions> optionsCaptor = ArgumentCaptor.forClass(LlmRequestOptions.class);
        verify(llmClient).callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                optionsCaptor.capture());
        LlmRequestOptions capturedOptions = optionsCaptor.getValue();
        assertThat(capturedOptions.provider()).isEqualTo(LlmProvider.OPENAI);
        assertThat(capturedOptions.modelName()).isEqualTo("real-artifact-model");
        assertThat(capturedOptions.json()).isTrue();
        assertThat(capturedOptions.maxOutputTokens()).isEqualTo(2048);
        assertThat(capturedOptions.hasStructuredOutputSchema()).isTrue();

        JsonSchemaResponseFormat responseFormat = capturedOptions.structuredOutputSchema();
        assertThat(responseFormat.name()).isEqualTo("artifact_agent_table_description_page");
        assertThat(responseFormat.strict()).isTrue();
        Map<String, Object> responseSchema = responseFormat.schema();
        assertThat(responseSchema)
                .containsEntry("type", "object")
                .containsEntry("additionalProperties", false);
        assertThat(listValue(responseSchema.get("required"))).contains("payload", "markdown", "citations");
        Map<String, Object> responseProperties = mapValue(responseSchema.get("properties"));
        Map<String, Object> payloadSchema = mapValue(responseProperties.get("payload"));
        assertThat(payloadSchema)
                .containsEntry("type", "object")
                .containsEntry("additionalProperties", false);
        assertThat(listValue(payloadSchema.get("required")))
                .contains("tableName", "businessPurpose", "columns", "sourceSystem");
        Map<String, Object> payloadProperties = mapValue(payloadSchema.get("properties"));
        assertThat(mapValue(payloadProperties.get("sourceSystem")))
                .containsEntry("description", "Source system identified by the artifact skill.");
        Map<String, Object> columnItems = mapValue(mapValue(payloadProperties.get("columns")).get("items"));
        assertThat(columnItems).containsEntry("additionalProperties", false);
        assertThat(listValue(columnItems.get("required"))).contains("name", "description", "sourceCitationIds");
        Map<String, Object> citationItems = mapValue(mapValue(responseProperties.get("citations")).get("items"));
        assertThat(citationItems).containsEntry("additionalProperties", false);
    }

    @Test
    void previewBuildsStandaloneTableOfContentsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
        UUID pageId = UUID.fromString("bbbbbbbb-2222-2222-2222-222222222222");
        UUID contractId = UUID.fromString("cccccccc-3333-3333-3333-333333333333");
        UUID skillId = UUID.fromString("dddddddd-4444-4444-4444-444444444444");
        UUID skillVersionId = UUID.fromString("eeeeeeee-5555-5555-5555-555555555555");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-of-contents-page")
                .name("Оглавление")
                .artifactType("TABLE_OF_CONTENTS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 3072
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payments API")
                .content("""
                        # Payments API
                        ## Auth
                        ## Capture
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("toc-markdown-writer")
                .name("TOC markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build a table of contents from source headings.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payments API",
                    "summary": "Recovered from source headings.",
                    "items": [
                      { "title": "Payments API", "level": 1 },
                      { "title": "Auth", "level": 2 },
                      { "title": "Capture", "level": 2 }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "items[0].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "items[1].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "items[2].title", "sourceFragmentId": "%s", "confidence": 0.90 }
                  ]
                }
                """.formatted(sourceFragmentId, sourceFragmentId, sourceFragmentId, sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("toc-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("toc-anchor-integrity-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("toc-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("toc-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("toc-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("TABLE_OF_CONTENTS_PAGE");
                    assertThat(response.artifact().title()).contains("Payments API");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payments API");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Оглавление: Payments API");
                    assertThat(response.artifact().renderedMarkdown()).contains("- [Payments API](#payments-api)");
                    assertThat(response.artifact().renderedMarkdown()).contains("  - [Auth](#auth)");
                    assertThat(response.citations()).hasSize(4);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
        verify(llmClient, never()).callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(3072));
    }

    @Test
    void previewBuildsStandaloneSectionBoundariesTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-6666-6666-6666-666666666666");
        UUID pageId = UUID.fromString("bbbbbbbb-7777-7777-7777-777777777777");
        UUID contractId = UUID.fromString("cccccccc-8888-8888-8888-888888888888");
        UUID skillId = UUID.fromString("dddddddd-9999-9999-9999-999999999999");
        UUID skillVersionId = UUID.fromString("eeeeeeee-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("section-boundaries-page")
                .name("Границы секций")
                .artifactType("SECTION_BOUNDARIES_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 3072
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payments API")
                .content("""
                        # Payments API
                        ## Auth
                        API key rules stay together.
                        ## Capture
                        Payload example stays inside Capture.
                        ## Refund
                        Refund steps stay together.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("section-boundary-markdown-writer")
                .name("Section boundary markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build section boundaries from source headings.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payments API",
                    "summary": "Recovered from source section boundaries.",
                    "sections": [
                      { "title": "Payments API", "level": 1, "order": 1, "startMarker": "# Payments API", "endMarker": "## Auth" },
                      { "title": "Auth", "level": 2, "order": 2, "startMarker": "## Auth", "endMarker": "## Capture" },
                      { "title": "Capture", "level": 2, "order": 3, "startMarker": "## Capture", "endMarker": "## Refund" },
                      { "title": "Refund", "level": 2, "order": 4, "startMarker": "## Refund", "endMarker": "EOF" }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "sections[0].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[0].startMarker", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[1].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[1].startMarker", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[2].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[2].startMarker", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[3].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "sections[3].startMarker", "sourceFragmentId": "%s", "confidence": 0.90 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("section-boundaries-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("section-boundary-order-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("section-boundary-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("section-boundary-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("section-boundary-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("SECTION_BOUNDARIES_PAGE");
                    assertThat(response.artifact().title()).contains("Payments API");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payments API");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Границы секций: Payments API");
                    assertThat(response.artifact().renderedMarkdown()).contains("Auth | line ");
                    assertThat(response.artifact().renderedMarkdown()).contains(": ## Auth | line ");
                    assertThat(response.artifact().renderedMarkdown()).contains("Refund | line ");
                    assertThat(response.artifact().renderedMarkdown()).contains(": ## Refund | EOF |");
                    assertThat(response.citations()).hasSize(9);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
        verify(llmClient, never()).callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(3072));
    }

    @Test
    void previewBuildsStandaloneRequirementsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-7777-7777-7777-777777777777");
        UUID pageId = UUID.fromString("bbbbbbbb-8888-8888-8888-888888888888");
        UUID contractId = UUID.fromString("cccccccc-9999-9999-9999-999999999999");
        UUID skillId = UUID.fromString("dddddddd-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID skillVersionId = UUID.fromString("eeeeeeee-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("requirements-page")
                .name("Требования")
                .artifactType("REQUIREMENTS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Checkout Rules")
                .content("""
                        # Checkout Rules
                        Система должна сохранять заказ после подтверждения оплаты.
                        Если платеж отклонен, система должна показать причину отказа.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("requirements-markdown-writer")
                .name("Requirements markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build requirements page from source statements.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Checkout Rules",
                    "summary": "Требования checkout-процесса извлечены из источника.",
                    "requirements": [
                      {
                        "id": "REQ-001",
                        "title": "Сохранение заказа",
                        "statement": "Система должна сохранять заказ после подтверждения оплаты.",
                        "requirementType": "FUNCTIONAL",
                        "priority": "MEDIUM",
                        "fragmentType": "REQUIREMENT",
                        "acceptanceCriteria": [],
                        "businessRules": [],
                        "constraints": [],
                        "sourcePath": "Checkout Rules",
                        "sourceSnippet": "Система должна сохранять заказ после подтверждения оплаты.",
                        "testabilityScore": 0.88,
                        "sourceCitationIds": []
                      },
                      {
                        "id": "REQ-002",
                        "title": "Причина отказа платежа",
                        "statement": "Если платеж отклонен, система должна показать причину отказа.",
                        "requirementType": "BUSINESS_RULE",
                        "priority": "MEDIUM",
                        "fragmentType": "BUSINESS_RULE",
                        "acceptanceCriteria": [],
                        "businessRules": [],
                        "constraints": [],
                        "sourcePath": "Checkout Rules",
                        "sourceSnippet": "Если платеж отклонен, система должна показать причину отказа.",
                        "testabilityScore": 0.84,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "requirements[0].title", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "requirements[0].statement", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "requirements[1].title", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "requirements[1].statement", "sourceFragmentId": "%s", "confidence": 0.90 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("requirements-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("requirement-testability-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("requirement-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("requirement-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("requirement-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 210, 120)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("REQUIREMENTS_PAGE");
                    assertThat(response.artifact().title()).contains("Checkout Rules");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Checkout Rules");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Требования: Checkout Rules");
                    assertThat(response.artifact().renderedMarkdown()).contains("| REQ-001 | Сохранение заказа | FUNCTIONAL | MEDIUM | Система должна сохранять заказ после подтверждения оплаты.");
                    assertThat(response.artifact().renderedMarkdown()).contains("| REQ-002 | Причина отказа платежа | BUSINESS_RULE | MEDIUM | Если платеж отклонен, система должна показать причину отказа.");
                    assertThat(response.citations()).hasSize(5);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneProcessesTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-8888-8888-8888-888888888888");
        UUID pageId = UUID.fromString("bbbbbbbb-9999-9999-9999-999999999999");
        UUID contractId = UUID.fromString("cccccccc-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID skillId = UUID.fromString("dddddddd-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        UUID skillVersionId = UUID.fromString("eeeeeeee-cccc-cccc-cccc-cccccccccccc");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("processes-page")
                .name("Процессы")
                .artifactType("PROCESSES_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Checkout Flow")
                .content("""
                        # Checkout Flow
                        1. Пользователь выбирает товар и добавляет его в корзину.
                        2. Система рассчитывает итоговую стоимость.
                        3. Пользователь подтверждает оплату.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("process-markdown-writer")
                .name("Process markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build processes page from workflow steps.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Checkout Flow",
                    "summary": "Пользовательский путь оформления заказа извлечен из источника.",
                    "processes": [
                      {
                        "id": "PROC-001",
                        "title": "Оформление заказа",
                        "actor": "Пользователь",
                        "trigger": "",
                        "goal": "Создать оплаченный заказ",
                        "steps": [
                          {
                            "order": 1,
                            "actor": "Пользователь",
                            "action": "Пользователь выбирает товар и добавляет его в корзину.",
                            "expectedResult": "Товар добавлен в корзину.",
                            "stateTransition": "",
                            "sourcePath": "Checkout Flow",
                            "sourceSnippet": "1. Пользователь выбирает товар и добавляет его в корзину.",
                            "sourceCitationIds": []
                          },
                          {
                            "order": 2,
                            "actor": "Система",
                            "action": "Система рассчитывает итоговую стоимость.",
                            "expectedResult": "Итоговая стоимость рассчитана.",
                            "stateTransition": "",
                            "sourcePath": "Checkout Flow",
                            "sourceSnippet": "2. Система рассчитывает итоговую стоимость.",
                            "sourceCitationIds": []
                          },
                          {
                            "order": 3,
                            "actor": "Пользователь",
                            "action": "Пользователь подтверждает оплату.",
                            "expectedResult": "Оплата подтверждена.",
                            "stateTransition": "",
                            "sourcePath": "Checkout Flow",
                            "sourceSnippet": "3. Пользователь подтверждает оплату.",
                            "sourceCitationIds": []
                          }
                        ],
                        "alternativeFlows": [],
                        "rollbackRules": [],
                        "expectedResult": "Заказ оплачен.",
                        "sourcePath": "Checkout Flow",
                        "sourceSnippet": "1. Пользователь выбирает товар и добавляет его в корзину.",
                        "processConfidence": 0.86,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "processes[0].title", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "processes[0].steps[0].action", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "processes[0].steps[1].action", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "processes[0].steps[2].action", "sourceFragmentId": "%s", "confidence": 0.90 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("processes-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("process-step-order-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("process-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("process-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("process-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 230, 130)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("PROCESSES_PAGE");
                    assertThat(response.artifact().title()).contains("Checkout Flow");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Checkout Flow");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Процессы: Checkout Flow");
                    assertThat(response.artifact().renderedMarkdown()).contains("### PROC-001 — Оформление заказа");
                    assertThat(response.artifact().renderedMarkdown()).contains("| 1 | Пользователь | Пользователь выбирает товар и добавляет его в корзину.");
                    assertThat(response.artifact().renderedMarkdown()).contains("| 3 | Пользователь | Пользователь подтверждает оплату.");
                    assertThat(response.citations()).hasSize(5);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneIntegrationFlowsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-9999-9999-9999-999999999999");
        UUID pageId = UUID.fromString("bbbbbbbb-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID contractId = UUID.fromString("cccccccc-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        UUID skillId = UUID.fromString("dddddddd-cccc-cccc-cccc-cccccccccccc");
        UUID skillVersionId = UUID.fromString("eeeeeeee-dddd-dddd-dddd-dddddddddddd");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("integration-flows-page")
                .name("Интеграционные потоки")
                .artifactType("INTEGRATION_FLOWS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Integration")
                .content("""
                        # Payment Integration
                        Order Service -> Payment Gateway: отправляет payment request после подтверждения корзины.
                        Payment Gateway -> Order Service: возвращает payment status.
                        Повтор: 3 попытки при timeout.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("integration-flow-markdown-writer")
                .name("Integration flow markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build integration flows page from inter-system interactions.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Integration",
                    "summary": "Потоки между Order Service и Payment Gateway извлечены из источника.",
                    "integrationFlows": [
                      {
                        "id": "IFLOW-001",
                        "title": "Payment request",
                        "sourceSystem": "Order Service",
                        "targetSystem": "Payment Gateway",
                        "trigger": "подтверждение корзины",
                        "transport": "HTTP",
                        "payloadSummary": "payment request",
                        "producer": "Order Service",
                        "consumer": "Payment Gateway",
                        "orchestrationBoundary": "Payment Integration",
                        "retryPolicy": "3 попытки при timeout",
                        "failureHandling": "timeout фиксируется как ошибка интеграции",
                        "idempotencyKey": "",
                        "steps": [
                          {
                            "order": 1,
                            "source": "Order Service",
                            "target": "Payment Gateway",
                            "action": "отправляет payment request после подтверждения корзины.",
                            "payload": "payment request",
                            "expectedResult": "Payment Gateway принимает запрос.",
                            "sourcePath": "Payment Integration",
                            "sourceSnippet": "Order Service -> Payment Gateway: отправляет payment request после подтверждения корзины.",
                            "sourceCitationIds": []
                          }
                        ],
                        "risks": [],
                        "sourcePath": "Payment Integration",
                        "sourceSnippet": "Order Service -> Payment Gateway: отправляет payment request после подтверждения корзины.",
                        "flowConfidence": 0.88,
                        "sourceCitationIds": []
                      },
                      {
                        "id": "IFLOW-002",
                        "title": "Payment status callback",
                        "sourceSystem": "Payment Gateway",
                        "targetSystem": "Order Service",
                        "trigger": "payment status ready",
                        "transport": "HTTP",
                        "payloadSummary": "payment status",
                        "producer": "Payment Gateway",
                        "consumer": "Order Service",
                        "orchestrationBoundary": "Payment Integration",
                        "retryPolicy": "",
                        "failureHandling": "",
                        "idempotencyKey": "",
                        "steps": [
                          {
                            "order": 1,
                            "source": "Payment Gateway",
                            "target": "Order Service",
                            "action": "возвращает payment status.",
                            "payload": "payment status",
                            "expectedResult": "Order Service получает статус платежа.",
                            "sourcePath": "Payment Integration",
                            "sourceSnippet": "Payment Gateway -> Order Service: возвращает payment status.",
                            "sourceCitationIds": []
                          }
                        ],
                        "risks": [],
                        "sourcePath": "Payment Integration",
                        "sourceSnippet": "Payment Gateway -> Order Service: возвращает payment status.",
                        "flowConfidence": 0.86,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "integrationFlows[0].title", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[0].sourceSystem", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[0].targetSystem", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[0].trigger", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[1].title", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[1].sourceSystem", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[1].targetSystem", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "integrationFlows[1].trigger", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("integration-flows-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("integration-flow-endpoint-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("integration-flow-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("integration-flow-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("integration-flow-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 240, 150)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("INTEGRATION_FLOWS_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Integration");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Integration");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Интеграционные потоки: Payment Integration");
                    assertThat(response.artifact().renderedMarkdown()).contains("### IFLOW-001 — Payment request");
                    assertThat(response.artifact().renderedMarkdown()).contains("| 1 | Order Service | Payment Gateway | отправляет payment request после подтверждения корзины.");
                    assertThat(response.artifact().renderedMarkdown()).contains("| 1 | Payment Gateway | Order Service | возвращает payment status.");
                    assertThat(response.citations()).hasSize(9);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneEventsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID pageId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        UUID contractId = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
        UUID skillId = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
        UUID skillVersionId = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("events-page")
                .name("События")
                .artifactType("EVENTS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Events")
                .content("""
                        # Payment Events
                        Topic payment.created: Payment Service publishes event payment.created after payment approved with payload paymentId UUID, status STRING. Consumer: Order Service. Idempotency: paymentId. Retry: 3 attempts on timeout.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("event-markdown-writer")
                .name("Event markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build events page from event/topic contracts.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Events",
                    "summary": "Контракт события payment.created извлечен из источника.",
                    "events": [
                      {
                        "id": "EVT-001",
                        "eventName": "payment.created",
                        "topic": "payment.created",
                        "producer": "Payment Service",
                        "consumers": ["Order Service"],
                        "trigger": "payment approved",
                        "eventType": "CREATED",
                        "delivery": "Kafka",
                        "payloadFields": [
                          {
                            "name": "paymentId",
                            "type": "UUID",
                            "required": true,
                            "description": "Идентификатор платежа.",
                            "sourcePath": "Payment Events",
                            "sourceSnippet": "payload paymentId UUID, status STRING",
                            "sourceCitationIds": []
                          },
                          {
                            "name": "status",
                            "type": "STRING",
                            "required": true,
                            "description": "Статус платежа.",
                            "sourcePath": "Payment Events",
                            "sourceSnippet": "payload paymentId UUID, status STRING",
                            "sourceCitationIds": []
                          }
                        ],
                        "orderingRules": [],
                        "retryPolicy": "3 attempts on timeout",
                        "idempotencyKey": "paymentId",
                        "failureHandling": "timeout handled as retry",
                        "schemaVersion": "v1",
                        "sourcePath": "Payment Events",
                        "sourceSnippet": "Topic payment.created: Payment Service publishes event payment.created after payment approved with payload paymentId UUID, status STRING.",
                        "eventConfidence": 0.89,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "events[0].eventName", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "events[0].topic", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "events[0].producer", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "events[0].payloadFields[0].name", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "events[0].payloadFields[1].name", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("events-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("event-payload-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("event-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("event-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("event-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 230, 140)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("EVENTS_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Events");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Events");
                    assertThat(response.artifact().renderedMarkdown()).contains("# События: Payment Events");
                    assertThat(response.artifact().renderedMarkdown()).contains("### EVT-001 — payment.created");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Topic: payment.created");
                    assertThat(response.artifact().renderedMarkdown()).contains("| paymentId | UUID | да | Идентификатор платежа.");
                    assertThat(response.artifact().renderedMarkdown()).contains("| status | STRING | да | Статус платежа.");
                    assertThat(response.citations()).hasSize(6);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneApiTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        UUID pageId = UUID.fromString("98989898-9898-9898-9898-989898989898");
        UUID contractId = UUID.fromString("97979797-9797-9797-9797-979797979797");
        UUID skillId = UUID.fromString("96969696-9696-9696-9696-969696969696");
        UUID skillVersionId = UUID.fromString("95959595-9595-9595-9595-959595959595");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("api-page")
                .name("API")
                .artifactType("API_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payments API")
                .content("""
                        # Payments API
                        POST /payments: создает payment. Request: amount DECIMAL, currency STRING. Response 201: paymentId UUID, status STRING. Validation: amount required.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("api-markdown-writer")
                .name("API markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build API page from endpoint contracts.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payments API",
                    "summary": "Endpoint создания платежа извлечен из источника.",
                    "endpoints": [
                      {
                        "id": "API-001",
                        "title": "Create payment",
                        "method": "POST",
                        "path": "/payments",
                        "description": "Создает payment.",
                        "auth": "",
                        "requestFields": [
                          {
                            "name": "amount",
                            "type": "DECIMAL",
                            "required": true,
                            "description": "Сумма платежа.",
                            "sourcePath": "Payments API",
                            "sourceSnippet": "Request: amount DECIMAL, currency STRING",
                            "sourceCitationIds": []
                          },
                          {
                            "name": "currency",
                            "type": "STRING",
                            "required": true,
                            "description": "Валюта платежа.",
                            "sourcePath": "Payments API",
                            "sourceSnippet": "Request: amount DECIMAL, currency STRING",
                            "sourceCitationIds": []
                          }
                        ],
                        "responseFields": [
                          {
                            "name": "paymentId",
                            "type": "UUID",
                            "required": true,
                            "description": "Идентификатор платежа.",
                            "sourcePath": "Payments API",
                            "sourceSnippet": "Response 201: paymentId UUID, status STRING",
                            "sourceCitationIds": []
                          },
                          {
                            "name": "status",
                            "type": "STRING",
                            "required": true,
                            "description": "Статус платежа.",
                            "sourcePath": "Payments API",
                            "sourceSnippet": "Response 201: paymentId UUID, status STRING",
                            "sourceCitationIds": []
                          }
                        ],
                        "statusCodes": [
                          {
                            "code": "201",
                            "description": "Платеж создан.",
                            "sourcePath": "Payments API",
                            "sourceSnippet": "Response 201",
                            "sourceCitationIds": []
                          }
                        ],
                        "validationRules": ["amount required"],
                        "examples": [],
                        "sourcePath": "Payments API",
                        "sourceSnippet": "POST /payments: создает payment. Request: amount DECIMAL, currency STRING. Response 201: paymentId UUID, status STRING.",
                        "apiConfidence": 0.89,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "endpoints[0].method", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "endpoints[0].path", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "endpoints[0].responseFields[0].name", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "endpoints[0].responseFields[1].name", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("api-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("api-request-response-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("api-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("api-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("api-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 235, 145)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("API_PAGE");
                    assertThat(response.artifact().title()).contains("Payments API");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payments API");
                    assertThat(response.artifact().renderedMarkdown()).contains("# API: Payments API");
                    assertThat(response.artifact().renderedMarkdown()).contains("### API-001 — POST /payments");
                    assertThat(response.artifact().renderedMarkdown()).contains("| amount | DECIMAL | да | Сумма платежа.");
                    assertThat(response.artifact().renderedMarkdown()).contains("| paymentId | UUID | да | Идентификатор платежа.");
                    assertThat(response.artifact().renderedMarkdown()).contains("| 201 | Платеж создан.");
                    assertThat(response.citations()).hasSize(5);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneConfigurationsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("94949494-9494-9494-9494-949494949494");
        UUID pageId = UUID.fromString("93939393-9393-9393-9393-939393939393");
        UUID contractId = UUID.fromString("92929292-9292-9292-9292-929292929292");
        UUID skillId = UUID.fromString("91919191-9191-9191-9191-919191919191");
        UUID skillVersionId = UUID.fromString("90909090-9090-9090-9090-909090909090");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("configurations-page")
                .name("Конфигурации")
                .artifactType("CONFIGURATIONS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Configuration")
                .content("""
                        # Payment Configuration
                        Feature flag payment.retry.enabled: default true; allowed true,false; impact enables retry attempts for payment timeout.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("configuration-markdown-writer")
                .name("Configuration markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build configurations page from feature flags and settings.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Configuration",
                    "summary": "Feature flag payment.retry.enabled извлечен из источника.",
                    "configurations": [
                      {
                        "id": "CFG-001",
                        "parameter": "payment.retry.enabled",
                        "displayName": "Payment retry",
                        "configurationType": "FEATURE_FLAG",
                        "environment": "",
                        "scope": "Payment Service",
                        "defaultValue": "true",
                        "allowedValues": ["true", "false"],
                        "valueType": "BOOLEAN",
                        "impact": "enables retry attempts for payment timeout",
                        "limits": [],
                        "rolloutRules": [],
                        "risks": [],
                        "sourcePath": "Payment Configuration",
                        "sourceSnippet": "Feature flag payment.retry.enabled: default true; allowed true,false; impact enables retry attempts for payment timeout.",
                        "configurationConfidence": 0.89,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "configurations[0].parameter", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "configurations[0].defaultValue", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "configurations[0].impact", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("configurations-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("configuration-value-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("configuration-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("configuration-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("configuration-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 220, 130)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("CONFIGURATIONS_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Configuration");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Configuration");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Конфигурации: Payment Configuration");
                    assertThat(response.artifact().renderedMarkdown()).contains("| CFG-001 | payment.retry.enabled | FEATURE_FLAG | true | true, false");
                    assertThat(response.artifact().renderedMarkdown()).contains("enables retry attempts for payment timeout");
                    assertThat(response.citations()).hasSize(4);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneDataContractsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("89898989-8989-8989-8989-898989898989");
        UUID pageId = UUID.fromString("88888888-8888-8888-8888-888888888888");
        UUID contractId = UUID.fromString("87878787-8787-8787-8787-878787878787");
        UUID skillId = UUID.fromString("86868686-8686-8686-8686-868686868686");
        UUID skillVersionId = UUID.fromString("85858585-8585-8585-8585-858585858585");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("data-contracts-page")
                .name("Контракты данных")
                .artifactType("DATA_CONTRACTS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Data Contracts")
                .content("""
                        # Payment Data Contracts
                        PaymentDto fields: paymentId UUID required, amount DECIMAL required, status STRING optional; compatibility: amount must remain decimal.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("data-contract-markdown-writer")
                .name("Data contract markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build data contracts page from DTO and schema fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Data Contracts",
                    "summary": "PaymentDto schema is extracted from the source.",
                    "dataContracts": [
                      {
                        "id": "DC-001",
                        "entity": "PaymentDto",
                        "displayName": "Payment DTO",
                        "schemaType": "DTO",
                        "version": "",
                        "fields": [
                          {
                            "name": "paymentId",
                            "type": "UUID",
                            "required": true,
                            "description": "Payment identifier",
                            "constraints": [],
                            "defaultValue": "",
                            "example": "",
                            "sourcePath": "Payment Data Contracts",
                            "sourceSnippet": "PaymentDto fields: paymentId UUID required, amount DECIMAL required, status STRING optional.",
                            "sourceCitationIds": []
                          },
                          {
                            "name": "amount",
                            "type": "DECIMAL",
                            "required": true,
                            "description": "Payment amount",
                            "constraints": [],
                            "defaultValue": "",
                            "example": "",
                            "sourcePath": "Payment Data Contracts",
                            "sourceSnippet": "PaymentDto fields: paymentId UUID required, amount DECIMAL required, status STRING optional.",
                            "sourceCitationIds": []
                          },
                          {
                            "name": "status",
                            "type": "STRING",
                            "required": false,
                            "description": "Payment status",
                            "constraints": [],
                            "defaultValue": "",
                            "example": "",
                            "sourcePath": "Payment Data Contracts",
                            "sourceSnippet": "PaymentDto fields: paymentId UUID required, amount DECIMAL required, status STRING optional.",
                            "sourceCitationIds": []
                          }
                        ],
                        "requiredFields": ["paymentId", "amount"],
                        "constraints": [],
                        "validationRules": [],
                        "compatibilityNotes": "amount must remain decimal",
                        "sourcePath": "Payment Data Contracts",
                        "sourceSnippet": "PaymentDto fields: paymentId UUID required, amount DECIMAL required, status STRING optional; compatibility: amount must remain decimal.",
                        "contractConfidence": 0.90,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "dataContracts[0].entity", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "dataContracts[0].fields[0].name", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "dataContracts[0].fields[0].type", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "dataContracts[0].fields[1].name", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "dataContracts[0].fields[1].type", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "dataContracts[0].fields[2].name", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "dataContracts[0].fields[2].type", "sourceFragmentId": "%s", "confidence": 0.87 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("data-contracts-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("data-contract-field-schema-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("data-contract-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("data-contract-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("data-contract-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 260, 170)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("DATA_CONTRACTS_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Data Contracts");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Data Contracts");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Контракты данных: Payment Data Contracts");
                    assertThat(response.artifact().renderedMarkdown()).contains("### DC-001 - PaymentDto");
                    assertThat(response.artifact().renderedMarkdown()).contains("| paymentId | UUID | true | Payment identifier");
                    assertThat(response.artifact().renderedMarkdown()).contains("| amount | DECIMAL | true | Payment amount");
                    assertThat(response.artifact().renderedMarkdown()).contains("| status | STRING | false | Payment status");
                    assertThat(response.artifact().renderedMarkdown()).contains("amount must remain decimal");
                    assertThat(response.citations()).hasSize(8);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneTestDataTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("84848484-8484-8484-8484-848484848484");
        UUID pageId = UUID.fromString("83838383-8383-8383-8383-838383838383");
        UUID contractId = UUID.fromString("82828282-8282-8282-8282-828282828282");
        UUID skillId = UUID.fromString("81818181-8181-8181-8181-818181818181");
        UUID skillVersionId = UUID.fromString("80808080-8080-8080-8080-808080808080");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("test-data-page")
                .name("Тестовые данные")
                .artifactType("TEST_DATA_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Test Data")
                .content("""
                        # Payment Test Data
                        Test data Payment amount boundaries: record order-at-limit amount=5000 expected accepted; record order-over-limit amount=5001 expected rejected; constraints: amount must be positive.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("test-data-markdown-writer")
                .name("Test data markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build test data page from fixtures, samples and boundary values.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Test Data",
                    "summary": "Payment amount boundary test data is extracted from the source.",
                    "testDataSets": [
                      {
                        "id": "TD-001",
                        "dataset": "Payment amount boundaries",
                        "purpose": "Validate payment amount boundary",
                        "scenario": "Payment amount validation",
                        "fixtureType": "BOUNDARY",
                        "records": [
                          {
                            "name": "order-at-limit",
                            "values": { "amount": "5000" },
                            "expectedUse": "accepted",
                            "category": "BOUNDARY",
                            "sourcePath": "Payment Test Data",
                            "sourceSnippet": "record order-at-limit amount=5000 expected accepted",
                            "sourceCitationIds": []
                          },
                          {
                            "name": "order-over-limit",
                            "values": { "amount": "5001" },
                            "expectedUse": "rejected",
                            "category": "BOUNDARY",
                            "sourcePath": "Payment Test Data",
                            "sourceSnippet": "record order-over-limit amount=5001 expected rejected",
                            "sourceCitationIds": []
                          }
                        ],
                        "constraints": ["amount must be positive"],
                        "boundaryValues": ["5000", "5001"],
                        "preconditions": [],
                        "dataDependencies": [],
                        "risks": [],
                        "sourcePath": "Payment Test Data",
                        "sourceSnippet": "Test data Payment amount boundaries: record order-at-limit amount=5000 expected accepted; record order-over-limit amount=5001 expected rejected; constraints: amount must be positive.",
                        "testDataConfidence": 0.90,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "testDataSets[0].dataset", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "testDataSets[0].records[0].name", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "testDataSets[0].records[1].name", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("test-data-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("test-data-record-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("test-data-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("test-data-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("test-data-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 245, 150)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("TEST_DATA_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Test Data");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Test Data");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Тестовые данные: Payment Test Data");
                    assertThat(response.artifact().renderedMarkdown()).contains("### TD-001 - Payment amount boundaries");
                    assertThat(response.artifact().renderedMarkdown()).contains("| order-at-limit | amount=5000 | BOUNDARY | accepted");
                    assertThat(response.artifact().renderedMarkdown()).contains("| order-over-limit | amount=5001 | BOUNDARY | rejected");
                    assertThat(response.artifact().renderedMarkdown()).contains("amount must be positive");
                    assertThat(response.citations()).hasSize(4);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneRuleClassificationTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("79797979-7979-7979-7979-797979797979");
        UUID pageId = UUID.fromString("78787878-7878-7878-7878-787878787878");
        UUID contractId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID skillId = UUID.fromString("76767676-7676-7676-7676-767676767676");
        UUID skillVersionId = UUID.fromString("75757575-7575-7575-7575-757575757575");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("rule-classification-page")
                .name("Классификация правил")
                .artifactType("RULE_CLASSIFICATION_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Business Rules")
                .content("""
                        # Payment Business Rules
                        Rule payment-limit: If amount is greater than 5000, payment requires manager approval; priority HIGH; risk HIGH; test design boundary.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("rule-classification-markdown-writer")
                .name("Rule classification markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build rule classification page from business rules.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Business Rules",
                    "summary": "Payment limit rule is classified by risk and test design approach.",
                    "classifiedRules": [
                      {
                        "id": "RULE-001",
                        "title": "payment-limit",
                        "statement": "If amount is greater than 5000, payment requires manager approval; priority HIGH; risk HIGH; test design boundary.",
                        "ruleType": "BUSINESS_RULE",
                        "priority": "HIGH",
                        "riskLevel": "HIGH",
                        "testDesignApproach": "BOUNDARY",
                        "rationale": "Amount limit affects approval flow and boundary coverage.",
                        "conditions": ["amount is greater than 5000"],
                        "actions": ["payment requires manager approval"],
                        "exceptions": [],
                        "sourcePath": "Payment Business Rules",
                        "sourceSnippet": "Rule payment-limit: If amount is greater than 5000, payment requires manager approval; priority HIGH; risk HIGH; test design boundary.",
                        "classificationConfidence": 0.90,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "classifiedRules[0].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "classifiedRules[0].statement", "sourceFragmentId": "%s", "confidence": 0.89 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("rule-classification-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("rule-classification-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("rule-classification-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("rule-classification-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("rule-classification-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 230, 145)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("RULE_CLASSIFICATION_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Business Rules");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Business Rules");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Классификация правил: Payment Business Rules");
                    assertThat(response.artifact().renderedMarkdown()).contains("| RULE-001 | payment-limit | BUSINESS_RULE | HIGH | HIGH | BOUNDARY");
                    assertThat(response.artifact().renderedMarkdown()).contains("If amount is greater than 5000, payment requires manager approval");
                    assertThat(response.artifact().renderedMarkdown()).contains("Amount limit affects approval flow and boundary coverage.");
                    assertThat(response.citations()).hasSize(3);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneDomainEntitiesTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("74747474-7474-7474-7474-747474747474");
        UUID pageId = UUID.fromString("73737373-7373-7373-7373-737373737373");
        UUID contractId = UUID.fromString("72727272-7272-7272-7272-727272727272");
        UUID skillId = UUID.fromString("71717171-7171-7171-7171-717171717171");
        UUID skillVersionId = UUID.fromString("70707070-7070-7070-7070-707070707070");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("domain-entities-page")
                .name("Доменные сущности")
                .artifactType("DOMAIN_ENTITIES_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Domain Model")
                .content("""
                        # Payment Domain Model
                        Entity Payment: identifier paymentId; attributes paymentId UUID required; references Order.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("domain-entity-markdown-writer")
                .name("Domain entity markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build domain entities page from domain model fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Domain Model",
                    "summary": "Payment domain model contains Payment entity and its Order relationship.",
                    "domainEntities": [
                      {
                        "id": "ENT-001",
                        "entity": "Payment",
                        "displayName": "Payment",
                        "entityType": "ENTITY",
                        "identifiers": ["paymentId"],
                        "attributes": [
                          {
                            "name": "paymentId",
                            "type": "UUID",
                            "required": true,
                            "description": "Payment identifier",
                            "sourcePath": "Payment Domain Model",
                            "sourceSnippet": "Entity Payment: identifier paymentId; attributes paymentId UUID required; references Order.",
                            "sourceCitationIds": []
                          }
                        ],
                        "relationships": [
                          {
                            "target": "Order",
                            "relationshipType": "REFERENCES",
                            "description": "Payment references Order.",
                            "cardinality": "",
                            "sourcePath": "Payment Domain Model",
                            "sourceSnippet": "Entity Payment: identifier paymentId; attributes paymentId UUID required; references Order.",
                            "sourceCitationIds": []
                          }
                        ],
                        "responsibilities": ["tracks payment identity"],
                        "lifecycleStates": [],
                        "sourcePath": "Payment Domain Model",
                        "sourceSnippet": "Entity Payment: identifier paymentId; attributes paymentId UUID required; references Order.",
                        "entityConfidence": 0.90,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "domainEntities[0].entity", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "domainEntities[0].attributes[0].name", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "domainEntities[0].relationships[0].target", "sourceFragmentId": "%s", "confidence": 0.88 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("domain-entities-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("domain-entity-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("domain-entity-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("domain-entity-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("domain-entity-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 240, 150)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("DOMAIN_ENTITIES_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Domain Model");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Domain Model");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Доменные сущности: Payment Domain Model");
                    assertThat(response.artifact().renderedMarkdown()).contains("### ENT-001 - Payment");
                    assertThat(response.artifact().renderedMarkdown()).contains("| paymentId | UUID | true");
                    assertThat(response.artifact().renderedMarkdown()).contains("| Order | REFERENCES");
                    assertThat(response.citations()).hasSize(4);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneDependenciesTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("69696969-6969-6969-6969-696969696969");
        UUID pageId = UUID.fromString("68686868-6868-6868-6868-686868686868");
        UUID contractId = UUID.fromString("67676767-6767-6767-6767-676767676767");
        UUID skillId = UUID.fromString("66666666-6666-6666-6666-666666666660");
        UUID skillVersionId = UUID.fromString("65656565-6565-6565-6565-656565656565");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("dependencies-page")
                .name("Зависимости")
                .artifactType("DEPENDENCIES_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Dependencies")
                .content("""
                        # Payment Dependencies
                        PaymentService depends on Fraud API via REST /fraud/check; criticality HIGH; fallback manual review.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("dependency-markdown-writer")
                .name("Dependency markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build dependencies page from dependency signals.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Dependencies",
                    "summary": "PaymentService relies on Fraud API for fraud checks before authorization.",
                    "dependencies": [
                      {
                        "id": "DEP-001",
                        "source": "PaymentService",
                        "target": "Fraud API",
                        "dependencyType": "API",
                        "direction": "OUTBOUND",
                        "channel": "REST /fraud/check",
                        "protocol": "REST",
                        "endpointOrTopic": "/fraud/check",
                        "purpose": "Fraud risk check before payment authorization.",
                        "criticality": "HIGH",
                        "riskLevel": "HIGH",
                        "failureMode": "Payment authorization cannot complete automatically.",
                        "fallback": "manual review",
                        "dataObjects": ["PaymentRiskRequest"],
                        "usageScenarios": ["payment authorization"],
                        "sourcePath": "Payment Dependencies",
                        "sourceSnippet": "PaymentService depends on Fraud API via REST /fraud/check; criticality HIGH; fallback manual review.",
                        "dependencyConfidence": 0.90,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "dependencies[0].source", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "dependencies[0].target", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "dependencies[0].dependencyType", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "dependencies[0].channel", "sourceFragmentId": "%s", "confidence": 0.87 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("dependencies-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("dependency-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("dependency-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("dependency-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("dependency-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 240, 150)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("DEPENDENCIES_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Dependencies");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Dependencies");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Зависимости: Payment Dependencies");
                    assertThat(response.artifact().renderedMarkdown()).contains("| DEP-001 | PaymentService | Fraud API | API | REST /fraud/check");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Endpoint/topic: /fraud/check");
                    assertThat(response.citations()).hasSize(5);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneCitationAuditTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("64646464-6464-6464-6464-646464646464");
        UUID pageId = UUID.fromString("63636363-6363-6363-6363-636363636363");
        UUID contractId = UUID.fromString("62626262-6262-6262-6262-626262626262");
        UUID skillId = UUID.fromString("61616161-6161-6161-6161-616161616161");
        UUID skillVersionId = UUID.fromString("60606060-6060-6060-6060-606060606060");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("citation-audit-page")
                .name("Цитирование")
                .artifactType("CITATION_AUDIT_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Evidence")
                .content("""
                        # Payment Evidence
                        Claim Payment requires fraud check; sourcePath Payments/Risk; sourceSnippet Payments require Fraud API check before authorization.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("citation-audit-markdown-writer")
                .name("Citation audit markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build citation audit page from claim and source evidence.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Evidence",
                    "summary": "Payment claim citations were checked against the source evidence.",
                    "citationFindings": [
                      {
                        "id": "CIT-001",
                        "claim": "Payment requires fraud check",
                        "sourcePath": "Payments/Risk",
                        "sourceSnippet": "Payments require Fraud API check before authorization.",
                        "citationTarget": "requirements[0].statement",
                        "coverageStatus": "SUPPORTED",
                        "issueType": "NONE",
                        "confidence": 0.91,
                        "recommendation": "Citation is sufficient.",
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "citationFindings[0].claim", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "citationFindings[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "citationFindings[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "citationFindings[0].coverageStatus", "sourceFragmentId": "%s", "confidence": 0.87 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("citation-audit-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("citation-audit-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("citation-audit-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("citation-audit-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("citation-audit-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 210, 130)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("CITATION_AUDIT_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Evidence");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Evidence");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Цитирование: Payment Evidence");
                    assertThat(response.artifact().renderedMarkdown()).contains("| CIT-001 | Payment requires fraud check | SUPPORTED | NONE | 0.91 | Payments/Risk");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Source snippet: Payments require Fraud API check before authorization.");
                    assertThat(response.citations()).hasSize(5);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneDeduplicationTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("5f5f5f5f-5f5f-5f5f-5f5f-5f5f5f5f5f5f");
        UUID pageId = UUID.fromString("5e5e5e5e-5e5e-5e5e-5e5e-5e5e5e5e5e5e");
        UUID contractId = UUID.fromString("5d5d5d5d-5d5d-5d5d-5d5d-5d5d5d5d5d5d");
        UUID skillId = UUID.fromString("5c5c5c5c-5c5c-5c5c-5c5c-5c5c5c5c5c5c");
        UUID skillVersionId = UUID.fromString("5b5b5b5b-5b5b-5b5b-5b5b-5b5b5b5b5b5b");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("deduplication-page")
                .name("Дедупликация")
                .artifactType("DEDUPLICATION_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        Duplicate Fraud check is required before payment authorization -> Payment requires fraud check; similarity 0.92; decision MERGE.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("deduplication-markdown-writer")
                .name("Deduplication markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build deduplication page from duplicate signals.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Repeated payment fraud check fragments were grouped into one canonical requirement.",
                    "duplicateGroups": [
                      {
                        "id": "DUP-001",
                        "canonicalFragmentId": "REQ-001",
                        "canonicalTitle": "Payment requires fraud check",
                        "duplicateFragmentIds": ["REQ-002"],
                        "duplicateTitles": ["Fraud check is required before payment authorization"],
                        "duplicateType": "SEMANTIC",
                        "similarityScore": 0.92,
                        "decision": "MERGE",
                        "rationale": "Both fragments describe the same fraud check before authorization.",
                        "mergeTarget": "REQ-001",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "Duplicate Fraud check is required before payment authorization -> Payment requires fraud check; similarity 0.92; decision MERGE.",
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "duplicateGroups[0].canonicalTitle", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "duplicateGroups[0].duplicateTitles[0]", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "duplicateGroups[0].duplicateType", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "duplicateGroups[0].decision", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "duplicateGroups[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "duplicateGroups[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.85 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("deduplication-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("deduplication-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("deduplication-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("deduplication-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("deduplication-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 230, 140)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("DEDUPLICATION_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Дедупликация: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| DUP-001 | Payment requires fraud check | Fraud check is required before payment authorization | SEMANTIC | 0.92 | MERGE");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Source snippet: Duplicate Fraud check is required before payment authorization -> Payment requires fraud check; similarity 0.92; decision MERGE.");
                    assertThat(response.citations()).hasSize(7);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneOverlapsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("6f6f6f6f-6f6f-6f6f-6f6f-6f6f6f6f6f6f");
        UUID pageId = UUID.fromString("6e6e6e6e-6e6e-6e6e-6e6e-6e6e6e6e6e6e");
        UUID contractId = UUID.fromString("6d6d6d6d-6d6d-6d6d-6d6d-6d6d6d6d6d6d");
        UUID skillId = UUID.fromString("6c6c6c6c-6c6c-6c6c-6c6c-6c6c6c6c6c6c");
        UUID skillVersionId = UUID.fromString("6b6b6b6b-6b6b-6b6b-6b6b-6b6b6b6b6b6b");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("overlaps-page")
                .name("Пересечения")
                .artifactType("OVERLAPS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        Overlap Payment authorization <-> Fraud check: shared validation boundary; overlap 0.71; recommendation ADJUST_BOUNDARY.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("overlap-markdown-writer")
                .name("Overlap markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build overlaps page from fragment overlap signals.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Payment authorization and fraud check fragments overlap on validation boundary.",
                    "overlapFindings": [
                      {
                        "id": "OVR-001",
                        "leftFragmentId": "REQ-001",
                        "leftTitle": "Payment authorization",
                        "rightFragmentId": "REQ-002",
                        "rightTitle": "Fraud check",
                        "overlapType": "BOUNDARY",
                        "overlapScore": 0.71,
                        "sharedTerms": ["authorization", "fraud check"],
                        "sharedScope": "Both fragments define pre-authorization risk validation.",
                        "boundaryIssue": "Fraud validation boundary is described in both fragments.",
                        "recommendation": "ADJUST_BOUNDARY",
                        "rationale": "Keep fragments separate but clarify where risk validation belongs.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "Overlap Payment authorization <-> Fraud check: shared validation boundary; overlap 0.71; recommendation ADJUST_BOUNDARY.",
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "overlapFindings[0].leftTitle", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "overlapFindings[0].rightTitle", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "overlapFindings[0].overlapType", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "overlapFindings[0].overlapScore", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "overlapFindings[0].recommendation", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "overlapFindings[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "overlapFindings[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.84 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("overlap-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("overlap-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("overlap-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("overlap-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("overlap-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 240, 150)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("OVERLAPS_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Пересечения: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| OVR-001 | Payment authorization | Fraud check | BOUNDARY | 0.71 | ADJUST_BOUNDARY");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Source snippet: Overlap Payment authorization <-> Fraud check: shared validation boundary; overlap 0.71; recommendation ADJUST_BOUNDARY.");
                    assertThat(response.citations()).hasSize(8);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneConsistencyAuditTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("7f7f7f7f-7f7f-7f7f-7f7f-7f7f7f7f7f7f");
        UUID pageId = UUID.fromString("7e7e7e7e-7e7e-7e7e-7e7e-7e7e7e7e7e7e");
        UUID contractId = UUID.fromString("7d7d7d7d-7d7d-7d7d-7d7d-7d7d7d7d7d7d");
        UUID skillId = UUID.fromString("7c7c7c7c-7c7c-7c7c-7c7c-7c7c7c7c7c7c");
        UUID skillVersionId = UUID.fromString("7b7b7b7b-7b7b-7b7b-7b7b-7b7b7b7b7b7b");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("consistency-audit-page")
                .name("Согласованность")
                .artifactType("CONSISTENCY_AUDIT_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        Contradiction Payment status is COMPLETED after authorization vs Payment status remains PENDING until capture; severity HIGH; recommendation REVIEW.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("consistency-markdown-writer")
                .name("Consistency markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build consistency audit page from contradiction signals.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Payment status statements contradict each other after authorization.",
                    "consistencyFindings": [
                      {
                        "id": "CON-001",
                        "subject": "Payment status",
                        "leftFragmentId": "REQ-001",
                        "leftStatement": "Payment status is COMPLETED after authorization",
                        "rightFragmentId": "REQ-002",
                        "rightStatement": "Payment status remains PENDING until capture",
                        "issueType": "STATUS_CONFLICT",
                        "consistencyStatus": "INCONSISTENT",
                        "severity": "HIGH",
                        "recommendation": "REVIEW",
                        "rationale": "The same payment lifecycle stage has two incompatible statuses.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "Contradiction Payment status is COMPLETED after authorization vs Payment status remains PENDING until capture; severity HIGH; recommendation REVIEW.",
                        "confidence": 0.86,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "consistencyFindings[0].leftStatement", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "consistencyFindings[0].rightStatement", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "consistencyFindings[0].issueType", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "consistencyFindings[0].consistencyStatus", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "consistencyFindings[0].severity", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "consistencyFindings[0].recommendation", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "consistencyFindings[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "consistencyFindings[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.83 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("consistency-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("consistency-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("consistency-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("consistency-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("consistency-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 250, 160)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("CONSISTENCY_AUDIT_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Согласованность: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| CON-001 | Payment status | Payment status is COMPLETED after authorization | Payment status remains PENDING until capture | STATUS_CONFLICT | INCONSISTENT | HIGH | REVIEW");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Source snippet: Contradiction Payment status is COMPLETED after authorization vs Payment status remains PENDING until capture; severity HIGH; recommendation REVIEW.");
                    assertThat(response.citations()).hasSize(9);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneOpenQuestionsTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("8f8f8f8f-8f8f-8f8f-8f8f-8f8f8f8f8f8f");
        UUID pageId = UUID.fromString("8e8e8e8e-8e8e-8e8e-8e8e-8e8e8e8e8e8e");
        UUID contractId = UUID.fromString("8d8d8d8d-8d8d-8d8d-8d8d-8d8d8d8d8d8d");
        UUID skillId = UUID.fromString("8c8c8c8c-8c8c-8c8c-8c8c-8c8c8c8c8c8c");
        UUID skillVersionId = UUID.fromString("8b8b8b8b-8b8b-8b8b-8b8b-8b8b8b8b8b8b");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("open-questions-page")
                .name("Открытые вопросы")
                .artifactType("OPEN_QUESTIONS_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Cancellation Flow")
                .content("""
                        # Cancellation Flow
                        Open question: Who approves refunds after cancellation?; missingDecision Refund approver is not specified; impact Blocks cancellation flow test design; priority HIGH.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("open-questions-markdown-writer")
                .name("Open questions markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build open questions page from unresolved source signals.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Cancellation Flow",
                    "summary": "The source contains unresolved ownership and decision gaps for refunds.",
                    "openQuestions": [
                      {
                        "id": "OQ-001",
                        "question": "Who approves refunds after cancellation?",
                        "missingDecision": "Refund approver is not specified",
                        "impact": "Blocks cancellation flow test design",
                        "ownerRole": "Product owner",
                        "priority": "HIGH",
                        "status": "OPEN",
                        "rationale": "The source marks the refund approval owner as unresolved.",
                        "sourcePath": "Cancellation Flow",
                        "sourceSnippet": "Open question: Who approves refunds after cancellation?; missingDecision Refund approver is not specified; impact Blocks cancellation flow test design; priority HIGH.",
                        "confidence": 0.87,
                        "sourceCitationIds": []
                      }
                    ],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "openQuestions[0].question", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "openQuestions[0].missingDecision", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "openQuestions[0].impact", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "openQuestions[0].priority", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "openQuestions[0].status", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "openQuestions[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "openQuestions[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.84 }
                  ]
                }
                """.formatted(
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("open-questions-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("open-questions-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("open-questions-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("open-questions-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("open-questions-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 240, 150)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("OPEN_QUESTIONS_PAGE");
                    assertThat(response.artifact().title()).contains("Cancellation Flow");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Cancellation Flow");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Открытые вопросы: Cancellation Flow");
                    assertThat(response.artifact().renderedMarkdown()).contains("| OQ-001 | Who approves refunds after cancellation? | Refund approver is not specified | Blocks cancellation flow test design | HIGH | OPEN | Product owner | Cancellation Flow |");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Source snippet: Open question: Who approves refunds after cancellation?; missingDecision Refund approver is not specified; impact Blocks cancellation flow test design; priority HIGH.");
                    assertThat(response.citations()).hasSize(8);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneTestabilityTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("9f9f9f9f-9f9f-9f9f-9f9f-9f9f9f9f9f9f");
        UUID pageId = UUID.fromString("9e9e9e9e-9e9e-9e9e-9e9e-9e9e9e9e9e9e");
        UUID contractId = UUID.fromString("9d9d9d9d-9d9d-9d9d-9d9d-9d9d9d9d9d9d");
        UUID skillId = UUID.fromString("9c9c9c9c-9c9c-9c9c-9c9c-9c9c9c9c9c9c");
        UUID skillVersionId = UUID.fromString("9b9b9b9b-9b9b-9b9b-9b9b-9b9b9b9b9b9b");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("testability-page")
                .name("Тестируемость")
                .artifactType("TESTABILITY_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Login Requirements")
                .content("""
                        # Login Requirements
                        Testability Login requirement: User can login with valid credentials; observableBehavior Login success is visible; inputs valid username and password; expectedResult dashboard opens; acceptanceCriteria user session is created; score 0.88.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("testability-markdown-writer")
                .name("Testability markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build testability page from source requirements.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String sourceSnippet = "Testability Login requirement: User can login with valid credentials; observableBehavior Login success is visible; inputs valid username and password; expectedResult dashboard opens; acceptanceCriteria user session is created; score 0.88.";
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Login Requirements",
                    "summary": "The login requirement is ready for test design.",
                    "testabilityItems": [
                      {
                        "id": "TST-001",
                        "subject": "Login requirement",
                        "statement": "User can login with valid credentials",
                        "observableBehavior": "Login success is visible",
                        "inputs": ["valid username and password"],
                        "expectedResults": ["dashboard opens"],
                        "acceptanceCriteria": ["user session is created"],
                        "testabilityScore": 0.88,
                        "testabilityStatus": "TESTABLE",
                        "gaps": [],
                        "recommendation": "READY_FOR_TEST_DESIGN",
                        "rationale": "The source includes behavior, input data, expected result and acceptance criterion.",
                        "sourcePath": "Login Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "testabilityItems[0].statement", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "testabilityItems[0].observableBehavior", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "testabilityItems[0].testabilityScore", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "testabilityItems[0].testabilityStatus", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "testabilityItems[0].recommendation", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "testabilityItems[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "testabilityItems[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.84 }
                  ]
                }
                """.formatted(
                sourceSnippet,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("testability-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("testability-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("testability-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("testability-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("testability-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 260, 170)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("TESTABILITY_PAGE");
                    assertThat(response.artifact().title()).contains("Login Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Login Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Тестируемость: Login Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| TST-001 | Login requirement | User can login with valid credentials | Login success is visible | 0.88 | TESTABLE | READY_FOR_TEST_DESIGN | Login Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Expected results: dashboard opens");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Acceptance criteria: user session is created");
                    assertThat(response.citations()).hasSize(8);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneGenerationContextTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("afafafaf-afaf-afaf-afaf-afafafafafaf");
        UUID pageId = UUID.fromString("aeaeaeae-aeae-aeae-aeae-aeaeaeaeaeae");
        UUID contractId = UUID.fromString("adadadad-adad-adad-adad-adadadadadad");
        UUID skillId = UUID.fromString("acacacac-acac-acac-acac-acacacacacac");
        UUID skillVersionId = UUID.fromString("abababab-abab-abab-abab-abababababab");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("generation-context-page")
                .name("Контекст генерации")
                .artifactType("GENERATION_CONTEXT_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        Generation context Payment approval: If amount is greater than 5000, payment requires manager approval; contextType BUSINESS_RULE; coverageGoals boundary and approval flow; constraints amount threshold is 5000; traceability REQ-PAY-001.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("generation-context-markdown-writer")
                .name("Generation context markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build generation context page from source fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String sourceSnippet = "Generation context Payment approval: If amount is greater than 5000, payment requires manager approval; contextType BUSINESS_RULE; coverageGoals boundary and approval flow; constraints amount threshold is 5000; traceability REQ-PAY-001.";
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Compact context for generating payment approval draft tests.",
                    "generationContextItems": [
                      {
                        "id": "CTX-001",
                        "title": "Payment approval",
                        "contextText": "If amount is greater than 5000, payment requires manager approval",
                        "contextType": "BUSINESS_RULE",
                        "coverageGoals": ["boundary and approval flow"],
                        "constraints": ["amount threshold is 5000"],
                        "traceabilityRefs": ["REQ-PAY-001"],
                        "promptNotes": [],
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      }
                    ],
                    "coverageGoals": ["boundary and approval flow"],
                    "constraints": ["amount threshold is 5000"],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "generationContextItems[0].title", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "generationContextItems[0].contextText", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "generationContextItems[0].contextType", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "generationContextItems[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "generationContextItems[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.86 }
                  ]
                }
                """.formatted(
                sourceSnippet,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("generation-context-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("generation-context-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("generation-context-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("generation-context-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("generation-context-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 250, 170)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("GENERATION_CONTEXT_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Контекст генерации: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| CTX-001 | Payment approval | BUSINESS_RULE | If amount is greater than 5000, payment requires manager approval | boundary and approval flow | amount threshold is 5000 | REQ-PAY-001 | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Coverage goals: boundary and approval flow");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Constraints: amount threshold is 5000");
                    assertThat(response.citations()).hasSize(6);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneTitlesTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("bfbfbfbf-bfbf-bfbf-bfbf-bfbfbfbfbfbf");
        UUID pageId = UUID.fromString("bebebebe-bebe-bebe-bebe-bebebebebebe");
        UUID contractId = UUID.fromString("bdbdbdbd-bdbd-bdbd-bdbd-bdbdbdbdbdbd");
        UUID skillId = UUID.fromString("bcbcbcbc-bcbc-bcbc-bcbc-bcbcbcbcbcbc");
        UUID skillVersionId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("titles-page")
                .name("Названия")
                .artifactType("TITLES_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        Title Payment rollback page: originalTitle CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP); normalizedTitle Roll Back feedback module; titleType PAGE; namingBasis technical prefix removed and domain action preserved; aliases CFI-30.13.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("titles-markdown-writer")
                .name("Titles markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build titles page from source titles.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String sourceSnippet = "Title Payment rollback page: originalTitle CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP); normalizedTitle Roll Back feedback module; titleType PAGE; namingBasis technical prefix removed and domain action preserved; aliases CFI-30.13.";
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Stable titles for child pages and draft test cases.",
                    "titleItems": [
                      {
                        "id": "TTL-001",
                        "originalTitle": "CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)",
                        "normalizedTitle": "Roll Back feedback module",
                        "titleType": "PAGE",
                        "targetUse": "CHILD_PAGE",
                        "namingBasis": ["technical prefix removed", "domain action preserved"],
                        "aliases": ["CFI-30.13"],
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      }
                    ],
                    "namingRules": ["Keep domain action and remove noisy technical prefixes."],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "titleItems[0].originalTitle", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "titleItems[0].normalizedTitle", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "titleItems[0].titleType", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "titleItems[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "titleItems[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.86 }
                  ]
                }
                """.formatted(
                sourceSnippet,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("titles-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("titles-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("titles-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("titles-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("titles-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 240, 160)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("TITLES_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Названия: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| TTL-001 | CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP) | Roll Back feedback module | PAGE | CHILD_PAGE | technical prefix removed; domain action preserved | CFI-30.13 | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Original title: CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Naming basis: technical prefix removed; domain action preserved");
                    assertThat(response.citations()).hasSize(6);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneLanguageDomainTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("cacacaca-caca-caca-caca-cacacacacaca");
        UUID pageId = UUID.fromString("cbcbcbcb-cbcb-cbcb-cbcb-cbcbcbcbcbcb");
        UUID contractId = UUID.fromString("cdcdcdcd-cdcd-cdcd-cdcd-cdcdcdcdcdcd");
        UUID skillId = UUID.fromString("cececece-cece-cece-cece-cececececece");
        UUID skillVersionId = UUID.fromString("cfcfcfcf-cfcf-cfcf-cfcf-cfcfcfcfcfcf");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("language-domain-page")
                .name("Язык и домен")
                .artifactType("LANGUAGE_DOMAIN_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        primaryLanguage: ru; domainName: Payments; term: ОФЖН; canonicalTerm: Financial Life Journey; alias: FLJ; termType: ACRONYM.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("language-domain-markdown-writer")
                .name("Language/domain markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build language/domain page from source vocabulary.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String sourceSnippet = "primaryLanguage: ru; domainName: Payments; term: ОФЖН; canonicalTerm: Financial Life Journey; alias: FLJ; termType: ACRONYM.";
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Language and domain metadata for payment requirements.",
                    "languageProfile": {
                      "primaryLanguage": "ru",
                      "secondaryLanguages": ["en"],
                      "locale": "ru-RU",
                      "sourceLanguagePreserved": true,
                      "tone": "business analysis",
                      "sourcePath": "Payment Requirements",
                      "sourceSnippet": "%s",
                      "confidence": 0.9,
                      "sourceCitationIds": []
                    },
                    "domainProfile": {
                      "domainName": "Payments",
                      "subdomains": ["Financial Life Journey"],
                      "productTerms": ["ОФЖН"],
                      "audience": "payment analysts",
                      "sourcePath": "Payment Requirements",
                      "sourceSnippet": "%s",
                      "confidence": 0.88,
                      "sourceCitationIds": []
                    },
                    "domainTerms": [
                      {
                        "id": "LDT-001",
                        "term": "ОФЖН",
                        "canonicalTerm": "Financial Life Journey",
                        "termType": "ACRONYM",
                        "definition": "Payment product journey abbreviation from the source.",
                        "aliases": ["FLJ"],
                        "language": "ru",
                        "domainArea": "Payments",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      }
                    ],
                    "aliases": [
                      {
                        "id": "LDA-001",
                        "alias": "FLJ",
                        "canonicalTerm": "Financial Life Journey",
                        "aliasType": "ACRONYM",
                        "language": "en",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.86,
                        "sourceCitationIds": []
                      }
                    ],
                    "languageNotes": ["Preserve source Russian wording and explicit English aliases."],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "languageProfile.primaryLanguage", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "languageProfile.sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "domainProfile.domainName", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "domainProfile.sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "domainTerms[0].term", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "domainTerms[0].canonicalTerm", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "domainTerms[0].termType", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "domainTerms[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.83 },
                    { "fieldPath": "domainTerms[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.82 },
                    { "fieldPath": "aliases[0].alias", "sourceFragmentId": "%s", "confidence": 0.81 },
                    { "fieldPath": "aliases[0].canonicalTerm", "sourceFragmentId": "%s", "confidence": 0.80 },
                    { "fieldPath": "aliases[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.79 },
                    { "fieldPath": "aliases[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.78 }
                  ]
                }
                """.formatted(
                sourceSnippet,
                sourceSnippet,
                sourceSnippet,
                sourceSnippet,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("language-domain-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("language-domain-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("language-domain-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("language-domain-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("language-domain-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 260, 180)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("LANGUAGE_DOMAIN_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Язык и домен: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Основной язык: ru");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Домен: Payments");
                    assertThat(response.artifact().renderedMarkdown()).contains("| LDT-001 | ОФЖН | Financial Life Journey | ACRONYM | ru | Payments | FLJ | Payment product journey abbreviation from the source. | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("| LDA-001 | FLJ | Financial Life Journey | ACRONYM | en | Payment Requirements |");
                    assertThat(response.citations()).hasSize(14);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneVersionDiffTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("dadadada-dada-dada-dada-dadadadadada");
        UUID pageId = UUID.fromString("dbdbdbdb-dbdb-dbdb-dbdb-dbdbdbdbdbdb");
        UUID contractId = UUID.fromString("dcdcdcdc-dcdc-dcdc-dcdc-dcdcdcdcdcdc");
        UUID skillId = UUID.fromString("dededede-dede-dede-dede-dededededede");
        UUID skillVersionId = UUID.fromString("dfdfdfdf-dfdf-dfdf-dfdf-dfdfdfdfdfdf");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("version-diff-page")
                .name("Diff версий")
                .artifactType("VERSION_DIFF_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        Version diff Payment Requirements: baseVersion: v1; targetVersion: v2; added fragment: Payment audit trail; removed fragment: Legacy retry rule; modified fragment: Rollback wording; riskLevel: HIGH.
                        """)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("version-diff-markdown-writer")
                .name("Version diff markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build version diff page from source comparison.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String sourceSnippet = "Version diff Payment Requirements: baseVersion: v1; targetVersion: v2; added fragment: Payment audit trail; removed fragment: Legacy retry rule; modified fragment: Rollback wording; riskLevel: HIGH.";
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Diff between decomposition versions v1 and v2.",
                    "comparedVersions": {
                      "baseVersion": "v1",
                      "targetVersion": "v2",
                      "comparisonScope": "Payment decomposition",
                      "sourcePath": "Payment Requirements",
                      "sourceSnippet": "%s",
                      "sourceCitationIds": []
                    },
                    "diffItems": [
                      {
                        "id": "VDF-001",
                        "fragmentTitle": "Payment audit trail",
                        "changeType": "ADDED",
                        "previousValue": "",
                        "currentValue": "Audit trail fragment added for payment events.",
                        "impact": "Requires new traceability and test coverage.",
                        "riskLevel": "HIGH",
                        "recommendation": "Add regression tests for audit trail visibility.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      },
                      {
                        "id": "VDF-002",
                        "fragmentTitle": "Legacy retry rule",
                        "changeType": "REMOVED",
                        "previousValue": "Legacy retry rule existed in v1.",
                        "currentValue": "",
                        "impact": "Retry behavior should be checked for regressions.",
                        "riskLevel": "HIGH",
                        "recommendation": "Confirm replacement retry behavior before publishing.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.88,
                        "sourceCitationIds": []
                      },
                      {
                        "id": "VDF-003",
                        "fragmentTitle": "Rollback wording",
                        "changeType": "MODIFIED",
                        "previousValue": "Rollback wording from v1.",
                        "currentValue": "Rollback wording from v2.",
                        "impact": "Test wording and expected rollback states changed.",
                        "riskLevel": "MEDIUM",
                        "recommendation": "Update rollback checklist wording.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.87,
                        "sourceCitationIds": []
                      }
                    ],
                    "riskSummary": ["New audit trail and removed retry rule are high-risk changes."],
                    "recommendations": ["Review high-risk changes before publishing."],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "comparedVersions.baseVersion", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "comparedVersions.targetVersion", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "diffItems[0].fragmentTitle", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "diffItems[0].changeType", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "diffItems[0].currentValue", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "diffItems[0].riskLevel", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "diffItems[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "diffItems[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "diffItems[1].fragmentTitle", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "diffItems[1].changeType", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "diffItems[1].previousValue", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "diffItems[1].riskLevel", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "diffItems[1].sourcePath", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "diffItems[1].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "diffItems[2].fragmentTitle", "sourceFragmentId": "%s", "confidence": 0.83 },
                    { "fieldPath": "diffItems[2].changeType", "sourceFragmentId": "%s", "confidence": 0.83 },
                    { "fieldPath": "diffItems[2].previousValue", "sourceFragmentId": "%s", "confidence": 0.82 },
                    { "fieldPath": "diffItems[2].currentValue", "sourceFragmentId": "%s", "confidence": 0.82 },
                    { "fieldPath": "diffItems[2].riskLevel", "sourceFragmentId": "%s", "confidence": 0.81 },
                    { "fieldPath": "diffItems[2].sourcePath", "sourceFragmentId": "%s", "confidence": 0.81 },
                    { "fieldPath": "diffItems[2].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.80 }
                  ]
                }
                """.formatted(
                sourceSnippet,
                sourceSnippet,
                sourceSnippet,
                sourceSnippet,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("version-diff-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("version-diff-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("version-diff-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("version-diff-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("version-diff-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 280, 190)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("VERSION_DIFF_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Diff версий: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Базовая версия: v1");
                    assertThat(response.artifact().renderedMarkdown()).contains("- Целевая версия: v2");
                    assertThat(response.artifact().renderedMarkdown()).contains("| VDF-001 | Payment audit trail | ADDED | не указано | Audit trail fragment added for payment events. | Requires new traceability and test coverage. | HIGH | Add regression tests for audit trail visibility. | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("| VDF-002 | Legacy retry rule | REMOVED | Legacy retry rule existed in v1. | не указано | Retry behavior should be checked for regressions. | HIGH | Confirm replacement retry behavior before publishing. | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("| VDF-003 | Rollback wording | MODIFIED | Rollback wording from v1. | Rollback wording from v2. | Test wording and expected rollback states changed. | MEDIUM | Update rollback checklist wording. | Payment Requirements |");
                    assertThat(response.citations()).hasSize(22);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneRegressionImpactTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        UUID pageId = UUID.fromString("bbbbbbbb-cccc-dddd-eeee-ffffffffffff");
        UUID contractId = UUID.fromString("cccccccc-dddd-eeee-ffff-000000000000");
        UUID skillId = UUID.fromString("dddddddd-eeee-ffff-0000-111111111111");
        UUID skillVersionId = UUID.fromString("eeeeeeee-ffff-0000-1111-222222222222");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("regression-impact-page")
                .name("Регрессионное влияние")
                .artifactType("REGRESSION_IMPACT_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceLine1 = "Regression impact: impacted test: Payment audit regression; impacted fragment: Payment audit trail; impactType: NEEDS_ADDITION; severity: HIGH; reason: New audit trail requires regression coverage; recommendation: Add audit trail regression scenario.";
        String sourceLine2 = "Regression impact: impacted test: Retry behavior regression; impacted fragment: Legacy retry rule; impactType: NEEDS_UPDATE; severity: HIGH; reason: Removed retry rule changes expected behavior; recommendation: Update retry regression assertions.";
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        %s
                        %s
                        """.formatted(sourceLine1, sourceLine2))
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("regression-impact-markdown-writer")
                .name("Regression impact markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build regression impact page from source changes.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Regression impact for Payment Requirements changes.",
                    "impactedTests": [
                      {
                        "id": "RGI-001",
                        "testName": "Payment audit regression",
                        "impactedFragment": "Payment audit trail",
                        "impactType": "NEEDS_ADDITION",
                        "impactReason": "New audit trail requires regression coverage.",
                        "severity": "HIGH",
                        "recommendation": "Add audit trail regression scenario.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      },
                      {
                        "id": "RGI-002",
                        "testName": "Retry behavior regression",
                        "impactedFragment": "Legacy retry rule",
                        "impactType": "NEEDS_UPDATE",
                        "impactReason": "Removed retry rule changes expected behavior.",
                        "severity": "HIGH",
                        "recommendation": "Update retry regression assertions.",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.88,
                        "sourceCitationIds": []
                      }
                    ],
                    "recommendations": ["Review high severity impacts before publishing."],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "impactedTests[0].testName", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "impactedTests[0].impactedFragment", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "impactedTests[0].impactType", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "impactedTests[0].impactReason", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "impactedTests[0].severity", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "impactedTests[0].recommendation", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "impactedTests[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "impactedTests[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "impactedTests[1].testName", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "impactedTests[1].impactedFragment", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "impactedTests[1].impactType", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "impactedTests[1].impactReason", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "impactedTests[1].severity", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "impactedTests[1].recommendation", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "impactedTests[1].sourcePath", "sourceFragmentId": "%s", "confidence": 0.83 },
                    { "fieldPath": "impactedTests[1].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.83 }
                  ]
                }
                """.formatted(
                sourceLine1,
                sourceLine2,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("regression-impact-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("regression-impact-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("regression-impact-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("regression-impact-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("regression-impact-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 260, 180)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("REGRESSION_IMPACT_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Регрессионное влияние: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| RGI-001 | Payment audit regression | Payment audit trail | NEEDS_ADDITION | New audit trail requires regression coverage. | HIGH | Add audit trail regression scenario. | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("| RGI-002 | Retry behavior regression | Legacy retry rule | NEEDS_UPDATE | Removed retry rule changes expected behavior. | HIGH | Update retry regression assertions. | Payment Requirements |");
                    assertThat(response.citations()).hasSize(17);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewBuildsStandaloneReviewAssistantTemplateWithoutDecomposition() {
        UUID templateId = UUID.fromString("abababab-bcbc-cdcd-dede-efefefefefef");
        UUID pageId = UUID.fromString("bcbcbcbc-cdcd-dede-efef-fafafafafafa");
        UUID contractId = UUID.fromString("cdcdcdcd-dede-efef-fafa-abababababab");
        UUID skillId = UUID.fromString("dededede-efef-fafa-abab-bcbcbcbcbcbc");
        UUID skillVersionId = UUID.fromString("efefefef-fafa-abab-bcbc-cdcdcdcdcdcd");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("review-assistant-page")
                .name("Помощник ревью")
                .artifactType("REVIEW_ASSISTANT_PAGE")
                .inputPolicyJson(Json.of("""
                        {
                          "skipDecomposition": true,
                          "useDecomposition": false,
                          "artifactGeneration": {
                            "maxSourceChars": 24000,
                            "maxFragments": 1,
                            "maxOutputTokens": 4096
                          }
                        }
                        """))
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceLine1 = "Review assistant: fragment: Payment audit trail; fragmentType: REQUIREMENT; currentText: Audit trail must be visible for payment events; suggestedAction: ADD_CITATION; severity: HIGH; rationale: Missing source citation for audit trail requirement; missingCitation: Payment audit source.";
        String sourceLine2 = "Review assistant: fragment: Legacy retry rule; fragmentType: BUSINESS_RULE; currentText: Retry three times for legacy processor; suggestedAction: REWORD; severity: MEDIUM; rationale: Safer wording must avoid legacy processor promise; saferWording: Retry policy depends on processor configuration.";
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Payment Requirements")
                .content("""
                        # Payment Requirements
                        %s
                        %s
                        """.formatted(sourceLine1, sourceLine2))
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("review-assistant-markdown-writer")
                .name("Review assistant markdown writer")
                .skillType(ArtifactSkill.TYPE_FORMATTING)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Build review assistant page from source fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        String sourceFragmentId = "page-" + pageId;
        String llmResponse = """
                {
                  "payload": {
                    "documentTitle": "Payment Requirements",
                    "summary": "Review suggestions for Payment Requirements fragments.",
                    "reviewSuggestions": [
                      {
                        "id": "RVA-001",
                        "fragmentTitle": "Payment audit trail",
                        "fragmentType": "REQUIREMENT",
                        "currentText": "Audit trail must be visible for payment events.",
                        "suggestedAction": "ADD_CITATION",
                        "rationale": "Missing source citation for audit trail requirement.",
                        "saferWording": "",
                        "mergeCandidates": [],
                        "splitHints": [],
                        "missingCitations": ["Payment audit source"],
                        "severity": "HIGH",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.9,
                        "sourceCitationIds": []
                      },
                      {
                        "id": "RVA-002",
                        "fragmentTitle": "Legacy retry rule",
                        "fragmentType": "BUSINESS_RULE",
                        "currentText": "Retry three times for legacy processor.",
                        "suggestedAction": "REWORD",
                        "rationale": "Safer wording must avoid legacy processor promise.",
                        "saferWording": "Retry policy depends on processor configuration.",
                        "mergeCandidates": [],
                        "splitHints": [],
                        "missingCitations": [],
                        "severity": "MEDIUM",
                        "sourcePath": "Payment Requirements",
                        "sourceSnippet": "%s",
                        "confidence": 0.88,
                        "sourceCitationIds": []
                      }
                    ],
                    "recommendations": ["Review high severity suggestions before publishing."],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "citations": [
                    { "fieldPath": "documentTitle", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "reviewSuggestions[0].fragmentTitle", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "reviewSuggestions[0].suggestedAction", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "reviewSuggestions[0].rationale", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "reviewSuggestions[0].missingCitations", "sourceFragmentId": "%s", "confidence": 0.89 },
                    { "fieldPath": "reviewSuggestions[0].severity", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "reviewSuggestions[0].sourcePath", "sourceFragmentId": "%s", "confidence": 0.88 },
                    { "fieldPath": "reviewSuggestions[0].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.87 },
                    { "fieldPath": "reviewSuggestions[1].fragmentTitle", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "reviewSuggestions[1].suggestedAction", "sourceFragmentId": "%s", "confidence": 0.86 },
                    { "fieldPath": "reviewSuggestions[1].rationale", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "reviewSuggestions[1].saferWording", "sourceFragmentId": "%s", "confidence": 0.85 },
                    { "fieldPath": "reviewSuggestions[1].severity", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "reviewSuggestions[1].sourcePath", "sourceFragmentId": "%s", "confidence": 0.84 },
                    { "fieldPath": "reviewSuggestions[1].sourceSnippet", "sourceFragmentId": "%s", "confidence": 0.83 }
                  ]
                }
                """.formatted(
                sourceLine1,
                sourceLine2,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId,
                sourceFragmentId);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(
                validator("review-assistant-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("review-assistant-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("review-assistant-source-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("review-assistant-citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("review-assistant-format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false)
        ));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(llmResponse, 260, 180)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> {
                    assertThat(response.artifact().artifactType()).isEqualTo("REVIEW_ASSISTANT_PAGE");
                    assertThat(response.artifact().title()).contains("Payment Requirements");
                    assertThat(response.artifact().payload()).containsEntry("documentTitle", "Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("# Помощник ревью: Payment Requirements");
                    assertThat(response.artifact().renderedMarkdown()).contains("| RVA-001 | Payment audit trail | REQUIREMENT | ADD_CITATION | Missing source citation for audit trail requirement. | не указано | citation: Payment audit source | HIGH | Payment Requirements |");
                    assertThat(response.artifact().renderedMarkdown()).contains("| RVA-002 | Legacy retry rule | BUSINESS_RULE | REWORD | Safer wording must avoid legacy processor promise. | Retry policy depends on processor configuration. | не указано | MEDIUM | Payment Requirements |");
                    assertThat(response.citations()).hasSize(15);
                    assertThat(response.run().status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(response.validationResults()).allMatch(result -> ArtifactValidationResult.STATUS_PASS.equals(result.status()));
                })
                .verifyComplete();
    }

    @Test
    void previewReusesFragmentsWhenSourceContentHashMatches() {
        UUID templateId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID pageId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID contractId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID decompositionRunId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID profileId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        UUID profileVersionId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        String sourceContentHash = "hash-123";
        UUID fragmentId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID skillId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID skillVersionId = UUID.fromString("88888888-8888-8888-8888-888888888888");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("Тестовый шаблон")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Тестовая страница")
                .content("id INT, name TEXT")
                .spaceId(UUID.randomUUID())
                .sourceContentHash(sourceContentHash)
                .build();
        KnowledgePage reusablePage = KnowledgePage.builder()
                .id(pageId)
                .decompositionRunId(decompositionRunId)
                .build();
        KnowledgeDecompositionRun decompositionRun = KnowledgeDecompositionRun.builder()
                .id(decompositionRunId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(pageId)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .profileId(profileId)
                .profileVersionId(profileVersionId)
                .configJson(Json.of("{}"))
                .build();
        KnowledgeAnalysisFragment fragment = KnowledgeAnalysisFragment.builder()
                .id(fragmentId)
                .sourcePageId(pageId)
                .sourceFileId(pageId)
                .fragmentId("fragment-1")
                .fragmentType("TABLE_FRAGMENT")
                .title("Фрагмент")
                .content("id INT, name TEXT")
                .sourcePath("content")
                .sourceSnippet("id INT, name TEXT")
                .confidence(0.9)
                .sourceOrder(0)
                .reviewStatus(KnowledgeAnalysisFragment.REVIEW_ACCEPTED)
                .artifactPayloadJson(Json.of("{}"))
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("table-description-writer")
                .name("Table description writer")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Generate the artifact strictly from source fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.empty());
        when(knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(pageId, sourceContentHash))
                .thenReturn(Mono.just(reusablePage));
        when(decompositionRunRepository.findById(decompositionRunId)).thenReturn(Mono.just(decompositionRun));
        when(fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(decompositionRunId))
                .thenReturn(Flux.just(fragment));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(2048)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(reusedFragmentLlmResponse(fragmentId.toString()), 100, 80)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder()
                        .id(UUID.fromString("66666666-6666-6666-6666-666666666666"))
                        .build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of()
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> assertThat(response.run().templateId()).isEqualTo(templateId))
                .verifyComplete();

        verify(eventRepository, atLeast(1)).save(eventCaptor.capture());
        Map<String, Object> reusedPayload = eventCaptor.getAllValues().stream()
                .filter(event -> "DECOMPOSITION_REUSED".equals(event.getStage()))
                .findFirst()
                .map(event -> jsonMapper.toMap(event.getPayloadJson()))
                .orElseThrow(() -> new AssertionError("DECOMPOSITION_REUSED event should be emitted"));

        assertThat(reusedPayload)
                .containsEntry("sourceContentHashMatched", true)
                .containsEntry("reusedDecomposition", true)
                .containsEntry("sourceContentHash", sourceContentHash)
                .containsEntry("sourcePageId", pageId.toString())
                .containsEntry("profileId", profileId.toString())
                .containsEntry("profileVersionId", profileVersionId.toString())
                .containsEntry("forcedDecomposition", false);
        assertThat(reusedPayload.get("fragmentCount")).isEqualTo(1);
    }

    @Test
    void previewReusesFreshBatchDecompositionWhenForceRequested() {
        UUID templateId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID pageId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID contractId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID decompositionRunId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID fragmentId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID skillId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID skillVersionId = UUID.fromString("88888888-8888-8888-8888-888888888888");
        OffsetDateTime batchStartedAt = OffsetDateTime.parse("2026-06-08T05:00:00Z");

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("РўРµСЃС‚РѕРІС‹Р№ С€Р°Р±Р»РѕРЅ")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType(template.getArtifactType())
                .schemaVersion("1.0")
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("РўРµСЃС‚РѕРІР°СЏ СЃС‚СЂР°РЅРёС†Р°")
                .content("id INT, name TEXT")
                .spaceId(UUID.randomUUID())
                .build();
        KnowledgeDecompositionRun decompositionRun = KnowledgeDecompositionRun.builder()
                .id(decompositionRunId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(pageId)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .configJson(Json.of("{}"))
                .createdAt(batchStartedAt.plusMinutes(1))
                .completedAt(batchStartedAt.plusMinutes(2))
                .build();
        KnowledgeAnalysisFragment fragment = KnowledgeAnalysisFragment.builder()
                .id(fragmentId)
                .sourcePageId(pageId)
                .sourceFileId(pageId)
                .fragmentId("fragment-1")
                .fragmentType("TABLE_FRAGMENT")
                .title("Р¤СЂР°РіРјРµРЅС‚")
                .content("id INT, name TEXT")
                .sourcePath("content")
                .sourceSnippet("id INT, name TEXT")
                .confidence(0.9)
                .sourceOrder(0)
                .reviewStatus(KnowledgeAnalysisFragment.REVIEW_ACCEPTED)
                .artifactPayloadJson(Json.of("{}"))
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(skillId)
                .key("table-description-writer")
                .name("Table description writer")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .status(ArtifactContract.STATUS_STABLE)
                .inputContractJson(Json.of("{}"))
                .outputContractJson(Json.of("{}"))
                .build();
        ArtifactSkillVersion version = ArtifactSkillVersion.builder()
                .id(skillVersionId)
                .skillId(skillId)
                .version("1.0.0")
                .instruction("Generate the artifact strictly from source fragments.")
                .examplesJson(Json.of("[]"))
                .testsJson(Json.of("[]"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(sourcePage));
        when(contractRepository.findLatestActiveByArtifactType(template.getArtifactType())).thenReturn(Mono.just(contract));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(skillVersionRepository.findEnabledVersionByTemplateAndSkill(templateId, skillId)).thenReturn(Mono.just(version));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.empty());
        when(decompositionRunRepository.findLatestCompletedBySource(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE, pageId))
                .thenReturn(Mono.just(decompositionRun));
        when(decompositionRunRepository.findById(decompositionRunId)).thenReturn(Mono.just(decompositionRun));
        when(fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(decompositionRunId))
                .thenReturn(Flux.just(fragment));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("artifact-agent-generation-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(2048)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(reusedFragmentLlmResponse(fragmentId.toString()), 100, 80)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> {
            ArtifactRun run = invocation.getArgument(0);
            if (run.getId() == null) {
                run.setId(UUID.randomUUID());
            }
            return Mono.just(run);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            if (event.getId() == null) {
                event.setId(UUID.randomUUID());
            }
            return Mono.just(event);
        });
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> {
            Artifact artifact = invocation.getArgument(0);
            if (artifact.getId() == null) {
                artifact.setId(UUID.randomUUID());
            }
            return Mono.just(artifact);
        });
        when(revisionService.snapshot(any(Artifact.class), any(), any(), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder()
                        .id(UUID.fromString("66666666-6666-6666-6666-666666666666"))
                        .build()));
        when(citationRepository.saveAll(any(Publisher.class))).thenAnswer(invocation -> {
            Publisher<ArtifactCitation> publisher = invocation.getArgument(0);
            return Flux.from(publisher).map(citation -> {
                if (citation.getId() == null) {
                    citation.setId(UUID.randomUUID());
                }
                return citation;
            });
        });
        when(validationResultRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<ArtifactValidationResult> results = invocation.getArgument(0);
            return Flux.fromIterable(results).map(result -> {
                if (result.getId() == null) {
                    result.setId(UUID.randomUUID());
                }
                return result;
            });
        });
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(any())).thenReturn(Flux.empty());

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of(
                        "batchMode", "ARTIFACT_DECOMPOSITION",
                        "forceDecomposition", true,
                        "decompositionBatchId", "batch-1",
                        "decompositionBatchStartedAt", batchStartedAt.toString()
                )
        );

        StepVerifier.create(service.preview(templateId, request))
                .assertNext(response -> assertThat(response.run().templateId()).isEqualTo(templateId))
                .verifyComplete();

        verify(decompositionPreviewService, never()).previewPage(any(), any());
        verify(eventRepository, atLeast(1)).save(eventCaptor.capture());
        Map<String, Object> reusedPayload = eventCaptor.getAllValues().stream()
                .filter(event -> "DECOMPOSITION_REUSED".equals(event.getStage()))
                .findFirst()
                .map(event -> jsonMapper.toMap(event.getPayloadJson()))
                .orElseThrow(() -> new AssertionError("DECOMPOSITION_REUSED event should be emitted"));

        assertThat(reusedPayload)
                .containsEntry("sourceContentHashMatched", false)
                .containsEntry("reusedDecomposition", true)
                .containsEntry("sourcePageId", pageId.toString())
                .containsEntry("forcedDecomposition", false);
        assertThat(reusedPayload.get("fragmentCount")).isEqualTo(1);
    }

    @Test
    void loadSourceFragmentsReusesExplicitDecompositionRun() throws Exception {
        UUID pageId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID decompositionRunId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID fragmentId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID profileId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        UUID profileVersionId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(pageId)
                .title("Source")
                .content("id INT, name TEXT")
                .build();
        KnowledgeDecompositionRun decompositionRun = KnowledgeDecompositionRun.builder()
                .id(decompositionRunId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(pageId)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .profileId(profileId)
                .profileVersionId(profileVersionId)
                .build();
        KnowledgeAnalysisFragment fragment = KnowledgeAnalysisFragment.builder()
                .id(fragmentId)
                .sourcePageId(pageId)
                .fragmentId("fragment-1")
                .fragmentType("TABLE_FRAGMENT")
                .title("Fragment")
                .content("id INT, name TEXT")
                .sourcePath("content")
                .sourceSnippet("id INT, name TEXT")
                .confidence(0.9)
                .sourceOrder(0)
                .reviewStatus(KnowledgeAnalysisFragment.REVIEW_ACCEPTED)
                .artifactPayloadJson(Json.of("{}"))
                .build();
        ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                List.of(pageId),
                List.of(),
                "PAGE",
                Map.of(
                        "decompositionRunId", decompositionRunId.toString(),
                        "decompositionProfileId", profileId.toString(),
                        "decompositionProfileVersionId", profileVersionId.toString(),
                        "forceDecomposition", true
                )
        );

        when(decompositionRunRepository.findById(decompositionRunId)).thenReturn(Mono.just(decompositionRun));
        when(fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(decompositionRunId))
                .thenReturn(Flux.just(fragment));

        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "loadSourceFragments",
                KnowledgePage.class,
                ArtifactRunPreviewRequest.class);
        method.setAccessible(true);

        @SuppressWarnings("unchecked")
        Mono<Object> result = (Mono<Object>) method.invoke(service, sourcePage, request);

        StepVerifier.create(result)
                .assertNext(bundle -> {
                    @SuppressWarnings("unchecked")
                    List<UUID> reusedRunIds = (List<UUID>) invokeRecordAccessor(bundle, "decompositionRunIds");
                    assertThat(reusedRunIds)
                            .containsExactly(decompositionRunId);
                    assertThat(invokeRecordAccessor(bundle, "reusedDecomposition")).isEqualTo(true);
                    assertThat(invokeRecordAccessor(bundle, "forcedDecomposition")).isEqualTo(false);
                    assertThat(invokeRecordAccessor(bundle, "explicitDecomposition")).isEqualTo(true);
                    assertThat(invokeRecordAccessor(bundle, "sourceContentHashMatched")).isEqualTo(false);
                })
                .verifyComplete();

        verify(decompositionPreviewService, never()).previewPage(any(), any());
    }

    @Test
    void executeQueuedRunUsesRequestedActorContextForClaimedRun() {
        UUID runId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        ArtifactRun queuedRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_QUEUED)
                .requestedBy(USERNAME)
                .sourceRefsJson(Json.of("[{\"type\":\"PAGE\",\"id\":\"" + pageId + "\"}]"))
                .requestOptionsJson(Json.of("{}"))
                .build();
        ArtifactRun runningRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_RUNNING)
                .requestedBy(USERNAME)
                .sourceRefsJson(queuedRun.getSourceRefsJson())
                .requestOptionsJson(queuedRun.getRequestOptionsJson())
                .build();

        when(runRepository.findById(runId)).thenReturn(
                Mono.just(queuedRun),
                Mono.just(runningRun),
                Mono.just(runningRun)
        );
        when(runRepository.claimQueuedRun(runId)).thenReturn(Mono.just(1));
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(AgentTemplate.builder()
                .id(templateId)
                .key("table-description-page")
                .name("Описание таблицы")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .enabled(true)
                .build()));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(KnowledgePage.builder()
                .id(pageId)
                .title("Описание платежей")
                .content("Таблица payments хранит платежи клиентов.")
                .build()));
        when(validatorRepository.findActiveOrderByName()).thenReturn(Flux.empty());
        when(securityContextAccessor.runAs(eq(USERNAME), any(Mono.class)))
                .thenReturn(Mono.error(new IllegalStateException("run-as-actor-context-applied")));

        StepVerifier.create(service.executeQueuedRun(runId))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().equals("run-as-actor-context-applied"))
                .verify();

        verify(securityContextAccessor).runAs(eq(USERNAME), any(Mono.class));
    }

    @Test
    void executeQueuedRunStopsBeforeActorContextWhenCancelledAfterClaim() {
        UUID runId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        ArtifactRun queuedRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_QUEUED)
                .requestedBy(USERNAME)
                .sourceRefsJson(Json.of("[{\"type\":\"PAGE\",\"id\":\"" + pageId + "\"}]"))
                .requestOptionsJson(Json.of("{}"))
                .build();
        ArtifactRun runningRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_RUNNING)
                .requestedBy(USERNAME)
                .sourceRefsJson(queuedRun.getSourceRefsJson())
                .requestOptionsJson(queuedRun.getRequestOptionsJson())
                .build();
        ArtifactRun cancelledRun = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_CANCELLED)
                .requestedBy(USERNAME)
                .sourceRefsJson(queuedRun.getSourceRefsJson())
                .requestOptionsJson(queuedRun.getRequestOptionsJson())
                .build();

        when(runRepository.findById(runId)).thenReturn(
                Mono.just(queuedRun),
                Mono.just(runningRun),
                Mono.just(cancelledRun),
                Mono.just(cancelledRun)
        );
        when(runRepository.claimQueuedRun(runId)).thenReturn(Mono.just(1));
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.executeQueuedRun(runId))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("Artifact run was cancelled"))
                .verify();

        ArgumentCaptor<ArtifactRun> runCaptor = ArgumentCaptor.forClass(ArtifactRun.class);
        verify(runRepository).save(runCaptor.capture());
        assertThat(runCaptor.getValue().getStatus()).isEqualTo(ArtifactRun.STATUS_CANCELLED);

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        verify(eventRepository, atLeast(1)).save(eventCaptor.capture());
        assertThat(eventCaptor.getAllValues().stream().map(ArtifactRunEvent::getStage))
                .contains("QUEUE_DISPATCHED", "RUN_CANCELLED_OBSERVED");
        verify(securityContextAccessor, never()).runAs(any(), any(Mono.class));
        verify(artifactRepository, never()).save(any(Artifact.class));
    }

    @Test
    void citationCoverageDistinguishesMissingAndWeakSourceCitation() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tableName", "payments");
        payload.put("businessPurpose", "Payments table stores captured payment operations.");
        payload.put("columns", List.of(Map.of(
                "name", "payment_id",
                "description", "Unique payment identifier."
        )));

        List<ArtifactValidationResult> results = invokeCitationCoverage(payload, List.of(
                citation("tableName", 0.9),
                citation("columns[0].name", 0.9),
                citation("columns[0].description", 0.2)
        ));

        Map<String, ArtifactValidationResult> byPath = new LinkedHashMap<>();
        results.forEach(result -> byPath.put(result.getFieldPath(), result));

        assertThat(byPath).containsKeys("businessPurpose", "columns[0].description");
        assertThat(byPath.get("businessPurpose").getMessage()).contains("нет ссылки");
        assertThat(byPath.get("columns[0].description").getMessage()).contains("слабая");
        assertThat(jsonMapper.toMap(byPath.get("columns[0].description").getEvidenceJson()))
                .containsEntry("issueType", "WEAK");
    }

    @Test
    void formatValidatorReportsMalformedMarkdownTable() throws Exception {
        String markdown = """
                # Описание таблицы: payments

                ## Назначение

                Payments table stores captured payment operations.

                ## Колонки

                | Колонка | Тип | Описание |
                |---|---|
                | payment_id | UUID | Unique payment identifier. |

                ## Ключи и связи

                Ключи и связи в предпросмотре не обнаружены.

                ## Ограничения и правила

                Ограничения в предпросмотре не обнаружены.

                ## Примеры использования

                Примеры использования в предпросмотре не обнаружены.

                ## Риски

                Риски в предпросмотре не обнаружены.

                ## Открытые вопросы

                Открытых вопросов нет.

                ## Источники

                - Table: payments
                """;

        List<ArtifactValidationResult> results = invokeFormat(markdown);

        assertThat(results).hasSize(1);
        ArtifactValidationResult result = results.get(0);
        assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_WARN);
        assertThat(result.getMessage()).contains("таблиц");
        Map<String, Object> evidence = jsonMapper.toMap(result.getEvidenceJson());
        assertThat((List<?>) evidence.get("tableIssues")).isNotEmpty();
    }

    @Test
    void columnsCompletenessDetectsMissingColumnFromSourceSignals() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tableName", "payments");
        payload.put("businessPurpose", "Payments table stores captured payment operations.");
        payload.put("columns", List.of(Map.of(
                "name", "payment_id",
                "description", "Unique payment identifier."
        )));
        String source = """
                | Column | Type | Description |
                |---|---|---|
                | payment_id | UUID | Unique payment identifier. |
                | amount | DECIMAL | Payment amount in minor units. |
                """;

        List<ArtifactValidationResult> results = invokeColumns(payload, List.of(sourceFragment(source, Map.of())));

        assertThat(results).anySatisfy(result -> {
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_FAIL);
            assertThat(jsonMapper.toMap(result.getEvidenceJson())).containsEntry("missingColumn", "amount");
        });
    }

    @Test
    void openQuestionsValidatorGroupsQuestionsAndHonorsBlockingMode() throws Exception {
        Map<String, Object> payloadWithQuestion = new LinkedHashMap<>();
        payloadWithQuestion.put("tableName", "payments");
        payloadWithQuestion.put("columns", List.of(Map.of(
                "name", "amount",
                "type", "unknown",
                "description", "Payment amount."
        )));
        payloadWithQuestion.put("openQuestions", List.of(Map.of(
                "question", "Clarify amount type.",
                "sourcePath", "schema/payments.md",
                "fieldPath", "columns[0].type"
        )));

        List<ArtifactValidationResult> passResults = invokeOpenQuestions(
                payloadWithQuestion,
                validator("open-questions-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false));

        assertThat(passResults).hasSize(1);
        assertThat(passResults.get(0).getStatus()).isEqualTo(ArtifactValidationResult.STATUS_PASS);
        assertThat(jsonMapper.toMap(passResults.get(0).getEvidenceJson()).get("questionsBySourcePath"))
                .asString()
                .contains("schema/payments.md");

        Map<String, Object> payloadWithoutQuestion = new LinkedHashMap<>(payloadWithQuestion);
        payloadWithoutQuestion.put("openQuestions", List.of());

        List<ArtifactValidationResult> failResults = invokeOpenQuestions(
                payloadWithoutQuestion,
                validator("open-questions-validator", ArtifactValidationResult.SEVERITY_HIGH, true));

        assertThat(failResults).hasSize(1);
        assertThat(failResults.get(0).getStatus()).isEqualTo(ArtifactValidationResult.STATUS_FAIL);
        assertThat(failResults.get(0).getBlocking()).isTrue();
        assertThat(failResults.get(0).getFieldPath()).isEqualTo("columns[0].type");
    }

    @Test
    void globalValidationFailsUngroundedCitationAndPlaceholderWithoutEnabledValidators() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("documentTitle", "Payment analytics");
        payload.put("requirements", List.of(Map.of(
                "title", "Valid HAS_ROLLED_BACK event",
                "statement", "All required fields present, optional fields omitted."
        )));
        ArtifactCitation citation = ArtifactCitation.builder()
                .artifactFieldPath("requirements[0].statement")
                .sourcePath("chunk-7")
                .sourceFragmentKey("chunk-7")
                .sourceSnippet("All required fields present")
                .confidence(0.91)
                .build();
        String source = "POST /api/payments creates a payment and emits payment.created event.";

        List<ArtifactValidationResult> results = invokeValidate(
                payload,
                "# Требования\nAll required fields present",
                List.of(citation),
                List.of(sourceFragment(source, Map.of())),
                List.of());

        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("source-grounded-citation-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_FAIL);
            assertThat(result.getBlocking()).isTrue();
        });
        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("unsupported-placeholder-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_FAIL);
            assertThat(jsonMapper.toMap(result.getEvidenceJson()).get("issues").toString())
                    .contains("All required fields present");
        });
    }

    @Test
    void deterministicRepairRestoresTestDataRecordsForRequiredFields() throws Exception {
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(UUID.randomUUID())
                .title("Payment Test Data")
                .content("Payment boundary dataset is mentioned, but exact records require review.")
                .build();
        List<Object> fragments = List.of(sourceFragment(
                "Payment boundary dataset is mentioned, but exact records require review.",
                Map.of()));
        Object built = invokeParseBuiltArtifact("""
                {
                  "payload": {
                    "documentTitle": "Payment Test Data",
                    "testDataSets": [
                      {
                        "dataset": "Payment boundary dataset",
                        "sourcePath": "Payment Test Data",
                        "sourceSnippet": "Payment boundary dataset is mentioned, but exact records require review."
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  }
                }
                """, "TEST_DATA_PAGE", sourcePage, fragments);

        Object repair = invokeRepairArtifact("TEST_DATA_PAGE", sourcePage, fragments, built);
        Object repairedBuilt = invokeRecordAccessor(repair, "built");
        Map<String, Object> payload = mapValue(invokeRecordAccessor(repairedBuilt, "payload"));
        String markdown = stringValue(invokeRecordAccessor(repairedBuilt, "markdown"));

        assertThat((Boolean) invokeRecordAccessor(repair, "changed")).isTrue();
        assertThat(payload.get("openQuestions").toString()).contains("testDataSets[0].records");
        assertThat(payload.get("testDataSets").toString()).contains("requires_review");

        List<ArtifactValidationResult> results = invokeValidate(
                payload,
                markdown,
                List.of(),
                fragments,
                List.of(
                        validator("test-data-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                        validator("test-data-record-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true)
                ));

        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("test-data-required-fields-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_PASS);
        });
        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("test-data-record-contract-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_PASS);
        });
    }

    @Test
    void deterministicRepairRestoresVersionDiffComparedVersionsAndTraceability() throws Exception {
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(UUID.randomUUID())
                .title("Payment Version Diff")
                .content("Changed fragment: Payment rollback wording. Exact compared versions require review.")
                .build();
        List<Object> fragments = List.of(sourceFragment(
                "Changed fragment: Payment rollback wording. Exact compared versions require review.",
                Map.of()));
        Object built = invokeParseBuiltArtifact("""
                {
                  "payload": {
                    "documentTitle": "Payment Version Diff",
                    "diffItems": [
                      {
                        "fragmentTitle": "Payment rollback wording"
                      }
                    ],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  }
                }
                """, "VERSION_DIFF_PAGE", sourcePage, fragments);

        Object repair = invokeRepairArtifact("VERSION_DIFF_PAGE", sourcePage, fragments, built);
        Object repairedBuilt = invokeRecordAccessor(repair, "built");
        Map<String, Object> payload = mapValue(invokeRecordAccessor(repairedBuilt, "payload"));
        String markdown = stringValue(invokeRecordAccessor(repairedBuilt, "markdown"));

        assertThat((Boolean) invokeRecordAccessor(repair, "changed")).isTrue();
        assertThat(mapValue(payload.get("comparedVersions"))).containsKeys("baseVersion", "targetVersion");
        assertThat(payload.get("openQuestions").toString()).contains("comparedVersions.baseVersion");
        assertThat(payload.get("diffItems").toString()).contains("not_found: source path is not explicit");

        List<ArtifactValidationResult> results = invokeValidate(
                payload,
                markdown,
                List.of(),
                fragments,
                List.of(
                        validator("version-diff-required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                        validator("version-diff-contract-validator", ArtifactValidationResult.SEVERITY_HIGH, true)
                ));

        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("version-diff-required-fields-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_PASS);
        });
        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("version-diff-contract-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_PASS);
        });
    }

    @Test
    void conflictValidatorIgnoresExplicitRequiresReviewPlaceholders() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("documentTitle", "Payment integration");
        payload.put("integrationFlows", List.of(Map.of(
                "title", "Payment rollback",
                "sourceSystem", "requires_review",
                "targetSystem", "Billing"
        )));
        ArtifactCitation citation = ArtifactCitation.builder()
                .artifactFieldPath("integrationFlows[0].sourceSystem")
                .sourcePath("payment.md")
                .sourceSnippet("Payment rollback integration targets Billing.")
                .confidence(0.9)
                .build();

        List<ArtifactValidationResult> results = invokeValidate(
                payload,
                "# Payment integration\nPayment rollback integration targets Billing.",
                List.of(citation),
                List.of(sourceFragment("Payment rollback integration targets Billing.", Map.of())),
                List.of(validator("conflict-with-source-validator", ArtifactValidationResult.SEVERITY_CRITICAL, true)));

        assertThat(results).anySatisfy(result -> {
            assertThat(result.getValidatorKey()).isEqualTo("conflict-with-source-validator");
            assertThat(result.getStatus()).isEqualTo(ArtifactValidationResult.STATUS_PASS);
        });
    }

    @Test
    void validationResultsExposeDraftReviewAndPublishModes() throws Exception {
        ArtifactValidationResult draftResult = invokeValidationResult(
                "required-fields-validator",
                ArtifactValidationResult.STATUS_PASS,
                ArtifactValidationResult.SEVERITY_HIGH,
                true,
                "payload",
                Map.of());
        ArtifactValidationResult reviewResult = invokeValidationResult(
                "open-questions-validator",
                ArtifactValidationResult.STATUS_WARN,
                ArtifactValidationResult.SEVERITY_MEDIUM,
                false,
                "openQuestions",
                Map.of());
        ArtifactValidationResult publishResult = invokeValidationResult(
                "publish-policy-validator",
                ArtifactValidationResult.STATUS_FAIL,
                ArtifactValidationResult.SEVERITY_CRITICAL,
                true,
                "artifact.status",
                Map.of("phase", "PREVIEW"));

        assertThat(jsonMapper.toMap(draftResult.getMetadataJson()))
                .containsEntry("validationMode", "DRAFT_PREVIEW")
                .containsEntry("publishOnly", false)
                .containsEntry("draftQuality", true);
        assertThat(jsonMapper.toMap(reviewResult.getMetadataJson()))
                .containsEntry("validationMode", "REVIEW_GATE")
                .containsEntry("reviewGate", true)
                .containsEntry("publishOnly", false);
        assertThat(jsonMapper.toMap(publishResult.getMetadataJson()))
                .containsEntry("validationMode", "PUBLISH_GATE")
                .containsEntry("publishOnly", true)
                .containsEntry("draftQuality", false);
        assertThat(jsonMapper.toMap(publishResult.getEvidenceJson()))
                .containsEntry("validationMode", "PUBLISH_GATE")
                .containsEntry("publishOnly", true)
                .containsEntry("phase", "PREVIEW");
    }

    @Test
    void publishGateFailureDoesNotBlockPreviewQuality() throws Exception {
        ArtifactRun run = validationRun();
        ArtifactValidationResult publishResult = invokeValidationResult(
                "publish-policy-validator",
                ArtifactValidationResult.STATUS_FAIL,
                ArtifactValidationResult.SEVERITY_CRITICAL,
                true,
                "artifact.status",
                Map.of());

        StepVerifier.create(invokeCompleteRun(run, List.of(publishResult)))
                .assertNext(completed -> {
                    assertThat(completed.getStatus()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(completed.getQualityStatus()).isEqualTo(ArtifactRun.QUALITY_PASS);
                    assertThat(completed.getQualityScore()).isEqualTo(1.0d);
                })
                .verifyComplete();
    }

    private void assertMatchesFixture(ArtifactRunPreviewResponse response, Map<String, Object> fixture) {
        assertThat(response.artifact().artifactType()).isEqualTo(fixture.get("artifactType"));
        assertThat(response.artifact().payload()).isEqualTo(mapValue(fixture.get("expectedPayload")));
        listValue(fixture.get("expectedMarkdownContains")).forEach(fragment ->
                assertThat(response.artifact().renderedMarkdown()).contains(stringValue(fragment)));

        Map<String, Object> expectedRun = mapValue(fixture.get("expectedRun"));
        assertThat(response.run().status()).isEqualTo(expectedRun.get("status"));
        assertThat(response.run().qualityStatus()).isEqualTo(expectedRun.get("qualityStatus"));
        assertThat(response.run().qualityScore()).isEqualTo(expectedRun.get("qualityScore"));

        assertThat(validationSummaries(response.validationResults()))
                .isEqualTo(listValue(fixture.get("expectedValidationResults")));
    }

    private List<Map<String, Object>> validationSummaries(List<ArtifactValidationResultDto> results) {
        return results.stream()
                .map(result -> {
                    Map<String, Object> summary = new LinkedHashMap<>();
                    summary.put("validatorKey", result.validatorKey());
                    summary.put("status", result.status());
                    summary.put("severity", result.severity());
                    summary.put("blocking", result.blocking());
                    summary.put("fieldPath", result.fieldPath());
                    return summary;
                })
                .toList();
    }

    private List<ArtifactValidator> validators() {
        return List.of(
                validator("required-fields-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("citation-coverage-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("no-unsupported-facts-validator", ArtifactValidationResult.SEVERITY_CRITICAL, true),
                validator("columns-completeness-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("duplicate-section-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false),
                validator("open-questions-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false),
                validator("format-contract-validator", ArtifactValidationResult.SEVERITY_MEDIUM, false),
                validator("conflict-with-source-validator", ArtifactValidationResult.SEVERITY_CRITICAL, true),
                validator("manual-edit-conflict-validator", ArtifactValidationResult.SEVERITY_HIGH, true),
                validator("publish-policy-validator", ArtifactValidationResult.SEVERITY_CRITICAL, true)
        );
    }

    private ArtifactValidator validator(String key, String severity, boolean blocking) {
        return ArtifactValidator.builder()
                .id(UUID.randomUUID())
                .key(key)
                .name(key)
                .severity(severity)
                .blocking(blocking)
                .status(ArtifactContract.STATUS_STABLE)
                .build();
    }

    @SuppressWarnings("unchecked")
    private List<ArtifactValidationResult> invokeValidate(
            Map<String, Object> payload,
            String markdown,
            List<ArtifactCitation> citations,
            List<Object> sourceFragments,
            List<ArtifactValidator> validators) throws Exception {

        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "validate",
                ArtifactRun.class,
                Artifact.class,
                Map.class,
                String.class,
                List.class,
                List.class,
                List.class
        );
        method.setAccessible(true);
        return (List<ArtifactValidationResult>) method.invoke(
                service,
                validationRun(),
                validationArtifact(),
                payload,
                markdown,
                citations,
                validators,
                sourceFragments);
    }

    @SuppressWarnings("unchecked")
    private List<ArtifactValidationResult> invokeCitationCoverage(
            Map<String, Object> payload,
            List<ArtifactCitation> citations) throws Exception {

        List<ArtifactValidationResult> results = new ArrayList<>();
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "validateCitationCoverage",
                ArtifactRun.class,
                Artifact.class,
                Map.class,
                List.class,
                List.class
        );
        method.setAccessible(true);
        method.invoke(service, validationRun(), validationArtifact(), payload, citations, results);
        return results;
    }

    @SuppressWarnings("unchecked")
    private List<ArtifactValidationResult> invokeFormat(String markdown) throws Exception {
        List<ArtifactValidationResult> results = new ArrayList<>();
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "validateFormat",
                ArtifactRun.class,
                Artifact.class,
                String.class,
                List.class
        );
        method.setAccessible(true);
        method.invoke(service, validationRun(), validationArtifact(), markdown, results);
        return results;
    }

    @SuppressWarnings("unchecked")
    private List<ArtifactValidationResult> invokeColumns(
            Map<String, Object> payload,
            List<Object> sourceFragments) throws Exception {

        List<ArtifactValidationResult> results = new ArrayList<>();
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "validateColumns",
                ArtifactRun.class,
                Artifact.class,
                Map.class,
                List.class,
                List.class
        );
        method.setAccessible(true);
        method.invoke(service, validationRun(), validationArtifact(), payload, sourceFragments, results);
        return results;
    }

    @SuppressWarnings("unchecked")
    private List<ArtifactValidationResult> invokeOpenQuestions(
            Map<String, Object> payload,
            ArtifactValidator validator) throws Exception {

        List<ArtifactValidationResult> results = new ArrayList<>();
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "validateOpenQuestions",
                ArtifactRun.class,
                Artifact.class,
                Map.class,
                ArtifactValidator.class,
                List.class
        );
        method.setAccessible(true);
        method.invoke(service, validationRun(), validationArtifact(), payload, validator, results);
        return results;
    }

    private Object invokeParseBuiltArtifact(
            String response,
            String artifactType,
            KnowledgePage page,
            List<Object> sourceFragments) throws Exception {

        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "parseLlmBuiltArtifact",
                String.class,
                String.class,
                KnowledgePage.class,
                List.class
        );
        method.setAccessible(true);
        return method.invoke(service, response, artifactType, page, sourceFragments);
    }

    private Object invokeRepairArtifact(
            String artifactType,
            KnowledgePage page,
            List<Object> sourceFragments,
            Object builtArtifact) throws Exception {

        Class<?> builtType = Class.forName("com.svedentsov.qa.knowledge.artifact.service.ArtifactRunPreviewService$BuiltArtifact");
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "repairArtifact",
                String.class,
                KnowledgePage.class,
                List.class,
                builtType
        );
        method.setAccessible(true);
        return method.invoke(service, artifactType, page, sourceFragments, builtArtifact);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> invokeGenerationContract(String artifactType) throws Exception {
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "generationContractFor",
                String.class,
                ArtifactSourceInventory.class
        );
        method.setAccessible(true);
        return (Map<String, Object>) method.invoke(service, artifactType, null);
    }

    private ArtifactValidationResult invokeValidationResult(
            String validatorKey,
            String status,
            String severity,
            boolean blocking,
            String fieldPath,
            Map<String, Object> evidence) throws Exception {

        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "result",
                ArtifactRun.class,
                Artifact.class,
                String.class,
                String.class,
                String.class,
                boolean.class,
                String.class,
                String.class,
                String.class,
                Map.class
        );
        method.setAccessible(true);
        return (ArtifactValidationResult) method.invoke(
                service,
                validationRun(),
                validationArtifact(),
                validatorKey,
                status,
                severity,
                blocking,
                fieldPath,
                "message",
                "suggested fix",
                evidence);
    }

    @SuppressWarnings("unchecked")
    private Mono<ArtifactRun> invokeCompleteRun(ArtifactRun run, List<ArtifactValidationResult> results) throws Exception {
        Method method = ArtifactRunPreviewService.class.getDeclaredMethod(
                "completeRun",
                ArtifactRun.class,
                List.class
        );
        method.setAccessible(true);
        return (Mono<ArtifactRun>) method.invoke(service, run, results);
    }

    private Object sourceFragment(String content, Map<String, Object> artifactPayload) throws Exception {
        Class<?> type = Class.forName("com.svedentsov.qa.knowledge.artifact.service.ArtifactRunPreviewService$SourceFragment");
        Constructor<?> constructor = type.getDeclaredConstructor(
                UUID.class,
                UUID.class,
                UUID.class,
                String.class,
                String.class,
                String.class,
                String.class,
                String.class,
                String.class,
                Double.class,
                Integer.class,
                Map.class
        );
        constructor.setAccessible(true);
        return constructor.newInstance(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "fragment-test",
                "DATA_CONTRACT",
                "Source table",
                content,
                "schema/payments.md",
                content,
                0.91,
                0,
                artifactPayload
        );
    }

    private Object invokeRecordAccessor(Object target, String accessorName) {
        try {
            Method method = target.getClass().getDeclaredMethod(accessorName);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Cannot invoke record accessor: " + accessorName, error);
        }
    }

    private ArtifactRun validationRun() {
        return ArtifactRun.builder()
                .id(UUID.randomUUID())
                .build();
    }

    private Artifact validationArtifact() {
        return Artifact.builder()
                .id(UUID.randomUUID())
                .build();
    }

    private ArtifactCitation citation(String fieldPath, double confidence) {
        return ArtifactCitation.builder()
                .artifactFieldPath(fieldPath)
                .sourcePath("source.content")
                .sourceSnippet("Payments table stores captured payment operations.")
                .confidence(confidence)
                .build();
    }

    private String llmResponseFromFixture(Map<String, Object> fixture, String sourceFragmentId) throws Exception {
        Map<String, Object> payload = mapValue(fixture.get("expectedPayload"));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("payload", payload);
        root.put("markdown", markdownFromFixture(fixture, payload));
        root.put("citations", citationsFromPayload(payload, sourceFragmentId));
        return objectMapper.writeValueAsString(root);
    }

    private String reusedFragmentLlmResponse(String sourceFragmentId) {
        return """
                {
                  "payload": {
                    "tableName": "reused_table",
                    "businessPurpose": "Reused fragment describes id and name fields.",
                    "sourceSystem": "",
                    "columns": [
                      {
                        "name": "id",
                        "type": "INT",
                        "required": false,
                        "description": "Identifier from the reused fragment.",
                        "businessMeaning": "",
                        "constraints": [],
                        "examples": [],
                        "sourceCitationIds": []
                      }
                    ],
                    "keys": [],
                    "relations": [],
                    "validationRules": [],
                    "usageExamples": [],
                    "risks": [],
                    "openQuestions": [],
                    "sourceCitationIds": []
                  },
                  "markdown": "# Reused table\\n\\n## Purpose\\n\\nReused fragment describes id and name fields.",
                  "citations": [
                    { "fieldPath": "tableName", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "businessPurpose", "sourceFragmentId": "%s", "confidence": 0.91 },
                    { "fieldPath": "columns[0].name", "sourceFragmentId": "%s", "confidence": 0.90 },
                    { "fieldPath": "columns[0].description", "sourceFragmentId": "%s", "confidence": 0.90 }
                  ]
                }
                """.formatted(sourceFragmentId, sourceFragmentId, sourceFragmentId, sourceFragmentId);
    }

    private String markdownFromFixture(Map<String, Object> fixture, Map<String, Object> payload) {
        List<Object> expectedFragments = listValue(fixture.get("expectedMarkdownContains"));
        StringBuilder markdown = new StringBuilder();
        markdown.append(stringValue(expectedFragments.get(0))).append("\n\n");
        markdown.append(stringValue(expectedFragments.get(1))).append("\n\n");
        markdown.append(stringValue(payload.get("businessPurpose"))).append("\n\n");
        markdown.append("## РљРѕР»РѕРЅРєРё\n\n");
        markdown.append("| РљРѕР»РѕРЅРєР° | РўРёРї | РћР±СЏР·Р°С‚РµР»СЊРЅР°СЏ | РћРїРёСЃР°РЅРёРµ | Р‘РёР·РЅРµСЃ-СЃРјС‹СЃР» |\n");
        markdown.append("|---|---|---|---|---|\n");
        Object rawColumns = payload.get("columns");
        if (rawColumns instanceof List<?> columns) {
            for (int index = 0; index < columns.size(); index++) {
                Object rawColumn = columns.get(index);
                Map<String, Object> column = mapValue(rawColumn);
                if (index == 0) {
                    markdown.append(stringValue(expectedFragments.get(2))).append("\n");
                } else {
                    markdown.append("| ")
                            .append(escapeCell(column.get("name"))).append(" | ")
                            .append(escapeCell(column.get("type"))).append(" | no | ")
                            .append(escapeCell(column.get("description"))).append(" | ")
                            .append(escapeCell(column.get("businessMeaning"))).append(" |\n");
                }
            }
        }
        markdown.append("\n## РљР»СЋС‡Рё Рё СЃРІСЏР·Рё\n\nNo keys.\n\n");
        markdown.append("## РћРіСЂР°РЅРёС‡РµРЅРёСЏ Рё РїСЂР°РІРёР»Р°\n\nNo rules.\n\n");
        markdown.append("## РџСЂРёРјРµСЂС‹ РёСЃРїРѕР»СЊР·РѕРІР°РЅРёСЏ\n\nNo examples.\n\n");
        markdown.append("## Р РёСЃРєРё\n\nNo risks.\n\n");
        markdown.append("## РћС‚РєСЂС‹С‚С‹Рµ РІРѕРїСЂРѕСЃС‹\n\nNo open questions.\n\n");
        markdown.append(stringValue(expectedFragments.get(3))).append("\n\n- ").append(sourceTitle(fixture));
        return markdown.toString();
    }

    private List<Map<String, Object>> citationsFromPayload(Map<String, Object> payload, String sourceFragmentId) {
        List<Map<String, Object>> citations = new ArrayList<>();
        citations.add(citationPayload("tableName", sourceFragmentId, 0.91));
        citations.add(citationPayload("businessPurpose", sourceFragmentId, 0.91));
        Object rawColumns = payload.get("columns");
        if (rawColumns instanceof List<?> columns) {
            for (int i = 0; i < columns.size(); i++) {
                citations.add(citationPayload("columns[" + i + "].name", sourceFragmentId, 0.90));
                citations.add(citationPayload("columns[" + i + "].description", sourceFragmentId, 0.90));
            }
        }
        return citations;
    }

    private Map<String, Object> citationPayload(String fieldPath, String sourceFragmentId, double confidence) {
        Map<String, Object> citation = new LinkedHashMap<>();
        citation.put("fieldPath", fieldPath);
        citation.put("sourceFragmentId", sourceFragmentId);
        citation.put("confidence", confidence);
        return citation;
    }

    private String sourceTitle(Map<String, Object> fixture) {
        return stringValue(mapValue(fixture.get("sourcePage")).get("title"));
    }

    private String escapeCell(Object value) {
        return stringValue(value).replace("|", "\\|").replace("\n", " ");
    }

    private Map<String, Object> loadFixture() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream(FIXTURE_PATH)) {
            assertThat(stream).as("golden fixture exists").isNotNull();
            return objectMapper.readValue(stream, new TypeReference<>() {
            });
        }
    }

    private Map<String, String> canonicalCollections() {
        return Map.ofEntries(
                Map.entry("TABLE_DESCRIPTION_PAGE", "columns"),
                Map.entry("TABLE_OF_CONTENTS_PAGE", "items"),
                Map.entry("SECTION_BOUNDARIES_PAGE", "sections"),
                Map.entry("REQUIREMENTS_PAGE", "requirements"),
                Map.entry("PROCESSES_PAGE", "processes"),
                Map.entry("INTEGRATION_FLOWS_PAGE", "integrationFlows"),
                Map.entry("EVENTS_PAGE", "events"),
                Map.entry("API_PAGE", "endpoints"),
                Map.entry("CONFIGURATIONS_PAGE", "configurations"),
                Map.entry("DATA_CONTRACTS_PAGE", "dataContracts"),
                Map.entry("TEST_DATA_PAGE", "testDataSets"),
                Map.entry("RULE_CLASSIFICATION_PAGE", "classifiedRules"),
                Map.entry("DOMAIN_ENTITIES_PAGE", "domainEntities"),
                Map.entry("DEPENDENCIES_PAGE", "dependencies"),
                Map.entry("CITATION_AUDIT_PAGE", "citationFindings"),
                Map.entry("DEDUPLICATION_PAGE", "duplicateGroups"),
                Map.entry("OVERLAPS_PAGE", "overlapFindings"),
                Map.entry("CONSISTENCY_AUDIT_PAGE", "consistencyFindings"),
                Map.entry("OPEN_QUESTIONS_PAGE", "openQuestions"),
                Map.entry("TESTABILITY_PAGE", "testabilityItems"),
                Map.entry("RISK_PRIORITY_PAGE", "riskPriorityItems"),
                Map.entry("COVERAGE_PAGE", "coverageItems"),
                Map.entry("GENERATION_CONTEXT_PAGE", "generationContextItems"),
                Map.entry("TITLES_PAGE", "titleItems"),
                Map.entry("LANGUAGE_DOMAIN_PAGE", "domainTerms"),
                Map.entry("VERSION_DIFF_PAGE", "diffItems"),
                Map.entry("REGRESSION_IMPACT_PAGE", "impactedTests"),
                Map.entry("REVIEW_ASSISTANT_PAGE", "reviewSuggestions")
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private List<Object> listValue(Object value) {
        return (List<Object>) value;
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
