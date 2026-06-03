package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.tms.application.service.TraceabilityService;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TraceabilityAnalysisSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private PromptService promptService;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private DocumentRegistryRepository documentRegistryRepository;

    @Mock
    private TraceabilityLinkRepository traceabilityLinkRepository;

    @Mock
    private TraceabilityService traceabilityService;

    @Captor
    private ArgumentCaptor<Map<String, Object>> templateParamsCaptor;

    private TraceabilityAnalysisSkill skill;

    @BeforeEach
    void setUp() {
        JsonExtractorUtil jsonExtractorUtil = new JsonExtractorUtil(new ObjectMapper());
        skill = new TraceabilityAnalysisSkill(
                llmClient,
                new ObjectMapper(),
                jsonExtractorUtil,
                promptService,
                testCaseRepository,
                knowledgePageRepository,
                documentRegistryRepository,
                traceabilityLinkRepository,
                traceabilityService
        );
    }

    @Test
    void shouldParseContextFromMapWithFlexibleValueTypes() {
        UUID testCaseId = UUID.randomUUID();
        UUID testCaseIdFromString = UUID.randomUUID();
        UUID testCaseIdFromInvalid = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        Map<String, Object> map = new HashMap<>();
        map.put("mode", "BATCH");
        map.put("testCaseId", testCaseId.toString());
        map.put("testCaseIds", List.of(testCaseIdFromString, "not-a-uuid", testCaseIdFromInvalid.toString()));
        map.put("projectId", projectId);
        map.put("requirementTypes", List.of("document", " knowledge_page "));
        map.put("confidenceThreshold", "0.75");
        map.put("maxLinks", "12");
        map.put("createdBy", "  qa-service ");

        TraceabilityAnalysisSkill.Context context = TraceabilityAnalysisSkill.Context.fromMap(map);

        assertThat(context.mode()).isEqualTo(TraceabilityAnalysisSkill.AnalysisMode.BATCH);
        assertThat(context.testCaseId()).isEqualTo(testCaseId);
        assertThat(context.testCaseIds()).containsExactly(testCaseIdFromString, testCaseIdFromInvalid);
        assertThat(context.projectId()).isEqualTo(projectId);
        assertThat(context.requirementTypes()).containsExactly("DOCUMENT", "KNOWLEDGE_PAGE");
        assertThat(context.confidenceThreshold()).isEqualTo(0.75f);
        assertThat(context.maxLinks()).isEqualTo(12);
        assertThat(context.createdBy()).isEqualTo("qa-service");
    }

    @Test
    void shouldFallbackToSafeDefaultsWhenContextMissingOptionalValues() {
        TraceabilityAnalysisSkill.Context context = TraceabilityAnalysisSkill.Context.fromMap(Map.of(
                "mode", "UNKNOWN_MODE",
                "maxLinks", "not-a-number"
        ));

        assertThat(context.mode()).isEqualTo(TraceabilityAnalysisSkill.AnalysisMode.SINGLE);
        assertThat(context.requirementTypes()).containsExactly("KNOWLEDGE_PAGE", "DOCUMENT");
        assertThat(context.confidenceThreshold()).isEqualTo(0.5f);
        assertThat(context.maxLinks()).isEqualTo(5);
        assertThat(context.createdBy()).isNull();
        assertThat(context.projectId()).isNull();
        assertThat(context.testCaseIds()).isNull();
    }

    @Test
    void shouldUseTraceabilityCandidatePagesForKnowledgeCandidates() {
        UUID projectId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        UUID fragmentId = UUID.randomUUID();

        TestCase testCase = TestCase.builder()
                .id(testCaseId)
                .projectId(projectId)
                .title("Login test")
                .build();
        KnowledgePage fragment = KnowledgePage.builder()
                .id(fragmentId)
                .title("Login requirement fragment")
                .content("User must log in with a valid password.")
                .testModelSource(true)
                .build();

        when(testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId))
                .thenReturn(Flux.just(testCase));
        when(knowledgePageRepository.findTraceabilityCandidatePages()).thenReturn(Flux.just(fragment));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("traceability-analysis-prompt"),
                any(),
                eq(ModelCapability.BALANCED)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                """
                        {
                          "links": [],
                          "pendingApproval": [],
                          "uncoveredRequirements": [],
                          "summary": "ok"
                        }
                        """,
                10,
                20
        )));

        TraceabilityAnalysisSkill.Context context = new TraceabilityAnalysisSkill.Context(
                TraceabilityAnalysisSkill.AnalysisMode.COVERAGE,
                null,
                null,
                projectId,
                List.of("KNOWLEDGE_PAGE"),
                0.7f,
                5,
                null
        );

        StepVerifier.create(skill.execute(context, Map.of()))
                .assertNext(result -> assertThat(result.isSuccess()).isTrue())
                .verifyComplete();

        verify(knowledgePageRepository).findTraceabilityCandidatePages();
        verify(knowledgePageRepository, never()).findAll();
        verify(llmClient).callWithTemplateForJsonWithTokenUsage(
                eq("traceability-analysis-prompt"),
                templateParamsCaptor.capture(),
                eq(ModelCapability.BALANCED)
        );

        @SuppressWarnings("unchecked")
        List<TraceabilityAnalysisSkill.RequirementCandidate> candidates =
                (List<TraceabilityAnalysisSkill.RequirementCandidate>) templateParamsCaptor.getValue().get("requirementCandidates");

        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).id()).isEqualTo(fragmentId);
        assertThat(candidates.get(0).type()).isEqualTo("KNOWLEDGE_PAGE");
    }

    @Test
    void shouldLoadImportedDocumentCandidatesForProjectWhenRequestContainsDocumentType() {
        UUID projectId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        UUID importedDocumentId = UUID.randomUUID();

        TestCase testCase = TestCase.builder()
                .id(testCaseId)
                .projectId(projectId)
                .title("Login test")
                .build();

        DocumentRegistry importedDocument = DocumentRegistry.builder()
                .id(importedDocumentId)
                .title("Imported doc")
                .content("Document content")
                .build();

        when(testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId))
                .thenReturn(Flux.just(testCase));
        when(documentRegistryRepository.findImportedByProject(projectId)).thenReturn(Flux.just(importedDocument));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("traceability-analysis-prompt"),
                any(),
                eq(ModelCapability.BALANCED)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                """
                        {
                          "links": [],
                          "pendingApproval": [],
                          "uncoveredRequirements": [],
                          "summary": "ok"
                        }
                        """,
                10,
                20
        )));

        TraceabilityAnalysisSkill.Context context = new TraceabilityAnalysisSkill.Context(
                TraceabilityAnalysisSkill.AnalysisMode.COVERAGE,
                null,
                null,
                projectId,
                List.of("DOCUMENT"),
                0.7f,
                5,
                null
        );

        StepVerifier.create(skill.execute(context, Map.of()))
                .assertNext(result -> {
                    assertThat(result.isSuccess()).isTrue();
                    assertThat(result.getAs("summary", String.class)).isEqualTo("ok");
                })
                .verifyComplete();

        verify(llmClient).callWithTemplateForJsonWithTokenUsage(
                eq("traceability-analysis-prompt"),
                templateParamsCaptor.capture(),
                eq(ModelCapability.BALANCED)
        );
        Map<String, Object> templateParams = templateParamsCaptor.getValue();
        @SuppressWarnings("unchecked")
        List<TraceabilityAnalysisSkill.RequirementCandidate> candidates =
                (List<TraceabilityAnalysisSkill.RequirementCandidate>) templateParams.get("requirementCandidates");

        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).type()).isEqualTo("DOCUMENT");
        assertThat(candidates.get(0).id()).isEqualTo(importedDocumentId);

        verify(documentRegistryRepository).findImportedByProject(projectId);
        verify(documentRegistryRepository, never()).findAllActive();
        verify(knowledgePageRepository, never()).findAll();
    }

    @Test
    void shouldFallbackToActiveDocumentsWhenNoImportedDocumentsFoundForProject() {
        UUID projectId = UUID.randomUUID();
        UUID fallbackDocumentId = UUID.randomUUID();

        when(testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)).thenReturn(Flux.empty());
        when(documentRegistryRepository.findImportedByProject(projectId)).thenReturn(Flux.empty());
        when(documentRegistryRepository.findAllActive()).thenReturn(Flux.just(DocumentRegistry.builder()
                .id(fallbackDocumentId)
                .title("Fallback doc")
                .content("Fallback content")
                .build()));
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("traceability-analysis-prompt"),
                any(),
                eq(ModelCapability.BALANCED)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                """
                        {
                          "links": [],
                          "pendingApproval": [],
                          "uncoveredRequirements": [],
                          "summary": "ok"
                        }
                        """,
                10,
                20
        )));

        TraceabilityAnalysisSkill.Context context = new TraceabilityAnalysisSkill.Context(
                TraceabilityAnalysisSkill.AnalysisMode.COVERAGE,
                null,
                null,
                projectId,
                List.of("DOCUMENT"),
                0.7f,
                5,
                null
        );

        StepVerifier.create(skill.execute(context, Map.of()))
                .assertNext(result -> {
                    assertThat(result.isSuccess()).isTrue();
                    assertThat(result.getAs("totalAnalyzed", Integer.class)).isEqualTo(0);
                })
                .verifyComplete();

        verify(documentRegistryRepository).findImportedByProject(projectId);
        verify(documentRegistryRepository).findAllActive();
        verify(knowledgePageRepository, never()).findAll();
        verify(llmClient).callWithTemplateForJsonWithTokenUsage(
                eq("traceability-analysis-prompt"),
                templateParamsCaptor.capture(),
                eq(ModelCapability.BALANCED)
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> templateParams = templateParamsCaptor.getValue();
        List<TraceabilityAnalysisSkill.RequirementCandidate> candidates =
                (List<TraceabilityAnalysisSkill.RequirementCandidate>) templateParams.get("requirementCandidates");

        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).id()).isEqualTo(fallbackDocumentId);
        assertThat(candidates.get(0).type()).isEqualTo("DOCUMENT");
    }
}
