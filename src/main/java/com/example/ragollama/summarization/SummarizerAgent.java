package com.example.ragollama.summarization;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Component
@Slf4j
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.KNOWLEDGE, tags = {"summarization", "nlp", "text-processing"})
public class SummarizerAgent implements ToolAgent {

    public static final String TEXT_TO_SUMMARIZE_KEY = "textToSummarize";
    private final SummarizationService summarizationService;

    @Override
    public String getName() {
        return "summarizer";
    }

    @Override
    public String getDescription() {
        return "Создает краткое содержание (summary) для предоставленного текста.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(TEXT_TO_SUMMARIZE_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String text = (String) context.payload().get(TEXT_TO_SUMMARIZE_KEY);
        if (text == null) text = "";
        SummarizationService.SummaryOptions options = new SummarizationService.SummaryOptions(null);
        return summarizationService.summarizeAsync(text, options)
                .map(summary -> {
                    log.info("SummarizerAgent успешно сгенерировал summary.");
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Краткое содержание успешно создано.",
                            Map.of("summary", summary)
                    );
                });
    }
}
