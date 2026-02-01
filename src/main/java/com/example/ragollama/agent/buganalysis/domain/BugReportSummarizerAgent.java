package com.example.ragollama.agent.buganalysis.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class BugReportSummarizerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final BugReportSummaryParser summaryParser;

    @Override
    public String getName() {
        return "bug-report-summarizer";
    }

    @Override
    public String getDescription() {
        return "Анализирует и структурирует 'сырой' текст баг-репорта.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("rawReportText");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String rawReportText = (String) context.payload().get("rawReportText");
        log.info("BugReportSummarizerAgent: запуск анализа для сырого отчета.");
        return promptService.renderAsync("bugReportSummarizerPrompt", Map.of("rawReport", rawReportText))
                .flatMap(promptString ->
                        llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                )
                .map(tuple -> summaryParser.parse(tuple.getT1()))
                .map(summary -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Баг-репорт успешно проанализирован и структурирован.",
                        Map.of("bugReportSummary", summary)
                ));
    }
}
