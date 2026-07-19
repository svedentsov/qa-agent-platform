package com.svedentsov.qa.audit.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AuditDefaultConfigurationContractTest {

    @Test
    void environmentOverridesResolveThroughCanonicalAuditProperties() throws Exception {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("APP_AUDIT_QUERY_TIMEOUT", "PT7S")
                .withProperty("APP_AUDIT_QUERY_RATE_LIMIT_MAX_SUBJECTS", "12000")
                .withProperty("APP_AUDIT_CURSOR_HMAC_SECRET", "runtime-cursor-secret")
                .withProperty("APP_DB_AUDIT_QUERY_USERNAME", "qa_audit_query");
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.audit.query.timeout")).isEqualTo("PT7S");
        assertThat(environment.getProperty("app.audit.query.rate-limit.max-subjects")).isEqualTo("12000");
        assertThat(environment.getProperty("app.audit.cursor.hmac-secret")).isEqualTo("runtime-cursor-secret");
        assertThat(environment.getProperty("app.audit.query.database.username")).isEqualTo("qa_audit_query");
        assertThat(environment.getProperty("app.audit.query.rate-limit.enabled")).isEqualTo("true");
        assertThat(environment.getProperty("app.audit.query.rate-limit.capacity")).isEqualTo("120");
        assertThat(environment.getProperty("app.audit.export.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("app.security.iam.audit.retention-days")).isEqualTo("365");
    }

    @Test
    void applicationOwnsDefaultsWhileComposeLayersKeepOnlyDeploymentInputs() throws Exception {
        String application = read("src/main/resources/application.yml");
        String baseCompose = read("docker-compose.yml");
        String productionCompose = read("docker-compose.production.yml");
        String environmentExample = read(".env.example");

        assertThat(application)
                .contains("enabled: ${APP_AUDIT_UI_ENABLED:true}")
                .contains("phase: ${APP_AUDIT_ROLLOUT_PHASE:ADMIN_PREVIEW}")
                .contains("read-gate-passed: ${APP_AUDIT_READ_GATE_PASSED:true}")
                .contains("${APP_AUDIT_CHANGE_REFERENCE:PRODUCT-DEFAULT-AUDIT-UI}")
                .contains("max-subjects: ${APP_AUDIT_QUERY_RATE_LIMIT_MAX_SUBJECTS:10000}")
                .contains("retention-days: ${APP_SECURITY_IAM_AUDIT_RETENTION_DAYS:365}");
        assertThat(baseCompose)
                .contains("APP_DB_AUDIT_QUERY_USERNAME=qa_audit_query")
                .contains("APP_DB_AUDIT_RETENTION_USERNAME=qa_audit_retention_operator")
                .contains("APP_AUDIT_CURSOR_HMAC_SECRET=${APP_AUDIT_CURSOR_HMAC_SECRET:?")
                .contains("APP_AUDIT_EXPORT_ARTIFACT_ROOT=/app/audit-exports")
                .doesNotContain(
                        "APP_AUDIT_UI_ENABLED=",
                        "APP_AUDIT_CURSOR_TTL=",
                        "APP_AUDIT_QUERY_RATE_LIMIT_CAPACITY=",
                        "APP_SECURITY_IAM_AUDIT_RETENTION_DAYS=",
                        "SPRING_PROFILES_ACTIVE="
                );
        assertThat(productionCompose)
                .contains("SPRING_PROFILES_ACTIVE=production")
                .contains("APP_SECURITY_IAM_AUDIT_RETENTION_OWNER=${APP_SECURITY_IAM_AUDIT_RETENTION_OWNER:?")
                .contains("APP_SECURITY_IAM_AUDIT_POLICY_REFERENCE=${APP_SECURITY_IAM_AUDIT_POLICY_REFERENCE:?")
                .doesNotContain(
                        "APP_AUDIT_CURSOR_TTL=",
                        "APP_AUDIT_QUERY_RATE_LIMIT_CAPACITY=",
                        "APP_SECURITY_IAM_AUDIT_RETENTION_DAYS="
                );
        assertThat(environmentExample)
                .contains("APP_AUDIT_CURSOR_HMAC_SECRET=")
                .contains("APP_SECURITY_IAM_AUDIT_RETENTION_OWNER=")
                .doesNotContain(
                        "APP_AUDIT_CURSOR_TTL=",
                        "APP_AUDIT_QUERY_RATE_LIMIT_CAPACITY=",
                        "APP_SECURITY_IAM_AUDIT_RETENTION_DAYS="
                );
    }

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
