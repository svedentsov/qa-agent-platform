package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CanaryRecoveryMigrationContractTest {

    @Test
    void migrationStoresExactCommandsClaimsRecoveryAndKeepsEvidenceAppendOnly() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V378__Persist_canary_execution_and_recovery.sql"));

        assertTrue(sql.contains("agent_improvement_canary_rollback_commands"));
        assertTrue(sql.contains("command_json"));
        assertTrue(sql.contains("document_hash = encode(digest"));
        assertTrue(sql.contains("claim_pending_agent_improvement_canary_rollbacks"));
        assertTrue(sql.contains("FOR UPDATE SKIP LOCKED"));
        assertTrue(sql.contains("agent_improvement_canary_rollback_recovery_claims"));
        assertTrue(sql.contains("ensure_skill_runtime_candidate_version"));
        assertTrue(sql.contains("current_version <> p_baseline_version_id"));
        assertTrue(sql.contains("agent_improvement_canary_skill_executions"));
        assertTrue(sql.contains("append_agent_improvement_canary_skill_execution"));
        assertTrue(sql.contains("baseline_skill_version_id <> candidate_skill_version_id"));
        assertTrue(sql.contains("selected_version_ref"));
        assertTrue(sql.contains("outcome_json::JSONB ->> 'selectedVersionRef'"));
        assertTrue(sql.contains("Canary rollback recovery evidence is append-only"));
    }

    @Test
    void repairMigrationUsesUnambiguousRecoveryClaimTimestamp() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V410__Fix_canary_rollback_recovery_claim.sql"));

        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION claim_pending_agent_improvement_canary_rollbacks"));
        assertTrue(sql.contains("v_claimed_at TIMESTAMP WITH TIME ZONE"));
        assertTrue(sql.contains("claim_record.lease_until > v_claimed_at"));
        assertTrue(sql.contains("v_claimed_at + make_interval"));
        assertFalse(sql.contains("claim.lease_until > claimed_at"));
    }
}
