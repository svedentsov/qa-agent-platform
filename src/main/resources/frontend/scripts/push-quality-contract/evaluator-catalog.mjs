export const evaluator_catalog = {
  "base": {
    "paths": {},
    "schemas": {
      "PushProfileEvaluatorBinding": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "referenceBindings": {
            "type": "object",
            "description": "Exact project dictionary version UUID by required reference type.",
            "additionalProperties": {
              "type": "string",
              "format": "uuid"
            }
          },
          "referenceEntryBindings": {
            "type": "object",
            "description": "Exact selected entry UUIDs grouped by bound project dictionary type.",
            "additionalProperties": {
              "type": "array",
              "minItems": 1,
              "maxItems": 16,
              "uniqueItems": true,
              "items": {
                "type": "string",
                "format": "uuid"
              }
            }
          },
          "enabled": {
            "type": "boolean",
            "description": "Required for editable profile v2; absent only in immutable v1 history."
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId"
        ],
        "additionalProperties": false
      },
      "PushScoreEvaluatorAggregation": {
        "type": "string",
        "enum": [
          "MAXIMUM",
          "AVERAGE",
          "MINIMUM",
          "P50",
          "P95",
          "P99"
        ]
      },
      "PushEvaluatorScoreWeight": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "groupId": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$",
            "nullable": true
          },
          "weight": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "maximum": 100
          },
          "aggregation": {
            "$ref": "#/components/schemas/PushScoreEvaluatorAggregation"
          },
          "participatesInCalculation": {
            "type": "boolean"
          },
          "enabled": {
            "type": "boolean",
            "description": "Required for formula v3; absent only in immutable v2 history."
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId",
          "groupId",
          "weight",
          "aggregation",
          "participatesInCalculation"
        ],
        "additionalProperties": false
      },
      "PreviewPushScoreScenarioEvaluatorCell": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "executionState": {
            "$ref": "#/components/schemas/PreviewPushScoreScenarioExecutionState"
          },
          "rawScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "evaluatorCode",
          "executionState"
        ],
        "additionalProperties": false
      },
      "PushScoreFormulaPreviewEvaluator": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "groupId": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$",
            "nullable": true
          },
          "rawScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "effectiveWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "weightedContribution": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "applicability": {
            "type": "string",
            "enum": [
              "APPLICABLE",
              "NOT_APPLICABLE"
            ]
          },
          "executionStatus": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "NOT_CALLED",
              "TIMED_OUT",
              "MODEL_ERROR",
              "INVALID_RESPONSE",
              "CANCELLED"
            ]
          },
          "reasonCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId",
          "groupId",
          "rawScore",
          "effectiveWeight",
          "weightedContribution"
        ],
        "additionalProperties": false
      },
      "PushExactSuccessorEvaluatorHeadExpectation": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "policyVersion": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId",
          "policyVersion"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorResultSummaryItem": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorName": {
            "type": "string"
          },
          "evaluatorDescription": {
            "type": "string",
            "nullable": true
          },
          "familyCode": {
            "type": "string"
          },
          "scoreGroupId": {
            "type": "string"
          },
          "executionMechanism": {
            "type": "string",
            "enum": [
              "LLM",
              "DETERMINISTIC"
            ],
            "description": "Run-pinned evaluator execution mechanism. Missing values from legacy responses must be interpreted as LLM."
          },
          "expectedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "observedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "scoredRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "notApplicableRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "failedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "missingRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "coveragePercent": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100
          },
          "averageScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "inputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "outputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "processingDurationMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "blockedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "nullable": true
          },
          "usageAvailable": {
            "type": "boolean",
            "description": "True only when every evaluator-attributed attempt has membership and confirmed token usage. Consumers must hide usage values when false."
          },
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "PARTIAL",
              "NOT_CALCULATED"
            ]
          },
          "latestRerun": {
            "$ref": "#/components/schemas/PushEvaluatorRerunSummaryProjectionV1",
            "nullable": true
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorName",
          "evaluatorDescription",
          "familyCode",
          "scoreGroupId",
          "expectedRows",
          "observedRows",
          "scoredRows",
          "notApplicableRows",
          "failedRows",
          "missingRows",
          "coveragePercent",
          "averageScore",
          "inputTokens",
          "outputTokens",
          "processingDurationMillis",
          "usageAvailable",
          "status",
          "blockedRows"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRerunStatusV1": {
        "type": "string",
        "enum": [
          "QUEUED",
          "RUNNING",
          "COMPLETED",
          "PARTIAL",
          "FAILED"
        ]
      },
      "PushEvaluatorRerunSummaryProjectionV1": {
        "type": "object",
        "properties": {
          "operationId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorRerunStatusV1"
          },
          "targetCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "completedCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "failedCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          }
        },
        "required": [
          "operationId",
          "status",
          "targetCount",
          "completedCount",
          "failedCount",
          "completedAt"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRerunRowProjectionV1": {
        "type": "object",
        "properties": {
          "operationId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorRerunStatusV1"
          },
          "targetCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "completedCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "failedCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "result": {
            "$ref": "#/components/schemas/PushEvaluatorExecutionResultEnvelopeV1",
            "nullable": true
          }
        },
        "required": [
          "operationId",
          "status",
          "targetCount",
          "completedCount",
          "failedCount",
          "completedAt",
          "result"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorBlockedRowsCompleteness": {
        "type": "string",
        "enum": [
          "COMPLETE",
          "PARTIAL",
          "UNAVAILABLE"
        ]
      },
      "PushEvaluatorResultsSummary": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "totalEvaluators": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "blockedRowsCompleteness": {
            "$ref": "#/components/schemas/PushEvaluatorBlockedRowsCompleteness"
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorResultSummaryItem"
            }
          }
        },
        "required": [
          "runId",
          "totalRows",
          "totalEvaluators",
          "blockedRowsCompleteness",
          "items"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRow": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "rowNumber": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "id": {
            "type": "string",
            "nullable": true
          },
          "content": {
            "$ref": "#/components/schemas/PushSourceRowContent",
            "nullable": true
          },
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "ABSTAINED",
              "SKIPPED",
              "UNAVAILABLE",
              "FAILED",
              "NOT_CALCULATED"
            ]
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "reason": {
            "type": "string",
            "maxLength": 4000,
            "nullable": true
          },
          "effectiveFormulaWeight": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmCalls": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "inputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "outputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "processingDurationMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "usageAvailable": {
            "type": "boolean"
          },
          "detailUrl": {
            "type": "string"
          }
        },
        "required": [
          "rowId",
          "rowEvaluationId",
          "rowNumber",
          "id",
          "content",
          "status",
          "score",
          "reason",
          "effectiveFormulaWeight",
          "llmCalls",
          "inputTokens",
          "outputTokens",
          "processingDurationMillis",
          "usageAvailable",
          "detailUrl"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRowsPage": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "size": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "totalItems": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalPages": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorRow"
            }
          }
        },
        "required": [
          "runId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "items"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorTriageMatrixColumn": {
        "type": "object",
        "properties": {
          "evaluatorOrdinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorName": {
            "type": "string"
          },
          "evaluatorDescription": {
            "type": "string",
            "nullable": true
          },
          "familyCode": {
            "type": "string"
          },
          "scoreGroupId": {
            "type": "string"
          },
          "expectedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "observedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "scoredRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "notApplicableRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "failedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "missingRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "coveragePercent": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100
          },
          "averageScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "PARTIAL",
              "NOT_CALCULATED"
            ]
          }
        },
        "required": [
          "evaluatorOrdinal",
          "evaluatorCode",
          "evaluatorName",
          "evaluatorDescription",
          "familyCode",
          "scoreGroupId",
          "expectedRows",
          "observedRows",
          "scoredRows",
          "notApplicableRows",
          "failedRows",
          "missingRows",
          "coveragePercent",
          "averageScore",
          "status"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorTriageMatrixCell": {
        "type": "object",
        "properties": {
          "evaluatorOrdinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "evaluatorCode": {
            "type": "string"
          },
          "resultPresence": {
            "type": "string",
            "enum": [
              "PRESENT",
              "ABSENT"
            ]
          },
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "ABSTAINED",
              "SKIPPED",
              "UNAVAILABLE",
              "FAILED",
              "NOT_CALCULATED"
            ]
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "hasEvidence": {
            "type": "boolean"
          }
        },
        "required": [
          "evaluatorOrdinal",
          "evaluatorCode",
          "resultPresence",
          "status",
          "score",
          "hasEvidence"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorTriageMatrixRow": {
        "type": "object",
        "properties": {
          "row": {
            "$ref": "#/components/schemas/PushEvaluationRow"
          },
          "attentionCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "worstNumericScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "cells": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorTriageMatrixCell"
            }
          }
        },
        "required": [
          "row",
          "attentionCount",
          "worstNumericScore",
          "cells"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorTriageMatrixPage": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "size": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "maximum": 50
          },
          "totalItems": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalPages": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "statusCountScope": {
            "type": "string",
            "enum": [
              "PAGE_VISIBLE_EVALUATORS"
            ]
          },
          "attentionPolicyVersion": {
            "type": "string",
            "enum": [
              "push-triage-attention-v1"
            ]
          },
          "attentionScoreBelow": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100
          },
          "statusCounts": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorRowStatusCount"
            }
          },
          "columns": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorTriageMatrixColumn"
            }
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorTriageMatrixRow"
            }
          }
        },
        "required": [
          "runId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "statusCountScope",
          "attentionPolicyVersion",
          "attentionScoreBelow",
          "statusCounts",
          "columns",
          "items"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationEvaluator": {
        "type": "object",
        "properties": {
          "ordinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorName": {
            "type": "string"
          },
          "evaluatorDescription": {
            "type": "string",
            "nullable": true
          },
          "evaluatorVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "evaluatorFingerprint": {
            "type": "string"
          },
          "familyCode": {
            "type": "string"
          },
          "scoreGroupId": {
            "type": "string"
          },
          "uiMacroGroupCode": {
            "type": "string"
          },
          "eligibleRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "problemRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "problemPrevalence": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "ordinal",
          "evaluatorCode",
          "evaluatorName",
          "evaluatorDescription",
          "evaluatorVersion",
          "evaluatorFingerprint",
          "familyCode",
          "scoreGroupId",
          "uiMacroGroupCode",
          "eligibleRows",
          "problemRows",
          "problemPrevalence"
        ],
        "additionalProperties": false
      },
      "PushAllEvaluatorRow": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "rowNumber": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "id": {
            "type": "string",
            "nullable": true
          },
          "content": {
            "$ref": "#/components/schemas/PushSourceRowContent",
            "nullable": true
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorName": {
            "type": "string"
          },
          "evaluatorDescription": {
            "type": "string",
            "nullable": true
          },
          "familyCode": {
            "type": "string"
          },
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "ABSTAINED",
              "SKIPPED",
              "UNAVAILABLE",
              "FAILED",
              "NOT_CALCULATED"
            ]
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "reason": {
            "type": "string",
            "maxLength": 4000,
            "nullable": true
          },
          "evaluatorGroupCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "evaluatorGroupAverageScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "rowGroupCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "rowScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "latestRerun": {
            "$ref": "#/components/schemas/PushEvaluatorRerunRowProjectionV1",
            "nullable": true
          },
          "detailUrl": {
            "type": "string"
          }
        },
        "required": [
          "rowId",
          "rowEvaluationId",
          "rowNumber",
          "id",
          "content",
          "evaluatorCode",
          "evaluatorName",
          "evaluatorDescription",
          "familyCode",
          "status",
          "score",
          "reason",
          "evaluatorGroupCount",
          "evaluatorGroupAverageScore",
          "rowGroupCount",
          "rowScore",
          "detailUrl"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRowStatusCount": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "ABSTAINED",
              "SKIPPED",
              "UNAVAILABLE",
              "FAILED",
              "NOT_CALCULATED"
            ]
          },
          "count": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          }
        },
        "required": [
          "status",
          "count"
        ],
        "additionalProperties": false
      },
      "PushAllEvaluatorRowsPage": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "size": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "totalItems": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalPages": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "statusCounts": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorRowStatusCount"
            }
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushAllEvaluatorRow"
            }
          }
        },
        "required": [
          "runId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "statusCounts",
          "items"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorPlanBinding": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "familyCode": {
            "type": "string"
          },
          "taskType": {
            "type": "string"
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "familyCode",
          "taskType"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorPlanLineage": {
        "type": "object",
        "properties": {
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "publicationVersion": {
            "type": "string"
          },
          "executionPlanDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "bindings": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorPlanBinding"
            }
          }
        },
        "required": [
          "profileId",
          "profileFamilyId",
          "profileVersion",
          "publicationVersion",
          "executionPlanDigest",
          "bindings"
        ],
        "additionalProperties": false
      }
    }
  },
  "audit": {
    "paths": {
      "/api/v1/push-evaluators": {
        "get": {
          "operationId": "listGlobalPushEvaluators",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorCatalogV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        },
        "post": {
          "operationId": "createGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 200
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/CreatePushGlobalEvaluatorRequestV1"
                }
              }
            }
          },
          "responses": {
            "201": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}": {
        "get": {
          "operationId": "getGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        },
        "put": {
          "operationId": "updateGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string"
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/UpdatePushGlobalEvaluatorRequestV1"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        },
        "delete": {
          "operationId": "deleteGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/DeleteGlobalEvaluatorResponse"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}/versions/{versionId}": {
        "get": {
          "operationId": "getGlobalPushEvaluatorVersion",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorVersionV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}/preview": {
        "post": {
          "operationId": "previewGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PreviewPushGlobalEvaluatorRequestV1"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorPreviewV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}/versions": {
        "post": {
          "operationId": "createGlobalPushEvaluatorVersion",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 200
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/CreatePushGlobalEvaluatorVersionRequestV1"
                }
              }
            }
          },
          "responses": {
            "201": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorVersionV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}/labels/{label}": {
        "put": {
          "operationId": "moveGlobalPushEvaluatorLabel",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "label",
              "in": "path",
              "required": true,
              "schema": {
                "$ref": "#/components/schemas/PushGlobalEvaluatorVersionLabelV1"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string"
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/MovePushGlobalEvaluatorLabelRequestV1"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}/activate": {
        "post": {
          "operationId": "activateGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string"
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/ActivatePushGlobalEvaluatorRequestV1"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluator-definitions": {
        "get": {
          "operationId": "listPushEvaluatorDefinitions",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorCatalogV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read-only global definition summaries for a project member with PUSH_QUALITY_PROFILE_READ. No authoring, project usage, execution trace or oracle access is granted. Response uses Cache-Control: no-store."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators": {
        "get": {
          "operationId": "listPushEvaluators",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "q",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "familyCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "mechanism",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "authority",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "applicability",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "lifecycle",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "CURRENT",
                  "ACTIVE",
                  "DRAFT",
                  "ARCHIVED",
                  "ALL"
                ],
                "default": "CURRENT"
              }
            },
            {
              "name": "sort",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "POLICY_ORDER",
                  "NAME",
                  "FAMILY",
                  "METHOD",
                  "SEVERITY_AUTHORITY"
                ],
                "default": "POLICY_ORDER"
              }
            },
            {
              "name": "referenceRequired",
              "in": "query",
              "required": false,
              "schema": {
                "type": "boolean"
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 100,
                "default": 100
              }
            },
            {
              "name": "offset",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 0,
                "default": 0
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorCatalogV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}": {
        "get": {
          "operationId": "getPushEvaluator",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions": {
        "get": {
          "operationId": "listPushEvaluatorExecutions",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "version",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1
              }
            },
            {
              "name": "status",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "VALIDATING",
                  "EVALUATING",
                  "AGGREGATING",
                  "COMPLETED",
                  "FAILED",
                  "CANCELLED"
                ]
              }
            },
            {
              "name": "profileId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "from",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "to",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "cursor",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 100,
                "default": 25
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorExecutionPageV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}": {
        "get": {
          "operationId": "getPushEvaluatorExecution",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "$ref": "#/components/parameters/RunId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorExecutionDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/history": {
        "get": {
          "operationId": "listPushEvaluatorHistory",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "version",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1
              }
            },
            {
              "name": "evaluatorVersionId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "type",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "ALL",
                  "PROFILE",
                  "EVALUATOR_TEST"
                ],
                "default": "ALL"
              }
            },
            {
              "name": "status",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "VALIDATING",
                  "EVALUATING",
                  "AGGREGATING",
                  "PREPARING",
                  "RUNNING",
                  "CANCEL_REQUESTED",
                  "COMPLETED",
                  "PARTIAL",
                  "FAILED",
                  "CANCELLED"
                ]
              }
            },
            {
              "name": "profileId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "from",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "to",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "cursor",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 512
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 100,
                "default": 25
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorHistoryPageV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Project access and PUSH_QUALITY_PROFILE_READ only. Metadata-only mixed profile/diagnostic history including preparation failures before an operational anchor. Ordered by profile startedAt or diagnostic createdAt then unsigned runId, descending, in a repeatable-read snapshot. From is inclusive; to is exclusive. Cursor is bound to all filters except limit. EVALUATOR_TEST with profileId is invalid. No trace, source, oracle, launch or provider access is required; reading never starts a run. The existing /executions V1 and fleet remain unchanged."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/forecast": {
        "get": {
          "operationId": "getPushEvaluatorForecast",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "evaluatorVersionId",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "profileDraftId",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "draftRevision",
              "in": "query",
              "required": true,
              "schema": {
                "type": "integer",
                "minimum": 1
              }
            },
            {
              "name": "from",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "to",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 200,
                "default": 100
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorForecastV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read-only prospective projection of the exact saved evaluator version bound in a project profile draft. Requires project membership and PUSH_QUALITY_PROFILE_READ; no-store. Re-evaluates input applicability on original INITIAL operational rows created in [from,to), excluding dataset tests, child reruns and deleted runs. Stable sample at observedAt, maximum 200 rows and 90 days. Unavailable inputs are unknown, never zero coverage. No extrapolation to unscanned rows. Calls are an independent-call upper bound for sampled applicable rows, excluding shared-call reuse, retries and cache. Token counts use a local approximate tokenizer; output ranges from zero to the configured maximum. USD rate-card version is pinned at observedAt; unknown price stays null. No provider probe, model dispatch, budget reservation or release evidence. Rechecks draft revision, references and population before responding; changed inputs return 412. Result expires after five minutes, not publication readiness."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/metadata-history": {
        "get": {
          "operationId": "getPushEvaluatorMetadataHistory",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "beforeRevision",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int64",
                "minimum": 1
              }
            },
            {
              "name": "expectedDefinitionCreatedAt",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 100,
                "default": 25
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorMetadataHistoryV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read-only immutable metadata change timeline. Requires project membership and PUSH_QUALITY_PROFILE_READ. Records actual before/after label and description, actor and time atomically with each metadata update; no backfill of older values. recordingStartedAt is the beginning of recording, not evaluator creation. definitionCreatedAt identifies the exact incarnation of a possibly reused evaluator code. Newest-first keyset pagination by definition revision requires expectedDefinitionCreatedAt from the first page whenever beforeRevision is supplied (400 if omitted). Reads are pinned to that incarnation and it is rechecked before returning; a replaced or concurrently deleted identity returns 409 EVALUATOR_METADATA_HISTORY_IDENTITY_CHANGED. Restart at the first page after 409. Cache-Control: no-store."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/definition": {
        "get": {
          "operationId": "getPushEvaluatorDefinition",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            }
          ],
          "responses": {
            "200": {
              "description": "Current definition metadata and saved version index. No execution, oracle or provider credential data.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                },
                "ETag": {
                  "description": "Current global definition revision ETag; saved versions are immutable.",
                  "schema": {
                    "type": "string"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read-only global evaluator definition and immutable version index. Requires access to projectId and PUSH_QUALITY_PROFILE_READ. Does not grant global authoring or execution trace access."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}/attempts/{attemptId}/members/{memberId}/result": {
        "get": {
          "operationId": "getPushEvaluatorAttemptResult",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "attemptId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "memberId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorAttemptResultV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Lazy immutable safe values of one exact attempt/itemRef. Requires project access and PUSH_QUALITY_PROFILE_READ, not trace permission. The selected evaluator version must belong to the shared attempt; subject identifies the exact participant. Numeric rawScore is 0..1, categorical outcomes remain categorical; neither is the final row verdict or applicability. Only allowlisted bounded reason/evidence are retained. Explicit pending, not-produced and historical missing-snapshot states; no current-row fallback or provider call. Cache-Control: no-store."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}/results": {
        "get": {
          "operationId": "getPushEvaluatorExecutionResults",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "$ref": "#/components/parameters/RunId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorExecutionResultsV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Result-first read for project members with PUSH_QUALITY_PROFILE_READ. No LLM_TRACE_READ required; no inputs, messages, provider metadata/payloads, hidden reasoning or protected oracle fields. Exact pre-call row/evaluator membership and stage-result IDs come from persisted lineage; legacy membership remains explicitly unavailable. Separate lazy attempt/member result endpoint returns safe immutable values, never inferred from the latest row verdict."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/definition/versions/{versionId}": {
        "get": {
          "operationId": "getPushEvaluatorDefinitionVersion",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Exact persisted evaluator version; no traces, control-set expected results or provider credentials.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorVersionV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                },
                "ETag": {
                  "description": "Current global definition revision ETag; saved versions are immutable.",
                  "schema": {
                    "type": "string"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read the exact saved global evaluator content, compiled prompt, model binding and runtime configuration. Requires project access and PUSH_QUALITY_PROFILE_READ. evaluatorCode/versionId must identify the same evaluator; no latest fallback. Definition label, description, lifecycle and revision describe current metadata, not historical snapshots. Model bindings remain unresolved project references."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/execution-contract": {
        "get": {
          "operationId": "getPushEvaluatorExecutionContract",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "profileId",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "profileVersion",
              "in": "query",
              "required": true,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 2147483647
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorExecutionContractV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read-only CURRENT_DEPENDENCY_PREVIEW for an exact published profile and evaluator version. Requires project membership and PUSH_QUALITY_PROFILE_READ before any material read. No current/production/default fallback, no source rows, oracle, raw prompts, credentials or provider inference. Prompt-free model capability probe is bounded. Snapshot-only or missing dependencies return PARTIAL with null fingerprint. Source-free configuration dependency identity is not a task-input cache key, historical receipt, budget reservation or readiness evidence. Configured project-default binding, actual pinned inference policy and current HTTP transport are distinct. Cache-Control: no-store."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/input-mapping-preview": {
        "post": {
          "operationId": "previewPushEvaluatorInputMapping",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PushEvaluatorMappingPreviewRequestV1"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorMappingPreviewV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read-only, no-store mapping preview for up to ten explicit unique items of one immutable REGRESSION/CALIBRATION dataset revision and one exact published evaluator binding. Project access and PUSH_QUALITY_PROFILE_READ precede all input/reference reads and are not cached. Uses runtime CSV normalization and input resolver; no latest/default fallback, oracle, provider/probe calls, launch, budget reservation or readiness evidence. CALLABLE is input-only, not model/budget/release readiness. Missing/null/empty/unavailable states stay distinct. Allowed values are bounded display projections with explicit TRUNCATED state, never truncated runtime input. References expose exact version/entry metadata only. Failed source rows are NOT_EVALUATED, not substituted empty inputs."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs": {
        "post": {
          "operationId": "launchPushEvaluatorDiagnosticTestRun",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 255,
                "description": "Nonblank, no control characters. Opaque operation key; never echoed or stored as plaintext."
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PushEvaluatorDiagnosticLaunchRequestV1"
                }
              }
            }
          },
          "responses": {
            "202": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDiagnosticTestRunV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                },
                "ETag": {
                  "description": "Diagnostic job identity and monotonic state revision.",
                  "schema": {
                    "type": "string"
                  }
                },
                "Location": {
                  "description": "Canonical project, evaluator, exact version and job URL.",
                  "schema": {
                    "type": "string"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Enqueue one exact saved evaluator version over 1–20 explicitly selected immutable REGRESSION/CALIBRATION inputs. Requires PUSH_QUALITY_PROFILE_EDIT plus admin-control-plane PUSH_QUALITY_PROMPT_EDIT, checked again before persistence. API commands and worker flags are default-off and must both be enabled; rollout flags are not a project quota authority. No client-owned prompt, model, approval, budget or job state. Idempotent server persistence, no provider dispatch in this HTTP operation. Project access and current PUSH_QUALITY_PROFILE_READ are required on every request. Responses are metadata-only and never contain internal execution material, prompts, input/oracle values, actor identities, approval tokens, leases or provider exchanges. Diagnostic results are not independent control/readiness evidence."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}": {
        "get": {
          "operationId": "readPushEvaluatorDiagnosticTestRun",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDiagnosticTestRunV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                },
                "ETag": {
                  "description": "Diagnostic job identity and monotonic state revision.",
                  "schema": {
                    "type": "string"
                  }
                },
                "Location": {
                  "description": "Canonical project, evaluator, exact version and job URL.",
                  "schema": {
                    "type": "string"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read one exact diagnostic job and item progress. Remains available with launch disabled or original input/model unavailable. No edit/admin/trace permission needed for this metadata-only view. Wrong project, evaluator, version or job returns safe 404. Project access and current PUSH_QUALITY_PROFILE_READ are required on every request. Responses are metadata-only and never contain internal execution material, prompts, input/oracle values, actor identities, approval tokens, leases or provider exchanges. Diagnostic results are not independent control/readiness evidence."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/results": {
        "get": {
          "operationId": "readPushEvaluatorDiagnosticResults",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDiagnosticResultsV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read saved normalized results for the exact diagnostic selection. Project access and PUSH_QUALITY_PROFILE_READ are required; trace, source, launch and provider access are not required. The response contains no inputValues, internal material, provider payload or oracle. Results are not independent control/readiness evidence. The manifest is locked through the bounded row projection; no profile is fabricated for a diagnostic run."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/attempts": {
        "get": {
          "operationId": "readPushEvaluatorDiagnosticAttempts",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDiagnosticAttemptsV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read exact persisted diagnostic attempt membership or one safe saved participant result, not the current row verdict. Project access and PUSH_QUALITY_PROFILE_READ are required; no trace, source, launch or provider access. Every subject is checked against the immutable diagnostic selection and exact evaluator version. Missing historical membership/values stay unavailable; attempts are never inferred from row results. These results are not independent control/readiness evidence. No profile is fabricated and no input/hash/oracle/provider payload is exposed."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/attempts/{attemptId}/members/{memberId}/result": {
        "get": {
          "operationId": "readPushEvaluatorDiagnosticAttemptResult",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "attemptId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "memberId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorAttemptResultV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Read exact persisted diagnostic attempt membership or one safe saved participant result, not the current row verdict. Project access and PUSH_QUALITY_PROFILE_READ are required; no trace, source, launch or provider access. Every subject is checked against the immutable diagnostic selection and exact evaluator version. Missing historical membership/values stay unavailable; attempts are never inferred from row results. These results are not independent control/readiness evidence. No profile is fabricated and no input/hash/oracle/provider payload is exposed."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/cancel": {
        "post": {
          "operationId": "cancelPushEvaluatorDiagnosticTestRun",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "requestBody": {
            "required": false,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PushEvaluatorDiagnosticEmptyRequestV1"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDiagnosticTestRunV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                },
                "ETag": {
                  "description": "Diagnostic job identity and monotonic state revision.",
                  "schema": {
                    "type": "string"
                  }
                },
                "Location": {
                  "description": "Canonical project, evaluator, exact version and job URL.",
                  "schema": {
                    "type": "string"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Request cancellation of this exact diagnostic job. Requires current PUSH_QUALITY_PROFILE_EDIT, rechecked before mutation; no global edit right, source read or healthy model required. Available while launch is disabled. Server-owned idempotent state transition; preserves completed results and confirmed/late spend, never refunds an unresolved provider call. Project access and current PUSH_QUALITY_PROFILE_READ are required on every request. Responses are metadata-only and never contain internal execution material, prompts, input/oracle values, actor identities, approval tokens, leases or provider exchanges. Diagnostic results are not independent control/readiness evidence."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/retry": {
        "post": {
          "operationId": "retryPushEvaluatorDiagnosticTestRun",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "versionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 255,
                "description": "Nonblank, no control characters. Opaque operation key; never echoed or stored as plaintext."
              }
            }
          ],
          "requestBody": {
            "required": false,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PushEvaluatorDiagnosticEmptyRequestV1"
                }
              }
            }
          },
          "responses": {
            "202": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDiagnosticTestRunV1"
                  }
                }
              },
              "headers": {
                "Cache-Control": {
                  "schema": {
                    "type": "string",
                    "enum": [
                      "no-store"
                    ]
                  }
                },
                "ETag": {
                  "description": "Diagnostic job identity and monotonic state revision.",
                  "schema": {
                    "type": "string"
                  }
                },
                "Location": {
                  "description": "Canonical project, evaluator, exact version and job URL.",
                  "schema": {
                    "type": "string"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          },
          "description": "Create one idempotent child job for only FAILED items of a terminal parent. Requires PUSH_QUALITY_PROFILE_EDIT plus admin-control-plane PUSH_QUALITY_PROMPT_EDIT and both launch flags. Revalidates exact source, saved version and dependency fingerprint; drift returns 409 without silently adopting new dependencies. Parent, dataset, version, references and selection cannot be overridden by the body. No provider dispatch in this HTTP operation. Project access and current PUSH_QUALITY_PROFILE_READ are required on every request. Responses are metadata-only and never contain internal execution material, prompts, input/oracle values, actor identities, approval tokens, leases or provider exchanges. Diagnostic results are not independent control/readiness evidence."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/usages": {
        "get": {
          "operationId": "getPushEvaluatorUsages",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorUsageV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{policyVersion}": {
        "get": {
          "operationId": "getPushEvaluatorVersion",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "$ref": "#/components/parameters/EvaluatorPolicyVersion"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluator-capabilities": {
        "get": {
          "operationId": "getPushEvaluatorCapabilities",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorCapabilitiesV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/review-feedback": {
        "get": {
          "operationId": "listPushEvaluatorReviewFeedback",
          "tags": [
            "Push Evaluator Review Feedback"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "cursor",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 1,
                "maximum": 50,
                "default": 20
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorReviewFeedbackPageV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        },
        "post": {
          "operationId": "createPushEvaluatorReviewFeedback",
          "tags": [
            "Push Evaluator Review Feedback"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 200
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/CreatePushEvaluatorReviewFeedbackRequestV1"
                }
              }
            }
          },
          "responses": {
            "201": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorReviewFeedbackV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/review-feedback/{feedbackId}/supersede": {
        "post": {
          "operationId": "supersedePushEvaluatorReviewFeedback",
          "tags": [
            "Push Evaluator Review Feedback"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "feedbackId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 200
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/CreatePushEvaluatorReviewFeedbackRequestV1"
                }
              }
            }
          },
          "responses": {
            "201": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorReviewFeedbackV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      },
      "/api/v1/push-evaluators/{evaluatorCode}/archive": {
        "post": {
          "operationId": "archiveGlobalPushEvaluator",
          "tags": [
            "Push Evaluator Global Catalog"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/EvaluatorCode"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushGlobalEvaluatorDetailV1"
                  }
                }
              }
            },
            "400": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "401": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "403": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "404": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "409": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "412": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "422": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "428": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "429": {
              "$ref": "#/components/responses/PushQualityError"
            },
            "503": {
              "$ref": "#/components/responses/PushQualityError"
            }
          }
        }
      }
    },
    "schemas": {
      "PushEvaluatorMechanismV1": {
        "type": "string",
        "enum": [
          "DETERMINISTIC",
          "SEMANTIC",
          "HYBRID",
          "REFERENCE_CONTEXT"
        ]
      },
      "PushEvaluatorAuthorityV1": {
        "type": "string",
        "enum": [
          "DECISION_ELIGIBLE",
          "ADVISORY_ONLY",
          "DEFERRED"
        ]
      },
      "PushEvaluatorApplicabilityV1": {
        "type": "string",
        "enum": [
          "ALWAYS",
          "BOTH_PARTS_PRESENT",
          "ADDRESS_PRESENT",
          "UNFAMILIAR_TERM_PRESENT",
          "CLAIM_PRESENT",
          "PROMOTION_CONTEXT",
          "DISCOUNT_PRESENT",
          "NUMBER_PRESENT",
          "BRAND_PRESENT",
          "EMOJI_PRESENT",
          "COUNTRY_POLICY_AVAILABLE",
          "HOLIDAY_REFERENCE_PRESENT",
          "HEALTH_CLAIM_PRESENT",
          "ALCOHOL_REFERENCE_PRESENT",
          "CULTURAL_REFERENCE_PRESENT",
          "REFERENCE_MATCH_PRESENT"
        ]
      },
      "PushEvaluatorMissingContextOutcomeV1": {
        "type": "string",
        "enum": [
          "NO_CONTEXT_REQUIRED",
          "NOT_APPLICABLE",
          "REVIEW",
          "REVIEW_FACT_CHECK",
          "DEFERRED"
        ]
      },
      "PushEvaluatorOutcomeMappingV1": {
        "type": "string",
        "enum": [
          "BINARY_DETERMINISTIC_100_0",
          "NUMERIC_LLM_SCORE",
          "ADVISORY_NO_SCORE",
          "DEFERRED_NO_SCORE"
        ]
      },
      "PushEvaluatorPenaltySeverityV1": {
        "type": "string",
        "enum": [
          "LOW",
          "MEDIUM",
          "HIGH"
        ]
      },
      "PushEvaluatorSourceStatusV1": {
        "type": "string",
        "enum": [
          "RULE_MAPPED",
          "ADVISORY_ONLY",
          "DEFERRED",
          "CONFLICT",
          "SOURCE_GAP"
        ]
      },
      "PushEvaluatorReferenceVersionFieldV1": {
        "type": "string",
        "enum": [
          "EDITORIAL_LEXICON_VERSION",
          "PAIN_WORD_LIST_VERSION",
          "BRAND_DICTIONARY_VERSION",
          "EMOJI_POLICY_VERSION",
          "HOLIDAY_POLICY_VERSION",
          "COUNTRY_POLICY_VERSION",
          "LEGAL_REFERENCE_VERSION",
          "PRODUCT_CATALOG_SNAPSHOT_ID"
        ]
      },
      "PushEvaluatorPolicyRefV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "policyId": {
            "type": "string"
          },
          "policyVersion": {
            "type": "string"
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "ruleCatalogDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "policyId",
          "policyVersion",
          "policyDigest",
          "ruleCatalogDigest"
        ]
      },
      "PushEvaluatorVersionRefV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "policyId": {
            "type": "string"
          },
          "policyVersion": {
            "type": "string"
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "definitionDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "policyId",
          "policyVersion",
          "policyDigest",
          "evaluatorCode",
          "evaluatorVersionId",
          "definitionDigest"
        ]
      },
      "PushEvaluatorResultContractV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "valueKind": {
            "type": "string",
            "enum": [
              "CATEGORICAL",
              "NUMERIC",
              "ADVISORY"
            ]
          },
          "direction": {
            "type": "string",
            "enum": [
              "HIGHER_IS_BETTER",
              "NEUTRAL"
            ]
          },
          "categories": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "specialStates": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "outcomeMapping": {
            "$ref": "#/components/schemas/PushEvaluatorOutcomeMappingV1"
          },
          "evidenceRequired": {
            "type": "boolean"
          },
          "reasoningStored": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "scoreScale": {
            "$ref": "#/components/schemas/PushEvaluatorScoreScaleV1",
            "nullable": true
          }
        },
        "required": [
          "valueKind",
          "direction",
          "categories",
          "specialStates",
          "outcomeMapping",
          "evidenceRequired",
          "reasoningStored",
          "scoreScale"
        ]
      },
      "PushEvaluatorUsageSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "available": {
            "type": "boolean"
          },
          "publishedProfileCount": {
            "type": "integer",
            "minimum": 0
          },
          "activeDraftCount": {
            "type": "integer",
            "minimum": 0
          },
          "defaultProfileCount": {
            "type": "integer",
            "minimum": 0
          },
          "historicalPublishedProfileCount": {
            "type": "integer",
            "minimum": 0
          },
          "resolutionMode": {
            "type": "string",
            "enum": [
              "EXPLICIT",
              "INHERITED_FROM_GROUP"
            ]
          },
          "reasonCode": {
            "type": "string"
          }
        },
        "required": [
          "available",
          "publishedProfileCount",
          "activeDraftCount",
          "defaultProfileCount",
          "historicalPublishedProfileCount",
          "resolutionMode",
          "reasonCode"
        ]
      },
      "PushEvaluatorActionV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "code": {
            "type": "string",
            "enum": [
              "VIEW_DETAIL"
            ]
          },
          "allowed": {
            "type": "boolean"
          },
          "href": {
            "type": "string"
          },
          "reasonCode": {
            "type": "string"
          }
        },
        "required": [
          "code",
          "allowed",
          "href",
          "reasonCode"
        ]
      },
      "PushEvaluatorSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "lifecycleState": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorLifecycleStateV1"
          },
          "definitionRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "definitionEtag": {
            "type": "string"
          },
          "familyCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
          },
          "label": {
            "type": "string"
          },
          "description": {
            "type": "string"
          },
          "mechanisms": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorMechanismV1"
            },
            "minItems": 1
          },
          "resultContract": {
            "$ref": "#/components/schemas/PushEvaluatorResultContractV1"
          },
          "authority": {
            "$ref": "#/components/schemas/PushEvaluatorAuthorityV1"
          },
          "applicability": {
            "$ref": "#/components/schemas/PushEvaluatorApplicabilityV1"
          },
          "missingContextOutcome": {
            "$ref": "#/components/schemas/PushEvaluatorMissingContextOutcomeV1"
          },
          "severity": {
            "$ref": "#/components/schemas/PushEvaluatorPenaltySeverityV1"
          },
          "referenceRequired": {
            "type": "boolean"
          },
          "requiredReferenceTypes": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "COUNTRY_POLICY",
                "HOLIDAY_POLICY",
                "LEGAL_REFERENCE",
                "EMOJI_COMPATIBILITY_POLICY",
                "PRODUCT_CATALOG",
                "EDITORIAL_LEXICON",
                "PAIN_WORD_LIST",
                "BRAND_DICTIONARY",
                "WORD_REPLACEMENTS",
                "EXCEPTIONS",
                "EMOJI_ALLOWLIST"
              ]
            }
          },
          "versionRef": {
            "$ref": "#/components/schemas/PushEvaluatorVersionRefV1"
          },
          "maintainer": {
            "type": "string"
          },
          "sourceStatus": {
            "$ref": "#/components/schemas/PushEvaluatorSourceStatusV1"
          },
          "usageSummary": {
            "$ref": "#/components/schemas/PushEvaluatorUsageSummaryV1"
          },
          "actions": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorActionV1"
            },
            "minItems": 1
          }
        },
        "required": [
          "evaluatorCode",
          "lifecycleState",
          "definitionRevision",
          "definitionEtag",
          "familyCode",
          "label",
          "description",
          "mechanisms",
          "resultContract",
          "authority",
          "applicability",
          "missingContextOutcome",
          "severity",
          "referenceRequired",
          "requiredReferenceTypes",
          "versionRef",
          "maintainer",
          "sourceStatus",
          "usageSummary",
          "actions"
        ]
      },
      "PushEvaluatorFacetOptionV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "value": {
            "type": "string"
          },
          "count": {
            "type": "integer",
            "minimum": 0
          }
        },
        "required": [
          "value",
          "count"
        ]
      },
      "PushEvaluatorFacetsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "families": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorFacetOptionV1"
            }
          },
          "mechanisms": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorFacetOptionV1"
            }
          },
          "authorities": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorFacetOptionV1"
            }
          },
          "applicabilities": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorFacetOptionV1"
            }
          },
          "sourceStatuses": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorFacetOptionV1"
            }
          },
          "lifecycleStates": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorFacetOptionV1"
            }
          }
        },
        "required": [
          "families",
          "mechanisms",
          "authorities",
          "applicabilities",
          "sourceStatuses",
          "lifecycleStates"
        ]
      },
      "PushEvaluatorCatalogV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-catalog-api-v1"
            ]
          },
          "catalogVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-catalog-ru-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "locale": {
            "type": "string",
            "enum": [
              "ru-RU"
            ]
          },
          "generatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "currentPolicyRef": {
            "$ref": "#/components/schemas/PushEvaluatorPolicyRefV1"
          },
          "total": {
            "type": "integer",
            "minimum": 0
          },
          "filteredTotal": {
            "type": "integer",
            "minimum": 0
          },
          "limit": {
            "type": "integer",
            "minimum": 1,
            "maximum": 100
          },
          "offset": {
            "type": "integer",
            "minimum": 0
          },
          "filters": {
            "type": "object",
            "additionalProperties": {
              "type": "string"
            }
          },
          "facets": {
            "$ref": "#/components/schemas/PushEvaluatorFacetsV1"
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorSummaryV1"
            }
          }
        },
        "required": [
          "contractVersion",
          "catalogVersion",
          "projectId",
          "locale",
          "generatedAt",
          "currentPolicyRef",
          "total",
          "filteredTotal",
          "limit",
          "offset",
          "filters",
          "facets",
          "items"
        ]
      },
      "PushEvaluatorSourceClauseRefV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "sourceClauseId": {
            "type": "string"
          },
          "positiveExampleRef": {
            "type": "string"
          },
          "negativeExampleRef": {
            "type": "string"
          },
          "exceptionRef": {
            "type": "string"
          }
        },
        "required": [
          "sourceClauseId",
          "positiveExampleRef",
          "negativeExampleRef",
          "exceptionRef"
        ]
      },
      "PushEvaluatorOwnershipV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "sourceDecisionOwner": {
            "type": "string"
          },
          "findingOwner": {
            "type": "string"
          },
          "penaltyOwner": {
            "type": "string"
          }
        },
        "required": [
          "sourceDecisionOwner",
          "findingOwner",
          "penaltyOwner"
        ]
      },
      "PushEvaluatorImplementationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "mechanisms": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorMechanismV1"
            },
            "minItems": 1
          },
          "deterministicImplementationVersion": {
            "type": "string"
          },
          "semanticTaskType": {
            "type": "string"
          },
          "promptView": {
            "type": "string"
          },
          "executableCodeExposed": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "mechanisms",
          "deterministicImplementationVersion",
          "semanticTaskType",
          "promptView",
          "executableCodeExposed"
        ]
      },
      "PushEvaluatorSecurityDisclosureV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "rawPromptIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "protectedEnvelopeIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "providerPayloadIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "chainOfThoughtIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "rawPromptIncluded",
          "protectedEnvelopeIncluded",
          "providerPayloadIncluded",
          "chainOfThoughtIncluded"
        ]
      },
      "PushEvaluatorDetailV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "summary": {
            "$ref": "#/components/schemas/PushEvaluatorSummaryV1"
          },
          "contextRequirements": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "referenceRequirements": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorReferenceVersionFieldV1"
            }
          },
          "ownership": {
            "$ref": "#/components/schemas/PushEvaluatorOwnershipV1"
          },
          "sourceClauses": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorSourceClauseRefV1"
            },
            "minItems": 1
          },
          "implementation": {
            "$ref": "#/components/schemas/PushEvaluatorImplementationV1"
          },
          "versionHistory": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorVersionRefV1"
            },
            "minItems": 1
          },
          "securityDisclosure": {
            "$ref": "#/components/schemas/PushEvaluatorSecurityDisclosureV1"
          }
        },
        "required": [
          "summary",
          "contextRequirements",
          "referenceRequirements",
          "ownership",
          "sourceClauses",
          "implementation",
          "versionHistory",
          "securityDisclosure"
        ]
      },
      "PushEvaluatorCapabilityV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "code": {
            "type": "string",
            "enum": [
              "READ_LIBRARY",
              "VIEW_EVALUATOR_DETAIL",
              "VIEW_EVALUATOR_USAGE",
              "VIEW_RAW_EVALUATOR_PROMPT",
              "CONFIGURE_EVALUATOR_IN_PROFILE"
            ]
          },
          "allowed": {
            "type": "boolean"
          },
          "requiredPermission": {
            "type": "string"
          },
          "reasonCode": {
            "type": "string"
          }
        },
        "required": [
          "code",
          "allowed",
          "requiredPermission",
          "reasonCode"
        ]
      },
      "PushEvaluatorCapabilitiesV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-catalog-api-v1"
            ]
          },
          "readOnly": {
            "type": "boolean"
          },
          "operations": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorCapabilityV1"
            },
            "minItems": 1
          }
        },
        "required": [
          "projectId",
          "contractVersion",
          "readOnly",
          "operations"
        ]
      },
      "PushEvaluatorUsageRowV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "kind": {
            "type": "string",
            "enum": [
              "ACTIVE_DRAFT",
              "PUBLISHED",
              "HISTORICAL"
            ]
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "draftId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "version": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "profileName": {
            "type": "string"
          },
          "defaultProfile": {
            "type": "boolean"
          },
          "resolutionMode": {
            "type": "string",
            "enum": [
              "EXPLICIT",
              "INHERITED_FROM_GROUP"
            ]
          },
          "href": {
            "type": "string"
          },
          "declaredEvaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "bindingMode": {
            "type": "string",
            "enum": [
              "PINNED",
              "UNRESOLVED"
            ]
          },
          "resolutionSource": {
            "type": "string",
            "enum": [
              "DRAFT_EXACT_VERSION",
              "PUBLICATION_SNAPSHOT",
              "EVALUATOR_PUBLICATION",
              "UNAVAILABLE"
            ]
          },
          "resolutionReasonCode": {
            "type": "string"
          },
          "draftRevision": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "profileFingerprint": {
            "type": "string",
            "nullable": true
          },
          "definitionDigest": {
            "type": "string",
            "nullable": true
          },
          "promptDigest": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "kind",
          "profileFamilyId",
          "profileId",
          "draftId",
          "version",
          "profileName",
          "defaultProfile",
          "resolutionMode",
          "href",
          "declaredEvaluatorVersionId",
          "evaluatorVersionId",
          "evaluatorVersion",
          "bindingMode",
          "resolutionSource",
          "resolutionReasonCode",
          "draftRevision",
          "profileFingerprint",
          "definitionDigest",
          "promptDigest"
        ]
      },
      "PushEvaluatorUsageV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "policyVersion": {
            "type": "string"
          },
          "summary": {
            "$ref": "#/components/schemas/PushEvaluatorUsageSummaryV1"
          },
          "rows": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorUsageRowV1"
            }
          }
        },
        "required": [
          "projectId",
          "evaluatorCode",
          "policyVersion",
          "summary",
          "rows"
        ]
      },
      "PushEvaluatorPromptModelBindingV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "mode": {
            "type": "string",
            "enum": [
              "PROJECT_DEFAULT",
              "PINNED"
            ]
          },
          "modelRef": {
            "type": "string",
            "maxLength": 200,
            "nullable": true
          },
          "bindingVersion": {
            "type": "string",
            "maxLength": 80
          }
        },
        "required": [
          "mode",
          "bindingVersion"
        ]
      },
      "PushEvaluatorRuntimeConfigurationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "configurationVersion": {
            "type": "string",
            "enum": [
              "push-configurable-evaluator-runtime-v1",
              "push-configurable-evaluator-runtime-v2"
            ]
          },
          "mechanism": {
            "type": "string",
            "enum": [
              "LLM",
              "DETERMINISTIC"
            ]
          },
          "inputs": {
            "type": "array",
            "minItems": 1,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorInputVariableV1"
            }
          },
          "output": {
            "$ref": "#/components/schemas/PushEvaluatorOutputConfigurationV1"
          },
          "failureAction": {
            "type": "string",
            "enum": [
              "MARK_FAILED",
              "REVIEW",
              "ABSTAIN"
            ]
          },
          "applicabilityPolicy": {
            "$ref": "#/components/schemas/PushEvaluatorApplicabilityPolicyV1"
          },
          "deterministicConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorDeterministicConfigurationV1"
          }
        },
        "required": [
          "configurationVersion",
          "mechanism",
          "inputs",
          "output",
          "failureAction"
        ]
      },
      "PushEvaluatorInputVariableV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "name": {
            "type": "string",
            "pattern": "^[a-z][a-z0-9_]{0,63}$"
          },
          "source": {
            "type": "string",
            "enum": [
              "TITLE",
              "DESCRIPTION",
              "INSIGHT_TITLE",
              "INSIGHT_DESCRIPTION",
              "CAMPAIGN_CONTEXT",
              "PROJECT_REFERENCE"
            ]
          },
          "required": {
            "type": "boolean"
          },
          "referenceType": {
            "type": "string",
            "enum": [
              "COUNTRY_POLICY",
              "HOLIDAY_POLICY",
              "LEGAL_REFERENCE",
              "EMOJI_COMPATIBILITY_POLICY",
              "PRODUCT_CATALOG",
              "EDITORIAL_LEXICON",
              "PAIN_WORD_LIST",
              "BRAND_DICTIONARY",
              "WORD_REPLACEMENTS",
              "EXCEPTIONS",
              "EMOJI_ALLOWLIST"
            ],
            "description": "Required only for PROJECT_REFERENCE; absent otherwise."
          },
          "referenceVersionId": {
            "type": "string",
            "format": "uuid",
            "description": "Exact published dictionary version UUID. Required only for PROJECT_REFERENCE; absent otherwise."
          }
        },
        "required": [
          "name",
          "source",
          "required"
        ]
      },
      "PushEvaluatorOutputConfigurationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "configurable-evaluator-v1",
              "configurable-evaluator-score-v2"
            ]
          },
          "allowedOutcomes": {
            "type": "array",
            "uniqueItems": true,
            "items": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{0,63}$"
            }
          },
          "evidenceRequired": {
            "type": "boolean"
          },
          "scoreScale": {
            "$ref": "#/components/schemas/PushEvaluatorScoreScaleV1"
          }
        },
        "required": [
          "schemaVersion",
          "evidenceRequired"
        ]
      },
      "PushEvaluatorExecutionSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "profileName": {
            "type": "string"
          },
          "profileVersion": {
            "type": "integer",
            "minimum": 1
          },
          "familyCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "mechanisms": {
            "type": "array",
            "minItems": 1,
            "items": {
              "type": "string"
            }
          },
          "runStatus": {
            "type": "string",
            "enum": [
              "VALIDATING",
              "EVALUATING",
              "AGGREGATING",
              "COMPLETED",
              "FAILED",
              "CANCELLED"
            ]
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "outcomeState": {
            "type": "string",
            "enum": [
              "NO_VIOLATIONS",
              "VIOLATIONS_FOUND",
              "SCORED",
              "INCOMPLETE",
              "FAILED",
              "CANCELLED"
            ]
          },
          "runVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "totalRows": {
            "type": "integer",
            "minimum": 0
          },
          "processedRows": {
            "type": "integer",
            "minimum": 0
          },
          "findingCount": {
            "type": "integer",
            "minimum": 0
          },
          "semanticAttemptCount": {
            "type": "integer",
            "minimum": 0
          },
          "inputTokens": {
            "type": "integer",
            "minimum": 0
          },
          "outputTokens": {
            "type": "integer",
            "minimum": 0
          },
          "latencyMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "latestSemanticAttemptId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "sharedSemanticTrace": {
            "type": "boolean"
          },
          "startedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "runHref": {
            "type": "string"
          },
          "resultSchemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-result-envelope-v1",
              "push-evaluator-result-envelope-v2"
            ],
            "nullable": true
          },
          "averageScore": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "scoreCoverage": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "usageAttribution": {
            "$ref": "#/components/schemas/PushEvaluatorUsageAttributionSummaryV1",
            "nullable": true
          }
        },
        "required": [
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "runId",
          "profileId",
          "profileName",
          "profileVersion",
          "familyCode",
          "mechanisms",
          "runStatus",
          "sourceState",
          "outcomeState",
          "totalRows",
          "processedRows",
          "findingCount",
          "semanticAttemptCount",
          "inputTokens",
          "outputTokens",
          "latencyMillis",
          "sharedSemanticTrace",
          "startedAt",
          "runHref"
        ]
      },
      "PushEvaluatorExecutionPageV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-execution-history-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionSummaryV1"
            }
          },
          "nextCursor": {
            "type": "string",
            "nullable": true
          },
          "limit": {
            "type": "integer",
            "minimum": 1,
            "maximum": 100
          }
        },
        "required": [
          "contractVersion",
          "projectId",
          "evaluatorCode",
          "items",
          "limit"
        ]
      },
      "PushEvaluatorExecutionDetailV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-execution-history-v1"
            ]
          },
          "execution": {
            "$ref": "#/components/schemas/PushEvaluatorExecutionSummaryV1"
          },
          "rows": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionRowV1"
            }
          },
          "llmExchanges": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorLlmExchangeV1"
            }
          },
          "immutableSourceProjection": {
            "type": "boolean",
            "enum": [
              true
            ]
          },
          "rawPushIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "providerPayloadIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "chainOfThoughtIncluded": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "contractVersion",
          "execution",
          "rows",
          "llmExchanges",
          "immutableSourceProjection",
          "rawPushIncluded",
          "providerPayloadIncluded",
          "chainOfThoughtIncluded"
        ]
      },
      "PushEvaluatorPlanBindingV1": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "familyCode": {
            "type": "string"
          },
          "taskType": {
            "type": "string"
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "familyCode",
          "taskType"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorPlanLineageV1": {
        "type": "object",
        "properties": {
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "publicationVersion": {
            "type": "string"
          },
          "executionPlanDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "bindings": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorPlanBindingV1"
            }
          }
        },
        "required": [
          "profileId",
          "profileFamilyId",
          "profileVersion",
          "publicationVersion",
          "executionPlanDigest",
          "bindings"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorPromptModelConfigurationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "temperature": {
            "type": "number",
            "minimum": 0,
            "maximum": 2
          },
          "maxOutputTokens": {
            "type": "integer",
            "minimum": 64,
            "maximum": 16384
          }
        },
        "required": [
          "temperature",
          "maxOutputTokens"
        ]
      },
      "PushEvaluatorExecutionFindingV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "findingId": {
            "type": "string",
            "format": "uuid"
          },
          "severity": {
            "type": "string"
          },
          "verificationStatus": {
            "type": "string"
          },
          "evidence": {
            "nullable": true
          },
          "details": {
            "type": "object",
            "additionalProperties": true
          }
        },
        "required": [
          "findingId",
          "severity",
          "verificationStatus",
          "evidence",
          "details"
        ]
      },
      "PushEvaluatorExecutionRowV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "minimum": 1
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "inputValues": {
            "type": "object",
            "additionalProperties": true
          },
          "result": {
            "type": "object",
            "additionalProperties": true
          },
          "findings": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionFindingV1"
            }
          }
        },
        "required": [
          "rowId",
          "rowNumber",
          "sourceState",
          "inputValues",
          "result",
          "findings"
        ]
      },
      "PushGlobalEvaluatorEvidenceV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "field": {
            "type": "string",
            "enum": [
              "title",
              "description",
              "insight_title",
              "insight_description"
            ]
          },
          "exactExcerpt": {
            "type": "string",
            "minLength": 1,
            "maxLength": 512
          }
        },
        "required": [
          "field",
          "exactExcerpt"
        ]
      },
      "PushGlobalEvaluatorExampleV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "kind": {
            "type": "string",
            "enum": [
              "COMPLIANT",
              "VIOLATION",
              "NEAR_MISS",
              "EXCEPTION",
              "MISSING_CONTEXT",
              "GOOD",
              "BAD",
              "BOUNDARY",
              "REFERENCE",
              "MISSING_REFERENCE"
            ]
          },
          "title": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1024
          },
          "description": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2048
          },
          "context": {
            "type": "object",
            "additionalProperties": {
              "type": "string",
              "maxLength": 2000
            }
          },
          "expectedOutcome": {
            "type": "string",
            "enum": [
              "COMPLIANT",
              "MINOR_DEVIATION",
              "MAJOR_DEVIATION",
              "VIOLATION",
              "REVIEW",
              "ABSTAIN"
            ],
            "nullable": true
          },
          "expectedReasonCodes": {
            "type": "array",
            "maxItems": 8,
            "items": {
              "type": "string",
              "enum": [
                "RULE_COMPLIANT",
                "MINOR_DEVIATION_OBSERVED",
                "MAJOR_DEVIATION_OBSERVED",
                "RULE_VIOLATION_OBSERVED",
                "MANUAL_REVIEW_REQUIRED"
              ]
            }
          },
          "expectedEvidence": {
            "type": "array",
            "maxItems": 4,
            "items": {
              "$ref": "#/components/schemas/PushGlobalEvaluatorEvidenceV1"
            }
          },
          "expectedScore": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "expectedReason": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000,
            "nullable": true
          },
          "exactDecisionBoundary": {
            "type": "boolean"
          }
        },
        "required": [
          "kind",
          "title",
          "description",
          "context",
          "expectedOutcome",
          "expectedReasonCodes",
          "expectedEvidence",
          "expectedScore",
          "expectedReason"
        ]
      },
      "PushGlobalEvaluatorContentV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contentVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-template-content-v1",
              "push-evaluator-template-content-v2",
              "push-evaluator-template-content-v3",
              "push-evaluator-template-content-v4",
              "push-evaluator-template-content-v5"
            ]
          },
          "objective": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          },
          "applicability": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            }
          },
          "violationCriteria": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            },
            "minItems": 1
          },
          "compliantCriteria": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            },
            "minItems": 1
          },
          "exclusions": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            }
          },
          "exceptions": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            }
          },
          "requiredContext": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            }
          },
          "requiredReferenceTypes": {
            "type": "array",
            "uniqueItems": true,
            "items": {
              "type": "string",
              "enum": [
                "COUNTRY_POLICY",
                "HOLIDAY_POLICY",
                "LEGAL_REFERENCE",
                "EMOJI_COMPATIBILITY_POLICY",
                "PRODUCT_CATALOG",
                "EDITORIAL_LEXICON",
                "PAIN_WORD_LIST",
                "BRAND_DICTIONARY",
                "WORD_REPLACEMENTS",
                "EXCEPTIONS",
                "EMOJI_ALLOWLIST"
              ]
            }
          },
          "missingContextOutcome": {
            "type": "string",
            "enum": [
              "NO_CONTEXT_REQUIRED",
              "NOT_APPLICABLE",
              "REVIEW",
              "REVIEW_FACT_CHECK",
              "DEFERRED"
            ]
          },
          "examples": {
            "type": "array",
            "maxItems": 16,
            "items": {
              "$ref": "#/components/schemas/PushGlobalEvaluatorExampleV1"
            }
          },
          "rendererConfiguration": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorRendererConfigurationV1",
            "nullable": true
          },
          "numericRubric": {
            "$ref": "#/components/schemas/PushEvaluatorNumericRubricV1",
            "nullable": true
          },
          "sourceTrace": {
            "$ref": "#/components/schemas/PushEvaluatorSourceTraceV1",
            "nullable": true
          }
        },
        "required": [
          "contentVersion",
          "objective",
          "applicability",
          "violationCriteria",
          "compliantCriteria",
          "exclusions",
          "exceptions",
          "requiredContext",
          "missingContextOutcome",
          "examples"
        ]
      },
      "PushGlobalEvaluatorDefinitionSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          },
          "familyCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 200
          },
          "description": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          },
          "executionMechanism": {
            "type": "string",
            "enum": [
              "LLM",
              "DETERMINISTIC"
            ],
            "nullable": true
          },
          "lifecycleState": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorLifecycleStateV1"
          },
          "definitionRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "currentVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "productionVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "evaluatorCode",
          "familyCode",
          "label",
          "description",
          "executionMechanism",
          "lifecycleState",
          "definitionRevision",
          "currentVersionId",
          "productionVersionId",
          "createdAt",
          "updatedAt"
        ]
      },
      "PushGlobalEvaluatorVersionSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "versionId": {
            "type": "string",
            "format": "uuid"
          },
          "version": {
            "type": "integer",
            "minimum": 1
          },
          "baseVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "promptDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "current": {
            "type": "boolean"
          },
          "production": {
            "type": "boolean"
          },
          "createdBy": {
            "type": "string",
            "minLength": 1,
            "maxLength": 255
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "versionId",
          "version",
          "baseVersionId",
          "contentDigest",
          "promptDigest",
          "current",
          "production",
          "createdBy",
          "createdAt"
        ]
      },
      "PushGlobalEvaluatorVersionV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-global-evaluator-contract-v1"
            ]
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          },
          "familyCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 200
          },
          "description": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          },
          "lifecycleState": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorLifecycleStateV1"
          },
          "definitionRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "versionId": {
            "type": "string",
            "format": "uuid"
          },
          "version": {
            "type": "integer",
            "minimum": 1
          },
          "baseVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "content": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorContentV1"
          },
          "compiledPrompt": {
            "type": "string",
            "minLength": 1,
            "maxLength": 16384
          },
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "promptDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "modelConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorPromptModelConfigurationV1"
          },
          "runtimeConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorRuntimeConfigurationV1"
          },
          "lintIssues": {
            "type": "array",
            "maxItems": 128,
            "items": {
              "$ref": "#/components/schemas/PushProfilePromptLintIssue"
            }
          },
          "current": {
            "type": "boolean"
          },
          "production": {
            "type": "boolean"
          },
          "createdBy": {
            "type": "string",
            "minLength": 1,
            "maxLength": 255
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "contractVersion",
          "evaluatorCode",
          "familyCode",
          "label",
          "description",
          "lifecycleState",
          "definitionRevision",
          "versionId",
          "version",
          "baseVersionId",
          "content",
          "compiledPrompt",
          "contentDigest",
          "promptDigest",
          "modelConfiguration",
          "runtimeConfiguration",
          "lintIssues",
          "current",
          "production",
          "createdBy",
          "createdAt"
        ]
      },
      "PushGlobalEvaluatorDetailV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-global-evaluator-contract-v1"
            ]
          },
          "definition": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorDefinitionSummaryV1"
          },
          "versions": {
            "type": "array",
            "maxItems": 10000,
            "items": {
              "$ref": "#/components/schemas/PushGlobalEvaluatorVersionSummaryV1"
            }
          }
        },
        "required": [
          "contractVersion",
          "definition",
          "versions"
        ]
      },
      "PushGlobalEvaluatorCatalogV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-global-evaluator-contract-v1"
            ]
          },
          "evaluators": {
            "type": "array",
            "maxItems": 10000,
            "items": {
              "$ref": "#/components/schemas/PushGlobalEvaluatorDefinitionSummaryV1"
            }
          }
        },
        "required": [
          "contractVersion",
          "evaluators"
        ]
      },
      "PushGlobalEvaluatorPreviewV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-global-evaluator-contract-v1"
            ]
          },
          "content": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorContentV1"
          },
          "compiledPrompt": {
            "type": "string",
            "minLength": 1,
            "maxLength": 16384
          },
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "promptDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "lintIssues": {
            "type": "array",
            "maxItems": 128,
            "items": {
              "$ref": "#/components/schemas/PushProfilePromptLintIssue"
            }
          }
        },
        "required": [
          "contractVersion",
          "content",
          "compiledPrompt",
          "contentDigest",
          "promptDigest",
          "lintIssues"
        ]
      },
      "CreatePushGlobalEvaluatorRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          },
          "familyCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 200
          },
          "description": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          }
        },
        "required": [
          "evaluatorCode",
          "familyCode",
          "label",
          "description"
        ]
      },
      "UpdatePushGlobalEvaluatorRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 200
          },
          "description": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          }
        },
        "required": [
          "label",
          "description"
        ]
      },
      "PreviewPushGlobalEvaluatorRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "content": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorContentV1"
          },
          "runtimeConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorRuntimeConfigurationV1"
          }
        },
        "required": [
          "content",
          "runtimeConfiguration"
        ]
      },
      "CreatePushGlobalEvaluatorVersionRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "baseVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "content": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorContentV1"
          },
          "modelConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorPromptModelConfigurationV1"
          },
          "runtimeConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorRuntimeConfigurationV1"
          }
        },
        "required": [
          "baseVersionId",
          "content",
          "modelConfiguration",
          "runtimeConfiguration"
        ]
      },
      "MovePushGlobalEvaluatorLabelRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "versionId": {
            "type": "string",
            "format": "uuid"
          }
        },
        "required": [
          "versionId"
        ]
      },
      "ActivatePushGlobalEvaluatorRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "versionId": {
            "type": "string",
            "format": "uuid"
          }
        },
        "required": [
          "versionId"
        ]
      },
      "PushGlobalEvaluatorMissingContextDecisionsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "noContextRequired": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "notApplicable": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "review": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "reviewFactCheck": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "deferred": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          }
        },
        "required": [
          "noContextRequired",
          "notApplicable",
          "review",
          "reviewFactCheck",
          "deferred"
        ]
      },
      "PushGlobalEvaluatorRendererConfigurationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "configurationVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-template-renderer-configuration-v1",
              "push-evaluator-template-renderer-configuration-v2",
              "push-evaluator-template-renderer-configuration-v3"
            ]
          },
          "promptTemplate": {
            "type": "string",
            "minLength": 1,
            "maxLength": 12000
          },
          "additionalInstructions": {
            "type": "string",
            "maxLength": 12000,
            "nullable": true
          },
          "listItemTemplate": {
            "type": "string",
            "minLength": 1,
            "maxLength": 500
          },
          "emptyListText": {
            "type": "string",
            "minLength": 1,
            "maxLength": 500
          },
          "exampleTemplate": {
            "type": "string",
            "minLength": 1,
            "maxLength": 4000
          },
          "contextEntryTemplate": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "evidenceTemplate": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "missingContextDecisions": {
            "$ref": "#/components/schemas/PushGlobalEvaluatorMissingContextDecisionsV1"
          },
          "anchorTemplate": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000,
            "nullable": true
          }
        },
        "required": [
          "configurationVersion",
          "promptTemplate",
          "additionalInstructions",
          "listItemTemplate",
          "emptyListText",
          "exampleTemplate",
          "contextEntryTemplate",
          "evidenceTemplate",
          "missingContextDecisions",
          "anchorTemplate"
        ]
      },
      "PushEvaluatorScoreAnchorV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "value": {
            "type": "number",
            "minimum": 0,
            "maximum": 1
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 120
          },
          "description": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          }
        },
        "required": [
          "value",
          "label",
          "description"
        ]
      },
      "PushEvaluatorScoreScaleV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "scaleVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-score-scale-v1",
              "push-evaluator-score-scale-v2"
            ]
          },
          "direction": {
            "type": "string",
            "enum": [
              "HIGHER_IS_BETTER"
            ]
          },
          "mode": {
            "type": "string",
            "enum": [
              "BINARY",
              "CONTINUOUS"
            ]
          },
          "allowedValues": {
            "type": "array",
            "minItems": 0,
            "maxItems": 21,
            "uniqueItems": true,
            "items": {
              "type": "number",
              "minimum": 0,
              "maximum": 1
            }
          },
          "anchors": {
            "type": "array",
            "minItems": 2,
            "maxItems": 21,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorScoreAnchorV1"
            }
          }
        },
        "required": [
          "scaleVersion",
          "direction",
          "allowedValues",
          "anchors"
        ]
      },
      "PushEvaluatorNumericRubricV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "rubricVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-numeric-rubric-v1"
            ]
          },
          "judgeRole": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "metricDefinition": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          },
          "allowedInputs": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            },
            "minItems": 1
          },
          "procedure": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            },
            "minItems": 1
          },
          "highScoreCriteria": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            },
            "minItems": 1
          },
          "lowScoreCriteria": {
            "type": "array",
            "maxItems": 64,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            },
            "minItems": 1
          },
          "reasonPolicy": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          },
          "evidencePolicy": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000
          }
        },
        "required": [
          "rubricVersion",
          "judgeRole",
          "metricDefinition",
          "allowedInputs",
          "procedure",
          "highScoreCriteria",
          "lowScoreCriteria",
          "reasonPolicy",
          "evidencePolicy"
        ]
      },
      "PushEvaluatorApplicabilityConditionV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "inputName": {
            "type": "string",
            "pattern": "^[a-z][a-z0-9_]{0,63}$"
          },
          "operator": {
            "type": "string",
            "enum": [
              "PRESENT",
              "MATCHED",
              "EQUALS",
              "ONE_OF"
            ]
          },
          "values": {
            "type": "array",
            "maxItems": 20,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "maxLength": 2000
            }
          },
          "referenceMatchProjection": {
            "$ref": "#/components/schemas/PushEvaluatorReferenceMatchProjectionV1"
          }
        },
        "required": [
          "inputName",
          "operator",
          "values",
          "referenceMatchProjection"
        ]
      },
      "PushEvaluatorReferenceMatchProjectionV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectionVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-reference-match-v1"
            ]
          },
          "entryScope": {
            "type": "string",
            "enum": [
              "ALL",
              "TERMS"
            ]
          },
          "eligibleEntryTerms": {
            "type": "array",
            "minItems": 0,
            "maxItems": 16,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 160
            }
          },
          "fields": {
            "type": "array",
            "minItems": 1,
            "maxItems": 3,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "enum": [
                "TERM",
                "VALUE",
                "NOTE"
              ]
            }
          }
        },
        "required": [
          "projectionVersion",
          "entryScope",
          "eligibleEntryTerms",
          "fields"
        ]
      },
      "PushEvaluatorApplicabilityPolicyV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "policyVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-applicability-v1",
              "push-evaluator-applicability-v2"
            ]
          },
          "conditions": {
            "type": "array",
            "minItems": 1,
            "maxItems": 12,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorApplicabilityConditionV1"
            }
          }
        },
        "required": [
          "policyVersion",
          "conditions"
        ]
      },
      "PushGlobalEvaluatorLifecycleStateV1": {
        "type": "string",
        "enum": [
          "DRAFT",
          "ACTIVE",
          "ARCHIVED"
        ]
      },
      "PushGlobalEvaluatorVersionLabelV1": {
        "type": "string",
        "enum": [
          "LATEST",
          "PRODUCTION"
        ]
      },
      "PushEvaluatorDeterministicConfigurationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "configurationVersion": {
            "type": "string",
            "enum": [
              "push-deterministic-evaluator-v1"
            ]
          },
          "algorithm": {
            "type": "string",
            "enum": [
              "AGE_MARKER_ABSENT",
              "MAX_EMOJI_COUNT",
              "EMOJI_SPACING",
              "FLAG_EMOJI_ABSENT",
              "KEYCAP_DIGIT_ABSENT",
              "QUESTION_MARK_ABSENT",
              "RAW_EXTERNAL_LINK_ABSENT",
              "DESCRIPTION_NOT_SHORTER_THAN_TITLE",
              "TITLE_CODE_POINT_LIMIT",
              "DESCRIPTION_CODE_POINT_LINEAR_LIMIT"
            ]
          },
          "parameters": {
            "type": "object",
            "additionalProperties": {
              "type": "integer",
              "minimum": 0,
              "maximum": 10000
            }
          }
        },
        "required": [
          "configurationVersion",
          "algorithm",
          "parameters"
        ]
      },
      "PushEvaluatorResultSummaryItemV1": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorName": {
            "type": "string"
          },
          "evaluatorDescription": {
            "type": "string",
            "nullable": true
          },
          "familyCode": {
            "type": "string"
          },
          "scoreGroupId": {
            "type": "string"
          },
          "executionMechanism": {
            "type": "string",
            "enum": [
              "LLM",
              "DETERMINISTIC"
            ],
            "description": "Run-pinned evaluator execution mechanism. Missing values from legacy responses must be interpreted as LLM."
          },
          "expectedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "observedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "scoredRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "notApplicableRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "failedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "missingRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "coveragePercent": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100
          },
          "averageScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "inputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "outputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "processingDurationMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "blockedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "nullable": true
          },
          "usageAvailable": {
            "type": "boolean",
            "description": "True only when every evaluator-attributed attempt has membership and confirmed token usage. Consumers must hide usage values when false."
          },
          "status": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "PARTIAL",
              "NOT_CALCULATED"
            ]
          },
          "latestRerun": {
            "$ref": "#/components/schemas/PushEvaluatorRerunSummaryProjectionV1",
            "nullable": true
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorName",
          "evaluatorDescription",
          "familyCode",
          "scoreGroupId",
          "expectedRows",
          "observedRows",
          "scoredRows",
          "notApplicableRows",
          "failedRows",
          "missingRows",
          "coveragePercent",
          "averageScore",
          "inputTokens",
          "outputTokens",
          "processingDurationMillis",
          "usageAvailable",
          "status",
          "blockedRows"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorResultsSummaryV1": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "totalEvaluators": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "blockedRowsCompleteness": {
            "$ref": "#/components/schemas/PushEvaluatorBlockedRowsCompletenessV1"
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorResultSummaryItemV1"
            }
          }
        },
        "required": [
          "runId",
          "totalRows",
          "totalEvaluators",
          "blockedRowsCompleteness",
          "items"
        ],
        "additionalProperties": false
      },
      "DeleteGlobalEvaluatorResponse": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          },
          "deleted": {
            "type": "boolean"
          }
        },
        "required": [
          "evaluatorCode",
          "deleted"
        ]
      },
      "PushEvaluatorCostAttributionStatusV1": {
        "type": "string",
        "enum": [
          "EXACT",
          "ALLOCATED",
          "PARTIAL",
          "NOT_CONFIGURED",
          "UNAVAILABLE"
        ]
      },
      "PushEvaluatorUsageAttributionLineageV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorCostAttributionStatusV1"
          },
          "allocationMethod": {
            "type": "string",
            "minLength": 1,
            "maxLength": 80,
            "nullable": true
          },
          "allocationFraction": {
            "type": "number",
            "minimum": 0,
            "exclusiveMinimum": true,
            "maximum": 1,
            "nullable": true
          },
          "provider": {
            "type": "string",
            "minLength": 1,
            "maxLength": 120
          },
          "model": {
            "type": "string",
            "minLength": 1,
            "maxLength": 200
          },
          "currency": {
            "type": "string",
            "pattern": "^[A-Z]{3}$"
          },
          "rateCardVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "attemptCount": {
            "type": "integer",
            "minimum": 1
          },
          "inputTokens": {
            "type": "number",
            "minimum": 0
          },
          "outputTokens": {
            "type": "number",
            "minimum": 0
          },
          "latencyMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "attributedCost": {
            "type": "number",
            "minimum": 0,
            "nullable": true
          }
        },
        "required": [
          "status",
          "provider",
          "model",
          "currency",
          "attemptCount",
          "inputTokens",
          "outputTokens",
          "latencyMillis"
        ]
      },
      "PushEvaluatorUsageAttributionSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorCostAttributionStatusV1"
          },
          "attributedCost": {
            "type": "number",
            "minimum": 0,
            "nullable": true
          },
          "lineage": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorUsageAttributionLineageV1"
            }
          }
        },
        "required": [
          "status",
          "lineage"
        ]
      },
      "PushEvaluatorReviewerSentimentV1": {
        "type": "string",
        "enum": [
          "LIKE",
          "DISLIKE"
        ]
      },
      "PushEvaluatorReviewFeedbackLinkV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          }
        },
        "required": [
          "evaluatorCode",
          "evaluatorVersionId"
        ]
      },
      "PushEvaluatorReviewFeedbackV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "id": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "sentiment": {
            "$ref": "#/components/schemas/PushEvaluatorReviewerSentimentV1"
          },
          "pushTitle": {
            "type": "string",
            "minLength": 1,
            "maxLength": 5000
          },
          "pushDescription": {
            "type": "string",
            "minLength": 1,
            "maxLength": 10000
          },
          "reviewerComment": {
            "type": "string",
            "minLength": 1,
            "maxLength": 20000,
            "nullable": true
          },
          "proposedTitle": {
            "type": "string",
            "maxLength": 5000,
            "nullable": true
          },
          "proposedDescription": {
            "type": "string",
            "maxLength": 10000,
            "nullable": true
          },
          "reviewerId": {
            "type": "string",
            "minLength": 1,
            "maxLength": 255
          },
          "reviewerName": {
            "type": "string",
            "minLength": 1,
            "maxLength": 255
          },
          "sourceName": {
            "type": "string",
            "maxLength": 512,
            "nullable": true
          },
          "sourceObservedOn": {
            "type": "string",
            "format": "date",
            "nullable": true
          },
          "sourceRowNumber": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "sourceSha256": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "sourceOriginalScore": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "supersedesFeedbackId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "evaluatorLinks": {
            "type": "array",
            "minItems": 1,
            "maxItems": 20,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorReviewFeedbackLinkV1"
            }
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "id",
          "projectId",
          "sentiment",
          "pushTitle",
          "pushDescription",
          "reviewerComment",
          "proposedTitle",
          "proposedDescription",
          "reviewerId",
          "reviewerName",
          "sourceName",
          "sourceObservedOn",
          "sourceRowNumber",
          "sourceSha256",
          "sourceOriginalScore",
          "supersedesFeedbackId",
          "evaluatorLinks",
          "createdAt"
        ]
      },
      "PushEvaluatorReviewFeedbackPageV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "items": {
            "type": "array",
            "maxItems": 50,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorReviewFeedbackV1"
            }
          },
          "nextCursor": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "items",
          "nextCursor"
        ]
      },
      "CreatePushEvaluatorReviewFeedbackRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "sentiment": {
            "$ref": "#/components/schemas/PushEvaluatorReviewerSentimentV1"
          },
          "pushTitle": {
            "type": "string",
            "minLength": 1,
            "maxLength": 5000
          },
          "pushDescription": {
            "type": "string",
            "minLength": 1,
            "maxLength": 10000
          },
          "reviewerComment": {
            "type": "string",
            "minLength": 1,
            "maxLength": 20000,
            "nullable": true
          },
          "proposedTitle": {
            "type": "string",
            "maxLength": 5000,
            "nullable": true
          },
          "proposedDescription": {
            "type": "string",
            "maxLength": 10000,
            "nullable": true
          },
          "observedEvaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "additionalEvaluatorCodes": {
            "type": "array",
            "maxItems": 19,
            "nullable": true,
            "items": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
            }
          },
          "sourceName": {
            "type": "string",
            "maxLength": 512,
            "nullable": true
          },
          "sourceObservedOn": {
            "type": "string",
            "format": "date",
            "nullable": true
          },
          "sourceRowNumber": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "sourceSha256": {
            "type": "string",
            "pattern": "^[0-9a-fA-F]{64}$",
            "nullable": true
          },
          "sourceOriginalScore": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "sentiment",
          "pushTitle",
          "pushDescription"
        ]
      },
      "PushEvaluatorExecutionResultsSummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileName": {
            "type": "string"
          },
          "profileVersion": {
            "type": "integer",
            "minimum": 1
          },
          "familyCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,79}$"
          },
          "mechanisms": {
            "type": "array",
            "minItems": 1,
            "items": {
              "type": "string"
            }
          },
          "runStatus": {
            "type": "string",
            "enum": [
              "VALIDATING",
              "EVALUATING",
              "AGGREGATING",
              "COMPLETED",
              "FAILED",
              "CANCELLED"
            ]
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "outcomeState": {
            "type": "string",
            "enum": [
              "NO_VIOLATIONS",
              "VIOLATIONS_FOUND",
              "SCORED",
              "INCOMPLETE",
              "FAILED",
              "CANCELLED"
            ]
          },
          "runVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "totalRows": {
            "type": "integer",
            "minimum": 0
          },
          "processedRows": {
            "type": "integer",
            "minimum": 0
          },
          "findingCount": {
            "type": "integer",
            "minimum": 0
          },
          "startedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "runHref": {
            "type": "string"
          },
          "resultSchemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-result-envelope-v1",
              "push-evaluator-result-envelope-v2"
            ],
            "nullable": true
          },
          "averageScore": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "scoreCoverage": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "runId",
          "profileId",
          "profileName",
          "profileVersion",
          "familyCode",
          "mechanisms",
          "runStatus",
          "sourceState",
          "outcomeState",
          "runVerdict",
          "totalRows",
          "processedRows",
          "findingCount",
          "startedAt",
          "completedAt",
          "runHref",
          "resultSchemaVersion",
          "averageScore",
          "scoreCoverage"
        ]
      },
      "PushEvaluatorExecutionResultEnvelopeV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "nullable": true
          },
          "evaluatorName": {
            "type": "string",
            "nullable": true
          },
          "evaluatorDescription": {
            "type": "string",
            "nullable": true
          },
          "evaluatorVersionId": {
            "type": "string",
            "nullable": true
          },
          "definitionDigest": {
            "type": "string",
            "nullable": true
          },
          "familyCode": {
            "type": "string",
            "nullable": true
          },
          "taskType": {
            "type": "string",
            "nullable": true
          },
          "status": {
            "type": "string",
            "nullable": true
          },
          "resultSchemaVersion": {
            "type": "string",
            "nullable": true
          },
          "outcomeCode": {
            "type": "string",
            "nullable": true
          },
          "safeSummaryCode": {
            "type": "string",
            "nullable": true
          },
          "decisionAuthority": {
            "type": "string",
            "nullable": true
          },
          "reason": {
            "type": "string",
            "nullable": true
          },
          "scoreScaleVersion": {
            "type": "string",
            "nullable": true
          },
          "applicability": {
            "type": "string",
            "nullable": true
          },
          "executionStatus": {
            "type": "string",
            "nullable": true
          },
          "scoreGroupId": {
            "type": "string",
            "nullable": true
          },
          "evaluatorVersion": {
            "type": "number",
            "nullable": true
          },
          "score": {
            "type": "number",
            "nullable": true
          },
          "scoreContribution": {
            "type": "number",
            "nullable": true
          },
          "penaltyContribution": {
            "type": "number",
            "nullable": true
          },
          "rawScore": {
            "type": "number",
            "nullable": true
          },
          "configuredFormulaWeight": {
            "type": "number",
            "nullable": true
          },
          "effectiveFormulaWeight": {
            "type": "number",
            "nullable": true
          },
          "weightedFormulaContribution": {
            "type": "number",
            "nullable": true
          },
          "applicable": {
            "type": "boolean",
            "nullable": true
          },
          "evidence": {
            "type": "array",
            "maxItems": 4,
            "nullable": true,
            "items": {
              "type": "object",
              "additionalProperties": false,
              "properties": {
                "field": {
                  "type": "string",
                  "maxLength": 32,
                  "nullable": true
                },
                "quote": {
                  "type": "string",
                  "maxLength": 1024,
                  "nullable": true
                },
                "occurrence": {
                  "type": "number",
                  "nullable": true
                }
              },
              "required": []
            }
          }
        },
        "required": []
      },
      "PushEvaluatorExecutionResultFindingV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "findingId": {
            "type": "string",
            "format": "uuid"
          },
          "severity": {
            "type": "string"
          },
          "verificationStatus": {
            "type": "string"
          }
        },
        "required": [
          "findingId",
          "severity",
          "verificationStatus"
        ]
      },
      "PushEvaluatorExecutionResultRowV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "minimum": 1
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "result": {
            "$ref": "#/components/schemas/PushEvaluatorExecutionResultEnvelopeV1"
          },
          "findings": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionResultFindingV1"
            }
          }
        },
        "required": [
          "rowId",
          "rowNumber",
          "sourceState",
          "result",
          "findings"
        ]
      },
      "PushEvaluatorExecutionAttemptMemberV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          }
        },
        "required": [
          "evaluatorVersionId"
        ]
      },
      "PushEvaluatorExecutionAttemptLineageV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "attemptId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "type": "string"
          },
          "taskType": {
            "type": "string"
          },
          "startedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "members": {
            "type": "array",
            "minItems": 1,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionAttemptMemberV1"
            }
          },
          "rowResultLineageStatus": {
            "type": "string",
            "enum": [
              "UNAVAILABLE",
              "SUBJECTS_RECORDED",
              "RESULTS_RECORDED"
            ]
          },
          "unavailableReason": {
            "type": "string",
            "enum": [
              "ROW_RESULT_MEMBERS_NOT_PERSISTED",
              "RESULT_PENDING",
              "RESULT_NOT_PRODUCED"
            ],
            "nullable": true
          },
          "subjects": {
            "type": "array",
            "maxItems": 8,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionAttemptSubjectV1"
            }
          },
          "stageResultId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          }
        },
        "required": [
          "attemptId",
          "status",
          "taskType",
          "startedAt",
          "completedAt",
          "members",
          "rowResultLineageStatus",
          "unavailableReason",
          "subjects",
          "stageResultId"
        ]
      },
      "PushEvaluatorExecutionResultsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-execution-history-v1"
            ]
          },
          "execution": {
            "$ref": "#/components/schemas/PushEvaluatorExecutionResultsSummaryV1"
          },
          "rows": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionResultRowV1"
            }
          },
          "attemptLineage": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionAttemptLineageV1"
            }
          }
        },
        "required": [
          "contractVersion",
          "execution",
          "rows",
          "attemptLineage"
        ]
      },
      "PushEvaluatorExecutionContextV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "source": {
            "type": "string",
            "enum": [
              "EVALUATOR_PUBLICATION",
              "PROFILE_SNAPSHOT"
            ]
          },
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "minimum": 1,
            "maximum": 2147483647
          },
          "profileFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "publicationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "snapshotId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "publicationVersion": {
            "type": "string",
            "nullable": true
          },
          "executionPlanDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "frozenBindingDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "unavailableReason": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "source",
          "profileId",
          "profileFamilyId",
          "profileVersion",
          "profileFingerprint",
          "publicationId",
          "snapshotId",
          "publicationVersion",
          "executionPlanDigest",
          "frozenBindingDigest",
          "unavailableReason"
        ]
      },
      "PushEvaluatorSavedExecutionConfigurationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "promptDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "configuredModelBinding": {
            "$ref": "#/components/schemas/PushEvaluatorPromptModelBindingV1"
          },
          "modelConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorPromptModelConfigurationV1"
          },
          "runtimeConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorRuntimeConfigurationV1"
          }
        },
        "required": [
          "contentDigest",
          "promptDigest",
          "configuredModelBinding",
          "modelConfiguration",
          "runtimeConfiguration"
        ]
      },
      "PushEvaluatorResolvedInferenceOptionsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "temperature": {
            "type": "number"
          },
          "seed": {
            "type": "integer"
          },
          "numContextTokens": {
            "type": "integer"
          },
          "topP": {
            "type": "number"
          },
          "topK": {
            "type": "integer"
          },
          "minP": {
            "type": "number"
          },
          "repeatPenalty": {
            "type": "number"
          },
          "reasoningLevel": {
            "type": "string",
            "enum": [
              "LOW",
              "MEDIUM",
              "HIGH"
            ]
          }
        },
        "required": [
          "temperature",
          "seed",
          "numContextTokens",
          "topP",
          "topK",
          "minP",
          "repeatPenalty",
          "reasoningLevel"
        ]
      },
      "PushEvaluatorResolvedInferenceV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "manifestVersion": {
            "type": "string"
          },
          "runtimePolicyVersion": {
            "type": "string"
          },
          "taskType": {
            "$ref": "#/components/schemas/PushSemanticTaskTypeV1"
          },
          "provider": {
            "type": "string",
            "enum": [
              "OLLAMA"
            ]
          },
          "modelName": {
            "type": "string"
          },
          "modelSource": {
            "type": "string",
            "enum": [
              "PINNED_RUNTIME_POLICY",
              "PROJECT_DEFAULT",
              "EVALUATOR_OVERRIDE"
            ]
          },
          "projectDefaultModelRevision": {
            "type": "string",
            "nullable": true
          },
          "projectDefaultModelRevisionStatus": {
            "type": "string"
          },
          "maxOutputTokens": {
            "type": "integer",
            "minimum": 1
          },
          "options": {
            "$ref": "#/components/schemas/PushEvaluatorResolvedInferenceOptionsV1"
          },
          "providerTimeoutPolicyMillis": {
            "type": "integer",
            "minimum": 1
          },
          "structuredOutputMode": {
            "type": "string",
            "enum": [
              "JSON_SCHEMA"
            ]
          },
          "toolsEnabled": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "streamEnabled": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "runtimeObservation": {
            "$ref": "#/components/schemas/PushEvaluatorRuntimeObservationV1"
          },
          "manifestDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "manifestVersion",
          "runtimePolicyVersion",
          "taskType",
          "provider",
          "modelName",
          "modelSource",
          "projectDefaultModelRevision",
          "projectDefaultModelRevisionStatus",
          "maxOutputTokens",
          "options",
          "providerTimeoutPolicyMillis",
          "structuredOutputMode",
          "toolsEnabled",
          "streamEnabled",
          "manifestDigest"
        ]
      },
      "PushEvaluatorCurrentTransportV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "configurationVersion": {
            "type": "string"
          },
          "responseTimeoutMillis": {
            "type": "integer",
            "minimum": 0
          },
          "connectTimeoutMillis": {
            "type": "integer",
            "minimum": 1
          },
          "maxResponseBytes": {
            "type": "integer",
            "minimum": 1024,
            "maximum": 262144
          }
        },
        "required": [
          "configurationVersion",
          "responseTimeoutMillis",
          "connectTimeoutMillis",
          "maxResponseBytes"
        ]
      },
      "PushEvaluatorModelObservationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "state": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "INCOMPATIBLE",
              "UNAVAILABLE",
              "NOT_USED"
            ]
          },
          "capabilityProfileVersion": {
            "type": "string",
            "nullable": true
          },
          "runtimeFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "reasonCodes": {
            "type": "array",
            "items": {
              "type": "string"
            }
          }
        },
        "required": [
          "state",
          "capabilityProfileVersion",
          "runtimeFingerprint",
          "reasonCodes"
        ]
      },
      "PushEvaluatorReferenceDependencyV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "type": {
            "type": "string",
            "enum": [
              "COUNTRY_POLICY",
              "HOLIDAY_POLICY",
              "LEGAL_REFERENCE",
              "EMOJI_COMPATIBILITY_POLICY",
              "PRODUCT_CATALOG",
              "EDITORIAL_LEXICON",
              "PAIN_WORD_LIST",
              "BRAND_DICTIONARY",
              "WORD_REPLACEMENTS",
              "EXCEPTIONS",
              "EMOJI_ALLOWLIST"
            ]
          },
          "versionId": {
            "type": "string",
            "format": "uuid"
          },
          "selectedEntryIds": {
            "type": "array",
            "items": {
              "type": "string",
              "format": "uuid"
            }
          },
          "state": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "UNAVAILABLE"
            ]
          },
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "sourceEntryCount": {
            "type": "integer",
            "minimum": 0,
            "nullable": true
          },
          "selectedEntryCount": {
            "type": "integer",
            "minimum": 0,
            "nullable": true
          },
          "reasonCode": {
            "type": "string"
          }
        },
        "required": [
          "type",
          "versionId",
          "selectedEntryIds",
          "state",
          "contentDigest",
          "sourceEntryCount",
          "selectedEntryCount",
          "reasonCode"
        ]
      },
      "PushEvaluatorExecutionContractV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-execution-contract-v1"
            ]
          },
          "kind": {
            "type": "string",
            "enum": [
              "CURRENT_DEPENDENCY_PREVIEW"
            ]
          },
          "status": {
            "type": "string",
            "enum": [
              "RESOLVED",
              "PARTIAL"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "context": {
            "$ref": "#/components/schemas/PushEvaluatorExecutionContextV1"
          },
          "saved": {
            "$ref": "#/components/schemas/PushEvaluatorSavedExecutionConfigurationV1"
          },
          "effectiveRuntimeConfiguration": {
            "$ref": "#/components/schemas/PushEvaluatorRuntimeConfigurationV1",
            "nullable": true
          },
          "resolvedInference": {
            "$ref": "#/components/schemas/PushEvaluatorResolvedInferenceV1",
            "nullable": true
          },
          "currentTransport": {
            "$ref": "#/components/schemas/PushEvaluatorCurrentTransportV1",
            "nullable": true
          },
          "modelObservation": {
            "$ref": "#/components/schemas/PushEvaluatorModelObservationV1"
          },
          "references": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorReferenceDependencyV1"
            }
          },
          "runtimeContracts": {
            "type": "object",
            "additionalProperties": {
              "type": "string"
            }
          },
          "dependenciesFingerprintVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-configuration-dependencies-v1"
            ]
          },
          "dependenciesFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "blockers": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "observedAt": {
            "type": "string",
            "format": "date-time"
          },
          "providerCallMade": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "readinessEvidenceCreated": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "contractVersion",
          "kind",
          "status",
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "context",
          "saved",
          "effectiveRuntimeConfiguration",
          "resolvedInference",
          "currentTransport",
          "modelObservation",
          "references",
          "runtimeContracts",
          "dependenciesFingerprintVersion",
          "dependenciesFingerprint",
          "blockers",
          "observedAt",
          "providerCallMade",
          "readinessEvidenceCreated"
        ]
      },
      "PushEvaluatorMappingPreviewRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "minimum": 1,
            "maximum": 2147483647
          },
          "datasetId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetRevisionId": {
            "type": "string",
            "format": "uuid"
          },
          "itemIds": {
            "type": "array",
            "minItems": 1,
            "maxItems": 10,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "format": "uuid"
            }
          }
        },
        "required": [
          "profileId",
          "profileVersion",
          "datasetId",
          "datasetRevisionId",
          "itemIds"
        ]
      },
      "PushEvaluatorMappingPreviewContextV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "minimum": 1,
            "maximum": 2147483647
          },
          "profileFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "publicationId": {
            "type": "string",
            "format": "uuid"
          },
          "executionPlanDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "evaluatorDefinitionDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "profileId",
          "profileFamilyId",
          "profileVersion",
          "profileFingerprint",
          "publicationId",
          "executionPlanDigest",
          "evaluatorDefinitionDigest"
        ]
      },
      "PushEvaluatorMappingDatasetV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "datasetId": {
            "type": "string",
            "format": "uuid"
          },
          "revisionId": {
            "type": "string",
            "format": "uuid"
          },
          "revisionNumber": {
            "type": "integer",
            "minimum": 1
          },
          "purpose": {
            "type": "string",
            "enum": [
              "REGRESSION",
              "CALIBRATION"
            ]
          }
        },
        "required": [
          "datasetId",
          "revisionId",
          "revisionNumber",
          "purpose"
        ]
      },
      "PushEvaluatorMappingReferenceV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "type": {
            "type": "string",
            "enum": [
              "COUNTRY_POLICY",
              "HOLIDAY_POLICY",
              "LEGAL_REFERENCE",
              "EMOJI_COMPATIBILITY_POLICY",
              "PRODUCT_CATALOG",
              "EDITORIAL_LEXICON",
              "PAIN_WORD_LIST",
              "BRAND_DICTIONARY",
              "WORD_REPLACEMENTS",
              "EXCEPTIONS",
              "EMOJI_ALLOWLIST"
            ]
          },
          "versionId": {
            "type": "string",
            "format": "uuid"
          },
          "selectedEntryIds": {
            "type": "array",
            "items": {
              "type": "string",
              "format": "uuid"
            }
          },
          "state": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "UNAVAILABLE",
              "NOT_EVALUATED"
            ]
          },
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "sourceEntryCount": {
            "type": "integer",
            "minimum": 0,
            "nullable": true
          },
          "selectedEntryCount": {
            "type": "integer",
            "minimum": 0,
            "nullable": true
          }
        },
        "required": [
          "type",
          "versionId",
          "selectedEntryIds",
          "state",
          "contentDigest",
          "sourceEntryCount",
          "selectedEntryCount"
        ]
      },
      "PushEvaluatorInputMappingV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "name": {
            "type": "string"
          },
          "source": {
            "type": "string",
            "enum": [
              "TITLE",
              "DESCRIPTION",
              "INSIGHT_TITLE",
              "INSIGHT_DESCRIPTION",
              "CAMPAIGN_CONTEXT",
              "PROJECT_REFERENCE"
            ]
          },
          "required": {
            "type": "boolean"
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "MISSING",
              "NULL",
              "EMPTY",
              "VALUE",
              "UNAVAILABLE",
              "UNKNOWN"
            ]
          },
          "sourceStateReason": {
            "type": "string"
          },
          "resolutionState": {
            "type": "string",
            "enum": [
              "RESOLVED",
              "OMITTED_OPTIONAL",
              "BLOCKED_REQUIRED",
              "INVALID_INPUT",
              "UNAVAILABLE_SOURCE"
            ]
          },
          "reason": {
            "type": "string"
          },
          "valueVisibility": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "TRUNCATED",
              "OMITTED",
              "UNAVAILABLE",
              "REFERENCE_METADATA_ONLY"
            ]
          },
          "valuePreview": {
            "type": "string",
            "nullable": true,
            "maxLength": 2048
          },
          "reference": {
            "$ref": "#/components/schemas/PushEvaluatorMappingReferenceV1",
            "nullable": true
          }
        },
        "required": [
          "name",
          "source",
          "required",
          "sourceState",
          "sourceStateReason",
          "resolutionState",
          "reason",
          "valueVisibility",
          "valuePreview",
          "reference"
        ]
      },
      "PushEvaluatorMappingConditionV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "inputName": {
            "type": "string"
          },
          "operator": {
            "type": "string",
            "enum": [
              "PRESENT",
              "EQUALS",
              "ONE_OF",
              "MATCHED"
            ]
          },
          "matched": {
            "type": "boolean",
            "nullable": true
          }
        },
        "required": [
          "inputName",
          "operator",
          "matched"
        ]
      },
      "PushEvaluatorMappingPreviewRowV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "itemId": {
            "type": "string",
            "format": "uuid"
          },
          "ordinal": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "itemRevision": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "READY",
              "INVALID_SOURCE",
              "UNAVAILABLE"
            ]
          },
          "sourceReasonCode": {
            "type": "string",
            "nullable": true
          },
          "inputInvocationState": {
            "type": "string",
            "enum": [
              "CALLABLE",
              "BLOCKED_REQUIRED",
              "NOT_APPLICABLE",
              "NO_EVIDENCE_WINDOWS",
              "INVALID_INPUT",
              "UNAVAILABLE_SOURCE",
              "NOT_EVALUATED"
            ]
          },
          "applicability": {
            "type": "string",
            "enum": [
              "APPLICABLE",
              "NOT_APPLICABLE"
            ],
            "nullable": true
          },
          "inputs": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorInputMappingV1"
            }
          },
          "conditions": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorMappingConditionV1"
            }
          }
        },
        "required": [
          "itemId",
          "ordinal",
          "itemRevision",
          "sourceState",
          "sourceReasonCode",
          "inputInvocationState",
          "applicability",
          "inputs",
          "conditions"
        ]
      },
      "PushEvaluatorMappingPreviewV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-input-mapping-preview-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "context": {
            "$ref": "#/components/schemas/PushEvaluatorMappingPreviewContextV1"
          },
          "dataset": {
            "$ref": "#/components/schemas/PushEvaluatorMappingDatasetV1"
          },
          "inputResolutionVersion": {
            "type": "string"
          },
          "sourceMaterializationVersion": {
            "type": "string"
          },
          "maxValueCodePoints": {
            "type": "integer",
            "enum": [
              2048
            ]
          },
          "rows": {
            "type": "array",
            "minItems": 1,
            "maxItems": 10,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorMappingPreviewRowV1"
            }
          },
          "observedAt": {
            "type": "string",
            "format": "date-time"
          },
          "providerCallMade": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "readinessEvidenceCreated": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "schemaVersion",
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "context",
          "dataset",
          "inputResolutionVersion",
          "sourceMaterializationVersion",
          "maxValueCodePoints",
          "rows",
          "observedAt",
          "providerCallMade",
          "readinessEvidenceCreated"
        ]
      },
      "PushEvaluatorMappingSourceItemV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "itemId": {
            "type": "string",
            "format": "uuid"
          },
          "ordinal": {
            "type": "integer",
            "minimum": 1
          },
          "itemRevision": {
            "type": "integer",
            "minimum": 1
          }
        },
        "required": [
          "itemId",
          "ordinal",
          "itemRevision"
        ]
      },
      "PushEvaluatorMappingSourceItemsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "dataset": {
            "$ref": "#/components/schemas/PushEvaluatorMappingDatasetV1"
          },
          "afterOrdinal": {
            "type": "integer",
            "minimum": 0,
            "maximum": 2147483646
          },
          "limit": {
            "type": "integer",
            "minimum": 1,
            "maximum": 50
          },
          "nextAfterOrdinal": {
            "type": "integer",
            "minimum": 1,
            "nullable": true
          },
          "items": {
            "type": "array",
            "maxItems": 50,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorMappingSourceItemV1"
            }
          }
        },
        "required": [
          "projectId",
          "dataset",
          "afterOrdinal",
          "limit",
          "nextAfterOrdinal",
          "items"
        ]
      },
      "PushEvaluatorDiagnosticLaunchRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "datasetId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetRevisionId": {
            "type": "string",
            "format": "uuid"
          },
          "itemIds": {
            "type": "array",
            "minItems": 1,
            "maxItems": 20,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "format": "uuid"
            }
          },
          "referenceVersions": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "COUNTRY_POLICY": {
                "type": "string",
                "format": "uuid"
              },
              "HOLIDAY_POLICY": {
                "type": "string",
                "format": "uuid"
              },
              "LEGAL_REFERENCE": {
                "type": "string",
                "format": "uuid"
              },
              "EMOJI_COMPATIBILITY_POLICY": {
                "type": "string",
                "format": "uuid"
              },
              "PRODUCT_CATALOG": {
                "type": "string",
                "format": "uuid"
              },
              "EDITORIAL_LEXICON": {
                "type": "string",
                "format": "uuid"
              },
              "PAIN_WORD_LIST": {
                "type": "string",
                "format": "uuid"
              },
              "BRAND_DICTIONARY": {
                "type": "string",
                "format": "uuid"
              },
              "WORD_REPLACEMENTS": {
                "type": "string",
                "format": "uuid"
              },
              "EXCEPTIONS": {
                "type": "string",
                "format": "uuid"
              },
              "EMOJI_ALLOWLIST": {
                "type": "string",
                "format": "uuid"
              }
            },
            "required": [],
            "nullable": true
          },
          "referenceEntries": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "COUNTRY_POLICY": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "HOLIDAY_POLICY": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "LEGAL_REFERENCE": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "EMOJI_COMPATIBILITY_POLICY": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "PRODUCT_CATALOG": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "EDITORIAL_LEXICON": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "PAIN_WORD_LIST": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "BRAND_DICTIONARY": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "WORD_REPLACEMENTS": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "EXCEPTIONS": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              },
              "EMOJI_ALLOWLIST": {
                "type": "array",
                "maxItems": 16,
                "items": {
                  "type": "string",
                  "format": "uuid"
                }
              }
            },
            "required": [],
            "nullable": true
          }
        },
        "required": [
          "datasetId",
          "datasetRevisionId",
          "itemIds"
        ]
      },
      "PushEvaluatorDiagnosticEmptyRequestV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {},
        "required": []
      },
      "PushEvaluatorDiagnosticStatusV1": {
        "type": "string",
        "enum": [
          "PREPARING",
          "RUNNING",
          "COMPLETED",
          "PARTIAL",
          "FAILED",
          "CANCEL_REQUESTED",
          "CANCELLED"
        ]
      },
      "PushEvaluatorDiagnosticItemStatusV1": {
        "type": "string",
        "enum": [
          "QUEUED",
          "RUNNING",
          "COMPLETED",
          "FAILED",
          "CANCELLED"
        ]
      },
      "PushEvaluatorDiagnosticSelectionModeV1": {
        "type": "string",
        "enum": [
          "SELECTED",
          "FAILED_ONLY"
        ]
      },
      "PushEvaluatorDiagnosticProgressV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "total": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "queued": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "running": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "completed": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "failed": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "cancelled": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          }
        },
        "required": [
          "total",
          "queued",
          "running",
          "completed",
          "failed",
          "cancelled"
        ]
      },
      "PushEvaluatorDiagnosticItemV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "executionItemId": {
            "type": "string",
            "format": "uuid"
          },
          "itemId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "description": "Stable common row-evaluation coordinate; the result may not yet exist while this item is queued."
          },
          "executionOrdinal": {
            "type": "integer",
            "minimum": 1,
            "maximum": 20
          },
          "frozenOrdinal": {
            "type": "integer",
            "minimum": 1
          },
          "frozenItemRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticItemStatusV1"
          },
          "stateRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "failureCode": {
            "type": "string",
            "nullable": true
          },
          "startedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          }
        },
        "required": [
          "executionItemId",
          "itemId",
          "rowEvaluationId",
          "executionOrdinal",
          "frozenOrdinal",
          "frozenItemRevision",
          "status",
          "stateRevision",
          "failureCode",
          "startedAt",
          "completedAt"
        ]
      },
      "PushEvaluatorDiagnosticResultItemV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "executionItemId": {
            "type": "string",
            "format": "uuid"
          },
          "itemId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED",
              "UNKNOWN"
            ]
          },
          "availability": {
            "type": "string",
            "enum": [
              "SAVED",
              "NOT_PRODUCED",
              "UNAVAILABLE"
            ]
          },
          "result": {
            "allOf": [
              {
                "$ref": "#/components/schemas/PushEvaluatorExecutionResultEnvelopeV1"
              }
            ],
            "nullable": true
          }
        },
        "required": [
          "executionItemId",
          "itemId",
          "sourceState",
          "availability",
          "result"
        ]
      },
      "PushEvaluatorDiagnosticResultsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-test-results-v1"
            ]
          },
          "run": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticTestRunV1"
          },
          "items": {
            "type": "array",
            "minItems": 1,
            "maxItems": 20,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorDiagnosticResultItemV1"
            }
          }
        },
        "required": [
          "schemaVersion",
          "run",
          "items"
        ]
      },
      "PushEvaluatorDiagnosticTestRunV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-test-run-v1"
            ]
          },
          "id": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "definitionDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "dependencyFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "datasetId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetRevisionId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetPurpose": {
            "type": "string",
            "enum": [
              "REGRESSION",
              "CALIBRATION"
            ]
          },
          "executionScope": {
            "type": "string",
            "enum": [
              "EVALUATOR_VERSION"
            ]
          },
          "executionKind": {
            "type": "string",
            "enum": [
              "EVALUATOR_TEST"
            ]
          },
          "evidenceRole": {
            "type": "string",
            "enum": [
              "DIAGNOSTIC"
            ]
          },
          "selectionMode": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticSelectionModeV1"
          },
          "parentRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "attempt": {
            "type": "integer",
            "minimum": 1
          },
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticStatusV1"
          },
          "revision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "progress": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticProgressV1"
          },
          "items": {
            "type": "array",
            "minItems": 1,
            "maxItems": 20,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorDiagnosticItemV1"
            }
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          }
        },
        "required": [
          "schemaVersion",
          "id",
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "definitionDigest",
          "dependencyFingerprint",
          "datasetId",
          "datasetRevisionId",
          "datasetPurpose",
          "executionScope",
          "executionKind",
          "evidenceRole",
          "selectionMode",
          "parentRunId",
          "attempt",
          "status",
          "revision",
          "progress",
          "items",
          "createdAt",
          "updatedAt",
          "completedAt"
        ]
      },
      "PushEvaluatorDiagnosticHistorySummaryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetRevisionId": {
            "type": "string",
            "format": "uuid"
          },
          "datasetPurpose": {
            "type": "string",
            "enum": [
              "REGRESSION",
              "CALIBRATION"
            ]
          },
          "status": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticStatusV1"
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED",
              "UNKNOWN"
            ]
          },
          "parentRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "attempt": {
            "type": "integer",
            "minimum": 1
          },
          "totalRows": {
            "type": "integer",
            "minimum": 1,
            "maximum": 20
          },
          "queuedRows": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "runningRows": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "completedRows": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "failedRows": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "cancelledRows": {
            "type": "integer",
            "minimum": 0,
            "maximum": 20
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "startedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          }
        },
        "required": [
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "evaluatorVersion",
          "runId",
          "datasetId",
          "datasetRevisionId",
          "datasetPurpose",
          "status",
          "sourceState",
          "parentRunId",
          "attempt",
          "totalRows",
          "queuedRows",
          "runningRows",
          "completedRows",
          "failedRows",
          "cancelledRows",
          "createdAt",
          "startedAt",
          "completedAt"
        ]
      },
      "PushEvaluatorHistoryEntryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "entryType": {
            "type": "string",
            "enum": [
              "PROFILE",
              "EVALUATOR_TEST"
            ]
          },
          "occurredAt": {
            "type": "string",
            "format": "date-time",
            "description": "Profile startedAt or diagnostic immutable createdAt; descending with unsigned runId tie-break."
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorVersion": {
            "type": "integer",
            "minimum": 1
          },
          "status": {
            "type": "string",
            "enum": [
              "VALIDATING",
              "EVALUATING",
              "AGGREGATING",
              "PREPARING",
              "RUNNING",
              "CANCEL_REQUESTED",
              "COMPLETED",
              "PARTIAL",
              "FAILED",
              "CANCELLED"
            ]
          },
          "profileExecution": {
            "allOf": [
              {
                "$ref": "#/components/schemas/PushEvaluatorExecutionSummaryV1"
              }
            ],
            "nullable": true,
            "description": "Present only for PROFILE; identity must match the entry."
          },
          "diagnosticRun": {
            "allOf": [
              {
                "$ref": "#/components/schemas/PushEvaluatorDiagnosticHistorySummaryV1"
              }
            ],
            "nullable": true,
            "description": "Present only for EVALUATOR_TEST; no fabricated profile or source payload."
          }
        },
        "required": [
          "entryType",
          "occurredAt",
          "runId",
          "evaluatorVersionId",
          "evaluatorVersion",
          "status",
          "profileExecution",
          "diagnosticRun"
        ]
      },
      "PushEvaluatorHistoryPageV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-history-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "items": {
            "type": "array",
            "maxItems": 100,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorHistoryEntryV1"
            }
          },
          "nextCursor": {
            "type": "string",
            "nullable": true,
            "maxLength": 512
          },
          "limit": {
            "type": "integer",
            "minimum": 1,
            "maximum": 100
          }
        },
        "required": [
          "schemaVersion",
          "projectId",
          "evaluatorCode",
          "items",
          "nextCursor",
          "limit"
        ]
      },
      "PushEvaluatorExecutionAttemptSubjectV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "minimum": 1
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{2,159}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "itemRef": {
            "type": "string",
            "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$"
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          }
        },
        "required": [
          "rowEvaluationId",
          "rowId",
          "rowNumber",
          "evaluatorCode",
          "evaluatorVersionId",
          "itemRef",
          "sourceState"
        ]
      },
      "PushEvaluatorAttemptResultEvidenceV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "field": {
            "type": "string",
            "enum": [
              "title",
              "description",
              "insight_title",
              "insight_description"
            ]
          },
          "quote": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1024
          },
          "occurrence": {
            "type": "integer",
            "minimum": 1,
            "maximum": 32,
            "nullable": true
          },
          "startCodePoint": {
            "type": "integer",
            "minimum": 0,
            "maximum": 32767,
            "nullable": true
          },
          "endCodePoint": {
            "type": "integer",
            "minimum": 1,
            "maximum": 32768,
            "nullable": true
          }
        },
        "required": [
          "field",
          "quote",
          "occurrence",
          "startCodePoint",
          "endCodePoint"
        ]
      },
      "PushEvaluatorAttemptResultValuesV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "outputSchemaVersion": {
            "type": "string",
            "enum": [
              "configurable-evaluator-score-v2",
              "configurable-evaluator-v1"
            ]
          },
          "rawScore": {
            "type": "number",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "reason": {
            "type": "string",
            "minLength": 1,
            "maxLength": 1000,
            "nullable": true
          },
          "outcome": {
            "type": "string",
            "enum": [
              "COMPLIANT",
              "MINOR_DEVIATION",
              "MAJOR_DEVIATION",
              "VIOLATION",
              "REVIEW",
              "ABSTAIN"
            ],
            "nullable": true
          },
          "reasonCode": {
            "type": "string",
            "enum": [
              "RULE_COMPLIANT",
              "MINOR_DEVIATION_OBSERVED",
              "MAJOR_DEVIATION_OBSERVED",
              "RULE_VIOLATION_OBSERVED",
              "MANUAL_REVIEW_REQUIRED"
            ],
            "nullable": true
          },
          "rationaleCode": {
            "type": "string",
            "enum": [
              "DIRECT_RULE_EVIDENCE",
              "CROSS_FIELD_RULE_EVIDENCE",
              "REFERENCE_BOUND_RULE_EVIDENCE",
              "CONTEXT_BOUND_RULE_EVIDENCE"
            ],
            "nullable": true
          },
          "abstainReason": {
            "type": "string",
            "enum": [
              "INSUFFICIENT_CONTEXT",
              "AMBIGUOUS_INPUT",
              "OUT_OF_DOMAIN"
            ],
            "nullable": true
          },
          "evidence": {
            "type": "array",
            "maxItems": 4,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorAttemptResultEvidenceV1"
            }
          }
        },
        "required": [
          "outputSchemaVersion",
          "rawScore",
          "reason",
          "outcome",
          "reasonCode",
          "rationaleCode",
          "abstainReason",
          "evidence"
        ]
      },
      "PushEvaluatorAttemptResultV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-execution-history-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "attemptId": {
            "type": "string",
            "format": "uuid"
          },
          "attemptStatus": {
            "type": "string"
          },
          "subject": {
            "$ref": "#/components/schemas/PushEvaluatorExecutionAttemptSubjectV1"
          },
          "stageResultId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "resultStatus": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "UNAVAILABLE",
              "PENDING",
              "NOT_PRODUCED"
            ]
          },
          "unavailableReason": {
            "type": "string",
            "enum": [
              "RESULT_VALUES_NOT_PERSISTED",
              "RESULT_PENDING",
              "RESULT_NOT_PRODUCED"
            ],
            "nullable": true
          },
          "values": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptResultValuesV1",
            "nullable": true
          }
        },
        "required": [
          "contractVersion",
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "runId",
          "attemptId",
          "attemptStatus",
          "subject",
          "stageResultId",
          "resultStatus",
          "unavailableReason",
          "values"
        ]
      },
      "PushEvaluatorDiagnosticAttemptsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-test-attempts-v1"
            ]
          },
          "run": {
            "$ref": "#/components/schemas/PushEvaluatorDiagnosticTestRunV1"
          },
          "attempts": {
            "type": "array",
            "maxItems": 60,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorExecutionAttemptLineageV1"
            }
          }
        },
        "required": [
          "schemaVersion",
          "run",
          "attempts"
        ]
      },
      "PushEvaluatorAttemptExchangeSelectionV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "projectId",
          "evaluatorCode",
          "evaluatorVersionId",
          "runId",
          "attemptId",
          "memberId",
          "rowEvaluationId",
          "rowId",
          "rowNumber"
        ],
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{2,159}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "attemptId": {
            "type": "string",
            "format": "uuid"
          },
          "memberId": {
            "type": "string",
            "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "minimum": 1
          }
        }
      },
      "PushEvaluatorAttemptExchangePartV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "state",
          "text",
          "unavailableReason"
        ],
        "properties": {
          "state": {
            "type": "string",
            "enum": [
              "SAVED",
              "PENDING",
              "UNAVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "text": {
            "type": "string",
            "nullable": true,
            "minLength": 1,
            "maxLength": 1048576,
            "description": "Exact stored visible message only when SAVED; null for every other state."
          },
          "unavailableReason": {
            "type": "string",
            "nullable": true,
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
          }
        }
      },
      "PushEvaluatorAttemptExchangeMetadataV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "providerName",
          "modelName",
          "promptVersion",
          "inferenceManifest"
        ],
        "properties": {
          "providerName": {
            "type": "string",
            "nullable": true,
            "maxLength": 120
          },
          "modelName": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "promptVersion": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "inferenceManifest": {
            "$ref": "#/components/schemas/PushEvaluatorResolvedInferenceV1",
            "nullable": true,
            "description": "Persisted historical options; missing legacy manifest stays null, never current defaults."
          },
          "transportSnapshot": {
            "$ref": "#/components/schemas/PushEvaluatorTransportSnapshotV1",
            "nullable": true,
            "description": "Exact concrete-adapter limits at dispatch. Absent legacy field or null means unknown, never live settings."
          }
        }
      },
      "PushEvaluatorAttemptExchangeUsageV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "scope",
          "tokenUsageConfirmed",
          "inputTokens",
          "outputTokens",
          "inputProcessingNanos",
          "outputProcessingNanos",
          "providerTotalDurationNanos",
          "providerLoadDurationNanos"
        ],
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "PHYSICAL_EXCHANGE"
            ]
          },
          "tokenUsageConfirmed": {
            "type": "boolean"
          },
          "inputTokens": {
            "type": "integer",
            "minimum": 0,
            "nullable": true
          },
          "outputTokens": {
            "type": "integer",
            "minimum": 0,
            "nullable": true
          },
          "inputProcessingNanos": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "nullable": true
          },
          "outputProcessingNanos": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "nullable": true
          },
          "providerTotalDurationNanos": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "nullable": true
          },
          "providerLoadDurationNanos": {
            "type": "integer",
            "format": "int64",
            "minimum": 0,
            "nullable": true
          },
          "cost": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptExchangeCostV1",
            "description": "Physical exchange total priced once using original rate-card pins, plus the selected evaluator share. Unknown cost is null, never zero or today's rate."
          }
        }
      },
      "PushEvaluatorAttemptExchangeV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "contractVersion",
          "source",
          "selection",
          "physicalExchangeId",
          "taskType",
          "attemptStatus",
          "startedAt",
          "completedAt",
          "subjectCount",
          "expiresAt",
          "request",
          "response",
          "metadata",
          "usage"
        ],
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-attempt-exchange-v1"
            ]
          },
          "source": {
            "type": "string",
            "enum": [
              "PROFILE",
              "EVALUATOR_TEST"
            ]
          },
          "selection": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptExchangeSelectionV1"
          },
          "physicalExchangeId": {
            "type": "string",
            "format": "uuid"
          },
          "taskType": {
            "$ref": "#/components/schemas/PushSemanticTaskTypeV1"
          },
          "attemptStatus": {
            "type": "string"
          },
          "startedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "subjectCount": {
            "type": "integer",
            "minimum": 1,
            "maximum": 8
          },
          "expiresAt": {
            "type": "string",
            "format": "date-time"
          },
          "request": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptExchangePartV1"
          },
          "response": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptExchangePartV1"
          },
          "metadata": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptExchangeMetadataV1",
            "nullable": true
          },
          "usage": {
            "$ref": "#/components/schemas/PushEvaluatorAttemptExchangeUsageV1",
            "nullable": true,
            "description": "Physical-call telemetry, not per-member allocation. Never sum duplicates across subjects; unknown is null, confirmed zero is 0."
          }
        }
      },
      "PushEvaluatorTransportSnapshotV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "snapshotVersion",
          "configurationVersion",
          "responseTimeoutNanos",
          "connectTimeoutMillis",
          "maxResponseBytes",
          "snapshotDigest"
        ],
        "properties": {
          "snapshotVersion": {
            "type": "string",
            "enum": [
              "push-semantic-transport-snapshot-v1"
            ]
          },
          "configurationVersion": {
            "type": "string",
            "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$"
          },
          "responseTimeoutNanos": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "maximum": 1800000000000
          },
          "connectTimeoutMillis": {
            "type": "integer",
            "minimum": 1,
            "maximum": 2147483647
          },
          "maxResponseBytes": {
            "type": "integer",
            "minimum": 1,
            "maximum": 2147483647
          },
          "snapshotDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        }
      },
      "PushEvaluatorAttemptExchangeCostV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "status",
          "currency",
          "physicalCost",
          "selectedEvaluatorCost",
          "allocationMethod",
          "allocationFraction",
          "evaluatorCount"
        ],
        "properties": {
          "status": {
            "type": "string",
            "enum": [
              "EXACT",
              "NOT_CONFIGURED",
              "UNAVAILABLE"
            ]
          },
          "currency": {
            "type": "string",
            "pattern": "^[A-Z]{3}$",
            "nullable": true
          },
          "physicalCost": {
            "type": "number",
            "minimum": 0,
            "nullable": true
          },
          "selectedEvaluatorCost": {
            "type": "number",
            "minimum": 0,
            "nullable": true
          },
          "allocationMethod": {
            "type": "string",
            "nullable": true
          },
          "allocationFraction": {
            "type": "number",
            "minimum": 0,
            "exclusiveMinimum": true,
            "maximum": 1,
            "nullable": true
          },
          "evaluatorCount": {
            "type": "integer",
            "minimum": 1,
            "maximum": 8,
            "nullable": true
          }
        }
      },
      "PushEvaluatorMetadataChangeV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "definitionRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "previousLabel": {
            "type": "string"
          },
          "previousDescription": {
            "type": "string"
          },
          "label": {
            "type": "string"
          },
          "description": {
            "type": "string"
          },
          "changedBy": {
            "type": "string"
          },
          "changedAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "definitionRevision",
          "previousLabel",
          "previousDescription",
          "label",
          "description",
          "changedBy",
          "changedAt"
        ]
      },
      "PushEvaluatorMetadataHistoryV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-metadata-history-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string"
          },
          "definitionCreatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "recordingStartedAt": {
            "type": "string",
            "format": "date-time"
          },
          "items": {
            "type": "array",
            "maxItems": 100,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorMetadataChangeV1"
            }
          },
          "nextBeforeRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "nullable": true
          }
        },
        "required": [
          "contractVersion",
          "projectId",
          "evaluatorCode",
          "definitionCreatedAt",
          "recordingStartedAt",
          "items",
          "nextBeforeRevision"
        ]
      },
      "PushEvaluatorForecastV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-forecast-v1"
            ]
          },
          "selection": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "projectId": {
                "type": "string",
                "format": "uuid"
              },
              "evaluatorCode": {
                "type": "string"
              },
              "evaluatorVersionId": {
                "type": "string",
                "format": "uuid"
              },
              "evaluatorVersion": {
                "type": "integer",
                "minimum": 1
              },
              "profileDraftId": {
                "type": "string",
                "format": "uuid"
              },
              "profileFamilyId": {
                "type": "string",
                "format": "uuid"
              },
              "draftRevision": {
                "type": "integer",
                "minimum": 1
              },
              "configurationFingerprint": {
                "type": "string",
                "pattern": "^[0-9a-f]{64}$"
              },
              "promptDigest": {
                "type": "string",
                "pattern": "^[0-9a-f]{64}$"
              },
              "runtimePolicyVersion": {
                "type": "string"
              },
              "references": {
                "type": "array",
                "items": {
                  "type": "object",
                  "additionalProperties": false,
                  "properties": {
                    "type": {
                      "type": "string"
                    },
                    "versionId": {
                      "type": "string",
                      "format": "uuid"
                    },
                    "entryIds": {
                      "type": "array",
                      "items": {
                        "type": "string",
                        "format": "uuid"
                      }
                    }
                  },
                  "required": [
                    "type",
                    "versionId",
                    "entryIds"
                  ]
                }
              }
            },
            "required": [
              "projectId",
              "evaluatorCode",
              "evaluatorVersionId",
              "evaluatorVersion",
              "profileDraftId",
              "profileFamilyId",
              "draftRevision",
              "configurationFingerprint",
              "promptDigest",
              "runtimePolicyVersion",
              "references"
            ]
          },
          "from": {
            "type": "string",
            "format": "date-time"
          },
          "to": {
            "type": "string",
            "format": "date-time"
          },
          "observedAt": {
            "type": "string",
            "format": "date-time"
          },
          "expiresAt": {
            "type": "string",
            "format": "date-time"
          },
          "populationFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "coverage": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "totalRows": {
                "type": "integer",
                "minimum": 0
              },
              "scannedRows": {
                "type": "integer",
                "minimum": 0,
                "maximum": 200
              },
              "applicableRows": {
                "type": "integer",
                "minimum": 0
              },
              "ineligibleRows": {
                "type": "integer",
                "minimum": 0
              },
              "unknownRows": {
                "type": "integer",
                "minimum": 0
              },
              "unscannedRows": {
                "type": "integer",
                "minimum": 0
              },
              "sampleLimited": {
                "type": "boolean"
              },
              "minimumPercent": {
                "type": "number",
                "minimum": 0,
                "maximum": 100,
                "nullable": true
              },
              "maximumPercent": {
                "type": "number",
                "minimum": 0,
                "maximum": 100,
                "nullable": true
              },
              "state": {
                "type": "string",
                "enum": [
                  "NO_DATA",
                  "PARTIAL",
                  "ZERO_COVERAGE",
                  "READY"
                ]
              }
            },
            "required": [
              "totalRows",
              "scannedRows",
              "applicableRows",
              "ineligibleRows",
              "unknownRows",
              "unscannedRows",
              "sampleLimited",
              "minimumPercent",
              "maximumPercent",
              "state"
            ]
          },
          "calls": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "mechanism": {
                "type": "string",
                "enum": [
                  "LLM",
                  "DETERMINISTIC"
                ]
              },
              "logicalInvocations": {
                "type": "integer",
                "minimum": 0
              },
              "physicalCallsUpperBound": {
                "type": "integer",
                "minimum": 0
              },
              "basis": {
                "type": "string",
                "enum": [
                  "SCANNED_APPLICABLE_ROWS_INDEPENDENT_CALL_UPPER_BOUND"
                ]
              },
              "includesRetries": {
                "type": "boolean",
                "enum": [
                  false
                ]
              },
              "includesCacheReuse": {
                "type": "boolean",
                "enum": [
                  false
                ]
              }
            },
            "required": [
              "mechanism",
              "logicalInvocations",
              "physicalCallsUpperBound",
              "basis",
              "includesRetries",
              "includesCacheReuse"
            ]
          },
          "tokens": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "estimatedInputTokens": {
                "type": "integer",
                "minimum": 0,
                "nullable": true
              },
              "minimumOutputTokens": {
                "type": "integer",
                "minimum": 0,
                "nullable": true
              },
              "maximumOutputTokens": {
                "type": "integer",
                "minimum": 0,
                "nullable": true
              },
              "estimatedRows": {
                "type": "integer",
                "minimum": 0
              },
              "unavailableRows": {
                "type": "integer",
                "minimum": 0
              },
              "method": {
                "type": "string",
                "enum": [
                  "O200K_ENVELOPE_PLUS_256_OUTPUT_0_TO_CONFIGURED_MAX",
                  "NO_MODEL_CALL"
                ]
              }
            },
            "required": [
              "estimatedInputTokens",
              "minimumOutputTokens",
              "maximumOutputTokens",
              "estimatedRows",
              "unavailableRows",
              "method"
            ]
          },
          "cost": {
            "type": "object",
            "additionalProperties": false,
            "properties": {
              "state": {
                "type": "string",
                "enum": [
                  "NO_MODEL_CALL",
                  "NO_APPLICABLE_ROWS_IN_SAMPLE",
                  "PRICE_UNAVAILABLE",
                  "TOKENS_UNAVAILABLE",
                  "ESTIMATED"
                ]
              },
              "currency": {
                "type": "string",
                "nullable": true
              },
              "estimatedMinimum": {
                "type": "number",
                "minimum": 0,
                "nullable": true
              },
              "estimatedMaximum": {
                "type": "number",
                "minimum": 0,
                "nullable": true
              },
              "rateCardVersionId": {
                "type": "string",
                "format": "uuid",
                "nullable": true
              },
              "rateEffectiveFrom": {
                "type": "string",
                "format": "date-time",
                "nullable": true
              },
              "rateEffectiveUntil": {
                "type": "string",
                "format": "date-time",
                "nullable": true
              },
              "provider": {
                "type": "string",
                "nullable": true
              },
              "model": {
                "type": "string",
                "nullable": true
              },
              "basis": {
                "type": "string",
                "enum": [
                  "SCANNED_APPLICABLE_ROWS_ONLY"
                ]
              }
            },
            "required": [
              "state",
              "currency",
              "estimatedMinimum",
              "estimatedMaximum",
              "rateCardVersionId",
              "rateEffectiveFrom",
              "rateEffectiveUntil",
              "provider",
              "model",
              "basis"
            ]
          },
          "reasons": {
            "type": "array",
            "items": {
              "type": "object",
              "additionalProperties": false,
              "properties": {
                "code": {
                  "type": "string"
                },
                "rows": {
                  "type": "integer",
                  "minimum": 1
                }
              },
              "required": [
                "code",
                "rows"
              ]
            }
          },
          "assumptions": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "modelInvoked": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "budgetReserved": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "releaseEvidenceCreated": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "schemaVersion",
          "selection",
          "from",
          "to",
          "observedAt",
          "expiresAt",
          "populationFingerprint",
          "coverage",
          "calls",
          "tokens",
          "cost",
          "reasons",
          "assumptions",
          "modelInvoked",
          "budgetReserved",
          "releaseEvidenceCreated"
        ]
      },
      "PushEvaluatorRuntimeObservationV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "observationVersion": {
            "type": "string",
            "enum": [
              "ollama-runtime-observation-v1"
            ]
          },
          "runtimeVersion": {
            "type": "string"
          },
          "modelName": {
            "type": "string"
          },
          "reportedManifestDigest": {
            "type": "string"
          },
          "modelFamily": {
            "type": "string"
          },
          "parameterSize": {
            "type": "string"
          },
          "quantization": {
            "type": "string"
          },
          "nativeContextTokens": {
            "type": "integer",
            "minimum": 1
          },
          "capabilities": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "fingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "observationVersion",
          "runtimeVersion",
          "modelName",
          "reportedManifestDigest",
          "modelFamily",
          "parameterSize",
          "quantization",
          "nativeContextTokens",
          "capabilities",
          "fingerprint"
        ]
      },
      "PushEvaluatorBlockedRowsCompletenessV1": {
        "type": "string",
        "enum": [
          "COMPLETE",
          "PARTIAL",
          "UNAVAILABLE"
        ]
      }
    }
  },
  "removePaths": [],
  "removeSchemas": [
    "PushProfileEvaluatorBinding",
    "PushScoreEvaluatorAggregation",
    "PushEvaluatorScoreWeight",
    "PreviewPushScoreScenarioEvaluatorCell",
    "PushScoreFormulaPreviewEvaluator",
    "PushExactSuccessorEvaluatorHeadExpectation",
    "PushEvaluatorResultSummaryItem",
    "PushEvaluatorBlockedRowsCompleteness",
    "PushEvaluatorResultsSummary",
    "PushEvaluatorRow",
    "PushEvaluatorRowsPage",
    "PushEvaluatorTriageMatrixColumn",
    "PushEvaluatorTriageMatrixCell",
    "PushEvaluatorTriageMatrixRow",
    "PushEvaluatorTriageMatrixPage",
    "PushProblemAssociationEvaluator",
    "PushAllEvaluatorRow",
    "PushEvaluatorRowStatusCount",
    "PushAllEvaluatorRowsPage",
    "PushEvaluatorPlanBinding",
    "PushEvaluatorPlanLineage"
  ]
};
evaluator_catalog.base.schemas.PushEvaluatorExecutionResultEnvelopeV1 =
  evaluator_catalog.audit.schemas.PushEvaluatorExecutionResultEnvelopeV1;
