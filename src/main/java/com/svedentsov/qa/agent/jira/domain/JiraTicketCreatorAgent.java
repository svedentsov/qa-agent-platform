package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"jira", "ticket", "issue-tracking", "task-management"})
public class JiraTicketCreatorAgent implements ToolAgent {

    @Override
    public String getName() {
        return "jira-ticket-creator";
    }

    @Override
    public String getDescription() {
        return "Создает новый тикет в Jira с заданными параметрами (заголовок, описание, метки).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("title") && context.payload().containsKey("description");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String title = (String) context.payload().get("title");
        log.info("Запрос на создание тикета в Jira: {}", title);

        String message = "Создание Jira-задач не подключено: отсутствует реализация createIssue в JiraApiClient.";
        log.warn("{} Заголовок: {}", message, title);
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.FAILURE,
                message,
                Map.of("error", message, "title", title)
        ));
    }
}
