package com.svedentsov.rag.summarization;

import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;

@Service
@Slf4j
@RequiredArgsConstructor
public class SummarizationService {

    private final LlmClient llmClient;
    private final PromptService promptService;

    public Mono<String> summarizeAsync(String text, SummaryOptions options) {
        if (text == null || text.isBlank()) {
            return Mono.just("Текст для анализа не предоставлен.");
        }

        log.info("Запущена задача саммаризации...");
        String style = Objects.requireNonNullElse(options, new SummaryOptions(null)).style();
        return promptService.renderAsync("summarizationPrompt", Map.of(
                "text", text,
                "style", style
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED)
                    .map(tuple -> tuple.getT1());
        });
    }

    public record SummaryOptions(String style) {
        public SummaryOptions {
            if (style == null || style.isBlank()) {
                style = "деловой и лаконичный";
            }
        }
    }
}
