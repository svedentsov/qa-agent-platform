import { describe, expect, it } from 'vitest';
import type {
  PushEvaluatorTriageMatrixCell,
  PushEvaluatorTriageMatrixColumn,
  PushEvaluatorTriageMatrixRow,
} from './pushQualityApiContract.generated';
import {
  filterPushTriageRows,
  groupPushTriageColumns,
  pushTriageCellRequiresAttention,
  pushTriageCellText,
  pushTriageCellTone,
  sortPushTriageRows,
  type PushTriageFilters,
} from './pushAuditTriageModel';

const cell = (
  evaluatorCode: string,
  overrides: Partial<PushEvaluatorTriageMatrixCell> = {},
): PushEvaluatorTriageMatrixCell => ({
  evaluatorOrdinal: 0,
  evaluatorCode,
  resultPresence: 'PRESENT',
  status: 'COMPLETED',
  score: 99,
  hasEvidence: true,
  ...overrides,
});

const row = (
  rowNumber: number,
  cells: PushEvaluatorTriageMatrixCell[],
  overrides: Partial<PushEvaluatorTriageMatrixRow> = {},
): PushEvaluatorTriageMatrixRow => ({
  row: {
    rowId: `row-${rowNumber}`,
    rowNumber,
    systemVerdict: 'PASS',
    effectiveVerdict: 'PASS',
    qualityScore: 99,
    maxSeverity: 'MINOR',
    requiresHumanReview: false,
    clusterId: null,
    clusterSize: 0,
    semanticNearDuplicate: false,
    semanticState: 'COMPLETED',
    reviewState: 'UNREVIEWED',
    sourceState: 'AVAILABLE',
    contentVisibility: 'FULL',
    id: `source-${rowNumber}`,
    content: {
      title: `Push ${rowNumber}`,
      description: `Description ${rowNumber}`,
      insightTitle: null,
      insightDescription: null,
    },
    rowVersion: 1,
    reviewVersion: 0,
    initialRowEvaluationId: null,
    latestRowEvaluationId: null,
    latestRevisionNumber: null,
    latestRevisionStatus: null,
    inputTokens: 0,
    outputTokens: 0,
    processingDurationMillis: 0,
    completedChecks: cells.length,
    totalChecks: cells.length,
    updatedAt: '2026-08-28T00:00:00Z',
    detailUrl: '',
  },
  attentionCount: cells.filter(item => pushTriageCellRequiresAttention(item, 95)).length,
  worstNumericScore: Math.min(...cells.flatMap(item => item.score ?? [])),
  cells,
  ...overrides,
});

const filters: PushTriageFilters = {
  query: '',
  attentionOnly: false,
  systemVerdict: '',
  effectiveVerdict: '',
  severity: '',
  reviewState: '',
  duplicate: '',
  clusterId: '',
  resultPresence: '',
  status: '',
  minimumScore: null,
  maximumScore: null,
};

describe('pushAuditTriageModel', () => {
  it('keeps absent results explicit instead of presenting a numeric zero', () => {
    const absent = cell('M-01', {
      resultPresence: 'ABSENT',
      status: 'NOT_CALCULATED',
      score: null,
      hasEvidence: false,
    });

    expect(pushTriageCellText(absent, 'score')).toBe('∅');
    expect(pushTriageCellTone(absent, 'score')).toBe('missing');
    expect(pushTriageCellRequiresAttention(absent, 95)).toBe(false);
  });

  it('applies cell filters to the loaded row population without losing row semantics', () => {
    const healthy = row(1, [cell('M-01')]);
    const failed = row(2, [cell('M-01', { status: 'FAILED', score: null })]);

    expect(filterPushTriageRows(
      [healthy, failed],
      { ...filters, status: 'FAILED' },
      95,
    )).toEqual([failed]);
    expect(filterPushTriageRows(
      [healthy, failed],
      { ...filters, query: 'push 1' },
      95,
    )).toEqual([healthy]);
  });

  it('sorts attention and low scores before healthy rows', () => {
    const healthy = row(1, [cell('M-01')]);
    const warning = row(2, [cell('M-01', { score: 79 })]);

    expect(sortPushTriageRows([healthy, warning], 'attention')[0]).toBe(warning);
    expect(sortPushTriageRows([healthy, warning], 'worst-score')[0]).toBe(warning);
  });

  it('applies verdict, review and duplicate/cluster row filters independently', () => {
    const unique = row(1, [cell('M-01')]);
    const clusteredBase = row(2, [cell('M-01')]);
    const clustered = {
      ...clusteredBase,
      row: {
        ...clusteredBase.row,
        systemVerdict: 'REVIEW',
        effectiveVerdict: 'BLOCK',
        reviewState: 'PENDING',
        semanticNearDuplicate: true,
        clusterId: 'C-128',
        clusterSize: 3,
      },
    };

    expect(filterPushTriageRows([unique, clustered], {
      ...filters,
      systemVerdict: 'REVIEW',
      effectiveVerdict: 'BLOCK',
      reviewState: 'PENDING',
      duplicate: 'NEAR_DUPLICATE',
      clusterId: 'C-128',
    }, 95)).toEqual([clustered]);
    expect(filterPushTriageRows([unique, clustered], {
      ...filters,
      duplicate: 'UNIQUE',
    }, 95)).toEqual([unique]);
  });

  it('keeps macro groups in the platform-defined order', () => {
    const columns: PushEvaluatorTriageMatrixColumn[] = [
      {
        evaluatorOrdinal: 1,
        evaluatorCode: 'BRAND-01',
        evaluatorName: 'Brand',
        evaluatorDescription: null,
        familyCode: 'BRAND',
        scoreGroupId: 'brand',
        expectedRows: 1,
        observedRows: 1,
        scoredRows: 1,
        notApplicableRows: 0,
        failedRows: 0,
        missingRows: 0,
        coveragePercent: 100,
        averageScore: 99,
        status: 'COMPLETED',
      },
      {
        evaluatorOrdinal: 0,
        evaluatorCode: 'STRUCT-01',
        evaluatorName: 'Structure',
        evaluatorDescription: null,
        familyCode: 'LENGTH',
        scoreGroupId: 'structure',
        expectedRows: 1,
        observedRows: 1,
        scoredRows: 1,
        notApplicableRows: 0,
        failedRows: 0,
        missingRows: 0,
        coveragePercent: 100,
        averageScore: 99,
        status: 'COMPLETED',
      },
    ];

    expect(groupPushTriageColumns(columns).map(item => item.definition.groupCode))
      .toEqual(['STRUCTURE', 'MARKETING_BRAND']);
  });
});
