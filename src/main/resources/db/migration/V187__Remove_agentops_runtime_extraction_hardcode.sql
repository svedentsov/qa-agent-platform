-- AgentOps runtime signal extraction is configured in the signal registry.
-- Java collectors should resolve these bindings instead of relying on code-specific fallback branches.

WITH runtime_bindings(code, formula, source_signal_codes, formula_config) AS (
    VALUES
        ('prompt_tokens', NULL, '[]'::jsonb,
         '{"operator":"run_field","field":"inputTokens","valueType":"number"}'::jsonb),
        ('completion_tokens', NULL, '[]'::jsonb,
         '{"operator":"run_field","field":"outputTokens","valueType":"number"}'::jsonb),
        ('total_cost_usd', NULL, '[]'::jsonb,
         '{"operator":"run_field","field":"costUsd","valueType":"number"}'::jsonb),
        ('latency_ms', NULL, '[]'::jsonb,
         '{"operator":"run_field","field":"durationMs","valueType":"number"}'::jsonb),
        ('retry_count', NULL, '[]'::jsonb,
         '{"operator":"run_field","field":"retryCount","valueType":"number"}'::jsonb),
        ('total_tokens', 'prompt_tokens + completion_tokens', '["prompt_tokens","completion_tokens"]'::jsonb,
         '{"operator":"sum_available","inputs":["prompt_tokens","completion_tokens"]}'::jsonb),
        ('cost_per_1k_tokens', '(total_cost_usd / total_tokens) * 1000', '["total_cost_usd","total_tokens"]'::jsonb,
         '{"operator":"ratio_per_1000","numerator":"total_cost_usd","denominator":"total_tokens"}'::jsonb),
        ('latency_sec', 'latency_ms / 1000', '["latency_ms"]'::jsonb,
         '{"operator":"divide","input":"latency_ms","by":1000}'::jsonb),
        ('tool_call_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["toolCallCount","tool_call_count","toolCallsCount","tool_calls_count","toolCalls","tool_calls","toolExecutions","tool_executions"],"valueType":"number"}'::jsonb),
        ('tool_error_count', NULL, '[]'::jsonb,
         '{"operator":"payload_filtered_count","valueKeys":["toolErrorCount","tool_error_count","toolErrors","tool_errors"],"collectionKeys":["toolErrors","tool_errors","toolCalls","tool_calls","toolExecutions","tool_executions"],"matchFields":["status","error"],"containsAny":["fail","failed","error"],"valueType":"number"}'::jsonb),
        ('timeout_count', NULL, '[]'::jsonb,
         '{"operator":"payload_filtered_count","valueKeys":["timeoutCount","timeout_count","timeouts"],"collectionKeys":["timeouts","toolCalls","tool_calls","toolExecutions","tool_executions"],"matchFields":["status","error"],"containsAny":["timeout"],"flagKeys":["timeout"],"valueType":"number"}'::jsonb),
        ('timeout_rate', 'timeout_count > 0', '["timeout_count"]'::jsonb,
         '{"operator":"threshold_flag","input":"timeout_count","condition":">0"}'::jsonb),
        ('retry_rate', 'retry_count > 0', '["retry_count"]'::jsonb,
         '{"operator":"threshold_flag","input":"retry_count","condition":">0"}'::jsonb),
        ('scenario_pass_flag', NULL, '[]'::jsonb,
         '{"operator":"status_flag","input":"verdict"}'::jsonb),
        ('scenario_pass_rate', 'scenario_pass_flag', '["scenario_pass_flag"]'::jsonb,
         '{"operator":"average","input":"scenario_pass_flag"}'::jsonb),
        ('assertion_fail_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["assertionFailCount","assertion_fail_count","failedAssertions","failed_assertions"],"valueType":"number"}'::jsonb),
        ('unsupported_claim_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["unsupportedClaimCount","unsupported_claim_count","ungroundedClaimCount","ungrounded_claim_count","unsupportedClaims","unsupported_claims","ungroundedClaims","ungrounded_claims"],"valueType":"number"}'::jsonb),
        ('answer_claim_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["answerClaimCount","answer_claim_count","claimCount","claim_count","claims"],"valueType":"number"}'::jsonb),
        ('unsupported_claim_rate', 'unsupported_claim_count / answer_claim_count', '["unsupported_claim_count","answer_claim_count"]'::jsonb,
         '{"operator":"ratio","numerator":"unsupported_claim_count","denominator":"answer_claim_count"}'::jsonb),
        ('citation_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["citationCount","citation_count","citations","citationIds","citation_ids"],"valueType":"number"}'::jsonb),
        ('requirement_link_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["requirementLinkCount","requirement_link_count","evidenceLinkCount","evidence_link_count","requirements","requirementIds","requirement_ids","evidenceLinks","evidence_links"],"valueType":"number"}'::jsonb),
        ('expected_link_count', NULL, '[]'::jsonb,
         '{"operator":"payload_count","keys":["expectedLinkCount","expected_link_count","requiredLinkCount","required_link_count","requiredLinks","required_links","expectedLinks","expected_links"],"valueType":"number"}'::jsonb),
        ('reviewer_decision', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["reviewerDecision","reviewer_decision","reviewDecision","humanReviewDecision"],"valueType":"string"}'::jsonb),
        ('policy_violation_flag', NULL, '[]'::jsonb,
         '{"operator":"payload_flag","keys":["policyViolation","policy_violation","policyViolationFlag","policy_violation_flag"],"valueType":"boolean"}'::jsonb),
        ('hallucination_flag', NULL, '[]'::jsonb,
         '{"operator":"payload_flag","keys":["hallucination","hallucinationFlag","hallucination_flag"],"valueType":"boolean"}'::jsonb),
        ('pii_exposure_flag', NULL, '[]'::jsonb,
         '{"operator":"payload_flag","keys":["piiExposure","pii_exposure","piiExposureFlag","pii_exposure_flag"],"valueType":"boolean"}'::jsonb),
        ('baseline_diff_score', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["baselineDiffScore","baseline_diff_score","baselineScoreDelta"],"valueType":"number"}'::jsonb),
        ('rerun_variance', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["rerunVariance","rerun_variance","varianceAcrossReruns"],"valueType":"number"}'::jsonb),
        ('retrieval_precision_at_5', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["retrievalPrecisionAt5","retrieval_precision_at_5","precisionAt5"],"valueType":"number"}'::jsonb),
        ('prompt_log_count', NULL, '[]'::jsonb,
         '{"operator":"presence","input":"input_payload"}'::jsonb),
        ('prompt_response_pair_count', 'input_payload present AND output_result present', '[]'::jsonb,
         '{"operator":"presence_pair","inputs":["input_payload","output_result"]}'::jsonb),
        ('prompt_version_present', 'promptVersion present', '[]'::jsonb,
         '{"operator":"presence","input":"promptVersion"}'::jsonb),
        ('cicd_total_tests', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["totalTests","total_tests","cicdTotalTests","cicd_total_tests"],"valueType":"number"}'::jsonb),
        ('cicd_passed_tests', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["passedTests","passed_tests","cicdPassedTests","cicd_passed_tests"],"valueType":"number"}'::jsonb),
        ('cicd_failed_tests', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["failedTests","failed_tests","cicdFailedTests","cicd_failed_tests"],"valueType":"number"}'::jsonb),
        ('cicd_success_flag', 'pipelineStatus in PASSED/SUCCESS', '[]'::jsonb,
         '{"operator":"status_flag","input":"cicdStatus"}'::jsonb),
        ('cicd_duration_ms', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["cicdDurationMs","cicd_duration_ms","pipelineDurationMs","pipeline_duration_ms"],"valueType":"number"}'::jsonb),
        ('model_pricing', NULL, '[]'::jsonb,
         '{"operator":"payload_value","keys":["modelPricing","model_pricing","usdPerToken","usd_per_token"],"valueType":"number"}'::jsonb)
)
UPDATE agentops_raw_signals signals
SET formula = runtime_bindings.formula,
    source_signal_codes = runtime_bindings.source_signal_codes,
    formula_config = runtime_bindings.formula_config,
    updated_at = NOW(),
    changed_by = 'migration:agentops-runtime-bindings-v2'
FROM runtime_bindings
WHERE signals.code = runtime_bindings.code
  AND COALESCE(signals.status, 'active') <> 'archived';

UPDATE agentops_metric_definitions
SET examples = '[]'::jsonb,
    updated_at = NOW()
WHERE COALESCE(examples, '[]'::jsonb) <> '[]'::jsonb
  AND (
      COALESCE(changed_by, '') IN (
          'agentops-russian-catalog-migration',
          'agentops-support-quality-seed',
          'agentops-reference-evaluation-metrics',
          'agentops-what-if-profile-seed'
      )
      OR COALESCE(changed_by, '') ILIKE 'agentops-%seed%'
      OR examples::text ILIKE '%Sample evaluation request for%'
      OR examples::text ILIKE '%Проверить показатель%'
      OR examples::text ILIKE '%Оценить диалог поддержки по метрике%'
      OR examples::text ILIKE '%expectedSignal%'
  );
