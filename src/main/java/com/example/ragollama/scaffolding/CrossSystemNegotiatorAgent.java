package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.git.tools.GitApiClient;
import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.revwalk.RevCommit;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L4 Агент-Оркестратор ("посол" Гермеса), управляющий кросс-системными диалогами.
 * <p>
 * Этот агент способен собирать информацию из разных систем (Git, Jira) для
 * принятия контекстно-зависимых решений и инициирования коммуникации с
 * пользователями через другие системы (Slack).
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4)
@RequiredArgsConstructor
public class CrossSystemNegotiatorAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final ObjectProvider<SlackNotifierAgent> slackNotifierProvider;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "cross-system-negotiator-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Оркестрирует сложные кросс-системные взаимодействия, например, уведомляет автора коммита о регрессии.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("culprit_file") &&
                context.payload().containsKey("culprit_line") &&
                context.payload().containsKey("regression_summary");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String culpritFile = (String) context.payload().get("culprit_file");
        int culpritLine = (int) context.payload().get("culprit_line");
        String regressionSummary = (String) context.payload().get("regression_summary");

        // Шаг 1: Используем git blame, чтобы найти автора проблемного кода
        return gitApiClient.blameFile(culpritFile, "main") // Предполагаем, что проблема в main
                .flatMap(blameResult -> {
                    if (blameResult == null) {
                        return Mono.error(new ProcessingException("Не удалось получить git blame для файла " + culpritFile));
                    }
                    RevCommit commit = blameResult.getSourceCommit(culpritLine - 1);
                    String authorEmail = commit.getAuthorIdent().getEmailAddress();
                    String commitHash = commit.getId().getName().substring(0, 7);

                    log.info("Виновный коммит определен: {}, автор: {}", commitHash, authorEmail);

                    // Шаг 2: Формируем сообщение и вызываем SlackNotifierAgent
                    String message = String.format(
                            """
                                    Привет! 👋
                                    Наша система автоматического анализа обнаружила потенциальную регрессию, связанную с твоим коммитом `%s` в файле `%s`.
                                    
                                    **Суть проблемы:** %s
                                    
                                    Пожалуйста, взгляни на это. Спасибо!
                                    """,
                            commitHash, culpritFile, regressionSummary
                    );

                    AgentContext slackContext = new AgentContext(Map.of(
                            "user_email", authorEmail,
                            "message", message
                    ));

                    return slackNotifierProvider.getObject().execute(slackContext);
                })
                .map(slackResult -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Уведомление автору регрессии успешно отправлено.",
                        slackResult.details()
                ));
    }
}
