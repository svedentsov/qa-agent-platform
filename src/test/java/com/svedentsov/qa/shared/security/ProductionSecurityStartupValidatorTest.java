package com.svedentsov.qa.shared.security;

import com.svedentsov.qa.pushquality.infrastructure.PushQualityIntegrityStartupValidator;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityStartupValidatorTest {

    @Test
    void acceptsHardenedSingleReplicaConfiguration() {
        ProductionSecurityStartupValidator validator = validator();

        assertThatCode(validator::afterPropertiesSet).doesNotThrowAnyException();
    }

    @Test
    void rejectsFallbackIdentitySharedDatabaseUserAndExposedDiagnosticsWithoutLeakingSecrets() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.security.identity.fixed-principal-enabled", "true")
                .withProperty("app.security.identity.fallback-roles", "ROLE_ADMIN")
                .withProperty("app.security.auth.session-cookie.secure", "false")
                .withProperty("server.error.include-stacktrace", "always")
                .withProperty("management.endpoint.health.show-details", "always")
                .withProperty("springdoc.api-docs.enabled", "true")
                .withProperty("app.security.cors.allowed-origin-patterns", "http://localhost:5173")
                .withProperty("spring.flyway.user", "qa_runtime")
                .withProperty("spring.flyway.password", "Runtime-Database-Secret-42")
                .withProperty("app.security.deployment.expected-replicas", "2");

        ProductionSecurityStartupValidator validator = new ProductionSecurityStartupValidator(environment);

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("fixed server principal")
                .hasMessageContaining("database users")
                .hasMessageContaining("exactly one replica")
                .hasMessageNotContaining("Runtime-Database-Secret-42");
    }

    @Test
    void requiresRecoveryToBeNonWebAndFullyAttributed() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.security.iam.recovery.enabled", "true")
                .withProperty("spring.main.web-application-type", "reactive")
                .withProperty("app.security.iam.recovery.username", "recovered.admin");

        assertThatThrownBy(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("without a web server")
                .hasMessageContaining("change-ticket evidence");
    }

    @Test
    void rejectsCopiedExamplePlaceholdersAndMissingAuditApprovalWithoutEchoingValues() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("spring.r2dbc.password", "replace-with-distinct-generated-runtime-secret")
                .withProperty("spring.flyway.password", "replace-with-distinct-generated-migration-secret")
                .withProperty("app.security.iam.bootstrap.enabled", "true")
                .withProperty("app.security.iam.bootstrap.username", "initial.admin")
                .withProperty("app.security.iam.bootstrap.display-name", "Initial Administrator")
                .withProperty("app.security.iam.bootstrap.email", "initial.admin@example.invalid")
                .withProperty("app.security.iam.bootstrap.password", "replace-with-one-time-strong-bootstrap-secret")
                .withProperty("app.security.iam.audit.retention-owner", "replace-with-approved-owner")
                .withProperty("app.security.iam.audit.policy-reference", "TODO");

        assertThatThrownBy(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-default")
                .hasMessageContaining("one-time administrator identity")
                .hasMessageContaining("approved owners")
                .hasMessageNotContaining("replace-with-one-time-strong-bootstrap-secret")
                .hasMessageNotContaining("replace-with-distinct-generated-runtime-secret");
    }

    @Test
    void rejectsUnapprovedAuditRetentionWindow() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.security.iam.audit.retention-days", "366");

        assertThatThrownBy(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("between 1 and 365 days");
    }

    @Test
    void rejectsMissingCursorSecretSharedAuditCredentialsAndUngatedExport() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.audit.cursor.hmac-secret", "replace-with-cursor-secret")
                .withProperty("app.audit.query.database.password", "Runtime-Database-Secret-42")
                .withProperty("app.audit.export.enabled", "true")
                .withProperty("app.audit.rollout.export-gate-passed", "false");

        assertThatThrownBy(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cursor HMAC")
                .hasMessageContaining("must be distinct")
                .hasMessageContaining("conditional export gate")
                .hasMessageNotContaining("Runtime-Database-Secret-42");
    }

    @Test
    void acceptsDatabaseAuditExportWithoutEncryptionKeyOrArtifactRoot() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.audit.export.enabled", "true")
                .withProperty("app.audit.rollout.export-gate-passed", "true");

        assertThatCode(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void obsoleteAuditExportEncryptionSettingsCannotReintroduceKeyValidation() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.audit.export.enabled", "true")
                .withProperty("app.audit.rollout.export-gate-passed", "true")
                .withProperty("app.audit.export.encryption-key", "not-base64")
                .withProperty("app.audit.export.artifact-root", "");

        assertThatCode(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsForwardedHeaderProcessingWithoutSanitizingProxyAttestation() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("server.forward-headers-strategy", "framework");

        assertThatThrownBy(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sanitizing boundary proxy");
    }

    @Test
    void rejectsDisabledThrottleAndPlaceholderFingerprintSecret() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("app.security.auth.login-throttle.enabled", "false")
                .withProperty(
                        "app.security.auth.login-throttle.hmac-secret",
                        "local-development-only-login-throttle-hmac-key"
                );

        assertThatThrownBy(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("login throttling must be enabled")
                .hasMessageContaining("Login throttle HMAC secret")
                .hasMessageNotContaining("local-development-only-login-throttle-hmac-key");
    }

    @Test
    void rejectsMissingPushQualityIntegrityBoundary() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty(
                        "app.pushquality.integrity.hmac-secret",
                        ""
                );

        assertThatThrownBy(() -> new PushQualityIntegrityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Push Quality")
                .hasMessageContaining("integrity HMAC")
                .hasMessageNotContaining(
                        "local-development-only-pushquality-integrity-hmac-key"
                );
    }

    @Test
    void rejectsPlaceholderPushQualityIntegrityHmacSecret() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty(
                        "app.pushquality.integrity.hmac-secret",
                        "local-development-only-pushquality-integrity-hmac-key"
                );

        assertThatThrownBy(() -> new PushQualityIntegrityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-placeholder integrity HMAC secret")
                .hasMessageNotContaining(
                        "local-development-only-pushquality-integrity-hmac-key"
                );
    }

    @Test
    void rejectsShortPushQualityIntegrityHmacSecret() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty(
                        "app.pushquality.integrity.hmac-secret",
                        "short-secret"
                );

        assertThatThrownBy(() -> new PushQualityIntegrityStartupValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes")
                .hasMessageNotContaining("short-secret");
    }

    @Test
    void acceptsAValidPushQualityIntegrityHmacSecret() {
        MockEnvironment environment = hardenedEnvironment();

        assertThatCode(() -> new PushQualityIntegrityStartupValidator(environment)
                .afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void acceptsForwardedHeaderProcessingWithSanitizingProxyAttestation() {
        MockEnvironment environment = hardenedEnvironment()
                .withProperty("server.forward-headers-strategy", "framework")
                .withProperty("app.security.deployment.trusted-proxy-forwarded-headers", "true");

        assertThatCode(() -> new ProductionSecurityStartupValidator(environment).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    private ProductionSecurityStartupValidator validator() {
        return new ProductionSecurityStartupValidator(hardenedEnvironment());
    }

    private MockEnvironment hardenedEnvironment() {
        return new MockEnvironment()
                .withProperty("app.security.identity.fixed-principal-enabled", "false")
                .withProperty("app.security.identity.fallback-username", "")
                .withProperty("app.security.identity.fallback-user-id", "")
                .withProperty("app.security.identity.fallback-roles", "")
                .withProperty("app.security.identity.fallback-permissions", "")
                .withProperty("app.security.identity.fallback-project-ids", "")
                .withProperty("app.security.identity.fallback-tenant-ids", "")
                .withProperty("app.security.auth.session-cookie.secure", "true")
                .withProperty("app.security.auth.csrf-cookie.secure", "true")
                .withProperty("app.security.auth.login-throttle.enabled", "true")
                .withProperty(
                        "app.security.auth.login-throttle.hmac-secret",
                        "Production-Login-Throttle-HMAC-Secret-2026-07"
                )
                .withProperty("app.security.iam.bootstrap.fail-on-empty", "true")
                .withProperty("app.security.iam.bootstrap.enabled", "false")
                .withProperty("app.security.iam.recovery.enabled", "false")
                .withProperty("server.error.include-stacktrace", "never")
                .withProperty("management.endpoint.health.show-details", "never")
                .withProperty("springdoc.api-docs.enabled", "false")
                .withProperty("springdoc.swagger-ui.enabled", "false")
                .withProperty("app.security.cors.allowed-origin-patterns", "https://qa.example.test")
                .withProperty("spring.r2dbc.username", "qa_runtime")
                .withProperty("spring.r2dbc.password", "Runtime-Database-Secret-42")
                .withProperty("spring.flyway.user", "qa_migrator")
                .withProperty("spring.flyway.password", "Migration-Database-Secret-73")
                .withProperty("app.audit.query.database.url", "r2dbc:postgresql://db/audit")
                .withProperty("app.audit.query.database.username", "qa_audit_query")
                .withProperty("app.audit.query.database.password", "Audit-Query-Database-Secret-84")
                .withProperty("app.audit.retention.database.url", "r2dbc:postgresql://db/audit")
                .withProperty("app.audit.retention.database.username", "qa_audit_retention_operator")
                .withProperty("app.audit.retention.database.password", "Audit-Retention-Database-Secret-95")
                .withProperty("app.audit.cursor.hmac-secret", "Audit-Cursor-HMAC-Secret-At-Least-32-Bytes")
                .withProperty("app.audit.query.rate-limit.enabled", "true")
                .withProperty("app.audit.export.enabled", "false")
                .withProperty("app.audit.rollout.export-gate-passed", "false")
                .withProperty(
                        "app.pushquality.integrity.hmac-secret",
                        "Production-Push-Quality-Integrity-HMAC-Secret-2026"
                )
                .withProperty("app.security.deployment.expected-replicas", "1")
                .withProperty("server.forward-headers-strategy", "none")
                .withProperty("app.security.deployment.trusted-proxy-forwarded-headers", "false")
                .withProperty(
                        "app.security.integration-encryption.key-file",
                        "/run/secrets/integration-encryption-key"
                )
                .withProperty(
                        "app.integrations.github.webhook-secret-file",
                        "/run/secrets/github-webhook-secret"
                )
                .withProperty(
                        "app.integrations.jira.webhook-secret-file",
                        "/run/secrets/jira-webhook-secret"
                )
                .withProperty("app.security.iam.audit.retention-days", "365")
                .withProperty("app.security.iam.audit.retention-owner", "Security Operations")
                .withProperty("app.security.iam.audit.access-owner", "Platform Operations")
                .withProperty("app.security.iam.audit.pii-owner", "Data Protection Owner")
                .withProperty("app.security.iam.audit.policy-reference", "SEC-IAM-POLICY-2026-07");
    }
}
