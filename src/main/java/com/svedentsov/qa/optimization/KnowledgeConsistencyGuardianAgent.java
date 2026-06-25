package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.optimization.model.ContradictionResult;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.KNOWLEDGE, tags = {"consistency", "contradiction", "validation", "rag"})
@RequiredArgsConstructor
public class KnowledgeConsistencyGuardianAgent implements ToolAgent {

    private final VectorStore vectorStore;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "knowledge-consistency-guardian";
    }

    @Override
    public String getDescription() {
        return "Проактивно ищет противоречия между похожими документами в базе знаний.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: knowledge consistency check validated without vector search or curation actions.",
                    Map.of(
                            "dryRun", true,
                            "scope", context.payload().getOrDefault("scope", "default"),
                            "wouldRunVectorSearch", true,
                            "wouldCallLlm", true
                    )
            ));
        }

        return Mono.fromCallable(() -> {
            List<Document> randomDocList = vectorStore.similaritySearch(SearchRequest.builder().query("*").topK(1).build());
            if (randomDocList.isEmpty()) {
                return null;
            }
            return randomDocList.get(0);
        }).flatMap(docA -> {
            if (docA == null) {
                return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "База знаний пуста, проверка невозможна.", Map.of()));
            }
            return Mono.fromCallable(() -> {
                SearchRequest searchRequest = SearchRequest.builder().query(docA.getText()).topK(2).build();
                List<Document> neighbors = vectorStore.similaritySearch(searchRequest);
                return neighbors.stream().filter(d -> !d.getId().equals(docA.getId())).findFirst().orElse(null);
            }).flatMap(docB -> {
                if (docB == null) {
                    return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Не найдены соседи для документа, проверка пропущена.", Map.of()));
                }
                log.info("Проверка на противоречия между документами: {} и {}", docA.getMetadata().get("source"), docB.getMetadata().get("source"));
                return promptService.renderAsync("consistencyGuardianPrompt", Map.of(
                                "docA_id", docA.getMetadata().get("chunkId"),
                                "docA_text", docA.getText(),
                                "docB_id", docB.getMetadata().get("chunkId"),
                                "docB_text", docB.getText()
                        )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                        .map(tuple -> parseLlmResponse(tuple.getT1()))
                        .map(result -> {
                            if (result.isContradictory()) {
                                log.warn("!!! ОБНАРУЖЕНО ПРОТИВОРЕЧИЕ: {}", result.justification());
                                return new AgentResult(getName(), AgentResult.Status.SUCCESS, "Обнаружено противоречие.", Map.of("contradictionDetails", result, "docA", docA, "docB", docB));
                            }
                            return new AgentResult(getName(), AgentResult.Status.SUCCESS, "Противоречий не найдено.", Map.of());
                        });
            });
        });
    }

    private ContradictionResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode resultNode = unwrapContradictionNode(root);
            return objectMapper.treeToValue(resultNode, ContradictionResult.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Consistency Guardian LLM вернул невалидный JSON.", e);
        }
    }
    private JsonNode unwrapContradictionNode(JsonNode root) {
        for (String field : java.util.List.of("contradictionDetails", "contradiction", "result", "data")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
