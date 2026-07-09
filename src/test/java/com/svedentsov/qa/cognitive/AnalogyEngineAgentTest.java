package com.svedentsov.qa.cognitive;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphQueryService;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuples;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalogyEngineAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Mock
    private GraphQueryService graphQueryService;

    @Test
    void russianAgentChatTextWithExplicitCoreConceptUsesGraphAnalogies() {
        AnalogyEngineAgent agent = new AnalogyEngineAgent(llmClient, promptService, graphQueryService);
        AgentContext context = new AgentContext(Map.of(
                "query",
                "Проведи тестирование агента analogy-engine: найди междисциплинарную аналогию для проблемы " +
                        "\"Как сделать сервис более устойчивым к падениям базы данных?\". " +
                        "Ключевой концепт должен быть Отказоустойчивость."
        ));

        when(graphQueryService.executeQuery(any(String.class), any(Map.class)))
                .thenReturn(Flux.just(
                        Map.of("analogy", "Иммунная система"),
                        Map.of("analogy", "Противопожарные отсеки")
                ));
        when(promptService.renderAsync(eq("analogySynthesizerPrompt"), any(Map.class)))
                .thenReturn(Mono.just("analogy synthesis prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(Tuples.of(
                        "Практическое решение: health-check, circuit breaker и изоляция отказов.",
                        new Prompt("analogy synthesis prompt")
                )));

        AgentResult result = agent.execute(context).block();

        assertThat(agent.canHandle(context)).isTrue();
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).isEqualTo("Сгенерировано решение на основе аналогии.");
        assertThat(result.details())
                .containsEntry("core_concept", "Отказоустойчивость")
                .containsEntry("analogies_found", "Иммунная система, Противопожарные отсеки");
        assertThat(result.details().get("solution").toString()).contains("circuit breaker");

        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(graphQueryService).executeQuery(any(String.class), params.capture());
        assertThat(params.getValue()).containsEntry("conceptName", "Отказоустойчивость");
        verify(llmClient).callChat(any(Prompt.class), eq(ModelCapability.BALANCED));
        verifyNoMoreInteractions(llmClient);
    }

    @Test
    void missingProblemDescriptionReturnsActionableFailure() {
        AnalogyEngineAgent agent = new AnalogyEngineAgent(llmClient, promptService, graphQueryService);

        AgentResult result = agent.execute(new AgentContext(Map.of())).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details()).containsEntry("requiredParameter", "problem_description");
    }
}
