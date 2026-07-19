package com.svedentsov.qa.audit.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditExportSerializerTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @Test
    void csvUsesStableHeadersAndNeutralizesFormulaInjectionWithoutDroppingCrLfData() throws Exception {
        AuditExportSerializer serializer = new AuditExportSerializer(MAPPER);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicInteger pages = new AtomicInteger();

        AuditExportArtifactStore.ContentSummary summary = serializer.write(
                output, job(AuditExportFormat.CSV), 100, 10, 100_000,
                (after, id, size) -> pages.getAndIncrement() == 0 ? List.of(event()) : List.of()
        );

        String csv = output.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\"export_schema_version\",\"export_timezone\",\"event_id\"");
        assertThat(csv).contains("\"'=SUM(1,1)\"");
        assertThat(csv).contains("\"'@target\r\ncontinued\"");
        assertThat(csv).doesNotContain("PRIVATE_PROMPT", "password", "downloadToken");
        assertThat(summary.rowCount()).isEqualTo(1);
        assertThat(summary.byteCount()).isEqualTo(output.size());
    }

    @Test
    void jsonHasVersionedEnvelopeAndOnlySafeListProjection() throws Exception {
        AuditExportSerializer serializer = new AuditExportSerializer(MAPPER);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicInteger pages = new AtomicInteger();

        serializer.write(output, job(AuditExportFormat.JSON), 100, 10, 100_000,
                (after, id, size) -> pages.getAndIncrement() == 0 ? List.of(event()) : List.of());

        JsonNode json = MAPPER.readTree(output.toByteArray());
        assertThat(json.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(json.path("snapshotAt").asText()).isEqualTo(NOW.toString());
        assertThat(json.path("timezone").asText()).isEqualTo("UTC");
        assertThat(json.path("rowCount").asInt()).isEqualTo(1);
        assertThat(json.path("items").get(0).has("changes")).isFalse();
        assertThat(json.path("items").get(0).has("metadata")).isFalse();
        assertThat(output.toString(java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("PRIVATE_PROMPT", "downloadToken", "artifactRef");
    }

    @Test
    void hardByteLimitAbortsGeneration() {
        AuditExportSerializer serializer = new AuditExportSerializer(MAPPER);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> serializer.write(
                output, job(AuditExportFormat.CSV), 100, 10, 32,
                (after, id, size) -> List.of(event())
        )).isInstanceOf(AuditExportSerializer.ExportLimitException.class);
    }

    private static AuditExportJob job(AuditExportFormat format) {
        AuditAuthorizedScope scope = AuditAuthorizedScope.instanceAdmin("admin-id", List.of("AUDIT_EXPORT"));
        AuditQueryFilter filter = AuditQueryFilter.parse(Map.of(
                "from", List.of(NOW.minusSeconds(3600).toString()),
                "to", List.of(NOW.plusSeconds(1).toString())
        ), NOW);
        return new AuditExportJob(
                UUID.fromString("10000000-0000-0000-0000-000000000001"), "admin-id", scope,
                "a".repeat(64), filter, "b".repeat(64), NOW, format, "UTC",
                AuditExportStatus.PROCESSING, 0, 0, null, null, "c".repeat(64), 0, null,
                NOW, NOW, null, NOW.plusSeconds(900)
        );
    }

    private static AuditQueryEvent event() {
        return new AuditQueryEvent(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                "auth.login.failed", (short) 1, "SECURITY_ACCESS",
                NOW.minusSeconds(3), NOW.minusSeconds(2), NOW.minusSeconds(1),
                "test", "failed", "FAILURE", "WARNING", "audit.auth.login.failed",
                "INVALID_CREDENTIALS", null,
                "HUMAN", "user-id", "=SUM(1,1)",
                null, null, null, null, null, null,
                "USER", "target-id", "@target\r\ncontinued",
                null, null, "INSTANCE", null,
                "request-id", "correlation-id", null, null,
                null, null, null, null, null, null, null,
                "auth-session", "login_attempt", "source-id", 0,
                "NATIVE", "SENSITIVE", "REDACTED", "SECURITY_ACCESS",
                JsonNodeFactory.instance.arrayNode(), JsonNodeFactory.instance.objectNode()
        );
    }
}
