package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SyntheticDataBuilderAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    private SyntheticDataBuilderAgent agent;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        agent = new SyntheticDataBuilderAgent(
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
    }

    @Test
    void shouldReturnRequestedCountWhenLlmUnderGeneratesRecords() {
        when(promptService.renderAsync(eq("syntheticDataBuilderPrompt"), anyMap()))
                .thenReturn(Mono.just("Generate payment attempts"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("""
                        [
                          {
                            "paymentId": "pay_001",
                            "cardToken": "tok_001",
                            "amount": 10.50,
                            "currency": "USD",
                            "status": "SUCCESS"
                          }
                        ]
                        """, new Prompt("Generate payment attempts"))));

        AgentResult result = agent.execute(AgentContext.builder()
                .input("classDefinition", "public record PaymentAttempt(String paymentId, String cardToken) {}")
                .input("count", 2)
                .build()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("2");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> mockData = (List<Map<String, Object>>) result.details().get("mockData");
        assertThat(mockData).hasSize(2);
        assertThat(mockData.get(0)).containsEntry("paymentId", "pay_001");
        assertThat(mockData.get(1)).containsEntry("paymentId", "pay_001-v2");
        assertThat(mockData.get(1)).containsEntry("cardToken", "tok_001-v2");
    }
}
