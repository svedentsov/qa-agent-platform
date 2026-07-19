package com.svedentsov.qa.agent.xai.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExplainerAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void executesTypedQuestionAndContextPayload() {
        ArgumentCaptor<Map> promptModel = ArgumentCaptor.forClass(Map.class);
        when(promptService.renderAsync(eq("explainerAgentPrompt"), promptModel.capture()))
                .thenReturn(Mono.just("prompt text"));
        when(llmClient.callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.BALANCED),
                eq(false),
                eq(false),
                isNull(),
                eq("gpt-oss:20b")
        )).thenReturn(Mono.just(new LlmClient.TokenUsageResult(
                "Риск высокий из-за нестабильного checkout.",
                120,
                18,
                "gpt-oss:20b"
        )));
        ExplainerAgent agent = new ExplainerAgent(llmClient, promptService, new ObjectMapper());
        AgentContext context = new AgentContext(Map.of(
                "question", "Что означает риск?",
                "context", Map.of("risk", "HIGH", "module", "checkout"),
                "modelName", "gpt-oss:20b"
        ));

        assertThat(agent.canHandle(context)).isTrue();

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("Объяснение успешно сгенерировано.");
                    assertThat(result.details())
                            .containsEntry("explanation", "Риск высокий из-за нестабильного checkout.");
                    assertThat(result.details().get("generation")).isInstanceOfSatisfying(
                            Map.class,
                            generation -> assertThat(generation)
                                    .containsEntry("modelName", "gpt-oss:20b")
                                    .containsEntry("promptTokens", 120L)
                                    .containsEntry("completionTokens", 18L)
                                    .containsEntry("totalTokens", 138L)
                                    .containsKey("durationMs")
                    );
                })
                .verifyComplete();
        assertThat(promptModel.getValue())
                .containsEntry("question", "Что означает риск?");
        assertThat(promptModel.getValue().get("contextJson").toString())
                .contains("HIGH", "checkout");
    }
}
