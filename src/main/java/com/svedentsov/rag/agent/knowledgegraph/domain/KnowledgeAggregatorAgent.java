package com.svedentsov.rag.agent.knowledgegraph.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.agent.knowledgegraph.model.KnowledgeGraphResponse;
import com.svedentsov.rag.shared.exception.ProcessingException;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeAggregatorAgent implements ToolAgent {

    private final GraphQueryService graphQueryService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "knowledge-aggregator";
    }

    @Override
    public String getDescription() {
        return "Интерпретирует результаты Cypher-запроса и генерирует ответ на естественном языке.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("cypherQuery");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String question = (String) context.payload().get("question");
        String cypherQuery = (String) context.payload().get("cypherQuery");

        return Mono.fromCallable(() -> graphQueryService.executeQuery(cypherQuery))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(graphResult -> {
                    try {
                        String graphResultJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(graphResult);
                        return promptService.renderAsync("knowledgeAggregator", Map.of(
                                        "question", question,
                                        "cypher_query", cypherQuery,
                                        "graph_result_json", graphResultJson
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                                .map(tuple -> {
                                    String naturalLanguageResponse = tuple.getT1();
                                    KnowledgeGraphResponse finalResponse = new KnowledgeGraphResponse(
                                            naturalLanguageResponse,
                                            cypherQuery,
                                            graphResult
                                    );
                                    return new AgentResult(
                                            getName(),
                                            AgentResult.Status.SUCCESS,
                                            "Ответ на основе графа знаний успешно сгенерирован.",
                                            Map.of("knowledgeGraphResponse", finalResponse)
                                    );
                                });
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации результата графа.", e));
                    }
                });
    }
}
