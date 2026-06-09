package com.svedentsov.qa.knowledge.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentCatalog;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeRequirementExtractionSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    private KnowledgeRequirementExtractionSkill skill;

    @BeforeEach
    void setUp() {
        skill = new KnowledgeRequirementExtractionSkill(
                llmClient,
                new JsonExtractorUtil(new ObjectMapper()),
                new KnowledgeAgentCatalog());
    }

    @Test
    void extractsFragmentTypeAndScoresFromLlmJson() {
        String response = """
                {
                  "fragments": [
                    {
                      "title": "API платежей",
                      "content": "POST /api/payments создает платеж и возвращает статус 201.",
                      "fragmentType": "API_CONTRACT",
                      "requirementType": "FUNCTIONAL",
                      "priority": "HIGH",
                      "confidence": 0.93,
                      "testabilityScore": 0.86,
                      "riskScore": 0.72,
                      "classificationReason": "Конкретное поведение API с наблюдаемым ответом.",
                      "sourceSnippet": "POST /api/payments",
                      "sourcePath": "Платежи / API",
                      "tags": ["api", "payments"]
                    }
                  ]
                }
                """;

        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("knowledge-requirement-extraction-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096))).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(response, 111L, 55L)));

        StepVerifier.create(skill.execute(new KnowledgeRequirementExtractionSkill.Context(
                        "Аналитика платежей",
                        "POST /api/payments создает платеж.",
                        Map.of("extraction", Map.of("maxOutputTokens", 4096)))))
                .assertNext(result -> {
                    assertThat(result.fragments()).hasSize(1);
                    var fragment = result.fragments().get(0);
                    assertThat(fragment.fragmentType()).isEqualTo("API_CONTRACT");
                    assertThat(fragment.requirementType()).isEqualTo("FUNCTIONAL");
                    assertThat(fragment.testabilityScore()).isEqualTo(0.86);
                    assertThat(fragment.riskScore()).isEqualTo(0.72);
                    assertThat(fragment.sourceFragmentId()).startsWith("req-0001-платежи-api");
                    assertThat(result.inputTokens()).isEqualTo(111L);
                    assertThat(result.outputTokens()).isEqualTo(55L);
                })
                .verifyComplete();
    }

    @Test
    void keepsNonJsonLlmResponseAsFallbackFragmentForReview() {
        String response = """
                Требования:
                - API платежей должен принимать POST /api/payments.
                - Ответ должен включать статус 201.
                """;

        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("knowledge-requirement-extraction-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                eq(4096))).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(response, 123L, 77L)));

        StepVerifier.create(skill.execute(new KnowledgeRequirementExtractionSkill.Context(
                        "Аналитика платежей",
                        "POST /api/payments создает платеж.",
                        Map.of("extraction", Map.of("maxOutputTokens", 4096)))))
                .assertNext(result -> {
                    assertThat(result.errors()).isEmpty();
                    assertThat(result.fragments()).hasSize(1);
                    var fragment = result.fragments().get(0);
                    assertThat(fragment.title()).isEqualTo("Неструктурированный результат декомпозиции, часть 1");
                    assertThat(fragment.content()).contains("API платежей должен принимать POST /api/payments");
                    assertThat(fragment.fragmentType()).isEqualTo("REQUIREMENT");
                    assertThat(fragment.confidence()).isEqualTo(0.35);
                    assertThat(fragment.sourcePath()).isEqualTo("chunk-1");
                    assertThat(fragment.sourceSnippet()).isEqualTo("Требования:");
                    assertThat(fragment.tags()).containsExactly("llm-non-json-fallback");
                    assertThat(fragment.artifactPayload())
                            .containsEntry("parseFallback", true)
                            .containsEntry("fallbackReason", "LLM_RESPONSE_WITHOUT_JSON");
                    assertThat(result.inputTokens()).isEqualTo(123L);
                    assertThat(result.outputTokens()).isEqualTo(77L);
                })
                .verifyComplete();
    }

    @Test
    void routesExtractionThroughOpenAiWhenProfileConfigRequestsProvider() {
        String response = """
                {
                  "fragments": [
                    {
                      "title": "Требование с маршрутизацией через OpenAI",
                      "content": "Во время выполнения должна использоваться выбранная модель OpenAI для декомпозиции.",
                      "fragmentType": "REQUIREMENT",
                      "requirementType": "FUNCTIONAL",
                      "priority": "MEDIUM",
                      "confidence": 0.88,
                      "sourceSnippet": "выбранная модель OpenAI",
                      "sourcePath": "Профиль выполнения"
                    }
                  ]
                }
                """;

        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("knowledge-requirement-extraction-prompt"),
                any(),
                eq(ModelCapability.BALANCED),
                argThat((LlmRequestOptions requestOptions) -> requestOptions.provider() == LlmProvider.OPENAI
                        && "gpt-4.1-mini".equals(requestOptions.modelName())
                        && requestOptions.json()
                        && requestOptions.maxOutputTokens() == 2048)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(response, 222L, 44L)));

        StepVerifier.create(skill.execute(new KnowledgeRequirementExtractionSkill.Context(
                        "Профиль выполнения",
                        "Должна использоваться выбранная модель OpenAI.",
                        Map.of(
                                "llm", Map.of(
                                        "provider", "openai",
                                        "model", "gpt-4.1-mini",
                                        "maxOutputTokens", 2048
                                ),
                                "extraction", Map.of("maxOutputTokens", 4096)
                        ))))
                .assertNext(result -> {
                    assertThat(result.fragments()).hasSize(1);
                    assertThat(result.fragments().get(0).title()).isEqualTo("Требование с маршрутизацией через OpenAI");
                    assertThat(result.inputTokens()).isEqualTo(222L);
                    assertThat(result.outputTokens()).isEqualTo(44L);
                })
                .verifyComplete();
    }
}
