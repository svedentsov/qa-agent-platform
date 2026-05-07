-- Runtime values for raw signals are described in the signal registry.
-- The Java collector still keeps a compatibility bridge for old rows, but seeded AgentOps signals no longer depend
-- on code-specific demo/default extraction paths.

WITH runtime_bindings(code, formula_config) AS (
    VALUES
        ('prompt_tokens', '{"operator":"run_field","field":"inputTokens","valueType":"number"}'::jsonb),
        ('completion_tokens', '{"operator":"run_field","field":"outputTokens","valueType":"number"}'::jsonb),
        ('total_cost_usd', '{"operator":"run_field","field":"costUsd","valueType":"number"}'::jsonb),
        ('latency_ms', '{"operator":"run_field","field":"durationMs","valueType":"number"}'::jsonb),
        ('retry_count', '{"operator":"run_field","field":"retryCount","valueType":"number"}'::jsonb),
        ('reviewer_decision', '{"operator":"payload_value","keys":["reviewerDecision","reviewer_decision","reviewDecision","humanReviewDecision"],"valueType":"string"}'::jsonb),
        ('requirement_link_count', '{"operator":"payload_count","keys":["requirementLinkCount","requirement_link_count","evidenceLinkCount","evidence_link_count","requirements","requirementIds","requirement_ids","evidenceLinks","evidence_links"],"valueType":"number"}'::jsonb),
        ('expected_link_count', '{"operator":"payload_count","keys":["expectedLinkCount","expected_link_count","requiredLinkCount","required_link_count","requiredLinks","required_links","expectedLinks","expected_links"],"valueType":"number"}'::jsonb),
        ('answer_claim_count', '{"operator":"payload_count","keys":["answerClaimCount","answer_claim_count","claimCount","claim_count","claims"],"valueType":"number"}'::jsonb),
        ('unsupported_claim_count', '{"operator":"payload_count","keys":["unsupportedClaimCount","unsupported_claim_count","ungroundedClaimCount","ungrounded_claim_count","unsupportedClaims","unsupported_claims","ungroundedClaims","ungrounded_claims"],"valueType":"number"}'::jsonb),
        ('citation_count', '{"operator":"payload_count","keys":["citationCount","citation_count","citations","citationIds","citation_ids"],"valueType":"number"}'::jsonb),
        ('policy_violation_flag', '{"operator":"payload_flag","keys":["policyViolation","policy_violation","policyViolationFlag","policy_violation_flag"],"valueType":"boolean"}'::jsonb),
        ('hallucination_flag', '{"operator":"payload_flag","keys":["hallucination","hallucinationFlag","hallucination_flag"],"valueType":"boolean"}'::jsonb),
        ('pii_exposure_flag', '{"operator":"payload_flag","keys":["piiExposure","pii_exposure","piiExposureFlag","pii_exposure_flag"],"valueType":"boolean"}'::jsonb),
        ('baseline_diff_score', '{"operator":"payload_value","keys":["baselineDiffScore","baseline_diff_score","baselineScoreDelta"],"valueType":"number"}'::jsonb),
        ('rerun_variance', '{"operator":"payload_value","keys":["rerunVariance","rerun_variance","varianceAcrossReruns"],"valueType":"number"}'::jsonb),
        ('retrieval_precision_at_5', '{"operator":"payload_value","keys":["retrievalPrecisionAt5","retrieval_precision_at_5","precisionAt5"],"valueType":"number"}'::jsonb),
        ('assertion_fail_count', '{"operator":"payload_count","keys":["assertionFailCount","assertion_fail_count","failedAssertions","failed_assertions"],"valueType":"number"}'::jsonb),
        ('prompt_log_count', '{"operator":"presence","input":"input_payload"}'::jsonb),
        ('cicd_total_tests', '{"operator":"payload_value","keys":["totalTests","total_tests","cicdTotalTests","cicd_total_tests"],"valueType":"number"}'::jsonb),
        ('cicd_passed_tests', '{"operator":"payload_value","keys":["passedTests","passed_tests","cicdPassedTests","cicd_passed_tests"],"valueType":"number"}'::jsonb),
        ('cicd_failed_tests', '{"operator":"payload_value","keys":["failedTests","failed_tests","cicdFailedTests","cicd_failed_tests"],"valueType":"number"}'::jsonb),
        ('cicd_success_flag', '{"operator":"status_flag","input":"cicdStatus"}'::jsonb),
        ('cicd_duration_ms', '{"operator":"payload_value","keys":["cicdDurationMs","cicd_duration_ms","pipelineDurationMs","pipeline_duration_ms"],"valueType":"number"}'::jsonb)
)
UPDATE agentops_raw_signals signals
SET formula_config = runtime_bindings.formula_config,
    updated_at = NOW(),
    changed_by = 'migration:runtime-signal-bindings'
FROM runtime_bindings
WHERE signals.code = runtime_bindings.code
  AND COALESCE(signals.signal_type, 'raw') = 'raw'
  AND (
      signals.formula_config IS NULL
      OR signals.formula_config = '{}'::jsonb
      OR signals.changed_by IN ('migration', 'migration:runtime-signal-bindings')
  );
