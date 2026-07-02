package com.svedentsov.qa.agent.events.security;

import com.svedentsov.qa.shared.config.properties.GitHubProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSecurityServiceTest {

    @Test
    void rejectsGithubSignatureWhenWebhookSecretIsBlank() {
        WebhookSecurityService service = new WebhookSecurityService(new GitHubProperties("", ""));

        boolean valid = service.isValidGitHubSignature("{}", "sha256=invalid");

        assertThat(valid).isFalse();
    }

    @Test
    void rejectsGithubSignatureWhenWebhookSecretIsMissing() {
        WebhookSecurityService service = new WebhookSecurityService(new GitHubProperties(null, ""));

        boolean valid = service.isValidGitHubSignature("{}", "sha256=invalid");

        assertThat(valid).isFalse();
    }
}
