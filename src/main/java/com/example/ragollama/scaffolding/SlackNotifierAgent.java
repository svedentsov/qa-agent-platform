package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Агент-инструмент (часть Вектора "Гермес") для отправки сообщений в Slack.
 * <p>
 * ВАЖНО: В текущей реализации это заглушка, которая не выполняет реальных
 * API-вызовов, а лишь имитирует результат для демонстрации конвейера.
 * В реальном проекте здесь была бы интеграция с Slack API.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class SlackNotifierAgent implements ToolAgent {

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "slack-notifier-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Отправляет личное сообщение пользователю в Slack.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_email") && context.payload().containsKey("message");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Отправка уведомлений является безопасной операцией и не требует утверждения.
     */
    @Override
    public boolean requiresApproval() {
        return false;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            String userEmail = (String) context.payload().get("user_email");
            String message = (String) context.payload().get("message");

            log.warn("ЗАГЛУШКА: Имитация отправки сообщения в Slack.");
            log.warn("Кому: {}", userEmail);
            log.warn("Сообщение:\n---\n{}\n---", message);

            String summary = "Сообщение для " + userEmail + " успешно отправлено в Slack.";
            return new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    summary,
                    Map.of("slackMessageSent", true)
            );
        });
    }
}
