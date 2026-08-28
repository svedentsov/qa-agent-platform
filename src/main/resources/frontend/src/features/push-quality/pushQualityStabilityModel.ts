import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  pushEvaluatorGroupCodeForFamily,
  pushEvaluatorGroupLabelForFamily,
} from './pushQualityEvaluatorGroups';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

export type PushStabilityMetricKind =
  | 'batch-score'
  | 'review-block-share'
  | 'formula-group'
  | 'ui-group'
  | 'evaluator';

export type PushStabilityMetricSelection = {
  kind: PushStabilityMetricKind;
  entityId: string | null;
};

export type PushStabilityEntity = {
  id: string;
  label: string;
};

export type PushStabilityObservation = {
  runId: string;
  occurredAt: string;
  segment: string;
  runType: string;
  value: number | null;
  coveragePercent: number | null;
  expectedCount: number;
  scoredCount: number;
  executionPercent: number | null;
  completedChecks: number;
  totalChecks: number;
  totalRows: number;
  verdict: string | null;
};

export type PushStabilityLimits = {
  observationCount: number;
  movingRangeCount: number;
  centerLine: number;
  estimatedSigma: number;
  individualUcl: number;
  individualLcl: number;
  movingRangeCenter: number;
  movingRangeUcl: number;
  movingRangeLcl: number;
};

export type PushStabilitySignalKind =
  | 'OUTSIDE_LIMIT'
  | 'SHIFT'
  | 'TREND'
  | 'MR_SPIKE';

export type PushStabilitySignal = {
  id: string;
  kind: PushStabilitySignalKind;
  observationIndex: number;
  startIndex: number;
  direction: 'up' | 'down' | null;
  label: string;
  explanation: string;
  value: number;
  deltaToCenter: number;
};

export type PushStabilityAnalysis = {
  minimumObservations: number;
  limits: PushStabilityLimits | null;
  movingRanges: Array<number | null>;
  signals: PushStabilitySignal[];
};

export const PUSH_STABILITY_MINIMUM_OBSERVATIONS = 8;

const MOVING_RANGE_D2 = 1.128;
const MOVING_RANGE_D4 = 3.267;

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const weightedScore = (
  items: readonly PushEvaluatorResultSummaryItem[],
): number | null => {
  const scored = items.filter(item => finite(item.averageScore) && item.scoredRows > 0);
  const denominator = scored.reduce((sum, item) => sum + item.scoredRows, 0);
  if (denominator === 0) return null;
  return scored.reduce(
    (sum, item) => sum + (item.averageScore ?? 0) * item.scoredRows,
    0,
  ) / denominator;
};

const coverageFacts = (items: readonly PushEvaluatorResultSummaryItem[]) => {
  const expectedCount = items.reduce((sum, item) => sum + item.expectedRows, 0);
  const scoredCount = items.reduce((sum, item) => sum + item.scoredRows, 0);
  return {
    expectedCount,
    scoredCount,
    coveragePercent: expectedCount > 0 ? (scoredCount / expectedCount) * 100 : null,
  };
};

const metricFacts = (
  run: PushEvaluationHistoryItem,
  summary: PushEvaluatorResultSummary | undefined,
  explanation: PushScoreExplanationV1 | undefined,
  selection: PushStabilityMetricSelection,
): Pick<
  PushStabilityObservation,
  'value' | 'coveragePercent' | 'expectedCount' | 'scoredCount'
> => {
  const summaryItems = summary?.items ?? [];
  if (selection.kind === 'batch-score') {
    return { value: run.totalScore, ...coverageFacts(summaryItems) };
  }
  if (selection.kind === 'review-block-share') {
    const verdictRows = explanation?.verdicts.reduce(
      (sum, item) => sum + item.rowCount,
      0,
    ) ?? 0;
    const reviewRows = explanation?.verdicts.reduce(
      (sum, item) => sum + (
        item.verdict === 'REVIEW' || item.verdict === 'BLOCK' ? item.rowCount : 0
      ),
      0,
    ) ?? 0;
    const expectedCount = explanation?.totalRowCount ?? 0;
    return {
      value: verdictRows > 0 ? (reviewRows / verdictRows) * 100 : null,
      coveragePercent: expectedCount > 0 ? (verdictRows / expectedCount) * 100 : null,
      expectedCount,
      scoredCount: verdictRows,
    };
  }
  if (selection.kind === 'formula-group') {
    const group = explanation?.numericScore?.groups.find(
      candidate => candidate.groupId === selection.entityId,
    );
    const items = summaryItems.filter(item => item.scoreGroupId === selection.entityId);
    const facts = coverageFacts(items);
    return {
      value: group?.displayScore ?? group?.score ?? null,
      coveragePercent: facts.coveragePercent,
      expectedCount: facts.expectedCount,
      scoredCount: facts.scoredCount,
    };
  }
  if (selection.kind === 'ui-group') {
    const items = summaryItems.filter(item => (
      pushEvaluatorGroupCodeForFamily(item.familyCode) === selection.entityId
    ));
    return { value: weightedScore(items), ...coverageFacts(items) };
  }
  const evaluator = summaryItems.find(item => item.evaluatorCode === selection.entityId);
  const expectedCount = evaluator?.expectedRows ?? 0;
  const scoredCount = evaluator?.scoredRows ?? 0;
  return {
    value: evaluator?.averageScore ?? null,
    coveragePercent: expectedCount > 0 ? (scoredCount / expectedCount) * 100 : null,
    expectedCount,
    scoredCount,
  };
};

export const pushStabilityEntities = (
  kind: PushStabilityMetricKind,
  summaries: Iterable<PushEvaluatorResultSummary>,
  explanations: Iterable<PushScoreExplanationV1>,
): PushStabilityEntity[] => {
  const entities = new Map<string, string>();
  if (kind === 'formula-group') {
    Array.from(explanations).reverse().forEach(explanation => {
      explanation.numericScore?.groups.forEach(group => {
        if (!entities.has(group.groupId)) entities.set(group.groupId, group.label);
      });
    });
  } else if (kind === 'ui-group') {
    Array.from(summaries).reverse().forEach(summary => {
      summary.items.forEach(item => {
        const id = pushEvaluatorGroupCodeForFamily(item.familyCode);
        if (!entities.has(id)) {
          entities.set(id, pushEvaluatorGroupLabelForFamily(item.familyCode));
        }
      });
    });
  } else if (kind === 'evaluator') {
    Array.from(summaries).reverse().forEach(summary => {
      summary.items.forEach(item => {
        if (!entities.has(item.evaluatorCode)) {
          entities.set(item.evaluatorCode, item.evaluatorName);
        }
      });
    });
  }
  return Array.from(entities, ([id, label]) => ({ id, label }))
    .sort((left, right) => left.label.localeCompare(right.label, 'ru'));
};

export const buildPushStabilityObservations = (
  runs: readonly PushEvaluationHistoryItem[],
  summariesByRun: ReadonlyMap<string, PushEvaluatorResultSummary>,
  explanationsByRun: ReadonlyMap<string, PushScoreExplanationV1>,
  segmentByRun: ReadonlyMap<string, string>,
  selection: PushStabilityMetricSelection,
): PushStabilityObservation[] => runs.map(run => {
  const summary = summariesByRun.get(run.runId);
  const explanation = explanationsByRun.get(run.runId);
  const completedChecks = run.completedChecks ?? 0;
  const totalChecks = run.totalChecks ?? 0;
  return {
    runId: run.runId,
    occurredAt: run.completedAt ?? run.updatedAt ?? run.createdAt,
    segment: segmentByRun.get(run.runId) ?? 'unknown',
    runType: run.runType,
    ...metricFacts(run, summary, explanation, selection),
    executionPercent: totalChecks > 0 ? (completedChecks / totalChecks) * 100 : null,
    completedChecks,
    totalChecks,
    totalRows: run.totalRows,
    verdict: run.verdict,
  };
});

const pushSignal = (
  target: PushStabilitySignal[],
  signal: Omit<PushStabilitySignal, 'id'>,
): void => {
  target.push({
    ...signal,
    id: `${signal.kind}-${signal.startIndex}-${signal.observationIndex}`,
  });
};

const contiguousSideRuns = (
  values: Array<number | null>,
  center: number,
): Array<{ start: number; end: number; direction: 'up' | 'down' }> => {
  const result: Array<{ start: number; end: number; direction: 'up' | 'down' }> = [];
  let start = -1;
  let direction: 'up' | 'down' | null = null;
  const close = (end: number) => {
    if (start >= 0 && direction && end - start + 1 >= 8) {
      result.push({ start, end, direction });
    }
    start = -1;
    direction = null;
  };
  values.forEach((value, index) => {
    const nextDirection = finite(value)
      ? value > center ? 'up' : value < center ? 'down' : null
      : null;
    if (!nextDirection) {
      close(index - 1);
      return;
    }
    if (direction === nextDirection) return;
    close(index - 1);
    start = index;
    direction = nextDirection;
  });
  close(values.length - 1);
  return result;
};

const monotonicRuns = (
  values: Array<number | null>,
): Array<{ start: number; end: number; direction: 'up' | 'down' }> => {
  const result: Array<{ start: number; end: number; direction: 'up' | 'down' }> = [];
  let start = -1;
  let direction: 'up' | 'down' | null = null;
  const close = (end: number) => {
    if (start >= 0 && direction && end - start + 1 >= 6) {
      result.push({ start, end, direction });
    }
    start = -1;
    direction = null;
  };
  for (let index = 1; index < values.length; index += 1) {
    const previous = values[index - 1];
    const current = values[index];
    const nextDirection = finite(previous) && finite(current)
      ? current > previous ? 'up' : current < previous ? 'down' : null
      : null;
    if (!nextDirection) {
      close(index - 1);
      continue;
    }
    if (direction === nextDirection) continue;
    close(index - 1);
    start = index - 1;
    direction = nextDirection;
  }
  close(values.length - 1);
  return result;
};

export const analyzePushStability = (
  observations: readonly PushStabilityObservation[],
  minimumObservations = PUSH_STABILITY_MINIMUM_OBSERVATIONS,
): PushStabilityAnalysis => {
  const values = observations.map(observation => observation.value);
  const finiteValues = values.filter(finite);
  const movingRanges = values.map((value, index): number | null => {
    const previous = values[index - 1];
    return finite(value) && finite(previous) ? Math.abs(value - previous) : null;
  });
  const finiteRanges = movingRanges.filter(finite);
  if (finiteValues.length < minimumObservations
    || finiteRanges.length < minimumObservations - 1) {
    return { minimumObservations, limits: null, movingRanges, signals: [] };
  }

  const centerLine = finiteValues.reduce((sum, value) => sum + value, 0)
    / finiteValues.length;
  const movingRangeCenter = finiteRanges.reduce((sum, value) => sum + value, 0)
    / finiteRanges.length;
  const estimatedSigma = movingRangeCenter / MOVING_RANGE_D2;
  const limits: PushStabilityLimits = {
    observationCount: finiteValues.length,
    movingRangeCount: finiteRanges.length,
    centerLine,
    estimatedSigma,
    individualUcl: centerLine + 3 * estimatedSigma,
    individualLcl: centerLine - 3 * estimatedSigma,
    movingRangeCenter,
    movingRangeUcl: MOVING_RANGE_D4 * movingRangeCenter,
    movingRangeLcl: 0,
  };
  const signals: PushStabilitySignal[] = [];

  values.forEach((value, index) => {
    if (!finite(value)
      || (value <= limits.individualUcl && value >= limits.individualLcl)) return;
    pushSignal(signals, {
      kind: 'OUTSIDE_LIMIT',
      observationIndex: index,
      startIndex: index,
      direction: value > limits.individualUcl ? 'up' : 'down',
      label: value > limits.individualUcl ? 'Выход выше UCL' : 'Выход ниже LCL',
      explanation: 'Точка находится за трёхсигмовыми контрольными границами I-chart.',
      value,
      deltaToCenter: value - centerLine,
    });
  });

  contiguousSideRuns(values, centerLine).forEach(run => {
    const value = values[run.end];
    if (!finite(value)) return;
    pushSignal(signals, {
      kind: 'SHIFT',
      observationIndex: run.end,
      startIndex: run.start,
      direction: run.direction,
      label: `Сдвиг ${run.direction === 'up' ? 'выше' : 'ниже'} CL (${run.end - run.start + 1} точек)`,
      explanation: 'Не менее восьми последовательных значений лежат по одну сторону center line.',
      value,
      deltaToCenter: value - centerLine,
    });
  });

  monotonicRuns(values).forEach(run => {
    const value = values[run.end];
    if (!finite(value)) return;
    pushSignal(signals, {
      kind: 'TREND',
      observationIndex: run.end,
      startIndex: run.start,
      direction: run.direction,
      label: `Тренд ${run.direction === 'up' ? 'вверх' : 'вниз'} (${run.end - run.start + 1} точек)`,
      explanation: 'Не менее шести последовательных значений монотонно изменяются в одном направлении.',
      value,
      deltaToCenter: value - centerLine,
    });
  });

  movingRanges.forEach((range, index) => {
    if (!finite(range) || range <= limits.movingRangeUcl) return;
    pushSignal(signals, {
      kind: 'MR_SPIKE',
      observationIndex: index,
      startIndex: Math.max(0, index - 1),
      direction: null,
      label: 'Скачок moving range выше UCL',
      explanation: 'Размах между соседними наблюдениями превышает верхнюю границу MR-chart.',
      value: range,
      deltaToCenter: range - movingRangeCenter,
    });
  });

  const priority: Record<PushStabilitySignalKind, number> = {
    OUTSIDE_LIMIT: 0,
    SHIFT: 1,
    TREND: 2,
    MR_SPIKE: 3,
  };
  signals.sort((left, right) => (
    left.observationIndex - right.observationIndex
      || priority[left.kind] - priority[right.kind]
  ));

  return { minimumObservations, limits, movingRanges, signals };
};

export const pushStabilityMetricLabel = (
  selection: PushStabilityMetricSelection,
  entities: readonly PushStabilityEntity[],
): string => {
  if (selection.kind === 'batch-score') return 'Итоговый score аудита';
  if (selection.kind === 'review-block-share') return 'Доля REVIEW / BLOCK';
  const entity = entities.find(candidate => candidate.id === selection.entityId);
  const prefix = selection.kind === 'formula-group'
    ? 'Группа формулы'
    : selection.kind === 'ui-group'
      ? 'UI-макрогруппа'
      : 'Проверка';
  return entity ? `${prefix}: ${entity.label}` : prefix;
};
