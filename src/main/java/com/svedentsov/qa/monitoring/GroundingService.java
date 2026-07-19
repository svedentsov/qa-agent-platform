package com.svedentsov.qa.monitoring;

import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.metrics.MetricService;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroundingService {

    private final LlmClient llmClient;
    private final MetricService metricService;
    private final PromptService promptService;

    public Mono<Void> verify(String context, String answer) {
        if (context == null || context.isBlank()) {
            return Mono.fromRunnable(() -> metricService.recordGroundingResult(false));
        }
        return promptService.renderAsync("groundingPrompt", Map.of("context", context, "answer", answer))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST))
                .doOnNext(tuple -> {
                            String response = tuple.getT1();
                            boolean isGrounded = response.trim().equalsIgnoreCase("GROUNDED");
                            metricService.recordGroundingResult(isGrounded);
                            if (!isGrounded) {
                                log.warn("Обнаружен потенциально необоснованный ответ (галлюцинация).");
                            }
                        })
                .doOnError(ex -> log.error("Ошибка при проверке обоснованности ответа.", ex))
                .then();
    }
}
