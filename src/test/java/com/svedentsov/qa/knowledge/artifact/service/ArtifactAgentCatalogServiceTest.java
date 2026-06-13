package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactContract;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactContractRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillVersionRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidatorRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactAgentCatalogServiceTest {

    @Mock
    private AgentTemplateRepository templateRepository;

    @Mock
    private ArtifactSkillRepository skillRepository;

    @Mock
    private ArtifactSkillVersionRepository skillVersionRepository;

    @Mock
    private ArtifactValidatorRepository validatorRepository;

    @Mock
    private ArtifactContractRepository contractRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private DatabaseClient databaseClient;

    private ArtifactAgentCatalogService service;

    @BeforeEach
    void setUp() {
        ArtifactJsonMapper jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        service = new ArtifactAgentCatalogService(
                templateRepository,
                skillRepository,
                skillVersionRepository,
                validatorRepository,
                contractRepository,
                securityContextAccessor,
                jsonMapper,
                new ArtifactDtoMapper(jsonMapper),
                databaseClient
        );
    }

    @Test
    void readinessReportMarksReadyTemplateWithStrictSchemaAndBlockingGate() {
        UUID templateId = UUID.randomUUID();
        UUID contractId = UUID.randomUUID();
        stubCatalog(templateId, contractId, true, true);

        StepVerifier.create(service.readinessReport())
                .assertNext(report -> {
                    assertThat(report.summary().totalTemplates()).isEqualTo(1);
                    assertThat(report.summary().readyTemplates()).isEqualTo(1);
                    assertThat(report.summary().strictSchemaTemplates()).isEqualTo(1);
                    assertThat(report.summary().missingSkillOutputContracts()).isZero();
                    assertThat(report.summary().missingDraftGates()).isZero();
                    assertThat(report.summary().missingReviewGates()).isZero();
                    assertThat(report.summary().missingPublishGates()).isZero();
                    assertThat(report.templates()).hasSize(1);
                    assertThat(report.templates().get(0).status()).isEqualTo("READY");
                    assertThat(report.templates().get(0).responseFormat()).isEqualTo("json_schema");
                    assertThat(report.templates().get(0).contractFieldCount()).isEqualTo(2);
                    assertThat(report.templates().get(0).draftGateCount()).isEqualTo(1);
                    assertThat(report.templates().get(0).reviewGateCount()).isEqualTo(1);
                    assertThat(report.templates().get(0).publishGateCount()).isEqualTo(1);
                })
                .verifyComplete();
    }

    @Test
    void readinessReportBlocksTemplateWithoutContractSchemaAndWarnsAboutSkillOutputContract() {
        UUID templateId = UUID.randomUUID();
        UUID contractId = UUID.randomUUID();
        stubCatalog(templateId, contractId, false, false);

        StepVerifier.create(service.readinessReport())
                .assertNext(report -> {
                    assertThat(report.summary().blockedTemplates()).isEqualTo(1);
                    assertThat(report.summary().missingContractSchemas()).isEqualTo(1);
                    assertThat(report.summary().missingSkillOutputContracts()).isEqualTo(1);
                    assertThat(report.templates()).hasSize(1);
                    assertThat(report.templates().get(0).status()).isEqualTo("BLOCKED");
                    assertThat(report.templates().get(0).responseFormat()).isEqualTo("json_object_risk");
                    assertThat(report.templates().get(0).issues()).anySatisfy(issue ->
                            assertThat(issue).contains("jsonSchema.properties"));
                    assertThat(report.templates().get(0).warnings()).anySatisfy(warning ->
                            assertThat(warning).contains("outputContract"));
                })
                .verifyComplete();
    }

    private void stubCatalog(
            UUID templateId,
            UUID contractId,
            boolean withContractSchema,
            boolean withSkillOutputSchema) {

        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .key("requirements-page")
                .name("Requirements page")
                .artifactType("REQUIREMENTS_PAGE")
                .artifactContractId(contractId)
                .enabled(true)
                .build();
        ArtifactContract contract = ArtifactContract.builder()
                .id(contractId)
                .artifactType("REQUIREMENTS_PAGE")
                .schemaVersion("1.0.0")
                .jsonSchemaJson(Json.of(withContractSchema ? """
                        {
                          "type": "object",
                          "properties": {
                            "documentTitle": { "type": "string" },
                            "requirements": { "type": "array" }
                          }
                        }
                        """ : "{}"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        ArtifactSkill skill = ArtifactSkill.builder()
                .id(UUID.randomUUID())
                .key("requirement-writer")
                .name("Requirement writer")
                .skillType(ArtifactSkill.TYPE_FORMATION)
                .outputContractJson(Json.of(withSkillOutputSchema ? """
                        {
                          "payloadSchema": {
                            "properties": {
                              "summary": { "type": "string" }
                            }
                          }
                        }
                        """ : "{}"))
                .status(ArtifactContract.STATUS_STABLE)
                .build();
        ArtifactValidator draftValidator = ArtifactValidator.builder()
                .id(UUID.randomUUID())
                .key("required-fields")
                .name("Required fields")
                .blocking(true)
                .ruleConfigJson(Json.of("{}"))
                .build();
        ArtifactValidator reviewValidator = ArtifactValidator.builder()
                .id(UUID.randomUUID())
                .key("open-questions-review")
                .name("Open questions review")
                .blocking(false)
                .ruleConfigJson(Json.of("""
                        { "reviewGate": true }
                        """))
                .build();
        ArtifactValidator publishValidator = ArtifactValidator.builder()
                .id(UUID.randomUUID())
                .key("publish-policy-validator")
                .name("Publish policy")
                .blocking(true)
                .ruleConfigJson(Json.of("""
                        { "publishOnly": true }
                        """))
                .build();

        when(templateRepository.findEnabledOrderByName()).thenReturn(Flux.just(template));
        when(skillRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(skill));
        when(validatorRepository.findEnabledByTemplateId(templateId)).thenReturn(Flux.just(draftValidator, reviewValidator, publishValidator));
        when(skillRepository.findActiveOrderByName()).thenReturn(Flux.just(skill));
        when(validatorRepository.findActiveOrderByName()).thenReturn(Flux.just(draftValidator, reviewValidator, publishValidator));
        when(contractRepository.findActiveOrderByArtifactType()).thenReturn(Flux.just(contract));
    }
}
