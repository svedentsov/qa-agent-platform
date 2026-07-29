package com.svedentsov.qa.shared.security;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Refuses to start a production profile with developer identity fallbacks,
 * shared database credentials, exposed diagnostics, or process-local state
 * configured for more than one replica.
 */
@Component
@Profile({"prod", "production"})
public final class ProductionSecurityStartupValidator implements InitializingBean {

    private static final List<String> FALLBACK_KEYS = List.of(
            "app.security.identity.fallback-username",
            "app.security.identity.fallback-user-id",
            "app.security.identity.fallback-roles",
            "app.security.identity.fallback-permissions",
            "app.security.identity.fallback-project-ids",
            "app.security.identity.fallback-tenant-ids"
    );
    private static final Set<String> KNOWN_WEAK_SECRETS = Set.of(
            "password", "postgres", "user", "admin", "changeme", "secret", "qa"
    );
    private static final List<String> PLACEHOLDER_MARKERS = List.of(
            "replace-with", "change-me", "changeme", "example.invalid", "example.com",
            "<secret", "<password", "${", "todo", "initial.admin",
            "local-development", "demo-only"
    );

    private final Environment environment;

    public ProductionSecurityStartupValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> violations = new ArrayList<>();

        requireFalse("app.security.identity.fixed-principal-enabled", violations,
                "fixed server principal must be disabled");
        FALLBACK_KEYS.forEach(key -> {
            if (hasText(value(key))) {
                violations.add("unsigned identity fallback values must be empty");
            }
        });
        requireTrue("app.security.auth.session-cookie.secure", violations,
                "session cookie must be Secure");
        requireTrue("app.security.auth.csrf-cookie.secure", violations,
                "CSRF cookie must be Secure");
        requireTrue("app.security.iam.bootstrap.fail-on-empty", violations,
                "IAM must fail when no administrator exists");

        requireEquals("server.error.include-stacktrace", "never", violations,
                "API stack traces must be disabled");
        requireEquals("management.endpoint.health.show-details", "never", violations,
                "public health details must be disabled");
        requireFalse("springdoc.api-docs.enabled", violations,
                "OpenAPI endpoint must be disabled");
        requireFalse("springdoc.swagger-ui.enabled", violations,
                "Swagger UI must be disabled");

        validateCors(violations);
        validateDatabaseIdentities(violations);
        validateLoginThrottle(violations);
        validateLocalStateTopology(violations);
        validateForwardedHeaderTrustBoundary(violations);
        validateBootstrapAndRecovery(violations);
        validateAuditGovernance(violations);
        validateCanonicalAuditConfiguration(violations);
        validatePushQualityStorage(violations);
        validateIntegrationEncryption(violations);
        validateWebhookSecrets(violations);

        if (!violations.isEmpty()) {
            throw new IllegalStateException(
                    "Unsafe production security configuration: "
                            + String.join("; ", violations.stream().distinct().toList())
            );
        }
    }

    private void validateCors(List<String> violations) {
        String origins = value("app.security.cors.allowed-origin-patterns").toLowerCase(Locale.ROOT);
        if (origins.contains("*") || origins.contains("localhost") || origins.contains("127.0.0.1")) {
            violations.add("CORS must contain only explicit non-development origins");
        }
    }

    private void validateDatabaseIdentities(List<String> violations) {
        String runtimeUser = value("spring.r2dbc.username");
        String migrationUser = value("spring.flyway.user");
        String runtimePassword = value("spring.r2dbc.password");
        String migrationPassword = value("spring.flyway.password");

        if (!hasText(runtimeUser) || !hasText(migrationUser) || runtimeUser.equals(migrationUser)) {
            violations.add("runtime and migration database users must be non-empty and distinct");
        }
        if (!strongDatabaseSecret(runtimePassword) || !strongDatabaseSecret(migrationPassword)) {
            violations.add("runtime and migration database passwords must be non-default and at least 16 characters");
        }
        if (hasText(runtimePassword) && runtimePassword.equals(migrationPassword)) {
            violations.add("runtime and migration database passwords must be distinct");
        }
    }

    private void validateLocalStateTopology(List<String> violations) {
        String configured = value("app.security.deployment.expected-replicas");
        try {
            if (Integer.parseInt(configured) != 1) {
                violations.add("process-local sessions require exactly one replica");
            }
        } catch (NumberFormatException error) {
            violations.add("expected replica count must be the integer 1");
        }
    }

    private void validateLoginThrottle(List<String> violations) {
        requireTrue("app.security.auth.login-throttle.enabled", violations,
                "login throttling must be enabled");
        String hmacSecret = value("app.security.auth.login-throttle.hmac-secret");
        if (hmacSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32
                || isPlaceholder(hmacSecret)) {
            violations.add(
                    "Login throttle HMAC secret must be non-placeholder and at least 32 bytes"
            );
        }
    }

    private void validateForwardedHeaderTrustBoundary(List<String> violations) {
        String strategy = value("server.forward-headers-strategy").toLowerCase(Locale.ROOT);
        if (!Set.of("none", "framework", "native").contains(strategy)) {
            violations.add("forwarded header strategy must be none, framework, or native");
            return;
        }

        boolean trustedProxyAttested = booleanValue(
                "app.security.deployment.trusted-proxy-forwarded-headers"
        );
        if ("none".equals(strategy) && trustedProxyAttested) {
            violations.add("trusted proxy attestation requires forwarded header processing");
        } else if (!"none".equals(strategy) && !trustedProxyAttested) {
            violations.add("forwarded headers require an attested sanitizing boundary proxy");
        }
    }

    private void validateBootstrapAndRecovery(List<String> violations) {
        if (booleanValue("app.security.iam.bootstrap.enabled")) {
            requireOperationalValues(List.of(
                    "app.security.iam.bootstrap.username",
                    "app.security.iam.bootstrap.display-name",
                    "app.security.iam.bootstrap.email",
                    "app.security.iam.bootstrap.password"
            ), violations, "enabled bootstrap requires a complete one-time administrator identity");
            if (codePointLength(value("app.security.iam.bootstrap.password")) < 15) {
                violations.add("bootstrap password must satisfy the 15-character minimum");
            }
        }

        if (booleanValue("app.security.iam.recovery.enabled")) {
            requireEquals("spring.main.web-application-type", "none", violations,
                    "emergency recovery must run without a web server");
            requireOperationalValues(List.of(
                    "app.security.iam.recovery.username",
                    "app.security.iam.recovery.display-name",
                    "app.security.iam.recovery.email",
                    "app.security.iam.recovery.temporary-password",
                    "app.security.iam.recovery.operator",
                    "app.security.iam.recovery.reason",
                    "app.security.iam.recovery.change-ticket"
            ), violations, "emergency recovery requires complete operator and change-ticket evidence");
            if (codePointLength(value("app.security.iam.recovery.temporary-password")) < 15) {
                violations.add("emergency recovery password must satisfy the 15-character minimum");
            }
        }
    }

    private void validateAuditGovernance(List<String> violations) {
        String configuredRetention = value("app.security.iam.audit.retention-days");
        try {
            int retentionDays = Integer.parseInt(configuredRetention);
            if (retentionDays < 1 || retentionDays > 365) {
                violations.add("IAM audit retention must be between 1 and 365 days");
            }
        } catch (NumberFormatException error) {
            violations.add("IAM audit retention must be an integer between 1 and 365 days");
        }
        requireOperationalValues(List.of(
                "app.security.iam.audit.retention-owner",
                "app.security.iam.audit.access-owner",
                "app.security.iam.audit.pii-owner",
                "app.security.iam.audit.policy-reference"
        ), violations, "IAM audit retention, access and PII policy require approved owners and a policy reference");
    }

    private void validateCanonicalAuditConfiguration(List<String> violations) {
        String cursorSecret = value("app.audit.cursor.hmac-secret");
        if (cursorSecret.length() < 32 || isPlaceholder(cursorSecret)) {
            violations.add("Audit cursor HMAC secret must be non-placeholder and at least 32 characters");
        }

        String queryUser = value("app.audit.query.database.username");
        String queryPassword = value("app.audit.query.database.password");
        String retentionUser = value("app.audit.retention.database.username");
        String retentionPassword = value("app.audit.retention.database.password");
        if (!hasText(value("app.audit.query.database.url")) || !"qa_audit_query".equals(queryUser)) {
            violations.add("Audit queries require the dedicated qa_audit_query database identity");
        }
        if (!hasText(value("app.audit.retention.database.url"))
                || !"qa_audit_retention_operator".equals(retentionUser)) {
            violations.add("Audit retention requires the dedicated execute-only operator identity");
        }
        if (!strongDatabaseSecret(queryPassword) || !strongDatabaseSecret(retentionPassword)) {
            violations.add("Audit database passwords must be non-default and at least 16 characters");
        }
        Set<String> databaseSecrets = new HashSet<>(List.of(
                value("spring.r2dbc.password"), value("spring.flyway.password"),
                queryPassword, retentionPassword
        ));
        if (databaseSecrets.size() != 4) {
            violations.add("runtime, migration, Audit query and retention passwords must be distinct");
        }
        requireTrue("app.audit.query.rate-limit.enabled", violations,
                "Audit query rate limiting must be enabled");

        if (Boolean.parseBoolean(value("app.audit.export.enabled"))) {
            if (!Boolean.parseBoolean(value("app.audit.rollout.export-gate-passed"))) {
                violations.add("Audit export requires the conditional export gate marker");
            }
            String artifactRoot = value("app.audit.export.artifact-root");
            if (!hasText(artifactRoot)) {
                violations.add("Audit export requires a dedicated artifact root");
            }
            String encryptionKey = value("app.audit.export.encryption-key");
            try {
                if (isPlaceholder(encryptionKey) || Base64.getDecoder().decode(encryptionKey).length != 32) {
                    violations.add("Audit export requires a non-placeholder base64 256-bit encryption key");
                }
            } catch (IllegalArgumentException exception) {
                violations.add("Audit export requires a non-placeholder base64 256-bit encryption key");
            }
        }
    }

    private void validateIntegrationEncryption(List<String> violations) {
        String keyFile = value("app.security.integration-encryption.key-file");
        if (!hasText(keyFile) || isPlaceholder(keyFile)) {
            violations.add("Integration encryption requires a mounted key file");
        }
    }

    private void validatePushQualityStorage(List<String> violations) {
        String artifactRoot = value("app.pushquality.storage.root");
        if (!hasText(artifactRoot) || isPlaceholder(artifactRoot)) {
            violations.add("Push Quality requires a dedicated non-placeholder artifact root");
        }
        String encryptionKey = value("app.pushquality.storage.encryption-key");
        try {
            if (isPlaceholder(encryptionKey)
                    || Base64.getDecoder().decode(encryptionKey).length != 32) {
                violations.add(
                        "Push Quality requires a non-placeholder base64 256-bit encryption key"
                );
            }
        } catch (IllegalArgumentException exception) {
            violations.add(
                    "Push Quality requires a non-placeholder base64 256-bit encryption key"
            );
        }
    }

    private void validateWebhookSecrets(List<String> violations) {
        requireOperationalValues(List.of(
                "app.integrations.github.webhook-secret-file",
                "app.integrations.jira.webhook-secret-file"
        ), violations, "Webhook HMAC secrets require mounted secret files");
    }

    private void requireOperationalValues(List<String> keys, List<String> violations, String message) {
        if (keys.stream().anyMatch(key -> !hasText(value(key)) || isPlaceholder(value(key)))) {
            violations.add(message);
        }
    }

    private void requireTrue(String key, List<String> violations, String message) {
        if (!booleanValue(key)) {
            violations.add(message);
        }
    }

    private void requireFalse(String key, List<String> violations, String message) {
        if (booleanValue(key)) {
            violations.add(message);
        }
    }

    private void requireEquals(String key, String expected, List<String> violations, String message) {
        if (!expected.equalsIgnoreCase(value(key))) {
            violations.add(message);
        }
    }

    private boolean booleanValue(String key) {
        return Boolean.parseBoolean(value(key));
    }

    private String value(String key) {
        return environment.getProperty(key, "").trim();
    }

    private boolean strongDatabaseSecret(String candidate) {
        return candidate.length() >= 16
                && !KNOWN_WEAK_SECRETS.contains(candidate.toLowerCase(Locale.ROOT))
                && !isPlaceholder(candidate);
    }

    private boolean isPlaceholder(String candidate) {
        String normalized = candidate.toLowerCase(Locale.ROOT).trim();
        return PLACEHOLDER_MARKERS.stream().anyMatch(normalized::contains)
                || normalized.startsWith("your-")
                || normalized.endsWith("-here");
    }

    private int codePointLength(String value) {
        return value.codePointCount(0, value.length());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
