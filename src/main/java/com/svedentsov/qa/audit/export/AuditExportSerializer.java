package com.svedentsov.qa.audit.export;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import org.springframework.stereotype.Component;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

@Component
public final class AuditExportSerializer {

    public static final int EXPORT_SCHEMA_VERSION = 1;

    private static final List<String> CSV_HEADERS = List.of(
            "export_schema_version", "export_timezone", "event_id", "event_type", "event_schema_version",
            "category", "occurred_at", "observed_at", "recorded_at", "environment", "action",
            "outcome", "severity", "summary_code", "reason_code", "diagnostic_ref",
            "actor_type", "actor_id", "actor_display_snapshot",
            "initiator_type", "initiator_id", "initiator_display_snapshot",
            "parent_actor_type", "parent_actor_id", "parent_actor_display_snapshot",
            "target_type", "target_id", "target_display_snapshot",
            "scope_type", "scope_id", "tenant_id", "project_id",
            "request_id", "correlation_id", "causation_event_id", "trace_id",
            "session_id", "task_id", "run_id", "execution_id", "workspace_id", "tool_call_id", "parent_run_id",
            "source_system", "source_record_type", "source_record_id", "source_sequence", "provenance",
            "data_classification", "redaction_status", "retention_class"
    );

    private final ObjectMapper objectMapper;

    public AuditExportSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public AuditExportArtifactStore.ContentSummary write(
            OutputStream output,
            AuditExportJob job,
            int pageSize,
            int maxRows,
            long maxBytes,
            PageFetcher fetcher
    ) throws Exception {
        CountingBoundedOutputStream bounded = new CountingBoundedOutputStream(output, maxBytes);
        int rows = job.format() == AuditExportFormat.CSV
                ? writeCsv(bounded, job, pageSize, maxRows, fetcher)
                : writeJson(bounded, job, pageSize, maxRows, fetcher);
        bounded.flush();
        return new AuditExportArtifactStore.ContentSummary(rows, bounded.count());
    }

    public static String neutralizeCsvFormula(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return switch (value.charAt(0)) {
            case '=', '+', '-', '@' -> "'" + value;
            default -> value;
        };
    }

    private int writeCsv(
            OutputStream output,
            AuditExportJob job,
            int pageSize,
            int maxRows,
            PageFetcher fetcher
    ) throws Exception {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        writeCsvRow(writer, CSV_HEADERS);
        int count = iterate(job, pageSize, maxRows, fetcher, event -> writeCsvRow(writer, csvRow(job, event)));
        writer.flush();
        return count;
    }

    private int writeJson(
            OutputStream output,
            AuditExportJob job,
            int pageSize,
            int maxRows,
            PageFetcher fetcher
    ) throws Exception {
        JsonGenerator json = objectMapper.getFactory().createGenerator(output);
        json.writeStartObject();
        json.writeNumberField("schemaVersion", EXPORT_SCHEMA_VERSION);
        json.writeStringField("snapshotAt", job.snapshotAt().toString());
        json.writeStringField("timezone", job.timezone());
        json.writeStringField("filterHash", job.filterHash());
        json.writeStringField("scopeHash", job.scopeHash());
        json.writeArrayFieldStart("items");
        int count = iterate(job, pageSize, maxRows, fetcher,
                event -> objectMapper.writeValue(json, AuditApiDtos.listItem(event)));
        json.writeEndArray();
        json.writeNumberField("rowCount", count);
        json.writeEndObject();
        json.flush();
        return count;
    }

    private int iterate(
            AuditExportJob job,
            int pageSize,
            int maxRows,
            PageFetcher fetcher,
            RowWriter writer
    ) throws Exception {
        Instant afterOccurredAt = null;
        java.util.UUID afterEventId = null;
        int count = 0;
        while (true) {
            List<AuditQueryEvent> page = fetcher.fetch(afterOccurredAt, afterEventId, pageSize);
            if (page == null || page.isEmpty()) {
                return count;
            }
            for (AuditQueryEvent event : page) {
                if (count >= maxRows) {
                    throw new ExportLimitException();
                }
                writer.write(event);
                count++;
            }
            AuditQueryEvent last = page.getLast();
            afterOccurredAt = last.occurredAt();
            afterEventId = last.eventId();
            if (page.size() < pageSize) {
                return count;
            }
        }
    }

    private List<String> csvRow(AuditExportJob job, AuditQueryEvent e) {
        ZoneId zone = ZoneId.of(job.timezone());
        return List.of(
                Integer.toString(EXPORT_SCHEMA_VERSION), job.timezone(), string(e.eventId()), e.eventType(),
                Short.toString(e.schemaVersion()), e.category(), time(e.occurredAt(), zone), time(e.observedAt(), zone),
                time(e.recordedAt(), zone), e.environment(), e.action(), e.outcome(), e.severity(), e.summaryCode(),
                string(e.reasonCode()), string(e.diagnosticRef()), e.actorType(), e.actorId(),
                string(e.actorDisplaySnapshot()), string(e.initiatorType()), string(e.initiatorId()),
                string(e.initiatorDisplaySnapshot()), string(e.parentActorType()), string(e.parentActorId()),
                string(e.parentActorDisplaySnapshot()), string(e.targetType()), string(e.targetId()),
                string(e.targetDisplaySnapshot()), e.resourceScopeType(), string(e.resourceScopeId()),
                string(e.tenantId()), string(e.projectId()), string(e.requestId()), string(e.correlationId()),
                string(e.causationEventId()), string(e.traceId()), string(e.sessionId()), string(e.taskId()),
                string(e.runId()), string(e.executionId()), string(e.workspaceId()), string(e.toolCallId()),
                string(e.parentRunId()), e.sourceSystem(), e.sourceRecordType(), e.sourceRecordId(),
                Long.toString(e.sourceSequence()), e.provenance(), e.dataClassification(), e.redactionStatus(),
                e.retentionClass()
        );
    }

    private static void writeCsvRow(BufferedWriter writer, List<String> values) throws IOException {
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                writer.write(',');
            }
            String safe = neutralizeCsvFormula(values.get(index));
            if (safe == null) {
                safe = "";
            }
            writer.write('"');
            writer.write(safe.replace("\"", "\"\""));
            writer.write('"');
        }
        writer.write("\r\n");
    }

    private static String time(Instant value, ZoneId zone) {
        return value == null ? "" : ZonedDateTime.ofInstant(value, zone).toOffsetDateTime().toString();
    }

    private static String string(Object value) {
        return value == null ? "" : value.toString();
    }

    @FunctionalInterface
    public interface PageFetcher {
        List<AuditQueryEvent> fetch(Instant afterOccurredAt, java.util.UUID afterEventId, int pageSize) throws Exception;
    }

    @FunctionalInterface
    private interface RowWriter {
        void write(AuditQueryEvent event) throws Exception;
    }

    public static final class ExportLimitException extends IOException {
        public ExportLimitException() {
            super("Audit export size limit exceeded");
        }
    }

    private static final class CountingBoundedOutputStream extends OutputStream {
        private final OutputStream delegate;
        private final long maximum;
        private long count;

        private CountingBoundedOutputStream(OutputStream delegate, long maximum) {
            this.delegate = delegate;
            this.maximum = maximum;
        }

        @Override
        public void write(int value) throws IOException {
            require(1);
            delegate.write(value);
            count++;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            require(length);
            delegate.write(bytes, offset, length);
            count += length;
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        private void require(int additional) throws ExportLimitException {
            if (additional < 0 || count + additional > maximum) {
                throw new ExportLimitException();
            }
        }

        private long count() {
            return count;
        }
    }
}
