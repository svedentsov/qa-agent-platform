package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationIntegrityAuditMigrationContractTest {

    @Test
    void migrationClassifiesAndExcludesUnverifiableHistoricalTruth() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V342__Audit_legacy_orchestration_integrity.sql"
        ));

        assertThat(sql)
                .contains("orchestration_integrity_audit_runs")
                .contains("orchestration_integrity_audit_findings")
                .contains("UNVERIFIABLE_LEGACY_EXECUTION")
                .contains("UNRESOLVABLE_LEGACY_ARTIFACT")
                .contains("UNVERIFIABLE_LEGACY_EVIDENCE")
                .contains("excluded_from_execution_metrics")
                .contains("excluded_from_learning")
                .contains("prevent_orchestration_integrity_audit_mutation")
                .contains("orchestration_integrity_audit_report");
    }
}
