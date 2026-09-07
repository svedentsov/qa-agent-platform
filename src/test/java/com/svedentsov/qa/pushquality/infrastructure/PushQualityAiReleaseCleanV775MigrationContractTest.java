package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityAiReleaseCleanV775MigrationContractTest {
    private static final String MIGRATION = "V775__Require_current_clean_ai_release_at_approval_and_manifest.sql";
    private static final String PREVIOUS = "V774__Use_authoritative_revision_evidence_for_ai_golden_control.sql";

    @Test
    void addsOnlyExactCurrentReleaseEvidenceToExistingAiEligibility() throws Exception {
        String name = "push_quality_golden_ai_control_release_eligible_v771";
        String previous = function(resource(PREVIOUS), name);
        String current = function(resource(MIGRATION), name);
        String release = """
                    JOIN push_evaluator_quality_dataset_revision_evidence release_revision
                      ON release_revision.id = candidate.revision_id AND release_revision.project_id = candidate.project_id
                     AND release_revision.dataset_id = candidate.dataset_id
                     AND release_revision.content_sha256 = candidate.revision_content_hash
                     AND release_revision.purpose = 'HELD_OUT' AND release_revision.contamination_status = 'CLEAN'
            """;
        assertThat(current).isEqualTo(previous.replace("        JOIN push_quality_golden_dataset_participants lead",
            release + "        JOIN push_quality_golden_dataset_participants lead"));
    }

    @Test
    void rechecksExactAiEntriesAtManifestCommitWithoutChangingLegacyRules() throws Exception {
        String sql = resource(MIGRATION);
        String guard = function(sql, "validate_push_quality_golden_manifest_current_ai_evidence_v775");
        assertThat(guard).contains("entry.authority_model = 'AI_OPERATED'",
            "entry.manifest_id = NEW.id AND entry.project_id = NEW.project_id",
            "entry.program_id = NEW.program_id", "decision.verdict = 'APPROVED'",
            "candidate.revision_id = entry.revision_id", "control.control_hash = entry.control_evidence_hash",
            "push_quality_golden_ai_control_release_eligible_v771(candidate.id, decision.qa_lead_user_id)");
        assertThat(guard).doesNotContain("HUMAN_INDEPENDENT");
        assertThat(sql).contains("AFTER INSERT ON push_quality_golden_manifests\n    DEFERRABLE INITIALLY DEFERRED",
            "REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_manifest_current_ai_evidence_v775() FROM PUBLIC;");
    }

    @Test
    void isForwardAdditiveWithoutEvidenceMutationOrBypass() throws Exception {
        String sql = resource(MIGRATION);
        assertThat(sql).contains("SET LOCAL lock_timeout = '5s'", "SET LOCAL statement_timeout = '30s'");
        assertThat(sql).doesNotContain("DROP ", "DISABLE TRIGGER", "session_replication_role", "SECURITY DEFINER",
            "UPDATE push_quality_", "DELETE FROM ", "TRUNCATE ", "ALTER TABLE");
    }

    private static String function(String sql, String name) {
        var matcher = Pattern.compile("CREATE(?: OR REPLACE)? FUNCTION " + Pattern.quote(name)
            + "\\([\\s\\S]*?\\$\\$;").matcher(sql);
        assertThat(matcher.find()).as("Function %s exists", name).isTrue();
        String result = matcher.group();
        assertThat(matcher.find()).as("Function %s is unique", name).isFalse();
        return result;
    }

    private static String resource(String name) throws Exception {
        try (var stream = PushQualityAiReleaseCleanV775MigrationContractTest.class.getResourceAsStream("/db/migration/" + name)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }
}
