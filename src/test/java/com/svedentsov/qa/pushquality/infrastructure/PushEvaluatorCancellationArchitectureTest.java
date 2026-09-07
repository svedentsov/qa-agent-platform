package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTestCancellationPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestWorkPort;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushEvaluatorCancellationArchitectureTest {
    @Test void cancellationAcceptsOnlyAnInternalLeaseAndHasNoInputModelOrOracleDependency() {
        assertThat(PushEvaluatorTestCancellationPort.class.getDeclaredMethods()).hasSize(1);
        assertThat(PushEvaluatorTestCancellationPort.class.getDeclaredMethods()[0].getParameterTypes())
            .containsExactly(PushEvaluatorTestWorkPort.Lease.class);
        assertThat(Arrays.stream(PostgresPushEvaluatorTestCancellationRepository.class.getDeclaredFields()).map(field->field.getType().getSimpleName()))
            .contains("PushSemanticStageAttemptPort","PushEvaluatorUsageAttributionPort","SemanticBudgetLedgerPort","PushEvaluatorTestWorkPort")
            .doesNotContain("PushSemanticAgentInvoker","PushSemanticBatchReadPort","PushSemanticStageResultReadPort",
                "PushArtifactStorePort","PushSemanticPrivateArtifactPort","PushDatasetPort","PushProjectDictionaryPort",
                "PushGlobalEvaluatorPort","PushSemanticOllamaCapabilityProbe","PushEvaluatorTestDependencyResolver");
    }

    @Test void lateAccountingProjectionContainsNoPayloadOrNewExecutionAuthority() throws Exception {
        String migration=Files.readString(Path.of("src/main/resources/db/migration/V784__Reconcile_source_independent_diagnostic_cancellation.sql"));
        String view=migration.substring(migration.indexOf("CREATE VIEW"),migration.indexOf("REVOKE ALL ON push_evaluator_test_pending"));
        assertThat(view).contains("diagnostic.status IN ('CANCEL_REQUESTED','CANCELLED')","exchange.token_usage_confirmed",
                "reservation.telemetry_recorded_at IS NULL","attribution.attempt_id IS NULL")
            .doesNotContain("input_snapshot","oracle_snapshot","request_text","response_text","artifact_locator");
        assertThat(migration).contains("REVOKE ALL ON push_evaluator_test_pending_accounting_v784 FROM PUBLIC",
            "GRANT SELECT ON push_evaluator_test_pending_accounting_v784 TO qa_runtime")
            .doesNotContain("SECURITY DEFINER","GRANT ALL","GRANT UPDATE","DELETE FROM");
    }
}
