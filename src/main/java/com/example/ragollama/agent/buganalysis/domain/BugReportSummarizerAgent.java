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

/**
 * QA-агент, который анализирует неструктурированный текст баг-репорта
 * и преобразует его в четкий, структурированный формат.
 * <p>
 * Этот агент является первым шагом в конвейере анализа багов, подготавливая
 * качественные данные для последующих агентов, таких как детектор дубликатов.
 * Вся логика парсинга делегирована специализированному компоненту
 * {@link BugReportSummaryParser} для соблюдения SRP.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BugReportSummarizerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final BugReportSummaryParser summaryParser;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "bug-report-summarizer";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Анализирует и структурирует 'сырой' текст баг-репорта.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("rawReportText");
    }

    /**
     * Асинхронно выполняет структурирование текста.
     *
     * @param context Контекст, содержащий 'rawReportText'.
     * @return {@link Mono} с результатом, обогащающим контекст
     * структурированным отчетом для следующего агента.
     */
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
