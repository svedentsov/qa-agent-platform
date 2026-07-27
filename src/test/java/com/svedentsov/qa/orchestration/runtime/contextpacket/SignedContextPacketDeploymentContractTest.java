package com.svedentsov.qa.orchestration.runtime.contextpacket;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SignedContextPacketDeploymentContractTest {

    @Test
    void productionLikeComposeEnablesSignedApprovalPacketsWithAFileBackedSecret() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"), StandardCharsets.UTF_8);

        assertThat(compose).contains(
                "APP_AGENT_WORKFLOW_SIGNED_CONTEXT_PACKET_ENABLED="
                        + "${APP_AGENT_WORKFLOW_SIGNED_CONTEXT_PACKET_ENABLED:-true}",
                "APP_AGENT_WORKFLOW_SIGNED_CONTEXT_PACKET_KEY_ID="
                        + "${APP_AGENT_WORKFLOW_SIGNED_CONTEXT_PACKET_KEY_ID:-local-runtime-v1}",
                "source: signed_context_packet_secret",
                "target: app.agent-workflow.signed-context-packet-secret",
                "APP_AGENT_WORKFLOW_SIGNED_CONTEXT_PACKET_SECRET_FILE:"
        );
        assertThat(compose).doesNotContain(
                "APP_AGENT_WORKFLOW_SIGNED_CONTEXT_PACKET_SECRET=${"
        );
    }
}
