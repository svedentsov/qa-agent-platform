package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvidenceTraceObjectResolverTest {

    @Mock
    private RequirementRepository requirementRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;

    private AgentOpsJsonService jsonService;
    private EvidenceTraceObjectResolver resolver;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        resolver = new EvidenceTraceObjectResolver(requirementRepository, testCaseRepository, evidenceArtifactRepository, jsonService);
    }

    @Test
    void shouldResolveRequirementTestCaseAndArtifactRefsFromEvidenceLinkMetadata() {
        UUID projectId = UUID.randomUUID();
        UUID requirementId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        OffsetDateTime updatedAt = OffsetDateTime.parse("2026-05-21T10:15:00Z");

        Requirement requirement = Requirement.builder()
                .id(requirementId)
                .projectId(projectId)
                .title("REQ-001: пользователь может добавить товар в корзину")
                .type(Requirement.RequirementType.FUNCTIONAL)
                .priority(Requirement.RequirementPriority.HIGH)
                .sourceType(Requirement.SourceType.KNOWLEDGE_BASE)
                .sourceReference("Confluence / Checkout")
                .status(Requirement.RequirementStatus.APPROVED)
                .approvedBy("qa.lead")
                .confidence(0.91f)
                .updatedAt(updatedAt)
                .build();
        TestCase testCase = TestCase.builder()
                .id(testCaseId)
                .projectId(projectId)
                .title("TC-001: проверка добавления товара")
                .type(TestType.E2E)
                .priority(Priority.HIGH)
                .status(TestCaseStatus.ACTIVE)
                .automated(true)
                .approvedBy("reviewer")
                .updatedAt(updatedAt.plusMinutes(5))
                .build();
        AgentOpsEvidenceArtifact artifact = AgentOpsEvidenceArtifact.builder()
                .id(artifactId)
                .runId(UUID.randomUUID())
                .artifactType("confluence")
                .name("BRD_Checkout_v1.3")
                .uri("kb://checkout/brd")
                .contentHash("sha256:checkout")
                .metadata(jsonService.toJson(Map.of("owner", "docs-team", "confidence", "0.88")))
                .createdAt(updatedAt.plusMinutes(2))
                .build();
        AgentOpsEvidenceLink link = AgentOpsEvidenceLink.builder()
                .evidenceArtifactId(artifactId)
                .objectType("test_case")
                .objectRef(testCaseId.toString())
                .metadata(jsonService.toJson(Map.of(
                        "sourceType", "requirement",
                        "sourceRef", requirementId.toString(),
                        "targetArtifactId", artifactId.toString()
                )))
                .build();

        when(requirementRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any()))
                .thenReturn(Flux.just(requirement));
        when(testCaseRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any()))
                .thenReturn(Flux.just(testCase));
        when(evidenceArtifactRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any()))
                .thenReturn(Flux.just(artifact));

        StepVerifier.create(resolver.resolve(List.of(link)))
                .assertNext(resolved -> {
                    EvidenceTraceObjectResolver.ResolvedEvidenceObject resolvedRequirement =
                            resolved.get(EvidenceTraceObjectResolver.key("requirement", requirementId.toString()));
                    EvidenceTraceObjectResolver.ResolvedEvidenceObject resolvedTestCase =
                            resolved.get(EvidenceTraceObjectResolver.key("test_case", testCaseId.toString()));
                    EvidenceTraceObjectResolver.ResolvedEvidenceObject resolvedArtifactById =
                            resolved.get(EvidenceTraceObjectResolver.key("confluence", artifactId.toString()));
                    EvidenceTraceObjectResolver.ResolvedEvidenceObject resolvedArtifactByUri =
                            resolver.find(resolved, "source", "kb://checkout/brd");

                    assertNotNull(resolvedRequirement);
                    assertNotNull(resolvedTestCase);
                    assertNotNull(resolvedArtifactById);
                    assertNotNull(resolvedArtifactByUri);
                    assertEquals("REQ-001: пользователь может добавить товар в корзину", resolvedRequirement.label());
                    assertEquals("approved", resolvedRequirement.status());
                    assertEquals("qa.lead", resolvedRequirement.owner());
                    assertEquals("TC-001: проверка добавления товара", resolvedTestCase.label());
                    assertEquals("active", resolvedTestCase.status());
                    assertEquals("reviewer", resolvedTestCase.owner());
                    assertEquals("BRD_Checkout_v1.3", resolvedArtifactById.label());
                    assertEquals("docs-team", resolvedArtifactById.owner());
                    assertEquals("BRD_Checkout_v1.3", resolvedArtifactByUri.label());
                    assertSame(resolvedTestCase, resolver.find(resolved, "testcase", testCaseId.toString()));
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnEmptyMapForEmptyLinks() {
        StepVerifier.create(resolver.resolve(List.of()))
                .assertNext(Map::isEmpty)
                .verifyComplete();

        verifyNoInteractions(requirementRepository, testCaseRepository, evidenceArtifactRepository);
    }
}
