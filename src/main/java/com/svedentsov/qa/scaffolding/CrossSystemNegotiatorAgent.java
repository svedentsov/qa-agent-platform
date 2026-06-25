package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.revwalk.RevCommit;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.INCIDENT_RESPONSE, tags = {"cross-system", "negotiation", "notification", "git-blame"})
@RequiredArgsConstructor
public class CrossSystemNegotiatorAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final ObjectProvider<SlackNotifierAgent> slackNotifierProvider;

    @Override
    public String getName() {
        return "cross-system-negotiator";
    }

    @Override
    public String getDescription() {
        return "Оркестрирует сложные кросс-системные взаимодействия, например, уведомляет автора коммита о регрессии.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("culprit_file") &&
                context.payload().containsKey("culprit_line") &&
                context.payload().containsKey("regression_summary");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String culpritFile = (String) context.payload().get("culprit_file");
        int culpritLine = (int) context.payload().get("culprit_line");
        String regressionSummary = (String) context.payload().get("regression_summary");

        if (Boolean.TRUE.equals(context.payload().get("dryRun"))) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run completed. Slack notification was not sent.",
                    Map.of(
                            "dryRun", true,
                            "culpritFile", culpritFile,
                            "culpritLine", culpritLine,
                            "regressionSummary", regressionSummary,
                            "wouldRunGitBlame", true,
                            "wouldNotifySlack", true
                    )
            ));
        }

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
