package com.example.ragollama.genesis;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-Специалист, который предлагает исправления для фрагментов кода,
 * нарушающих архитектурные принципы.
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class SuggestionAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "suggestion-agent";
    }

    @Override
    public String getDescription() {
        return "Предлагает исправления для кода, нарушающего архитектурные правила.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("bad_code") && context.payload().containsKey("violation_description");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String badCode = (String) context.payload().get("bad_code");
        String violation = (String) context.payload().get("violation_description");

        String promptString = promptService.render("codeSuggestionPrompt", Map.of(
                "bad_code", badCode,
                "violation_description", violation
        ));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE)
                .map(tuple -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Сгенерировано предложение по исправлению кода.",
                        Map.of("suggested_code", tuple.getT1())
                ));
    }
}
