package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JiraTicketCreatorAgentTest {

    private final JiraTicketCreatorAgent agent = new JiraTicketCreatorAgent();

    @Test
    void shouldFailInsteadOfReturningFakeIssueKeyWhenCreateIssueIsNotImplemented() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "title", "Исправить противоречие",
                "description", "Описание задачи"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details()).doesNotContainKey("issueKey");
        assertThat(result.details()).containsEntry("title", "Исправить противоречие");
    }
}
