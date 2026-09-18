import { describe, expect, it, vi } from 'vitest';
import pushQualityAuditOpenApi from '../../../../openapi/push-quality-audit.json';
import pushQualityOpenApi from '../../../../openapi/push-quality-v1.json';
import {
  PUSH_QUALITY_API_VERSION,
  PUSH_QUALITY_OPERATIONS,
  PUSH_QUALITY_PAGE_LIMITS,
  createPushQualityContractClient,
  pushQualityOperationEndpoint,
  pushQualityOperationPath,
  type PushEvaluationRow,
  type PushQualityTransport,
  type PushQualityTransportRequest,
  type PushSemanticExchange,
} from './pushQualityApiContract.generated';

describe('generated Push Quality API contract', () => {
  it('publishes every split-controller operation and canonical limits', () => {
    expect(PUSH_QUALITY_API_VERSION).toBe('3.0.0');
    expect(Object.keys(PUSH_QUALITY_OPERATIONS)).toHaveLength(92);
    expect(new Set(Object.values(PUSH_QUALITY_OPERATIONS)
      .map(operation => operation.method + ' ' + operation.path)).size).toBe(92);
    expect(PUSH_QUALITY_OPERATIONS.listPushDatasets).toMatchObject({
      method: 'GET',
      path: '/api/v1/projects/{projectId}/push-quality/datasets',
    });
    expect(PUSH_QUALITY_OPERATIONS.createPushDataset).toMatchObject({
      method: 'POST',
      path: '/api/v1/projects/{projectId}/push-quality/datasets',
      requestMediaType: 'application/json',
    });
    expect(PUSH_QUALITY_OPERATIONS.getPushDatasetItemFacets).toMatchObject({
      method: 'GET',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}'
        + '/item-facets',
    });
    expect(PUSH_QUALITY_OPERATIONS.publishPushDatasetReadyManifest).toMatchObject({
      method: 'POST',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/publish',
    });
    expect(PUSH_QUALITY_OPERATIONS.stagePushDatasetCsvImport).toMatchObject({
      method: 'POST',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports',
      requestMediaType: 'text/csv',
    });
    expect(PUSH_QUALITY_OPERATIONS.commitPushDatasetImport).toMatchObject({
      method: 'POST',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}'
        + '/imports/{importJobId}/commit',
    });
    expect(PUSH_QUALITY_OPERATIONS.getPushDatasetImportReport).toMatchObject({
      method: 'GET',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}'
        + '/imports/{importJobId}/report',
    });
    expect(PUSH_QUALITY_OPERATIONS.createPushDatasetExport).toMatchObject({
      method: 'POST',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports',
      responseMediaType: 'application/json',
    });
    expect(PUSH_QUALITY_OPERATIONS.getPushDatasetExport).toMatchObject({
      method: 'GET',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}'
        + '/exports/{exportJobId}',
    });
    expect(PUSH_QUALITY_OPERATIONS.downloadPushDatasetExport).toMatchObject({
      method: 'GET',
      path: '/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}'
        + '/exports/{exportJobId}/download',
      responseMediaType: 'application/octet-stream',
    });
    expect(PUSH_QUALITY_OPERATIONS).not.toHaveProperty(
      'createPushDatasetIdempotently',
    );
    expect(PUSH_QUALITY_OPERATIONS.listPushProfileAudits).toMatchObject({
      method: 'GET',
      path: '/api/v1/projects/{projectId}/push-evaluation-profile-families/{familyId}/audits',
      requestMediaType: null,
    });
    expect(PUSH_QUALITY_OPERATIONS.getPushEvaluationProfileV1Capabilities)
      .toMatchObject({ method: 'GET' });
    expect(PUSH_QUALITY_OPERATIONS.createPushProfileV1VersionDraft)
      .toMatchObject({ method: 'POST' });
    expect(PUSH_QUALITY_OPERATIONS
      .publishExactSuccessorAndMakeDefaultPushProfileV1Draft)
      .toMatchObject({
        method: 'POST',
        path: '/api/v1/projects/{projectId}'
          + '/push-evaluation-profile-drafts/{draftId}'
          + '/publish-exact-successor-and-make-default',
        requestMediaType: 'application/json',
      });
    expect(PUSH_QUALITY_OPERATIONS.getPushScoreExplanation)
      .toMatchObject({ method: 'GET' });
    expect(PUSH_QUALITY_OPERATIONS.getPushSemanticExchange)
      .toMatchObject({ method: 'GET' });
    expect(PUSH_QUALITY_OPERATIONS.listAllPushEvaluatorResultRows)
      .toMatchObject({
        method: 'GET',
        path: '/api/v1/push-evaluations/{runId}/evaluator-results/rows',
      });
    expect(PUSH_QUALITY_OPERATIONS.getPushEvaluatorTriageMatrix)
      .toMatchObject({
        method: 'GET',
        path: '/api/v1/push-evaluations/{runId}'
          + '/evaluator-results/triage-matrix',
      });
    expect(PUSH_QUALITY_OPERATIONS.getPushQualityCalendar)
      .toMatchObject({
        method: 'GET',
        path: '/api/v1/projects/{projectId}/push-evaluations/calendar',
      });
    expect(PUSH_QUALITY_OPERATIONS.getPushQualityInvestigation)
      .toMatchObject({
        method: 'GET',
        path: '/api/v1/projects/{projectId}/push-evaluations/investigation',
      });
    expect(PUSH_QUALITY_OPERATIONS.listPushQualityInvestigationAffectedRows)
      .toMatchObject({
        method: 'GET',
        path: '/api/v1/projects/{projectId}/push-evaluations/investigation'
          + '/selections/{selectionId}/rows',
      });
    expect(Object.keys(PUSH_QUALITY_OPERATIONS)
      .filter(operationId => operationId.includes('PushQualityInvestigation')))
      .toEqual([
        'getPushQualityInvestigation',
        'listPushQualityInvestigationAffectedRows',
      ]);
    expect(PUSH_QUALITY_OPERATIONS.cancelPushRowEvaluation)
      .toMatchObject({
        method: 'POST',
        path: '/api/v1/push-evaluations/{runId}/rows/{rowId}'
          + '/evaluations/{rowEvaluationId}/cancel',
      });
    expect(PUSH_QUALITY_OPERATIONS.getPushEvaluationDraftPreview)
      .toMatchObject({
        method: 'GET',
        path: '/api/v1/push-evaluations/{runId}/preview',
      });
    expect(PUSH_QUALITY_OPERATIONS)
      .not.toHaveProperty('updatePushEvaluationProfileDraftPrompt');
    expect(PUSH_QUALITY_OPERATIONS)
      .not.toHaveProperty('startPushProfileDevelopmentCheck');
    expect(PUSH_QUALITY_OPERATIONS)
      .not.toHaveProperty('previewPushEvaluationProfileDraft');
    expect(PUSH_QUALITY_OPERATIONS)
      .not.toHaveProperty('startPushProfileCalibration');
    expect(PUSH_QUALITY_PAGE_LIMITS).toEqual({
      history: {
        serverDefault: 20,
        uiDefault: 50,
        max: 200,
        options: [10, 50, 100, 200],
      },
      rows: {
        serverDefault: 20,
        uiDefault: 10,
        max: 200,
        options: [10, 20, 50, 100, 200],
      },
      profileFamilies: {
        serverDefault: 200,
        max: 200,
      },
      profileVersions: {
        serverDefault: 25,
        max: 200,
      },
    });
  });

  it('publishes strict investigation and affected-row schemas', () => {
    const schemas = pushQualityOpenApi.components.schemas;
    const strictSchemas = [
      'PushQualityInvestigationSnapshot',
      'PushQualityInvestigationCapabilities',
      'PushQualityInvestigationSelection',
      'PushQualityInvestigationSummaryFact',
      'PushQualityInvestigationMetricValue',
      'PushQualityInvestigationCounterMetric',
      'PushQualityInvestigationRun',
      'PushQualityInvestigationSegment',
      'PushQualityInvestigationCell',
      'PushQualityInvestigationHierarchyRow',
      'PushQualityInvestigationAnomaly',
      'PushQualityInvestigationLegends',
      'PushQualityInvestigationResponse',
      'PushQualityInvestigationAffectedSelection',
      'PushQualityInvestigationAffectedResult',
      'PushQualityInvestigationAffectedRow',
      'PushQualityInvestigationAffectedRowsResponse',
    ] as const;

    for (const schemaName of strictSchemas) {
      expect(schemas[schemaName].additionalProperties, schemaName).toBe(false);
    }

    expect(schemas.PushQualityInvestigationResponse.required)
      .toEqual(expect.arrayContaining([
        'contractVersion',
        'anomalyPolicyVersion',
        'snapshot',
        'selection',
        'runs',
        'hierarchyRows',
        'anomalies',
      ]));
    expect(schemas.PushQualityInvestigationResponse
      .properties.contractVersion.enum)
      .toEqual(['push-quality-investigation-v1']);
    expect(schemas.PushQualityInvestigationResponse
      .properties.anomalyPolicyVersion.enum)
      .toEqual(['push-quality-investigation-anomaly-v1']);
    expect(schemas.PushQualityInvestigationMetricValue.properties.status.enum)
      .toEqual([
        'AVAILABLE', 'PARTIAL', 'N_A', 'NOT_CALCULATED', 'FAILED',
      ]);
    expect(schemas.PushQualityInvestigationCell
      .properties.populationCompatibilityStatus.enum)
      .toEqual(['COMPATIBLE', 'DIFFERENT', 'NO_BASELINE']);
    expect(schemas.PushQualityInvestigationCell
      .properties.metricComparabilityStatus.enum)
      .toEqual(['COMPARABLE', 'INCOMPATIBLE', 'NO_BASELINE']);
    expect(schemas.PushQualityInvestigationAffectedResult
      .properties.status.enum)
      .toEqual([
        'COMPLETED', 'ABSTAINED', 'SKIPPED', 'UNAVAILABLE', 'FAILED',
        'NOT_CALCULATED',
      ]);
    expect(schemas.PushQualityInvestigationAffectedRowsResponse.required)
      .toEqual(expect.arrayContaining([
        'contractVersion', 'snapshotToken', 'selection', 'page', 'size',
        'totalItems', 'totalPages', 'items',
      ]));

    const rowsPath = pushQualityOpenApi.paths[
      '/api/v1/projects/{projectId}/push-evaluations/investigation'
        + '/selections/{selectionId}/rows'
    ].get;
    expect(rowsPath.parameters.find(parameter => parameter.name === 'selectionId')
      ?.schema.pattern).toBe('^[0-9a-f]{64}$');
    expect(rowsPath.parameters.find(parameter => parameter.name === 'snapshotToken'))
      .toMatchObject({ in: 'query', required: true });
  });

  it('publishes numeric score scales and profile-owned group formulas', () => {
    const schemas = pushQualityOpenApi.components.schemas;

    expect(schemas.PushProfileForm.properties.scoreFormula.$ref)
      .toBe('#/components/schemas/PushScoreFormulaDefinition');
    expect(schemas.PushScoreFormulaDefinition.properties.schemaVersion.enum)
      .toEqual(['push-profile-score-formula-v2']);
    expect(schemas.PushScoreFormulaDefinition.properties.reducer.enum)
      .toEqual(['WEIGHTED_MEAN']);
    expect(schemas.PushScoreExplanation.properties.contractVersion.enum)
      .toEqual(['push-score-explanation-v1', 'push-score-explanation-v2']);
    expect(schemas.PushScoreExplanation.properties.numericScore.$ref)
      .toBe('#/components/schemas/PushNumericScoreBreakdown');

    const auditSchemas = pushQualityAuditOpenApi.components.schemas;
    expect(auditSchemas.PushEvaluatorOutputConfigurationV1
      .properties.schemaVersion.enum)
      .toContain('configurable-evaluator-score-v2');
    expect(auditSchemas.PushEvaluatorRuntimeConfigurationV1
      .properties.configurationVersion.enum)
      .toContain('push-configurable-evaluator-runtime-v2');
    expect(auditSchemas.PushEvaluatorExecutionSummaryV1
      .properties.outcomeState.enum)
      .toContain('SCORED');
  });

  it('publishes immutable evaluator usage and rate-card attribution lineage', () => {
    const schemas = pushQualityAuditOpenApi.components.schemas;

    expect(schemas.PushEvaluatorCostAttributionStatusV1.enum).toEqual([
      'EXACT', 'ALLOCATED', 'PARTIAL', 'NOT_CONFIGURED', 'UNAVAILABLE',
    ]);
    expect(schemas.PushEvaluatorExecutionSummaryV1
      .properties.usageAttribution).toMatchObject({
      $ref: '#/components/schemas/PushEvaluatorUsageAttributionSummaryV1',
      nullable: true,
    });
    expect(schemas.PushEvaluatorExecutionSummaryV1.required)
      .not.toContain('usageAttribution');
    expect(schemas.PushEvaluatorUsageAttributionSummaryV1.required)
      .toEqual(['status', 'lineage']);
    expect(schemas.PushEvaluatorUsageAttributionSummaryV1
      .properties.attributedCost).toMatchObject({
      type: 'number', minimum: 0, nullable: true,
    });
    expect(schemas.PushEvaluatorUsageAttributionLineageV1.required)
      .toEqual([
        'status', 'provider', 'model', 'currency', 'attemptCount',
        'inputTokens', 'outputTokens', 'latencyMillis',
      ]);
    expect(schemas.PushEvaluatorUsageAttributionLineageV1
      .properties.rateCardVersionId).toMatchObject({
      type: 'string', format: 'uuid', nullable: true,
    });
  });

  it('encodes required path parameters for full and API-client paths', () => {
    expect(pushQualityOperationPath('getPushRowDetail', {
      runId: 'run/with spaces',
      rowId: 'row?1',
    })).toBe(
      '/api/v1/push-evaluations/run%2Fwith%20spaces/rows/row%3F1',
    );
    expect(pushQualityOperationEndpoint('listPushEvaluationHistory', {
      projectId: 'project/1',
    })).toBe('/projects/project%2F1/push-evaluations');
    expect(() => pushQualityOperationPath('getPushEvaluation'))
      .toThrow('Missing path parameter runId for getPushEvaluation');
  });

  it('passes typed operation metadata and inputs to a transport', async () => {
    let captured: PushQualityTransportRequest | undefined;
    const transport: PushQualityTransport = vi.fn(async <TResponse>(request) => {
      captured = request;
      return {
        projectId: 'project-1',
        page: 0,
        size: 200,
        totalItems: 0,
        totalPages: 0,
        items: [],
      } as TResponse;
    });
    const client = createPushQualityContractClient(transport);

    const response = await client.request('listPushEvaluationHistory', {
      path: { projectId: 'project-1' },
      query: { page: 0, size: 200 },
    });

    expect(response.size).toBe(200);
    expect(captured).toEqual({
      operationId: 'listPushEvaluationHistory',
      method: 'GET',
      path: '/api/v1/projects/project-1/push-evaluations',
      query: { page: 0, size: 200 },
      headers: undefined,
      body: undefined,
      requestMediaType: null,
      responseMediaType: 'application/json',
    });
  });

  it('keeps nullable source-row content nullable in generated types', () => {
    const row: PushEvaluationRow = {
      rowId: '69000000-0000-0000-0000-000000000001',
      rowNumber: 1,
      systemVerdict: null,
      effectiveVerdict: null,
      qualityScore: null,
      maxSeverity: null,
      requiresHumanReview: false,
      clusterId: null,
      clusterSize: 0,
      semanticNearDuplicate: false,
      semanticState: 'NOT_REQUESTED',
      reviewState: 'UNREVIEWED',
      sourceState: 'AVAILABLE',
      contentVisibility: 'FULL',
      id: 'user-0001',
      content: null,
      rowVersion: 0,
      reviewVersion: 0,
      initialRowEvaluationId: null,
      latestRowEvaluationId: null,
      latestRevisionNumber: null,
      latestRevisionStatus: null,
      inputTokens: 0,
      outputTokens: 0,
      processingDurationMillis: 0,
      completedChecks: 0,
      totalChecks: 51,
      updatedAt: '2026-08-02T00:00:00Z',
      detailUrl: '/api/v1/push-evaluations/run/rows/row',
    };

    expect(row.content).toBeNull();
  });

  it('keeps exact LLM text independent from normalized snapshots', () => {
    const exchange: PushSemanticExchange = {
      contractVersion: 'push-score-explanation-v1',
      runId: '20000000-0000-0000-0000-000000000001',
      rowId: '30000000-0000-0000-0000-000000000001',
      rowEvaluationId: '40000000-0000-0000-0000-000000000001',
      stageAttemptId: '50000000-0000-0000-0000-000000000001',
      taskType: 'CLAIM_EXTRACT',
      attemptNumber: 1,
      attemptStatus: 'COMPLETED',
      failureReasonCode: null,
      startedAt: '2026-08-12T00:00:00Z',
      completedAt: '2026-08-12T00:00:01Z',
      retentionDeadline: '2026-08-12T01:00:00Z',
      requestState: 'AVAILABLE',
      requestReasonCode: null,
      request: null,
      llmRequestText: '[system]\nexact request',
      responseState: 'AVAILABLE',
      responseReasonCode: null,
      response: null,
      llmResponseText: '{"exact":true}',
      llmResponseUnavailableReason: null,
      rawProviderResponseStored: false,
      reasoningStored: false,
    };
    const canonicalSchema = pushQualityOpenApi.components.schemas
      .PushSemanticExchange;
    const auditSchema = pushQualityAuditOpenApi.components.schemas
      .PushSemanticExchangeV1;

    expect(exchange).toMatchObject({
      contractVersion: 'push-score-explanation-v1',
      request: null,
      llmRequestText: '[system]\nexact request',
      response: null,
      llmResponseText: '{"exact":true}',
    });
    expect(canonicalSchema.properties.contractVersion.enum)
      .toEqual(['push-score-explanation-v1']);
    expect(auditSchema.properties.contractVersion.enum)
      .toEqual(['push-score-explanation-v1']);
    for (const schema of [canonicalSchema, auditSchema]) {
      expect(schema.required).toEqual(expect.arrayContaining([
        'request',
        'llmRequestText',
        'response',
        'llmResponseText',
        'llmResponseUnavailableReason',
      ]));
      expect(schema.properties.request.nullable).toBe(true);
      expect(schema.properties.llmRequestText.nullable).toBe(true);
      expect(schema.properties.response.nullable).toBe(true);
      expect(schema.properties.llmResponseText.nullable).toBe(true);
      expect(schema.properties.rawProviderResponseStored.enum)
        .toEqual([false]);
      expect(schema.properties.reasoningStored.enum).toEqual([false]);
    }
  });
});
