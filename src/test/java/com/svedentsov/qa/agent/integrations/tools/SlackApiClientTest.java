package com.svedentsov.qa.agent.integrations.tools;

import com.svedentsov.qa.agent.integrations.model.SlackMessage;
import com.svedentsov.qa.agent.integrations.model.SlackNotificationResult;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;

class SlackApiClientTest {

    @Test
    void shouldReturnLocalOutboxResultWithoutBotToken() {
        SlackApiClient client = new SlackApiClient(WebClient.builder());
        SlackMessage message = SlackMessage.builder()
                .userId("LOCAL-U1")
                .channel("#qa-dev-alerts")
                .text("Regression alert")
                .build();

        SlackNotificationResult result = client.sendMessage(message).block();

        assertThat(result).isNotNull();
        assertThat(client.resolveDeliverySource(message)).isEqualTo("local-outbox");
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessageId()).startsWith("local-slack-");
        assertThat(result.getChannel()).isEqualTo("#qa-dev-alerts");
        assertThat(result.getTimestamp()).isEqualTo("local-outbox");
        assertThat(result.getText()).isEqualTo("Regression alert");
    }
}
