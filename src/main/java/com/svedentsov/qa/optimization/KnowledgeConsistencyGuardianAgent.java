package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        return "Finds contradictions between similar knowledge-base documents.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        if (isDryRun(payload)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: knowledge consistency check validated without vector search or curation actions.",
                    Map.of(
                            "dryRun", true,
                            "scope", payload.getOrDefault("scope", "default"),
                            "wouldRunVectorSearch", true,
                            "wouldCallLlm", true
                    )
            ));
        }

        List<Document> suppliedDocuments = suppliedDocuments(payload);
        if (suppliedDocuments.size() >= 2) {
            return analyzePair(suppliedDocuments.get(0), suppliedDocuments.get(1), "payload-documents", payload);
        }

        return Mono.fromCallable(() -> {
            List<Document> randomDocList = vectorStore.similaritySearch(SearchRequest.builder().query("*").topK(1).build());
            if (randomDocList.isEmpty()) {
                return null;
            }
            return randomDocList.get(0);
        }).flatMap(docA -> {
            if (docA == null) {
                return Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Knowledge base is empty; consistency check skipped.",
                        Map.of("analysisSource", "vector-search", "skippedReason", "empty-knowledge-base")
                ));
            }
            return Mono.fromCallable(() -> {
                SearchRequest searchRequest = SearchRequest.builder().query(docA.getText()).topK(2).build();
                List<Document> neighbors = vectorStore.similaritySearch(searchRequest);
                return neighbors.stream()
                        .filter(d -> !stringValue(d.getId(), "").equals(stringValue(docA.getId(), "")))
                        .findFirst()
                        .orElse(null);
            }).flatMap(docB -> {
                if (docB == null) {
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "No neighboring knowledge document found; consistency check skipped.",
                            Map.of("analysisSource", "vector-search", "skippedReason", "no-neighbor-document")
                    ));
                }
                log.info("Checking knowledge consistency between {} and {}", sourceName(docA), sourceName(docB));
                return analyzePair(docA, docB, "vector-search", payload);
            });
        });
    }

    private Mono<AgentResult> analyzePair(Document docA, Document docB, String source, Map<String, Object> payload) {
        ContradictionResult deterministic = detectObviousContradiction(docA, docB);
        if (deterministic.isContradictory() && !Boolean.TRUE.equals(payload.get("forceLlm"))) {
            return Mono.just(toResult(docA, docB, deterministic, "deterministic-" + source));
        }

        return promptService.renderAsync("consistencyGuardianPrompt", Map.of(
                        "docA_id", stringValue(docA.getMetadata().getOrDefault("chunkId", docA.getId()), sourceName(docA)),
                        "docA_text", docA.getText(),
                        "docB_id", stringValue(docB.getMetadata().getOrDefault("chunkId", docB.getId()), sourceName(docB)),
                        "docB_text", docB.getText()
                ))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> toResult(docA, docB, parseLlmResponse(tuple.getT1()), "llm-" + source))
                .onErrorResume(error -> {
                    if (deterministic.isContradictory()) {
                        log.warn("LLM consistency check failed, using deterministic contradiction fallback: {}", error.getMessage());
                        return Mono.just(toResult(docA, docB, deterministic, "deterministic-fallback-" + source));
                    }
                    return Mono.error(error);
                });
    }

    private AgentResult toResult(Document docA, Document docB, ContradictionResult result, String analysisSource) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("analysisSource", analysisSource);
        details.put("isContradictory", result.isContradictory());
        details.put("checkedPairs", 1);
        details.put("contradictionPairs", result.isContradictory() ? 1 : 0);
        details.put("justification", result.justification());
        details.put("docA", documentSummary(docA));
        details.put("docB", documentSummary(docB));
        if (result.isContradictory()) {
            log.warn("Knowledge contradiction detected: {}", result.justification());
            details.put("contradictionDetails", result);
        }

        String summary = String.format(
                "Knowledge consistency check completed: analysisSource=%s, isContradictory=%s, docA=%s, docB=%s, justification=%s",
                analysisSource,
                result.isContradictory(),
                sourceName(docA),
                sourceName(docB),
                result.justification()
        );
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private ContradictionResult detectObviousContradiction(Document docA, Document docB) {
        Optional<NumericFact> refundDaysA = extractRefundDays(docA.getText());
        Optional<NumericFact> refundDaysB = extractRefundDays(docB.getText());
        if (refundDaysA.isPresent() && refundDaysB.isPresent() && refundDaysA.get().value() != refundDaysB.get().value()) {
            return new ContradictionResult(
                    true,
                    String.format(
                            "Refund period differs: %s says %d days, while %s says %d days.",
                            sourceName(docA),
                            refundDaysA.get().value(),
                            sourceName(docB),
                            refundDaysB.get().value()
                    )
            );
        }
        return new ContradictionResult(false, "No obvious deterministic contradiction found; LLM analysis required.");
    }

    private Optional<NumericFact> extractRefundDays(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Pattern sentencePattern = Pattern.compile("[^.!?\\n\\r]+");
        Matcher sentenceMatcher = sentencePattern.matcher(text);
        Pattern dayPattern = Pattern.compile("(?iu)(\\d{1,3})\\s*(?:дн(?:я|ей|\\.)?|day|days)");
        while (sentenceMatcher.find()) {
            String sentence = sentenceMatcher.group();
            String normalized = sentence.toLowerCase();
            if (!(normalized.contains("возврат") || normalized.contains("refund"))) {
                continue;
            }
            Matcher dayMatcher = dayPattern.matcher(sentence);
            if (dayMatcher.find()) {
                return Optional.of(new NumericFact(Integer.parseInt(dayMatcher.group(1))));
            }
        }
        return Optional.empty();
    }

    private List<Document> suppliedDocuments(Map<String, Object> payload) {
        List<Document> result = new ArrayList<>();
        addDocument(result, payload.get("docA"), 1);
        addDocument(result, payload.get("docB"), 2);
        Object rawDocuments = firstNonNull(payload.get("documents"), payload.get("docs"), payload.get("knowledgeDocuments"));
        if (rawDocuments instanceof List<?> list) {
            for (Object rawDocument : list) {
                addDocument(result, rawDocument, result.size() + 1);
            }
        }
        return result;
    }

    private void addDocument(List<Document> documents, Object rawDocument, int index) {
        Document document = toDocument(rawDocument, index);
        if (document != null && document.getText() != null && !document.getText().isBlank()) {
            documents.add(document);
        }
    }

    @SuppressWarnings("unchecked")
    private Document toDocument(Object rawDocument, int index) {
        if (rawDocument instanceof Document document) {
            return document;
        }
        if (rawDocument instanceof String text) {
            String id = "payload-doc-" + index;
            return new Document(id, text, Map.of("source", id, "chunkId", id));
        }
        if (!(rawDocument instanceof Map<?, ?> rawMap)) {
            return null;
        }

        Map<String, Object> map = (Map<String, Object>) rawMap;
        String text = stringValue(firstNonNull(
                map.get("text"),
                map.get("content"),
                map.get("pageContent"),
                map.get("body")
        ), "");
        String id = stringValue(firstNonNull(map.get("id"), map.get("chunkId")), "payload-doc-" + index);
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (map.get("metadata") instanceof Map<?, ?> rawMetadata) {
            rawMetadata.forEach((key, value) -> metadata.put(String.valueOf(key), value));
        }
        for (String key : List.of("source", "chunkId", "title", "fileName")) {
            if (map.containsKey(key)) {
                metadata.put(key, map.get(key));
            }
        }
        metadata.putIfAbsent("source", stringValue(map.get("source"), id));
        metadata.putIfAbsent("chunkId", id);
        return new Document(id, text, metadata);
    }

    private Map<String, Object> documentSummary(Document document) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", stringValue(document.getId(), sourceName(document)));
        summary.put("source", sourceName(document));
        summary.put("chunkId", stringValue(document.getMetadata().getOrDefault("chunkId", document.getId()), sourceName(document)));
        return summary;
    }

    private String sourceName(Document document) {
        Object source = document.getMetadata().get("source");
        return source != null ? String.valueOf(source) : stringValue(document.getId(), "unknown-document");
    }

    private ContradictionResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode resultNode = unwrapContradictionNode(root);
            return objectMapper.treeToValue(resultNode, ContradictionResult.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Consistency Guardian LLM returned invalid JSON.", e);
        }
    }

    private JsonNode unwrapContradictionNode(JsonNode root) {
        for (String field : List.of("contradictionDetails", "contradiction", "result", "data")) {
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

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String stringValue(Object value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String string = String.valueOf(value);
        return string.isBlank() ? defaultValue : string;
    }

    private record NumericFact(int value) {
    }
}
