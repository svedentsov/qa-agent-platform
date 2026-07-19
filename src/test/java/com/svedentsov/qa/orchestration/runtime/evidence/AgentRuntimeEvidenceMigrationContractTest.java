package com.svedentsov.qa.orchestration.runtime.evidence;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeEvidenceMigrationContractTest {

    @Test
    void definesPinnedAppendOnlyEvidenceAndDurableCitationContracts() throws IOException {
        String sql = resource("/db/migration/V325__Create_agent_runtime_evidence_ledger.sql");
        String citationHardening = resource(
                "/db/migration/V329__Harden_agent_runtime_citation_chat_lineage.sql"
        );

        assertThat(sql)
                .contains("FOREIGN KEY (source_id, version_id)")
                .contains("UNIQUE (run_id, tool_call_id, source_id, version_id, chunk_id, excerpt_hash)")
                .contains("chk_agent_runtime_evidence_chat_coordinates")
                .contains("chk_agent_runtime_evidence_distinct_coordinates")
                .contains("acl_decision = 'ALLOWED'")
                .contains("registered_status <> 'READY'")
                .contains("evidence content hash does not match immutable source version")
                .contains("evidence excerpt hash does not match excerpt bytes")
                .contains("evidence turn must be an accepted USER message in the same chat session")
                .contains("BEFORE UPDATE OR DELETE ON agent_runtime_evidence")
                .contains("citation target must be an assistant message")
                .contains("citation evidence belongs to another chat session");

        assertThat(citationHardening)
                .contains("CREATE OR REPLACE FUNCTION validate_agent_runtime_citation_link()")
                .contains("message.parent_id")
                .contains("evidence.branch_id")
                .contains("citation evidence must have complete chat coordinates")
                .contains("evidence_turn_id IS DISTINCT FROM message_parent_id")
                .contains("citation evidence belongs to another accepted chat turn");
    }

    private String resource(String path) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
