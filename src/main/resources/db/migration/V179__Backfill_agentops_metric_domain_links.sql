INSERT INTO agentops_metric_domain_links (metric_id, domain_code, domain_name)
SELECT
    metrics.id,
    LOWER(TRIM(domain_value.value)) AS domain_code,
    TRIM(domain_value.value) AS domain_name
FROM agentops_metric_definitions metrics
CROSS JOIN LATERAL jsonb_array_elements_text(COALESCE(metrics.domains, '[]'::jsonb)) AS domain_value(value)
WHERE TRIM(domain_value.value) <> ''
ON CONFLICT (metric_id, domain_code) DO UPDATE SET
    domain_name = EXCLUDED.domain_name;
