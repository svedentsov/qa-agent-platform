package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityAiControlEvidenceV774MigrationContractTest {
    static final String MIGRATION = "V774__Use_authoritative_revision_evidence_for_ai_golden_control.sql";
    static final String AUTHORITY = "V771__Add_ai_operated_per_evaluator_golden_authority.sql";
    static final String ISOLATION = "V773__Require_server_control_isolation_receipts.sql";

    record Correction(String source, String function) { }

    static Stream<Correction> corrections() {
        return Stream.of(
            new Correction(AUTHORITY, "validate_push_quality_golden_ai_control_v771"),
            new Correction(AUTHORITY, "push_quality_golden_record_ai_control_v771"),
            new Correction(ISOLATION, "validate_push_quality_golden_control_isolation_v773"),
            new Correction(ISOLATION, "require_push_quality_golden_ai_control_isolation_v773"),
            new Correction(ISOLATION, "push_quality_golden_ai_control_release_eligible_v771")
        );
    }

    @ParameterizedTest
    @MethodSource("corrections")
    void changesOnlyCurrentRevisionStatusSourceWithoutWeakeningAnyGate(Correction correction) throws Exception {
        String original = function(resource(correction.source()), correction.function());
        String corrected = function(resource(MIGRATION), correction.function());
        assertThat(Pattern.compile("JOIN (?:public\\.)?push_quality_dataset_revisions ")
            .matcher(original).results().count()).isOne();
        String expected = original.replaceFirst("^CREATE(?: OR REPLACE)? FUNCTION", "CREATE OR REPLACE FUNCTION")
            .replace("JOIN public.push_quality_dataset_revisions ",
                "JOIN public.push_evaluator_quality_dataset_revision_evidence ")
            .replace("JOIN push_quality_dataset_revisions ",
                "JOIN push_evaluator_quality_dataset_revision_evidence ");
        assertThat(corrected).isEqualTo(expected);
    }

    @Test
    void isForwardOnlyFunctionReplacementWithoutDataMutationOrPrivilegeChanges() throws Exception {
        String sql = resource(MIGRATION);
        assertThat(Pattern.compile("(?m)^CREATE OR REPLACE FUNCTION ").matcher(sql).results().count())
            .isEqualTo(5);
        assertThat(sql).doesNotContain("ALTER TABLE", "DROP ", "DISABLE TRIGGER", "session_replication_role",
            "UPDATE push_quality_dataset_revisions", "TRUNCATE ", "GRANT ", "REVOKE ", "SECURITY DEFINER");
        assertThat(sql).contains("SET LOCAL lock_timeout = '5s'", "SET LOCAL statement_timeout = '30s'");
    }

    @Test
    void preservesPreRunProofAndTerminalContaminationDenial() throws Exception {
        String sql = resource(MIGRATION);
        assertThat(sql).contains("revision.contamination_status <> 'CONTAMINATED'",
            "control_revision.contamination_status = 'CLEAN'", "revision.contamination_status = 'CLEAN'",
            "run.created_at >= proof.audited_at", "revision.created_at <= NEW.audited_at",
            "publication.evaluator_bindings_json = jsonb_build_array(proof.binding_canonical_json::JSONB)",
            "matched_oracle_count = control.item_count", "grant_row.revoked_at IS NULL");
    }

    private static String function(String sql, String name) {
        var matcher = Pattern.compile("CREATE(?: OR REPLACE)? FUNCTION " + Pattern.quote(name)
            + "\\([\\s\\S]*?\\$\\$;").matcher(sql);
        assertThat(matcher.find()).as("Function %s is present", name).isTrue();
        String result = matcher.group();
        assertThat(matcher.find()).as("Function %s is unique", name).isFalse();
        return result;
    }

    private static String resource(String name) throws Exception {
        try (var stream = PushQualityAiControlEvidenceV774MigrationContractTest.class
            .getResourceAsStream("/db/migration/" + name)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }
}
