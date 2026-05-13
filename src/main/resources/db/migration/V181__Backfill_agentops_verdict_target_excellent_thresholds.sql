UPDATE agentops_evaluation_model_versions
SET verdict_thresholds = verdict_thresholds
    || jsonb_build_object(
        'target', COALESCE(verdict_thresholds -> 'target', verdict_thresholds -> 'pass'),
        'excellent', COALESCE(verdict_thresholds -> 'excellent', verdict_thresholds -> 'target', verdict_thresholds -> 'pass')
    )
WHERE verdict_thresholds IS NOT NULL
  AND (NOT verdict_thresholds ? 'target' OR NOT verdict_thresholds ? 'excellent');

ALTER TABLE agentops_evaluation_model_versions
    ALTER COLUMN verdict_thresholds SET DEFAULT '{"pass":80,"warn":60,"fail":40,"target":80,"excellent":80}'::jsonb;
