package com.svedentsov.qa.orchestration.journal;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class TurnJournalMigrationContractTest {

    @Test
    void migrationDefinesCanonicalGaplessTerminalRetentionAndV1CompatibilityContracts() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V346__Create_canonical_turn_journal.sql"));

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS turn_journal_heads")
                .contains("CREATE TABLE IF NOT EXISTS turn_journal_events")
                .contains("CREATE TABLE IF NOT EXISTS turn_journal_cursor_tombstones")
                .contains("CREATE TABLE IF NOT EXISTS turn_journal_event_cursor_tombstones")
                .contains("CREATE TABLE IF NOT EXISTS turn_journal_legacy_v1_backfill")
                .contains("TURN_ACCEPTED", "RUN_STARTED", "CHECKPOINT_COMMITTED")
                .contains("RECOVERY_ACTION_REQUIRED", "ASSISTANT_COMMITTED", "TURN_TERMINAL")
                .contains("PENDING_APPROVAL", "RESUME_PENDING")
                .contains("uq_turn_journal_single_terminal")
                .contains("validate_turn_journal_sequence_checkpoint")
                .contains("validate_turn_journal_head_checkpoint")
                .contains("canonical turn journal events are append-only")
                .contains("retention requires a resolved terminal and fully projected turn journal")
                .contains("payload_hash")
                .contains("causation_native_event_id", "source_native_event_id")
                .contains("visibility IN ('PUBLIC', 'INTERNAL')")
                .contains("uq_turn_journal_source_native_event")
                .contains("bridge_agent_runtime_native_event")
                .contains("trg_bridge_agent_runtime_native_event")
                .contains("legacyApproximate")
                .contains("DROP TRIGGER IF EXISTS trg_enqueue_user_turn_accepted_projection")
                .contains("DROP TRIGGER IF EXISTS trg_enqueue_assistant_message_committed_projection")
                .contains("DROP TRIGGER IF EXISTS trg_enqueue_assistant_turn_committed_projection")
                .contains("trg_enqueue_canonical_turn_journal_projection")
                .contains("reconcile_fully_projected_turn_journal")
                .contains("conversation-message-index-v1")
                .contains("conversation-trajectory-v1")
                .contains("LEGACY_CANONICAL_JOURNAL_UNAVAILABLE")
                .contains("Pre-V346 assistant projection has no provable canonical journal event");
        assertThat(sql)
                .contains("'SKIPPED'", "'BLOCKED'", "'TIMED_OUT'", "'CONTROLLED_STOP'",
                        "'PROVIDER_ERROR'", "'BUDGET_EXHAUSTED'");
    }

    @Test
    void regenerationMigrationAcceptsOnlyTheExactDeclaredForkPoint() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V382__Allow_canonical_journal_for_regenerated_chat_branch.sql"));

        assertThat(sql)
                .contains("branch.branch_kind = 'FORK'")
                .contains("branch.fork_point_turn_id = NEW.turn_id")
                .contains("accepted_turn IS DISTINCT FROM NEW.turn_id")
                .contains("turn journal requires one exact accepted USER turn or its exact regeneration fork");
    }

    @Test
    void regenerationProjectionReusesTheVerifiedOriginalUserProjection() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V383__Reuse_user_projection_for_regenerated_chat_branch.sql"));

        assertThat(sql)
                .contains("regeneration_fork")
                .contains("branch.fork_point_turn_id = NEW.turn_id")
                .contains("projection.branch_id = accepted_user_branch")
                .contains("regeneration requires the canonical projection of its inherited USER turn");
    }
}
