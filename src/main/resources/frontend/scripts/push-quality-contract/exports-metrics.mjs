export const exports_metrics = {
  "base": {
    "paths": {
      "/api/v1/projects/{projectId}/push-evaluations/calendar": {
        "get": {
          "operationId": "getPushQualityCalendar",
          "tags": [
            "Push Quality Calendar"
          ],
          "summary": "getPushQualityCalendar",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "windowDays",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "enum": [
                  7,
                  30,
                  90
                ],
                "default": 90
              }
            },
            {
              "name": "timeZone",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "default": "Europe/Moscow"
              }
            },
            {
              "name": "runScope",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "batch",
                  "all",
                  "corrections"
                ]
              }
            },
            {
              "name": "metric",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "overall-score",
                  "review-block-rate",
                  "near-duplicate-rate",
                  "execution-completeness"
                ]
              }
            },
            {
              "name": "If-None-Match",
              "in": "header",
              "required": false,
              "description": "Previously returned calendar snapshot token.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushQualityCalendarResponse"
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
      },
      "/api/v1/projects/{projectId}/push-evaluations/investigation": {
        "get": {
          "operationId": "getPushQualityInvestigation",
          "tags": [
            "Push Quality Investigation"
          ],
          "summary": "getPushQualityInvestigation",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "windowDays",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "enum": [
                  7,
                  30,
                  90
                ],
                "default": 90
              }
            },
            {
              "name": "runScope",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "batch",
                  "all",
                  "corrections"
                ],
                "default": "batch"
              }
            },
            {
              "name": "candidateRunId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "baselineMode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "previous-compatible",
                  "explicit"
                ],
                "default": "previous-compatible"
              }
            },
            {
              "name": "baselineRunId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "hierarchy",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "macro",
                  "formula"
                ],
                "default": "macro"
              }
            },
            {
              "name": "metric",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "delta",
                  "score",
                  "coverage",
                  "state"
                ],
                "default": "delta"
              }
            },
            {
              "name": "If-None-Match",
              "in": "header",
              "required": false,
              "description": "Previously returned investigation snapshot token.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushQualityInvestigationResponse"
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
      },
      "/api/v1/projects/{projectId}/push-evaluations/investigation/selections/{selectionId}/rows": {
        "get": {
          "operationId": "listPushQualityInvestigationAffectedRows",
          "tags": [
            "Push Quality Investigation"
          ],
          "summary": "listPushQualityInvestigationAffectedRows",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "selectionId",
              "in": "path",
              "required": true,
              "description": "Opaque server-owned selection identifier.",
              "schema": {
                "type": "string",
                "pattern": "^[0-9a-f]{64}$"
              }
            },
            {
              "name": "snapshotToken",
              "in": "query",
              "required": true,
              "description": "Snapshot token returned by getPushQualityInvestigation.",
              "schema": {
                "type": "string",
                "pattern": "^[0-9a-f]{64}$"
              }
            },
            {
              "name": "page",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 0,
                "default": 0
              }
            },
            {
              "name": "size",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 100,
                "default": 25
              }
            },
            {
              "name": "sort",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "attention-first",
                  "row-number-asc"
                ],
                "default": "attention-first"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushQualityInvestigationAffectedRowsResponse"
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
      },
      "/api/v1/projects/{projectId}/push-evaluations/problem-associations": {
        "get": {
          "operationId": "getPushProblemAssociations",
          "tags": [
            "Push Quality Problem Associations"
          ],
          "summary": "getPushProblemAssociations",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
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
              "name": "windowDays",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 366,
                "default": 90
              }
            },
            {
              "name": "segmentId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 160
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
              "name": "source",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 500
              }
            },
            {
              "name": "runTypes",
              "in": "query",
              "required": false,
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": [
                    "INITIAL",
                    "FULL_RESCORE"
                  ]
                }
              }
            },
            {
              "name": "rowVerdicts",
              "in": "query",
              "required": false,
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": [
                    "PASS",
                    "REVIEW",
                    "BLOCK"
                  ]
                }
              }
            },
            {
              "name": "problemMode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "LOW_SCORE_OR_FINDING"
                ]
              }
            },
            {
              "name": "minimumSupportRows",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 100000,
                "default": 10
              }
            },
            {
              "name": "minimumSupportRuns",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 10000,
                "default": 3
              }
            },
            {
              "name": "includeLowSupport",
              "in": "query",
              "required": false,
              "schema": {
                "type": "boolean",
                "default": true
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushProblemAssociationsResponse"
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
      },
      "/api/v1/projects/{projectId}/push-evaluations/problem-associations/pairs/{leftEvaluatorCode}/{rightEvaluatorCode}/occurrences": {
        "get": {
          "operationId": "listPushProblemAssociationOccurrences",
          "tags": [
            "Push Quality Problem Associations"
          ],
          "summary": "listPushProblemAssociationOccurrences",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "leftEvaluatorCode",
              "in": "path",
              "required": true,
              "description": "Canonical left evaluator code.",
              "schema": {
                "type": "string",
                "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
              }
            },
            {
              "name": "rightEvaluatorCode",
              "in": "path",
              "required": true,
              "description": "Canonical right evaluator code.",
              "schema": {
                "type": "string",
                "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
              }
            },
            {
              "name": "snapshotToken",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "pattern": "^[0-9a-f]{64}$"
              }
            },
            {
              "name": "page",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 0,
                "default": 0
              }
            },
            {
              "name": "size",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 100,
                "default": 25
              }
            },
            {
              "name": "sort",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "LATEST_DESC"
                ]
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushProblemAssociationOccurrencesResponse"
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
      },
      "/api/v1/push-evaluations/{runId}/dashboard": {
        "get": {
          "operationId": "getPushEvaluationDashboard",
          "tags": [
            "Push Quality Metrics"
          ],
          "summary": "getPushEvaluationDashboard",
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
              "name": "X-Push-Snapshot-Token",
              "in": "header",
              "required": false,
              "description": "Opaque server-issued snapshot token.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "systemVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "effectiveVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "severity",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "ruleCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "claimType",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "clusterId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "reviewState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "language",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "duplicate",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "outlier",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "semanticState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushDashboardResponse"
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
      },
      "/api/v1/projects/{projectId}/push-evaluations/trends": {
        "get": {
          "operationId": "getPushEvaluationTrends",
          "tags": [
            "Push Quality Metrics"
          ],
          "summary": "getPushEvaluationTrends",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "metricKey",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "profileId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushTrendResponse"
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
      },
      "/api/v1/projects/{projectId}/push-evaluations/compare": {
        "get": {
          "operationId": "comparePushEvaluations",
          "tags": [
            "Push Quality Metrics"
          ],
          "summary": "comparePushEvaluations",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "baselineRunId",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "candidateRunId",
              "in": "query",
              "required": true,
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
                    "$ref": "#/components/schemas/PushCompareResponse"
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
      },
      "/api/v1/push-evaluations/{runId}/export": {
        "get": {
          "operationId": "downloadPushAnnotatedExport",
          "tags": [
            "Push Quality Exports"
          ],
          "summary": "downloadPushAnnotatedExport",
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
              "name": "format",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "annotated_csv",
                  "evaluator_results_csv"
                ]
              }
            },
            {
              "name": "X-Push-Snapshot-Token",
              "in": "header",
              "required": false,
              "description": "Opaque server-issued snapshot token.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "systemVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "effectiveVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "severity",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "ruleCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "claimType",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "clusterId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "reviewState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "language",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "duplicate",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "outlier",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "semanticState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "text/csv": {
                  "schema": {
                    "type": "string",
                    "format": "binary"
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
      },
      "/api/v1/push-evaluations/{runId}/export/summary": {
        "get": {
          "operationId": "downloadPushHumanSummary",
          "tags": [
            "Push Quality Exports"
          ],
          "summary": "downloadPushHumanSummary",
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
              "name": "X-Push-Snapshot-Token",
              "in": "header",
              "required": false,
              "description": "Opaque server-issued snapshot token.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "systemVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "effectiveVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "severity",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "ruleCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "claimType",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "clusterId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "reviewState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "language",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "duplicate",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "outlier",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "semanticState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "text/plain": {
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
      },
      "/api/v1/push-evaluations/{runId}/exports": {
        "post": {
          "operationId": "createPushCorrectedExport",
          "tags": [
            "Push Quality Exports"
          ],
          "summary": "createPushCorrectedExport",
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
              "name": "Idempotency-Key",
              "in": "header",
              "required": false,
              "description": "Stable key for replaying one logical command.",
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
                  "$ref": "#/components/schemas/PushCorrectedExportRequest"
                }
              }
            }
          },
          "responses": {
            "202": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushCorrectedExportCreated"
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
      },
      "/api/v1/push-evaluations/{runId}/exports/{exportId}": {
        "get": {
          "operationId": "getPushExportStatus",
          "tags": [
            "Push Quality Exports"
          ],
          "summary": "getPushExportStatus",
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
              "name": "exportId",
              "in": "path",
              "required": true,
              "description": "Corrected export job identifier.",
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
                    "$ref": "#/components/schemas/PushExportStatus"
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
      },
      "/api/v1/push-evaluations/{runId}/exports/{exportId}/download": {
        "get": {
          "operationId": "downloadPushCorrectedExport",
          "tags": [
            "Push Quality Exports"
          ],
          "summary": "downloadPushCorrectedExport",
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
              "name": "exportId",
              "in": "path",
              "required": true,
              "description": "Corrected export job identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "X-Export-Token",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "text/csv": {
                  "schema": {
                    "type": "string",
                    "format": "binary"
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
      },
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports": {
        "post": {
          "operationId": "createPushDatasetExport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "createPushDatasetExport",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "datasetId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key for one canonical dataset export request.",
              "schema": {
                "type": "string",
                "minLength": 1,
                "maxLength": 200
              }
            },
            {
              "name": "format",
              "in": "query",
              "required": true,
              "description": "Required dataset export artifact format.",
              "schema": {
                "type": "string",
                "enum": [
                  "CSV",
                  "JSON"
                ]
              }
            },
            {
              "name": "oracleProfile",
              "in": "query",
              "required": false,
              "description": "REDACTED is the default; PRIVILEGED requires oracle permission on request and download.",
              "schema": {
                "type": "string",
                "enum": [
                  "REDACTED",
                  "PRIVILEGED"
                ]
              }
            },
            {
              "name": "revision",
              "in": "query",
              "required": false,
              "description": "Immutable temporal revision; omitted resolves the current revision.",
              "schema": {
                "type": "integer",
                "format": "int64",
                "minimum": 1
              }
            },
            {
              "name": "search",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 512
              }
            },
            {
              "name": "lifecycleStatuses",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": [
                    "ACTIVE",
                    "ARCHIVED",
                    "DELETED"
                  ]
                },
                "maxItems": 50
              }
            },
            {
              "name": "labelStatuses",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": [
                    "UNLABELED",
                    "LABELED",
                    "REVIEWED",
                    "ADJUDICATED"
                  ]
                },
                "maxItems": 50
              }
            },
            {
              "name": "expectedVerdicts",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": [
                    "PASS",
                    "WARN",
                    "REVIEW",
                    "BLOCK"
                  ]
                },
                "maxItems": 50
              }
            },
            {
              "name": "evaluatorCodes",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
                },
                "maxItems": 50
              }
            },
            {
              "name": "slices",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "maxLength": 120
                },
                "maxItems": 50
              }
            },
            {
              "name": "sourceTypes",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": [
                    "MANUAL",
                    "CSV",
                    "AUDIT_ROW_COPY",
                    "API"
                  ]
                },
                "maxItems": 50
              }
            },
            {
              "name": "updatedFrom",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "updatedTo",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "format": "date-time"
              }
            },
            {
              "name": "sortField",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "UPDATED_AT",
                  "ITEM_KEY",
                  "LABEL_STATUS",
                  "LIFECYCLE",
                  "EXPECTED_VERDICT",
                  "SOURCE_TYPE"
                ]
              }
            },
            {
              "name": "sortDirection",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "ASC",
                  "DESC"
                ]
              }
            },
            {
              "name": "cursor",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 1024
              }
            },
            {
              "name": "page",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 0,
                "maximum": 10000
              }
            },
            {
              "name": "pageSize",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 100
              }
            },
            {
              "name": "selectionMode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "MATCHING",
                  "EXPLICIT"
                ]
              }
            },
            {
              "name": "includedIds",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "format": "uuid"
                },
                "maxItems": 1000
              }
            },
            {
              "name": "excludedIds",
              "in": "query",
              "style": "form",
              "explode": true,
              "description": "Repeated or comma-delimited bounded selection values.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "format": "uuid"
                },
                "maxItems": 1000
              }
            }
          ],
          "responses": {
            "202": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushDatasetExportJob"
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
      },
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}": {
        "get": {
          "operationId": "getPushDatasetExport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetExport",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "datasetId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "exportJobId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset export identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "headers": {
                "ETag": {
                  "description": "Strong temporal resource revision ETag.",
                  "schema": {
                    "type": "string"
                  }
                }
              },
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushDatasetExportJob"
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
      },
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}/download": {
        "get": {
          "operationId": "downloadPushDatasetExport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "downloadPushDatasetExport",
          "parameters": [
            {
              "name": "projectId",
              "in": "path",
              "required": true,
              "description": "Authorized project identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "datasetId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "exportJobId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset export identifier.",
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
                "application/octet-stream": {
                  "schema": {
                    "type": "string",
                    "format": "binary"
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
      "PushProblemAssociationSnapshot": {
        "type": "object",
        "properties": {
          "token": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "generatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "dataWatermark": {
            "type": "string",
            "format": "date-time"
          },
          "expiresAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "token",
          "generatedAt",
          "dataWatermark",
          "expiresAt"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationSelection": {
        "type": "object",
        "properties": {
          "from": {
            "type": "string",
            "format": "date-time"
          },
          "to": {
            "type": "string",
            "format": "date-time"
          },
          "segmentId": {
            "type": "string",
            "nullable": true
          },
          "profileId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "source": {
            "type": "string",
            "nullable": true
          },
          "runTypes": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "INITIAL",
                "FULL_RESCORE"
              ]
            }
          },
          "rowVerdicts": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "PASS",
                "REVIEW",
                "BLOCK"
              ]
            }
          },
          "minimumSupportRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "minimumSupportRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "includeLowSupport": {
            "type": "boolean"
          }
        },
        "required": [
          "from",
          "to",
          "segmentId",
          "profileId",
          "source",
          "runTypes",
          "rowVerdicts",
          "minimumSupportRows",
          "minimumSupportRuns",
          "includeLowSupport"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationPopulation": {
        "type": "object",
        "properties": {
          "foundRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "includedRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "excludedRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "rowObservations": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "observedResults": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "eligibleResults": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "expectedResults": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "evaluatorCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "foundRuns",
          "includedRuns",
          "excludedRuns",
          "rowObservations",
          "observedResults",
          "eligibleResults",
          "expectedResults",
          "evaluatorCount"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationComparability": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string",
            "enum": [
              "COMPARABLE",
              "UNKNOWN",
              "NO_DATA"
            ]
          },
          "segmentId": {
            "type": "string",
            "nullable": true
          },
          "configurationFingerprint": {
            "type": "string",
            "nullable": true
          },
          "excludedRunReasonCounts": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            }
          }
        },
        "required": [
          "status",
          "segmentId",
          "configurationFingerprint",
          "excludedRunReasonCounts"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationPolicy": {
        "type": "object",
        "properties": {
          "version": {
            "type": "string",
            "enum": [
              "push-evaluator-problem-signal-v1"
            ]
          },
          "mode": {
            "type": "string",
            "enum": [
              "LOW_SCORE_OR_FINDING"
            ]
          },
          "scoreBelow": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100
          },
          "thresholdSource": {
            "type": "string",
            "enum": [
              "ANALYTICS_POLICY"
            ]
          },
          "rowVerdictUsage": {
            "type": "string",
            "enum": [
              "FILTER_ONLY"
            ]
          },
          "unscoredTreatment": {
            "type": "string",
            "enum": [
              "EXCLUDED"
            ]
          }
        },
        "required": [
          "version",
          "mode",
          "scoreBelow",
          "thresholdSource",
          "rowVerdictUsage",
          "unscoredTreatment"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationMetricScale": {
        "type": "object",
        "properties": {
          "type": {
            "type": "string",
            "enum": [
              "FIXED",
              "POPULATION_STEPS",
              "FIXED_AROUND_ONE"
            ]
          },
          "boundaries": {
            "type": "array",
            "items": {
              "type": "number",
              "format": "double"
            }
          }
        },
        "required": [
          "type",
          "boundaries"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationScales": {
        "type": "object",
        "properties": {
          "jaccard": {
            "$ref": "#/components/schemas/PushProblemAssociationMetricScale"
          },
          "count": {
            "$ref": "#/components/schemas/PushProblemAssociationMetricScale"
          },
          "lift": {
            "$ref": "#/components/schemas/PushProblemAssociationMetricScale"
          }
        },
        "required": [
          "jaccard",
          "count",
          "lift"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationSupportRange": {
        "type": "object",
        "properties": {
          "minimum": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "maximum": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "defaultValue": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          }
        },
        "required": [
          "minimum",
          "maximum",
          "defaultValue"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarMetricBand": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "enum": [
              "risk",
              "watch",
              "good",
              "excellent"
            ]
          },
          "fromInclusive": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "toExclusive": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "label": {
            "type": "string"
          }
        },
        "required": [
          "id",
          "fromInclusive",
          "toExclusive",
          "label"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarMetricDefinition": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "enum": [
              "overall-score",
              "review-block-rate",
              "near-duplicate-rate",
              "execution-completeness"
            ]
          },
          "label": {
            "type": "string"
          },
          "unit": {
            "type": "string",
            "enum": [
              "SCORE",
              "PERCENT"
            ]
          },
          "direction": {
            "type": "string",
            "enum": [
              "HIGHER_IS_BETTER",
              "LOWER_IS_BETTER"
            ]
          },
          "precision": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "maximum": 4
          },
          "denominatorLabel": {
            "type": "string"
          },
          "bands": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityCalendarMetricBand"
            }
          },
          "regressionThreshold": {
            "type": "number",
            "format": "double"
          }
        },
        "required": [
          "id",
          "label",
          "unit",
          "direction",
          "precision",
          "denominatorLabel",
          "bands",
          "regressionThreshold"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarMetricValue": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "PARTIAL",
              "N/A",
              "EMPTY"
            ]
          },
          "value": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "numerator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0,
            "nullable": true
          },
          "denominator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0,
            "nullable": true
          },
          "band": {
            "type": "string",
            "enum": [
              "risk",
              "watch",
              "good",
              "excellent",
              "missing"
            ]
          },
          "reasonCode": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "status",
          "value",
          "numerator",
          "denominator",
          "band",
          "reasonCode"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarSignal": {
        "type": "object",
        "properties": {
          "code": {
            "type": "string"
          },
          "severity": {
            "type": "string",
            "enum": [
              "informative",
              "warning",
              "danger"
            ]
          },
          "label": {
            "type": "string"
          },
          "count": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          }
        },
        "required": [
          "code",
          "severity",
          "label",
          "count"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarRun": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceFilename": {
            "type": "string",
            "nullable": true
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "runType": {
            "type": "string",
            "enum": [
              "INITIAL",
              "FULL_RESCORE",
              "ROW_CORRECTION"
            ]
          },
          "occurredAt": {
            "type": "string",
            "format": "date-time"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "processedRows": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "completedChecks": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalChecks": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "verdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "segment": {
            "type": "string",
            "nullable": true
          },
          "metric": {
            "$ref": "#/components/schemas/PushQualityCalendarMetricValue"
          },
          "delta": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "comparisonStatus": {
            "type": "string",
            "enum": [
              "COMPARABLE",
              "NO_BASELINE",
              "INCOMPATIBLE",
              "NOT_AVAILABLE"
            ]
          },
          "comparisonReasons": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "resultUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "sourceFilename",
          "status",
          "runType",
          "occurredAt",
          "totalRows",
          "processedRows",
          "completedChecks",
          "totalChecks",
          "totalScore",
          "verdict",
          "segment",
          "metric",
          "delta",
          "comparisonStatus",
          "comparisonReasons",
          "resultUrl"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarDay": {
        "type": "object",
        "properties": {
          "date": {
            "type": "string",
            "format": "date"
          },
          "cadenceState": {
            "type": "string",
            "enum": [
              "OBSERVED",
              "NO_RUN"
            ]
          },
          "runCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "completedRunCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "activeRunCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "failedRunCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "segmentCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "primaryRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "metric": {
            "$ref": "#/components/schemas/PushQualityCalendarMetricValue"
          },
          "signals": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityCalendarSignal"
            }
          },
          "runs": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityCalendarRun"
            }
          }
        },
        "required": [
          "date",
          "cadenceState",
          "runCount",
          "completedRunCount",
          "activeRunCount",
          "failedRunCount",
          "segmentCount",
          "primaryRunId",
          "metric",
          "signals",
          "runs"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarWeekdaySummary": {
        "type": "object",
        "properties": {
          "dayOfWeek": {
            "type": "string",
            "enum": [
              "MONDAY",
              "TUESDAY",
              "WEDNESDAY",
              "THURSDAY",
              "FRIDAY",
              "SATURDAY",
              "SUNDAY"
            ]
          },
          "daysWithRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "runs": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "averageValue": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "reviewDays": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "blockDays": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "coverageWarningDays": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "dayOfWeek",
          "daysWithRuns",
          "runs",
          "averageValue",
          "reviewDays",
          "blockDays",
          "coverageWarningDays"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarAnomaly": {
        "type": "object",
        "properties": {
          "date": {
            "type": "string",
            "format": "date"
          },
          "code": {
            "type": "string"
          },
          "severity": {
            "type": "string",
            "enum": [
              "warning",
              "danger"
            ]
          },
          "label": {
            "type": "string"
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "segment": {
            "type": "string",
            "nullable": true
          },
          "delta": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "additionalReasons": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "date",
          "code",
          "severity",
          "label",
          "runId",
          "segment",
          "delta",
          "additionalReasons"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarWindow": {
        "type": "object",
        "properties": {
          "from": {
            "type": "string",
            "format": "date"
          },
          "to": {
            "type": "string",
            "format": "date"
          },
          "timeZone": {
            "type": "string"
          },
          "weekStartsOn": {
            "type": "string",
            "enum": [
              "MONDAY"
            ]
          }
        },
        "required": [
          "from",
          "to",
          "timeZone",
          "weekStartsOn"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarAppliedFilters": {
        "type": "object",
        "properties": {
          "runScope": {
            "type": "string",
            "enum": [
              "batch",
              "all",
              "corrections"
            ]
          },
          "metric": {
            "type": "string",
            "enum": [
              "overall-score",
              "review-block-rate",
              "near-duplicate-rate",
              "execution-completeness"
            ]
          }
        },
        "required": [
          "runScope",
          "metric"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarCounts": {
        "type": "object",
        "properties": {
          "runs": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "daysWithRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "anomalyDays": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "activeRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "runs",
          "daysWithRuns",
          "anomalyDays",
          "activeRuns"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarCapabilities": {
        "type": "object",
        "properties": {
          "expectedCadence": {
            "type": "boolean"
          },
          "profileFilter": {
            "type": "boolean"
          },
          "formulaGroups": {
            "type": "boolean"
          },
          "uiMacroGroups": {
            "type": "boolean"
          },
          "metrics": {
            "type": "array",
            "items": {
              "type": "string"
            }
          }
        },
        "required": [
          "expectedCadence",
          "profileFilter",
          "formulaGroups",
          "uiMacroGroups",
          "metrics"
        ],
        "additionalProperties": false
      },
      "PushQualityCalendarResponse": {
        "type": "object",
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-quality-calendar-v1"
            ]
          },
          "anomalyPolicyVersion": {
            "type": "string",
            "enum": [
              "push-quality-calendar-anomaly-v1"
            ]
          },
          "snapshotToken": {
            "type": "string"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "generatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "dataWatermark": {
            "type": "string",
            "format": "date-time"
          },
          "window": {
            "$ref": "#/components/schemas/PushQualityCalendarWindow"
          },
          "appliedFilters": {
            "$ref": "#/components/schemas/PushQualityCalendarAppliedFilters"
          },
          "metricDefinition": {
            "$ref": "#/components/schemas/PushQualityCalendarMetricDefinition"
          },
          "days": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityCalendarDay"
            }
          },
          "weekdaySummary": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityCalendarWeekdaySummary"
            }
          },
          "anomalies": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityCalendarAnomaly"
            }
          },
          "counts": {
            "$ref": "#/components/schemas/PushQualityCalendarCounts"
          },
          "capabilities": {
            "$ref": "#/components/schemas/PushQualityCalendarCapabilities"
          },
          "completeness": {
            "type": "string",
            "enum": [
              "COMPLETE",
              "PARTIAL"
            ]
          },
          "completenessReasons": {
            "type": "array",
            "items": {
              "type": "string"
            }
          }
        },
        "required": [
          "schemaVersion",
          "anomalyPolicyVersion",
          "snapshotToken",
          "projectId",
          "generatedAt",
          "dataWatermark",
          "window",
          "appliedFilters",
          "metricDefinition",
          "days",
          "weekdaySummary",
          "anomalies",
          "counts",
          "capabilities",
          "completeness",
          "completenessReasons"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationSnapshot": {
        "type": "object",
        "properties": {
          "token": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "generatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "dataWatermark": {
            "type": "string",
            "format": "date-time"
          },
          "expiresAt": {
            "type": "string",
            "format": "date-time"
          },
          "isCurrent": {
            "type": "boolean"
          }
        },
        "required": [
          "token",
          "generatedAt",
          "dataWatermark",
          "expiresAt",
          "isCurrent"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationCapabilities": {
        "type": "object",
        "properties": {
          "export": {
            "type": "boolean"
          },
          "sourcePreview": {
            "type": "boolean"
          },
          "explicitBaseline": {
            "type": "boolean"
          },
          "profileFilter": {
            "type": "boolean"
          },
          "modelFilter": {
            "type": "boolean"
          },
          "formulaGroups": {
            "type": "boolean"
          },
          "uiMacroGroups": {
            "type": "boolean"
          }
        },
        "required": [
          "export",
          "sourcePreview",
          "explicitBaseline",
          "profileFilter",
          "modelFilter",
          "formulaGroups",
          "uiMacroGroups"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationSelection": {
        "type": "object",
        "properties": {
          "windowDays": {
            "type": "integer",
            "format": "int32",
            "enum": [
              7,
              30,
              90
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
          "runScope": {
            "type": "string",
            "enum": [
              "batch",
              "all",
              "corrections"
            ]
          },
          "baselineMode": {
            "type": "string",
            "enum": [
              "previous-compatible",
              "explicit"
            ]
          },
          "hierarchy": {
            "type": "string",
            "enum": [
              "macro",
              "formula"
            ]
          },
          "metric": {
            "type": "string",
            "enum": [
              "delta",
              "score",
              "coverage",
              "state"
            ]
          },
          "candidateRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "baselineRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "populationCompatibilityStatus": {
            "type": "string",
            "enum": [
              "COMPATIBLE",
              "DIFFERENT",
              "NO_BASELINE"
            ]
          },
          "populationCompatibilityReason": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "windowDays",
          "from",
          "to",
          "runScope",
          "baselineMode",
          "hierarchy",
          "metric",
          "candidateRunId",
          "baselineRunId",
          "populationCompatibilityStatus",
          "populationCompatibilityReason"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationSummaryFact": {
        "type": "object",
        "properties": {
          "code": {
            "type": "string"
          },
          "severity": {
            "type": "string",
            "enum": [
              "danger",
              "warning",
              "informative",
              "neutral"
            ]
          },
          "runId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "baselineRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "nodeId": {
            "type": "string",
            "nullable": true
          },
          "parameters": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "string"
            }
          }
        },
        "required": [
          "code",
          "severity",
          "runId",
          "baselineRunId",
          "nodeId",
          "parameters"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationMetricValue": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "PARTIAL",
              "N_A",
              "NOT_CALCULATED",
              "FAILED"
            ]
          },
          "value": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          }
        },
        "required": [
          "status",
          "value"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationCounterMetric": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "PARTIAL",
              "N_A",
              "NOT_CALCULATED",
              "FAILED"
            ]
          },
          "numerator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "denominator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "percent": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "denominatorCode": {
            "type": "string"
          }
        },
        "required": [
          "status",
          "numerator",
          "denominator",
          "percent",
          "denominatorCode"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationRun": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "shortLabel": {
            "type": "string"
          },
          "occurredAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "sourceFilename": {
            "type": "string",
            "nullable": true
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "runType": {
            "type": "string",
            "enum": [
              "INITIAL",
              "FULL_RESCORE",
              "ROW_CORRECTION"
            ]
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "systemBatchVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "effectiveBatchVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "score": {
            "$ref": "#/components/schemas/PushQualityInvestigationMetricValue"
          },
          "formulaCoverage": {
            "$ref": "#/components/schemas/PushQualityInvestigationCounterMetric"
          },
          "executionCompleteness": {
            "$ref": "#/components/schemas/PushQualityInvestigationCounterMetric"
          },
          "configFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "populationFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$",
            "nullable": true
          },
          "segmentId": {
            "type": "string"
          },
          "profileId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "profileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "nullable": true
          },
          "baselineRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "populationCompatibilityStatus": {
            "type": "string",
            "enum": [
              "COMPATIBLE",
              "DIFFERENT",
              "NO_BASELINE"
            ]
          },
          "populationCompatibilityReason": {
            "type": "string",
            "nullable": true
          },
          "resultUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "shortLabel",
          "occurredAt",
          "completedAt",
          "sourceFilename",
          "sourceState",
          "runType",
          "status",
          "systemBatchVerdict",
          "effectiveBatchVerdict",
          "score",
          "formulaCoverage",
          "executionCompleteness",
          "configFingerprint",
          "populationFingerprint",
          "segmentId",
          "profileId",
          "profileVersion",
          "baselineRunId",
          "populationCompatibilityStatus",
          "populationCompatibilityReason",
          "resultUrl"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationSegment": {
        "type": "object",
        "properties": {
          "segmentId": {
            "type": "string"
          },
          "runIds": {
            "type": "array",
            "items": {
              "type": "string",
              "format": "uuid"
            }
          },
          "reasonCode": {
            "type": "string"
          }
        },
        "required": [
          "segmentId",
          "runIds",
          "reasonCode"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationCell": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "metricStatus": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "PARTIAL",
              "N_A",
              "NOT_CALCULATED",
              "FAILED"
            ]
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "delta": {
            "type": "number",
            "format": "double",
            "minimum": -100,
            "maximum": 100,
            "nullable": true
          },
          "populationCompatibilityStatus": {
            "type": "string",
            "enum": [
              "COMPATIBLE",
              "DIFFERENT",
              "NO_BASELINE"
            ]
          },
          "metricComparabilityStatus": {
            "type": "string",
            "enum": [
              "COMPARABLE",
              "INCOMPATIBLE",
              "NO_BASELINE"
            ]
          },
          "coverageNumerator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "coverageDenominator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "coverageCode": {
            "type": "string"
          },
          "executionStatus": {
            "type": "string",
            "enum": [
              "COMPLETED",
              "PARTIAL",
              "NOT_CALCULATED",
              "FAILED"
            ]
          },
          "systemVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "effectiveVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "frozenVersion": {
            "type": "string",
            "nullable": true
          },
          "affectedRowCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0,
            "nullable": true
          },
          "anomalyIds": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "selectionId": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "metricStatus",
          "score",
          "delta",
          "populationCompatibilityStatus",
          "metricComparabilityStatus",
          "coverageNumerator",
          "coverageDenominator",
          "coverageCode",
          "executionStatus",
          "systemVerdict",
          "effectiveVerdict",
          "frozenVersion",
          "affectedRowCount",
          "anomalyIds",
          "selectionId"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationHierarchyRow": {
        "type": "object",
        "properties": {
          "nodeId": {
            "type": "string"
          },
          "nodeType": {
            "type": "string",
            "enum": [
              "MACRO_GROUP",
              "FAMILY",
              "SCORE_GROUP",
              "EVALUATOR"
            ]
          },
          "parentNodeId": {
            "type": "string",
            "nullable": true
          },
          "code": {
            "type": "string"
          },
          "name": {
            "type": "string"
          },
          "depth": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "maximum": 2
          },
          "hasChildren": {
            "type": "boolean"
          },
          "cells": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationCell"
            }
          }
        },
        "required": [
          "nodeId",
          "nodeType",
          "parentNodeId",
          "code",
          "name",
          "depth",
          "hasChildren",
          "cells"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationAnomaly": {
        "type": "object",
        "properties": {
          "anomalyId": {
            "type": "string"
          },
          "type": {
            "type": "string",
            "enum": [
              "REGRESSION",
              "COVERAGE_LOSS",
              "EXECUTION_INCOMPLETE",
              "NEW_HARD_GATE",
              "FREQUENT_REVIEW",
              "VERSION_CHANGE",
              "FAILED_RUN",
              "SOURCE_EXPIRED"
            ]
          },
          "severity": {
            "type": "string",
            "enum": [
              "danger",
              "warning",
              "informative",
              "neutral"
            ]
          },
          "rank": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "rankReasonCode": {
            "type": "string"
          },
          "titleCode": {
            "type": "string"
          },
          "parameters": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "string"
            }
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "baselineRunId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "nodeId": {
            "type": "string",
            "nullable": true
          },
          "evaluatorCode": {
            "type": "string",
            "nullable": true
          },
          "metric": {
            "type": "string",
            "enum": [
              "score",
              "coverage",
              "execution-completeness",
              "version",
              "state"
            ],
            "nullable": true
          },
          "value": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "delta": {
            "type": "number",
            "format": "double",
            "minimum": -100,
            "maximum": 100,
            "nullable": true
          },
          "denominator": {
            "type": "integer",
            "format": "int64",
            "minimum": 0,
            "nullable": true
          },
          "populationCompatibilityStatus": {
            "type": "string",
            "enum": [
              "COMPATIBLE",
              "DIFFERENT",
              "NO_BASELINE"
            ]
          },
          "metricComparabilityStatus": {
            "type": "string",
            "enum": [
              "COMPARABLE",
              "INCOMPATIBLE",
              "NO_BASELINE"
            ]
          },
          "affectedRowCount": {
            "type": "integer",
            "format": "int64",
            "minimum": 0,
            "nullable": true
          },
          "selectionId": {
            "type": "string",
            "nullable": true
          },
          "navigationTarget": {
            "type": "string"
          }
        },
        "required": [
          "anomalyId",
          "type",
          "severity",
          "rank",
          "rankReasonCode",
          "titleCode",
          "parameters",
          "runId",
          "baselineRunId",
          "nodeId",
          "evaluatorCode",
          "metric",
          "value",
          "delta",
          "denominator",
          "populationCompatibilityStatus",
          "metricComparabilityStatus",
          "affectedRowCount",
          "selectionId",
          "navigationTarget"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationLegends": {
        "type": "object",
        "properties": {
          "metricStatuses": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "AVAILABLE",
                "PARTIAL",
                "N_A",
                "NOT_CALCULATED",
                "FAILED"
              ]
            }
          },
          "comparisonStatuses": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "COMPARABLE",
                "INCOMPATIBLE",
                "NO_BASELINE"
              ]
            }
          },
          "anomalyTypes": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "REGRESSION",
                "COVERAGE_LOSS",
                "EXECUTION_INCOMPLETE",
                "NEW_HARD_GATE",
                "FREQUENT_REVIEW",
                "VERSION_CHANGE",
                "FAILED_RUN",
                "SOURCE_EXPIRED"
              ]
            }
          }
        },
        "required": [
          "metricStatuses",
          "comparisonStatuses",
          "anomalyTypes"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationResponse": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-quality-investigation-v1"
            ]
          },
          "anomalyPolicyVersion": {
            "type": "string",
            "enum": [
              "push-quality-investigation-anomaly-v1"
            ]
          },
          "snapshot": {
            "$ref": "#/components/schemas/PushQualityInvestigationSnapshot"
          },
          "capabilities": {
            "$ref": "#/components/schemas/PushQualityInvestigationCapabilities"
          },
          "selection": {
            "$ref": "#/components/schemas/PushQualityInvestigationSelection"
          },
          "summaryFacts": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationSummaryFact"
            }
          },
          "runs": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationRun"
            },
            "maxItems": 16
          },
          "segments": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationSegment"
            }
          },
          "hierarchyRows": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationHierarchyRow"
            }
          },
          "anomalies": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationAnomaly"
            }
          },
          "legends": {
            "$ref": "#/components/schemas/PushQualityInvestigationLegends"
          }
        },
        "required": [
          "contractVersion",
          "anomalyPolicyVersion",
          "snapshot",
          "capabilities",
          "selection",
          "summaryFacts",
          "runs",
          "segments",
          "hierarchyRows",
          "anomalies",
          "legends"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationAffectedSelection": {
        "type": "object",
        "properties": {
          "selectionId": {
            "type": "string"
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "nodeId": {
            "type": "string"
          },
          "nodeType": {
            "type": "string",
            "enum": [
              "MACRO_GROUP",
              "FAMILY",
              "SCORE_GROUP",
              "EVALUATOR"
            ]
          },
          "evaluatorCodes": {
            "type": "array",
            "items": {
              "type": "string"
            },
            "minItems": 1
          },
          "policyCode": {
            "type": "string",
            "enum": [
              "push-quality-investigation-affected-v1"
            ]
          }
        },
        "required": [
          "selectionId",
          "runId",
          "nodeId",
          "nodeType",
          "evaluatorCodes",
          "policyCode"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationAffectedResult": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid",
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
          "reasonSummary": {
            "type": "string",
            "maxLength": 500,
            "nullable": true
          },
          "hasEvidence": {
            "type": "boolean"
          },
          "rank": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "rowDetailUrl": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "evaluatorCode",
          "rowEvaluationId",
          "status",
          "score",
          "reasonSummary",
          "hasEvidence",
          "rank",
          "rowDetailUrl"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationAffectedRow": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "systemVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "effectiveVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ],
            "nullable": true
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "contentVisibility": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED",
              "DELETED"
            ]
          },
          "sourcePreviewAllowed": {
            "type": "boolean"
          },
          "sourcePreview": {
            "type": "string",
            "maxLength": 4000,
            "nullable": true
          },
          "results": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushQualityInvestigationAffectedResult"
            },
            "minItems": 1
          }
        },
        "required": [
          "rowId",
          "rowNumber",
          "rowEvaluationId",
          "systemVerdict",
          "effectiveVerdict",
          "sourceState",
          "contentVisibility",
          "sourcePreviewAllowed",
          "sourcePreview",
          "results"
        ],
        "additionalProperties": false
      },
      "PushQualityInvestigationAffectedRowsResponse": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-quality-investigation-v1"
            ]
          },
          "snapshotToken": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "selection": {
            "$ref": "#/components/schemas/PushQualityInvestigationAffectedSelection"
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
            "maximum": 100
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
              "$ref": "#/components/schemas/PushQualityInvestigationAffectedRow"
            }
          }
        },
        "required": [
          "contractVersion",
          "snapshotToken",
          "selection",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "items"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationSupportRules": {
        "type": "object",
        "properties": {
          "rows": {
            "$ref": "#/components/schemas/PushProblemAssociationSupportRange"
          },
          "runs": {
            "$ref": "#/components/schemas/PushProblemAssociationSupportRange"
          }
        },
        "required": [
          "rows",
          "runs"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationPair": {
        "type": "object",
        "properties": {
          "leftOrdinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "rightOrdinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "eligibleRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "leftProblemRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "rightProblemRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "coAffectedRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "unionProblemRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "coProblemRate": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "jaccard": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "lift": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "nullable": true
          },
          "supportRuns": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "latestOccurrenceAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "lowSupport": {
            "type": "boolean"
          }
        },
        "required": [
          "leftOrdinal",
          "rightOrdinal",
          "eligibleRows",
          "leftProblemRows",
          "rightProblemRows",
          "coAffectedRows",
          "unionProblemRows",
          "coProblemRate",
          "jaccard",
          "lift",
          "supportRuns",
          "latestOccurrenceAt",
          "lowSupport"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationRankedPair": {
        "type": "object",
        "properties": {
          "leftOrdinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "rightOrdinal": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "rank": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          }
        },
        "required": [
          "leftOrdinal",
          "rightOrdinal",
          "rank"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationClusterCapability": {
        "type": "object",
        "properties": {
          "available": {
            "type": "boolean"
          },
          "algorithm": {
            "type": "string",
            "nullable": true
          },
          "version": {
            "type": "string",
            "nullable": true
          },
          "items": {
            "type": "array",
            "items": {
              "type": "object",
              "additionalProperties": true
            }
          }
        },
        "required": [
          "available",
          "algorithm",
          "version",
          "items"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationFacetOption": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string"
          },
          "label": {
            "type": "string"
          },
          "runCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "latestAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "configurationFingerprint": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "id",
          "label",
          "runCount",
          "latestAt",
          "configurationFingerprint"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationFacets": {
        "type": "object",
        "properties": {
          "segments": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationFacetOption"
            }
          },
          "profiles": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationFacetOption"
            }
          },
          "sources": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationFacetOption"
            }
          },
          "runTypes": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationFacetOption"
            }
          }
        },
        "required": [
          "segments",
          "profiles",
          "sources",
          "runTypes"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationCapabilities": {
        "type": "object",
        "properties": {
          "clusters": {
            "type": "boolean"
          },
          "aggregateExport": {
            "type": "boolean"
          }
        },
        "required": [
          "clusters",
          "aggregateExport"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationsResponse": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-problem-associations-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "snapshot": {
            "$ref": "#/components/schemas/PushProblemAssociationSnapshot"
          },
          "selection": {
            "$ref": "#/components/schemas/PushProblemAssociationSelection"
          },
          "population": {
            "$ref": "#/components/schemas/PushProblemAssociationPopulation"
          },
          "comparability": {
            "$ref": "#/components/schemas/PushProblemAssociationComparability"
          },
          "problemPolicy": {
            "$ref": "#/components/schemas/PushProblemAssociationPolicy"
          },
          "scales": {
            "$ref": "#/components/schemas/PushProblemAssociationScales"
          },
          "supportRules": {
            "$ref": "#/components/schemas/PushProblemAssociationSupportRules"
          },
          "evaluators": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationEvaluator"
            }
          },
          "pairs": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationPair"
            }
          },
          "rankedPairs": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationRankedPair"
            }
          },
          "clusters": {
            "$ref": "#/components/schemas/PushProblemAssociationClusterCapability"
          },
          "facets": {
            "$ref": "#/components/schemas/PushProblemAssociationFacets"
          },
          "capabilities": {
            "$ref": "#/components/schemas/PushProblemAssociationCapabilities"
          }
        },
        "required": [
          "contractVersion",
          "projectId",
          "snapshot",
          "selection",
          "population",
          "comparability",
          "problemPolicy",
          "scales",
          "supportRules",
          "evaluators",
          "pairs",
          "rankedPairs",
          "clusters",
          "facets",
          "capabilities"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationOccurrenceResult": {
        "type": "object",
        "properties": {
          "resultPresence": {
            "type": "string",
            "enum": [
              "PRESENT",
              "ABSENT"
            ]
          },
          "status": {
            "type": "string"
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "scoreScaleVersion": {
            "type": "string",
            "enum": [
              "push-score-0-100-v1"
            ]
          },
          "problemThreshold": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100
          },
          "problemBasis": {
            "type": "array",
            "items": {
              "type": "string",
              "enum": [
                "LOW_SCORE",
                "FINDING",
                "HARD_GATE"
              ]
            }
          },
          "reason": {
            "type": "string",
            "nullable": true
          },
          "hasEvidence": {
            "type": "boolean"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          }
        },
        "required": [
          "resultPresence",
          "status",
          "score",
          "scoreScaleVersion",
          "problemThreshold",
          "problemBasis",
          "reason",
          "hasEvidence",
          "rowEvaluationId"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationRunRollup": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceFilename": {
            "type": "string"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time"
          },
          "coAffectedRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "eligibleRows": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "coProblemRate": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "runId",
          "sourceFilename",
          "completedAt",
          "coAffectedRows",
          "eligibleRows",
          "coProblemRate"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationOccurrence": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceFilename": {
            "type": "string"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time"
          },
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "contentVisibility": {
            "type": "string"
          },
          "systemVerdict": {
            "type": "string",
            "nullable": true
          },
          "effectiveVerdict": {
            "type": "string",
            "nullable": true
          },
          "leftResult": {
            "$ref": "#/components/schemas/PushProblemAssociationOccurrenceResult"
          },
          "rightResult": {
            "$ref": "#/components/schemas/PushProblemAssociationOccurrenceResult"
          }
        },
        "required": [
          "runId",
          "sourceFilename",
          "completedAt",
          "rowId",
          "rowNumber",
          "contentVisibility",
          "systemVerdict",
          "effectiveVerdict",
          "leftResult",
          "rightResult"
        ],
        "additionalProperties": false
      },
      "PushProblemAssociationOccurrencesResponse": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-evaluator-problem-associations-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "snapshotToken": {
            "type": "string"
          },
          "pair": {
            "$ref": "#/components/schemas/PushProblemAssociationPair"
          },
          "leftEvaluator": {
            "$ref": "#/components/schemas/PushProblemAssociationEvaluator"
          },
          "rightEvaluator": {
            "$ref": "#/components/schemas/PushProblemAssociationEvaluator"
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
            "maximum": 100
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
          "runs": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationRunRollup"
            }
          },
          "leftExcludedStatusCounts": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            }
          },
          "rightExcludedStatusCounts": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            }
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProblemAssociationOccurrence"
            }
          }
        },
        "required": [
          "contractVersion",
          "projectId",
          "snapshotToken",
          "pair",
          "leftEvaluator",
          "rightEvaluator",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "runs",
          "leftExcludedStatusCounts",
          "rightExcludedStatusCounts",
          "items"
        ],
        "additionalProperties": false
      },
      "PushDashboardResponse": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushTrendResponse": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushCompareResponse": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushCorrectedExportSelection": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          }
        },
        "required": [
          "rowId",
          "rowEvaluationId"
        ],
        "additionalProperties": false
      },
      "PushCorrectedExportRequest": {
        "type": "object",
        "properties": {
          "format": {
            "type": "string",
            "enum": [
              "CORRECTED_CSV"
            ]
          },
          "selections": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushCorrectedExportSelection"
            }
          }
        },
        "required": [
          "format",
          "selections"
        ],
        "additionalProperties": false
      },
      "PushCorrectedExportCreated": {
        "type": "object",
        "properties": {
          "exportId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "type": "string"
          },
          "downloadToken": {
            "type": "string"
          },
          "statusUrl": {
            "type": "string"
          },
          "downloadUrl": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "exportId",
          "status",
          "downloadToken",
          "statusUrl",
          "downloadUrl"
        ],
        "additionalProperties": false
      },
      "PushExportStatus": {
        "type": "object",
        "properties": {
          "exportId": {
            "type": "string",
            "format": "uuid"
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "exportType": {
            "type": "string"
          },
          "status": {
            "type": "string"
          },
          "selectionFingerprint": {
            "type": "string"
          },
          "reportFingerprint": {
            "type": "string",
            "nullable": true
          },
          "artifactBytes": {
            "type": "integer",
            "format": "int64"
          },
          "rowCount": {
            "type": "integer",
            "format": "int32"
          },
          "failureCode": {
            "type": "string",
            "nullable": true
          },
          "manifestMetadata": {
            "type": "object",
            "additionalProperties": true
          },
          "attemptCount": {
            "type": "integer",
            "format": "int32"
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "expiresAt": {
            "type": "string",
            "format": "date-time"
          },
          "downloadUrl": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "exportId",
          "runId",
          "exportType",
          "status",
          "selectionFingerprint",
          "reportFingerprint",
          "artifactBytes",
          "rowCount",
          "failureCode",
          "manifestMetadata",
          "attemptCount",
          "createdAt",
          "completedAt",
          "expiresAt",
          "downloadUrl"
        ],
        "additionalProperties": false
      }
    }
  },
  "audit": {
    "paths": {
      "/api/v1/push-evaluations/{runId}/export": {
        "get": {
          "operationId": "downloadPushAnnotatedExportV1",
          "tags": [
            "Push Quality Exports V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "format",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "annotated_csv",
                  "evaluator_results_csv"
                ],
                "default": "annotated_csv"
              }
            },
            {
              "name": "X-Push-Snapshot-Token",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "systemVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "effectiveVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "severity",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "ruleCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "claimType",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "clusterId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "reviewState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "language",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "duplicate",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "outlier",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "semanticState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "platform",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "provider",
              "in": "query",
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
                "text/csv": {
                  "schema": {
                    "type": "string",
                    "format": "binary"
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
      "/api/v1/push-evaluations/{runId}/export/summary": {
        "get": {
          "operationId": "downloadPushHumanSummaryV1",
          "tags": [
            "Push Quality Exports V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "X-Push-Snapshot-Token",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "systemVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "effectiveVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "severity",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "ruleCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "claimType",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "clusterId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "reviewState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "language",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "duplicate",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "outlier",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "semanticState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "platform",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "provider",
              "in": "query",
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
                "text/plain": {
                  "schema": {
                    "type": "string",
                    "format": "binary"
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
      "/api/v1/push-evaluations/{runId}/exports": {
        "post": {
          "operationId": "createPushCorrectedExportV1",
          "tags": [
            "Push Quality Exports V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 200
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PushCorrectedExportRequestV1"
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
                    "$ref": "#/components/schemas/PushCorrectedExportCreatedV1"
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
      "/api/v1/push-evaluations/{runId}/exports/{exportId}": {
        "get": {
          "operationId": "getPushExportStatusV1",
          "tags": [
            "Push Quality Exports V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "$ref": "#/components/parameters/ExportId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushExportStatusV1"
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
      "/api/v1/push-evaluations/{runId}/exports/{exportId}/download": {
        "get": {
          "operationId": "downloadPushCorrectedExportV1",
          "tags": [
            "Push Quality Exports V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "$ref": "#/components/parameters/ExportId"
            },
            {
              "name": "X-Export-Token",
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
                "text/csv": {
                  "schema": {
                    "type": "string",
                    "format": "binary"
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
      "/api/v1/push-evaluations/{runId}/dashboard": {
        "get": {
          "operationId": "getPushEvaluationDashboardV1",
          "tags": [
            "Push Quality Metrics V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "X-Push-Snapshot-Token",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "systemVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "effectiveVerdict",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "severity",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "ruleCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "claimType",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "clusterId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "reviewState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "language",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "duplicate",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "outlier",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "semanticState",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "platform",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "provider",
              "in": "query",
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
                    "$ref": "#/components/schemas/PushDashboardResponseV1"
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
      "/api/v1/projects/{projectId}/push-evaluations/trends": {
        "get": {
          "operationId": "getPushEvaluationTrendsV1",
          "tags": [
            "Push Quality Metrics V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "metricKey",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "profileId",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string"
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushTrendResponseV1"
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
      "/api/v1/projects/{projectId}/push-evaluations/compare": {
        "get": {
          "operationId": "comparePushEvaluationsV1",
          "tags": [
            "Push Quality Metrics V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "baselineRunId",
              "in": "query",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "candidateRunId",
              "in": "query",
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
                    "$ref": "#/components/schemas/PushCompareResponseV1"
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
      "PushCorrectedExportSelectionV1": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          }
        },
        "required": [
          "rowId",
          "rowEvaluationId"
        ],
        "additionalProperties": false
      },
      "PushCorrectedExportRequestV1": {
        "type": "object",
        "properties": {
          "format": {
            "type": "string",
            "enum": [
              "CORRECTED_CSV"
            ]
          },
          "selections": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushCorrectedExportSelectionV1"
            }
          }
        },
        "required": [
          "format",
          "selections"
        ],
        "additionalProperties": false
      },
      "PushCorrectedExportCreatedV1": {
        "type": "object",
        "properties": {
          "exportId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "type": "string"
          },
          "downloadToken": {
            "type": "string"
          },
          "statusUrl": {
            "type": "string"
          },
          "downloadUrl": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "exportId",
          "status",
          "downloadToken",
          "statusUrl",
          "downloadUrl"
        ],
        "additionalProperties": false
      },
      "PushExportStatusV1": {
        "type": "object",
        "properties": {
          "exportId": {
            "type": "string",
            "format": "uuid"
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "exportType": {
            "type": "string"
          },
          "status": {
            "type": "string"
          },
          "selectionFingerprint": {
            "type": "string"
          },
          "reportFingerprint": {
            "type": "string",
            "nullable": true
          },
          "artifactBytes": {
            "type": "integer",
            "format": "int64"
          },
          "rowCount": {
            "type": "integer",
            "format": "int32"
          },
          "failureCode": {
            "type": "string",
            "nullable": true
          },
          "manifestMetadata": {
            "type": "object",
            "additionalProperties": true
          },
          "attemptCount": {
            "type": "integer",
            "format": "int32"
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "expiresAt": {
            "type": "string",
            "format": "date-time"
          },
          "downloadUrl": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "exportId",
          "runId",
          "exportType",
          "status",
          "selectionFingerprint",
          "reportFingerprint",
          "artifactBytes",
          "rowCount",
          "failureCode",
          "manifestMetadata",
          "attemptCount",
          "createdAt",
          "completedAt",
          "expiresAt",
          "downloadUrl"
        ],
        "additionalProperties": false
      },
      "PushDashboardResponseV1": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushCompareResponseV1": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushTrendResponseV1": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      }
    }
  },
  "removePaths": [
    "/api/v1/projects/{projectId}/push-evaluations/calendar",
    "/api/v1/projects/{projectId}/push-evaluations/investigation",
    "/api/v1/projects/{projectId}/push-evaluations/investigation/selections/{selectionId}/rows",
    "/api/v1/projects/{projectId}/push-evaluations/problem-associations",
    "/api/v1/projects/{projectId}/push-evaluations/problem-associations/pairs/{leftEvaluatorCode}/{rightEvaluatorCode}/occurrences",
    "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports",
    "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}",
    "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}/download"
  ],
  "removeSchemas": [
    "PushProblemAssociationSnapshot",
    "PushProblemAssociationSelection",
    "PushProblemAssociationPopulation",
    "PushProblemAssociationComparability",
    "PushProblemAssociationPolicy",
    "PushProblemAssociationMetricScale",
    "PushProblemAssociationScales",
    "PushProblemAssociationSupportRange",
    "PushQualityCalendarMetricBand",
    "PushQualityCalendarMetricDefinition",
    "PushQualityCalendarMetricValue",
    "PushQualityCalendarSignal",
    "PushQualityCalendarRun",
    "PushQualityCalendarDay",
    "PushQualityCalendarWeekdaySummary",
    "PushQualityCalendarAnomaly",
    "PushQualityCalendarWindow",
    "PushQualityCalendarAppliedFilters",
    "PushQualityCalendarCounts",
    "PushQualityCalendarCapabilities",
    "PushQualityCalendarResponse",
    "PushQualityInvestigationSnapshot",
    "PushQualityInvestigationCapabilities",
    "PushQualityInvestigationSelection",
    "PushQualityInvestigationSummaryFact",
    "PushQualityInvestigationMetricValue",
    "PushQualityInvestigationCounterMetric",
    "PushQualityInvestigationRun",
    "PushQualityInvestigationSegment",
    "PushQualityInvestigationCell",
    "PushQualityInvestigationHierarchyRow",
    "PushQualityInvestigationAnomaly",
    "PushQualityInvestigationLegends",
    "PushQualityInvestigationResponse",
    "PushQualityInvestigationAffectedSelection",
    "PushQualityInvestigationAffectedResult",
    "PushQualityInvestigationAffectedRow",
    "PushQualityInvestigationAffectedRowsResponse",
    "PushProblemAssociationSupportRules",
    "PushProblemAssociationPair",
    "PushProblemAssociationRankedPair",
    "PushProblemAssociationClusterCapability",
    "PushProblemAssociationFacetOption",
    "PushProblemAssociationFacets",
    "PushProblemAssociationCapabilities",
    "PushProblemAssociationsResponse",
    "PushProblemAssociationOccurrenceResult",
    "PushProblemAssociationRunRollup",
    "PushProblemAssociationOccurrence",
    "PushProblemAssociationOccurrencesResponse",
    "PushDashboardResponse",
    "PushTrendResponse",
    "PushCompareResponse",
    "PushCorrectedExportSelection",
    "PushCorrectedExportRequest",
    "PushCorrectedExportCreated",
    "PushExportStatus"
  ]
};
