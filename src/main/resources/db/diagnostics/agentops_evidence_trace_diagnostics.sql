-- Диагностические запросы Evidence Trace.
-- Скрипт ничего не меняет в БД: он показывает качество сохраненных связей agentops_evidence_links.

SELECT
    run_id,
    COUNT(*) AS total_links,
    COUNT(*) FILTER (WHERE metric_code IS NULL OR BTRIM(metric_code) = '') AS links_without_metric,
    COUNT(*) FILTER (WHERE object_ref IS NULL OR BTRIM(object_ref) = '') AS links_without_object_ref,
    COUNT(*) FILTER (
        WHERE NOT (
            metadata ? 'sourceRef'
            OR metadata ? 'sourceObjectRef'
            OR metadata ? 'fromRef'
            OR metadata ? 'parentRef'
        )
    ) AS links_without_source_ref,
    COUNT(*) FILTER (
        WHERE (object_ref IS NULL OR BTRIM(object_ref) = '')
          AND NOT (metadata ? 'targetRef' OR metadata ? 'targetObjectRef' OR metadata ? 'toRef')
    ) AS links_without_target_ref,
    COUNT(*) FILTER (WHERE updated_at < NOW() - INTERVAL '30 days') AS stale_links
FROM agentops_evidence_links
GROUP BY run_id
ORDER BY stale_links DESC, links_without_metric DESC, total_links DESC;

SELECT
    run_id,
    metric_code,
    relation_status,
    COUNT(*) AS links,
    ROUND(AVG(COALESCE(coverage_percent, 0)), 2) AS avg_coverage_percent,
    COUNT(*) FILTER (WHERE verified) AS verified_links,
    COUNT(*) FILTER (WHERE NOT verified) AS unverified_links
FROM agentops_evidence_links
GROUP BY run_id, metric_code, relation_status
ORDER BY run_id, metric_code, relation_status;

SELECT
    id,
    run_id,
    metric_code,
    object_type,
    object_ref,
    relation_type,
    relation_status,
    updated_at
FROM agentops_evidence_links
WHERE metric_code IS NULL
   OR BTRIM(metric_code) = ''
   OR object_ref IS NULL
   OR BTRIM(object_ref) = ''
   OR NOT (
        metadata ? 'sourceRef'
        OR metadata ? 'sourceObjectRef'
        OR metadata ? 'fromRef'
        OR metadata ? 'parentRef'
   )
   OR updated_at < NOW() - INTERVAL '30 days'
ORDER BY updated_at ASC;
