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
    expect(PUSH_QUALITY_API_VERSION).toBe('1.14.0');
    expect(Object.keys(PUSH_QUALITY_OPERATIONS)).toHaveLength(46);
    expect(new Set(Object.values(PUSH_QUALITY_OPERATIONS)
      .map(operation => `${operation.method} ${operation.path}`)).size).toBe(46);
    expect(PUSH_QUALITY_OPERATIONS.getPushEvaluationProfileV1Capabilities)
      .toMatchObject({ method: 'GET' });
    expect(PUSH_QUALITY_OPERATIONS.createPushProfileV1VersionDraft)
      .toMatchObject({ method: 'POST' });
    expect(PUSH_QUALITY_OPERATIONS.getPushScoreExplanation)
      .toMatchObject({ method: 'GET' });
    expect(PUSH_QUALITY_OPERATIONS.getPushSemanticExchange)
      .toMatchObject({ method: 'GET' });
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
      maskedUserId: 'u-***-0001',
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
