export const project_dictionaries = {
  "base": {
    "paths": {},
    "schemas": {}
  },
  "audit": {
    "paths": {
      "/api/v1/projects/{projectId}/push-project-dictionaries": {
        "get": {
          "operationId": "listPushProjectDictionaries",
          "tags": [
            "Push Quality Project Dictionaries"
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
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/ProjectDictionaryTypeState"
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
      "/api/v1/projects/{projectId}/push-project-dictionary-drafts": {
        "post": {
          "operationId": "createPushProjectDictionaryDraft",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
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
                  "$ref": "#/components/schemas/CreateProjectDictionaryDraftRequest"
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
                    "$ref": "#/components/schemas/ProjectDictionaryDraft"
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
      "/api/v1/projects/{projectId}/push-project-dictionary-drafts/{draftId}": {
        "get": {
          "operationId": "getPushProjectDictionaryDraft",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "draftId",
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
                    "$ref": "#/components/schemas/ProjectDictionaryDraft"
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
        "patch": {
          "operationId": "updatePushProjectDictionaryDraft",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "draftId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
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
                  "$ref": "#/components/schemas/UpdateProjectDictionaryDraftRequest"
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
                    "$ref": "#/components/schemas/ProjectDictionaryDraft"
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
          "operationId": "deletePushProjectDictionaryDraft",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "draftId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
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
      "/api/v1/projects/{projectId}/push-project-dictionary-drafts/{draftId}/publish": {
        "post": {
          "operationId": "publishPushProjectDictionaryDraft",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "draftId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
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
          "responses": {
            "201": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PublishedProjectDictionaryVersion"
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
      "/api/v1/projects/{projectId}/push-project-dictionary-versions/{type}": {
        "get": {
          "operationId": "listPushProjectDictionaryVersions",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "type",
              "in": "path",
              "required": true,
              "schema": {
                "$ref": "#/components/schemas/ProjectDictionaryType"
              }
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "type": "array",
                    "items": {
                      "$ref": "#/components/schemas/PublishedProjectDictionaryVersion"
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
      "/api/v1/projects/{projectId}/push-project-dictionary-versions/{type}/{versionId}": {
        "get": {
          "operationId": "getPushProjectDictionaryVersion",
          "tags": [
            "Push Quality Project Dictionaries"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "type",
              "in": "path",
              "required": true,
              "schema": {
                "$ref": "#/components/schemas/ProjectDictionaryType"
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
            }
          ],
          "responses": {
            "200": {
              "description": "Successful version-isolated V1 audit response.",
              "content": {
                "application/json": {
                  "schema": {
                    "$ref": "#/components/schemas/PublishedProjectDictionaryVersion"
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
      "ProjectDictionaryType": {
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
      "ProjectDictionaryEntry": {
        "type": "object",
        "required": [
          "entryId",
          "term",
          "value",
          "note"
        ],
        "properties": {
          "entryId": {
            "type": "string",
            "format": "uuid"
          },
          "term": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          },
          "value": {
            "type": "string",
            "maxLength": 500,
            "nullable": true
          },
          "note": {
            "type": "string",
            "maxLength": 500,
            "nullable": true
          }
        },
        "additionalProperties": false
      },
      "ProjectDictionaryDraft": {
        "type": "object",
        "required": [
          "id",
          "projectId",
          "type",
          "baseVersionId",
          "status",
          "revision",
          "entries",
          "contentDigest",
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
          "type": {
            "$ref": "#/components/schemas/ProjectDictionaryType"
          },
          "baseVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "status": {
            "type": "string",
            "enum": [
              "DRAFT",
              "PUBLISHED",
              "ABANDONED"
            ]
          },
          "revision": {
            "type": "integer",
            "format": "int64",
            "minimum": 1
          },
          "entries": {
            "type": "array",
            "maxItems": 2000,
            "items": {
              "$ref": "#/components/schemas/ProjectDictionaryEntry"
            }
          },
          "contentDigest": {
            "type": "string",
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
      "PublishedProjectDictionaryVersion": {
        "type": "object",
        "required": [
          "id",
          "projectId",
          "type",
          "version",
          "status",
          "entries",
          "contentDigest",
          "publishedBy",
          "publishedAt"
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
          "type": {
            "$ref": "#/components/schemas/ProjectDictionaryType"
          },
          "version": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "status": {
            "type": "string",
            "enum": [
              "PUBLISHED",
              "RETIRED"
            ]
          },
          "entries": {
            "type": "array",
            "maxItems": 2000,
            "items": {
              "$ref": "#/components/schemas/ProjectDictionaryEntry"
            }
          },
          "contentDigest": {
            "type": "string",
            "pattern": "^[0-9a-f]{64}$"
          },
          "publishedBy": {
            "type": "string",
            "maxLength": 255
          },
          "publishedAt": {
            "type": "string",
            "format": "date-time"
          }
        },
        "additionalProperties": false
      },
      "ProjectDictionaryTypeState": {
        "type": "object",
        "required": [
          "type",
          "draft",
          "latestPublished",
          "editor",
          "evaluatorUsages"
        ],
        "properties": {
          "type": {
            "$ref": "#/components/schemas/ProjectDictionaryType"
          },
          "draft": {
            "allOf": [
              {
                "$ref": "#/components/schemas/ProjectDictionaryDraft"
              }
            ],
            "nullable": true
          },
          "latestPublished": {
            "allOf": [
              {
                "$ref": "#/components/schemas/PublishedProjectDictionaryVersion"
              }
            ],
            "nullable": true
          },
          "editor": {
            "type": "string",
            "enum": [
              "CHIPS",
              "TWO_COLUMN_TABLE"
            ]
          },
          "evaluatorUsages": {
            "type": "array",
            "items": {
              "$ref": "#/components/schemas/ProjectDictionaryEvaluatorUsage"
            }
          }
        },
        "additionalProperties": false
      },
      "ProjectDictionaryEvaluatorUsage": {
        "type": "object",
        "required": [
          "type",
          "evaluatorCode",
          "evaluatorLabel",
          "lifecycleState",
          "versionId",
          "version",
          "current",
          "production"
        ],
        "properties": {
          "type": {
            "$ref": "#/components/schemas/ProjectDictionaryType"
          },
          "evaluatorCode": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          },
          "evaluatorLabel": {
            "type": "string",
            "maxLength": 200
          },
          "lifecycleState": {
            "type": "string",
            "enum": [
              "DRAFT",
              "ACTIVE",
              "ARCHIVED"
            ]
          },
          "versionId": {
            "type": "string",
            "format": "uuid"
          },
          "version": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          },
          "current": {
            "type": "boolean"
          },
          "production": {
            "type": "boolean"
          }
        },
        "additionalProperties": false
      },
      "CreateProjectDictionaryDraftRequest": {
        "type": "object",
        "required": [
          "type",
          "baseVersionId",
          "entries"
        ],
        "properties": {
          "type": {
            "$ref": "#/components/schemas/ProjectDictionaryType"
          },
          "baseVersionId": {
            "type": "string",
            "format": "uuid",
            "nullable": true
          },
          "entries": {
            "type": "array",
            "maxItems": 2000,
            "items": {
              "$ref": "#/components/schemas/ProjectDictionaryEntry"
            }
          }
        },
        "additionalProperties": false
      },
      "UpdateProjectDictionaryDraftRequest": {
        "type": "object",
        "required": [
          "entries"
        ],
        "properties": {
          "entries": {
            "type": "array",
            "maxItems": 2000,
            "items": {
              "$ref": "#/components/schemas/ProjectDictionaryEntry"
            }
          }
        },
        "additionalProperties": false
      }
    }
  },
  "removePaths": [],
  "removeSchemas": []
};
