import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';
import {
  PUSH_EVALUATOR_GROUPS,
  pushEvaluatorGroupCodeForFamily,
} from './pushQualityEvaluatorGroups';

export type PushDynamicsMode = 'ui-groups' | 'formula-groups';
export type PushDynamicsMetric = 'score' | 'delta' | 'coverage';

export type PushDynamicsCheck = {
  code: string;
  name: string;
  description: string | null;
  score: number | null;
  coverage: number | null;
  expectedRows: number;
  observedRows: number;
  scoredRows: number;
  notApplicableRows: number;
  failedRows: number;
  missingRows: number;
  inputTokens: number;
  outputTokens: number;
  durationMillis: number;
  status: PushEvaluatorResultSummaryItem['status'];
};

export type PushDynamicsStatusCounts = Record<
  PushEvaluatorResultSummaryItem['status'],
  number
>;

export type PushDynamicsPoint = {
  runId: string;
  occurredAt: string;
  segment: string;
  score: number | null;
  coverage: number | null;
  checkCount: number;
  expectedRows: number;
  observedRows: number;
  scoredRows: number;
  notApplicableRows: number;
  failedRows: number;
  missingRows: number;
  statusCounts: PushDynamicsStatusCounts;
  configuredWeightPercent: number | null;
  checks: PushDynamicsCheck[];
};

export type PushDynamicsLane = {
  id: string;
  label: string;
  points: PushDynamicsPoint[];
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const weightedAverage = (
  items: PushEvaluatorResultSummaryItem[],
): number | null => {
  const scored = items.filter(item => finite(item.averageScore) && item.scoredRows > 0);
  const weight = scored.reduce((total, item) => total + item.scoredRows, 0);
  if (weight === 0) return null;
  return scored.reduce(
    (total, item) => total + (item.averageScore ?? 0) * item.scoredRows,
    0,
  ) / weight;
};

const weightedCoverage = (
  items: PushEvaluatorResultSummaryItem[],
): number | null => {
  const expectedRows = items.reduce((total, item) => total + item.expectedRows, 0);
  if (expectedRows === 0) return null;
  const scoredRows = items.reduce((total, item) => total + item.scoredRows, 0);
  return (scoredRows / expectedRows) * 100;
};

const normalizePercent = (value: number | null): number | null => {
  if (!finite(value)) return null;
  return value >= 0 && value <= 1 ? value * 100 : value;
};

const checkFromSummary = (
  item: PushEvaluatorResultSummaryItem,
): PushDynamicsCheck => ({
  code: item.evaluatorCode,
  name: item.evaluatorName,
  description: item.evaluatorDescription,
  score: item.averageScore,
  coverage: item.coveragePercent,
  expectedRows: item.expectedRows,
  observedRows: item.observedRows,
  scoredRows: item.scoredRows,
  notApplicableRows: item.notApplicableRows,
  failedRows: item.failedRows,
  missingRows: item.missingRows,
  inputTokens: item.inputTokens,
  outputTokens: item.outputTokens,
  durationMillis: item.processingDurationMillis,
  status: item.status,
});

const aggregatePointFacts = (items: PushEvaluatorResultSummaryItem[]) => ({
  expectedRows: items.reduce((total, item) => total + item.expectedRows, 0),
  observedRows: items.reduce((total, item) => total + item.observedRows, 0),
  scoredRows: items.reduce((total, item) => total + item.scoredRows, 0),
  notApplicableRows: items.reduce(
    (total, item) => total + item.notApplicableRows,
    0,
  ),
  failedRows: items.reduce((total, item) => total + item.failedRows, 0),
  missingRows: items.reduce((total, item) => total + item.missingRows, 0),
  statusCounts: items.reduce<PushDynamicsStatusCounts>((counts, item) => {
    counts[item.status] += 1;
    return counts;
  }, { COMPLETED: 0, PARTIAL: 0, NOT_CALCULATED: 0 }),
});

const sortedChecks = (
  items: PushEvaluatorResultSummaryItem[],
): PushDynamicsCheck[] => items
  .map(checkFromSummary)
  .sort((left, right) => {
    if (left.score === null) return 1;
    if (right.score === null) return -1;
    return left.score - right.score || right.failedRows - left.failedRows;
  });

const pointBase = (
  run: PushEvaluationHistoryItem,
  segmentByRun: ReadonlyMap<string, string>,
) => ({
  runId: run.runId,
  occurredAt: run.completedAt ?? run.updatedAt ?? run.createdAt,
  segment: segmentByRun.get(run.runId) ?? 'unknown',
});

export const buildUiGroupLanes = (
  runs: PushEvaluationHistoryItem[],
  summariesByRun: ReadonlyMap<string, PushEvaluatorResultSummary>,
  segmentByRun: ReadonlyMap<string, string>,
): PushDynamicsLane[] => PUSH_EVALUATOR_GROUPS.map(group => ({
  id: group.groupCode,
  label: group.label,
  points: runs.map((run): PushDynamicsPoint => {
    const items = (summariesByRun.get(run.runId)?.items ?? []).filter(
      item => pushEvaluatorGroupCodeForFamily(item.familyCode) === group.groupCode,
    );
    return {
      ...pointBase(run, segmentByRun),
      ...aggregatePointFacts(items),
      score: weightedAverage(items),
      coverage: weightedCoverage(items),
      checkCount: items.length,
      configuredWeightPercent: null,
      checks: sortedChecks(items),
    };
  }),
}));

export const buildFormulaGroupLanes = (
  runs: PushEvaluationHistoryItem[],
  explanationsByRun: ReadonlyMap<string, PushScoreExplanationV1>,
  summariesByRun: ReadonlyMap<string, PushEvaluatorResultSummary>,
  segmentByRun: ReadonlyMap<string, string>,
): PushDynamicsLane[] => {
  const definitions = new Map<string, string>();
  [...runs].reverse().forEach((run) => {
    explanationsByRun.get(run.runId)?.numericScore?.groups.forEach((group) => {
      if (!definitions.has(group.groupId)) definitions.set(group.groupId, group.label);
    });
  });

  return Array.from(definitions, ([id, label]) => ({
    id,
    label,
    points: runs.map((run): PushDynamicsPoint => {
      const group = explanationsByRun.get(run.runId)?.numericScore?.groups.find(
        candidate => candidate.groupId === id,
      );
      const items = (summariesByRun.get(run.runId)?.items ?? []).filter(
        item => item.scoreGroupId === id,
      );
      return {
        ...pointBase(run, segmentByRun),
        ...aggregatePointFacts(items),
        score: group?.displayScore ?? group?.score ?? null,
        coverage: normalizePercent(group?.coverage ?? null),
        checkCount: items.length,
        configuredWeightPercent: group?.configuredWeightPercent ?? null,
        checks: sortedChecks(items),
      };
    }),
  }));
};

export const pushDynamicsDelta = (
  points: PushDynamicsPoint[],
  index: number,
): number | null => {
  const point = points[index];
  const baseline = points[index - 1];
  if (!point
    || !baseline
    || point.segment === 'unknown'
    || baseline.segment === 'unknown'
    || point.segment !== baseline.segment) return null;
  if (!finite(point.score) || !finite(baseline.score)) return null;
  return point.score - baseline.score;
};

export const pushDynamicsRunDelta = (
  runs: PushEvaluationHistoryItem[],
  index: number,
  segmentByRun: ReadonlyMap<string, string>,
): number | null => {
  const current = runs[index];
  const baseline = runs[index - 1];
  if (!current || !baseline) return null;
  const currentSegment = segmentByRun.get(current.runId);
  const baselineSegment = segmentByRun.get(baseline.runId);
  if (!currentSegment
    || !baselineSegment
    || currentSegment === 'unknown'
    || baselineSegment === 'unknown'
    || currentSegment !== baselineSegment) return null;
  if (!finite(current.totalScore) || !finite(baseline.totalScore)) return null;
  return current.totalScore - baseline.totalScore;
};

export const pushDynamicsMetricValue = (
  lane: PushDynamicsLane,
  index: number,
  metric: PushDynamicsMetric,
): number | null => {
  if (metric === 'delta') return pushDynamicsDelta(lane.points, index);
  const point = lane.points[index];
  return metric === 'coverage' ? point?.coverage ?? null : point?.score ?? null;
};

export const pushDynamicsCheckDelta = (
  lane: PushDynamicsLane,
  index: number,
  evaluatorCode: string,
): number | null => {
  const point = lane.points[index];
  const baseline = lane.points[index - 1];
  if (!point
    || !baseline
    || point.segment === 'unknown'
    || baseline.segment === 'unknown'
    || point.segment !== baseline.segment) return null;
  const current = point.checks.find(check => check.code === evaluatorCode)?.score;
  const previous = baseline.checks.find(check => check.code === evaluatorCode)?.score;
  return finite(current) && finite(previous) ? current - previous : null;
};

export const comparableSegments = (
  points: PushDynamicsPoint[],
): PushDynamicsPoint[][] => points.reduce<PushDynamicsPoint[][]>((segments, point) => {
  const current = segments.at(-1);
  if (!current
    || point.segment === 'unknown'
    || current[0]?.segment === 'unknown'
    || current[0]?.segment !== point.segment) segments.push([point]);
  else current.push(point);
  return segments;
}, []);
