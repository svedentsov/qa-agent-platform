export const profiles = {
  "base": {
    "paths": {
      "/api/v1/projects/{projectId}/push-evaluation-profiles": {
        "get": {
          "operationId": "listPushEvaluationProfiles",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "listPushEvaluationProfiles",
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
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PushEvaluationProfile"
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
      "/api/v1/projects/{projectId}/push-evaluation-rescore-profiles": {
        "get": {
          "operationId": "listPushEvaluationRescoreProfiles",
          "tags": [
            "Push Quality Runs"
          ],
          "summary": "listPushEvaluationRescoreProfiles",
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
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PushEvaluationProfile"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-catalog": {
        "get": {
          "operationId": "getPushEvaluationProfileV1Catalog",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "getPushEvaluationProfileV1Catalog",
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
                    "$ref": "#/components/schemas/PushProfileCatalog"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-capabilities": {
        "get": {
          "operationId": "getPushEvaluationProfileV1Capabilities",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "getPushEvaluationProfileV1Capabilities",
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
                    "$ref": "#/components/schemas/PushProfileCapabilities"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families": {
        "get": {
          "operationId": "listPushProfileV1Families",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "listPushProfileV1Families",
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
              "name": "limit",
              "in": "query",
              "required": false,
              "description": "Maximum number of profile families returned in one page.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 200,
                "default": 200
              }
            },
            {
              "name": "offset",
              "in": "query",
              "required": false,
              "description": "Zero-based profile resource offset.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 0,
                "default": 0
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PushProfileFamilySummary"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}": {
        "delete": {
          "operationId": "deletePushProfileV1Family",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "deletePushProfileV1Family",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
              "schema": {
                "type": "string"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts": {
        "post": {
          "operationId": "createRecommendedPushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "createRecommendedPushProfileV1Draft",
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
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                  "$ref": "#/components/schemas/CreatePushProfileDraftRequest"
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
                    "$ref": "#/components/schemas/PushProfileDraft"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/drafts": {
        "post": {
          "operationId": "createPushProfileV1VersionDraft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "createPushProfileV1VersionDraft",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "version",
              "in": "path",
              "required": true,
              "description": "Positive immutable profile version number.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "201": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushProfileDraft"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/drafts": {
        "post": {
          "operationId": "reopenPushProfileV1AbandonedDraft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "reopenPushProfileV1AbandonedDraft",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
              "schema": {
                "type": "string"
              }
            }
          ],
          "responses": {
            "201": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushProfileDraft"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}": {
        "get": {
          "operationId": "getPushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "getPushProfileV1Draft",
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
              "name": "draftId",
              "in": "path",
              "required": true,
              "description": "Profile draft identifier.",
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
                    "$ref": "#/components/schemas/PushProfileDraft"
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
        "patch": {
          "operationId": "updatePushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "updatePushProfileV1Draft",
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
              "name": "draftId",
              "in": "path",
              "required": true,
              "description": "Profile draft identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong profile draft revision precondition.",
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
                  "$ref": "#/components/schemas/UpdatePushProfileDraftRequest"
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
                    "$ref": "#/components/schemas/PushProfileDraft"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-score-formula/preview": {
        "post": {
          "operationId": "previewPushProfileScoreFormula",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "previewPushProfileScoreFormula",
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
          "requestBody": {
            "required": true,
            "content": {
              "application/json": {
                "schema": {
                  "$ref": "#/components/schemas/PreviewPushScoreFormulaRequest"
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
                    "$ref": "#/components/schemas/PushScoreFormulaPreview"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/validate": {
        "post": {
          "operationId": "validatePushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "validatePushProfileV1Draft",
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
              "name": "draftId",
              "in": "path",
              "required": true,
              "description": "Profile draft identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong profile draft revision precondition.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                    "$ref": "#/components/schemas/PushProfileDraft"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/abandon": {
        "post": {
          "operationId": "abandonPushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "abandonPushProfileV1Draft",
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
              "name": "draftId",
              "in": "path",
              "required": true,
              "description": "Profile draft identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong profile draft revision precondition.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                    "$ref": "#/components/schemas/PushProfileDraft"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions": {
        "get": {
          "operationId": "listPushProfileV1Versions",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "listPushProfileV1Versions",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "description": "Maximum number of immutable profile versions returned in one page.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 200,
                "default": 25
              }
            },
            {
              "name": "offset",
              "in": "query",
              "required": false,
              "description": "Zero-based profile resource offset.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 0,
                "default": 0
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PushProfileVersion"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/audits": {
        "get": {
          "operationId": "listPushProfileAudits",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "listPushProfileAudits",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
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
                    "$ref": "#/components/schemas/PushProfileAuditPage"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}": {
        "get": {
          "operationId": "getPushProfileV1Version",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "getPushProfileV1Version",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "version",
              "in": "path",
              "required": true,
              "description": "Positive immutable profile version number.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PushProfileVersionDetail"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/publish": {
        "post": {
          "operationId": "publishPushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "publishPushProfileV1Draft",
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
              "name": "draftId",
              "in": "path",
              "required": true,
              "description": "Profile draft identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong profile draft revision precondition.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                    "$ref": "#/components/schemas/PushProfileVersion"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/publish-exact-successor-and-make-default": {
        "post": {
          "operationId": "publishExactSuccessorAndMakeDefaultPushProfileV1Draft",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "publishExactSuccessorAndMakeDefaultPushProfileV1Draft",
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
              "name": "draftId",
              "in": "path",
              "required": true,
              "description": "Profile draft identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong profile draft revision precondition.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                  "$ref": "#/components/schemas/PublishExactSuccessorAndMakeDefaultRequest"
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
                    "$ref": "#/components/schemas/PushProfileVersion"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/make-default": {
        "post": {
          "operationId": "makeDefaultPushProfileV1Version",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "makeDefaultPushProfileV1Version",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "version",
              "in": "path",
              "required": true,
              "description": "Positive immutable profile version number.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                    "$ref": "#/components/schemas/PushProfileVersion"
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/retire": {
        "post": {
          "operationId": "retirePushProfileV1Version",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "summary": "retirePushProfileV1Version",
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
              "name": "familyId",
              "in": "path",
              "required": true,
              "description": "Profile family identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "version",
              "in": "path",
              "required": true,
              "description": "Positive immutable profile version number.",
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key required for replaying one profile-builder command.",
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
                  "$ref": "#/components/schemas/RetirePushProfileRequest"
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
                    "$ref": "#/components/schemas/PushProfileVersion"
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
      "PushProfilePresetCode": {
        "type": "string",
        "enum": [
          "RECOMMENDED",
          "PROMO",
          "SERVICE",
          "WINBACK"
        ]
      },
      "PushProfileDraftStatus": {
        "type": "string",
        "enum": [
          "DRAFT",
          "PUBLISHED",
          "ABANDONED"
        ]
      },
      "PushProfileValidationState": {
        "type": "string",
        "enum": [
          "DIRTY",
          "VALID",
          "INVALID"
        ]
      },
      "PushProfileFamilyStatus": {
        "type": "string",
        "enum": [
          "DRAFT",
          "PUBLISHED",
          "RETIRED",
          "ABANDONED"
        ]
      },
      "PushProfileIssueSeverity": {
        "type": "string",
        "enum": [
          "ERROR",
          "WARNING"
        ]
      },
      "PushProfileAvailabilityStatus": {
        "type": "string",
        "enum": [
          "PUBLISHED",
          "RETIRED"
        ]
      },
      "PushProfileForm": {
        "type": "object",
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluation-profile-v1",
              "push-evaluation-profile-v2"
            ]
          },
          "name": {
            "type": "string",
            "maxLength": 160
          },
          "description": {
            "type": "string",
            "maxLength": 1000,
            "nullable": true
          },
          "preset": {
            "$ref": "#/components/schemas/PushProfilePresetCode"
          },
          "evaluatorBindings": {
            "type": "array",
            "uniqueItems": true,
            "items": {
              "$ref": "#/components/schemas/PushProfileEvaluatorBinding"
            }
          },
          "scoreFormula": {
            "$ref": "#/components/schemas/PushScoreFormulaDefinition"
          },
          "decisionPolicy": {
            "$ref": "#/components/schemas/PushScoreDecisionPolicy"
          }
        },
        "required": [
          "schemaVersion",
          "name",
          "description",
          "preset",
          "evaluatorBindings"
        ],
        "additionalProperties": false
      },
      "PushProfileValidationIssue": {
        "type": "object",
        "properties": {
          "severity": {
            "$ref": "#/components/schemas/PushProfileIssueSeverity"
          },
          "code": {
            "type": "string"
          },
          "fieldPath": {
            "type": "string"
          },
          "message": {
            "type": "string"
          },
          "correction": {
            "type": "string"
          }
        },
        "required": [
          "severity",
          "code",
          "fieldPath",
          "message",
          "correction"
        ],
        "additionalProperties": false
      },
      "PushProfileDraft": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "baseProfileId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "baseProfileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "nullable": true
          },
          "status": {
            "$ref": "#/components/schemas/PushProfileDraftStatus"
          },
          "revision": {
            "type": "integer",
            "format": "int64"
          },
          "form": {
            "$ref": "#/components/schemas/PushProfileForm"
          },
          "validationState": {
            "$ref": "#/components/schemas/PushProfileValidationState"
          },
          "validationIssues": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProfileValidationIssue"
            }
          },
          "configFingerprint": {
            "type": "string",
            "nullable": true
          },
          "createdBy": {
            "type": "string"
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedBy": {
            "type": "string"
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "id",
          "projectId",
          "profileFamilyId",
          "baseProfileId",
          "baseProfileVersion",
          "status",
          "revision",
          "form",
          "validationState",
          "validationIssues",
          "configFingerprint",
          "createdBy",
          "createdAt",
          "updatedBy",
          "updatedAt"
        ],
        "additionalProperties": false
      },
      "PushProfileFamilySummary": {
        "type": "object",
        "properties": {
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "name": {
            "type": "string",
            "maxLength": 160
          },
          "description": {
            "type": "string",
            "maxLength": 1000,
            "nullable": true
          },
          "status": {
            "$ref": "#/components/schemas/PushProfileFamilyStatus"
          },
          "draftId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "draftRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "nullable": true
          },
          "latestProfileId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "latestVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "nullable": true
          },
          "defaultProfile": {
            "type": "boolean"
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedBy": {
            "type": "string",
            "maxLength": 255
          }
        },
        "required": [
          "profileFamilyId",
          "name",
          "description",
          "status",
          "draftId",
          "draftRevision",
          "latestProfileId",
          "latestVersion",
          "defaultProfile",
          "createdAt",
          "updatedAt",
          "updatedBy"
        ],
        "additionalProperties": false
      },
      "PushProfileCatalog": {
        "type": "object",
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-quality-profile-api-v1"
            ]
          },
          "catalogVersion": {
            "type": "string",
            "enum": [
              "push-profile-catalog-ru-v1"
            ]
          },
          "formSchemaVersion": {
            "type": "string",
            "enum": [
              "push-profile-builder-form-v1"
            ]
          },
          "profileSchemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluation-profile-v2"
            ]
          },
          "readOnly": {
            "type": "boolean",
            "enum": [
              true
            ]
          },
          "arbitraryJsonAccepted": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "required": [
          "contractVersion",
          "catalogVersion",
          "formSchemaVersion",
          "profileSchemaVersion",
          "readOnly",
          "arbitraryJsonAccepted"
        ],
        "additionalProperties": false
      },
      "PushProfileOperationCode": {
        "type": "string",
        "enum": [
          "READ_CATALOG",
          "EDIT_PROFILE",
          "PUBLISH_PROFILE",
          "EDIT_PROJECT_DICTIONARIES"
        ]
      },
      "PushProfileOperationCapability": {
        "type": "object",
        "properties": {
          "code": {
            "$ref": "#/components/schemas/PushProfileOperationCode"
          },
          "implemented": {
            "type": "boolean"
          },
          "permissionRegistered": {
            "type": "boolean"
          },
          "authorized": {
            "type": "boolean"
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
          "implemented",
          "permissionRegistered",
          "authorized",
          "allowed",
          "requiredPermission",
          "reasonCode"
        ],
        "additionalProperties": false
      },
      "PushProfileCapabilities": {
        "type": "object",
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-quality-profile-api-v1"
            ]
          },
          "profileSchemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluation-profile-v2"
            ]
          },
          "readOnly": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "operations": {
            "type": "array",
            "minItems": 4,
            "maxItems": 4,
            "items": {
              "$ref": "#/components/schemas/PushProfileOperationCapability"
            }
          }
        },
        "required": [
          "projectId",
          "contractVersion",
          "profileSchemaVersion",
          "readOnly",
          "operations"
        ],
        "additionalProperties": false
      },
      "CreatePushProfileDraftRequest": {
        "type": "object",
        "properties": {
          "presetCode": {
            "$ref": "#/components/schemas/PushProfilePresetCode"
          }
        },
        "required": [
          "presetCode"
        ],
        "additionalProperties": false
      },
      "UpdatePushProfileDraftRequest": {
        "type": "object",
        "properties": {
          "form": {
            "$ref": "#/components/schemas/PushProfileForm"
          }
        },
        "required": [
          "form"
        ],
        "additionalProperties": false
      },
      "PushProfileReferenceVersions": {
        "type": "object",
        "properties": {
          "editorialLexiconVersion": {
            "type": "string"
          },
          "painWordListVersion": {
            "type": "string"
          },
          "brandDictionaryVersion": {
            "type": "string"
          },
          "emojiPolicyVersion": {
            "type": "string"
          },
          "holidayPolicyVersion": {
            "type": "string"
          },
          "countryPolicyVersion": {
            "type": "string"
          },
          "legalReferenceVersion": {
            "type": "string"
          },
          "productCatalogSnapshotId": {
            "type": "string"
          }
        },
        "required": [
          "editorialLexiconVersion",
          "painWordListVersion",
          "brandDictionaryVersion",
          "emojiPolicyVersion",
          "holidayPolicyVersion",
          "countryPolicyVersion",
          "legalReferenceVersion",
          "productCatalogSnapshotId"
        ],
        "additionalProperties": false
      },
      "PushProfilePolicyBinding": {
        "type": "object",
        "properties": {
          "policyId": {
            "type": "string",
            "maxLength": 160
          },
          "policyVersion": {
            "type": "string",
            "maxLength": 160
          },
          "policyStatus": {
            "type": "string",
            "maxLength": 80
          },
          "sourceDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "sourceCoverageDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "ruleCatalogDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "referenceVersions": {
            "$ref": "#/components/schemas/PushProfileReferenceVersions"
          }
        },
        "required": [
          "policyId",
          "policyVersion",
          "policyStatus",
          "sourceDigest",
          "sourceCoverageDigest",
          "policyDigest",
          "ruleCatalogDigest",
          "referenceVersions"
        ],
        "additionalProperties": false
      },
      "PushProfileScoreBinding": {
        "type": "object",
        "properties": {
          "definitionVersion": {
            "type": "string",
            "maxLength": 160
          },
          "definitionDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "reducerVersion": {
            "type": "string",
            "maxLength": 160
          },
          "formulaCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$"
          },
          "scorePolicyVersion": {
            "type": "string",
            "maxLength": 160
          },
          "scorePolicyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "weights": {
            "type": "object",
            "minProperties": 1,
            "maxProperties": 128,
            "additionalProperties": {
              "type": "integer",
              "format": "int32",
              "minimum": 1,
              "maximum": 100
            }
          },
          "rowThreshold": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "maximum": 100
          },
          "batchThreshold": {
            "type": "integer",
            "format": "int32",
            "minimum": 0,
            "maximum": 100
          },
          "reaction": {
            "type": "string",
            "enum": [
              "SHOW"
            ]
          },
          "scoreFormula": {
            "$ref": "#/components/schemas/PushScoreFormulaSnapshot"
          },
          "decisionPolicy": {
            "$ref": "#/components/schemas/PushScoreDecisionPolicySnapshot"
          }
        },
        "required": [
          "definitionVersion",
          "definitionDigest",
          "reducerVersion",
          "formulaCode",
          "scorePolicyVersion",
          "scorePolicyDigest",
          "weights",
          "rowThreshold",
          "batchThreshold",
          "reaction"
        ],
        "additionalProperties": false
      },
      "PushProfileVersion": {
        "type": "object",
        "properties": {
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "version": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "name": {
            "type": "string",
            "maxLength": 160
          },
          "description": {
            "type": "string",
            "maxLength": 1000,
            "nullable": true
          },
          "availabilityStatus": {
            "$ref": "#/components/schemas/PushProfileAvailabilityStatus"
          },
          "defaultProfile": {
            "type": "boolean"
          },
          "configFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "policy": {
            "$ref": "#/components/schemas/PushProfilePolicyBinding"
          },
          "score": {
            "$ref": "#/components/schemas/PushProfileScoreBinding"
          },
          "publishedBy": {
            "type": "string",
            "maxLength": 255
          },
          "publishedAt": {
            "type": "string",
            "format": "date-time"
          },
          "retiredBy": {
            "type": "string",
            "maxLength": 255,
            "nullable": true
          },
          "retiredAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "retirementReasonCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$",
            "nullable": true
          }
        },
        "required": [
          "profileFamilyId",
          "profileId",
          "version",
          "name",
          "description",
          "availabilityStatus",
          "defaultProfile",
          "configFingerprint",
          "policy",
          "score",
          "publishedBy",
          "publishedAt",
          "retiredBy",
          "retiredAt",
          "retirementReasonCode"
        ],
        "additionalProperties": false
      },
      "PushProfileVersionDetail": {
        "type": "object",
        "properties": {
          "version": {
            "$ref": "#/components/schemas/PushProfileVersion"
          },
          "form": {
            "$ref": "#/components/schemas/PushProfileForm"
          },
          "formFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "required": [
          "version",
          "form",
          "formFingerprint"
        ],
        "additionalProperties": false
      },
      "PushProfileAuditItem": {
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
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "runId",
          "sourceFilename",
          "profileId",
          "profileVersion",
          "createdAt"
        ],
        "additionalProperties": false
      },
      "PushProfileAuditPage": {
        "type": "object",
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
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
            "maximum": 200
          },
          "totalItems": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalPages": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProfileAuditItem"
            }
          }
        },
        "required": [
          "projectId",
          "profileFamilyId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "items"
        ],
        "additionalProperties": false
      },
      "RetirePushProfileRequest": {
        "type": "object",
        "properties": {
          "reasonCode": {
            "type": "string"
          }
        },
        "required": [
          "reasonCode"
        ],
        "additionalProperties": false
      }
    }
  },
  "audit": {
    "paths": {
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/audits": {
        "get": {
          "operationId": "listPushProfileAuditsV1",
          "tags": [
            "Push Quality Profile Builder"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "familyId",
              "in": "path",
              "required": true,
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
                    "$ref": "#/components/schemas/PushProfileAuditPageV1"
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
      "PushProfileFormV1": {
        "type": "object",
        "description": "Exact typed form persisted by the v1 draft CRUD. Raw prompts remain a separate unavailable mutation boundary.",
        "required": [
          "schemaVersion",
          "name",
          "description",
          "preset",
          "evaluatorBindings"
        ],
        "properties": {
          "schemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluation-profile-v1"
            ]
          },
          "name": {
            "type": "string",
            "maxLength": 160
          },
          "description": {
            "type": "string",
            "maxLength": 1000
          },
          "preset": {
            "type": "string",
            "enum": [
              "RECOMMENDED",
              "PROMO",
              "SERVICE",
              "WINBACK"
            ]
          },
          "evaluatorBindings": {
            "type": "array",
            "uniqueItems": true,
            "items": {
              "type": "object",
              "additionalProperties": false,
              "required": [
                "evaluatorCode",
                "evaluatorVersionId"
              ],
              "properties": {
                "evaluatorCode": {
                  "type": "string",
                  "pattern": "^[A-Z][A-Z0-9_]*$"
                },
                "evaluatorVersionId": {
                  "type": "string",
                  "format": "uuid"
                }
              }
            }
          }
        },
        "additionalProperties": false
      },
      "PushEvaluationProfileV1Option": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "name": {
            "type": "string"
          },
          "version": {
            "type": "integer",
            "format": "int32"
          },
          "defaultProfile": {
            "type": "boolean"
          },
          "aiMode": {
            "type": "string",
            "enum": [
              "LEGACY",
              "ADVISORY",
              "DECISION"
            ]
          }
        },
        "required": [
          "id",
          "profileFamilyId",
          "name",
          "version",
          "defaultProfile",
          "aiMode"
        ],
        "additionalProperties": false
      },
      "PushProfileCatalog": {
        "type": "object",
        "required": [
          "contractVersion",
          "catalogVersion",
          "formSchemaVersion",
          "profileSchemaVersion",
          "locale",
          "readOnly",
          "arbitraryJsonAccepted"
        ],
        "properties": {
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-quality-profile-api-v1"
            ]
          },
          "catalogVersion": {
            "type": "string",
            "enum": [
              "push-profile-v1-catalog-ru-v1"
            ]
          },
          "formSchemaVersion": {
            "type": "string",
            "enum": [
              "push-profile-builder-form-v1"
            ]
          },
          "profileSchemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluation-profile-v1"
            ]
          },
          "locale": {
            "type": "string",
            "enum": [
              "ru-RU"
            ]
          },
          "readOnly": {
            "type": "boolean",
            "enum": [
              true
            ]
          },
          "arbitraryJsonAccepted": {
            "type": "boolean",
            "enum": [
              false
            ]
          }
        },
        "additionalProperties": false
      },
      "PushProfileOperationCapability": {
        "type": "object",
        "required": [
          "code",
          "implemented",
          "permissionRegistered",
          "authorized",
          "allowed",
          "requiredPermission",
          "reasonCode"
        ],
        "properties": {
          "code": {
            "type": "string",
            "enum": [
              "READ_CATALOG",
              "EDIT_PROFILE",
              "PUBLISH_PROFILE",
              "EDIT_PROJECT_DICTIONARIES"
            ]
          },
          "implemented": {
            "type": "boolean"
          },
          "permissionRegistered": {
            "type": "boolean"
          },
          "authorized": {
            "type": "boolean"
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
        "additionalProperties": false
      },
      "PushProfileCapabilities": {
        "type": "object",
        "required": [
          "projectId",
          "contractVersion",
          "profileSchemaVersion",
          "readOnly",
          "operations"
        ],
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "contractVersion": {
            "type": "string",
            "enum": [
              "push-quality-profile-api-v1"
            ]
          },
          "profileSchemaVersion": {
            "type": "string",
            "enum": [
              "push-evaluation-profile-v1"
            ]
          },
          "readOnly": {
            "type": "boolean",
            "enum": [
              false
            ]
          },
          "operations": {
            "type": "array",
            "minItems": 4,
            "maxItems": 4,
            "items": {
              "$ref": "#/components/schemas/PushProfileOperationCapability"
            }
          }
        },
        "additionalProperties": false
      },
      "PushProfilePromptLintIssue": {
        "type": "object",
        "required": [
          "slot",
          "severity",
          "code",
          "line",
          "column",
          "message",
          "correction"
        ],
        "properties": {
          "slot": {
            "type": "string",
            "enum": [
              "SYSTEM_INSTRUCTION",
              "USER_TEMPLATE"
            ]
          },
          "severity": {
            "type": "string",
            "enum": [
              "ERROR",
              "WARNING"
            ]
          },
          "code": {
            "type": "string",
            "maxLength": 100,
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$"
          },
          "line": {
            "type": "integer",
            "minimum": 1
          },
          "column": {
            "type": "integer",
            "minimum": 1
          },
          "message": {
            "type": "string",
            "maxLength": 500
          },
          "correction": {
            "type": "string",
            "maxLength": 500
          }
        },
        "additionalProperties": false
      },
      "PushProfilePromptProtection": {
        "type": "object",
        "required": [
          "safetyEnvelopeVersion",
          "rubricVersion",
          "rubricDigest",
          "outputSchemaVersion",
          "outputSchemaDigest",
          "modelBindingVersion",
          "allowedVariables",
          "maximumUtf8Bytes",
          "tokenBudget",
          "immutableRules"
        ],
        "properties": {
          "safetyEnvelopeVersion": {
            "type": "string"
          },
          "rubricVersion": {
            "type": "string"
          },
          "rubricDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "outputSchemaVersion": {
            "type": "string"
          },
          "outputSchemaDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "modelBindingVersion": {
            "type": "string"
          },
          "allowedVariables": {
            "type": "array",
            "minItems": 5,
            "maxItems": 5,
            "items": {
              "type": "string"
            }
          },
          "maximumUtf8Bytes": {
            "type": "integer",
            "enum": [
              16375
            ]
          },
          "tokenBudget": {
            "type": "integer",
            "enum": [
              1000
            ]
          },
          "immutableRules": {
            "type": "array",
            "minItems": 1,
            "items": {
              "type": "string"
            }
          }
        },
        "additionalProperties": false
      },
      "PushProfileCreateDraftRequest": {
        "type": "object",
        "required": [
          "presetCode"
        ],
        "properties": {
          "presetCode": {
            "type": "string",
            "enum": [
              "RECOMMENDED"
            ]
          }
        },
        "additionalProperties": false
      },
      "PushProfileUpdateDraftRequest": {
        "type": "object",
        "required": [
          "form"
        ],
        "properties": {
          "form": {
            "$ref": "#/components/schemas/PushProfileFormV1"
          }
        },
        "additionalProperties": false
      },
      "PushProfileValidationIssue": {
        "type": "object",
        "required": [
          "severity",
          "code",
          "fieldPath",
          "message",
          "correction"
        ],
        "properties": {
          "severity": {
            "type": "string",
            "enum": [
              "ERROR",
              "WARNING"
            ]
          },
          "code": {
            "type": "string",
            "maxLength": 100,
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$"
          },
          "fieldPath": {
            "type": "string",
            "maxLength": 240,
            "pattern": "^[A-Za-z][A-Za-z0-9_.\\[\\]-]{0,239}$"
          },
          "message": {
            "type": "string",
            "maxLength": 1000,
            "description": "Понятное пользователю сообщение на русском языке."
          },
          "correction": {
            "type": "string",
            "maxLength": 1000,
            "description": "Понятное пользователю исправление на русском языке."
          }
        },
        "additionalProperties": false
      },
      "PushProfileDraft": {
        "type": "object",
        "required": [
          "id",
          "projectId",
          "profileFamilyId",
          "status",
          "revision",
          "form",
          "validationState",
          "validationIssues",
          "configFingerprint",
          "createdBy",
          "createdAt",
          "updatedBy",
          "updatedAt"
        ],
        "properties": {
          "id": {
            "type": "string",
            "format": "uuid"
          },
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "status": {
            "$ref": "#/components/schemas/PushProfileDraftStatus"
          },
          "revision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "form": {
            "$ref": "#/components/schemas/PushProfileFormV1"
          },
          "validationState": {
            "$ref": "#/components/schemas/PushProfileValidationState"
          },
          "validationIssues": {
            "type": "array",
            "maxItems": 100,
            "items": {
              "$ref": "#/components/schemas/PushProfileValidationIssue"
            }
          },
          "configFingerprint": {
            "type": "string",
            "nullable": true,
            "pattern": "^[0-9a-f]{64}$"
          },
          "createdBy": {
            "type": "string",
            "maxLength": 255
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedBy": {
            "type": "string",
            "maxLength": 255
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "additionalProperties": false
      },
      "PushProfileFamilySummary": {
        "type": "object",
        "required": [
          "profileFamilyId",
          "name",
          "description",
          "status",
          "draftId",
          "draftRevision",
          "latestProfileId",
          "latestVersion",
          "defaultProfile",
          "createdAt",
          "updatedAt",
          "updatedBy"
        ],
        "properties": {
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "name": {
            "type": "string",
            "maxLength": 160
          },
          "description": {
            "type": "string",
            "maxLength": 1000
          },
          "status": {
            "type": "string",
            "enum": [
              "DRAFT",
              "PUBLISHED",
              "RETIRED",
              "ABANDONED"
            ]
          },
          "draftId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "draftRevision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1,
            "nullable": true
          },
          "latestProfileId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "latestVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1,
            "nullable": true
          },
          "defaultProfile": {
            "type": "boolean"
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedAt": {
            "type": "string",
            "format": "date-time"
          },
          "updatedBy": {
            "type": "string",
            "maxLength": 255
          }
        },
        "additionalProperties": false
      },
      "PushProfilePolicyBinding": {
        "type": "object",
        "required": [
          "policyId",
          "policyVersion",
          "locale",
          "policyStatus",
          "sourceDigest",
          "sourceCoverageDigest",
          "policyDigest",
          "ruleCatalogDigest",
          "referenceVersions"
        ],
        "properties": {
          "policyId": {
            "type": "string",
            "maxLength": 160
          },
          "policyVersion": {
            "type": "string",
            "maxLength": 160
          },
          "locale": {
            "type": "string",
            "maxLength": 20
          },
          "policyStatus": {
            "type": "string",
            "maxLength": 80
          },
          "sourceDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "sourceCoverageDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "policyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "ruleCatalogDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "referenceVersions": {
            "$ref": "#/components/schemas/PushProfileReferenceVersions"
          }
        },
        "additionalProperties": false
      },
      "PushProfileScoreBinding": {
        "type": "object",
        "required": [
          "definitionVersion",
          "definitionDigest",
          "reducerVersion",
          "formulaCode",
          "scorePolicyVersion",
          "scorePolicyDigest",
          "weights",
          "rowThreshold",
          "batchThreshold",
          "reaction"
        ],
        "properties": {
          "definitionVersion": {
            "type": "string",
            "maxLength": 160
          },
          "definitionDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "reducerVersion": {
            "type": "string",
            "maxLength": 160
          },
          "formulaCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$"
          },
          "weights": {
            "type": "object",
            "minProperties": 1,
            "maxProperties": 128,
            "additionalProperties": {
              "type": "integer",
              "minimum": 0,
              "maximum": 100
            }
          },
          "rowThreshold": {
            "type": "integer",
            "minimum": 0,
            "maximum": 100
          },
          "batchThreshold": {
            "type": "integer",
            "minimum": 0,
            "maximum": 100
          },
          "reaction": {
            "type": "string",
            "enum": [
              "SHOW"
            ]
          },
          "scorePolicyVersion": {
            "type": "string",
            "maxLength": 160
          },
          "scorePolicyDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "additionalProperties": false
      },
      "PushProfileVersion": {
        "type": "object",
        "required": [
          "profileFamilyId",
          "profileId",
          "version",
          "name",
          "description",
          "availabilityStatus",
          "defaultProfile",
          "configFingerprint",
          "policy",
          "score",
          "publishedBy",
          "publishedAt",
          "retiredBy",
          "retiredAt",
          "retirementReasonCode"
        ],
        "properties": {
          "profileFamilyId": {
            "type": "string",
            "format": "uuid"
          },
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "version": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "name": {
            "type": "string",
            "maxLength": 160
          },
          "description": {
            "type": "string",
            "maxLength": 1000
          },
          "availabilityStatus": {
            "type": "string",
            "enum": [
              "PUBLISHED",
              "RETIRED"
            ]
          },
          "defaultProfile": {
            "type": "boolean"
          },
          "configFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "policy": {
            "$ref": "#/components/schemas/PushProfilePolicyBinding"
          },
          "score": {
            "$ref": "#/components/schemas/PushProfileScoreBinding"
          },
          "publishedBy": {
            "type": "string",
            "maxLength": 255
          },
          "publishedAt": {
            "type": "string",
            "format": "date-time"
          },
          "retiredBy": {
            "type": "string",
            "maxLength": 255,
            "nullable": true
          },
          "retiredAt": {
            "type": "string",
            "format": "date-time",
            "nullable": true
          },
          "retirementReasonCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$",
            "nullable": true
          }
        },
        "additionalProperties": false
      },
      "PushProfileVersionDetail": {
        "type": "object",
        "required": [
          "version",
          "form",
          "formFingerprint"
        ],
        "properties": {
          "version": {
            "$ref": "#/components/schemas/PushProfileVersion"
          },
          "form": {
            "$ref": "#/components/schemas/PushProfileFormV1"
          },
          "formFingerprint": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          }
        },
        "additionalProperties": false
      },
      "PushProfileRetireRequest": {
        "type": "object",
        "required": [
          "reasonCode"
        ],
        "properties": {
          "reasonCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{0,99}$"
          }
        },
        "additionalProperties": false
      },
      "PushProfileAuditItemV1": {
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
          "profileId": {
            "type": "string",
            "format": "uuid"
          },
          "profileVersion": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "createdAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "required": [
          "runId",
          "sourceFilename",
          "profileId",
          "profileVersion",
          "createdAt"
        ],
        "additionalProperties": false
      },
      "PushProfileAuditPageV1": {
        "type": "object",
        "properties": {
          "projectId": {
            "type": "string",
            "format": "uuid"
          },
          "profileFamilyId": {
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
            "maximum": 200
          },
          "totalItems": {
            "type": "integer",
            "format": "int64",
            "minimum": 0
          },
          "totalPages": {
            "type": "integer",
            "format": "int32",
            "minimum": 0
          },
          "items": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/PushProfileAuditItemV1"
            }
          }
        },
        "required": [
          "projectId",
          "profileFamilyId",
          "page",
          "size",
          "totalItems",
          "totalPages",
          "items"
        ],
        "additionalProperties": false
      },
      "PushProfileReferenceVersions": {
        "type": "object",
        "required": [
          "editorialLexiconVersion",
          "painWordListVersion",
          "brandDictionaryVersion",
          "emojiPolicyVersion",
          "holidayPolicyVersion",
          "countryPolicyVersion",
          "legalReferenceVersion",
          "productCatalogSnapshotId"
        ],
        "properties": {
          "editorialLexiconVersion": {
            "type": "string"
          },
          "painWordListVersion": {
            "type": "string"
          },
          "brandDictionaryVersion": {
            "type": "string"
          },
          "emojiPolicyVersion": {
            "type": "string"
          },
          "holidayPolicyVersion": {
            "type": "string"
          },
          "countryPolicyVersion": {
            "type": "string"
          },
          "legalReferenceVersion": {
            "type": "string"
          },
          "productCatalogSnapshotId": {
            "type": "string"
          }
        },
        "additionalProperties": false
      }
    }
  },
  "removePaths": [
    "/api/v1/projects/{projectId}/push-evaluation-profiles",
    "/api/v1/projects/{projectId}/push-evaluation-rescore-profiles",
    "/api/v1/projects/{projectId}/push-evaluation-profile-catalog",
    "/api/v1/projects/{projectId}/push-evaluation-profile-capabilities",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}",
    "/api/v1/projects/{projectId}/push-evaluation-profile-drafts",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/drafts",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/drafts",
    "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}",
    "/api/v1/projects/{projectId}/push-evaluation-profile-score-formula/preview",
    "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/validate",
    "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/abandon",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}",
    "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/publish",
    "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/publish-exact-successor-and-make-default",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/make-default",
    "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/retire"
  ],
  "removeSchemas": [
    "PushProfilePresetCode",
    "PushProfileFamilyStatus",
    "PushProfileIssueSeverity",
    "PushProfileAvailabilityStatus",
    "PushProfileForm",
    "PushProfileOperationCode",
    "CreatePushProfileDraftRequest",
    "UpdatePushProfileDraftRequest",
    "PushProfileAuditItem",
    "PushProfileAuditPage",
    "RetirePushProfileRequest"
  ]
};
