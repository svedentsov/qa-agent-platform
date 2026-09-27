export const runs_rows = {
  "base": {
    "paths": {
      "/api/v1/push-quality/projects": {
        "get": {
          "operationId": "listPushQualityProjects",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "listPushQualityProjects",
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PushProjectOption"
                    }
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
      "/api/v1/projects/{projectId}/push-evaluations": {
        "post": {
          "operationId": "uploadPushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "uploadPushEvaluation",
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
              "name": "X-Push-Filename",
              "in": "header",
              "required": true,
              "description": "UTF-8 percent-encoded original filename (encodeURIComponent), decoded exactly once. CSV or XLSX; decoded length at most 255 characters; paths and control characters are rejected.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/octet-stream": {
                "schema": {
                  "type": "string",
                  "format": "binary"
                }
              },
              "text/csv": {
                "schema": {
                  "type": "string",
                  "format": "binary"
                }
              },
              "text/plain": {
                "schema": {
                  "type": "string",
                  "format": "binary"
                }
              },
              "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": {
                "schema": {
                  "type": "string",
                  "format": "binary"
                }
              }
            }
          },
          "responses": {
            "201": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
        },
        "get": {
          "operationId": "listPushEvaluationHistory",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "listPushEvaluationHistory",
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
              "description": "Server page size. UI choices are generated from this contract.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 200,
                "default": 20
              },
              "x-ui-default": 50,
              "x-ui-page-size-options": [
                10,
                50,
                100,
                200
              ]
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationHistoryResponse"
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
      "/api/v1/push-evaluations/{runId}/start": {
        "post": {
          "operationId": "startPushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "startPushEvaluation",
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
              "name": "If-Match",
              "in": "header",
              "required": false,
              "description": "Strong resource version precondition.",
              "schema": {
                "type": "string"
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
                  "$ref": "#/components/schemas/StartPushEvaluationRequest"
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
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
      "/api/v1/push-evaluations/{runId}": {
        "get": {
          "operationId": "getPushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "getPushEvaluation",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
        },
        "delete": {
          "operationId": "deletePushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "deletePushEvaluation",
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
            }
          ],
          "responses": {
            "204": {
              "description": "Command completed without a response body."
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
      "/api/v1/push-evaluations/{runId}/preview": {
        "get": {
          "operationId": "getPushEvaluationDraftPreview",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "getPushEvaluationDraftPreview",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationDraftPreview"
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
      "/api/v1/push-evaluations/{runId}/source": {
        "get": {
          "operationId": "downloadPushEvaluationSource",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "downloadPushEvaluationSource",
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
      "/api/v1/push-evaluations/{runId}/cancel": {
        "post": {
          "operationId": "cancelPushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "cancelPushEvaluation",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
      "/api/v1/push-evaluations/{runId}/pause": {
        "post": {
          "operationId": "pausePushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "pausePushEvaluation",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
      "/api/v1/push-evaluations/{runId}/resume": {
        "post": {
          "operationId": "resumePushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "resumePushEvaluation",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
      "/api/v1/push-evaluations/{runId}/rescore": {
        "post": {
          "operationId": "rescorePushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "rescorePushEvaluation",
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
                  "$ref": "#/components/schemas/PushRescoreEvaluationRequest"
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
                    "$ref": "#/components/schemas/PushEvaluationResponse"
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
      "/api/v1/push-evaluations/{runId}/retry": {
        "post": {
          "operationId": "retryPushEvaluation",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "retryPushEvaluation",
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
          "responses": {
            "202": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRunCommandResponse"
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
      "/api/v1/push-evaluations/{runId}/score-explanation": {
        "get": {
          "operationId": "getPushScoreExplanation",
          "tags": [
            "Push Quality Score Explanation"
          ],
          "summary": "getPushScoreExplanation",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushScoreExplanation"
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
      "/api/v1/push-evaluations/{runId}/rows": {
        "get": {
          "operationId": "listPushEvaluationRows",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "listPushEvaluationRows",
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
              "description": "Snapshot row page size.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 200,
                "default": 20
              },
              "x-ui-default": 10,
              "x-ui-page-size-options": [
                10,
                20,
                50,
                100,
                200
              ]
            },
            {
              "name": "live",
              "in": "query",
              "required": false,
              "schema": {
                "type": "boolean",
                "default": false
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
              "name": "evaluatorCode",
              "in": "query",
              "required": false,
              "description": "Restrict rows to those directly blocked by this evaluator in the persisted decision policy outcome.",
              "schema": {
                "type": "string",
                "pattern": "^[A-Z][A-Z0-9_]{0,119}$",
                "maxLength": 120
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
                    "$ref": "#/components/schemas/PushEvaluationRowsResponse"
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
      "/api/v1/push-evaluations/{runId}/evaluator-results/summary": {
        "get": {
          "operationId": "getPushEvaluatorResultsSummary",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "getPushEvaluatorResultsSummary",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorResultsSummary"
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
      "/api/v1/push-evaluations/{runId}/evaluator-results/triage-matrix": {
        "get": {
          "operationId": "getPushEvaluatorTriageMatrix",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "getPushEvaluatorTriageMatrix",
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
              "name": "evaluatorCodes",
              "in": "query",
              "required": false,
              "description": "Evaluator columns to include. Repeat the query parameter for each code.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "maxLength": 120
                }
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
              "description": "Source-row page size for the bounded triage matrix.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 50,
                "default": 25
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorTriageMatrixPage"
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
      "/api/v1/push-evaluations/{runId}/evaluator-results/rows": {
        "get": {
          "operationId": "listAllPushEvaluatorResultRows",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "listAllPushEvaluatorResultRows",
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
              "name": "query",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 200
              }
            },
            {
              "name": "evaluatorCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 120
              }
            },
            {
              "name": "evaluatorCodes",
              "in": "query",
              "required": false,
              "description": "Evaluator codes to include. Repeat the query parameter for each code.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "maxLength": 120
                }
              }
            },
            {
              "name": "excludedEvaluatorCodes",
              "in": "query",
              "required": false,
              "description": "Evaluator codes to exclude. Repeat the query parameter for each code.",
              "schema": {
                "type": "array",
                "items": {
                  "type": "string",
                  "maxLength": 120
                }
              }
            },
            {
              "name": "status",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "COMPLETED",
                  "ABSTAINED",
                  "SKIPPED",
                  "UNAVAILABLE",
                  "FAILED",
                  "NOT_CALCULATED"
                ]
              }
            },
            {
              "name": "minimumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "number",
                "format": "double",
                "minimum": 0,
                "maximum": 100
              }
            },
            {
              "name": "maximumScore",
              "in": "query",
              "required": false,
              "schema": {
                "type": "number",
                "format": "double",
                "minimum": 0,
                "maximum": 100
              }
            },
            {
              "name": "sort",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "enum": [
                  "ROW_NUMBER",
                  "TITLE",
                  "DESCRIPTION",
                  "INSIGHT_TITLE",
                  "INSIGHT_DESCRIPTION",
                  "USER_ID",
                  "EVALUATOR_NAME",
                  "FAMILY_CODE",
                  "STATUS",
                  "SCORE",
                  "EVALUATOR_GROUP_SCORE",
                  "ROW_SCORE",
                  "REASON",
                  "EVALUATOR_CODE",
                  "EVALUATOR_DESCRIPTION"
                ],
                "default": "ROW_NUMBER"
              }
            },
            {
              "name": "descending",
              "in": "query",
              "required": false,
              "schema": {
                "type": "boolean",
                "default": false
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
              "description": "Snapshot row page size.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 200,
                "default": 20
              },
              "x-ui-default": 10,
              "x-ui-page-size-options": [
                10,
                20,
                50,
                100,
                200
              ]
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushAllEvaluatorRowsPage"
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
      "/api/v1/push-evaluations/{runId}/evaluator-results/{evaluatorCode}/rows": {
        "get": {
          "operationId": "listPushEvaluatorResultRows",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "listPushEvaluatorResultRows",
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
              "name": "evaluatorCode",
              "in": "path",
              "required": true,
              "description": "Exact evaluator code selected from the run profile.",
              "schema": {
                "type": "string",
                "maxLength": 120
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
              "description": "Snapshot row page size.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 200,
                "default": 20
              },
              "x-ui-default": 10,
              "x-ui-page-size-options": [
                10,
                20,
                50,
                100,
                200
              ]
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorRowsPage"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}": {
        "get": {
          "operationId": "getPushRowDetail",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "getPushRowDetail",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowDetail"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}": {
        "get": {
          "operationId": "getPushRowEvaluationDetail",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "getPushRowEvaluationDetail",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowDetail"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/corrected-runs": {
        "post": {
          "operationId": "createCorrectedPushRun",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "createCorrectedPushRun",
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
              "name": "If-Match",
              "in": "header",
              "required": false,
              "description": "Strong resource version precondition.",
              "schema": {
                "type": "string"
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
                  "$ref": "#/components/schemas/CorrectedPushRunRequest"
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
                    "$ref": "#/components/schemas/CorrectedPushRunResponse"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations": {
        "post": {
          "operationId": "createPushRowEvaluation",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "createPushRowEvaluation",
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
              "name": "If-Match",
              "in": "header",
              "required": false,
              "description": "Strong resource version precondition.",
              "schema": {
                "type": "string"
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
                  "$ref": "#/components/schemas/PushRowEvaluationRequest"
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
                    "$ref": "#/components/schemas/PushRowEvaluationCreated"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry": {
        "post": {
          "operationId": "retryPushRowEvaluation",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "retryPushRowEvaluation",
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
              "name": "Idempotency-Key",
              "in": "header",
              "required": false,
              "description": "Stable key for replaying one logical command.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "202": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowEvaluationCreated"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/cancel": {
        "post": {
          "operationId": "cancelPushRowEvaluation",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "cancelPushRowEvaluation",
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
              "name": "Idempotency-Key",
              "in": "header",
              "required": false,
              "description": "Stable key for replaying one logical command.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "202": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowEvaluationCreated"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review": {
        "post": {
          "operationId": "reviewPushRowEvaluation",
          "tags": [
            "Push Quality Rows"
          ],
          "summary": "reviewPushRowEvaluation",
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
              "name": "If-Match",
              "in": "header",
              "required": false,
              "description": "Strong resource version precondition.",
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
                  "$ref": "#/components/schemas/PushRowReviewRequest"
                }
              }
            }
          },
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowReviewResult"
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
      "/api/v1/projects/{projectId}/push-quality/dataset-capabilities": {
        "get": {
          "operationId": "getPushDatasetCapabilities",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetCapabilities",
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushDatasetCapabilities"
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
      "PushSemanticTaskType": {
        "type": "string",
        "enum": [
          "CLAIM_EXTRACT",
          "LANGUAGE_RELATION_EVALUATE",
          "TONE_SAFETY_CLASSIFY",
          "FINDING_VERIFY",
          "CONFIGURABLE_EVALUATOR_EXECUTE"
        ]
      },
      "PushScoreGroupAggregation": {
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
      "PushScoreGroup": {
        "type": "object",
        "properties": {
          "groupId": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "weight": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "maximum": 100
          },
          "order": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "maximum": 99
          },
          "aggregation": {
            "$ref": "#/components/schemas/PushScoreGroupAggregation"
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
          "groupId",
          "label",
          "weight",
          "order",
          "aggregation",
          "participatesInCalculation"
        ],
        "additionalProperties": false
      },
      "PushScoreDisplayBand": {
        "type": "object",
        "properties": {
          "bandCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "lowerInclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "upperExclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "colorToken": {
            "type": "string",
            "pattern": "^[a-z][a-z0-9-]*$",
            "maxLength": 80
          }
        },
        "required": [
          "bandCode",
          "label",
          "lowerInclusive",
          "upperExclusive",
          "colorToken"
        ],
        "additionalProperties": false
      },
      "PushScoreBandScope": {
        "type": "string",
        "enum": [
          "GROUP",
          "EVALUATOR"
        ]
      },
      "PushScoreBandOverride": {
        "type": "object",
        "properties": {
          "scope": {
            "$ref": "#/components/schemas/PushScoreBandScope"
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "redLowerInclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "yellowLowerInclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "greenLowerInclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          }
        },
        "required": [
          "scope",
          "target",
          "redLowerInclusive",
          "yellowLowerInclusive",
          "greenLowerInclusive"
        ],
        "additionalProperties": false
      },
      "PushScoreRoundingPolicy": {
        "type": "object",
        "properties": {
          "mode": {
            "type": "string",
            "enum": [
              "HALF_UP"
            ]
          },
          "displayScale": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "maximum": 3
          }
        },
        "required": [
          "mode",
          "displayScale"
        ],
        "additionalProperties": false
      },
      "PushScoreFormulaDefinition": {
        "type": "object",
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-profile-score-formula-v2",
              "push-profile-score-formula-v3"
            ]
          },
          "reducer": {
            "type": "string",
            "enum": [
              "WEIGHTED_MEAN"
            ]
          },
          "groups": {
            "type": "array",
            "minItems": 0,
            "maxItems": 20,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushScoreGroup"
            }
          },
          "evaluatorWeights": {
            "type": "array",
            "minItems": 1,
            "maxItems": 120,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushEvaluatorScoreWeight"
            }
          },
          "missingResultPolicy": {
            "type": "string",
            "enum": [
              "EXCLUDE_WITH_COVERAGE",
              "NO_SCORE_IF_INCOMPLETE"
            ]
          },
          "minimumCoverage": {
            "type": "number",
            "format": "double",
            "exclusiveMinimum": 0,
            "maximum": 1
          },
          "displayBands": {
            "type": "array",
            "minItems": 1,
            "maxItems": 10,
            "items": {
              "$ref": "#/components/schemas/PushScoreDisplayBand"
            }
          },
          "roundingPolicy": {
            "$ref": "#/components/schemas/PushScoreRoundingPolicy"
          },
          "scoreBandOverrides": {
            "type": "array",
            "minItems": 0,
            "maxItems": 140,
            "items": {
              "$ref": "#/components/schemas/PushScoreBandOverride"
            }
          }
        },
        "required": [
          "schemaVersion",
          "reducer",
          "groups",
          "evaluatorWeights",
          "missingResultPolicy",
          "minimumCoverage",
          "displayBands",
          "roundingPolicy"
        ],
        "additionalProperties": false
      },
      "PushScoreFormulaSnapshot": {
        "type": "object",
        "properties": {
          "snapshotVersion": {
            "type": "string",
            "enum": [
              "push-profile-score-formula-snapshot-v1"
            ]
          },
          "engineVersion": {
            "type": "string",
            "enum": [
              "push-weighted-group-score-v1"
            ]
          },
          "definition": {
            "$ref": "#/components/schemas/PushScoreFormulaDefinition"
          },
          "formulaDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "snapshotVersion",
          "engineVersion",
          "definition",
          "formulaDigest"
        ],
        "additionalProperties": false
      },
      "PushRowVerdictBand": {
        "type": "object",
        "properties": {
          "verdict": {
            "type": "string",
            "enum": [
              "REVIEW",
              "WARN",
              "PASS"
            ]
          },
          "minInclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "multipleOf": 0.00001,
            "description": "Policy v1 compares a HALF_UP score normalized to 5 fractional digits."
          },
          "maxExclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "multipleOf": 0.00001,
            "description": "Upper-open policy-v1 boundary; precision is at most 5 fractional digits."
          },
          "maxInclusive": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "multipleOf": 0.00001,
            "description": "Terminal inclusive policy-v1 boundary; precision is at most 5 fractional digits."
          }
        },
        "required": [
          "verdict",
          "minInclusive"
        ],
        "additionalProperties": false
      },
      "PushScoreThresholdOperator": {
        "type": "string",
        "enum": [
          "EQUAL",
          "GREATER_THAN",
          "GREATER_THAN_OR_EQUAL",
          "LESS_THAN",
          "LESS_THAN_OR_EQUAL"
        ]
      },
      "PushScoreFloorRule": {
        "type": "object",
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "EVALUATOR",
              "GROUP"
            ]
          },
          "targets": {
            "type": "array",
            "minItems": 1,
            "maxItems": 120,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
            }
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "operator": {
            "$ref": "#/components/schemas/PushScoreThresholdOperator"
          },
          "onBreach": {
            "type": "string",
            "enum": [
              "REVIEW"
            ]
          },
          "allowAdvisory": {
            "type": "boolean"
          },
          "hardGate": {
            "type": "boolean"
          }
        },
        "required": [
          "scope",
          "targets",
          "minimumScore",
          "operator",
          "onBreach",
          "allowAdvisory",
          "hardGate"
        ],
        "additionalProperties": false
      },
      "PushBatchDecisionPolicy": {
        "type": "object",
        "properties": {
          "inheritWorstRowVerdict": {
            "type": "boolean",
            "enum": [
              true
            ]
          },
          "partialFailureAction": {
            "type": "string",
            "enum": [
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "incompleteAuditAction": {
            "type": "string",
            "enum": [
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "belowMinimumAction": {
            "type": "string",
            "enum": [
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          }
        },
        "required": [
          "inheritWorstRowVerdict",
          "partialFailureAction",
          "incompleteAuditAction",
          "minimumScore",
          "belowMinimumAction"
        ],
        "additionalProperties": false
      },
      "PushScoreDecisionPolicy": {
        "type": "object",
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-v1"
            ]
          },
          "rowVerdictBands": {
            "type": "array",
            "minItems": 3,
            "maxItems": 3,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushRowVerdictBand"
            }
          },
          "floorRules": {
            "type": "array",
            "minItems": 0,
            "maxItems": 120,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushScoreFloorRule"
            }
          },
          "incompleteResultAction": {
            "type": "string",
            "enum": [
              "REVIEW"
            ]
          },
          "batchPolicy": {
            "$ref": "#/components/schemas/PushBatchDecisionPolicy"
          },
          "platformHardGatePolicyVersion": {
            "type": "string",
            "enum": [
              "push-hard-gates-v1"
            ]
          },
          "zoneRules": {
            "type": "array",
            "maxItems": 9,
            "uniqueItems": true,
            "description": "Additional actions by quality zone; unique by scope and zone. An empty list applies no additional actions.",
            "items": {
              "$ref": "#/components/schemas/PushScoreZoneRule"
            }
          }
        },
        "required": [
          "schemaVersion",
          "rowVerdictBands",
          "floorRules",
          "incompleteResultAction",
          "batchPolicy",
          "platformHardGatePolicyVersion"
        ],
        "additionalProperties": false
      },
      "PushScoreZoneScope": {
        "type": "string",
        "enum": [
          "ROW",
          "GROUP",
          "EVALUATOR"
        ]
      },
      "PushScoreQualityZone": {
        "type": "string",
        "enum": [
          "LOW",
          "MEDIUM",
          "HIGH"
        ]
      },
      "PushScoreZoneAction": {
        "type": "string",
        "enum": [
          "WARN",
          "REVIEW",
          "BLOCK"
        ]
      },
      "PushScoreZoneRule": {
        "type": "object",
        "properties": {
          "scope": {
            "$ref": "#/components/schemas/PushScoreZoneScope"
          },
          "zone": {
            "$ref": "#/components/schemas/PushScoreQualityZone"
          },
          "action": {
            "$ref": "#/components/schemas/PushScoreZoneAction"
          }
        },
        "required": [
          "scope",
          "zone",
          "action"
        ],
        "additionalProperties": false
      },
      "PushDecisionPolicyZoneEvaluation": {
        "type": "object",
        "properties": {
          "scope": {
            "$ref": "#/components/schemas/PushScoreZoneScope"
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "zone": {
            "$ref": "#/components/schemas/PushScoreQualityZone"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "action": {
            "$ref": "#/components/schemas/PushScoreZoneAction"
          }
        },
        "required": [
          "scope",
          "target",
          "zone",
          "observedScore",
          "action"
        ],
        "additionalProperties": false
      },
      "PushScoreDecisionPolicySnapshot": {
        "type": "object",
        "properties": {
          "snapshotVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-snapshot-v1"
            ]
          },
          "definition": {
            "$ref": "#/components/schemas/PushScoreDecisionPolicy"
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "snapshotVersion",
          "definition",
          "policyDigest"
        ],
        "additionalProperties": false
      },
      "PreviewPushScoreScenarioExecutionState": {
        "type": "string",
        "enum": [
          "COMPLETED",
          "NOT_APPLICABLE",
          "NOT_CALLED",
          "TIMED_OUT",
          "MODEL_ERROR",
          "INVALID_RESPONSE",
          "CANCELLED"
        ]
      },
      "PreviewPushScoreScenarioSignals": {
        "type": "object",
        "properties": {
          "semanticIncomplete": {
            "type": "boolean"
          },
          "requiresHumanReview": {
            "type": "boolean"
          },
          "maximumSeverity": {
            "type": "string",
            "enum": [
              "INFO",
              "LOW",
              "MEDIUM",
              "HIGH",
              "CRITICAL"
            ],
            "nullable": true
          },
          "deterministicCriticalHardGate": {
            "type": "boolean"
          },
          "evidencePresent": {
            "type": "boolean"
          }
        },
        "required": [
          "semanticIncomplete",
          "requiresHumanReview",
          "deterministicCriticalHardGate",
          "evidencePresent"
        ],
        "additionalProperties": false
      },
      "PreviewPushScoreScenario": {
        "type": "object",
        "properties": {
          "evaluatorResults": {
            "type": "array",
            "minItems": 1,
            "maxItems": 120,
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PreviewPushScoreScenarioEvaluatorCell"
            }
          },
          "signals": {
            "$ref": "#/components/schemas/PreviewPushScoreScenarioSignals"
          }
        },
        "required": [
          "evaluatorResults",
          "signals"
        ],
        "additionalProperties": false
      },
      "PreviewPushScoreFormulaRequest": {
        "oneOf": [
          {
            "type": "object",
            "properties": {
              "formula": {
                "$ref": "#/components/schemas/PushScoreFormulaDefinition"
              },
              "evaluatorScores": {
                "type": "object",
                "minProperties": 1,
                "maxProperties": 120,
                "additionalProperties": {
                  "type": "number",
                  "format": "double",
                  "minimum": 0,
                  "maximum": 1
                }
              }
            },
            "required": [
              "formula",
              "evaluatorScores"
            ],
            "additionalProperties": false
          },
          {
            "type": "object",
            "properties": {
              "formula": {
                "$ref": "#/components/schemas/PushScoreFormulaDefinition"
              },
              "decisionPolicy": {
                "$ref": "#/components/schemas/PushScoreDecisionPolicy"
              },
              "scenario": {
                "$ref": "#/components/schemas/PreviewPushScoreScenario"
              }
            },
            "required": [
              "formula",
              "decisionPolicy",
              "scenario"
            ],
            "additionalProperties": false
          }
        ]
      },
      "PushDecisionPolicyFloorEvaluation": {
        "type": "object",
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "EVALUATOR",
              "GROUP"
            ]
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "operator": {
            "$ref": "#/components/schemas/PushScoreThresholdOperator"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "action": {
            "type": "string",
            "enum": [
              "REVIEW"
            ]
          },
          "state": {
            "type": "string",
            "enum": [
              "SATISFIED",
              "BREACHED",
              "NOT_APPLICABLE",
              "UNAVAILABLE"
            ]
          },
          "advisory": {
            "type": "boolean"
          },
          "hardGate": {
            "type": "boolean"
          }
        },
        "required": [
          "scope",
          "target",
          "evaluatorVersionId",
          "minimumScore",
          "operator",
          "observedScore",
          "action",
          "state",
          "advisory",
          "hardGate"
        ],
        "additionalProperties": false
      },
      "PushDecisionPolicyFloorBreakdown": {
        "type": "object",
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "EVALUATOR",
              "GROUP"
            ]
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "operator": {
            "$ref": "#/components/schemas/PushScoreThresholdOperator"
          },
          "action": {
            "type": "string",
            "enum": [
              "REVIEW"
            ]
          },
          "state": {
            "type": "string",
            "enum": [
              "BREACHED",
              "UNAVAILABLE"
            ]
          },
          "advisory": {
            "type": "boolean"
          },
          "hardGate": {
            "type": "boolean"
          },
          "rowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "minimumObservedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "maximumObservedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "scope",
          "target",
          "evaluatorVersionId",
          "minimumScore",
          "operator",
          "action",
          "state",
          "advisory",
          "hardGate",
          "rowCount",
          "minimumObservedScore",
          "maximumObservedScore"
        ],
        "additionalProperties": false
      },
      "PushDecisionPolicyOutcomeSummary": {
        "type": "object",
        "properties": {
          "persistedRowOutcomeCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "firedFloorOccurrenceCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "decisionSourceCounts": {
            "type": "object",
            "additionalProperties": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            }
          },
          "firedFloors": {
            "type": "array",
            "maxItems": 240,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyFloorBreakdown"
            }
          }
        },
        "required": [
          "persistedRowOutcomeCount",
          "firedFloorOccurrenceCount",
          "decisionSourceCounts",
          "firedFloors"
        ],
        "additionalProperties": false
      },
      "PushBatchDecisionPolicyOutcome": {
        "type": "object",
        "properties": {
          "policySnapshotVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-snapshot-v1"
            ]
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "inheritedWorstRowVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "partialFailureActionApplied": {
            "type": "boolean"
          },
          "incompleteAuditActionApplied": {
            "type": "boolean"
          },
          "belowMinimumActionApplied": {
            "type": "boolean"
          },
          "policyVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "decisionSources": {
            "type": "array",
            "minItems": 1,
            "maxItems": 4,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "enum": [
                "WORST_ROW_VERDICT",
                "PARTIAL_FAILURE",
                "INCOMPLETE_AUDIT",
                "BELOW_MINIMUM_SCORE"
              ]
            }
          }
        },
        "required": [
          "policySnapshotVersion",
          "policyDigest",
          "observedScore",
          "minimumScore",
          "inheritedWorstRowVerdict",
          "partialFailureActionApplied",
          "incompleteAuditActionApplied",
          "belowMinimumActionApplied",
          "policyVerdict",
          "decisionSources"
        ],
        "additionalProperties": false
      },
      "PushRowDecisionPolicyOutcome": {
        "type": "object",
        "properties": {
          "policySnapshotVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-snapshot-v1"
            ]
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "scoreBandVerdict": {
            "type": "string",
            "enum": [
              "REVIEW",
              "WARN",
              "PASS"
            ],
            "nullable": true
          },
          "policyVerdict": {
            "type": "string",
            "enum": [
              "REVIEW",
              "WARN",
              "PASS",
              "BLOCK"
            ]
          },
          "incompleteActionApplied": {
            "type": "boolean"
          },
          "floorEvaluations": {
            "type": "array",
            "maxItems": 120,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyFloorEvaluation"
            }
          },
          "firedFloors": {
            "type": "array",
            "maxItems": 120,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyFloorEvaluation"
            }
          },
          "decisionSources": {
            "type": "array",
            "minItems": 1,
            "maxItems": 16,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "enum": [
                "SCORE_BAND",
                "INCOMPLETE_RESULT",
                "EVALUATOR_FLOOR",
                "GROUP_FLOOR",
                "FLOOR_OBSERVATION_UNAVAILABLE",
                "SEMANTIC_INCOMPLETE",
                "SEMANTIC_REVIEW_REQUIRED",
                "FINDING_REQUIRES_HUMAN_REVIEW",
                "FINDING_SEVERITY_HIGH",
                "FINDING_SEVERITY_MEDIUM",
                "FINDING_SEVERITY_LOW",
                "PROFILE_HARD_GATE",
                "DETERMINISTIC_CRITICAL_HARD_GATE",
                "SCORE_ZONE_RULE",
                "GROUP_ZONE_RULE",
                "EVALUATOR_ZONE_RULE"
              ]
            }
          },
          "zoneEvaluations": {
            "type": "array",
            "maxItems": 141,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyZoneEvaluation"
            }
          },
          "finalVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "semanticIncomplete": {
            "type": "boolean"
          },
          "semanticReviewRequired": {
            "type": "boolean"
          },
          "findingRequiresHumanReview": {
            "type": "boolean"
          },
          "maximumFindingSeverity": {
            "type": "string",
            "enum": [
              "INFO",
              "LOW",
              "MEDIUM",
              "HIGH",
              "CRITICAL"
            ],
            "nullable": true
          },
          "deterministicCriticalHardGateCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "policySnapshotVersion",
          "policyDigest",
          "observedScore",
          "scoreBandVerdict",
          "policyVerdict",
          "incompleteActionApplied",
          "floorEvaluations",
          "firedFloors",
          "decisionSources",
          "finalVerdict",
          "semanticIncomplete",
          "semanticReviewRequired",
          "findingRequiresHumanReview",
          "maximumFindingSeverity",
          "deterministicCriticalHardGateCount"
        ],
        "additionalProperties": false
      },
      "PushScoreFormulaPreviewGroup": {
        "type": "object",
        "properties": {
          "groupId": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$",
            "nullable": true
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "configuredWeight": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "maximum": 100
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "displayScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "weightedContribution": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "coverage": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "applicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "completedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "failedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "notApplicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "groupId",
          "label",
          "configuredWeight",
          "score",
          "displayScore",
          "weightedContribution"
        ],
        "additionalProperties": false
      },
      "PushScoreFormulaPreview": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-score-formula-preview-v1",
              "push-score-decision-policy-preview-v1"
            ]
          },
          "engineVersion": {
            "type": "string",
            "enum": [
              "push-weighted-group-score-v1"
            ]
          },
          "formulaDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "displayScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "bandCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$",
            "nullable": true
          },
          "localBandCodes": {
            "type": "object",
            "additionalProperties": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
            }
          },
          "groups": {
            "type": "array",
            "minItems": 0,
            "maxItems": 20,
            "items": {
              "$ref": "#/components/schemas/PushScoreFormulaPreviewGroup"
            }
          },
          "evaluators": {
            "type": "array",
            "minItems": 1,
            "maxItems": 120,
            "items": {
              "$ref": "#/components/schemas/PushScoreFormulaPreviewEvaluator"
            }
          },
          "scoreState": {
            "type": "string",
            "enum": [
              "COMPLETE",
              "INCOMPLETE",
              "UNAVAILABLE"
            ]
          },
          "coverage": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "finalVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "decisionPolicyOutcome": {
            "$ref": "#/components/schemas/PushRowDecisionPolicyOutcome"
          },
          "reasonCodes": {
            "type": "array",
            "maxItems": 240,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{0,159}$"
            }
          },
          "decisionPolicyVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-v1"
            ]
          },
          "decisionPolicyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "contractVersion",
          "engineVersion",
          "formulaDigest",
          "score",
          "displayScore",
          "bandCode",
          "groups",
          "evaluators"
        ],
        "additionalProperties": false
      },
      "PublishExactSuccessorAndMakeDefaultRequest": {
        "type": "object",
        "properties": {
          "expectedSourceProfileId": {
            "type": "string",
            "format": "uuid"
          },
          "expectedSourceVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "expectedSourceSnapshotDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "expectedSourceDefault": {
            "type": "boolean"
          },
          "expectedTargetVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "expectedActiveEvaluatorCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "expectedActiveEvaluatorCatalogDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "expectedActiveEvaluatorHeads": {
            "type": "array",
            "minItems": 1,
            "maxItems": 500,
            "items": {
              "$ref": "#/components/schemas/PushExactSuccessorEvaluatorHeadExpectation"
            }
          }
        },
        "required": [
          "expectedSourceProfileId",
          "expectedSourceVersion",
          "expectedSourceSnapshotDigest",
          "expectedSourceDefault",
          "expectedTargetVersion",
          "expectedActiveEvaluatorCount",
          "expectedActiveEvaluatorCatalogDigest",
          "expectedActiveEvaluatorHeads"
        ],
        "additionalProperties": false
      },
      "PushEvaluationHistoryItem": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceSha256": {
            "type": "string",
            "nullable": true
          },
          "sourceFilename": {
            "type": "string",
            "nullable": true
          },
          "sourceState": {
            "type": "string"
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "progress": {
            "type": "number",
            "format": "double"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32"
          },
          "processedRows": {
            "type": "integer",
            "format": "int32"
          },
          "completedChecks": {
            "type": "integer",
            "format": "int64"
          },
          "totalChecks": {
            "type": "integer",
            "format": "int64"
          },
          "inputTokens": {
            "type": "integer",
            "format": "int64"
          },
          "outputTokens": {
            "type": "integer",
            "format": "int64"
          },
          "totalTokens": {
            "type": "integer",
            "format": "int64"
          },
          "llmCallCount": {
            "type": "integer",
            "format": "int64"
          },
          "llmAverageLatencyMillis": {
            "type": "integer",
            "format": "int64"
          },
          "llmTimingCallCount": {
            "type": "integer",
            "format": "int64"
          },
          "llmAverageInputProcessingMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageOutputProcessingMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageInputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmAverageOutputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmLifecycleTimingCallCount": {
            "type": "integer",
            "format": "int64"
          },
          "llmAverageProviderTotalMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageProviderLoadMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmMaximumProviderLoadMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageEffectiveInputMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageWarmInputMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmEffectiveInputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmWarmInputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "durationMillis": {
            "type": "integer",
            "format": "int64"
          },
          "totalScore": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "verdict": {
            "type": "string",
            "nullable": true
          },
          "runType": {
            "type": "string"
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
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "statusUrl": {
            "type": "string"
          },
          "resultUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "sourceSha256",
          "sourceState",
          "status",
          "progress",
          "totalRows",
          "processedRows",
          "completedChecks",
          "totalChecks",
          "inputTokens",
          "outputTokens",
          "totalTokens",
          "llmCallCount",
          "llmAverageLatencyMillis",
          "llmTimingCallCount",
          "llmAverageInputProcessingMillis",
          "llmAverageOutputProcessingMillis",
          "llmAverageInputTokensPerSecond",
          "llmAverageOutputTokensPerSecond",
          "llmLifecycleTimingCallCount",
          "llmAverageProviderTotalMillis",
          "llmAverageProviderLoadMillis",
          "llmMaximumProviderLoadMillis",
          "llmAverageEffectiveInputMillis",
          "llmAverageWarmInputMillis",
          "llmEffectiveInputTokensPerSecond",
          "llmWarmInputTokensPerSecond",
          "durationMillis",
          "totalScore",
          "verdict",
          "runType",
          "createdAt",
          "startedAt",
          "updatedAt",
          "completedAt",
          "statusUrl",
          "resultUrl"
        ],
        "additionalProperties": false
      },
      "PushEvaluationHistoryResponse": {
        "type": "object",
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32"
          },
          "size": {
            "type": "integer",
            "format": "int32"
          },
          "totalItems": {
            "type": "integer",
            "format": "int64"
          },
          "totalPages": {
            "type": "integer",
            "format": "int64"
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluationHistoryItem"
            }
          }
        },
        "required": [
          "projectId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "items"
        ],
        "additionalProperties": false
      },
      "PushSourceRowContent": {
        "type": "object",
        "properties": {
          "title": {
            "type": "string"
          },
          "description": {
            "type": "string"
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "title",
          "description",
          "insightTitle",
          "insightDescription"
        ],
        "additionalProperties": false
      },
      "PushEvaluationRow": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "format": "int32"
          },
          "systemVerdict": {
            "type": "string",
            "nullable": true
          },
          "effectiveVerdict": {
            "type": "string",
            "nullable": true
          },
          "qualityScore": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "maxSeverity": {
            "type": "string",
            "nullable": true
          },
          "requiresHumanReview": {
            "type": "boolean"
          },
          "clusterId": {
            "type": "string",
            "nullable": true
          },
          "clusterSize": {
            "type": "integer",
            "format": "int32"
          },
          "semanticNearDuplicate": {
            "type": "boolean"
          },
          "semanticState": {
            "type": "string"
          },
          "reviewState": {
            "type": "string"
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED"
            ]
          },
          "contentVisibility": {
            "type": "string",
            "enum": [
              "FULL",
              "EXPIRED"
            ]
          },
          "id": {
            "type": "string",
            "nullable": true
          },
          "content": {
            "$ref": "#/components/schemas/PushSourceRowContent",
            "nullable": true
          },
          "rowVersion": {
            "type": "integer",
            "format": "int64"
          },
          "reviewVersion": {
            "type": "integer",
            "format": "int64"
          },
          "initialRowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "latestRowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "latestRevisionNumber": {
            "type": "integer",
            "format": "int32",
            "nullable": true
          },
          "latestRevisionStatus": {
            "type": "string",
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
          "completedChecks": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "totalChecks": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "detailUrl": {
            "type": "string"
          }
        },
        "required": [
          "rowId",
          "rowNumber",
          "systemVerdict",
          "effectiveVerdict",
          "qualityScore",
          "maxSeverity",
          "requiresHumanReview",
          "clusterId",
          "clusterSize",
          "semanticNearDuplicate",
          "semanticState",
          "reviewState",
          "sourceState",
          "contentVisibility",
          "id",
          "content",
          "rowVersion",
          "reviewVersion",
          "initialRowEvaluationId",
          "latestRowEvaluationId",
          "latestRevisionNumber",
          "latestRevisionStatus",
          "inputTokens",
          "outputTokens",
          "processingDurationMillis",
          "completedChecks",
          "totalChecks",
          "updatedAt",
          "detailUrl"
        ],
        "additionalProperties": false
      },
      "PushEvaluationRowsResponse": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32"
          },
          "size": {
            "type": "integer",
            "format": "int32"
          },
          "totalItems": {
            "type": "integer",
            "format": "int64"
          },
          "totalPages": {
            "type": "integer",
            "format": "int64"
          },
          "runDecisionVersion": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "reviewCutoff": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "dataWatermark": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "filtersFingerprint": {
            "type": "string",
            "nullable": true
          },
          "appliedFilters": {
            "type": "object",
            "additionalProperties": true
          },
          "snapshotTokenHashReference": {
            "type": "string",
            "nullable": true
          },
          "isCurrent": {
            "type": "boolean",
            "nullable": true
          },
          "effectiveVerdictCounts": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            }
          },
          "severityCounts": {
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
              "$ref": "#/components/schemas/PushEvaluationRow"
            }
          }
        },
        "required": [
          "runId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "runDecisionVersion",
          "reviewCutoff",
          "dataWatermark",
          "filtersFingerprint",
          "appliedFilters",
          "snapshotTokenHashReference",
          "isCurrent",
          "effectiveVerdictCounts",
          "severityCounts",
          "items"
        ],
        "additionalProperties": false
      },
      "PushPreflightError": {
        "type": "object",
        "properties": {
          "code": {
            "type": "string"
          },
          "field": {
            "type": "string",
            "nullable": true
          },
          "message": {
            "type": "string"
          }
        },
        "required": [
          "code",
          "field",
          "message"
        ],
        "additionalProperties": false
      },
      "PushColumnMapping": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "nullable": true
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          },
          "pushTitle": {
            "type": "string"
          },
          "pushText": {
            "type": "string"
          }
        },
        "required": [
          "pushTitle",
          "pushText"
        ],
        "additionalProperties": false
      },
      "PushColumnMappingProposal": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "nullable": true
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          },
          "pushTitle": {
            "type": "string",
            "nullable": true
          },
          "pushText": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "id",
          "insightTitle",
          "insightDescription",
          "pushTitle",
          "pushText"
        ],
        "additionalProperties": false
      },
      "PushEvaluationDraftPreview": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string"
          },
          "encoding": {
            "type": "string"
          },
          "delimiter": {
            "type": "string"
          },
          "headers": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "totalRows": {
            "type": "integer",
            "format": "int32"
          },
          "previewRowLimit": {
            "type": "integer",
            "format": "int32"
          },
          "previewRows": {
            "type": "array",
            "items": {
              "type": "object",
              "additionalProperties": {
                "type": "string"
              }
            }
          },
          "inputSchemaVersion": {
            "type": "string",
            "enum": [
              "push-candidate-row-v2"
            ]
          },
          "requiredHeaders": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "ignoredHeaders": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "proposedColumnMapping": {
            "$ref": "#/components/schemas/PushColumnMappingProposal"
          },
          "errors": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushPreflightError"
            }
          }
        },
        "required": [
          "status",
          "encoding",
          "delimiter",
          "headers",
          "totalRows",
          "previewRowLimit",
          "previewRows",
          "inputSchemaVersion",
          "requiredHeaders",
          "ignoredHeaders",
          "errors",
          "proposedColumnMapping"
        ],
        "additionalProperties": false
      },
      "StartPushEvaluationRequest": {
        "type": "object",
        "properties": {
          "columnMapping": {
            "$ref": "#/components/schemas/PushColumnMapping"
          },
          "evaluationProfileId": {
            "type": "string",
            "format": "uuid"
          },
          "campaignContext": {
            "type": "string",
            "maxLength": 2000,
            "nullable": true
          },
          "referenceSnapshotId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          }
        },
        "required": [
          "evaluationProfileId"
        ],
        "additionalProperties": false
      },
      "PushRescoreEvaluationRequest": {
        "type": "object",
        "properties": {
          "evaluationProfileId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluationProfileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          }
        },
        "required": [
          "evaluationProfileId",
          "evaluationProfileVersion"
        ],
        "additionalProperties": false
      },
      "PushEvaluationResponse": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "evaluationStarted": {
            "type": "boolean"
          },
          "sourceSha256": {
            "type": "string"
          },
          "sourceFilename": {
            "type": "string",
            "nullable": true
          },
          "sourceState": {
            "type": "string"
          },
          "progress": {
            "type": "number",
            "format": "double"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32"
          },
          "processedRows": {
            "type": "integer",
            "format": "int32"
          },
          "evaluatorPlan": {
            "$ref": "#/components/schemas/PushEvaluatorPlanLineage",
            "nullable": true
          },
          "etag": {
            "type": "string"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "projectId",
          "status",
          "evaluationStarted",
          "sourceSha256",
          "sourceState",
          "progress",
          "totalRows",
          "processedRows",
          "evaluatorPlan",
          "etag",
          "statusUrl"
        ],
        "additionalProperties": true
      },
      "PushRunCommandResponse": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "command": {
            "type": "string"
          },
          "runStatus": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "jobStatus": {
            "type": "string",
            "nullable": true
          },
          "checkpointRowNumber": {
            "type": "integer",
            "format": "int32",
            "nullable": true
          },
          "reasonCode": {
            "type": "string",
            "nullable": true
          },
          "occurredAt": {
            "type": "string",
            "format": "date-time"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "command",
          "runStatus",
          "jobStatus",
          "checkpointRowNumber",
          "reasonCode",
          "occurredAt",
          "statusUrl"
        ],
        "additionalProperties": false
      },
      "CorrectedPushRunRequest": {
        "type": "object",
        "properties": {
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "reason": {
            "type": "string"
          }
        },
        "required": [
          "rowEvaluationId",
          "reason"
        ],
        "additionalProperties": false
      },
      "CorrectedPushRunResponse": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "parentRunId": {
            "type": "string",
            "format": "uuid"
          },
          "rootRunId": {
            "type": "string",
            "format": "uuid"
          },
          "runType": {
            "type": "string"
          },
          "evaluationScope": {
            "type": "string"
          },
          "changedOriginRowId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "replayed": {
            "type": "boolean"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "parentRunId",
          "rootRunId",
          "runType",
          "evaluationScope",
          "changedOriginRowId",
          "status",
          "replayed",
          "statusUrl"
        ],
        "additionalProperties": false
      },
      "PushRowEvaluationRequest": {
        "type": "object",
        "properties": {
          "mode": {
            "type": "string",
            "enum": [
              "SAME_CONTENT",
              "EDITED_CONTENT"
            ]
          },
          "semanticCachePolicy": {
            "type": "string",
            "enum": [
              "ALLOW_REUSE",
              "BYPASS"
            ]
          },
          "title": {
            "type": "string",
            "nullable": true
          },
          "description": {
            "type": "string",
            "nullable": true
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          },
          "reason": {
            "type": "string"
          }
        },
        "required": [
          "mode",
          "semanticCachePolicy",
          "reason"
        ],
        "additionalProperties": false
      },
      "PushRowEvaluationCreated": {
        "type": "object",
        "properties": {
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceRunId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceRowId": {
            "type": "string",
            "format": "uuid"
          },
          "originRowId": {
            "type": "string",
            "format": "uuid"
          },
          "parentRowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "revisionNumber": {
            "type": "integer",
            "format": "int32"
          },
          "status": {
            "type": "string"
          },
          "contributesToBatchVerdict": {
            "type": "boolean"
          },
          "semanticCachePolicy": {
            "type": "string"
          },
          "cacheStatus": {
            "type": "string"
          },
          "statusUrl": {
            "type": "string"
          },
          "etag": {
            "type": "string"
          }
        },
        "required": [
          "rowEvaluationId",
          "sourceRunId",
          "sourceRowId",
          "originRowId",
          "parentRowEvaluationId",
          "revisionNumber",
          "status",
          "contributesToBatchVerdict",
          "semanticCachePolicy",
          "cacheStatus",
          "statusUrl",
          "etag"
        ],
        "additionalProperties": false
      },
      "PushRowReviewRequest": {
        "type": "object",
        "properties": {
          "action": {
            "type": "string",
            "enum": [
              "ACCEPT_FINDING",
              "DISMISS_FINDING",
              "APPROVE_ROW",
              "BLOCK_ROW"
            ]
          },
          "findingId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "reason": {
            "type": "string"
          },
          "manualDraftHash": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "action",
          "reason"
        ],
        "additionalProperties": false
      },
      "PushRowReviewResult": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushScoreVerdictBreakdown": {
        "type": "object",
        "properties": {
          "verdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "rowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "verdict",
          "rowCount"
        ],
        "additionalProperties": false
      },
      "PushScoreDimensionBreakdown": {
        "type": "object",
        "properties": {
          "code": {
            "type": "string"
          },
          "weightPercent": {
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
          "averageContribution": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          }
        },
        "required": [
          "code",
          "weightPercent",
          "averageScore",
          "averageContribution"
        ],
        "additionalProperties": false
      },
      "PushScoreSemanticUsage": {
        "type": "object",
        "properties": {
          "attemptCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "completedAttemptCount": {
            "type": "integer",
            "format": "int32",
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
          "latencyMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          }
        },
        "required": [
          "attemptCount",
          "completedAttemptCount",
          "inputTokens",
          "outputTokens",
          "latencyMillis"
        ],
        "additionalProperties": false
      },
      "PushNumericScoreGroupBreakdown": {
        "type": "object",
        "properties": {
          "groupId": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "configuredWeightPercent": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "maximum": 100
          },
          "effectiveWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "displayScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "weightedContribution": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "coverage": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "applicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "completedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "failedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "notApplicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "scoredRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "groupId",
          "label",
          "configuredWeightPercent",
          "effectiveWeight",
          "score",
          "displayScore",
          "weightedContribution",
          "coverage",
          "applicableWeight",
          "completedWeight",
          "failedWeight",
          "notApplicableWeight",
          "scoredRowCount"
        ],
        "additionalProperties": false
      },
      "PushNumericScoreBreakdown": {
        "type": "object",
        "properties": {
          "breakdownVersion": {
            "type": "string",
            "enum": [
              "push-numeric-score-breakdown-v1"
            ]
          },
          "formulaSchemaVersion": {
            "type": "string",
            "enum": [
              "push-profile-score-formula-v2",
              "push-profile-score-formula-v3"
            ]
          },
          "formulaSnapshotVersion": {
            "type": "string",
            "enum": [
              "push-profile-score-formula-snapshot-v1"
            ]
          },
          "engineVersion": {
            "type": "string",
            "enum": [
              "push-weighted-group-score-v1"
            ]
          },
          "formulaDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "scoreState": {
            "type": "string",
            "enum": [
              "COMPLETE",
              "INCOMPLETE",
              "UNAVAILABLE"
            ]
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "displayScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "coverage": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "expectedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "applicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "completedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "failedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "notApplicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "bandCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$",
            "nullable": true
          },
          "missingResultPolicy": {
            "type": "string",
            "enum": [
              "EXCLUDE_WITH_COVERAGE",
              "NO_SCORE_IF_INCOMPLETE"
            ]
          },
          "minimumCoverage": {
            "type": "number",
            "format": "double",
            "exclusiveMinimum": 0,
            "maximum": 1
          },
          "totalRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "scoredRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "incompleteRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "unavailableRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "groups": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushNumericScoreGroupBreakdown"
            }
          }
        },
        "required": [
          "breakdownVersion",
          "formulaSchemaVersion",
          "formulaSnapshotVersion",
          "engineVersion",
          "formulaDigest",
          "scoreState",
          "score",
          "displayScore",
          "coverage",
          "expectedWeight",
          "applicableWeight",
          "completedWeight",
          "failedWeight",
          "notApplicableWeight",
          "bandCode",
          "missingResultPolicy",
          "minimumCoverage",
          "totalRowCount",
          "scoredRowCount",
          "incompleteRowCount",
          "unavailableRowCount",
          "groups"
        ],
        "additionalProperties": false
      },
      "PushScoreExplanation": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-score-explanation-v1",
              "push-score-explanation-v2"
            ]
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "runStatus": {
            "$ref": "#/components/schemas/PushRunStatus"
          },
          "totalScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "recomputedTotalScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "totalsMatch": {
            "type": "boolean"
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
          "formulaCode": {
            "type": "string",
            "enum": [
              "AVERAGE_INCLUDED_ROW_SOFT_SCORE",
              "push-weighted-group-score-v1"
            ]
          },
          "roundingScale": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "roundingMode": {
            "type": "string",
            "enum": [
              "HALF_UP"
            ]
          },
          "scoreSum": {
            "type": "number",
            "format": "double",
            "minimum": 0
          },
          "includedRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "excludedRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "totalRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "partialFailureCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "minimumRowScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "maximumRowScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "verdicts": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushScoreVerdictBreakdown"
            }
          },
          "dimensions": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushScoreDimensionBreakdown"
            }
          },
          "scoreDefinitionVersion": {
            "type": "string"
          },
          "thresholdVersion": {
            "type": "string"
          },
          "hardGatePolicyVersion": {
            "type": "string"
          },
          "versionsConsistent": {
            "type": "boolean"
          },
          "semanticUsage": {
            "$ref": "#/components/schemas/PushScoreSemanticUsage"
          },
          "llmTraceAccess": {
            "type": "boolean"
          },
          "numericScore": {
            "$ref": "#/components/schemas/PushNumericScoreBreakdown",
            "nullable": true
          },
          "decisionPolicyVersion": {
            "type": "string"
          },
          "decisionPolicyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "decisionPolicyOutcomeSummary": {
            "$ref": "#/components/schemas/PushDecisionPolicyOutcomeSummary"
          },
          "batchDecisionPolicyOutcome": {
            "$ref": "#/components/schemas/PushBatchDecisionPolicyOutcome"
          }
        },
        "required": [
          "contractVersion",
          "runId",
          "projectId",
          "runStatus",
          "totalScore",
          "recomputedTotalScore",
          "totalsMatch",
          "verdict",
          "formulaCode",
          "roundingScale",
          "roundingMode",
          "scoreSum",
          "includedRowCount",
          "excludedRowCount",
          "totalRowCount",
          "partialFailureCount",
          "minimumRowScore",
          "maximumRowScore",
          "verdicts",
          "dimensions",
          "scoreDefinitionVersion",
          "thresholdVersion",
          "hardGatePolicyVersion",
          "versionsConsistent",
          "semanticUsage",
          "llmTraceAccess",
          "numericScore"
        ],
        "additionalProperties": false
      },
      "PushRowDetail": {
        "type": "object",
        "properties": {
          "decisionPolicyOutcome": {
            "$ref": "#/components/schemas/PushRowDecisionPolicyOutcome"
          }
        },
        "additionalProperties": true
      },
      "PushQualityProblem": {
        "type": "object",
        "properties": {
          "type": {
            "type": "string",
            "format": "uri"
          },
          "title": {
            "type": "string"
          },
          "status": {
            "type": "integer",
            "format": "int32"
          },
          "detail": {
            "type": "string"
          },
          "instance": {
            "type": "string",
            "format": "uri",
            "nullable": true
          },
          "code": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "title",
          "status",
          "detail"
        ],
        "additionalProperties": false
      }
    }
  },
  "audit": {
    "paths": {
      "/api/v1/push-quality/projects": {
        "get": {
          "operationId": "listPushQualityProjectsV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PushProjectOptionV1"
                    }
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
      "/api/v1/projects/{projectId}/push-evaluations": {
        "get": {
          "operationId": "listPushEvaluationHistoryV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "page",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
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
                "minimum": 1,
                "maximum": 200,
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
                    "$ref": "#/components/schemas/PushEvaluationHistoryResponseV1"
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
          "operationId": "uploadPushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "multipart/form-data": {
                "schema": {
                  "type": "object",
                  "additionalProperties": false,
                  "properties": {
                    "file": {
                      "type": "string",
                      "format": "binary"
                    }
                  },
                  "required": [
                    "file"
                  ]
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
      "/api/v1/push-evaluations/{runId}/start": {
        "post": {
          "operationId": "startPushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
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
                  "$ref": "#/components/schemas/StartPushEvaluationRequestV1"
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
      "/api/v1/push-evaluations/{runId}": {
        "get": {
          "operationId": "getPushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
          "operationId": "deletePushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            }
          ],
          "responses": {
            "204": {
              "description": "Successful version-isolated V1 audit response."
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
      "/api/v1/push-evaluations/{runId}/preview": {
        "get": {
          "operationId": "getPushEvaluationDraftPreviewV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushEvaluationDraftPreviewV1"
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
      "/api/v1/push-evaluations/{runId}/source": {
        "get": {
          "operationId": "downloadPushEvaluationSourceV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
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
      "/api/v1/push-evaluations/{runId}/cancel": {
        "post": {
          "operationId": "cancelPushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
      "/api/v1/push-evaluations/{runId}/rescore": {
        "post": {
          "operationId": "rescorePushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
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
                  "$ref": "#/components/schemas/PushRescoreEvaluationRequestV1"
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
      "/api/v1/push-evaluations/{runId}/retry": {
        "post": {
          "operationId": "retryPushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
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
          "responses": {
            "202": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRunCommandResponseV1"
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
      "/api/v1/push-evaluations/{runId}/rows": {
        "get": {
          "operationId": "listPushEvaluationRowsV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "page",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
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
                "minimum": 1,
                "maximum": 200,
                "default": 50
              }
            },
            {
              "name": "live",
              "in": "query",
              "required": false,
              "schema": {
                "type": "boolean",
                "default": false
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
              "name": "evaluatorCode",
              "in": "query",
              "required": false,
              "schema": {
                "type": "string",
                "pattern": "^[A-Z][A-Z0-9_]{0,119}$",
                "maxLength": 120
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
                    "$ref": "#/components/schemas/PushEvaluationRowsResponseV1"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}": {
        "get": {
          "operationId": "getPushRowDetailV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "$ref": "#/components/parameters/RowId"
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowDetailV1"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}": {
        "get": {
          "operationId": "getPushRowEvaluationDetailV1",
          "tags": [
            "Push Quality Rows V1"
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowDetailV1"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/corrected-runs": {
        "post": {
          "operationId": "createCorrectedPushRunV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "$ref": "#/components/parameters/RowId"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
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
                  "$ref": "#/components/schemas/CorrectedPushRunRequestV1"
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
                    "$ref": "#/components/schemas/CorrectedPushRunResponseV1"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations": {
        "post": {
          "operationId": "createPushRowEvaluationV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "$ref": "#/components/parameters/RowId"
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string"
              }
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
                  "$ref": "#/components/schemas/PushRowEvaluationRequestV1"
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
                    "$ref": "#/components/schemas/PushRowEvaluationCreatedV1"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry": {
        "post": {
          "operationId": "retryPushRowEvaluationV1",
          "tags": [
            "Push Quality Rows V1"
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
              "name": "Idempotency-Key",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 200
              }
            }
          ],
          "responses": {
            "202": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowEvaluationCreatedV1"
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
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review": {
        "post": {
          "operationId": "reviewPushRowEvaluationV1",
          "tags": [
            "Push Quality Rows V1"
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
              "name": "If-Match",
              "in": "header",
              "required": false,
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
                  "$ref": "#/components/schemas/PushRowReviewRequestV1"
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
                    "$ref": "#/components/schemas/PushRowReviewResultV1"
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
      "/api/v1/push-evaluations/{runId}/score-explanation": {
        "get": {
          "operationId": "getPushScoreExplanationV1",
          "tags": [
            "Push Quality Score Explanation V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushScoreExplanationV1"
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
      "/api/v1/push-evaluations/{runId}/pause": {
        "post": {
          "operationId": "pausePushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
      "/api/v1/push-evaluations/{runId}/resume": {
        "post": {
          "operationId": "resumePushEvaluationV1",
          "tags": [
            "Push Quality Runs V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushEvaluationResponseV1"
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
      "/api/v1/push-evaluations/{runId}/evaluator-results/summary": {
        "get": {
          "operationId": "getPushEvaluatorResultsSummaryV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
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
                    "$ref": "#/components/schemas/PushEvaluatorResultsSummaryV1"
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
      "/api/v1/push-evaluations/{runId}/evaluator-reruns": {
        "post": {
          "operationId": "createPushEvaluatorRerunV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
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
                  "$ref": "#/components/schemas/PushEvaluatorRerunRequestV1"
                }
              }
            }
          },
          "responses": {
            "202": {
              "description": "Evaluator-specific audit rerun accepted.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorRerunOperationV1"
                  }
                }
              }
            },
            "400": { "$ref": "#/components/responses/PushQualityError" },
            "401": { "$ref": "#/components/responses/PushQualityError" },
            "403": { "$ref": "#/components/responses/PushQualityError" },
            "404": { "$ref": "#/components/responses/PushQualityError" },
            "409": { "$ref": "#/components/responses/PushQualityError" },
            "412": { "$ref": "#/components/responses/PushQualityError" },
            "422": { "$ref": "#/components/responses/PushQualityError" },
            "428": { "$ref": "#/components/responses/PushQualityError" },
            "429": { "$ref": "#/components/responses/PushQualityError" },
            "503": { "$ref": "#/components/responses/PushQualityError" }
          }
        }
      },
      "/api/v1/push-evaluations/{runId}/evaluator-reruns/{operationId}": {
        "get": {
          "operationId": "getPushEvaluatorRerunV1",
          "tags": [
            "Push Quality Rows V1"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/RunId"
            },
            {
              "name": "operationId",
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
              "description": "Current status and target-scoped progress of the evaluator rerun.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushEvaluatorRerunOperationV1"
                  }
                }
              }
            },
            "400": { "$ref": "#/components/responses/PushQualityError" },
            "401": { "$ref": "#/components/responses/PushQualityError" },
            "403": { "$ref": "#/components/responses/PushQualityError" },
            "404": { "$ref": "#/components/responses/PushQualityError" },
            "409": { "$ref": "#/components/responses/PushQualityError" },
            "412": { "$ref": "#/components/responses/PushQualityError" },
            "422": { "$ref": "#/components/responses/PushQualityError" },
            "428": { "$ref": "#/components/responses/PushQualityError" },
            "429": { "$ref": "#/components/responses/PushQualityError" },
            "503": { "$ref": "#/components/responses/PushQualityError" }
          }
        }
      },
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/cancel": {
        "post": {
          "operationId": "cancelPushRowEvaluationV1",
          "tags": [
            "Push Quality Rows V1"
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
              "name": "Idempotency-Key",
              "in": "header",
              "required": false,
              "schema": {
                "type": "string",
                "maxLength": 200
              }
            }
          ],
          "responses": {
            "202": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushRowEvaluationCreatedV1"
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
      "/api/v1/projects/{projectId}/push-quality/semantic-budget": {
        "get": {
          "operationId": "readPushProjectSemanticBudget",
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
                    "$ref": "#/components/schemas/PushProjectSemanticBudgetV1"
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
          "description": "No-store current UTC-month project ledger projection. Requires current project access and PUSH_QUALITY_PROFILE_READ; no edit or trace permission. One MVCC snapshot contains policy, confirmed tokens, unresolved held tokens and charged tokens; reservations are not asserted to be dispatched provider calls. Monetary totals are grouped by currency and TOTAL/PRODUCTION/DATASET_TEST/DIAGNOSTIC. Each physical attempt is counted once regardless of shared member attributions. Unknown price/telemetry is unpriced and confirmedCost=null, not free. Known subtotal is not a complete total. No raw input/oracle/prompt/exchange or actor identity. Missing policy blocks new diagnostic calls, while legacy profile-only admission remains compatible; configured project limits cover all calls."
        },
        "put": {
          "operationId": "updatePushProjectSemanticBudget",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            }
          ],
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PushProjectSemanticBudgetUpdateV1"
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
                    "$ref": "#/components/schemas/PushProjectSemanticBudgetV1"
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
          "description": "No-store append-only monthly call/token policy update. Requires project access, PUSH_QUALITY_PROFILE_READ/EDIT and admin-control-plane PUSH_QUALITY_PROMPT_EDIT. expectedRevision=0 creates the first policy; stale revision returns 412. Diagnostic limits cannot exceed total limits; zero blocks new reservations. Policy changes serialize with project reservations and do not erase previous policy, usage, unresolved holds or spend. These are token/call ceilings, not a monetary price forecast or USD cap; launch body cannot override them."
        }
      }
    },
    "schemas": {
      "Problem": {
        "type": "object",
        "properties": {
          "type": {
            "type": "string",
            "format": "uri"
          },
          "title": {
            "type": "string"
          },
          "status": {
            "type": "integer",
            "format": "int32"
          },
          "detail": {
            "type": "string"
          }
        },
        "additionalProperties": true
      },
      "PushProjectOptionV1": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "format": "uuid"
          },
          "name": {
            "type": "string"
          }
        },
        "required": [
          "id",
          "name"
        ],
        "additionalProperties": false
      },
      "PushRunStatusV1": {
        "type": "string",
        "enum": [
          "UPLOADED",
          "VALIDATING",
          "EVALUATING",
          "AGGREGATING",
          "COMPLETED",
          "FAILED",
          "CANCELLED"
        ]
      },
      "PushEvaluationHistoryItemV1": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceSha256": {
            "type": "string",
            "nullable": true
          },
          "sourceFilename": {
            "type": "string",
            "nullable": true
          },
          "sourceState": {
            "type": "string"
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatusV1"
          },
          "progress": {
            "type": "number",
            "format": "double"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32"
          },
          "processedRows": {
            "type": "integer",
            "format": "int32"
          },
          "completedChecks": {
            "type": "integer",
            "format": "int64"
          },
          "totalChecks": {
            "type": "integer",
            "format": "int64"
          },
          "inputTokens": {
            "type": "integer",
            "format": "int64"
          },
          "outputTokens": {
            "type": "integer",
            "format": "int64"
          },
          "totalTokens": {
            "type": "integer",
            "format": "int64"
          },
          "llmCallCount": {
            "type": "integer",
            "format": "int64"
          },
          "llmAverageLatencyMillis": {
            "type": "integer",
            "format": "int64"
          },
          "llmTimingCallCount": {
            "type": "integer",
            "format": "int64"
          },
          "llmAverageInputProcessingMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageOutputProcessingMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageInputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmAverageOutputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmLifecycleTimingCallCount": {
            "type": "integer",
            "format": "int64"
          },
          "llmAverageProviderTotalMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageProviderLoadMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmMaximumProviderLoadMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageEffectiveInputMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmAverageWarmInputMillis": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "llmEffectiveInputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "llmWarmInputTokensPerSecond": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "durationMillis": {
            "type": "integer",
            "format": "int64"
          },
          "totalScore": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "verdict": {
            "type": "string",
            "nullable": true
          },
          "runType": {
            "type": "string"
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
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "completedAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "statusUrl": {
            "type": "string"
          },
          "resultUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "sourceSha256",
          "sourceState",
          "status",
          "progress",
          "totalRows",
          "processedRows",
          "completedChecks",
          "totalChecks",
          "inputTokens",
          "outputTokens",
          "totalTokens",
          "llmCallCount",
          "llmAverageLatencyMillis",
          "llmTimingCallCount",
          "llmAverageInputProcessingMillis",
          "llmAverageOutputProcessingMillis",
          "llmAverageInputTokensPerSecond",
          "llmAverageOutputTokensPerSecond",
          "llmLifecycleTimingCallCount",
          "llmAverageProviderTotalMillis",
          "llmAverageProviderLoadMillis",
          "llmMaximumProviderLoadMillis",
          "llmAverageEffectiveInputMillis",
          "llmAverageWarmInputMillis",
          "llmEffectiveInputTokensPerSecond",
          "llmWarmInputTokensPerSecond",
          "durationMillis",
          "totalScore",
          "verdict",
          "runType",
          "createdAt",
          "startedAt",
          "updatedAt",
          "completedAt",
          "statusUrl",
          "resultUrl"
        ],
        "additionalProperties": false
      },
      "PushEvaluationHistoryResponseV1": {
        "type": "object",
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32"
          },
          "size": {
            "type": "integer",
            "format": "int32"
          },
          "totalItems": {
            "type": "integer",
            "format": "int64"
          },
          "totalPages": {
            "type": "integer",
            "format": "int64"
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushEvaluationHistoryItemV1"
            }
          }
        },
        "required": [
          "projectId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "items"
        ],
        "additionalProperties": false
      },
      "PushPreflightErrorV1": {
        "type": "object",
        "properties": {
          "code": {
            "type": "string"
          },
          "field": {
            "type": "string",
            "nullable": true
          },
          "message": {
            "type": "string"
          }
        },
        "required": [
          "code",
          "field",
          "message"
        ],
        "additionalProperties": false
      },
      "PushEvaluationDraftPreviewV1": {
        "type": "object",
        "properties": {
          "status": {
            "type": "string"
          },
          "encoding": {
            "type": "string"
          },
          "delimiter": {
            "type": "string"
          },
          "headers": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "totalRows": {
            "type": "integer",
            "format": "int32"
          },
          "previewRowLimit": {
            "type": "integer",
            "format": "int32"
          },
          "previewRows": {
            "type": "array",
            "items": {
              "type": "object",
              "additionalProperties": {
                "type": "string"
              }
            }
          },
          "inputSchemaVersion": {
            "type": "string",
            "enum": [
              "push-candidate-row-v2"
            ]
          },
          "requiredHeaders": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "ignoredHeaders": {
            "type": "array",
            "items": {
              "type": "string"
            }
          },
          "proposedColumnMapping": {
            "$ref": "#/components/schemas/PushColumnMappingProposalV1"
          },
          "errors": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushPreflightErrorV1"
            }
          }
        },
        "required": [
          "status",
          "encoding",
          "delimiter",
          "headers",
          "totalRows",
          "previewRowLimit",
          "previewRows",
          "inputSchemaVersion",
          "requiredHeaders",
          "ignoredHeaders",
          "errors",
          "proposedColumnMapping"
        ],
        "additionalProperties": false
      },
      "StartPushEvaluationRequestV1": {
        "type": "object",
        "properties": {
          "columnMapping": {
            "$ref": "#/components/schemas/PushColumnMappingV1"
          },
          "evaluationProfileId": {
            "type": "string",
            "format": "uuid"
          },
          "campaignContext": {
            "type": "string",
            "maxLength": 2000,
            "nullable": true
          },
          "referenceSnapshotId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          }
        },
        "required": [
          "evaluationProfileId"
        ],
        "additionalProperties": false
      },
      "PushEvaluationResponseV1": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatusV1"
          },
          "evaluationStarted": {
            "type": "boolean"
          },
          "sourceSha256": {
            "type": "string"
          },
          "sourceFilename": {
            "type": "string",
            "nullable": true
          },
          "sourceState": {
            "type": "string"
          },
          "progress": {
            "type": "number",
            "format": "double"
          },
          "totalRows": {
            "type": "integer",
            "format": "int32"
          },
          "processedRows": {
            "type": "integer",
            "format": "int32"
          },
          "evaluatorPlan": {
            "$ref": "#/components/schemas/PushEvaluatorPlanLineageV1",
            "nullable": true
          },
          "etag": {
            "type": "string"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "projectId",
          "status",
          "evaluationStarted",
          "sourceSha256",
          "sourceState",
          "progress",
          "totalRows",
          "processedRows",
          "evaluatorPlan",
          "etag",
          "statusUrl"
        ],
        "additionalProperties": true
      },
      "PushSourceRowContentV1": {
        "type": "object",
        "properties": {
          "title": {
            "type": "string"
          },
          "description": {
            "type": "string"
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "title",
          "description",
          "insightTitle",
          "insightDescription"
        ],
        "additionalProperties": false
      },
      "PushEvaluationRowV1": {
        "type": "object",
        "properties": {
          "rowId": {
            "type": "string",
            "format": "uuid"
          },
          "rowNumber": {
            "type": "integer",
            "format": "int32"
          },
          "systemVerdict": {
            "type": "string",
            "nullable": true
          },
          "effectiveVerdict": {
            "type": "string",
            "nullable": true
          },
          "qualityScore": {
            "type": "number",
            "format": "double",
            "nullable": true
          },
          "maxSeverity": {
            "type": "string",
            "nullable": true
          },
          "requiresHumanReview": {
            "type": "boolean"
          },
          "clusterId": {
            "type": "string",
            "nullable": true
          },
          "clusterSize": {
            "type": "integer",
            "format": "int32"
          },
          "semanticNearDuplicate": {
            "type": "boolean"
          },
          "semanticState": {
            "type": "string"
          },
          "reviewState": {
            "type": "string"
          },
          "sourceState": {
            "type": "string",
            "enum": [
              "AVAILABLE",
              "EXPIRED"
            ]
          },
          "contentVisibility": {
            "type": "string",
            "enum": [
              "FULL",
              "EXPIRED"
            ]
          },
          "id": {
            "type": "string",
            "nullable": true
          },
          "content": {
            "$ref": "#/components/schemas/PushSourceRowContentV1",
            "nullable": true
          },
          "rowVersion": {
            "type": "integer",
            "format": "int64"
          },
          "reviewVersion": {
            "type": "integer",
            "format": "int64"
          },
          "initialRowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "latestRowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "latestRevisionNumber": {
            "type": "integer",
            "format": "int32",
            "nullable": true
          },
          "latestRevisionStatus": {
            "type": "string",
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
          "completedChecks": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "totalChecks": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "detailUrl": {
            "type": "string"
          }
        },
        "required": [
          "rowId",
          "rowNumber",
          "systemVerdict",
          "effectiveVerdict",
          "qualityScore",
          "maxSeverity",
          "requiresHumanReview",
          "clusterId",
          "clusterSize",
          "semanticNearDuplicate",
          "semanticState",
          "reviewState",
          "sourceState",
          "contentVisibility",
          "id",
          "content",
          "rowVersion",
          "reviewVersion",
          "initialRowEvaluationId",
          "latestRowEvaluationId",
          "latestRevisionNumber",
          "latestRevisionStatus",
          "inputTokens",
          "outputTokens",
          "processingDurationMillis",
          "completedChecks",
          "totalChecks",
          "updatedAt",
          "detailUrl"
        ],
        "additionalProperties": false
      },
      "PushEvaluationRowsResponseV1": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "page": {
            "type": "integer",
            "format": "int32"
          },
          "size": {
            "type": "integer",
            "format": "int32"
          },
          "totalItems": {
            "type": "integer",
            "format": "int64"
          },
          "totalPages": {
            "type": "integer",
            "format": "int64"
          },
          "runDecisionVersion": {
            "type": "integer",
            "format": "int64",
            "nullable": true
          },
          "reviewCutoff": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "dataWatermark": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "filtersFingerprint": {
            "type": "string",
            "nullable": true
          },
          "appliedFilters": {
            "type": "object",
            "additionalProperties": true
          },
          "snapshotTokenHashReference": {
            "type": "string",
            "nullable": true
          },
          "isCurrent": {
            "type": "boolean",
            "nullable": true
          },
          "effectiveVerdictCounts": {
            "type": "object",
            "properties": {},
            "additionalProperties": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            }
          },
          "severityCounts": {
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
              "$ref": "#/components/schemas/PushEvaluationRowV1"
            }
          }
        },
        "required": [
          "runId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "runDecisionVersion",
          "reviewCutoff",
          "dataWatermark",
          "filtersFingerprint",
          "appliedFilters",
          "snapshotTokenHashReference",
          "isCurrent",
          "effectiveVerdictCounts",
          "severityCounts",
          "items"
        ],
        "additionalProperties": false
      },
      "PushRowDetailV1": {
        "type": "object",
        "properties": {
          "decisionPolicyOutcome": {
            "$ref": "#/components/schemas/PushRowDecisionPolicyOutcomeV1"
          }
        },
        "additionalProperties": true
      },
      "PushScoreVerdictBreakdownV1": {
        "type": "object",
        "properties": {
          "verdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "rowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "verdict",
          "rowCount"
        ],
        "additionalProperties": false
      },
      "PushScoreDimensionBreakdownV1": {
        "type": "object",
        "properties": {
          "code": {
            "type": "string"
          },
          "weightPercent": {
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
          "averageContribution": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          }
        },
        "required": [
          "code",
          "weightPercent",
          "averageScore",
          "averageContribution"
        ],
        "additionalProperties": false
      },
      "PushScoreSemanticUsageV1": {
        "type": "object",
        "properties": {
          "attemptCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "completedAttemptCount": {
            "type": "integer",
            "format": "int32",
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
          "latencyMillis": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          }
        },
        "required": [
          "attemptCount",
          "completedAttemptCount",
          "inputTokens",
          "outputTokens",
          "latencyMillis"
        ],
        "additionalProperties": false
      },
      "PushScoreExplanationV1": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-score-explanation-v1",
              "push-score-explanation-v2"
            ]
          },
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "runStatus": {
            "$ref": "#/components/schemas/PushRunStatusV1"
          },
          "totalScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "recomputedTotalScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "totalsMatch": {
            "type": "boolean"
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
          "formulaCode": {
            "type": "string",
            "enum": [
              "AVERAGE_INCLUDED_ROW_SOFT_SCORE",
              "push-weighted-group-score-v1"
            ]
          },
          "roundingScale": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "roundingMode": {
            "type": "string",
            "enum": [
              "HALF_UP"
            ]
          },
          "scoreSum": {
            "type": "number",
            "format": "double",
            "minimum": 0
          },
          "includedRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "excludedRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "totalRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "partialFailureCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "minimumRowScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "maximumRowScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "verdicts": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushScoreVerdictBreakdownV1"
            }
          },
          "dimensions": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushScoreDimensionBreakdownV1"
            }
          },
          "scoreDefinitionVersion": {
            "type": "string"
          },
          "thresholdVersion": {
            "type": "string"
          },
          "hardGatePolicyVersion": {
            "type": "string"
          },
          "versionsConsistent": {
            "type": "boolean"
          },
          "semanticUsage": {
            "$ref": "#/components/schemas/PushScoreSemanticUsageV1"
          },
          "llmTraceAccess": {
            "type": "boolean"
          },
          "numericScore": {
            "$ref": "#/components/schemas/PushNumericScoreBreakdownV1",
            "nullable": true
          },
          "decisionPolicyVersion": {
            "type": "string"
          },
          "decisionPolicyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "decisionPolicyOutcomeSummary": {
            "$ref": "#/components/schemas/PushDecisionPolicyOutcomeSummaryV1"
          },
          "batchDecisionPolicyOutcome": {
            "$ref": "#/components/schemas/PushBatchDecisionPolicyOutcomeV1"
          }
        },
        "required": [
          "contractVersion",
          "runId",
          "projectId",
          "runStatus",
          "totalScore",
          "recomputedTotalScore",
          "totalsMatch",
          "verdict",
          "formulaCode",
          "roundingScale",
          "roundingMode",
          "scoreSum",
          "includedRowCount",
          "excludedRowCount",
          "totalRowCount",
          "partialFailureCount",
          "minimumRowScore",
          "maximumRowScore",
          "verdicts",
          "dimensions",
          "scoreDefinitionVersion",
          "thresholdVersion",
          "hardGatePolicyVersion",
          "versionsConsistent",
          "semanticUsage",
          "llmTraceAccess",
          "numericScore"
        ],
        "additionalProperties": false
      },
      "PushSemanticTaskTypeV1": {
        "type": "string",
        "enum": [
          "CLAIM_EXTRACT",
          "LANGUAGE_RELATION_EVALUATE",
          "TONE_SAFETY_CLASSIFY",
          "CONFIGURABLE_EVALUATOR_EXECUTE",
          "FINDING_VERIFY"
        ]
      },
      "PushRunCommandResponseV1": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "command": {
            "type": "string"
          },
          "runStatus": {
            "$ref": "#/components/schemas/PushRunStatusV1"
          },
          "jobStatus": {
            "type": "string",
            "nullable": true
          },
          "checkpointRowNumber": {
            "type": "integer",
            "format": "int32",
            "nullable": true
          },
          "reasonCode": {
            "type": "string",
            "nullable": true
          },
          "occurredAt": {
            "type": "string",
            "format": "date-time"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "command",
          "runStatus",
          "jobStatus",
          "checkpointRowNumber",
          "reasonCode",
          "occurredAt",
          "statusUrl"
        ],
        "additionalProperties": false
      },
      "CorrectedPushRunRequestV1": {
        "type": "object",
        "properties": {
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "reason": {
            "type": "string"
          }
        },
        "required": [
          "rowEvaluationId",
          "reason"
        ],
        "additionalProperties": false
      },
      "CorrectedPushRunResponseV1": {
        "type": "object",
        "properties": {
          "runId": {
            "type": "string",
            "format": "uuid"
          },
          "parentRunId": {
            "type": "string",
            "format": "uuid"
          },
          "rootRunId": {
            "type": "string",
            "format": "uuid"
          },
          "runType": {
            "type": "string"
          },
          "evaluationScope": {
            "type": "string"
          },
          "changedOriginRowId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushRunStatusV1"
          },
          "replayed": {
            "type": "boolean"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "runId",
          "parentRunId",
          "rootRunId",
          "runType",
          "evaluationScope",
          "changedOriginRowId",
          "status",
          "replayed",
          "statusUrl"
        ],
        "additionalProperties": false
      },
      "PushRowEvaluationRequestV1": {
        "type": "object",
        "properties": {
          "mode": {
            "type": "string",
            "enum": [
              "SAME_CONTENT",
              "EDITED_CONTENT"
            ]
          },
          "semanticCachePolicy": {
            "type": "string",
            "enum": [
              "ALLOW_REUSE",
              "BYPASS"
            ]
          },
          "title": {
            "type": "string",
            "nullable": true
          },
          "description": {
            "type": "string",
            "nullable": true
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          },
          "reason": {
            "type": "string"
          }
        },
        "required": [
          "mode",
          "semanticCachePolicy",
          "reason"
        ],
        "additionalProperties": false
      },
      "PushRowEvaluationCreatedV1": {
        "type": "object",
        "properties": {
          "rowEvaluationId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceRunId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceRowId": {
            "type": "string",
            "format": "uuid"
          },
          "originRowId": {
            "type": "string",
            "format": "uuid"
          },
          "parentRowEvaluationId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "revisionNumber": {
            "type": "integer",
            "format": "int32"
          },
          "status": {
            "type": "string"
          },
          "contributesToBatchVerdict": {
            "type": "boolean"
          },
          "semanticCachePolicy": {
            "type": "string"
          },
          "cacheStatus": {
            "type": "string"
          },
          "statusUrl": {
            "type": "string"
          },
          "etag": {
            "type": "string"
          }
        },
        "required": [
          "rowEvaluationId",
          "sourceRunId",
          "sourceRowId",
          "originRowId",
          "parentRowEvaluationId",
          "revisionNumber",
          "status",
          "contributesToBatchVerdict",
          "semanticCachePolicy",
          "cacheStatus",
          "statusUrl",
          "etag"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRerunAuditTargetV1": {
        "type": "object",
        "properties": {
          "kind": {
            "type": "string",
            "enum": [
              "AUDIT"
            ]
          }
        },
        "required": [
          "kind"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRerunRequestV1": {
        "type": "object",
        "properties": {
          "evaluatorCode": {
            "type": "string",
            "minLength": 1,
            "maxLength": 120
          },
          "target": {
            "$ref": "#/components/schemas/PushEvaluatorRerunAuditTargetV1"
          }
        },
        "required": [
          "evaluatorCode",
          "target"
        ],
        "additionalProperties": false
      },
      "PushEvaluatorRerunOperationV1": {
        "type": "object",
        "properties": {
          "operationId": {
            "type": "string",
            "format": "uuid"
          },
          "sourceRunId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluatorCode": {
            "type": "string",
            "maxLength": 120
          },
          "target": {
            "$ref": "#/components/schemas/PushEvaluatorRerunAuditTargetV1"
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
          "pinnedEvaluatorVersionId": {
            "type": "string",
            "format": "uuid"
          },
          "statusUrl": {
            "type": "string"
          }
        },
        "required": [
          "operationId",
          "sourceRunId",
          "evaluatorCode",
          "target",
          "status",
          "targetCount",
          "completedCount",
          "failedCount",
          "completedAt",
          "pinnedEvaluatorVersionId",
          "statusUrl"
        ],
        "additionalProperties": false
      },
      "PushRowReviewRequestV1": {
        "type": "object",
        "properties": {
          "action": {
            "type": "string",
            "enum": [
              "ACCEPT_FINDING",
              "DISMISS_FINDING",
              "APPROVE_ROW",
              "BLOCK_ROW"
            ]
          },
          "findingId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "reason": {
            "type": "string"
          },
          "manualDraftHash": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "action",
          "reason"
        ],
        "additionalProperties": false
      },
      "PushRowReviewResultV1": {
        "type": "object",
        "properties": {},
        "additionalProperties": true
      },
      "PushNumericScoreGroupBreakdownV1": {
        "type": "object",
        "properties": {
          "groupId": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$"
          },
          "label": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "configuredWeightPercent": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "maximum": 100
          },
          "effectiveWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "displayScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "weightedContribution": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "coverage": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "applicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "completedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "failedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "notApplicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "scoredRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "groupId",
          "label",
          "configuredWeightPercent",
          "effectiveWeight",
          "score",
          "displayScore",
          "weightedContribution",
          "coverage",
          "applicableWeight",
          "completedWeight",
          "failedWeight",
          "notApplicableWeight",
          "scoredRowCount"
        ],
        "additionalProperties": false
      },
      "PushNumericScoreBreakdownV1": {
        "type": "object",
        "properties": {
          "breakdownVersion": {
            "type": "string",
            "enum": [
              "push-numeric-score-breakdown-v1"
            ]
          },
          "formulaSchemaVersion": {
            "type": "string",
            "enum": [
              "push-profile-score-formula-v2",
              "push-profile-score-formula-v3"
            ]
          },
          "formulaSnapshotVersion": {
            "type": "string",
            "enum": [
              "push-profile-score-formula-snapshot-v1"
            ]
          },
          "engineVersion": {
            "type": "string",
            "enum": [
              "push-weighted-group-score-v1"
            ]
          },
          "formulaDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "scoreState": {
            "type": "string",
            "enum": [
              "COMPLETE",
              "INCOMPLETE",
              "UNAVAILABLE"
            ]
          },
          "score": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "displayScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 100,
            "nullable": true
          },
          "coverage": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "expectedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "applicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "completedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "failedWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "notApplicableWeight": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "bandCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,79}$",
            "nullable": true
          },
          "missingResultPolicy": {
            "type": "string",
            "enum": [
              "EXCLUDE_WITH_COVERAGE",
              "NO_SCORE_IF_INCOMPLETE"
            ]
          },
          "minimumCoverage": {
            "type": "number",
            "format": "double",
            "exclusiveMinimum": 0,
            "maximum": 1
          },
          "totalRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "scoredRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "incompleteRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "unavailableRowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "groups": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushNumericScoreGroupBreakdownV1"
            }
          }
        },
        "required": [
          "breakdownVersion",
          "formulaSchemaVersion",
          "formulaSnapshotVersion",
          "engineVersion",
          "formulaDigest",
          "scoreState",
          "score",
          "displayScore",
          "coverage",
          "expectedWeight",
          "applicableWeight",
          "completedWeight",
          "failedWeight",
          "notApplicableWeight",
          "bandCode",
          "missingResultPolicy",
          "minimumCoverage",
          "totalRowCount",
          "scoredRowCount",
          "incompleteRowCount",
          "unavailableRowCount",
          "groups"
        ],
        "additionalProperties": false
      },
      "PushColumnMappingProposalV1": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "nullable": true
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          },
          "pushTitle": {
            "type": "string",
            "nullable": true
          },
          "pushText": {
            "type": "string",
            "nullable": true
          }
        },
        "required": [
          "id",
          "insightTitle",
          "insightDescription",
          "pushTitle",
          "pushText"
        ],
        "additionalProperties": false
      },
      "PushColumnMappingV1": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "nullable": true
          },
          "insightTitle": {
            "type": "string",
            "nullable": true
          },
          "insightDescription": {
            "type": "string",
            "nullable": true
          },
          "pushTitle": {
            "type": "string"
          },
          "pushText": {
            "type": "string"
          }
        },
        "required": [
          "pushTitle",
          "pushText"
        ],
        "additionalProperties": false
      },
      "PushDecisionPolicyFloorEvaluationV1": {
        "type": "object",
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "EVALUATOR",
              "GROUP"
            ]
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "operator": {
            "$ref": "#/components/schemas/PushScoreThresholdOperatorV1"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "action": {
            "type": "string",
            "enum": [
              "REVIEW"
            ]
          },
          "state": {
            "type": "string",
            "enum": [
              "SATISFIED",
              "BREACHED",
              "NOT_APPLICABLE",
              "UNAVAILABLE"
            ]
          },
          "advisory": {
            "type": "boolean"
          },
          "hardGate": {
            "type": "boolean"
          }
        },
        "required": [
          "scope",
          "target",
          "evaluatorVersionId",
          "minimumScore",
          "operator",
          "observedScore",
          "action",
          "state",
          "advisory",
          "hardGate"
        ],
        "additionalProperties": false
      },
      "PushRowDecisionPolicyOutcomeV1": {
        "type": "object",
        "properties": {
          "policySnapshotVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-snapshot-v1"
            ]
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "scoreBandVerdict": {
            "type": "string",
            "enum": [
              "REVIEW",
              "WARN",
              "PASS"
            ],
            "nullable": true
          },
          "policyVerdict": {
            "type": "string",
            "enum": [
              "REVIEW",
              "WARN",
              "PASS",
              "BLOCK"
            ]
          },
          "incompleteActionApplied": {
            "type": "boolean"
          },
          "floorEvaluations": {
            "type": "array",
            "maxItems": 120,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyFloorEvaluationV1"
            }
          },
          "firedFloors": {
            "type": "array",
            "maxItems": 120,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyFloorEvaluationV1"
            }
          },
          "decisionSources": {
            "type": "array",
            "minItems": 1,
            "maxItems": 16,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "enum": [
                "SCORE_BAND",
                "INCOMPLETE_RESULT",
                "EVALUATOR_FLOOR",
                "GROUP_FLOOR",
                "FLOOR_OBSERVATION_UNAVAILABLE",
                "SEMANTIC_INCOMPLETE",
                "SEMANTIC_REVIEW_REQUIRED",
                "FINDING_REQUIRES_HUMAN_REVIEW",
                "FINDING_SEVERITY_HIGH",
                "FINDING_SEVERITY_MEDIUM",
                "FINDING_SEVERITY_LOW",
                "PROFILE_HARD_GATE",
                "DETERMINISTIC_CRITICAL_HARD_GATE",
                "SCORE_ZONE_RULE",
                "GROUP_ZONE_RULE",
                "EVALUATOR_ZONE_RULE"
              ]
            }
          },
          "zoneEvaluations": {
            "type": "array",
            "maxItems": 141,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyZoneEvaluationV1"
            }
          },
          "finalVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "semanticIncomplete": {
            "type": "boolean"
          },
          "semanticReviewRequired": {
            "type": "boolean"
          },
          "findingRequiresHumanReview": {
            "type": "boolean"
          },
          "maximumFindingSeverity": {
            "type": "string",
            "enum": [
              "INFO",
              "LOW",
              "MEDIUM",
              "HIGH",
              "CRITICAL"
            ],
            "nullable": true
          },
          "deterministicCriticalHardGateCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          }
        },
        "required": [
          "policySnapshotVersion",
          "policyDigest",
          "observedScore",
          "scoreBandVerdict",
          "policyVerdict",
          "incompleteActionApplied",
          "floorEvaluations",
          "firedFloors",
          "decisionSources",
          "finalVerdict",
          "semanticIncomplete",
          "semanticReviewRequired",
          "findingRequiresHumanReview",
          "maximumFindingSeverity",
          "deterministicCriticalHardGateCount"
        ],
        "additionalProperties": false
      },
      "PushDecisionPolicyFloorBreakdownV1": {
        "type": "object",
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "EVALUATOR",
              "GROUP"
            ]
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "evaluatorVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "exclusiveMaximum": 1
          },
          "operator": {
            "$ref": "#/components/schemas/PushScoreThresholdOperatorV1"
          },
          "action": {
            "type": "string",
            "enum": [
              "REVIEW"
            ]
          },
          "state": {
            "type": "string",
            "enum": [
              "BREACHED",
              "UNAVAILABLE"
            ]
          },
          "advisory": {
            "type": "boolean"
          },
          "hardGate": {
            "type": "boolean"
          },
          "rowCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "minimumObservedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "maximumObservedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          }
        },
        "required": [
          "scope",
          "target",
          "evaluatorVersionId",
          "minimumScore",
          "operator",
          "action",
          "state",
          "advisory",
          "hardGate",
          "rowCount",
          "minimumObservedScore",
          "maximumObservedScore"
        ],
        "additionalProperties": false
      },
      "PushDecisionPolicyOutcomeSummaryV1": {
        "type": "object",
        "properties": {
          "persistedRowOutcomeCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "firedFloorOccurrenceCount": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "decisionSourceCounts": {
            "type": "object",
            "additionalProperties": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            }
          },
          "firedFloors": {
            "type": "array",
            "maxItems": 240,
            "items": {
              "$ref": "#/components/schemas/PushDecisionPolicyFloorBreakdownV1"
            }
          }
        },
        "required": [
          "persistedRowOutcomeCount",
          "firedFloorOccurrenceCount",
          "decisionSourceCounts",
          "firedFloors"
        ],
        "additionalProperties": false
      },
      "PushBatchDecisionPolicyOutcomeV1": {
        "type": "object",
        "properties": {
          "policySnapshotVersion": {
            "type": "string",
            "enum": [
              "push-score-decision-policy-snapshot-v1"
            ]
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1,
            "nullable": true
          },
          "minimumScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "inheritedWorstRowVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "partialFailureActionApplied": {
            "type": "boolean"
          },
          "incompleteAuditActionApplied": {
            "type": "boolean"
          },
          "belowMinimumActionApplied": {
            "type": "boolean"
          },
          "policyVerdict": {
            "type": "string",
            "enum": [
              "PASS",
              "WARN",
              "REVIEW",
              "BLOCK"
            ]
          },
          "decisionSources": {
            "type": "array",
            "minItems": 1,
            "maxItems": 4,
            "uniqueItems": true,
            "items": {
              "type": "string",
              "enum": [
                "WORST_ROW_VERDICT",
                "PARTIAL_FAILURE",
                "INCOMPLETE_AUDIT",
                "BELOW_MINIMUM_SCORE"
              ]
            }
          }
        },
        "required": [
          "policySnapshotVersion",
          "policyDigest",
          "observedScore",
          "minimumScore",
          "inheritedWorstRowVerdict",
          "partialFailureActionApplied",
          "incompleteAuditActionApplied",
          "belowMinimumActionApplied",
          "policyVerdict",
          "decisionSources"
        ],
        "additionalProperties": false
      },
      "PushProjectSemanticBudgetLimitsV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "monthlyCallLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "monthlyTokenLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "diagnosticCallLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "diagnosticTokenLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          }
        },
        "required": [
          "monthlyCallLimit",
          "monthlyTokenLimit",
          "diagnosticCallLimit",
          "diagnosticTokenLimit"
        ]
      },
      "PushProjectSemanticBudgetUpdateV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "expectedRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "monthlyCallLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "monthlyTokenLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "diagnosticCallLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "diagnosticTokenLimit": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          }
        },
        "required": [
          "expectedRevision",
          "monthlyCallLimit",
          "monthlyTokenLimit",
          "diagnosticCallLimit",
          "diagnosticTokenLimit"
        ]
      },
      "PushProjectSemanticBudgetPolicyV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "revision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "limits": {
            "$ref": "#/components/schemas/PushProjectSemanticBudgetLimitsV1"
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "revision",
          "limits",
          "createdAt"
        ]
      },
      "PushProjectSemanticBudgetCountersV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "reservedCalls": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "pendingTelemetryCalls": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "actualInputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "actualOutputTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "heldTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "chargedTokens": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          }
        },
        "required": [
          "reservedCalls",
          "pendingTelemetryCalls",
          "actualInputTokens",
          "actualOutputTokens",
          "heldTokens",
          "chargedTokens"
        ]
      },
      "PushProjectSemanticSpendV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "scope": {
            "type": "string",
            "enum": [
              "TOTAL",
              "PRODUCTION",
              "DATASET_TEST",
              "DIAGNOSTIC"
            ]
          },
          "currency": {
            "type": "string",
            "nullable": true,
            "pattern": "^[A-Z]{3}$"
          },
          "physicalAttempts": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "unpricedAttempts": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "knownCostSubtotal": {
            "type": "number",
            "minimum": 0
          },
          "confirmedCost": {
            "type": "number",
            "minimum": 0,
            "nullable": true
          }
        },
        "required": [
          "scope",
          "currency",
          "physicalAttempts",
          "unpricedAttempts",
          "knownCostSubtotal",
          "confirmedCost"
        ]
      },
      "PushProjectSemanticBudgetV1": {
        "type": "object",
        "additionalProperties": false,
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-project-semantic-budget-v1"
            ]
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "periodStart": {
            "type": "string",
            "format": "date-time"
          },
          "periodEnd": {
            "type": "string",
            "format": "date-time"
          },
          "observedAt": {
            "type": "string",
            "format": "date-time"
          },
          "policy": {
            "$ref": "#/components/schemas/PushProjectSemanticBudgetPolicyV1",
            "nullable": true
          },
          "total": {
            "$ref": "#/components/schemas/PushProjectSemanticBudgetCountersV1"
          },
          "diagnostic": {
            "$ref": "#/components/schemas/PushProjectSemanticBudgetCountersV1"
          },
          "spend": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProjectSemanticSpendV1"
            }
          }
        },
        "required": [
          "schemaVersion",
          "projectId",
          "periodStart",
          "periodEnd",
          "observedAt",
          "policy",
          "total",
          "diagnostic",
          "spend"
        ]
      },
      "PushRescoreEvaluationRequestV1": {
        "type": "object",
        "properties": {
          "evaluationProfileId": {
            "type": "string",
            "format": "uuid"
          },
          "evaluationProfileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          }
        },
        "required": [
          "evaluationProfileId",
          "evaluationProfileVersion"
        ],
        "additionalProperties": false
      },
      "PushScoreThresholdOperatorV1": {
        "type": "string",
        "enum": [
          "EQUAL",
          "GREATER_THAN",
          "GREATER_THAN_OR_EQUAL",
          "LESS_THAN",
          "LESS_THAN_OR_EQUAL"
        ]
      },
      "PushScoreZoneScopeV1": {
        "type": "string",
        "enum": [
          "ROW",
          "GROUP",
          "EVALUATOR"
        ]
      },
      "PushScoreQualityZoneV1": {
        "type": "string",
        "enum": [
          "LOW",
          "MEDIUM",
          "HIGH"
        ]
      },
      "PushScoreZoneActionV1": {
        "type": "string",
        "enum": [
          "WARN",
          "REVIEW",
          "BLOCK"
        ]
      },
      "PushDecisionPolicyZoneEvaluationV1": {
        "type": "object",
        "properties": {
          "scope": {
            "$ref": "#/components/schemas/PushScoreZoneScopeV1"
          },
          "target": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
          },
          "zone": {
            "$ref": "#/components/schemas/PushScoreQualityZoneV1"
          },
          "observedScore": {
            "type": "number",
            "format": "double",
            "minimum": 0,
            "maximum": 1
          },
          "action": {
            "$ref": "#/components/schemas/PushScoreZoneActionV1"
          }
        },
        "required": [
          "scope",
          "target",
          "zone",
          "observedScore",
          "action"
        ],
        "additionalProperties": false
      }
    }
  },
  "removePaths": [
    "/api/v1/push-evaluations/{runId}/evaluator-results/triage-matrix",
    "/api/v1/push-evaluations/{runId}/evaluator-results/rows",
    "/api/v1/push-evaluations/{runId}/evaluator-results/{evaluatorCode}/rows",
    "/api/v1/projects/{projectId}/push-quality/dataset-capabilities"
  ],
  "removeSchemas": [
    "PushSemanticTaskType",
    "PushScoreGroupAggregation",
    "PushScoreGroup",
    "PushScoreDisplayBand",
    "PushScoreBandScope",
    "PushScoreBandOverride",
    "PushScoreRoundingPolicy",
    "PushScoreFormulaDefinition",
    "PushScoreFormulaSnapshot",
    "PushRowVerdictBand",
    "PushScoreThresholdOperator",
    "PushScoreFloorRule",
    "PushBatchDecisionPolicy",
    "PushScoreDecisionPolicy",
    "PushScoreZoneScope",
    "PushScoreQualityZone",
    "PushScoreZoneAction",
    "PushScoreZoneRule",
    "PushDecisionPolicyZoneEvaluation",
    "PushScoreDecisionPolicySnapshot",
    "PreviewPushScoreScenarioExecutionState",
    "PreviewPushScoreScenarioSignals",
    "PreviewPushScoreScenario",
    "PreviewPushScoreFormulaRequest",
    "PushDecisionPolicyFloorEvaluation",
    "PushDecisionPolicyFloorBreakdown",
    "PushDecisionPolicyOutcomeSummary",
    "PushBatchDecisionPolicyOutcome",
    "PushRowDecisionPolicyOutcome",
    "PushScoreFormulaPreviewGroup",
    "PushScoreFormulaPreview",
    "PublishExactSuccessorAndMakeDefaultRequest",
    "PushEvaluationHistoryItem",
    "PushEvaluationHistoryResponse",
    "PushSourceRowContent",
    "PushEvaluationRow",
    "PushEvaluationRowsResponse",
    "PushPreflightError",
    "PushColumnMapping",
    "PushColumnMappingProposal",
    "PushEvaluationDraftPreview",
    "StartPushEvaluationRequest",
    "PushRescoreEvaluationRequest",
    "PushEvaluationResponse",
    "PushRunCommandResponse",
    "CorrectedPushRunRequest",
    "CorrectedPushRunResponse",
    "PushRowEvaluationRequest",
    "PushRowEvaluationCreated",
    "PushRowReviewRequest",
    "PushRowReviewResult",
    "PushScoreVerdictBreakdown",
    "PushScoreDimensionBreakdown",
    "PushScoreSemanticUsage",
    "PushNumericScoreGroupBreakdown",
    "PushNumericScoreBreakdown",
    "PushScoreExplanation",
    "PushRowDetail",
    "PushQualityProblem"
  ]
};

// An uploaded audit is a mutable draft until start. Both edits use its strong
// draft revision ETag so a stale browser cannot overwrite a newer choice.
const runPath = '/api/v1/push-evaluations/{runId}';
const sourcePath = `${runPath}/source`;
const metadataPath = `${runPath}/metadata`;
const runIdParameter = {
  name: 'runId', in: 'path', required: true,
  schema: {type: 'string', format: 'uuid'},
};
const draftIfMatchParameter = {
  name: 'If-Match', in: 'header', required: true,
  description: 'Strong revision ETag of the uploaded audit draft.',
  schema: {type: 'string', example: '"push-draft-1"'},
};
const filenameParameter = structuredClone(
  runs_rows.base.paths['/api/v1/projects/{projectId}/push-evaluations']
      .post.parameters.find(parameter => parameter.name === 'X-Push-Filename'),
);
const binarySourceBody = structuredClone(
  runs_rows.base.paths['/api/v1/projects/{projectId}/push-evaluations'].post.requestBody,
);
const errorResponses = Object.fromEntries(
  [400, 401, 403, 404, 409, 412, 413, 422, 428, 429, 503]
      .map(status => [status, {$ref: '#/components/responses/PushQualityError'}]),
);
const responseFor = schemaName => ({
  200: {
    description: 'Updated audit draft.',
    headers: {ETag: {description: 'New strong draft revision ETag.', schema: {type: 'string'}}},
    content: {'application/json': {schema: {$ref: `#/components/schemas/${schemaName}`}}},
  },
  ...errorResponses,
});
const metadataRequestSchema = {
  type: 'object',
  properties: {
    auditName: {type: 'string', minLength: 1, maxLength: 160},
    auditDescription: {type: 'string', maxLength: 1000, nullable: true},
  },
  required: ['auditName'],
  additionalProperties: false,
};

for (const [variant, suffix, tag] of [
  ['base', '', 'Push Quality Runs'],
  ['audit', 'V1', 'Push Quality Runs V1'],
]) {
  const {paths, schemas} = runs_rows[variant];
  const responseName = `PushEvaluationResponse${suffix}`;
  const requestName = `UpdatePushEvaluationMetadataRequest${suffix}`;
  const runParameters = [structuredClone(runIdParameter), structuredClone(draftIfMatchParameter)];
  paths[sourcePath].put = {
    operationId: `replacePushEvaluationSource${suffix}`,
    tags: [tag],
    summary: 'Replace the file of an unstarted audit while retaining its runId.',
    parameters: [...structuredClone(runParameters), structuredClone(filenameParameter)],
    requestBody: structuredClone(binarySourceBody),
    responses: responseFor(responseName),
  };
  paths[metadataPath] = {
    patch: {
      operationId: `updatePushEvaluationMetadata${suffix}`,
      tags: [tag],
      summary: 'Update the name and description of an unstarted audit.',
      parameters: runParameters,
      requestBody: {
        required: true,
        content: {'application/json': {schema: {$ref: `#/components/schemas/${requestName}`}}},
      },
      responses: responseFor(responseName),
    },
  };
  schemas[requestName] = structuredClone(metadataRequestSchema);
  for (const schemaName of [`PushEvaluationResponse${suffix}`, `PushEvaluationHistoryItem${suffix}`]) {
    const schema = schemas[schemaName];
    schema.properties.auditName = {type: 'string', minLength: 1, maxLength: 160};
    schema.properties.auditDescription = {type: 'string', maxLength: 1000, nullable: true};
    schema.required.push('auditName', 'auditDescription');
  }
}
