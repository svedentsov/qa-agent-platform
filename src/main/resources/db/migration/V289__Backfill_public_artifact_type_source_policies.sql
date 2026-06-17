UPDATE artifact_type_definitions
SET source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "scope": "source-document",
  "preferredFragments": ["requirements", "acceptance-criteria", "risk", "testability"],
  "sourceKinds": ["list-item", "section", "citation"],
  "sourceKeywords": ["must", "should", "shall", "required", "requirement", "acceptance", "criteria", "risk", "test", "scenario", "долж", "треб", "критер", "риск", "сценар"],
  "maxFragments": 16,
  "maxPromptSlices": 40,
  "maxCitationSnippets": 12
}
$json$::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type_key = 'requirements';

UPDATE artifact_type_definitions
SET source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "scope": "source-document",
  "preferredFragments": ["rules", "constraints", "exceptions", "consistency"],
  "sourceKinds": ["section", "list-item", "citation"],
  "sourceKeywords": ["rule", "constraint", "exception", "conflict", "duplicate", "consistency", "validation", "если", "долж", "правил", "огранич", "исключ", "противореч", "дубл"],
  "maxFragments": 16,
  "maxPromptSlices": 40,
  "maxCitationSnippets": 12
}
$json$::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type_key = 'business-rules';

UPDATE artifact_type_definitions
SET source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "scope": "source-document",
  "preferredFragments": ["process", "event", "status", "actor"],
  "sourceKinds": ["event", "api", "configuration", "section", "list-item", "citation"],
  "sourceKeywords": ["process", "workflow", "scenario", "status", "event", "topic", "producer", "consumer", "actor", "step", "rollback", "процесс", "сценар", "статус", "событ", "шаг"],
  "maxFragments": 16,
  "maxPromptSlices": 40,
  "maxCitationSnippets": 12
}
$json$::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type_key = 'processes';

UPDATE artifact_type_definitions
SET source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "scope": "source-document",
  "preferredFragments": ["api", "integration", "contract", "dependency", "configuration"],
  "sourceKinds": ["api", "event", "configuration", "table", "link", "section", "list-item", "citation"],
  "sourceKeywords": ["api", "rest", "endpoint", "swagger", "openapi", "topic", "payload", "schema", "config", "dependency", "contract", "request", "response", "service", "интеграц", "контракт", "зависим", "конфиг"],
  "maxFragments": 16,
  "maxPromptSlices": 48,
  "maxCitationSnippets": 16
}
$json$::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type_key = 'api-integrations';

UPDATE artifact_type_definitions
SET source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "scope": "source-document",
  "preferredFragments": ["entity", "table", "section", "test-data", "version-diff"],
  "sourceKinds": ["table", "section", "list-item", "api", "event", "citation"],
  "sourceKeywords": ["entity", "table", "column", "field", "schema", "model", "test data", "version", "diff", "change", "сущност", "таблиц", "поле", "схем", "данн", "верс", "измен"],
  "maxFragments": 64,
  "maxPromptSlices": 64,
  "maxCitationSnippets": 16
}
$json$::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type_key = 'data-model';
