UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "requiredFields": [
    { "name": "documentTitle", "anyOf": ["documentTitle", "title"] },
    { "path": "titleItems" },
    { "scope": "titleItems[]", "name": "originalTitle", "anyOf": ["originalTitle", "sourceTitle", "rawTitle", "title"] },
    { "scope": "titleItems[]", "name": "normalizedTitle", "anyOf": ["normalizedTitle", "stableTitle", "targetTitle", "name"] },
    { "scope": "titleItems[]", "name": "titleType", "anyOf": ["titleType", "type", "kind"] },
    { "scope": "titleItems[]", "name": "sourcePath", "anyOf": ["sourcePath", "path"] },
    { "scope": "titleItems[]", "name": "sourceSnippet", "anyOf": ["sourceSnippet", "snippet", "evidence"] }
  ],
  "collectionRules": [
    { "path": "titleItems", "minItems": 1 }
  ]
}
$json$::jsonb
WHERE key = 'titles-required-fields-validator';

UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "enumRules": [
    {
      "path": "titleItems[].titleType",
      "allowedValues": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"],
      "allowEmpty": true
    },
    {
      "path": "titleItems[].type",
      "allowedValues": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"],
      "allowEmpty": true
    },
    {
      "path": "titleItems[].kind",
      "allowedValues": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"],
      "allowEmpty": true
    }
  ],
  "uniquenessRules": [
    {
      "scope": "titleItems[]",
      "pathGroups": [
        ["originalTitle", "sourceTitle", "rawTitle", "title"],
        ["normalizedTitle", "stableTitle", "targetTitle", "name"]
      ],
      "duplicateIssueType": "DUPLICATE_TITLE_PAIR"
    }
  ],
  "numericRangeRules": [
    {
      "path": "titleItems[].confidence",
      "min": 0,
      "max": 1,
      "allowEmpty": true,
      "rangeIssueType": "CONFIDENCE_OUT_OF_RANGE"
    },
    {
      "path": "titleItems[].titleConfidence",
      "min": 0,
      "max": 1,
      "allowEmpty": true,
      "rangeIssueType": "CONFIDENCE_OUT_OF_RANGE"
    }
  ],
  "stringRules": [
    {
      "path": "titleItems[].normalizedTitle",
      "maxLength": 140,
      "maxLengthIssueType": "TITLE_TOO_LONG",
      "forbiddenPattern": "[\\\\/:*?\\\"<>|]",
      "forbiddenIssueType": "UNSAFE_TITLE_CHARACTERS",
      "allowEmpty": true
    },
    {
      "path": "titleItems[].stableTitle",
      "maxLength": 140,
      "maxLengthIssueType": "TITLE_TOO_LONG",
      "forbiddenPattern": "[\\\\/:*?\\\"<>|]",
      "forbiddenIssueType": "UNSAFE_TITLE_CHARACTERS",
      "allowEmpty": true
    },
    {
      "path": "titleItems[].targetTitle",
      "maxLength": 140,
      "maxLengthIssueType": "TITLE_TOO_LONG",
      "forbiddenPattern": "[\\\\/:*?\\\"<>|]",
      "forbiddenIssueType": "UNSAFE_TITLE_CHARACTERS",
      "allowEmpty": true
    },
    {
      "path": "titleItems[].name",
      "maxLength": 140,
      "maxLengthIssueType": "TITLE_TOO_LONG",
      "forbiddenPattern": "[\\\\/:*?\\\"<>|]",
      "forbiddenIssueType": "UNSAFE_TITLE_CHARACTERS",
      "allowEmpty": true
    }
  ]
}
$json$::jsonb
WHERE key = 'titles-contract-validator';

UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "requiredFields": [
    { "name": "documentTitle", "anyOf": ["documentTitle", "title"] },
    { "path": "overlapFindings" },
    { "scope": "overlapFindings[]", "name": "leftTitle", "anyOf": ["leftTitle", "leftFragmentTitle", "left"] },
    { "scope": "overlapFindings[]", "name": "rightTitle", "anyOf": ["rightTitle", "rightFragmentTitle", "right"] },
    { "scope": "overlapFindings[]", "name": "overlapType", "anyOf": ["overlapType", "type", "conflictType"] },
    { "scope": "overlapFindings[]", "name": "recommendation", "anyOf": ["recommendation", "decision", "action"] },
    { "scope": "overlapFindings[]", "name": "sourcePath", "anyOf": ["sourcePath", "path"] },
    { "scope": "overlapFindings[]", "name": "sourceSnippet", "anyOf": ["sourceSnippet", "snippet", "evidence"] }
  ],
  "collectionRules": [
    { "path": "overlapFindings", "minItems": 1 }
  ]
}
$json$::jsonb
WHERE key = 'overlap-required-fields-validator';

UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "enumRules": [
    {
      "path": "overlapFindings[].overlapType",
      "allowedValues": ["SCOPE", "TERMS", "BOUNDARY", "DUPLICATE_RISK", "CONTRADICTION"]
    },
    {
      "path": "overlapFindings[].recommendation",
      "allowedValues": ["MERGE", "ADJUST_BOUNDARY", "SPLIT", "LINK_RELATED", "REVIEW"]
    }
  ],
  "uniquenessRules": [
    {
      "scope": "overlapFindings[]",
      "pathGroups": [
        ["leftTitle", "leftFragmentTitle", "left"],
        ["rightTitle", "rightFragmentTitle", "right"]
      ],
      "unordered": true,
      "noSelfPair": true,
      "duplicateIssueType": "DUPLICATE_PAIR",
      "selfIssueType": "SELF_OVERLAP"
    }
  ],
  "numericRangeRules": [
    {
      "path": "overlapFindings[].overlapScore",
      "min": 0,
      "max": 1,
      "allowEmpty": true,
      "rangeIssueType": "OVERLAP_SCORE_OUT_OF_RANGE"
    }
  ],
  "conditionalRules": [
    {
      "scope": "overlapFindings[]",
      "when": { "path": "recommendation", "equals": "MERGE" },
      "require": {
        "path": "overlapScore",
        "min": 0.60,
        "rangeIssueType": "MERGE_WITH_LOW_OVERLAP"
      }
    }
  ]
}
$json$::jsonb
WHERE key = 'overlap-contract-validator';

UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "requiredFields": [
    { "name": "documentTitle", "anyOf": ["documentTitle", "title"] },
    { "path": "testDataSets" },
    { "scope": "testDataSets[]", "name": "dataset", "anyOf": ["dataset", "name", "title"] },
    { "scope": "testDataSets[]", "name": "verificationData", "anyOf": ["records", "constraints", "boundaryValues"] },
    { "scope": "testDataSets[].records[]", "name": "recordName", "anyOf": ["name", "recordId", "id", "title"] },
    { "scope": "testDataSets[].records[]", "name": "recordValues", "anyOf": ["values", "data", "fields", "payload", "value", "rawData", "expectedUse", "expectedResult", "purpose"] }
  ],
  "collectionRules": [
    { "path": "testDataSets", "minItems": 1 }
  ]
}
$json$::jsonb
WHERE key = 'test-data-required-fields-validator';

UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "enumRules": [
    {
      "path": "testDataSets[].fixtureType",
      "allowedValues": ["FIXTURE", "SAMPLE", "BOUNDARY", "PRECONDITION", "DEPENDENCY", "DATASET"],
      "allowEmpty": true
    }
  ],
  "uniquenessRules": [
    {
      "path": "testDataSets[].dataset",
      "duplicateIssueType": "DUPLICATE_DATASET"
    },
    {
      "scope": "testDataSets[]",
      "path": "records[].name",
      "duplicateIssueType": "DUPLICATE_RECORD"
    }
  ],
  "numericRangeRules": [
    {
      "path": "testDataSets[].testDataConfidence",
      "min": 0,
      "max": 1,
      "allowEmpty": true,
      "rangeIssueType": "TEST_DATA_CONFIDENCE_OUT_OF_RANGE"
    }
  ]
}
$json$::jsonb
WHERE key = 'test-data-record-contract-validator';
