UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "uniquenessRules": [
    {
      "path": "configurations[].parameter",
      "duplicateIssueType": "DUPLICATE_PARAMETER"
    },
    {
      "scope": "configurations[]",
      "path": "allowedValues[]",
      "duplicateIssueType": "DUPLICATE_ALLOWED_VALUE"
    }
  ],
  "fieldComparisonRules": [
    {
      "scope": "configurations[]",
      "leftPath": "defaultValue",
      "rightPath": "allowedValues",
      "operator": "containsValue",
      "issueType": "DEFAULT_NOT_IN_ALLOWED_VALUES",
      "allowEmpty": true
    }
  ]
}
$json$::jsonb
WHERE key = 'configuration-value-contract-validator';

UPDATE artifact_validators
SET rule_config_json = COALESCE(rule_config_json, '{}'::jsonb) || $json$
{
  "enumRules": [
    {
      "path": "diffItems[].changeType",
      "allowedValues": ["ADDED", "REMOVED", "MODIFIED", "MOVED", "SPLIT", "MERGED", "UNCHANGED"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_CHANGE_TYPE"
    },
    {
      "path": "diffItems[].type",
      "allowedValues": ["ADDED", "REMOVED", "MODIFIED", "MOVED", "SPLIT", "MERGED", "UNCHANGED"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_CHANGE_TYPE"
    },
    {
      "path": "diffItems[].kind",
      "allowedValues": ["ADDED", "REMOVED", "MODIFIED", "MOVED", "SPLIT", "MERGED", "UNCHANGED"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_CHANGE_TYPE"
    },
    {
      "path": "diffItems[].status",
      "allowedValues": ["ADDED", "REMOVED", "MODIFIED", "MOVED", "SPLIT", "MERGED", "UNCHANGED"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_CHANGE_TYPE"
    },
    {
      "path": "diffItems[].riskLevel",
      "allowedValues": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "NONE"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_RISK_LEVEL"
    },
    {
      "path": "diffItems[].risk",
      "allowedValues": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "NONE"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_RISK_LEVEL"
    },
    {
      "path": "diffItems[].severity",
      "allowedValues": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "NONE"],
      "allowEmpty": true,
      "issueType": "UNKNOWN_RISK_LEVEL"
    }
  ],
  "uniquenessRules": [
    {
      "scope": "diffItems[]",
      "pathGroups": [
        ["fragmentTitle", "title", "name", "fragment"],
        ["changeType", "type", "kind", "status"]
      ],
      "duplicateIssueType": "DUPLICATE_DIFF_ITEM"
    }
  ],
  "numericRangeRules": [
    {
      "path": "diffItems[].confidence",
      "min": 0,
      "max": 1,
      "allowEmpty": true,
      "rangeIssueType": "CONFIDENCE_OUT_OF_RANGE"
    },
    {
      "path": "diffItems[].diffConfidence",
      "min": 0,
      "max": 1,
      "allowEmpty": true,
      "rangeIssueType": "CONFIDENCE_OUT_OF_RANGE"
    }
  ],
  "fieldComparisonRules": [
    {
      "scope": "comparedVersions",
      "leftPath": "baseVersion",
      "rightPath": "targetVersion",
      "operator": "notEquals",
      "issueType": "SAME_VERSION",
      "allowEmpty": true
    },
    {
      "scope": "comparedVersions",
      "leftPath": "previousVersion",
      "rightPath": "currentVersion",
      "operator": "notEquals",
      "issueType": "SAME_VERSION",
      "allowEmpty": true
    },
    {
      "scope": "comparedVersions",
      "leftPath": "fromVersion",
      "rightPath": "toVersion",
      "operator": "notEquals",
      "issueType": "SAME_VERSION",
      "allowEmpty": true
    }
  ]
}
$json$::jsonb
WHERE key = 'version-diff-contract-validator';
