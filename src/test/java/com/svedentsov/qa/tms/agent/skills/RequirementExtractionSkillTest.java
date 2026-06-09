package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.application.service.RequirementPersistenceService;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequirementExtractionSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private RequirementPersistenceService persistenceService;

    private RequirementExtractionSkill skill;

    @BeforeEach
    void setUp() {
        JsonExtractorUtil jsonExtractorUtil = new JsonExtractorUtil(new ObjectMapper());
        skill = new RequirementExtractionSkill(llmClient, jsonExtractorUtil, persistenceService);
    }

    @Test
    void shouldFailWhenLlmReturnsResponseWrapperInsteadOfRequirementsSchema() {
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                "{\"response\":\"Sure, here is a guide instead of extracted requirements\"}",
                4096,
                2578
        )));

        StepVerifier.create(skill.execute(context("Document text with testable requirements."), Map.of()))
                .expectNextMatches(result ->
                        !result.isSuccess()
                                && result.getErrorMessage().contains("Unsupported LLM JSON schema")
                                && result.getErrorMessage().contains("response"))
                .verifyComplete();

        verifyNoInteractions(persistenceService);
    }

    @Test
    void shouldSplitLongDocumentsAndSaveMergedRequirements() {
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        )).thenReturn(
                Mono.just(new UnifiedLlmClient.TokenUsageResponse(requirementJson("First extracted requirement"), 100, 20)),
                Mono.just(new UnifiedLlmClient.TokenUsageResponse(requirementJson("Second extracted requirement"), 110, 25)),
                Mono.just(new UnifiedLlmClient.TokenUsageResponse("{\"requirements\":[],\"summary\":\"No more requirements\"}", 90, 10))
        );
        when(persistenceService.saveRequirementsWithDeduplication(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyLong(),
                anyLong(),
                anyLong(),
                any()
        )).thenAnswer(invocation -> {
            List<RequirementPersistenceService.RequirementItem> items = invocation.getArgument(0);
            List<Requirement> saved = items.stream()
                    .map(item -> Requirement.builder()
                            .id(UUID.randomUUID())
                            .title(item.title())
                            .build())
                    .toList();
            return Mono.just(saved);
        });

        StepVerifier.create(skill.execute(context("A".repeat(25_000)), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("extractedCount", Integer.class) == 2
                && result.<String>getListAs("requirementIds", String.class).size() == 2)
                .verifyComplete();
    }

    @Test
    void shouldRecoverCompleteRequirementItemsFromTruncatedRequirementsArray() {
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                truncatedRequirementsJson(),
                473,
                40960
        )));
        when(persistenceService.saveRequirementsWithDeduplication(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyLong(),
                anyLong(),
                anyLong(),
                any()
        )).thenAnswer(invocation -> {
            List<RequirementPersistenceService.RequirementItem> items = invocation.getArgument(0);
            List<Requirement> saved = items.stream()
                    .map(item -> Requirement.builder()
                            .id(UUID.randomUUID())
                            .title(item.title())
                            .build())
                    .toList();
            return Mono.just(saved);
        });

        StepVerifier.create(skill.execute(context("Document text with testable requirements."), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("extractedCount", Integer.class) == 2
                                && result.<String>getListAs("requirementIds", String.class).size() == 2)
                .verifyComplete();
    }

    @Test
    void shouldStopAfterRequestedMaxRequirementsAndDefaultMissingType() {
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                requirementsJsonWithoutType(12),
                789,
                999
        )));
        when(persistenceService.saveRequirementsWithDeduplication(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyLong(),
                anyLong(),
                anyLong(),
                any()
        )).thenAnswer(invocation -> {
            List<RequirementPersistenceService.RequirementItem> items = invocation.getArgument(0);
            if (items.stream().anyMatch(item -> !"FUNCTIONAL".equals(item.type()))) {
                throw new AssertionError("Expected missing requirement type to default to FUNCTIONAL");
            }
            List<Requirement> saved = items.stream()
                    .map(item -> Requirement.builder()
                            .id(UUID.randomUUID())
                            .title(item.title())
                            .build())
                    .toList();
            return Mono.just(saved);
        });

        StepVerifier.create(skill.execute(context("A".repeat(25_000)), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("extractedCount", Integer.class) == 12
                                && result.<String>getListAs("requirementIds", String.class).size() == 12)
                .verifyComplete();

        verify(llmClient, times(1)).callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        );
    }

    @Test
    void shouldSaveRequirementsFromValidFragmentsWhenOneFragmentReturnsBlankResponse() {
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        )).thenReturn(
                Mono.just(new UnifiedLlmClient.TokenUsageResponse(requirementJson("First extracted requirement"), 100, 20)),
                Mono.just(new UnifiedLlmClient.TokenUsageResponse("   \n   ", 4096, 4096)),
                Mono.just(new UnifiedLlmClient.TokenUsageResponse(requirementJson("Second extracted requirement"), 110, 25))
        );
        when(persistenceService.saveRequirementsWithDeduplication(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyLong(),
                anyLong(),
                anyLong(),
                any()
        )).thenAnswer(invocation -> {
            List<RequirementPersistenceService.RequirementItem> items = invocation.getArgument(0);
            List<Requirement> saved = items.stream()
                    .map(item -> Requirement.builder()
                            .id(UUID.randomUUID())
                            .title(item.title())
                            .build())
                    .toList();
            return Mono.just(saved);
        });

        StepVerifier.create(skill.execute(context("A".repeat(25_000)), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("extractedCount", Integer.class) == 2
                                && result.getAs("skippedFragments", Integer.class) == 1)
                .verifyComplete();
    }

    @Test
    void shouldSkipFragmentWhenLlmReturnsErrorObjectButPersistOtherRequirements() {
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("requirement-extraction-prompt"),
                anyMap(),
                eq(ModelCapability.BALANCED),
                eq(4096)
        )).thenReturn(
                Mono.just(new UnifiedLlmClient.TokenUsageResponse(requirementJson("First extracted requirement"), 100, 20)),
                Mono.just(new UnifiedLlmClient.TokenUsageResponse("{\"error\":\"Could not find a part of the path 'D:\\\\Home\\\\Docs\\\\appsettings.json'.\"}", 110, 25)),
                Mono.just(new UnifiedLlmClient.TokenUsageResponse(requirementJson("Second extracted requirement"), 110, 25))
        );
        when(persistenceService.saveRequirementsWithDeduplication(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyLong(),
                anyLong(),
                anyLong(),
                any()
        )).thenAnswer(invocation -> {
            List<RequirementPersistenceService.RequirementItem> items = invocation.getArgument(0);
            List<Requirement> saved = items.stream()
                    .map(item -> Requirement.builder()
                            .id(UUID.randomUUID())
                            .title(item.title())
                            .build())
                    .toList();
            return Mono.just(saved);
        });

        StepVerifier.create(skill.execute(context("A".repeat(25_000)), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("extractedCount", Integer.class) == 2
                                && result.getListAs("requirementIds", String.class).size() == 2
                                && result.getAs("skippedFragments", Integer.class) == 1)
                .verifyComplete();
    }

    private RequirementExtractionSkill.Context context(String documentContent) {
        return new RequirementExtractionSkill.Context(
                UUID.randomUUID(),
                "requirements.docx",
                documentContent,
                Requirement.SourceType.MANUAL,
                null,
                null,
                "BALANCED",
                List.of("FUNCTIONAL"),
                null,
                12
        );
    }

    private String requirementJson(String title) {
        return """
                {
                  "requirements": [
                    {
                      "title": "%s",
                      "description": "%s description",
                      "type": "FUNCTIONAL",
                      "priority": "HIGH",
                      "confidence": 0.9,
                      "sourceSnippet": "snippet"
                    }
                  ],
                  "summary": "Extracted one requirement"
                }
                """.formatted(title, title);
    }

    private String requirementsJsonWithoutType(int count) {
        String requirements = java.util.stream.IntStream.rangeClosed(1, count)
                .mapToObj(index -> """
                    {
                      "title": "Extracted requirement %d",
                      "description": "Requirement %d description",
                      "priority": "HIGH",
                      "confidence": 0.9,
                      "sourceSnippet": "snippet %d"
                    }
                    """.formatted(index, index, index))
                .collect(java.util.stream.Collectors.joining(","));
        return """
                {
                  "requirements": [
                    %s
                  ],
                  "summary": "Extracted requirements"
                }
                """.formatted(requirements);
    }

    private String truncatedRequirementsJson() {
        return """
                {
                  "requirements": [
                    {
                      "title": "Kafka Topic Connection",
                      "description": "b3a-ocredcf-config must read events from Kafka topic LKKSBERBUSINESS.BUSINESSEVENT.V2.",
                      "type": "FUNCTIONAL",
                      "priority": "HIGH",
                      "confidence": 0.96,
                      "sourceSnippet": "topic payload may include } and ] symbols"
                    },
                    {
                      "title": "Topic Listener Configuration",
                      "description": "b3a-ocredcf-topic-config must add a listener for the Kafka topic.",
                      "type": "FUNCTIONAL",
                      "priority": "HIGH",
                      "confidence": 0.95,
                      "sourceSnippet": "listener configuration"
                    }
                """;
    }
}
