export const sharedDefinitions = {
  "base": {
    "openapi": "3.0.3",
    "info": {
      "title": "QA Agent Platform Push Content Offline Quality Gate API",
      "version": "3.0.0",
      "description": "Versioned Run, Row, Export, Metrics and Profile Builder HTTP contract.",
      "x-push-quality-contract-version": 1
    },
    "security": [
      {
        "sessionCookie": []
      },
      {
        "bearerAuth": []
      }
    ],
    "tags": [
      {
        "name": "Push Quality Runs"
      },
      {
        "name": "Push Quality Rows"
      },
      {
        "name": "Push Quality Exports"
      },
      {
        "name": "Push Quality Metrics"
      },
      {
        "name": "Push Quality Calendar"
      },
      {
        "name": "Push Quality Investigation"
      },
      {
        "name": "Push Quality Problem Associations"
      },
      {
        "name": "Push Quality Profile Builder"
      },
      {
        "name": "Push Quality Score Explanation"
      },
      {
        "name": "Push Quality Datasets"
      }
    ],
    "paths": {
      "/api/v1/projects/{projectId}/push-quality/datasets": {
        "get": {
          "operationId": "listPushDatasets",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "listPushDatasets",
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
                    "$ref": "#/components/schemas/PushDatasetCatalog"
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
        "post": {
          "operationId": "createPushDataset",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "createPushDataset",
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
                  "$ref": "#/components/schemas/PushDatasetCreateRequest"
                }
              }
            }
          },
          "responses": {
            "201": {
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
                    "$ref": "#/components/schemas/PushDatasetCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}": {
        "get": {
          "operationId": "getPushDataset",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDataset",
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
              "name": "revision",
              "in": "query",
              "required": false,
              "description": "Immutable temporal revision; omitted resolves the current revision.",
              "schema": {
                "type": "integer",
                "format": "int64",
                "minimum": 1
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
                    "$ref": "#/components/schemas/PushDatasetDetail"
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
          "operationId": "patchPushDataset",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "patchPushDataset",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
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
                  "$ref": "#/components/schemas/PushDatasetPatchRequest"
                }
              }
            }
          },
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
                    "$ref": "#/components/schemas/PushDatasetCommand"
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
          "operationId": "deletePushDataset",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "deletePushDataset",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/archive": {
        "post": {
          "operationId": "archivePushDataset",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "archivePushDataset",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/restore": {
        "post": {
          "operationId": "restorePushDataset",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "restorePushDataset",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions": {
        "get": {
          "operationId": "listPushDatasetRevisions",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "listPushDatasetRevisions",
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
                    "$ref": "#/components/schemas/PushDatasetRevisionHistory"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/ready-preflight": {
        "post": {
          "operationId": "preflightPushDatasetReadiness",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "preflightPushDatasetReadiness",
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
                    "$ref": "#/components/schemas/PushDatasetReadinessPreflight"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/publish": {
        "post": {
          "operationId": "publishPushDatasetReadyManifest",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "publishPushDatasetReadyManifest",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetReadyPublication"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports": {
        "post": {
          "operationId": "stagePushDatasetCsvImport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "stagePushDatasetCsvImport",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
              }
            },
            {
              "name": "Idempotency-Key",
              "in": "header",
              "required": true,
              "description": "Stable key for one staged CSV import request.",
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
              "text/csv": {
                "schema": {
                  "type": "string",
                  "format": "binary",
                  "maxLength": 10485760
                }
              }
            }
          },
          "responses": {
            "201": {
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
                    "$ref": "#/components/schemas/PushDatasetImportJob"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/commit": {
        "post": {
          "operationId": "commitPushDatasetImport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "commitPushDatasetImport",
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
              "name": "importJobId",
              "in": "path",
              "required": true,
              "description": "Project-scoped staged dataset import identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetImportJob"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}": {
        "get": {
          "operationId": "getPushDatasetImport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetImport",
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
              "name": "importJobId",
              "in": "path",
              "required": true,
              "description": "Project-scoped staged dataset import identifier.",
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
                    "$ref": "#/components/schemas/PushDatasetImportJob"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/report": {
        "get": {
          "operationId": "getPushDatasetImportReport",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetImportReport",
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
              "name": "importJobId",
              "in": "path",
              "required": true,
              "description": "Project-scoped staged dataset import identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "afterRowNumber",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 0,
                "maximum": 100000,
                "default": 0
              }
            },
            {
              "name": "limit",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "format": "int32",
                "minimum": 1,
                "maximum": 100,
                "default": 100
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
                    "$ref": "#/components/schemas/PushDatasetImportReport"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items": {
        "get": {
          "operationId": "listPushDatasetItems",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "listPushDatasetItems",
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
                    "$ref": "#/components/schemas/PushDatasetItemPage"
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
        "post": {
          "operationId": "createPushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "createPushDatasetItem",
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
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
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
                  "$ref": "#/components/schemas/PushDatasetItemCreateRequest"
                }
              }
            }
          },
          "responses": {
            "201": {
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
                    "$ref": "#/components/schemas/PushDatasetItemCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}": {
        "get": {
          "operationId": "getPushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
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
                    "$ref": "#/components/schemas/PushDatasetItem"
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
          "operationId": "patchPushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "patchPushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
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
                  "$ref": "#/components/schemas/PushDatasetItemPatchRequest"
                }
              }
            }
          },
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
                    "$ref": "#/components/schemas/PushDatasetItemCommand"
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
          "operationId": "deletePushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "deletePushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetItemCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/archive": {
        "post": {
          "operationId": "archivePushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "archivePushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetItemCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/restore": {
        "post": {
          "operationId": "restorePushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "restorePushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetItemCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/label": {
        "post": {
          "operationId": "labelPushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "labelPushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
              "schema": {
                "type": "string"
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
                    "$ref": "#/components/schemas/PushDatasetItemReviewCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/review": {
        "post": {
          "operationId": "reviewPushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "reviewPushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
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
                  "$ref": "#/components/schemas/PushDatasetReviewRequest"
                }
              }
            }
          },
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
                    "$ref": "#/components/schemas/PushDatasetItemReviewCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/adjudicate": {
        "post": {
          "operationId": "adjudicatePushDatasetItem",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "adjudicatePushDatasetItem",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "If-Match",
              "in": "header",
              "required": true,
              "description": "Strong current dataset revision precondition.",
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
                  "$ref": "#/components/schemas/PushDatasetAdjudicateRequest"
                }
              }
            }
          },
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
                    "$ref": "#/components/schemas/PushDatasetItemReviewCommand"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/diff": {
        "get": {
          "operationId": "getPushDatasetItemDiff",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetItemDiff",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "from",
              "in": "query",
              "required": true,
              "schema": {
                "type": "integer",
                "format": "int64",
                "minimum": 1
              }
            },
            {
              "name": "to",
              "in": "query",
              "required": true,
              "schema": {
                "type": "integer",
                "format": "int64",
                "minimum": 1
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
                    "$ref": "#/components/schemas/PushDatasetItemDiff"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/item-facets": {
        "get": {
          "operationId": "getPushDatasetItemFacets",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetItemFacets",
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
                    "$ref": "#/components/schemas/PushDatasetFacets"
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
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/neighbors": {
        "get": {
          "operationId": "getPushDatasetItemNeighbors",
          "tags": [
            "Push Quality Datasets"
          ],
          "summary": "getPushDatasetItemNeighbors",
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
              "name": "itemId",
              "in": "path",
              "required": true,
              "description": "Project-scoped dataset item identifier.",
              "schema": {
                "type": "string",
                "format": "uuid"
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
                    "$ref": "#/components/schemas/PushDatasetNeighbors"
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
    "components": {
      "securitySchemes": {
        "sessionCookie": {
          "type": "apiKey",
          "in": "cookie",
          "name": "QA_AGENT_SESSION"
        },
        "bearerAuth": {
          "type": "http",
          "scheme": "bearer",
          "bearerFormat": "JWT"
        }
      },
      "responses": {
        "PushQualityError": {
          "description": "Stable JSON problem response.",
          "content": {
            "application/problem+json": {
              "schema": {
                "$ref": "#/components/schemas/PushQualityProblem"
              }
            }
          }
        }
      },
      "parameters": {
        "HistoryPage": {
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
        "HistorySize": {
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
        },
        "RowsPage": {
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
        "RowsSize": {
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
      },
      "schemas": {
        "PushDatasetPurpose": {
          "type": "string",
          "enum": [
            "REGRESSION",
            "CALIBRATION",
            "HELD_OUT"
          ]
        },
        "PushDatasetLifecycle": {
          "type": "string",
          "enum": [
            "ACTIVE",
            "ARCHIVED",
            "DELETED"
          ]
        },
        "PushDatasetLabelStatus": {
          "type": "string",
          "enum": [
            "UNLABELED",
            "LABELED",
            "REVIEWED",
            "ADJUDICATED"
          ]
        },
        "PushDatasetReviewState": {
          "type": "string",
          "enum": [
            "PENDING",
            "APPROVED",
            "RETURNED",
            "CONFLICT"
          ]
        },
        "PushDatasetAdjudicationState": {
          "type": "string",
          "enum": [
            "NOT_REQUIRED",
            "PENDING",
            "RESOLVED"
          ]
        },
        "PushDatasetDecision": {
          "type": "string",
          "enum": [
            "PASS",
            "WARN",
            "REVIEW",
            "BLOCK"
          ]
        },
        "PushDatasetSourceType": {
          "type": "string",
          "enum": [
            "MANUAL",
            "CSV",
            "AUDIT_ROW_COPY",
            "API"
          ]
        },
        "PushDatasetCapability": {
          "type": "object",
          "properties": {
            "code": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            },
            "allowed": {
              "type": "boolean"
            },
            "requiredPermissions": {
              "type": "array",
              "items": {
                "type": "string",
                "pattern": "^[A-Z][A-Z0-9_]*$"
              }
            },
            "reasonCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            }
          },
          "required": [
            "code",
            "allowed",
            "requiredPermissions",
            "reasonCode"
          ],
          "additionalProperties": false
        },
        "PushDatasetCapabilities": {
          "type": "object",
          "properties": {
            "projectId": {
              "type": "string",
              "format": "uuid"
            },
            "contractVersion": {
              "type": "string",
              "enum": [
                "push-dataset-api-v2"
              ]
            },
            "readOnly": {
              "type": "boolean"
            },
            "operations": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetCapability"
              }
            }
          },
          "required": [
            "projectId",
            "contractVersion",
            "readOnly",
            "operations"
          ],
          "additionalProperties": false
        },
        "PushDatasetLinks": {
          "type": "object",
          "properties": {
            "self": {
              "type": "string"
            },
            "items": {
              "type": "string"
            },
            "revisions": {
              "type": "string"
            },
            "itemFacets": {
              "type": "string"
            },
            "readiness": {
              "type": "string"
            },
            "publish": {
              "type": "string"
            },
            "imports": {
              "type": "string"
            },
            "exports": {
              "type": "string"
            }
          },
          "required": [
            "self",
            "items",
            "revisions",
            "itemFacets",
            "readiness",
            "publish",
            "imports",
            "exports"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalogSchemaReference": {
          "type": "object",
          "properties": {
            "schemaId": {
              "type": "string",
              "minLength": 1
            },
            "version": {
              "type": "integer",
              "format": "int32",
              "minimum": 1
            },
            "fingerprint": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            }
          },
          "required": [
            "schemaId",
            "version",
            "fingerprint"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalogSubjectInputField": {
          "type": "object",
          "properties": {
            "key": {
              "type": "string",
              "pattern": "^[a-z][A-Za-z0-9]{0,119}$"
            },
            "kind": {
              "type": "string",
              "enum": [
                "TEXT",
                "TEXTAREA"
              ]
            },
            "required": {
              "type": "boolean"
            },
            "maxLength": {
              "type": "integer",
              "format": "int32",
              "minimum": 1,
              "maximum": 32768
            }
          },
          "required": [
            "key",
            "kind",
            "required",
            "maxLength"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalogSubject": {
          "type": "object",
          "properties": {
            "subjectType": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{2,95}$"
            },
            "adapterVersion": {
              "type": "integer",
              "format": "int32",
              "minimum": 1
            },
            "inputSchema": {
              "$ref": "#/components/schemas/PushDatasetCatalogSchemaReference"
            },
            "expectedOutputSchema": {
              "$ref": "#/components/schemas/PushDatasetCatalogSchemaReference"
            },
            "oracleSchema": {
              "$ref": "#/components/schemas/PushDatasetCatalogSchemaReference"
            },
            "metricSet": {
              "$ref": "#/components/schemas/PushDatasetCatalogSchemaReference"
            },
            "inputFields": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetCatalogSubjectInputField"
              }
            }
          },
          "required": [
            "subjectType",
            "adapterVersion",
            "inputSchema",
            "expectedOutputSchema",
            "oracleSchema",
            "metricSet",
            "inputFields"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalogGoldenMetadata": {
          "type": "object",
          "properties": {
            "programId": {
              "type": "string",
              "format": "uuid"
            },
            "evaluatorCode": {
              "type": "string"
            },
            "anchorEvaluatorVersionId": {
              "type": "string",
              "format": "uuid"
            },
            "anchorEvaluatorVersionNumber": {
              "type": "integer",
              "format": "int32",
              "minimum": 1
            },
            "lifecycleStage": {
              "type": "string"
            },
            "sourceCutoffAt": {
              "type": "string",
              "format": "date-time",
              "nullable": true
            },
            "sourceItemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "labeledItemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "readinessReady": {
              "type": "boolean"
            },
            "materialized": {
              "type": "boolean"
            },
            "published": {
              "type": "boolean"
            }
          },
          "required": [
            "programId",
            "evaluatorCode",
            "anchorEvaluatorVersionId",
            "anchorEvaluatorVersionNumber",
            "lifecycleStage",
            "sourceCutoffAt",
            "sourceItemCount",
            "labeledItemCount",
            "readinessReady",
            "materialized",
            "published"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalogGoldenProgressStage": {
          "type": "string",
          "enum": [
            "NOT_STARTED",
            "UNKNOWN",
            "REGISTRY",
            "AUTHORITY",
            "REFERENCES",
            "SOURCE",
            "IMPORT",
            "CORPUS",
            "ANNOTATION",
            "READINESS",
            "MATERIALIZE",
            "CONTROL",
            "DECISION",
            "MANIFEST",
            "COMPLETE"
          ]
        },
        "PushDatasetCatalogGoldenProgressStatus": {
          "type": "string",
          "enum": [
            "NOT_STARTED",
            "RUNNING",
            "FAILED",
            "CANCELLED",
            "COMPLETED",
            "COMPLETED_WITH_REJECTIONS"
          ]
        },
        "PushDatasetCatalogGoldenProgramProgress": {
          "type": "object",
          "properties": {
            "projectId": {
              "type": "string",
              "format": "uuid"
            },
            "programId": {
              "type": "string",
              "format": "uuid"
            },
            "published": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "ready": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "blocked": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "inProgress": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "total": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "allPublished": {
              "type": "boolean"
            },
            "stage": {
              "$ref": "#/components/schemas/PushDatasetCatalogGoldenProgressStage"
            },
            "runStatus": {
              "$ref": "#/components/schemas/PushDatasetCatalogGoldenProgressStatus"
            },
            "stageCompleted": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "stageRequired": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "sourceItemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "requiredSourceItemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "annotationUnitCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "reviewVoteCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "oracleCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "readinessDatasetCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "releaseCandidateCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "completedControlCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "failedControlCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "publishedRevisionCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "currentEvaluatorCode": {
              "type": "string",
              "nullable": true
            },
            "startedAt": {
              "type": "string",
              "format": "date-time"
            },
            "updatedAt": {
              "type": "string",
              "format": "date-time"
            },
            "activityFresh": {
              "type": "boolean"
            },
            "staleAfterSeconds": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "failureCode": {
              "type": "string",
              "nullable": true
            }
          },
          "required": [
            "projectId",
            "programId",
            "published",
            "ready",
            "blocked",
            "inProgress",
            "total",
            "allPublished",
            "stage",
            "runStatus",
            "stageCompleted",
            "stageRequired",
            "sourceItemCount",
            "requiredSourceItemCount",
            "annotationUnitCount",
            "reviewVoteCount",
            "oracleCount",
            "readinessDatasetCount",
            "releaseCandidateCount",
            "completedControlCount",
            "failedControlCount",
            "publishedRevisionCount",
            "currentEvaluatorCode",
            "startedAt",
            "updatedAt",
            "activityFresh",
            "staleAfterSeconds",
            "failureCode"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalogPurpose": {
          "type": "string",
          "enum": [
            "REGRESSION",
            "CALIBRATION",
            "HELD_OUT",
            "PRODUCTION_MONITORING",
            "SCREENING"
          ]
        },
        "PushDatasetCatalogEntry": {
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
            "name": {
              "type": "string",
              "minLength": 1,
              "maxLength": 160
            },
            "description": {
              "type": "string",
              "maxLength": 2000
            },
            "purpose": {
              "$ref": "#/components/schemas/PushDatasetCatalogPurpose"
            },
            "targetEvaluatorCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{1,119}$",
              "nullable": true
            },
            "anchorEvaluatorVersionId": {
              "type": "string",
              "format": "uuid",
              "nullable": true
            },
            "status": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "itemCount": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            },
            "labeledItemCount": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            },
            "createdAt": {
              "type": "string",
              "format": "date-time",
              "nullable": true
            },
            "updatedAt": {
              "type": "string",
              "format": "date-time"
            },
            "golden": {
              "$ref": "#/components/schemas/PushDatasetCatalogGoldenMetadata",
              "nullable": true
            },
            "subject": {
              "$ref": "#/components/schemas/PushDatasetCatalogSubject"
            }
          },
          "required": [
            "id",
            "projectId",
            "name",
            "description",
            "purpose",
            "targetEvaluatorCode",
            "anchorEvaluatorVersionId",
            "status",
            "revision",
            "itemCount",
            "labeledItemCount",
            "createdAt",
            "updatedAt",
            "golden",
            "subject"
          ],
          "additionalProperties": false
        },
        "PushDatasetCatalog": {
          "type": "object",
          "properties": {
            "projectId": {
              "type": "string",
              "format": "uuid"
            },
            "datasets": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetCatalogEntry"
              }
            },
            "goldenProgramProgress": {
              "$ref": "#/components/schemas/PushDatasetCatalogGoldenProgramProgress",
              "nullable": true
            }
          },
          "required": [
            "projectId",
            "datasets",
            "goldenProgramProgress"
          ],
          "additionalProperties": false
        },
        "PushDatasetSchemaReference": {
          "type": "object",
          "properties": {
            "id": {
              "type": "string",
              "minLength": 1
            },
            "version": {
              "type": "integer",
              "format": "int32",
              "minimum": 1
            },
            "fingerprint": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            }
          },
          "required": [
            "id",
            "version",
            "fingerprint"
          ],
          "additionalProperties": false
        },
        "PushDatasetSubject": {
          "type": "object",
          "properties": {
            "subjectType": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            },
            "adapterVersion": {
              "type": "integer",
              "format": "int32",
              "minimum": 1
            },
            "inputSchema": {
              "$ref": "#/components/schemas/PushDatasetSchemaReference"
            },
            "expectedOutputSchema": {
              "$ref": "#/components/schemas/PushDatasetSchemaReference"
            },
            "oracleSchema": {
              "$ref": "#/components/schemas/PushDatasetSchemaReference"
            },
            "metricSet": {
              "$ref": "#/components/schemas/PushDatasetSchemaReference"
            }
          },
          "required": [
            "subjectType",
            "adapterVersion",
            "inputSchema",
            "expectedOutputSchema",
            "oracleSchema",
            "metricSet"
          ],
          "additionalProperties": false
        },
        "PushDatasetDetail": {
          "type": "object",
          "properties": {
            "projectId": {
              "type": "string",
              "format": "uuid"
            },
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "datasetKey": {
              "type": "string",
              "minLength": 1
            },
            "name": {
              "type": "string",
              "minLength": 1,
              "maxLength": 160
            },
            "description": {
              "type": "string",
              "maxLength": 2000
            },
            "purpose": {
              "$ref": "#/components/schemas/PushDatasetPurpose"
            },
            "targetEvaluatorCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{1,119}$",
              "nullable": true
            },
            "anchorEvaluatorVersionId": {
              "type": "string",
              "format": "uuid",
              "nullable": true
            },
            "status": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            },
            "lifecycle": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            },
            "historical": {
              "type": "boolean"
            },
            "subject": {
              "$ref": "#/components/schemas/PushDatasetSubject"
            },
            "links": {
              "$ref": "#/components/schemas/PushDatasetLinks"
            },
            "capabilities": {
              "$ref": "#/components/schemas/PushDatasetCapabilities"
            }
          },
          "required": [
            "projectId",
            "datasetId",
            "revision",
            "datasetKey",
            "name",
            "description",
            "purpose",
            "targetEvaluatorCode",
            "anchorEvaluatorVersionId",
            "status",
            "lifecycle",
            "historical",
            "subject",
            "links",
            "capabilities"
          ],
          "additionalProperties": false
        },
        "PushDatasetCommand": {
          "type": "object",
          "properties": {
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "lifecycle": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            }
          },
          "required": [
            "datasetId",
            "revision",
            "lifecycle"
          ],
          "additionalProperties": false
        },
        "PushDatasetImportStatus": {
          "type": "string",
          "enum": [
            "PENDING",
            "STAGING",
            "VALIDATING",
            "READY_TO_COMMIT",
            "COMMITTING",
            "COMPLETED",
            "FAILED",
            "CANCELLED"
          ]
        },
        "PushDatasetImportLinks": {
          "type": "object",
          "properties": {
            "self": {
              "type": "string"
            },
            "report": {
              "type": "string"
            },
            "commit": {
              "type": "string"
            }
          },
          "required": [
            "self",
            "report",
            "commit"
          ],
          "additionalProperties": false
        },
        "PushDatasetImportJob": {
          "type": "object",
          "properties": {
            "importJobId": {
              "type": "string",
              "format": "uuid"
            },
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "baseRevision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "committedRevision": {
              "type": "integer",
              "format": "int64",
              "minimum": 2,
              "nullable": true
            },
            "status": {
              "$ref": "#/components/schemas/PushDatasetImportStatus"
            },
            "sourceSizeBytes": {
              "type": "integer",
              "format": "int64",
              "minimum": 1,
              "maximum": 10485760
            },
            "sourceSha256": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "stagedRowCount": {
              "type": "integer",
              "format": "int64",
              "minimum": 0,
              "maximum": 100000
            },
            "validRowCount": {
              "type": "integer",
              "format": "int64",
              "minimum": 0,
              "maximum": 100000
            },
            "invalidRowCount": {
              "type": "integer",
              "format": "int64",
              "minimum": 0,
              "maximum": 100000
            },
            "failureCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{2,119}$",
              "nullable": true
            },
            "failureReportSha256": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$",
              "nullable": true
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
            "links": {
              "$ref": "#/components/schemas/PushDatasetImportLinks"
            }
          },
          "required": [
            "importJobId",
            "datasetId",
            "baseRevision",
            "committedRevision",
            "status",
            "sourceSizeBytes",
            "sourceSha256",
            "stagedRowCount",
            "validRowCount",
            "invalidRowCount",
            "failureCode",
            "failureReportSha256",
            "createdAt",
            "completedAt",
            "links"
          ],
          "additionalProperties": false
        },
        "PushDatasetImportFailure": {
          "type": "object",
          "properties": {
            "sourceRowNumber": {
              "type": "integer",
              "format": "int32",
              "minimum": 1,
              "maximum": 100000
            },
            "failureCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{2,119}$"
            },
            "failurePath": {
              "type": "string",
              "pattern": "^[A-Za-z][A-Za-z0-9_.\\[\\]-]{0,239}$"
            }
          },
          "required": [
            "sourceRowNumber",
            "failureCode",
            "failurePath"
          ],
          "additionalProperties": false
        },
        "PushDatasetImportReport": {
          "type": "object",
          "properties": {
            "importJobId": {
              "type": "string",
              "format": "uuid"
            },
            "reportSha256": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "failures": {
              "type": "array",
              "maxItems": 100,
              "items": {
                "$ref": "#/components/schemas/PushDatasetImportFailure"
              }
            },
            "nextAfterRowNumber": {
              "type": "integer",
              "format": "int32",
              "minimum": 1,
              "maximum": 100000,
              "nullable": true
            }
          },
          "required": [
            "importJobId",
            "reportSha256",
            "failures",
            "nextAfterRowNumber"
          ],
          "additionalProperties": false
        },
        "PushDatasetExportFormat": {
          "type": "string",
          "enum": [
            "CSV",
            "JSON"
          ]
        },
        "PushDatasetExportOracleProfile": {
          "type": "string",
          "enum": [
            "REDACTED",
            "PRIVILEGED"
          ]
        },
        "PushDatasetExportStatus": {
          "type": "string",
          "enum": [
            "PENDING",
            "RUNNING",
            "COMPLETED",
            "FAILED",
            "CANCELLED"
          ]
        },
        "PushDatasetExportLinks": {
          "type": "object",
          "properties": {
            "self": {
              "type": "string"
            },
            "download": {
              "type": "string"
            }
          },
          "required": [
            "self",
            "download"
          ],
          "additionalProperties": false
        },
        "PushDatasetExportJob": {
          "type": "object",
          "properties": {
            "exportJobId": {
              "type": "string",
              "format": "uuid"
            },
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "resolvedRevision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "format": {
              "$ref": "#/components/schemas/PushDatasetExportFormat"
            },
            "oracleProfile": {
              "$ref": "#/components/schemas/PushDatasetExportOracleProfile"
            },
            "queryFingerprint": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "status": {
              "$ref": "#/components/schemas/PushDatasetExportStatus"
            },
            "exportedRowCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0,
              "maximum": 100000,
              "nullable": true
            },
            "artifactSha256": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$",
              "nullable": true
            },
            "artifactSizeBytes": {
              "type": "integer",
              "format": "int64",
              "minimum": 1,
              "nullable": true
            },
            "manifestSha256": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$",
              "nullable": true
            },
            "failureCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{2,119}$",
              "nullable": true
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
            "links": {
              "$ref": "#/components/schemas/PushDatasetExportLinks"
            }
          },
          "required": [
            "exportJobId",
            "datasetId",
            "resolvedRevision",
            "format",
            "oracleProfile",
            "queryFingerprint",
            "status",
            "exportedRowCount",
            "artifactSha256",
            "artifactSizeBytes",
            "manifestSha256",
            "failureCode",
            "createdAt",
            "completedAt",
            "expiresAt",
            "links"
          ],
          "additionalProperties": false
        },
        "PushDatasetItemCommand": {
          "type": "object",
          "properties": {
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "itemId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "lifecycle": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            }
          },
          "required": [
            "datasetId",
            "itemId",
            "revision",
            "lifecycle"
          ],
          "additionalProperties": false
        },
        "PushDatasetItemReviewCommand": {
          "type": "object",
          "properties": {
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "itemId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "labelStatus": {
              "$ref": "#/components/schemas/PushDatasetLabelStatus"
            },
            "reviewState": {
              "$ref": "#/components/schemas/PushDatasetReviewState"
            },
            "adjudicationState": {
              "$ref": "#/components/schemas/PushDatasetAdjudicationState"
            }
          },
          "required": [
            "datasetId",
            "itemId",
            "revision",
            "labelStatus",
            "reviewState",
            "adjudicationState"
          ],
          "additionalProperties": false
        },
        "PushDatasetRevision": {
          "type": "object",
          "properties": {
            "descriptorVersionId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "validFromRevision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "validToRevision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1,
              "nullable": true
            },
            "status": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            },
            "changeType": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            },
            "createdAt": {
              "type": "string",
              "format": "date-time"
            }
          },
          "required": [
            "descriptorVersionId",
            "revision",
            "validFromRevision",
            "validToRevision",
            "status",
            "changeType",
            "createdAt"
          ],
          "additionalProperties": false
        },
        "PushDatasetRevisionHistory": {
          "type": "object",
          "properties": {
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "currentRevision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "revisions": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetRevision"
              }
            }
          },
          "required": [
            "datasetId",
            "currentRevision",
            "revisions"
          ],
          "additionalProperties": false
        },
        "PushDatasetInput": {
          "type": "object",
          "properties": {
            "title": {
              "type": "string",
              "minLength": 1,
              "maxLength": 32768
            },
            "body": {
              "type": "string",
              "minLength": 1,
              "maxLength": 32768
            },
            "insightTitle": {
              "type": "string",
              "maxLength": 32768
            },
            "insightDescription": {
              "type": "string",
              "maxLength": 32768
            }
          },
          "required": [
            "title",
            "body"
          ],
          "additionalProperties": false
        },
        "PushDatasetExpectedScore": {
          "type": "object",
          "properties": {
            "min": {
              "type": "number",
              "format": "double",
              "minimum": 0,
              "maximum": 1
            },
            "max": {
              "type": "number",
              "format": "double",
              "minimum": 0,
              "maximum": 1
            }
          },
          "additionalProperties": false
        },
        "PushDatasetEvaluatorExpectation": {
          "type": "object",
          "properties": {
            "evaluatorCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
            },
            "expectedDecision": {
              "$ref": "#/components/schemas/PushDatasetDecision"
            },
            "expectedScore": {
              "$ref": "#/components/schemas/PushDatasetExpectedScore",
              "nullable": true
            },
            "expectedFindingCodes": {
              "type": "array",
              "minItems": 0,
              "maxItems": 120,
              "uniqueItems": true,
              "items": {
                "type": "string",
                "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
              }
            },
            "rationale": {
              "type": "string",
              "minLength": 1,
              "maxLength": 2000
            }
          },
          "required": [
            "evaluatorCode",
            "expectedDecision",
            "expectedFindingCodes"
          ],
          "additionalProperties": false
        },
        "PushDatasetExpectedResult": {
          "type": "object",
          "properties": {
            "overallVerdict": {
              "$ref": "#/components/schemas/PushDatasetDecision"
            },
            "evaluatorExpectations": {
              "type": "array",
              "minItems": 0,
              "maxItems": 1,
              "items": {
                "$ref": "#/components/schemas/PushDatasetEvaluatorExpectation"
              }
            }
          },
          "required": [
            "overallVerdict",
            "evaluatorExpectations"
          ],
          "additionalProperties": false
        },
        "PushDatasetItem": {
          "type": "object",
          "properties": {
            "itemId": {
              "type": "string",
              "format": "uuid"
            },
            "itemVersionId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "itemKey": {
              "type": "string",
              "minLength": 1
            },
            "input": {
              "$ref": "#/components/schemas/PushDatasetInput"
            },
            "expectedResult": {
              "$ref": "#/components/schemas/PushDatasetExpectedResult",
              "nullable": true
            },
            "expectedResultVisible": {
              "type": "boolean"
            },
            "slices": {
              "type": "array",
              "items": {
                "type": "string",
                "minLength": 1,
                "maxLength": 120
              }
            },
            "labelStatus": {
              "$ref": "#/components/schemas/PushDatasetLabelStatus"
            },
            "reviewState": {
              "$ref": "#/components/schemas/PushDatasetReviewState"
            },
            "adjudicationState": {
              "$ref": "#/components/schemas/PushDatasetAdjudicationState"
            },
            "lifecycle": {
              "$ref": "#/components/schemas/PushDatasetLifecycle"
            },
            "sourceType": {
              "$ref": "#/components/schemas/PushDatasetSourceType"
            },
            "updatedAt": {
              "type": "string",
              "format": "date-time"
            }
          },
          "required": [
            "itemId",
            "itemVersionId",
            "revision",
            "itemKey",
            "input",
            "expectedResult",
            "expectedResultVisible",
            "slices",
            "labelStatus",
            "reviewState",
            "adjudicationState",
            "lifecycle",
            "sourceType",
            "updatedAt"
          ],
          "additionalProperties": false
        },
        "PushDatasetItemPage": {
          "type": "object",
          "properties": {
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "queryFingerprint": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "items": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetItem"
              }
            },
            "totalCount": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            },
            "hasMore": {
              "type": "boolean"
            },
            "nextCursor": {
              "type": "string",
              "maxLength": 1024,
              "nullable": true
            },
            "offset": {
              "type": "integer",
              "format": "int64",
              "minimum": 0,
              "nullable": true
            }
          },
          "required": [
            "revision",
            "queryFingerprint",
            "items",
            "totalCount",
            "hasMore",
            "nextCursor",
            "offset"
          ],
          "additionalProperties": false
        },
        "PushDatasetItemDiff": {
          "type": "object",
          "properties": {
            "from": {
              "$ref": "#/components/schemas/PushDatasetItem"
            },
            "to": {
              "$ref": "#/components/schemas/PushDatasetItem"
            },
            "changedFields": {
              "type": "array",
              "uniqueItems": true,
              "items": {
                "type": "string",
                "enum": [
                  "INPUT",
                  "ORACLE",
                  "SLICES",
                  "LABEL_STATUS",
                  "REVIEW_STATE",
                  "ADJUDICATION_STATE",
                  "LIFECYCLE",
                  "SOURCE_TYPE"
                ]
              }
            }
          },
          "required": [
            "from",
            "to",
            "changedFields"
          ],
          "additionalProperties": false
        },
        "PushDatasetFacetCount": {
          "type": "object",
          "properties": {
            "key": {
              "type": "string",
              "minLength": 1
            },
            "count": {
              "type": "integer",
              "format": "int64",
              "minimum": 0
            }
          },
          "required": [
            "key",
            "count"
          ],
          "additionalProperties": false
        },
        "PushDatasetFacetValues": {
          "type": "object",
          "properties": {
            "facet": {
              "type": "string",
              "enum": [
                "LIFECYCLE",
                "LABEL_STATUS",
                "SOURCE_TYPE",
                "SLICE",
                "EXPECTED_VERDICT",
                "EVALUATOR_CODE"
              ]
            },
            "values": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetFacetCount"
              }
            }
          },
          "required": [
            "facet",
            "values"
          ],
          "additionalProperties": false
        },
        "PushDatasetFacets": {
          "type": "object",
          "properties": {
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "queryFingerprint": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "values": {
              "type": "array",
              "items": {
                "$ref": "#/components/schemas/PushDatasetFacetValues"
              }
            }
          },
          "required": [
            "revision",
            "queryFingerprint",
            "values"
          ],
          "additionalProperties": false
        },
        "PushDatasetNeighbors": {
          "type": "object",
          "properties": {
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "queryFingerprint": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "previousItemId": {
              "type": "string",
              "format": "uuid",
              "nullable": true
            },
            "nextItemId": {
              "type": "string",
              "format": "uuid",
              "nullable": true
            }
          },
          "required": [
            "revision",
            "queryFingerprint",
            "previousItemId",
            "nextItemId"
          ],
          "additionalProperties": false
        },
        "PushDatasetReadinessGap": {
          "type": "object",
          "properties": {
            "itemId": {
              "type": "string",
              "format": "uuid",
              "nullable": true
            },
            "reasonCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            },
            "sliceId": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$",
              "nullable": true
            },
            "requiredCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "actualCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            }
          },
          "required": [
            "itemId",
            "reasonCode",
            "sliceId",
            "requiredCount",
            "actualCount"
          ],
          "additionalProperties": false
        },
        "PushDatasetReadinessPreflight": {
          "type": "object",
          "properties": {
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "ready": {
              "type": "boolean"
            },
            "activeItemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "finalItemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            },
            "reviewPolicyVersion": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            },
            "coveragePolicyVersion": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_:-]*$"
            },
            "gaps": {
              "type": "array",
              "maxItems": 100,
              "items": {
                "$ref": "#/components/schemas/PushDatasetReadinessGap"
              }
            }
          },
          "required": [
            "datasetId",
            "revision",
            "ready",
            "activeItemCount",
            "finalItemCount",
            "reviewPolicyVersion",
            "coveragePolicyVersion",
            "gaps"
          ],
          "additionalProperties": false
        },
        "PushDatasetReadyPublication": {
          "type": "object",
          "properties": {
            "datasetId": {
              "type": "string",
              "format": "uuid"
            },
            "manifestId": {
              "type": "string",
              "format": "uuid"
            },
            "revision": {
              "type": "integer",
              "format": "int64",
              "minimum": 1
            },
            "manifestSha256": {
              "type": "string",
              "pattern": "^[0-9a-f]{64}$"
            },
            "itemCount": {
              "type": "integer",
              "format": "int32",
              "minimum": 0
            }
          },
          "required": [
            "datasetId",
            "manifestId",
            "revision",
            "manifestSha256",
            "itemCount"
          ],
          "additionalProperties": false
        },
        "PushDatasetCreateRequest": {
          "type": "object",
          "properties": {
            "name": {
              "type": "string",
              "minLength": 1,
              "maxLength": 160
            },
            "description": {
              "type": "string",
              "maxLength": 2000
            },
            "purpose": {
              "$ref": "#/components/schemas/PushDatasetPurpose"
            },
            "targetEvaluatorCode": {
              "type": "string",
              "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
            },
            "anchorEvaluatorVersionId": {
              "type": "string",
              "format": "uuid"
            }
          },
          "required": [
            "name",
            "purpose"
          ],
          "additionalProperties": false
        },
        "PushDatasetPatchRequest": {
          "type": "object",
          "properties": {
            "name": {
              "type": "string",
              "minLength": 1,
              "maxLength": 160
            },
            "description": {
              "type": "string",
              "maxLength": 2000
            }
          },
          "additionalProperties": false
        },
        "PushDatasetItemCreateRequest": {
          "type": "object",
          "properties": {
            "input": {
              "$ref": "#/components/schemas/PushDatasetInput"
            },
            "expectedResult": {
              "$ref": "#/components/schemas/PushDatasetExpectedResult"
            },
            "initialLabelStatus": {
              "type": "string",
              "enum": [
                "UNLABELED",
                "LABELED"
              ]
            }
          },
          "required": [
            "input",
            "expectedResult"
          ],
          "additionalProperties": false
        },
        "PushDatasetItemPatchRequest": {
          "type": "object",
          "properties": {
            "input": {
              "type": "object",
              "properties": {
                "title": {
                  "type": "string",
                  "minLength": 1,
                  "maxLength": 32768
                },
                "body": {
                  "type": "string",
                  "minLength": 1,
                  "maxLength": 32768
                },
                "insightTitle": {
                  "type": "string",
                  "minLength": 1,
                  "maxLength": 32768
                },
                "insightDescription": {
                  "type": "string",
                  "minLength": 1,
                  "maxLength": 32768
                }
              },
              "additionalProperties": false
            },
            "expectedResult": {
              "type": "object",
              "properties": {
                "overallVerdict": {
                  "$ref": "#/components/schemas/PushDatasetDecision"
                },
                "evaluatorExpectations": {
                  "type": "array",
                  "maxItems": 1,
                  "items": {
                    "type": "object",
                    "properties": {
                      "evaluatorCode": {
                        "type": "string",
                        "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
                      },
                      "expectedDecision": {
                        "$ref": "#/components/schemas/PushDatasetDecision"
                      },
                      "expectedScore": {
                        "type": "object",
                        "properties": {
                          "min": {
                            "type": "number",
                            "format": "double",
                            "minimum": 0,
                            "maximum": 1
                          },
                          "max": {
                            "type": "number",
                            "format": "double",
                            "minimum": 0,
                            "maximum": 1
                          }
                        },
                        "additionalProperties": false
                      },
                      "expectedFindingCodes": {
                        "type": "array",
                        "maxItems": 120,
                        "uniqueItems": true,
                        "items": {
                          "type": "string",
                          "pattern": "^[A-Z][A-Z0-9_]{0,119}$"
                        }
                      },
                      "rationale": {
                        "type": "string",
                        "minLength": 1,
                        "maxLength": 2000
                      }
                    },
                    "additionalProperties": false
                  }
                }
              },
              "additionalProperties": false
            }
          },
          "additionalProperties": false
        },
        "PushDatasetReviewRequest": {
          "type": "object",
          "properties": {
            "decision": {
              "type": "string",
              "enum": [
                "APPROVE",
                "RETURN",
                "CONFLICT"
              ]
            },
            "reasonCode": {
              "type": "string",
              "minLength": 1,
              "maxLength": 120
            }
          },
          "required": [
            "decision",
            "reasonCode"
          ],
          "additionalProperties": false
        },
        "PushDatasetAdjudicateRequest": {
          "type": "object",
          "properties": {
            "reasonCode": {
              "type": "string",
              "minLength": 1,
              "maxLength": 120
            }
          },
          "required": [
            "reasonCode"
          ],
          "additionalProperties": false
        },
        "PushRunStatus": {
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
        "PushProjectOption": {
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
        "PushEvaluationProfile": {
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
        }
      }
    }
  },
  "audit": {
    "openapi": "3.0.3",
    "info": {
      "title": "QA Agent Platform Push Quality Audit API",
      "version": "1.0.0",
      "description": "Typed global configurable evaluator catalog with immutable version chains, project dictionaries, immutable profile publication and version history. Version-isolated audit run, row, score and LLM trace resources are included.",
      "x-push-quality-contract-version": 1
    },
    "security": [
      {
        "sessionCookie": []
      },
      {
        "bearerAuth": []
      }
    ],
    "tags": [
      {
        "name": "Push Quality Runs V1"
      },
      {
        "name": "Push Quality Rows V1"
      },
      {
        "name": "Push Quality Score Explanation V1"
      },
      {
        "name": "Push Quality Exports V1"
      },
      {
        "name": "Push Quality Metrics V1"
      },
      {
        "name": "Push Evaluator Library"
      },
      {
        "name": "Push Evaluator Global Catalog"
      },
      {
        "name": "Push Evaluator Review Feedback"
      },
      {
        "name": "Push Quality Project Dictionaries"
      }
    ],
    "paths": {
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}/input-items": {
        "get": {
          "operationId": "listPushEvaluatorMappingSourceItems",
          "tags": [
            "Push Evaluator Library"
          ],
          "parameters": [
            {
              "$ref": "#/components/parameters/ProjectId"
            },
            {
              "name": "datasetId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "revisionId",
              "in": "path",
              "required": true,
              "schema": {
                "type": "string",
                "format": "uuid"
              }
            },
            {
              "name": "afterOrdinal",
              "in": "query",
              "required": false,
              "schema": {
                "type": "integer",
                "minimum": 0,
                "maximum": 2147483646,
                "default": 0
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
                    "$ref": "#/components/schemas/PushEvaluatorMappingSourceItemsV1"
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
          "description": "No-store, metadata-only selector for one exact immutable REGRESSION/CALIBRATION revision. Requires project access and PUSH_QUALITY_PROFILE_READ on every request. Exclusive ordinal cursor and bounded page with nullable next cursor. Returns item UUID, ordinal and item revision only; never reads input snapshots, mutable rows, oracle, encrypted artifacts, predictions or provider data. Source purpose is rechecked against the current dataset; no current revision fallback."
        }
      }
    },
    "schemas": {},
    "components": {
      "responses": {
        "PushQualityError": {
          "description": "Typed request, authorization, scope, idempotency or concurrency failure.",
          "content": {
            "application/problem+json": {
              "schema": {
                "$ref": "#/components/schemas/Problem"
              }
            }
          }
        },
        "ProjectDictionaryDraftOk": {
          "description": "Current mutable project reference draft.",
          "headers": {
            "ETag": {
              "schema": {
                "type": "string"
              }
            },
            "Cache-Control": {
              "schema": {
                "type": "string",
                "enum": [
                  "no-store"
                ]
              }
            }
          },
          "content": {
            "application/json": {
              "schema": {
                "$ref": "#/components/schemas/ProjectDictionaryDraft"
              }
            }
          }
        },
        "ProjectDictionaryDraftCreated": {
          "description": "Project reference draft created or replayed idempotently.",
          "headers": {
            "Location": {
              "schema": {
                "type": "string",
                "format": "uri-reference"
              }
            },
            "ETag": {
              "schema": {
                "type": "string"
              }
            },
            "Cache-Control": {
              "schema": {
                "type": "string",
                "enum": [
                  "no-store"
                ]
              }
            }
          },
          "content": {
            "application/json": {
              "schema": {
                "$ref": "#/components/schemas/ProjectDictionaryDraft"
              }
            }
          }
        },
        "ProjectDictionaryVersionCreated": {
          "description": "Immutable project reference version created or replayed idempotently.",
          "headers": {
            "Location": {
              "schema": {
                "type": "string",
                "format": "uri-reference"
              }
            },
            "Cache-Control": {
              "schema": {
                "type": "string",
                "enum": [
                  "no-store"
                ]
              }
            }
          },
          "content": {
            "application/json": {
              "schema": {
                "$ref": "#/components/schemas/PublishedProjectDictionaryVersion"
              }
            }
          }
        },
        "PushProfileDraftOk": {
          "description": "Current exact profile-v1 draft representation.",
          "headers": {
            "ETag": {
              "schema": {
                "type": "string"
              }
            },
            "Cache-Control": {
              "schema": {
                "type": "string",
                "enum": [
                  "no-store"
                ]
              }
            }
          },
          "content": {
            "application/json": {
              "schema": {
                "$ref": "#/components/schemas/PushProfileDraft"
              }
            }
          }
        },
        "PushProfileDraftCreated": {
          "description": "Recommended profile-v1 draft created or replayed idempotently.",
          "headers": {
            "Location": {
              "schema": {
                "type": "string",
                "format": "uri-reference"
              }
            },
            "ETag": {
              "schema": {
                "type": "string"
              }
            },
            "Cache-Control": {
              "schema": {
                "type": "string",
                "enum": [
                  "no-store"
                ]
              }
            }
          },
          "content": {
            "application/json": {
              "schema": {
                "$ref": "#/components/schemas/PushProfileDraft"
              }
            }
          }
        },
        "PushProfileVersionOk": {
          "description": "Immutable profile-v1 version after a lifecycle command or exact idempotent replay.",
          "headers": {
            "Cache-Control": {
              "schema": {
                "type": "string",
                "enum": [
                  "no-store"
                ]
              }
            }
          },
          "content": {
            "application/json": {
              "schema": {
                "$ref": "#/components/schemas/PushProfileVersion"
              }
            }
          }
        }
      },
      "parameters": {
        "ProjectId": {
          "name": "projectId",
          "in": "path",
          "required": true,
          "description": "Project identifier used by the existing project-scope authorizer.",
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "DraftId": {
          "name": "draftId",
          "in": "path",
          "required": true,
          "description": "Project-scoped profile-v1 draft identifier.",
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "IfMatch": {
          "name": "If-Match",
          "in": "header",
          "required": true,
          "description": "Strong draft revision ETag returned by this v1 API.",
          "schema": {
            "type": "string",
            "example": "\"push-profile-v1-draft-1\""
          }
        },
        "IdempotencyKey": {
          "name": "Idempotency-Key",
          "in": "header",
          "required": true,
          "description": "Opaque key, 8 to 200 characters; only its SHA-256 digest is stored.",
          "schema": {
            "type": "string",
            "minLength": 8,
            "maxLength": 200
          }
        },
        "FamilyId": {
          "name": "familyId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "ProfileVersion": {
          "name": "version",
          "in": "path",
          "required": true,
          "schema": {
            "type": "integer",
            "format": "int32",
            "minimum": 1
          }
        },
        "FamilyLimit": {
          "name": "limit",
          "in": "query",
          "required": false,
          "schema": {
            "type": "integer",
            "minimum": 1,
            "maximum": 200,
            "default": 200
          }
        },
        "VersionLimit": {
          "name": "limit",
          "in": "query",
          "required": false,
          "schema": {
            "type": "integer",
            "minimum": 1,
            "maximum": 200,
            "default": 25
          }
        },
        "Offset": {
          "name": "offset",
          "in": "query",
          "required": false,
          "schema": {
            "type": "integer",
            "minimum": 0,
            "default": 0
          }
        },
        "ReferenceDraftId": {
          "name": "draftId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "ReferenceIfMatch": {
          "name": "If-Match",
          "in": "header",
          "required": true,
          "schema": {
            "type": "string",
            "example": "\"push-project-dictionary-draft-1\""
          }
        },
        "ProjectReferenceType": {
          "name": "type",
          "in": "path",
          "required": true,
          "schema": {
            "$ref": "#/components/schemas/ProjectDictionaryType"
          }
        },
        "ReferenceVersionId": {
          "name": "versionId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "RunId": {
          "name": "runId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "RowId": {
          "name": "rowId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "RowEvaluationId": {
          "name": "rowEvaluationId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "StageAttemptId": {
          "name": "stageAttemptId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "ExportId": {
          "name": "exportId",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "format": "uuid"
          }
        },
        "EvaluatorCode": {
          "name": "evaluatorCode",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "pattern": "^[A-Z][A-Z0-9_]{1,119}$"
          }
        },
        "EvaluatorPolicyVersion": {
          "name": "policyVersion",
          "in": "path",
          "required": true,
          "schema": {
            "type": "string",
            "minLength": 1,
            "maxLength": 160
          }
        }
      },
      "securitySchemes": {
        "sessionCookie": {
          "type": "apiKey",
          "in": "cookie",
          "name": "SESSION"
        }
      }
    },
    "removals": {
      "paths": [
        "/api/v1/projects/{projectId}/push-quality/datasets",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/archive",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/restore",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/ready-preflight",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/publish",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/commit",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/report",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/archive",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/restore",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/label",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/review",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/adjudicate",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/diff",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/item-facets",
        "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/neighbors"
      ],
      "schemas": [
        "PushDatasetPurpose",
        "PushDatasetLifecycle",
        "PushDatasetLabelStatus",
        "PushDatasetReviewState",
        "PushDatasetAdjudicationState",
        "PushDatasetDecision",
        "PushDatasetSourceType",
        "PushDatasetCapability",
        "PushDatasetCapabilities",
        "PushDatasetLinks",
        "PushDatasetCatalogSchemaReference",
        "PushDatasetCatalogSubjectInputField",
        "PushDatasetCatalogSubject",
        "PushDatasetCatalogGoldenMetadata",
        "PushDatasetCatalogGoldenProgressStage",
        "PushDatasetCatalogGoldenProgressStatus",
        "PushDatasetCatalogGoldenProgramProgress",
        "PushDatasetCatalogPurpose",
        "PushDatasetCatalogEntry",
        "PushDatasetCatalog",
        "PushDatasetSchemaReference",
        "PushDatasetSubject",
        "PushDatasetDetail",
        "PushDatasetCommand",
        "PushDatasetImportStatus",
        "PushDatasetImportLinks",
        "PushDatasetImportJob",
        "PushDatasetImportFailure",
        "PushDatasetImportReport",
        "PushDatasetExportFormat",
        "PushDatasetExportOracleProfile",
        "PushDatasetExportStatus",
        "PushDatasetExportLinks",
        "PushDatasetExportJob",
        "PushDatasetItemCommand",
        "PushDatasetItemReviewCommand",
        "PushDatasetRevision",
        "PushDatasetRevisionHistory",
        "PushDatasetInput",
        "PushDatasetExpectedScore",
        "PushDatasetEvaluatorExpectation",
        "PushDatasetExpectedResult",
        "PushDatasetItem",
        "PushDatasetItemPage",
        "PushDatasetItemDiff",
        "PushDatasetFacetCount",
        "PushDatasetFacetValues",
        "PushDatasetFacets",
        "PushDatasetNeighbors",
        "PushDatasetReadinessGap",
        "PushDatasetReadinessPreflight",
        "PushDatasetReadyPublication",
        "PushDatasetCreateRequest",
        "PushDatasetPatchRequest",
        "PushDatasetItemCreateRequest",
        "PushDatasetItemPatchRequest",
        "PushDatasetReviewRequest",
        "PushDatasetAdjudicateRequest",
        "PushRunStatus",
        "PushProjectOption",
        "PushEvaluationProfile"
      ],
      "responses": [],
      "parameters": [
        "HistoryPage",
        "HistorySize",
        "RowsPage",
        "RowsSize"
      ],
      "securitySchemes": []
    }
  },
  "baseOrder": {
    "paths": [
      "/api/v1/push-quality/projects",
      "/api/v1/projects/{projectId}/push-evaluations",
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
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/audits",
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}",
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/publish",
      "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/publish-exact-successor-and-make-default",
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/make-default",
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/versions/{version}/retire",
      "/api/v1/push-evaluations/{runId}/start",
      "/api/v1/push-evaluations/{runId}",
      "/api/v1/push-evaluations/{runId}/preview",
      "/api/v1/push-evaluations/{runId}/source",
      "/api/v1/push-evaluations/{runId}/cancel",
      "/api/v1/push-evaluations/{runId}/pause",
      "/api/v1/push-evaluations/{runId}/resume",
      "/api/v1/push-evaluations/{runId}/rescore",
      "/api/v1/push-evaluations/{runId}/retry",
      "/api/v1/push-evaluations/{runId}/score-explanation",
      "/api/v1/push-evaluations/{runId}/rows",
      "/api/v1/push-evaluations/{runId}/evaluator-results/summary",
      "/api/v1/push-evaluations/{runId}/evaluator-results/triage-matrix",
      "/api/v1/projects/{projectId}/push-evaluations/calendar",
      "/api/v1/projects/{projectId}/push-evaluations/investigation",
      "/api/v1/projects/{projectId}/push-evaluations/investigation/selections/{selectionId}/rows",
      "/api/v1/projects/{projectId}/push-evaluations/problem-associations",
      "/api/v1/projects/{projectId}/push-evaluations/problem-associations/pairs/{leftEvaluatorCode}/{rightEvaluatorCode}/occurrences",
      "/api/v1/push-evaluations/{runId}/evaluator-results/rows",
      "/api/v1/push-evaluations/{runId}/evaluator-results/{evaluatorCode}/rows",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/corrected-runs",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/cancel",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review",
      "/api/v1/push-evaluations/{runId}/dashboard",
      "/api/v1/projects/{projectId}/push-evaluations/trends",
      "/api/v1/projects/{projectId}/push-evaluations/compare",
      "/api/v1/push-evaluations/{runId}/export",
      "/api/v1/push-evaluations/{runId}/export/summary",
      "/api/v1/push-evaluations/{runId}/exports",
      "/api/v1/push-evaluations/{runId}/exports/{exportId}",
      "/api/v1/push-evaluations/{runId}/exports/{exportId}/download",
      "/api/v1/projects/{projectId}/push-quality/datasets",
      "/api/v1/projects/{projectId}/push-quality/dataset-capabilities",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/archive",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/restore",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/ready-preflight",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/publish",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/commit",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/report",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}/download",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/archive",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/restore",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/label",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/review",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/adjudicate",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/diff",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/item-facets",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}/neighbors"
    ],
    "schemas": [
      "PushDatasetPurpose",
      "PushDatasetLifecycle",
      "PushDatasetLabelStatus",
      "PushDatasetReviewState",
      "PushDatasetAdjudicationState",
      "PushDatasetDecision",
      "PushDatasetSourceType",
      "PushDatasetCapability",
      "PushDatasetCapabilities",
      "PushDatasetLinks",
      "PushDatasetCatalogSchemaReference",
      "PushDatasetCatalogSubjectInputField",
      "PushDatasetCatalogSubject",
      "PushDatasetCatalogGoldenMetadata",
      "PushDatasetCatalogGoldenProgressStage",
      "PushDatasetCatalogGoldenProgressStatus",
      "PushDatasetCatalogGoldenProgramProgress",
      "PushDatasetCatalogPurpose",
      "PushDatasetCatalogEntry",
      "PushDatasetCatalog",
      "PushDatasetSchemaReference",
      "PushDatasetSubject",
      "PushDatasetDetail",
      "PushDatasetCommand",
      "PushDatasetImportStatus",
      "PushDatasetImportLinks",
      "PushDatasetImportJob",
      "PushDatasetImportFailure",
      "PushDatasetImportReport",
      "PushDatasetExportFormat",
      "PushDatasetExportOracleProfile",
      "PushDatasetExportStatus",
      "PushDatasetExportLinks",
      "PushDatasetExportJob",
      "PushDatasetItemCommand",
      "PushDatasetItemReviewCommand",
      "PushDatasetRevision",
      "PushDatasetRevisionHistory",
      "PushDatasetInput",
      "PushDatasetExpectedScore",
      "PushDatasetEvaluatorExpectation",
      "PushDatasetExpectedResult",
      "PushDatasetItem",
      "PushDatasetItemPage",
      "PushDatasetItemDiff",
      "PushDatasetFacetCount",
      "PushDatasetFacetValues",
      "PushDatasetFacets",
      "PushDatasetNeighbors",
      "PushDatasetReadinessGap",
      "PushDatasetReadinessPreflight",
      "PushDatasetReadyPublication",
      "PushDatasetCreateRequest",
      "PushDatasetPatchRequest",
      "PushDatasetItemCreateRequest",
      "PushDatasetItemPatchRequest",
      "PushDatasetReviewRequest",
      "PushDatasetAdjudicateRequest",
      "PushRunStatus",
      "PushProjectOption",
      "PushEvaluationProfile",
      "PushProfilePresetCode",
      "PushProfileDraftStatus",
      "PushProfileValidationState",
      "PushProfileFamilyStatus",
      "PushProfileIssueSeverity",
      "PushSemanticTaskType",
      "PushProfileAvailabilityStatus",
      "PushProfileEvaluatorBinding",
      "PushScoreGroupAggregation",
      "PushScoreEvaluatorAggregation",
      "PushScoreGroup",
      "PushEvaluatorScoreWeight",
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
      "PreviewPushScoreScenarioEvaluatorCell",
      "PreviewPushScoreScenarioSignals",
      "PreviewPushScoreScenario",
      "PreviewPushScoreFormulaRequest",
      "PushDecisionPolicyFloorEvaluation",
      "PushDecisionPolicyFloorBreakdown",
      "PushDecisionPolicyOutcomeSummary",
      "PushBatchDecisionPolicyOutcome",
      "PushRowDecisionPolicyOutcome",
      "PushScoreFormulaPreviewGroup",
      "PushScoreFormulaPreviewEvaluator",
      "PushScoreFormulaPreview",
      "PushProfileForm",
      "PushProfileValidationIssue",
      "PushProfileDraft",
      "PushProfileFamilySummary",
      "PushProfileCatalog",
      "PushProfileOperationCode",
      "PushProfileOperationCapability",
      "PushProfileCapabilities",
      "CreatePushProfileDraftRequest",
      "UpdatePushProfileDraftRequest",
      "PushProfileReferenceVersions",
      "PushProfilePolicyBinding",
      "PushProfileScoreBinding",
      "PushProfileVersion",
      "PushProfileVersionDetail",
      "PushProfileAuditItem",
      "PushProfileAuditPage",
      "PushExactSuccessorEvaluatorHeadExpectation",
      "PublishExactSuccessorAndMakeDefaultRequest",
      "RetirePushProfileRequest",
      "PushEvaluationHistoryItem",
      "PushEvaluationHistoryResponse",
      "PushSourceRowContent",
      "PushEvaluationRow",
      "PushEvaluationRowsResponse",
      "PushEvaluatorResultSummaryItem",
      "PushEvaluatorBlockedRowsCompleteness",
      "PushEvaluatorResultsSummary",
      "PushEvaluatorRow",
      "PushEvaluatorRowsPage",
      "PushEvaluatorTriageMatrixColumn",
      "PushEvaluatorTriageMatrixCell",
      "PushEvaluatorTriageMatrixRow",
      "PushEvaluatorTriageMatrixPage",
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
      "PushProblemAssociationEvaluator",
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
      "PushAllEvaluatorRow",
      "PushEvaluatorRowStatusCount",
      "PushAllEvaluatorRowsPage",
      "PushPreflightError",
      "PushColumnMapping",
      "PushColumnMappingProposal",
      "PushEvaluationDraftPreview",
      "StartPushEvaluationRequest",
      "PushRescoreEvaluationRequest",
      "PushEvaluatorPlanBinding",
      "PushEvaluatorPlanLineage",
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
      "PushTraceContentState",
      "PushLlmMessage",
      "PushLlmRequestSnapshot",
      "PushLlmResponseSnapshot",
      "PushSemanticExchange",
      "PushRowDetail",
      "PushDashboardResponse",
      "PushTrendResponse",
      "PushCompareResponse",
      "PushCorrectedExportSelection",
      "PushCorrectedExportRequest",
      "PushCorrectedExportCreated",
      "PushExportStatus",
      "PushQualityProblem"
    ],
    "securitySchemes": [
      "sessionCookie",
      "bearerAuth"
    ],
    "responses": [
      "PushQualityError"
    ],
    "parameters": [
      "HistoryPage",
      "HistorySize",
      "RowsPage",
      "RowsSize"
    ]
  },
  "auditOrder": {
    "paths": [
      "/api/v1/push-quality/projects",
      "/api/v1/projects/{projectId}/push-evaluations",
      "/api/v1/push-evaluations/{runId}/start",
      "/api/v1/push-evaluations/{runId}",
      "/api/v1/push-evaluations/{runId}/preview",
      "/api/v1/push-evaluations/{runId}/source",
      "/api/v1/push-evaluations/{runId}/cancel",
      "/api/v1/push-evaluations/{runId}/rescore",
      "/api/v1/push-evaluations/{runId}/retry",
      "/api/v1/push-evaluations/{runId}/rows",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/corrected-runs",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review",
      "/api/v1/push-evaluations/{runId}/score-explanation",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange",
      "/api/v1/push-evaluations/{runId}/export",
      "/api/v1/push-evaluations/{runId}/export/summary",
      "/api/v1/push-evaluations/{runId}/exports",
      "/api/v1/push-evaluations/{runId}/exports/{exportId}",
      "/api/v1/push-evaluations/{runId}/exports/{exportId}/download",
      "/api/v1/push-evaluations/{runId}/dashboard",
      "/api/v1/projects/{projectId}/push-evaluations/trends",
      "/api/v1/projects/{projectId}/push-evaluations/compare",
      "/api/v1/projects/{projectId}/push-project-dictionaries",
      "/api/v1/projects/{projectId}/push-project-dictionary-drafts",
      "/api/v1/projects/{projectId}/push-project-dictionary-drafts/{draftId}",
      "/api/v1/projects/{projectId}/push-project-dictionary-drafts/{draftId}/publish",
      "/api/v1/projects/{projectId}/push-project-dictionary-versions/{type}",
      "/api/v1/projects/{projectId}/push-project-dictionary-versions/{type}/{versionId}",
      "/api/v1/push-evaluations/{runId}/pause",
      "/api/v1/push-evaluations/{runId}/resume",
      "/api/v1/push-evaluators",
      "/api/v1/push-evaluators/{evaluatorCode}",
      "/api/v1/push-evaluators/{evaluatorCode}/versions/{versionId}",
      "/api/v1/push-evaluators/{evaluatorCode}/preview",
      "/api/v1/push-evaluators/{evaluatorCode}/versions",
      "/api/v1/push-evaluators/{evaluatorCode}/labels/{label}",
      "/api/v1/push-evaluators/{evaluatorCode}/activate",
      "/api/v1/push-evaluators/{evaluatorCode}/archive",
      "/api/v1/push-evaluations/{runId}/evaluator-results/summary",
      "/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/cancel",
      "/api/v1/projects/{projectId}/push-evaluator-definitions",
      "/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/audits",
      "/api/v1/projects/{projectId}/push-evaluators",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/history",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/forecast",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/metadata-history",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/definition",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}/attempts/{attemptId}/members/{memberId}/result",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}/results",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/definition/versions/{versionId}",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/execution-contract",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/input-mapping-preview",
      "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}/input-items",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/results",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/attempts",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/attempts/{attemptId}/members/{memberId}/result",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/cancel",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/retry",
      "/api/v1/projects/{projectId}/push-quality/semantic-budget",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/usages",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{policyVersion}",
      "/api/v1/projects/{projectId}/push-evaluator-capabilities",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}/attempts/{attemptId}/members/{memberId}/exchange",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs/{runId}/attempts/{attemptId}/members/{memberId}/exchange",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/review-feedback",
      "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/review-feedback/{feedbackId}/supersede"
    ],
    "schemas": [
      "PushProfileFormV1",
      "ProjectDictionaryType",
      "ProjectDictionaryEntry",
      "ProjectDictionaryDraft",
      "PublishedProjectDictionaryVersion",
      "ProjectDictionaryTypeState",
      "ProjectDictionaryEvaluatorUsage",
      "CreateProjectDictionaryDraftRequest",
      "UpdateProjectDictionaryDraftRequest",
      "Problem",
      "PushProjectOptionV1",
      "PushEvaluationProfileV1Option",
      "PushRunStatusV1",
      "PushEvaluationHistoryItemV1",
      "PushEvaluationHistoryResponseV1",
      "PushPreflightErrorV1",
      "PushEvaluationDraftPreviewV1",
      "StartPushEvaluationRequestV1",
      "PushEvaluationResponseV1",
      "PushSourceRowContentV1",
      "PushEvaluationRowV1",
      "PushEvaluationRowsResponseV1",
      "PushRowDetailV1",
      "PushScoreVerdictBreakdownV1",
      "PushScoreDimensionBreakdownV1",
      "PushScoreSemanticUsageV1",
      "PushScoreExplanationV1",
      "PushSemanticTaskTypeV1",
      "PushTraceContentStateV1",
      "PushLlmMessageV1",
      "PushLlmRequestSnapshotV1",
      "PushLlmResponseSnapshotV1",
      "PushSemanticExchangeV1",
      "PushRunCommandResponseV1",
      "CorrectedPushRunRequestV1",
      "CorrectedPushRunResponseV1",
      "PushRowEvaluationRequestV1",
      "PushRowEvaluationCreatedV1",
      "PushRowReviewRequestV1",
      "PushRowReviewResultV1",
      "PushCorrectedExportSelectionV1",
      "PushCorrectedExportRequestV1",
      "PushCorrectedExportCreatedV1",
      "PushExportStatusV1",
      "PushDashboardResponseV1",
      "PushCompareResponseV1",
      "PushTrendResponseV1",
      "PushEvaluatorMechanismV1",
      "PushEvaluatorAuthorityV1",
      "PushEvaluatorApplicabilityV1",
      "PushEvaluatorMissingContextOutcomeV1",
      "PushEvaluatorOutcomeMappingV1",
      "PushEvaluatorPenaltySeverityV1",
      "PushEvaluatorSourceStatusV1",
      "PushEvaluatorReferenceVersionFieldV1",
      "PushEvaluatorPolicyRefV1",
      "PushEvaluatorVersionRefV1",
      "PushEvaluatorResultContractV1",
      "PushEvaluatorUsageSummaryV1",
      "PushEvaluatorActionV1",
      "PushEvaluatorSummaryV1",
      "PushEvaluatorFacetOptionV1",
      "PushEvaluatorFacetsV1",
      "PushEvaluatorCatalogV1",
      "PushEvaluatorSourceClauseRefV1",
      "PushEvaluatorOwnershipV1",
      "PushEvaluatorImplementationV1",
      "PushEvaluatorSecurityDisclosureV1",
      "PushEvaluatorDetailV1",
      "PushEvaluatorCapabilityV1",
      "PushEvaluatorCapabilitiesV1",
      "PushEvaluatorUsageRowV1",
      "PushEvaluatorUsageV1",
      "PushEvaluatorPromptModelBindingV1",
      "PushEvaluatorRuntimeConfigurationV1",
      "PushEvaluatorInputVariableV1",
      "PushEvaluatorOutputConfigurationV1",
      "PushEvaluatorExecutionSummaryV1",
      "PushEvaluatorExecutionPageV1",
      "PushEvaluatorExecutionDetailV1",
      "PushProfileCatalog",
      "PushProfileOperationCapability",
      "PushProfileCapabilities",
      "PushProfilePromptLintIssue",
      "PushProfilePromptProtection",
      "PushProfileCreateDraftRequest",
      "PushProfileUpdateDraftRequest",
      "PushProfileDraftStatus",
      "PushProfileValidationState",
      "PushProfileValidationIssue",
      "PushProfileDraft",
      "PushProfileFamilySummary",
      "PushProfileReferenceVersions",
      "PushProfilePolicyBinding",
      "PushProfileScoreBinding",
      "PushProfileVersion",
      "PushProfileVersionDetail",
      "PushProfileRetireRequest",
      "PushEvaluatorPlanBindingV1",
      "PushEvaluatorPlanLineageV1",
      "PushEvaluatorPromptModelConfigurationV1",
      "PushEvaluatorExecutionFindingV1",
      "PushEvaluatorExecutionRowV1",
      "PushEvaluatorLlmExchangeV1",
      "PushGlobalEvaluatorEvidenceV1",
      "PushGlobalEvaluatorExampleV1",
      "PushEvaluatorSourceTraceV1",
      "PushGlobalEvaluatorContentV1",
      "PushGlobalEvaluatorDefinitionSummaryV1",
      "PushGlobalEvaluatorVersionSummaryV1",
      "PushGlobalEvaluatorVersionV1",
      "PushGlobalEvaluatorDetailV1",
      "PushGlobalEvaluatorCatalogV1",
      "PushGlobalEvaluatorPreviewV1",
      "CreatePushGlobalEvaluatorRequestV1",
      "UpdatePushGlobalEvaluatorRequestV1",
      "PreviewPushGlobalEvaluatorRequestV1",
      "CreatePushGlobalEvaluatorVersionRequestV1",
      "MovePushGlobalEvaluatorLabelRequestV1",
      "ActivatePushGlobalEvaluatorRequestV1",
      "PushGlobalEvaluatorMissingContextDecisionsV1",
      "PushGlobalEvaluatorRendererConfigurationV1",
      "PushNumericScoreGroupBreakdownV1",
      "PushNumericScoreBreakdownV1",
      "PushEvaluatorScoreAnchorV1",
      "PushEvaluatorScoreScaleV1",
      "PushEvaluatorNumericRubricV1",
      "PushEvaluatorApplicabilityConditionV1",
      "PushEvaluatorReferenceMatchProjectionV1",
      "PushEvaluatorApplicabilityPolicyV1",
      "PushGlobalEvaluatorLifecycleStateV1",
      "PushGlobalEvaluatorVersionLabelV1",
      "PushEvaluatorDeterministicConfigurationV1",
      "PushEvaluatorResultSummaryItemV1",
      "PushEvaluatorResultsSummaryV1",
      "PushColumnMappingProposalV1",
      "PushColumnMappingV1",
      "DeleteGlobalEvaluatorResponse",
      "PushEvaluatorCostAttributionStatusV1",
      "PushEvaluatorUsageAttributionLineageV1",
      "PushEvaluatorUsageAttributionSummaryV1",
      "PushDecisionPolicyFloorEvaluationV1",
      "PushRowDecisionPolicyOutcomeV1",
      "PushDecisionPolicyFloorBreakdownV1",
      "PushDecisionPolicyOutcomeSummaryV1",
      "PushBatchDecisionPolicyOutcomeV1",
      "PushEvaluatorReviewerSentimentV1",
      "PushEvaluatorReviewFeedbackLinkV1",
      "PushEvaluatorReviewFeedbackV1",
      "PushEvaluatorReviewFeedbackPageV1",
      "CreatePushEvaluatorReviewFeedbackRequestV1",
      "PushEvaluatorExecutionResultsSummaryV1",
      "PushEvaluatorExecutionResultEnvelopeV1",
      "PushEvaluatorExecutionResultFindingV1",
      "PushEvaluatorExecutionResultRowV1",
      "PushEvaluatorExecutionAttemptMemberV1",
      "PushEvaluatorExecutionAttemptLineageV1",
      "PushEvaluatorExecutionResultsV1",
      "PushEvaluatorExecutionContextV1",
      "PushEvaluatorSavedExecutionConfigurationV1",
      "PushEvaluatorResolvedInferenceOptionsV1",
      "PushEvaluatorResolvedInferenceV1",
      "PushEvaluatorCurrentTransportV1",
      "PushEvaluatorModelObservationV1",
      "PushEvaluatorReferenceDependencyV1",
      "PushEvaluatorExecutionContractV1",
      "PushEvaluatorMappingPreviewRequestV1",
      "PushEvaluatorMappingPreviewContextV1",
      "PushEvaluatorMappingDatasetV1",
      "PushEvaluatorMappingReferenceV1",
      "PushEvaluatorInputMappingV1",
      "PushEvaluatorMappingConditionV1",
      "PushEvaluatorMappingPreviewRowV1",
      "PushEvaluatorMappingPreviewV1",
      "PushEvaluatorMappingSourceItemV1",
      "PushEvaluatorMappingSourceItemsV1",
      "PushEvaluatorDiagnosticLaunchRequestV1",
      "PushEvaluatorDiagnosticEmptyRequestV1",
      "PushEvaluatorDiagnosticStatusV1",
      "PushEvaluatorDiagnosticItemStatusV1",
      "PushEvaluatorDiagnosticSelectionModeV1",
      "PushEvaluatorDiagnosticProgressV1",
      "PushEvaluatorDiagnosticItemV1",
      "PushEvaluatorDiagnosticResultItemV1",
      "PushEvaluatorDiagnosticResultsV1",
      "PushEvaluatorDiagnosticTestRunV1",
      "PushProjectSemanticBudgetLimitsV1",
      "PushProjectSemanticBudgetUpdateV1",
      "PushProjectSemanticBudgetPolicyV1",
      "PushProjectSemanticBudgetCountersV1",
      "PushProjectSemanticSpendV1",
      "PushProjectSemanticBudgetV1",
      "PushEvaluatorDiagnosticHistorySummaryV1",
      "PushEvaluatorHistoryEntryV1",
      "PushEvaluatorHistoryPageV1",
      "PushEvaluatorExecutionAttemptSubjectV1",
      "PushEvaluatorAttemptResultEvidenceV1",
      "PushEvaluatorAttemptResultValuesV1",
      "PushEvaluatorAttemptResultV1",
      "PushEvaluatorDiagnosticAttemptsV1",
      "PushEvaluatorAttemptExchangeSelectionV1",
      "PushEvaluatorAttemptExchangePartV1",
      "PushEvaluatorAttemptExchangeMetadataV1",
      "PushEvaluatorAttemptExchangeUsageV1",
      "PushEvaluatorAttemptExchangeV1",
      "PushEvaluatorTransportSnapshotV1",
      "PushEvaluatorAttemptExchangeCostV1",
      "PushEvaluatorMetadataChangeV1",
      "PushEvaluatorMetadataHistoryV1",
      "PushEvaluatorForecastV1",
      "PushEvaluatorRuntimeObservationV1",
      "PushRescoreEvaluationRequestV1",
      "PushScoreThresholdOperatorV1",
      "PushScoreZoneScopeV1",
      "PushScoreQualityZoneV1",
      "PushScoreZoneActionV1",
      "PushDecisionPolicyZoneEvaluationV1",
      "PushProfileAuditItemV1",
      "PushProfileAuditPageV1",
      "PushEvaluatorBlockedRowsCompletenessV1"
    ],
    "securitySchemes": [
      "sessionCookie",
      "bearerAuth"
    ],
    "responses": [
      "PushQualityError",
      "ProjectDictionaryDraftOk",
      "ProjectDictionaryDraftCreated",
      "ProjectDictionaryVersionCreated",
      "PushProfileDraftOk",
      "PushProfileDraftCreated",
      "PushProfileVersionOk"
    ],
    "parameters": [
      "ProjectId",
      "DraftId",
      "IfMatch",
      "IdempotencyKey",
      "FamilyId",
      "ProfileVersion",
      "FamilyLimit",
      "VersionLimit",
      "Offset",
      "ReferenceDraftId",
      "ReferenceIfMatch",
      "ProjectReferenceType",
      "ReferenceVersionId",
      "RunId",
      "RowId",
      "RowEvaluationId",
      "StageAttemptId",
      "ExportId",
      "EvaluatorCode",
      "EvaluatorPolicyVersion"
    ]
  },
  "generatedAuditOperationIds": [
    "cancelPushEvaluationV1",
    "cancelPushEvaluatorDiagnosticTestRun",
    "cancelPushRowEvaluationV1",
    "comparePushEvaluationsV1",
    "createCorrectedPushRunV1",
    "createPushCorrectedExportV1",
    "createPushEvaluatorRerunV1",
    "createPushRowEvaluationV1",
    "deletePushEvaluationV1",
    "downloadPushAnnotatedExportV1",
    "downloadPushCorrectedExportV1",
    "downloadPushEvaluationSourceV1",
    "downloadPushHumanSummaryV1",
    "getPushEvaluationDashboardV1",
    "getPushEvaluationDraftPreviewV1",
    "getPushEvaluationTrendsV1",
    "getPushEvaluationV1",
    "getPushEvaluator",
    "getPushEvaluatorAttemptExchange",
    "getPushEvaluatorAttemptResult",
    "getPushEvaluatorCapabilities",
    "getPushEvaluatorDefinition",
    "getPushEvaluatorDefinitionVersion",
    "getPushEvaluatorExecution",
    "getPushEvaluatorExecutionContract",
    "getPushEvaluatorExecutionResults",
    "getPushEvaluatorForecast",
    "getPushEvaluatorMetadataHistory",
    "getPushEvaluatorRerunV1",
    "getPushEvaluatorResultsSummaryV1",
    "getPushEvaluatorTestAttemptExchange",
    "getPushEvaluatorUsages",
    "getPushEvaluatorVersion",
    "getPushExportStatusV1",
    "getPushRowDetailV1",
    "getPushRowEvaluationDetailV1",
    "getPushScoreExplanationV1",
    "getPushSemanticExchangeV1",
    "launchPushEvaluatorDiagnosticTestRun",
    "listPushEvaluationHistoryV1",
    "listPushEvaluationRowsV1",
    "listPushEvaluatorDefinitions",
    "listPushEvaluatorExecutions",
    "listPushEvaluatorHistory",
    "listPushEvaluatorMappingSourceItems",
    "listPushEvaluators",
    "listPushQualityProjectsV1",
    "pausePushEvaluationV1",
    "previewPushEvaluatorInputMapping",
    "readPushEvaluatorDiagnosticAttemptResult",
    "readPushEvaluatorDiagnosticAttempts",
    "readPushEvaluatorDiagnosticResults",
    "readPushEvaluatorDiagnosticTestRun",
    "readPushProjectSemanticBudget",
    "replacePushEvaluationSourceV1",
    "rescorePushEvaluationV1",
    "resumePushEvaluationV1",
    "retryPushEvaluationV1",
    "retryPushEvaluatorDiagnosticTestRun",
    "retryPushRowEvaluationV1",
    "reviewPushRowEvaluationV1",
    "startPushEvaluationV1",
    "updatePushEvaluationMetadataV1",
    "updatePushProjectSemanticBudget",
    "uploadPushEvaluationV1"
  ],
  "pageLimits": {
    "history": {
      "serverDefault": 20,
      "uiDefault": 50,
      "max": 200,
      "options": [
        10,
        50,
        100,
        200
      ]
    },
    "rows": {
      "serverDefault": 20,
      "uiDefault": 10,
      "max": 200,
      "options": [
        10,
        20,
        50,
        100,
        200
      ]
    },
    "profileFamilies": {
      "serverDefault": 200,
      "max": 200
    },
    "profileVersions": {
      "serverDefault": 25,
      "max": 200
    }
  }
};
