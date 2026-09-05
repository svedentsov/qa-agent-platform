package com.svedentsov.qa.agent.integrations.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.integrations.model.SlackMessage;
import com.svedentsov.qa.agent.integrations.model.SlackNotificationResult;
import com.svedentsov.qa.agent.integrations.tools.SlackApiClient;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SlackNotifierAgentTest {

    @Test
    void shouldExposeLocalOutboxDeliveryInVisibleSummary() {
        SlackNotifierAgent agent = new SlackNotifierAgent(new SlackApiClient(WebClient.builder()));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                SlackNotifierAgent.USER_ID_KEY, "LOCAL-U1",
                SlackNotifierAgent.CHANNEL_KEY, "#qa-dev-alerts",
                SlackNotifierAgent.MESSAGE_KEY, "Regression alert",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("source=local-outbox")
                .contains("userId=LOCAL-U1")
                .contains("channel=#qa-dev-alerts")
                .contains("messageId=local-slack-")
                .contains("timestamp=local-outbox");
        assertThat(result.details())
                .containsEntry("source", "local-outbox")
                .containsEntry("userId", "LOCAL-U1")
                .containsEntry("channel", "#qa-dev-alerts")
                .containsEntry("timestamp", "local-outbox");
    }

    @Test
    void shouldMapSlackClientFailureToAgentFailure() {
        SlackApiClient client = mock(SlackApiClient.class);
        when(client.resolveDeliverySource(any(SlackMessage.class))).thenReturn("slack-api");
        when(client.sendMessage(any(SlackMessage.class))).thenReturn(Mono.just(SlackNotificationResult.builder()
                .success(false)
                .errorMessage("invalid_auth")
                .build()));
        SlackNotifierAgent agent = new SlackNotifierAgent(client);

        AgentResult result = agent.execute(new AgentContext(Map.of(
                SlackNotifierAgent.USER_ID_KEY, "U1",
                SlackNotifierAgent.CHANNEL_KEY, "#alerts",
                SlackNotifierAgent.MESSAGE_KEY, "Regression alert",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.summary()).contains("source=slack-api").contains("invalid_auth");
        assertThat(result.details()).containsEntry("source", "slack-api").containsEntry("error", "invalid_auth");
    }
}
