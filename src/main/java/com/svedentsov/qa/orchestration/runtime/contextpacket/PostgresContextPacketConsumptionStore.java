package com.svedentsov.qa.orchestration.runtime.contextpacket;

import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Calls the V355 atomic database function; no JVM clock or read-before-write race is involved. */
@Component
final class PostgresContextPacketConsumptionStore implements ContextPacketConsumptionPort {

    private final DatabaseClient databaseClient;

    PostgresContextPacketConsumptionStore(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<Void> claim(ContextPacketConsumptionClaim claim) {
        ContextPacketConsumptionClaim value = Objects.requireNonNull(claim, "claim");
        return databaseClient.sql("""
                        SELECT claimed_new
                        FROM claim_agent_context_packet_consumption(
                            :packetId, :packetDigest, :keyId, :schemaVersion, :purpose,
                            :consumerType, :consumerId, :handleId, :operation, :issuedAt, :expiresAt
                        )
                        """)
                .bind("packetId", value.packetId())
                .bind("packetDigest", value.packetDigest())
                .bind("keyId", value.keyId())
                .bind("schemaVersion", value.schemaVersion())
                .bind("purpose", value.purpose())
                .bind("consumerType", value.consumerType())
                .bind("consumerId", value.consumerId())
                .bind("handleId", value.handleId())
                .bind("operation", value.operation())
                .bind("issuedAt", value.issuedAt())
                .bind("expiresAt", value.expiresAt())
                .map((row, metadata) -> row.get("claimed_new", Boolean.class))
                .one()
                .switchIfEmpty(Mono.error(new AgentContextPacketException(
                        AgentContextPacketFailureCode.CONTEXT_PACKET_REPLAY_PROTECTION_UNAVAILABLE,
                        "ContextPacket consumption claim returned no receipt")))
                .then()
                .onErrorMap(this::mapFailure);
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof AgentContextPacketException) {
            return error;
        }
        String sqlState = sqlState(error);
        if ("23505".equals(sqlState)) {
            return new AgentContextPacketException(
                    AgentContextPacketFailureCode.CONTEXT_PACKET_REPLAY_DETECTED,
                    "ContextPacket is already bound to another consumer, handle, or operation",
                    error
            );
        }
        if ("22023".equals(sqlState)) {
            return new AgentContextPacketException(
                    AgentContextPacketFailureCode.CONTEXT_PACKET_EXPIRED,
                    "ContextPacket expired according to the database clock",
                    error
            );
        }
        return new AgentContextPacketException(
                AgentContextPacketFailureCode.CONTEXT_PACKET_REPLAY_PROTECTION_UNAVAILABLE,
                "ContextPacket durable consumption receipt is unavailable",
                error
        );
    }

    private String sqlState(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof R2dbcException database && database.getSqlState() != null) {
                return database.getSqlState();
            }
            current = current.getCause();
        }
        return null;
    }
}
