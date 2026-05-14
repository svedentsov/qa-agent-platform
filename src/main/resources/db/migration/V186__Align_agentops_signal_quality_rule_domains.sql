WITH domain_alignment(rule_code, domain_code) AS (
    VALUES
        ('latency_ms_present', 'operations'),
        ('prompt_tokens_non_negative', 'rag'),
        ('completion_tokens_non_negative', 'rag'),
        ('cost_per_run_matches_model_pricing', 'finance'),
        ('citation_count_lte_answer_claim_count', 'rag'),
        ('tool_error_count_lte_tool_call_count', 'developer'),
        ('reviewer_decision_present_for_critical', 'qa'),
        ('requirement_link_count_present_for_tms', 'tms-qa'),
        ('baseline_diff_score_present_for_regression', 'qa'),
        ('structured_output_required', 'qa')
)
UPDATE agentops_signal_quality_rules rules
SET domain = domain_alignment.domain_code,
    changed_by = 'agentops-signal-quality-domain-alignment',
    updated_at = NOW()
FROM domain_alignment
WHERE rules.code = domain_alignment.rule_code
  AND rules.domain IS DISTINCT FROM domain_alignment.domain_code
  AND EXISTS (
      SELECT 1
      FROM agentops_evaluation_domains domains
      WHERE domains.code = domain_alignment.domain_code
  );
