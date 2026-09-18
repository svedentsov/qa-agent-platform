import { describe, expect, it } from 'vitest';
import {
  buildPushInvestigationTimelineLines,
  filterPushInvestigationRuns,
  formatPushInvestigationDenominator,
  pushInvestigationCellAccessibleName,
  pushInvestigationCellText,
  pushInvestigationEvaluatorScorePresentation,
  pushInvestigationHasVersionMismatch,
  pushInvestigationSummaryFactText,
  visiblePushInvestigationHierarchyRows,
} from './pushQualityInvestigationModel';
import type {
  PushInvestigationCell,
  PushInvestigationHierarchyRow,
  PushInvestigationRun,
  PushInvestigationSummaryFact,
} from './pushQualityInvestigationTypes';

const run = (
  runId: string,
  segmentId: string,
  score: number | null,
): PushInvestigationRun => ({
  runId,
  shortLabel: runId,
  occurredAt: '2026-08-20T10:00:00Z',
  completedAt: '2026-08-20T10:01:00Z',
  sourceFilename: 'audit.csv',
  sourceState: 'AVAILABLE',
  runType: 'BATCH',
  status: 'COMPLETED',
  systemBatchVerdict: 'PASS',
  effectiveBatchVerdict: 'PASS',
  score: { status: score == null ? 'NOT_CALCULATED' : 'AVAILABLE', value: score },
  formulaCoverage: { status: 'AVAILABLE', numerator: 10, denominator: 10, percent: 100, denominatorCode: 'rows' },
  executionCompleteness: { status: 'AVAILABLE', numerator: 10, denominator: 10, percent: 100, denominatorCode: 'checks' },
  configFingerprint: 'config',
  populationFingerprint: 'population',
  segmentId,
  profileId: 'profile',
  profileVersion: 'v1',
  baselineRunId: null,
  populationCompatibilityStatus: 'COMPATIBLE',
  populationCompatibilityReason: null,
  resultUrl: '',
});

const cell = (overrides: Partial<PushInvestigationCell> = {}): PushInvestigationCell => ({
  runId: 'run-1',
  metricStatus: 'AVAILABLE',
  score: 98,
  delta: -0.18,
  populationCompatibilityStatus: 'COMPATIBLE',
  metricComparabilityStatus: 'COMPARABLE',
  coverageNumerator: 10,
  coverageDenominator: 10,
  coverageCode: 'rows',
  executionStatus: 'COMPLETED',
  systemVerdict: 'PASS',
  effectiveVerdict: 'PASS',
  frozenVersion: 'v2',
  affectedRowCount: 3,
  anomalyIds: [],
  selectionId: 'a'.repeat(64),
  ...overrides,
});

describe('pushQualityInvestigationModel', () => {
  it('never connects score lines across a segment boundary or missing value', () => {
    const lines = buildPushInvestigationTimelineLines([
      run('r1', 's1', 96),
      run('r2', 's1', 97),
      run('r3', 's1', null),
      run('r4', 's2', 98),
    ]);

    expect(lines.map(line => line.points.map(point => point.run.runId))).toEqual([
      ['r1', 'r2'],
      ['r4'],
    ]);
  });

  it('shows incompatibility instead of presenting missing delta as zero', () => {
    expect(pushInvestigationCellText(cell({
      delta: null,
      populationCompatibilityStatus: 'COMPATIBLE',
      metricComparabilityStatus: 'INCOMPATIBLE',
    }), 'delta')).toBe('несовместимо');
    expect(pushInvestigationCellText(cell({
      populationCompatibilityStatus: 'DIFFERENT',
      metricComparabilityStatus: 'COMPARABLE',
    }), 'delta')).toBe('иная популяция');
    expect(pushInvestigationCellText(cell({
      populationCompatibilityStatus: 'NO_BASELINE',
      metricComparabilityStatus: 'NO_BASELINE',
    }), 'delta')).toBe('нет базового запуска');
  });

  it('searches the loaded run metadata without claiming source-content search', () => {
    const runs = [run('r15', 'segment-a', 98), run('r16', 'segment-b', 99)];
    runs[1] = {
      ...runs[1],
      sourceFilename: 'push-sber-26-08.csv',
      profileId: 'profile-ru',
    };

    expect(filterPushInvestigationRuns(runs, 'push-sber')).toEqual([runs[1]]);
    expect(filterPushInvestigationRuns(runs, 'profile-ru')).toEqual([runs[1]]);
    expect(filterPushInvestigationRuns(runs, 'unknown')).toEqual([]);
  });

  it('keeps partial metrics explicit and preserves the complete coverage denominator', () => {
    expect(pushInvestigationCellText(cell({
      metricStatus: 'PARTIAL',
      score: 42,
      delta: -0.4,
      coverageNumerator: 8,
      coverageDenominator: 10,
      coverageCode: 'eligible_rows',
    }), 'score')).toBe('частично');
    expect(pushInvestigationCellText(cell({
      metricStatus: 'PARTIAL',
      delta: -0.4,
    }), 'delta')).toBe('частично');
    expect(pushInvestigationCellText(cell({
      metricStatus: 'AVAILABLE',
      coverageNumerator: 8,
      coverageDenominator: 10,
      coverageCode: 'eligible_rows',
    }), 'coverage')).toBe('8/10 · 80% · eligible_rows');
    expect(formatPushInvestigationDenominator({
      status: 'PARTIAL',
      numerator: 8,
      denominator: 10,
      percent: 80,
      denominatorCode: 'eligible_rows',
    })).toBe('частично · 8/10 · 80% · eligible_rows');
  });

  it('announces metric status and partial coverage denominator without presenting it as complete', () => {
    const hierarchyRow: PushInvestigationHierarchyRow = {
      nodeId: 'eval',
      nodeType: 'EVALUATOR',
      parentNodeId: null,
      code: 'TOV_CONCISE_STYLE',
      name: 'Лаконичность',
      depth: 0,
      hasChildren: false,
      cells: [],
    };
    const accessibleName = pushInvestigationCellAccessibleName(
      hierarchyRow,
      run('r16', 's1', 99.5),
      cell({
        metricStatus: 'PARTIAL',
        coverageNumerator: 8,
        coverageDenominator: 10,
        coverageCode: 'eligible_rows',
      }),
      'coverage',
    );

    expect(accessibleName).toContain('coverage: частично');
    expect(accessibleName).toContain('статус метрики: частично');
    expect(accessibleName).toContain('8/10 · 80% · eligible_rows');
  });

  it('announces an unavailable affected-row count without exposing a null literal', () => {
    const hierarchyRow: PushInvestigationHierarchyRow = {
      nodeId: 'eval',
      nodeType: 'EVALUATOR',
      parentNodeId: null,
      code: 'TOV_CONCISE_STYLE',
      name: 'Лаконичность',
      depth: 0,
      hasChildren: false,
      cells: [],
    };

    const accessibleName = pushInvestigationCellAccessibleName(
      hierarchyRow,
      run('r16', 's1', 99.5),
      cell({ affectedRowCount: null }),
      'delta',
    );

    expect(accessibleName).toContain('число затронутых строк недоступно');
    expect(accessibleName).not.toContain('null');
  });

  it('compares the numeric frozen evaluator version without treating its fingerprint as a mismatch', () => {
    expect(pushInvestigationHasVersionMismatch('v42:afa393f7', 42)).toBe(false);
    expect(pushInvestigationHasVersionMismatch('v41:afa393f7', 42)).toBe(true);
    expect(pushInvestigationHasVersionMismatch('LEGACY_UNKNOWN', 42)).toBe(false);
  });

  it('does not substitute an aggregate row score when the exact evaluator has no score', () => {
    expect(pushInvestigationEvaluatorScorePresentation(null)).toEqual({
      value: '—',
      context: 'без числовой оценки',
    });
    expect(pushInvestigationEvaluatorScorePresentation(0)).toEqual({
      value: '0,0',
      context: 'из 100',
    });
  });

  it('formats the server-owned investigation summary codes with their values', () => {
    const runs = [run('r01', 's1', 98.1), run('r02', 's1', 98.3)];
    const fact = (
      code: string,
      parameters: Record<string, unknown>,
    ): PushInvestigationSummaryFact => ({
      code,
      severity: 'neutral',
      runId: 'r02',
      baselineRunId: 'r01',
      nodeId: null,
      parameters,
    });

    expect(pushInvestigationSummaryFactText(fact('OVERALL_SCORE_CHANGED', {
      candidate: '98.300',
      baseline: '98.100',
      delta: '0.200',
    }), runs)).toBe('Итоговая оценка r02: 98,30; r01: 98,10; Δ +0,20.');
    expect(pushInvestigationSummaryFactText(fact('LARGEST_CONFIRMED_REGRESSION', {
      evaluatorCode: 'TOV_CONCISE_STYLE',
      delta: '-5.250',
    }), runs)).toBe('Наибольшее подтверждённое снижение: TOV_CONCISE_STYLE, Δ −5,25.');
    expect(pushInvestigationSummaryFactText(fact('EFFECTIVE_VERDICT', {
      verdict: 'REVIEW',
    }), runs)).toBe('Итоговый вердикт r02: Нужна проверка.');
    expect(pushInvestigationSummaryFactText(fact('NO_COMPARABLE_BASELINE', {
      reason: 'NO_PRIOR_COMPATIBLE_RUN',
    }), runs)).toBe('Сравнение недоступно: в сегменте нет предыдущего совместимого запуска.');
  });

  it('keeps collapsed descendants hidden and reveals matching ancestors during search', () => {
    const rows: PushInvestigationHierarchyRow[] = [
      { nodeId: 'root', nodeType: 'MACRO_GROUP', parentNodeId: null, code: 'LANGUAGE', name: 'Язык', depth: 0, hasChildren: true, cells: [] },
      { nodeId: 'family', nodeType: 'FAMILY', parentNodeId: 'root', code: 'tone', name: 'Тон', depth: 1, hasChildren: true, cells: [] },
      { nodeId: 'eval', nodeType: 'EVALUATOR', parentNodeId: 'family', code: 'RU_TONE_PUSH', name: 'Тон push', depth: 2, hasChildren: false, cells: [] },
    ];

    expect(visiblePushInvestigationHierarchyRows(rows, new Set(), '').map(row => row.nodeId))
      .toEqual(['root']);
    expect(visiblePushInvestigationHierarchyRows(rows, new Set(), 'RU_TONE').map(row => row.nodeId))
      .toEqual(['root', 'family', 'eval']);
  });
});
