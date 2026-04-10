package com.svedentsov.qa.agent.buganalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.buganalysis.model.BugReportSummary;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class BugReproScriptGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "bug-repro-script-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует Java/RestAssured код API-теста для воспроизведения бага.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().get("bugReportSummary") instanceof BugReportSummary;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        BugReportSummary summary = (BugReportSummary) context.payload().get("bugReportSummary");
        log.info("BugReproScriptGeneratorAgent: запуск генерации скрипта для '{}'", summary.title());
        return promptService.renderAsync("bugReproScriptGeneratorPrompt", Map.of("summary", summary))
                .flatMap(promptString ->
                        llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED)
                )
                .map(tuple -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Скрипт для воспроизведения бага успешно сгенерирован.",
                        Map.of(
                                "generatedScript", tuple.getT1(),
                                "language", "java"
                        )
                ));
    }
}
