import { describe, expect, it } from 'vitest';
import {
  pushInvestigationCellSelection,
  pushInvestigationExactDetailMatches,
  resolvePushInvestigationAggregateSelection,
  resolvePushInvestigationExactResult,
} from './pushQualityInvestigationSelection';
import { parsePushQualityInvestigationRoute } from './pushQualityInvestigationRoute';
import type {
  PushInvestigationAffectedRowsResponse,
  PushInvestigationHierarchyRow,
  PushQualityInvestigationResponse,
} from './pushQualityInvestigationTypes';
import type { PushRowDetail } from './types';

const hierarchyRows: PushInvestigationHierarchyRow[] = [
  { nodeId: 'group', nodeType: 'MACRO_GROUP', parentNodeId: null, code: 'LANGUAGE', name: 'Язык', depth: 0, hasChildren: true, cells: [] },
  { nodeId: 'family', nodeType: 'FAMILY', parentNodeId: 'group', code: 'tone', name: 'Тон', depth: 1, hasChildren: true, cells: [] },
  {
    nodeId: 'eval',
    nodeType: 'EVALUATOR',
    parentNodeId: 'family',
    code: 'RU_TONE_PUSH',
    name: 'Тон push',
    depth: 2,
    hasChildren: false,
    cells: [{
      runId: 'run-1',
      metricStatus: 'AVAILABLE',
      score: 92,
      delta: -0.18,
      populationCompatibilityStatus: 'COMPATIBLE',
      metricComparabilityStatus: 'COMPARABLE',
      coverageNumerator: 10,
      coverageDenominator: 10,
      coverageCode: 'rows',
      executionStatus: 'COMPLETED',
      systemVerdict: 'REVIEW',
      effectiveVerdict: 'REVIEW',
      frozenVersion: '2',
      affectedRowCount: 1,
      anomalyIds: ['anomaly-1'],
      selectionId: 'a'.repeat(64),
    }],
  },
];

const response = {
  selection: { candidateRunId: 'run-1' },
  hierarchyRows,
  anomalies: [],
} as PushQualityInvestigationResponse;

const affected = {
  selection: { runId: 'run-1' },
  items: [{
    rowId: 'row-1',
    rowNumber: 12,
    rowEvaluationId: 'row-evaluation-1',
    systemVerdict: 'REVIEW',
    effectiveVerdict: 'REVIEW',
    sourceState: 'AVAILABLE',
    contentVisibility: 'FULL',
    sourcePreviewAllowed: true,
    sourcePreview: 'Текст',
    results: [{
      evaluatorCode: 'RU_TONE_PUSH',
      rowEvaluationId: 'row-evaluation-1',
      status: 'COMPLETED',
      score: 92,
      reasonSummary: 'Причина',
      hasEvidence: true,
      rank: 1,
      rowDetailUrl: '',
    }],
  }],
} as PushInvestigationAffectedRowsResponse;

describe('pushQualityInvestigationSelection', () => {
  it('resolves aggregate selection from shareable evaluator code and server cell identity', () => {
    const route = parsePushQualityInvestigationRoute(
      '?candidateRunId=run-1&evaluatorCode=RU_TONE_PUSH',
    );

    expect(resolvePushInvestigationAggregateSelection(response, route)).toMatchObject({
      selectionId: 'a'.repeat(64),
      runId: 'run-1',
      row: { nodeId: 'eval' },
    });
  });

  it('writes the complete hierarchy path when a cell is selected', () => {
    expect(pushInvestigationCellSelection(hierarchyRows[2], 'run-1', hierarchyRows))
      .toMatchObject({
        candidateRunId: 'run-1',
        group: 'LANGUAGE',
        family: 'tone',
        evaluatorCode: 'RU_TONE_PUSH',
      });
  });

  it('opens exact evidence only for a result returned by the validated affected page', () => {
    const route = parsePushQualityInvestigationRoute(
      '?rowId=row-1&rowEvaluationId=row-evaluation-1&evaluatorCode=RU_TONE_PUSH&drawer=evidence',
    );
    const exact = resolvePushInvestigationExactResult(affected, route);

    expect(exact).toMatchObject({
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId: 'row-evaluation-1',
      evaluatorCode: 'RU_TONE_PUSH',
    });
    expect(resolvePushInvestigationExactResult(
      affected,
      parsePushQualityInvestigationRoute(
        '?rowId=row-1&rowEvaluationId=foreign&evaluatorCode=RU_TONE_PUSH&drawer=evidence',
      ),
    )).toBeNull();
  });

  it('keeps a result without rowEvaluationId visible but refuses to infer evidence', () => {
    const withoutExactResult: PushInvestigationAffectedRowsResponse = {
      ...affected,
      items: affected.items.map(row => ({
        ...row,
        rowEvaluationId: null,
        results: row.results.map(result => ({
          ...result,
          rowEvaluationId: null,
          rowDetailUrl: null,
          hasEvidence: false,
        })),
      })),
    };

    expect(resolvePushInvestigationExactResult(
      withoutExactResult,
      parsePushQualityInvestigationRoute(
        '?rowId=row-1&rowEvaluationId=row-evaluation-1&evaluatorCode=RU_TONE_PUSH&drawer=evidence',
      ),
    )).toBeNull();
  });

  it('rejects a row detail without the exact evaluator identity', () => {
    const exact = resolvePushInvestigationExactResult(
      affected,
      parsePushQualityInvestigationRoute(
        '?rowId=row-1&rowEvaluationId=row-evaluation-1&evaluatorCode=RU_TONE_PUSH&drawer=evidence',
      ),
    )!;
    const detail = {
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId: 'row-evaluation-1',
      displayMetrics: { evaluatorResults: [] },
    } as PushRowDetail;

    expect(pushInvestigationExactDetailMatches(detail, exact)).toBe(false);
  });
});
