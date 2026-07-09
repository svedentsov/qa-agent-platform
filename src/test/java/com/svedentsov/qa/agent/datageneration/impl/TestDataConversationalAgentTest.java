package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestDataConversationalAgentTest {

    @Mock
    private UnifiedLlmClient llmClient;

    private TestDataConversationalAgent agent;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        agent = new TestDataConversationalAgent(
                llmClient,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
    }

    @Test
    void shouldAcceptExplicitSlashQueryAsUserMessage() {
        when(llmClient.callWithTemplateForJson(eq("test-data-conversational"), org.mockito.ArgumentMatchers.anyMap(), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just("""
                        {
                          "action": "INITIAL_REQUEST",
                          "understanding": "Generate payment test data",
                          "message": "Payment test data requirements accepted.",
                          "readyForGeneration": false
                        }
                        """));

        AgentContext context = AgentContext.builder()
                .input("requestedAgent", "test-data-conversational")
                .input("explicitAgentCall", true)
                .input("query", "Generate five masked card payment records")
                .build();

        assertThat(agent.canHandle(context)).isTrue();

        AgentResult result = agent.execute(context).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).isEqualTo("Payment test data requirements accepted.");

        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(llmClient).callWithTemplateForJson(
                eq("test-data-conversational"),
                paramsCaptor.capture(),
                eq(ModelCapability.BALANCED)
        );
        assertThat(paramsCaptor.getValue()).containsEntry("userMessage", "Generate five masked card payment records");
    }
}
