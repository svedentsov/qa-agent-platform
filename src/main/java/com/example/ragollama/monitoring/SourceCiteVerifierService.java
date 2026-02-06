package com.example.ragollama.monitoring;

import com.example.ragollama.monitoring.model.VerificationResult;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.metrics.MetricService;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SourceCiteVerifierService {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final MetricService metricService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Async("applicationTaskExecutor")
    public void verify(List<Document> contextDocuments, String generatedAnswer) {
        if (contextDocuments == null || contextDocuments.isEmpty()) {
            return;
        }

        String contextAsString = contextDocuments.stream()
                .map(doc -> String.format("<doc source=\"%s\">\n%s\n</doc>",
                        doc.getMetadata().getOrDefault("source", "unknown"), doc.getText()))
                .collect(Collectors.joining("\n\n"));

        promptService.renderAsync("sourceCiteVerifierPrompt", Map.of(
                        "context", contextAsString,
                        "answer", generatedAnswer
                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true))
                .subscribe(
                        tuple -> {
                            VerificationResult result = parseLlmResponse(tuple.getT1());
                            metricService.recordVerificationResult(result.isValid());
                            if (!result.isValid()) {
                                log.warn("Citations check failed for response: '{}'. Reason: {}. Missing: {}",
                                        generatedAnswer.substring(0, Math.min(generatedAnswer.length(), 50)),
                                        result.reasoning(),
                                        result.missingCitations());
                            }
                        },
                        ex -> log.error("Async verification crashed: {}", ex.getMessage())
                );
    }

    private VerificationResult parseLlmResponse(String llmResponse) {
        String cleanedJson = jsonExtractorUtil.extractJsonBlock(llmResponse);
        if (cleanedJson.isEmpty()) {
            return new VerificationResult(false, Collections.emptyList(), "LLM output contained no valid JSON");
        }
        try {
            VerificationResult res = objectMapper.readValue(cleanedJson, VerificationResult.class);
            return new VerificationResult(
                    res.isValid(),
                    res.missingCitations() != null ? res.missingCitations() : Collections.emptyList(),
                    res.reasoning() != null ? res.reasoning() : "No reasoning provided by LLM"
            );
        } catch (JsonProcessingException e) {
            return new VerificationResult(false, Collections.emptyList(), "JSON parsing error: " + e.getMessage());
        }
    }
}
