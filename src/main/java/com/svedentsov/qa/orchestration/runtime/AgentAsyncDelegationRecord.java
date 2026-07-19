package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * R2DBC-запись долговременного дескриптора фоновой дочерней делегации.
 *
 * <p>Запись хранит только безопасный снимок аудита: идентификаторы, статус, предпросмотр и
 * область сессии. Сырой промпт и произвольные метаданные не сохраняются, чтобы восстановление после
 * рестарта не превращалось в новый канал утечки данных.</p>
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_async_delegations")
public class AgentAsyncDelegationRecord {

    @Id
    @Column("handle_id")
    private UUID handleId;

    @Column("parent_execution_id")
    private UUID parentExecutionId;

    @Column("child_execution_id")
    private UUID childExecutionId;

    @Column("session_id")
    private UUID sessionId;

    @Column("target")
    private String target;

    @Column("subtask_preview")
    private String subtaskPreview;

    @Column("status")
    private String status;

    @Column("result_summary_preview")
    private String resultSummaryPreview;

    @Column("failure_reason")
    private String failureReason;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("context_packet_json")
    private String contextPacketJson;

    @Column("context_packet_digest")
    private String contextPacketDigest;

    @Column("context_packet_key_id")
    private String contextPacketKeyId;

    @Column("context_packet_expires_at")
    private OffsetDateTime contextPacketExpiresAt;

    @Column("context_packet_schema_version")
    private String contextPacketSchemaVersion;

    static AgentAsyncDelegationRecord from(AgentAsyncDelegationRegistry.Entry entry) {
        if (entry == null) {
            return null;
        }
        AgentDurableContextPacketSnapshot packet = AgentDurableContextPacketSnapshot.from(
            entry.metadata().get(AgentDurableContextPacketSnapshot.METADATA_KEY)
        );
        AgentAsyncDelegationRecordBuilder builder = AgentAsyncDelegationRecord.builder()
            .handleId(entry.handleId())
            .parentExecutionId(entry.parentExecutionId())
            .childExecutionId(entry.childExecutionId())
            .sessionId(AgentAsyncDelegationMetadata.from(entry.metadata()).sessionId())
            .target(entry.target())
            .subtaskPreview(entry.subtaskPreview())
            .status(entry.status() == null ? AgentAsyncDelegationRegistry.Status.FAILED.name() : entry.status().name())
            .resultSummaryPreview(entry.resultSummaryPreview())
            .failureReason(entry.failureReason())
            .createdAt(toOffsetDateTime(entry.createdAt()))
            .updatedAt(toOffsetDateTime(entry.updatedAt()));
        if (packet != null) {
            builder.contextPacketJson(packet.canonicalJson())
                .contextPacketDigest(packet.digest())
                .contextPacketKeyId(packet.keyId())
                .contextPacketExpiresAt(toOffsetDateTime(packet.expiresAt()))
                .contextPacketSchemaVersion(packet.schemaVersion());
        }
        return builder.build();
    }

    AgentAsyncDelegationRegistry.Entry toEntry(Instant fallbackTimestamp) {
        Instant fallback = Objects.requireNonNull(fallbackTimestamp, "fallbackTimestamp");
        Map<String, Object> metadata = new LinkedHashMap<>(
            AgentAsyncDelegationMetadata.durableAudit(sessionId).toMap()
        );
        AgentDurableContextPacketSnapshot packet = durableContextPacket();
        if (packet != null) {
            metadata.put(AgentDurableContextPacketSnapshot.METADATA_KEY, packet);
        }
        return new AgentAsyncDelegationRegistry.Entry(
            handleId,
            parentExecutionId,
            childExecutionId,
            target,
            subtaskPreview,
            status(status),
            createdAt == null ? fallback : createdAt.toInstant(),
            updatedAt == null ? fallback : updatedAt.toInstant(),
            metadata,
            resultSummaryPreview == null ? "" : resultSummaryPreview,
            failureReason == null ? "" : failureReason
        );
    }

    AgentDurableContextPacketSnapshot durableContextPacket() {
        if (contextPacketJson == null
            || contextPacketDigest == null
            || contextPacketKeyId == null
            || contextPacketExpiresAt == null
            || contextPacketSchemaVersion == null) {
            return null;
        }
        return new AgentDurableContextPacketSnapshot(
            contextPacketJson,
            contextPacketDigest,
            contextPacketKeyId,
            contextPacketSchemaVersion,
            contextPacketExpiresAt.toInstant()
        );
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return OffsetDateTime.ofInstant(Objects.requireNonNull(instant, "instant"), ZoneOffset.UTC);
    }

    private static AgentAsyncDelegationRegistry.Status status(String value) {
        if (value == null || value.isBlank()) {
            return AgentAsyncDelegationRegistry.Status.FAILED;
        }
        try {
            return AgentAsyncDelegationRegistry.Status.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return AgentAsyncDelegationRegistry.Status.FAILED;
        }
    }
}
