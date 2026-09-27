export const audit_traces = {
  "base": {
    "paths": {
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange": {
        "get": {
          "operationId": "getPushSemanticExchange",
          "tags": [
            "Push Quality Score Explanation"
          ],
          "summary": "getPushSemanticExchange",
          "parameters": [
            {
              "name": "runId",
              "in": "path",
              "required": true,
              "description": "Evaluation run identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "rowId",
              "in": "path",
              "required": true,
              "description": "Source row identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "rowEvaluationId",
              "in": "path",
              "required": true,
              "description": "Immutable row evaluation revision.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "stageAttemptId",
              "in": "path",
              "required": true,
              "description": "Bounded semantic stage attempt.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushSemanticExchange"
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
            "413": {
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
      "PushTraceContentState": {
        "type": "string",
        "enum": [
          "AVAILABLE",
          "NOT_PRODUCED",
          "EXPIRED",
          "UNAVAILABLE"
        ]
      },
      "PushLlmMessage": {
        "type": "object",
        "properties": {
          "role": {
            "type": "string",
            "enum": [
              "system",
              "user"
            ]
          },
          "content": {
            "type": "string"
          }
        },
        "required": [
          "role",
          "content"
        ],
        "additionalProperties": false
      },
      "PushLlmRequestSnapshot": {
        "type": "object",
        "properties": {
          "provider": {
            "type": "string"
          },
          "model": {
            "type": "string"
          },
          "messages": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushLlmMessage"
            }
          },
          "body": {
            "type": "object",
            "additionalProperties": true
          },
          "maximumOutputTokens": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "responseSchemaName": {
            "type": "string"
          },
          "responseSchema": {
            "type": "object",
            "additionalProperties": true
          },
          "runtimeOptions": {
            "type": "object",
            "additionalProperties": true
          },
          "toolsEnabled": {
            "type": "boolean"
          },
          "providerStorageEnabled": {
            "type": "boolean"
          },
          "inputDigest": {
            "type": "string"
          },
          "envelopeDigest": {
            "type": "string"
          },
          "securedRequestDigest": {
            "type": "string"
          }
        },
        "required": [
          "provider",
          "model",
          "messages",
          "body",
          "maximumOutputTokens",
          "responseSchemaName",
          "responseSchema",
          "runtimeOptions",
          "toolsEnabled",
          "providerStorageEnabled",
          "inputDigest",
          "envelopeDigest",
          "securedRequestDigest"
        ],
        "additionalProperties": false
      },
      "PushLlmResponseSnapshot": {
        "type": "object",
        "properties": {
          "representation": {
            "type": "string",
            "enum": [
              "NORMALIZED_ACCEPTED_TYPED_RESULT"
            ]
          },
          "schemaVersion": {
            "type": "string"
          },
          "payload": {
            "type": "object",
            "additionalProperties": true
          },
          "outputFingerprint": {
            "type": "string"
          }
        },
        "required": [
          "representation",
          "schemaVersion",
          "payload",
          "outputFingerprint"
        ],
        "additionalProperties": false
      },
      "PushSemanticExchange": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-score-explanation-v1"
            ]
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "stageAttemptId": {
            "type": "string",
            "format": "uuid"
          },
          "taskType": {
            "$ref": "#/components/schemas/PushSemanticTaskType"
          },
          "attemptNumber": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "attemptStatus": {
            "type": "string"
          },
          "failureReasonCode": {
            "type": "string",
            "nullable": true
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
          "retentionDeadline": {
            "type": "string",
            "format": "date-time"
          },
          "requestState": {
            "$ref": "#/components/schemas/PushTraceContentState"
          },
          "requestReasonCode": {
            "type": "string",
            "nullable": true
          },
          "request": {
            "$ref": "#/components/schemas/PushLlmRequestSnapshot",
            "nullable": true
          },
          "llmRequestText": {
            "type": "string",
            "nullable": true
          },
          "responseState": {
            "$ref": "#/components/schemas/PushTraceContentState"
          },
          "responseReasonCode": {
            "type": "string",
            "nullable": true
          },
          "response": {
            "$ref": "#/components/schemas/PushLlmResponseSnapshot",
            "nullable": true
          },
          "llmResponseText": {
            "type": "string",
            "nullable": true
          },
          "llmResponseUnavailableReason": {
            "type": "string",
            "nullable": true
          },
          "rawProviderResponseStored": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "reasoningStored": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "contractVersion",
          "runId",
          "rowId",
          "rowEvaluationId",
          "stageAttemptId",
          "taskType",
          "attemptNumber",
          "attemptStatus",
          "failureReasonCode",
          "startedAt",
          "completedAt",
          "retentionDeadline",
          "requestState",
          "requestReasonCode",
          "request",
          "llmRequestText",
          "responseState",
          "responseReasonCode",
          "response",
          "llmResponseText",
          "llmResponseUnavailableReason",
          "rawProviderResponseStored",
          "reasoningStored"
        ],
        "additionalProperties": false
      }
    }
  },
  "audit": {
    "paths": {
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange": {
        "get": {
          "operationId": "getPushSemanticExchangeV1",
          "tags": [
            "Push Quality Score Explanation V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "$ref": "#/components/parameters/RowId"
            },
            {
              "$ref": "#/components/parameters/RowEvaluationId"
            },
            {
              "$ref": "#/components/parameters/StageAttemptId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushSemanticExchangeV1"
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
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}/attempts/{attemptId}/members/{memberId}/exchange": {
        "get": {
          "operationId": "getPushEvaluatorAttemptExchange",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "evaluatorCode",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushEvaluatorAttemptExchangeV1"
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
          "description": "Lazy read of one exact saved visible LLM exchange. Current project access, PUSH_QUALITY_PROFILE_READ and PUSH_QUALITY_LLM_TRACE_READ are checked before storage. Exact immutable attempt/member and diagnostic version selection; physical call and batch are server-resolved, never URL overrides. Missing exchange is pending or unavailable; no neighboring attempt, latest prompt or provider fallback. Expiry/deletion of any shared subject, source deadline or private batch deadline hides both message bodies. PostgreSQL retention is rechecked before emission. No raw provider envelope, hidden reasoning, protected oracle or private artifact locator is read. Usage belongs once to the physical exchange, not to each member. This read creates no provider call, mutation or independent control/readiness evidence."
        }
      },
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/attempts/{attemptId}/members/{memberId}/exchange": {
        "get": {
          "operationId": "getPushEvaluatorTestAttemptExchange",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "evaluatorCode",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string"
              }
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
                    "$ref": "#/components/schemas/PushEvaluatorAttemptExchangeV1"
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
          "description": "Lazy read of one exact saved visible LLM exchange. Current project access, PUSH_QUALITY_PROFILE_READ and PUSH_QUALITY_LLM_TRACE_READ are checked before storage. Exact immutable attempt/member and diagnostic version selection; physical call and batch are server-resolved, never URL overrides. Missing exchange is pending or unavailable; no neighboring attempt, latest prompt or provider fallback. Expiry/deletion of any shared subject, source deadline or private batch deadline hides both message bodies. PostgreSQL retention is rechecked before emission. No raw provider envelope, hidden reasoning, protected oracle or private artifact locator is read. Usage belongs once to the physical exchange, not to each member. This read creates no provider call, mutation or independent control/readiness evidence."
        }
      }
    },
    "schemas": {
      "PushTraceContentStateV1": {
        "type": "string",
        "enum": [
          "AVAILABLE",
          "NOT_PRODUCED",
          "EXPIRED",
          "UNAVAILABLE"
        ]
      },
      "PushLlmMessageV1": {
        "type": "object",
        "properties": {
          "role": {
            "type": "string",
            "enum": [
              "system",
              "user"
            ]
          },
          "content": {
            "type": "string"
          }
        },
        "required": [
          "role",
          "content"
        ],
        "additionalProperties": false
      },
      "PushLlmRequestSnapshotV1": {
        "type": "object",
        "properties": {
          "provider": {
            "type": "string"
          },
          "model": {
            "type": "string"
          },
          "messages": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushLlmMessageV1"
            }
          },
          "body": {
            "type": "object",
            "additionalProperties": true
          },
          "maximumOutputTokens": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "responseSchemaName": {
            "type": "string"
          },
          "responseSchema": {
            "type": "object",
            "additionalProperties": true
          },
          "runtimeOptions": {
            "type": "object",
            "additionalProperties": true
          },
          "toolsEnabled": {
            "type": "boolean"
          },
          "providerStorageEnabled": {
            "type": "boolean"
          },
          "inputDigest": {
            "type": "string"
          },
          "envelopeDigest": {
            "type": "string"
          },
          "securedRequestDigest": {
            "type": "string"
          }
        },
        "required": [
          "provider",
          "model",
          "messages",
          "body",
          "maximumOutputTokens",
          "responseSchemaName",
          "responseSchema",
          "runtimeOptions",
          "toolsEnabled",
          "providerStorageEnabled",
          "inputDigest",
          "envelopeDigest",
          "securedRequestDigest"
        ],
        "additionalProperties": false
      },
      "PushLlmResponseSnapshotV1": {
        "type": "object",
        "properties": {
          "representation": {
            "type": "string",
            "enum": [
              "NORMALIZED_ACCEPTED_TYPED_RESULT"
            ]
          },
          "schemaVersion": {
            "type": "string"
          },
          "payload": {
            "type": "object",
            "additionalProperties": true
          },
          "outputFingerprint": {
            "type": "string"
          }
        },
        "required": [
          "representation",
          "schemaVersion",
          "payload",
          "outputFingerprint"
        ],
        "additionalProperties": false
      },
      "PushSemanticExchangeV1": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-score-explanation-v1"
            ]
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "stageAttemptId": {
            "type": "string",
            "format": "uuid"
          },
          "taskType": {
            "$ref": "#/components/schemas/PushSemanticTaskTypeV1"
          },
          "attemptNumber": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "attemptStatus": {
            "type": "string"
          },
          "failureReasonCode": {
            "type": "string",
            "nullable": true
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
          "retentionDeadline": {
            "type": "string",
            "format": "date-time"
          },
          "requestState": {
            "$ref": "#/components/schemas/PushTraceContentStateV1"
          },
          "requestReasonCode": {
            "type": "string",
            "nullable": true
          },
          "request": {
            "$ref": "#/components/schemas/PushLlmRequestSnapshotV1",
            "nullable": true
          },
          "llmRequestText": {
            "type": "string",
            "nullable": true
          },
          "responseState": {
            "$ref": "#/components/schemas/PushTraceContentStateV1"
          },
          "responseReasonCode": {
            "type": "string",
            "nullable": true
          },
          "response": {
            "$ref": "#/components/schemas/PushLlmResponseSnapshotV1",
            "nullable": true
          },
          "llmResponseText": {
            "type": "string",
            "nullable": true
          },
          "llmResponseUnavailableReason": {
            "type": "string",
            "nullable": true
          },
          "rawProviderResponseStored": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "reasoningStored": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "contractVersion",
          "runId",
          "rowId",
          "rowEvaluationId",
          "stageAttemptId",
          "taskType",
          "attemptNumber",
          "attemptStatus",
          "failureReasonCode",
          "startedAt",
          "completedAt",
          "retentionDeadline",
          "requestState",
          "requestReasonCode",
          "request",
          "llmRequestText",
          "responseState",
          "responseReasonCode",
          "response",
          "llmResponseText",
          "llmResponseUnavailableReason",
          "rawProviderResponseStored",
          "reasoningStored"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorLlmExchangeV1": {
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
          "model": {
            "type": "string"
          },
          "promptVersion": {
            "type": "string"
          },
          "llmRequestText": {
            "type": "string"
          },
          "llmResponseText": {
            "type": "string",
            "nullable": true
          },
          "unavailableReason": {
            "type": "string",
            "nullable": true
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
          }
        },
        "required": [
          "attemptId",
          "status",
          "taskType",
          "model",
          "promptVersion",
          "llmRequestText",
          "llmResponseText",
          "unavailableReason",
          "inputTokens",
          "outputTokens",
          "latencyMillis",
          "startedAt",
          "completedAt"
        ]
      },
      "PushEvaluatorSourceTraceV1": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "traceVersion",
          "sourceClauseIds",
          "sourceDigests",
          "scopeStatement",
          "contributionOwner",
          "overlapExclusions"
        ],
        "properties": {
          "traceVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-source-trace-v1"
            ]
          },
          "sourceClauseIds": {
            "type": "array",
            "minItems": 1,
            "maxItems": 32,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "pattern": "^(?:PUSH|BRAND|CORPUS|REMARKS|SAMOKAT_20260807)-[0-9]{3}$|^E13-D[0-9]{2}$"
            }
          },
          "sourceDigests": {
            "type": "array",
            "minItems": 1,
            "maxItems": 3,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            }
          },
          "scopeStatement": {
            "type": "string",
            "minLength": 1,
            "maxLength": 2000
          },
          "contributionOwner": {
            "type": "string",
            "minLength": 1,
            "maxLength": 120
          },
          "overlapExclusions": {
            "type": "array",
            "maxItems": 32,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            }
          }
        }
      }
    }
  },
  "removePaths": [],
  "removeSchemas": [
    "PushTraceContentState",
    "PushLlmMessage",
    "PushLlmRequestSnapshot",
    "PushLlmResponseSnapshot",
    "PushSemanticExchange"
  ]
};
