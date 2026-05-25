-- Remove generated Scenario Library dataset cards.
-- Dataset references should point to real configured datasets or stay empty.

UPDATE agentops_scenario_package_metadata metadata
SET dataset_refs = '[]'::jsonb,
    updated_at = NOW()
FROM agentops_scenario_packages packages
WHERE metadata.package_id = packages.id
  AND jsonb_typeof(metadata.dataset_refs) = 'array'
  AND CASE
      WHEN jsonb_typeof(metadata.dataset_refs) = 'array' THEN jsonb_array_length(metadata.dataset_refs)
      ELSE 0
  END = 1
  AND metadata.dataset_refs -> 0 ->> 'kind' = 'scenario-package'
  AND metadata.dataset_refs -> 0 ->> 'code' = CONCAT('DS-', UPPER(REPLACE(packages.code, '_', '-')));
