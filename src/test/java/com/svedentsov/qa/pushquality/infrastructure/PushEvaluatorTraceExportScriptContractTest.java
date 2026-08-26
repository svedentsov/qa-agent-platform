package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorTraceExportScriptContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Export-RunEvaluatorTraces.ps1"
    );
    private static final Path SQL = Path.of(
        "scripts/push-quality/sql/export-run-evaluator-traces.sql"
    );

    @Test
    void writesThreeHonestlyNamedDatasetsAndOneCardinalityManifest()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("'evaluator-summary.jsonl'")
            .contains("'terminal-result-envelopes.jsonl'")
            .contains("'llm-attempt-exchanges.jsonl'")
            .contains("'trace-export-manifest.json'")
            .contains("ExpectedEvaluatorCount")
            .contains("ExpectedTerminalResultCount")
            .contains("ExpectedLlmExchangeCount")
            .contains("evaluatorSummaries = $summaries.Count")
            .contains("terminalResultEnvelopes = $terminalResults.Count")
            .contains("llmAttemptExchanges = $llmExchanges.Count")
            .contains("Get-FileHash -LiteralPath $_ -Algorithm SHA256")
            .doesNotContain("generatedAt")
            .doesNotContain("evaluator-traces-full.jsonl")
            .doesNotContain("Wrote $($jsonLines.Count) evaluator traces");
    }

    @Test
    void sqlExportsAllTerminalEnvelopesAndAllPersistedExchanges()
        throws Exception {
        String sql = Files.readString(SQL);

        assertThat(sql)
            .contains("BEGIN TRANSACTION READ ONLY")
            .contains("ROLLBACK;")
            .contains("'EVALUATOR_SUMMARY'::text AS record_type")
            .contains("'TERMINAL_RESULT_ENVELOPE'::text AS record_type")
            .contains("'LLM_ATTEMPT_EXCHANGE'::text AS record_type")
            .contains("FROM terminal_results result")
            .contains("FROM llm_exchanges exchange")
            .contains("This is intentionally every persisted exchange")
            .contains("result.final_envelope")
            .contains("exchange.request_text")
            .contains("exchange.raw_response")
            .contains("exchange.attempt_id")
            .contains("exchange.semantic_batch_id")
            .contains("evaluator.evaluator_version_id")
            .contains("'fieldAvailability'")
            .doesNotContain("result_rank = 1")
            .doesNotContain("attempt_rank = 1")
            .doesNotContain("CREATE TEMP VIEW")
            .doesNotContain("INSERT INTO")
            .doesNotContain("UPDATE ")
            .doesNotContain("DELETE FROM");
    }

    @Test
    void computesAuditableRawToFinalNormalizationDiffWithoutFabrication()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("function Get-NormalizationDiff")
            .contains("RAW_RESPONSE_NOT_STORED")
            .contains("FINAL_ENVELOPE_NOT_STORED")
            .contains("RAW_RESPONSE_INVALID_JSON")
            .contains("RAW_RESULT_AMBIGUOUS")
            .contains("availability = 'COMPUTED'")
            .contains("normalizationApplied = $changedFields.Count -gt 0")
            .contains("changedFields = $changedFields")
            .contains("rawEnvelope = $rawEnvelope")
            .contains("RAW_SINGLE_RESULT_VS_FINAL_ENVELOPE_FIELDS_V1")
            .contains("normalizationCodeAvailability = 'NOT_PERSISTED'")
            .contains("raw = $rawScore")
            .contains("final = $finalScore")
            .contains("Test-EquivalentJsonValue")
            .doesNotContain("response_text::jsonb")
            .doesNotContain("Invoke-Sqlcmd");
    }

    @Test
    void preservesStableOrderingAndExplicitlyLabelsMissingAssociations()
        throws Exception {
        String sql = Files.readString(SQL);

        assertThat(sql)
            .contains("ORDER BY CASE record_type")
            .contains("sort_key;")
            .contains("LATEST_ATTEMPT_FOR_ROW_AND_EVALUATOR")
            .contains("DETERMINISTIC_NO_LLM_EXPECTED")
            .contains("SKIPPED_NO_LLM_EXPECTED")
            .contains("NO_ATTEMPT_FOUND")
            .contains("'NOT_AVAILABLE'")
            .contains("'UNAVAILABLE:' || exchange.unavailable_reason")
            .contains("association_order = 1");
    }
}
