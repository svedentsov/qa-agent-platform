package com.svedentsov.qa.agent.datageneration.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagTestDataGeneratorAgentTest {

    @Mock
    private UnifiedLlmClient llmClient;
    @Mock
    private JsonExtractorUtil jsonExtractorUtil;

    @Test
    void shouldExposeExactProviderUsageInAgentResult() {
        String responseJson = """
                {
                  "scenarios": [
                    {
                      "id": "rag-1",
                      "type": "OUT_OF_DOMAIN",
                      "domain": "payments",
                      "language": "ru",
                      "query": "Какая погода завтра?",
                      "dialogTurns": [],
                      "expectedBehavior": {
                        "shouldAskClarification": false,
                        "expectedClarificationQuestions": [],
                        "shouldAcknowledgeUncertainty": true,
                        "shouldProvidePartialAnswer": false,
                        "expectedResponseType": "OUT_OF_SCOPE",
                        "expectedKeywords": ["не относится"],
                        "minRelevanceScore": 0.0
                      },
                      "metadata": {},
                      "tags": ["out-of-domain"],
                      "difficultyLevel": 2,
                      "rationale": "Запрос отсутствует в базе знаний"
                    }
                  ]
                }
                """;
        when(jsonExtractorUtil.extractJsonBlock(responseJson)).thenReturn(responseJson);
        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("rag-test-data-generator"),
                anyMap(),
                eq(ModelCapability.BALANCED)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                responseJson,
                120,
                35,
                null,
                "gpt-oss:20b"
        )));

        RagTestDataGeneratorAgent agent = new RagTestDataGeneratorAgent(
                llmClient,
                new ObjectMapper().findAndRegisterModules(),
                jsonExtractorUtil
        );
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "generationType", "out_of_domain",
                "domain", "payments",
                "count", 1,
                "language", "ru"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details())
                .containsEntry("inputTokens", 120L)
                .containsEntry("outputTokens", 35L)
                .containsEntry("totalTokens", 155L)
                .containsEntry("modelName", "gpt-oss:20b");
        assertThat(result.details().get("testData")).asList().hasSize(1);
        assertThat(result.details().get("usage"))
                .isEqualTo(Map.of(
                        "promptTokens", 120L,
                        "completionTokens", 35L,
                        "totalTokens", 155L,
                        "modelName", "gpt-oss:20b"
                ));
    }
}
