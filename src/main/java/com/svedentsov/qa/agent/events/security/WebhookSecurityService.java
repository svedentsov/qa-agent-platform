package com.svedentsov.qa.agent.events.security;

import com.svedentsov.qa.shared.config.properties.GitHubProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Arrays;
import java.util.Set;

@Service
public class WebhookSecurityService {

    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final Duration JIRA_TIMESTAMP_WINDOW = Duration.ofMinutes(5);
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production");

    private final String githubWebhookSecret;
    private final String jiraWebhookSecret;
    private final Clock clock;

    @Autowired
    public WebhookSecurityService(
            GitHubProperties gitHubProperties,
            @Value("${app.integrations.jira.webhook-secret-token:}") String jiraWebhookSecret,
            @Value("${app.integrations.github.webhook-secret-file:}") String githubSecretFile,
            @Value("${app.integrations.jira.webhook-secret-file:}") String jiraSecretFile,
            Environment environment
    ) {
        this(
                loadSecret(environment, githubSecretFile, gitHubProperties.webhookSecret(), "GitHub"),
                loadSecret(environment, jiraSecretFile, jiraWebhookSecret, "Jira"),
                Clock.systemUTC()
        );
    }

    WebhookSecurityService(
            GitHubProperties gitHubProperties,
            String jiraWebhookSecret,
            Clock clock
    ) {
        this(gitHubProperties == null ? "" : gitHubProperties.webhookSecret(), jiraWebhookSecret, clock);
    }

    private WebhookSecurityService(
            String githubWebhookSecret,
            String jiraWebhookSecret,
            Clock clock
    ) {
        this.githubWebhookSecret = githubWebhookSecret == null ? "" : githubWebhookSecret;
        this.jiraWebhookSecret = jiraWebhookSecret == null ? "" : jiraWebhookSecret;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public boolean isValidGitHubSignature(String payload, String signature) {
        byte[] supplied = decodeSha256Signature(signature);
        if (supplied == null || !StringUtils.hasText(githubWebhookSecret)) {
            return false;
        }
        return MessageDigest.isEqual(
                calculateHmac(safe(payload).getBytes(StandardCharsets.UTF_8), githubWebhookSecret),
                supplied
        );
    }

    public boolean isValidJiraSignature(
            String payload,
            String signature,
            String timestamp,
            String deliveryId
    ) {
        byte[] supplied = decodeSha256Signature(signature);
        if (supplied == null
                || !StringUtils.hasText(jiraWebhookSecret)
                || !validDeliveryId(deliveryId)) {
            return false;
        }

        Instant deliveredAt;
        try {
            deliveredAt = Instant.ofEpochSecond(Long.parseLong(timestamp));
        } catch (Exception ignored) {
            return false;
        }
        Duration skew = Duration.between(deliveredAt, clock.instant()).abs();
        if (skew.compareTo(JIRA_TIMESTAMP_WINDOW) > 0) {
            return false;
        }

        byte[] signed = (timestamp + "." + deliveryId + "." + safe(payload))
                .getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(calculateHmac(signed, jiraWebhookSecret), supplied);
    }

    public boolean usesDefaultWebhookSecret() {
        return usesDefaultSecret(githubWebhookSecret);
    }

    public boolean usesDefaultJiraSecret() {
        return usesDefaultSecret(jiraWebhookSecret);
    }

    private byte[] calculateHmac(byte[] data, String webhookSecret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            return mac.doFinal(data);
        } catch (Exception exception) {
            throw new IllegalStateException("Webhook signature calculation failed");
        }
    }

    private byte[] decodeSha256Signature(String signature) {
        if (!StringUtils.hasText(signature) || !signature.startsWith("sha256=")) {
            return null;
        }
        String hex = signature.substring("sha256=".length());
        if (!hex.matches("[0-9a-fA-F]{64}")) {
            return null;
        }
        try {
            return HexFormat.of().parseHex(hex);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private boolean validDeliveryId(String value) {
        return StringUtils.hasText(value) && value.matches("[A-Za-z0-9._:-]{1,128}");
    }

    private boolean usesDefaultSecret(String secret) {
        if (!StringUtils.hasText(secret)) {
            return true;
        }
        String normalized = secret.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("your_")
                || normalized.contains("super_secret")
                || normalized.contains("secret_token")
                || normalized.contains("secret-token")
                || "changeme".equals(normalized);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private static String loadSecret(
            Environment environment,
            String secretFile,
            String developmentFallback,
            String provider
    ) {
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .map(profile -> profile.toLowerCase(Locale.ROOT))
                .anyMatch(PRODUCTION_PROFILES::contains);
        if (secretFile == null || secretFile.isBlank()) {
            if (production) {
                throw new IllegalStateException(provider + " webhook secret file is required in production");
            }
            return developmentFallback == null ? "" : developmentFallback;
        }
        try {
            Path path = Path.of(secretFile).toAbsolutePath().normalize();
            if (!Files.isRegularFile(path) || Files.isSymbolicLink(path)) {
                throw new IllegalStateException(provider + " webhook secret file is not a regular file");
            }
            String secret = Files.readString(path, StandardCharsets.US_ASCII).strip();
            if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException(provider + " webhook secret must be at least 32 bytes");
            }
            return secret;
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException(provider + " webhook secret file cannot be loaded");
        }
    }
}
