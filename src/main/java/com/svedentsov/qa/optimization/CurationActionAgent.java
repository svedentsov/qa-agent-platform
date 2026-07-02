package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.jira.domain.JiraTicketCreatorAgent;
import com.svedentsov.qa.optimization.model.ContradictionResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.KNOWLEDGE,
        tags = {"curation", "knowledge-base", "jira", "write-action"},
        requiresApproval = true,
        permissions = {"JIRA_WRITE", "KNOWLEDGE_CURATION_APPROVE"},
        writeScopes = {"jira:issue", "knowledge-base:curation"},
        externalIntegrations = {"jira"},
        riskLevel = "HIGH"
)
@RequiredArgsConstructor
public class CurationActionAgent implements ToolAgent {

    private final JiraTicketCreatorAgent jiraTicketCreatorAgent;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "curation-action";
    }

    @Override
    public String getDescription() {
        return "Создает задачу в Jira на исправление противоречия в базе знаний.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("contradictionDetails");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        ContradictionResult contradiction = toContradictionResult(context.payload().get("contradictionDetails"));
        if (contradiction == null || !contradiction.isContradictory()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Противоречий нет, задача не создана.", Map.of()));
        }
        if (Boolean.TRUE.equals(context.payload().get("dryRun"))) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run completed. Jira curation ticket was not created.",
                    Map.of(
                            "dryRun", true,
                            "isContradictory", true,
                            "justification", contradiction.justification()
                    )
            ));
        }
        Document docA = (Document) context.payload().get("docA");
        Document docB = (Document) context.payload().get("docB");
        String title = "Противоречие в Базе Знаний";
        String description = String.format(
                "AI-хранитель обнаружил потенциальное противоречие в документации между двумя источниками.\n\n" +
                        "*Источник A:* %s (ID чанка: %s)\n" +
                        "*Источник Б:* %s (ID чанка: %s)\n\n" +
                        "h2. Обоснование Противоречия\n" +
                        "%s\n\n" +
                        "Пожалуйста, проверьте и исправьте соответствующие документы для обеспечения консистентности.",
                docA != null ? docA.getMetadata().get("source") : "N/A",
                docA != null ? docA.getMetadata().get("chunkId") : "N/A",
                docB != null ? docB.getMetadata().get("source") : "N/A",
                docB != null ? docB.getMetadata().get("chunkId") : "N/A",
                contradiction.justification()
        );
        AgentContext jiraContext = new AgentContext(Map.of("title", title, "description", description));
        log.info("Создание тикета в Jira для устранения противоречия...");
        return jiraTicketCreatorAgent.execute(jiraContext);
    }

    private ContradictionResult toContradictionResult(Object rawContradiction) {
        if (rawContradiction == null || rawContradiction instanceof ContradictionResult) {
            return (ContradictionResult) rawContradiction;
        }
        return objectMapper.convertValue(rawContradiction, ContradictionResult.class);
    }
}
