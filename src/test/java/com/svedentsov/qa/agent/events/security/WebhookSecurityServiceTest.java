package com.svedentsov.qa.agent.events.security;

import com.svedentsov.qa.shared.config.properties.GitHubProperties;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSecurityServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-25T12:00:00Z");
    private static final String JIRA_SECRET = "jira-webhook-hmac-secret-at-least-32-bytes";

    @Test
    void validatesJiraHmacTimestampAndDeliveryId() throws Exception {
        WebhookSecurityService service = service();
        String timestamp = Long.toString(NOW.getEpochSecond());
        String delivery = "delivery-123";
        String payload = "{\"issue\":\"QA-1\"}";
        String signature = signature(timestamp + "." + delivery + "." + payload, JIRA_SECRET);

        assertThat(service.isValidJiraSignature(payload, signature, timestamp, delivery)).isTrue();
        assertThat(service.isValidJiraSignature(payload + "x", signature, timestamp, delivery)).isFalse();
        assertThat(service.isValidJiraSignature(payload, signature, timestamp, "delivery-124")).isFalse();
    }

    @Test
    void rejectsStaleOrMalformedJiraEnvelope() throws Exception {
        WebhookSecurityService service = service();
        String stale = Long.toString(NOW.minusSeconds(301).getEpochSecond());
        String signature = signature(stale + ".delivery-123.{}", JIRA_SECRET);

        assertThat(service.isValidJiraSignature("{}", signature, stale, "delivery-123")).isFalse();
        assertThat(service.isValidJiraSignature("{}", "sha256=bad", stale, "delivery-123")).isFalse();
        assertThat(service.isValidJiraSignature("{}", signature, stale, "../../unsafe")).isFalse();
    }

    @Test
    void validatesGithubSignatureUsingConstantTimeByteComparison() throws Exception {
        String secret = "github-webhook-hmac-secret-at-least-32-bytes";
        WebhookSecurityService service = new WebhookSecurityService(
                new GitHubProperties(secret, ""),
                JIRA_SECRET,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        String signature = signature("{}", secret);

        assertThat(service.isValidGitHubSignature("{}", signature)).isTrue();
        assertThat(service.isValidGitHubSignature("{ }", signature)).isFalse();
    }

    private WebhookSecurityService service() {
        return new WebhookSecurityService(
                new GitHubProperties("", ""),
                JIRA_SECRET,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private String signature(String value, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }
}
