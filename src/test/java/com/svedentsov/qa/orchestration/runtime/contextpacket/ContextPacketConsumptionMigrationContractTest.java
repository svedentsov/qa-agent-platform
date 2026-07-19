package com.svedentsov.qa.orchestration.runtime.contextpacket;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ContextPacketConsumptionMigrationContractTest {

    @Test
    void v355DefinesAtomicDatabaseClockedAppendOnlyExactClaim() throws IOException {
        String sql;
        try (var stream = getClass().getResourceAsStream(
                "/db/migration/V355__Protect_context_packet_consumption.sql")) {
            assertThat(stream).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_context_packet_consumptions")
                .contains("packet_id       UUID PRIMARY KEY")
                .contains("CREATE OR REPLACE FUNCTION claim_agent_context_packet_consumption")
                .contains("pg_advisory_xact_lock")
                .contains("clock_timestamp()")
                .contains("p_issued_at > database_now + INTERVAL '30 seconds'")
                .contains("existing.packet_digest = p_packet_digest")
                .contains("existing.consumer_id = p_consumer_id")
                .contains("existing.handle_id = p_handle_id")
                .contains("existing.operation = p_operation")
                .contains("USING ERRCODE = '23505'")
                .contains("trg_reject_agent_context_packet_consumption_update")
                .contains("trg_reject_agent_context_packet_consumption_delete")
                .doesNotContain("ON CONFLICT DO UPDATE");
    }
}
