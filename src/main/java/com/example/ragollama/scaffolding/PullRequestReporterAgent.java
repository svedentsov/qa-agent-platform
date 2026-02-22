package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.INTEGRATIONS, tags = {"pull-request", "reporting", "git"})
@RequiredArgsConstructor
public class PullRequestReporterAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "pull-request-reporter";
    }

    @Override
    public String getDescription() {
        return "Генерирует описание для Pull Request на основе User Story и списка измененных файлов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story") &&
                context.payload().containsKey("generated_files");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.info("PullRequestReporterAgent: генерация описания для PR...");
        try {
            // Собираем только нужные данные для промпта, чтобы не перегружать его
            Map<String, Object> promptModel = Map.of(
                    "user_story", context.payload().get("user_story"),
                    "generated_files", context.payload().get("generated_files")
            );
            String contextJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(promptModel);
            return promptService.renderAsync("prSummaryPrompt", Map.of("context_json", contextJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(tuple -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Описание для Pull Request успешно сгенерировано.",
                            Map.of("pullRequestDescription", tuple.getT1())
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации контекста для PR-репортера.", e));
        }
    }
}
