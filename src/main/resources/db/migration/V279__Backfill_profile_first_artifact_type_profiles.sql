-- Backfills profile-first render, source and validation settings for standalone artifact types.

UPDATE artifact_type_definitions
SET render_policy_json = $json$
{
  "primaryCollection": "titleItems",
  "collectionHeading": "Нормализованные названия",
  "tableColumns": ["id", "originalTitle", "normalizedTitle", "titleType", "sourcePath"],
  "serverRendered": true,
  "markdownTemplate": "# Названия: {{documentTitle}}\n\n## Сводка\n\n{{summary}}\n\n## Нормализованные названия\n\n{{collectionTable}}\n\n## Открытые вопросы\n\n{{openQuestions}}\n\n## Источники\n\n{{sources}}"
}
$json$::jsonb,
    source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "sliceKinds": ["sections", "list-items", "tables"],
  "keywords": ["title", "original title", "normalized title", "stable title", "page title", "file title", "название", "заголовок"],
  "mergeDefaultKeywords": true,
  "includeFallbackSlices": true,
  "maxPromptSlices": 48,
  "maxDiagnosticSlices": 24,
  "maxCitationSnippets": 16
}
$json$::jsonb,
    validation_profile_json = COALESCE(validation_profile_json, '{}'::jsonb) || $json$
{
  "mode": "generic-profile",
  "genericFirst": true,
  "requiredFields": [
    { "name": "documentTitle", "anyOf": ["documentTitle", "title"] },
    { "path": "titleItems" },
    { "scope": "titleItems[*]", "name": "originalTitle", "anyOf": ["originalTitle", "sourceTitle", "rawTitle", "title"] },
    { "scope": "titleItems[*]", "name": "normalizedTitle", "anyOf": ["normalizedTitle", "stableTitle", "targetTitle", "name"] },
    { "scope": "titleItems[*]", "name": "titleType", "anyOf": ["titleType", "type", "kind"] },
    { "scope": "titleItems[*]", "name": "sourcePath", "anyOf": ["sourcePath", "path"] },
    { "scope": "titleItems[*]", "name": "sourceSnippet", "anyOf": ["sourceSnippet", "snippet", "evidence"] }
  ],
  "collectionRules": [
    { "path": "titleItems", "minItems": 1, "severity": "HIGH", "blocking": true }
  ],
  "enumRules": [
    { "path": "titleItems[*].titleType", "allowedValues": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"], "allowEmpty": true, "severity": "HIGH", "blocking": true },
    { "path": "titleItems[*].type", "allowedValues": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"], "allowEmpty": true, "severity": "HIGH", "blocking": true },
    { "path": "titleItems[*].kind", "allowedValues": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"], "allowEmpty": true, "severity": "HIGH", "blocking": true }
  ],
  "uniquenessRules": [
    {
      "scope": "titleItems[*]",
      "pathGroups": [
        ["originalTitle", "sourceTitle", "rawTitle", "title"],
        ["normalizedTitle", "stableTitle", "targetTitle", "name"]
      ],
      "duplicateIssueType": "DUPLICATE_TITLE_PAIR",
      "severity": "HIGH",
      "blocking": true
    }
  ],
  "numericRangeRules": [
    { "path": "titleItems[*].confidence", "min": 0, "max": 1, "allowEmpty": true, "rangeIssueType": "CONFIDENCE_OUT_OF_RANGE", "severity": "HIGH", "blocking": true },
    { "path": "titleItems[*].titleConfidence", "min": 0, "max": 1, "allowEmpty": true, "rangeIssueType": "CONFIDENCE_OUT_OF_RANGE", "severity": "HIGH", "blocking": true }
  ],
  "stringRules": [
    { "path": "titleItems[*].normalizedTitle", "maxLength": 140, "maxLengthIssueType": "TITLE_TOO_LONG", "forbiddenPattern": "[\\\\/:*?\\\"<>|]", "forbiddenIssueType": "UNSAFE_TITLE_CHARACTERS", "allowEmpty": true, "severity": "HIGH", "blocking": true }
  ],
  "sourceCoverage": {
    "required": true,
    "minFragments": 1,
    "requiredPayloadPath": "titleItems",
    "sourceSignals": ["title", "original title", "normalized title", "stable title", "page title", "file title"],
    "severity": "HIGH",
    "blocking": true
  },
  "citationCoverage": {
    "required": true,
    "minCitations": 1,
    "requiredFieldPaths": ["documentTitle", "titleItems[].originalTitle", "titleItems[].normalizedTitle", "titleItems[].titleType", "titleItems[].sourcePath", "titleItems[].sourceSnippet"],
    "severity": "HIGH",
    "blocking": true
  },
  "markdown": {
    "required": true,
    "requiredSections": ["Сводка", "Нормализованные названия", "Открытые вопросы", "Источники"],
    "severity": "MEDIUM",
    "blocking": false
  },
  "migrationCoverage": {
    "covered": ["requiredFields", "titleTypeAliases", "duplicateTitlePairs", "titleLength", "unsafeTitleCharacters", "confidenceRange", "sourceCoverage", "citationCoverage", "markdownRequired"],
    "profileFirst": true,
    "derivation": "artifact-type-profile-backfill"
  }
}
$json$::jsonb,
    metadata_json = COALESCE(metadata_json, '{}'::jsonb) || '{"configFirstRuntime": true, "profileBackfillMigration": "V279__Backfill_profile_first_artifact_type_profiles"}'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type = 'TITLES_PAGE';

UPDATE artifact_type_definitions
SET render_policy_json = $json$
{
  "primaryCollection": "overlapFindings",
  "collectionHeading": "Пересечения",
  "tableColumns": ["id", "leftTitle", "rightTitle", "overlapType", "overlapScore", "recommendation", "sourcePath"],
  "serverRendered": true,
  "markdownTemplate": "# Пересечения: {{documentTitle}}\n\n## Сводка\n\n{{summary}}\n\n## Пересечения\n\n{{collectionTable}}\n\n## Открытые вопросы\n\n{{openQuestions}}\n\n## Источники\n\n{{sources}}"
}
$json$::jsonb,
    source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "sliceKinds": ["sections", "list-items", "tables"],
  "keywords": ["overlap", "intersection", "shared scope", "shared terms", "boundary conflict", "merge candidate", "split boundary", "adjust boundary", "пересечение", "граница", "объединить"],
  "mergeDefaultKeywords": true,
  "includeFallbackSlices": true,
  "maxPromptSlices": 48,
  "maxDiagnosticSlices": 24,
  "maxCitationSnippets": 16
}
$json$::jsonb,
    validation_profile_json = COALESCE(validation_profile_json, '{}'::jsonb) || $json$
{
  "mode": "generic-profile",
  "genericFirst": true,
  "requiredFields": [
    { "name": "documentTitle", "anyOf": ["documentTitle", "title"] },
    { "path": "overlapFindings" },
    { "scope": "overlapFindings[*]", "name": "leftTitle", "anyOf": ["leftTitle", "leftFragmentTitle", "left"] },
    { "scope": "overlapFindings[*]", "name": "rightTitle", "anyOf": ["rightTitle", "rightFragmentTitle", "right"] },
    { "scope": "overlapFindings[*]", "name": "overlapType", "anyOf": ["overlapType", "type", "conflictType"] },
    { "scope": "overlapFindings[*]", "name": "recommendation", "anyOf": ["recommendation", "decision", "action"] },
    { "scope": "overlapFindings[*]", "name": "sourcePath", "anyOf": ["sourcePath", "path"] },
    { "scope": "overlapFindings[*]", "name": "sourceSnippet", "anyOf": ["sourceSnippet", "snippet", "evidence"] }
  ],
  "collectionRules": [
    { "path": "overlapFindings", "minItems": 1, "severity": "HIGH", "blocking": true }
  ],
  "enumRules": [
    { "path": "overlapFindings[*].overlapType", "allowedValues": ["SCOPE", "TERMS", "BOUNDARY", "DUPLICATE_RISK", "CONTRADICTION"], "severity": "HIGH", "blocking": true },
    { "path": "overlapFindings[*].recommendation", "allowedValues": ["MERGE", "ADJUST_BOUNDARY", "SPLIT", "LINK_RELATED", "REVIEW"], "severity": "HIGH", "blocking": true }
  ],
  "uniquenessRules": [
    {
      "scope": "overlapFindings[*]",
      "pathGroups": [
        ["leftTitle", "leftFragmentTitle", "left"],
        ["rightTitle", "rightFragmentTitle", "right"]
      ],
      "unordered": true,
      "noSelfPair": true,
      "duplicateIssueType": "DUPLICATE_PAIR",
      "selfIssueType": "SELF_OVERLAP",
      "severity": "HIGH",
      "blocking": true
    }
  ],
  "numericRangeRules": [
    { "path": "overlapFindings[*].overlapScore", "min": 0, "max": 1, "allowEmpty": true, "rangeIssueType": "OVERLAP_SCORE_OUT_OF_RANGE", "severity": "HIGH", "blocking": true }
  ],
  "conditionalRules": [
    {
      "scope": "overlapFindings[*]",
      "when": { "path": "recommendation", "equals": "MERGE" },
      "require": { "path": "overlapScore", "min": 0.6, "rangeIssueType": "MERGE_WITH_LOW_OVERLAP" },
      "severity": "HIGH",
      "blocking": true
    }
  ],
  "sourceCoverage": {
    "required": true,
    "minFragments": 1,
    "requiredPayloadPath": "overlapFindings",
    "sourceSignals": ["overlap", "intersection", "boundary", "recommendation"],
    "severity": "HIGH",
    "blocking": true
  },
  "citationCoverage": {
    "required": true,
    "minCitations": 1,
    "requiredFieldPaths": ["documentTitle", "overlapFindings[].leftTitle", "overlapFindings[].rightTitle", "overlapFindings[].overlapType", "overlapFindings[].overlapScore", "overlapFindings[].recommendation", "overlapFindings[].sourcePath", "overlapFindings[].sourceSnippet"],
    "severity": "HIGH",
    "blocking": true
  },
  "markdown": {
    "required": true,
    "requiredSections": ["Сводка", "Пересечения", "Открытые вопросы", "Источники"],
    "severity": "MEDIUM",
    "blocking": false
  },
  "migrationCoverage": {
    "covered": ["requiredFields", "uniquePairs", "noSelfOverlap", "scoreRange", "mergeMinScore", "sourceCoverage", "citationCoverage", "markdownRequired"],
    "profileFirst": true,
    "derivation": "artifact-type-profile-backfill"
  }
}
$json$::jsonb,
    metadata_json = COALESCE(metadata_json, '{}'::jsonb) || '{"configFirstRuntime": true, "profileBackfillMigration": "V279__Backfill_profile_first_artifact_type_profiles"}'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type = 'OVERLAPS_PAGE';

UPDATE artifact_type_definitions
SET render_policy_json = $json$
{
  "primaryCollection": "testDataSets",
  "collectionHeading": "Наборы данных",
  "tableColumns": ["id", "dataset", "fixtureType", "records", "constraints", "sourcePath"],
  "serverRendered": true,
  "markdownTemplate": "# Тестовые данные: {{documentTitle}}\n\n## Сводка\n\n{{summary}}\n\n## Наборы данных\n\n{{collectionTable}}\n\n## Открытые вопросы\n\n{{openQuestions}}\n\n## Источники\n\n{{sources}}"
}
$json$::jsonb,
    source_policy_json = COALESCE(source_policy_json, '{}'::jsonb) || $json$
{
  "sliceKinds": ["sections", "list-items", "tables"],
  "keywords": ["test data", "fixture", "sample", "dataset", "record", "boundary", "edge case", "precondition", "data-driven", "тестовые данные", "пример данных", "фикстура", "набор данных", "граничные значения"],
  "mergeDefaultKeywords": true,
  "includeFallbackSlices": true,
  "maxPromptSlices": 48,
  "maxDiagnosticSlices": 24,
  "maxCitationSnippets": 16
}
$json$::jsonb,
    validation_profile_json = COALESCE(validation_profile_json, '{}'::jsonb) || $json$
{
  "mode": "generic-profile",
  "genericFirst": true,
  "requiredFields": [
    { "name": "documentTitle", "anyOf": ["documentTitle", "title"] },
    { "path": "testDataSets" },
    { "scope": "testDataSets[*]", "name": "dataset", "anyOf": ["dataset", "name", "title"] },
    { "scope": "testDataSets[*]", "name": "verificationData", "anyOf": ["records", "constraints", "boundaryValues"] },
    { "scope": "testDataSets[*].records[*]", "name": "recordName", "anyOf": ["name", "recordId", "id", "title"] },
    { "scope": "testDataSets[*].records[*]", "name": "recordValues", "anyOf": ["values", "data", "fields", "payload", "value", "rawData", "expectedUse", "expectedResult", "purpose"] }
  ],
  "collectionRules": [
    { "path": "testDataSets", "minItems": 1, "severity": "HIGH", "blocking": true }
  ],
  "enumRules": [
    { "path": "testDataSets[*].fixtureType", "allowedValues": ["FIXTURE", "SAMPLE", "BOUNDARY", "PRECONDITION", "DEPENDENCY", "DATASET"], "allowEmpty": true, "severity": "MEDIUM", "blocking": false }
  ],
  "uniquenessRules": [
    { "path": "testDataSets[*].dataset", "duplicateIssueType": "DUPLICATE_DATASET", "severity": "HIGH", "blocking": true },
    { "scope": "testDataSets[*]", "path": "records[*].name", "duplicateIssueType": "DUPLICATE_RECORD", "severity": "HIGH", "blocking": true }
  ],
  "numericRangeRules": [
    { "path": "testDataSets[*].testDataConfidence", "min": 0, "max": 1, "allowEmpty": true, "rangeIssueType": "TEST_DATA_CONFIDENCE_OUT_OF_RANGE", "severity": "MEDIUM", "blocking": false }
  ],
  "sourceCoverage": {
    "required": true,
    "minFragments": 1,
    "requiredPayloadPath": "testDataSets",
    "sourceSignals": ["dataset", "records", "constraints", "boundaryValues", "preconditions", "dataDependencies"],
    "severity": "HIGH",
    "blocking": true
  },
  "citationCoverage": {
    "required": true,
    "minCitations": 1,
    "requiredFieldPaths": ["documentTitle", "testDataSets[].dataset", "testDataSets[].records[].name"],
    "severity": "HIGH",
    "blocking": true
  },
  "markdown": {
    "required": true,
    "requiredSections": ["Сводка", "Наборы данных", "Открытые вопросы", "Источники"],
    "severity": "MEDIUM",
    "blocking": false
  },
  "migrationCoverage": {
    "covered": ["requiredFields", "requiredAnyPerDataset", "uniqueDatasets", "uniqueRecords", "recordRequiresAny", "confidenceRange", "sourceCoverage", "citationCoverage", "markdownRequired"],
    "profileFirst": true,
    "derivation": "artifact-type-profile-backfill"
  }
}
$json$::jsonb,
    metadata_json = COALESCE(metadata_json, '{}'::jsonb) || '{"configFirstRuntime": true, "profileBackfillMigration": "V279__Backfill_profile_first_artifact_type_profiles"}'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type = 'TEST_DATA_PAGE';
