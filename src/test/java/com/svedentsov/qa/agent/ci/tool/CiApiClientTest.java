package com.svedentsov.qa.agent.ci.tool;

import com.svedentsov.qa.agent.config.CiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CiApiClientTest {

    @Test
    void defaultPlaceholderConfigurationUsesLocalOutbox() {
        CiApiClient client = new CiApiClient(
                WebClient.builder(),
                new CiProperties(
                        "http://your-jenkins-instance:8080",
                        "your-ci-user",
                        "",
                        "deploy-rollback"
                )
        );

        String response = client.triggerJob("deploy-rollback", Map.of("CULPRIT_COMMIT_SHA", "abc123")).block();

        assertThat(client.resolveJobSource()).isEqualTo("local-outbox");
        assertThat(response)
                .contains("source=local-outbox")
                .contains("jobName=deploy-rollback")
                .contains("local-ci-")
                .contains("abc123");
    }
}
