package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class LlmAccessibilityAnalyzer {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final AccessibilityReportParser reportParser;

    public Mono<AccessibilityReport> analyze(List<AccessibilityViolation> violations) {
        if (violations == null || violations.isEmpty()) {
            String summary = "Audit completed. No violations found.";
            log.info(summary);
            return Mono.just(new AccessibilityReport(summary, Collections.emptyList(), Collections.emptyList()));
        }

        return Mono.fromCallable(() -> {
                    try {
                        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(violations);
                    } catch (JsonProcessingException e) {
                        log.error("Critical error: failed to serialize a11y violations.", e);
                        throw new ProcessingException("A11y serialization error", e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(violationsJson ->
                        promptService.renderAsync("accessibilityAudit", Map.of("violationsJson", violationsJson))
                )
                .flatMap(promptString -> {
                    log.debug("Calling LLM for a11y analysis of {} violations.", violations.size());
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
                })
                .map(tuple -> reportParser.parse(tuple.getT1(), violations));
    }
}
