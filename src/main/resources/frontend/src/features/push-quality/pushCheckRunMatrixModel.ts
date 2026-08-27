import {
  PUSH_EVALUATOR_GROUPS,
  pushEvaluatorGroupCodeForFamily,
  pushEvaluatorGroupLabelForFamily,
} from './pushQualityEvaluatorGroups';
import { pushQualityScoreCellTone } from './pushQualityScoreCellTone';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

export type PushCheckMatrixMetric = 'delta' | 'score' | 'state';

export type PushCheckMatrixCellState =
  | 'completed'
  | 'partial'
  | 'failed'
  | 'not-calculated'
  | 'missing';

export type PushCheckMatrixCellDisplayKind =
  | 'value'
  | 'no-baseline'
  | 'failed'
  | 'not-calculated'
  | 'missing-result';

export type PushCheckMatrixPoint = {
  runId: string;
  occurredAt: string;
  summary: PushEvaluatorResultSummaryItem | null;
  segment: string | null;
  baselineRunId: string | null;
  delta: number | null;
  version: number | null;
  versionChanged: boolean;
  state: PushCheckMatrixCellState;
};

export type PushCheckMatrixRow = {
  evaluatorCode: string;
  evaluatorName: string;
  evaluatorDescription: string | null;
  familyCode: string;
  scoreGroupId: string;
  groupCode: string;
  groupLabel: string;
  points: PushCheckMatrixPoint[];
  latestPoint: PushCheckMatrixPoint;
  worstDelta: number | null;
};

export type PushCheckMatrixHierarchyGroup = {
  groupCode: string;
  label: string;
  count: number;
  families: Array<{
    familyCode: string;
    label: string;
    count: number;
  }>;
};

export type PushCheckMatrixVersionIndex = ReadonlyMap<
  string,
  ReadonlyMap<string, number>
>;

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

export const pushCheckMatrixRunOccurredAt = (
  run: PushEvaluationHistoryItem,
): string => run.completedAt ?? run.updatedAt ?? run.createdAt;

const pointState = (
  summary: PushEvaluatorResultSummaryItem | null,
): PushCheckMatrixCellState => {
  if (!summary) return 'missing';
  if (
    summary.status === 'NOT_CALCULATED'
    && summary.failedRows > 0
  ) return 'failed';
  if (summary.status === 'NOT_CALCULATED') return 'not-calculated';
  if (
    summary.status === 'PARTIAL'
    || summary.failedRows > 0
    || summary.missingRows > 0
  ) return 'partial';
  return 'completed';
};

const evaluatorMetadata = (
  runs: readonly PushEvaluationHistoryItem[],
  summariesByRun: ReadonlyMap<string, PushEvaluatorResultSummary>,
): Map<string, PushEvaluatorResultSummaryItem> => {
  const result = new Map<string, PushEvaluatorResultSummaryItem>();
  runs.forEach(run => summariesByRun.get(run.runId)?.items.forEach(item => {
    result.set(item.evaluatorCode, item);
  }));
  return result;
};

const groupOrder = new Map(
  PUSH_EVALUATOR_GROUPS.map((group, index) => [group.groupCode, index]),
);

export const buildPushCheckMatrixRows = (
  runs: readonly PushEvaluationHistoryItem[],
  summariesByRun: ReadonlyMap<string, PushEvaluatorResultSummary>,
  segmentByRun: ReadonlyMap<string, string>,
  versionsByRun: PushCheckMatrixVersionIndex = new Map(),
): PushCheckMatrixRow[] => {
  const orderedRuns = [...runs].sort(
    (left, right) => Date.parse(pushCheckMatrixRunOccurredAt(left))
      - Date.parse(pushCheckMatrixRunOccurredAt(right)),
  );
  const metadata = evaluatorMetadata(orderedRuns, summariesByRun);

  return [...metadata.values()].map((meta) => {
    const raw = orderedRuns.map((run) => ({
      runId: run.runId,
      occurredAt: pushCheckMatrixRunOccurredAt(run),
      summary: summariesByRun.get(run.runId)?.items.find(
        item => item.evaluatorCode === meta.evaluatorCode,
      ) ?? null,
      segment: segmentByRun.get(run.runId) ?? null,
      version: versionsByRun.get(run.runId)?.get(meta.evaluatorCode) ?? null,
    }));

    const points: PushCheckMatrixPoint[] = raw.map((point, index) => {
      const previousObserved = raw.slice(0, index).reverse().find(
        candidate => candidate.summary !== null,
      );
      const previousComparable = point.segment
        ? raw.slice(0, index).reverse().find(candidate => (
          candidate.summary !== null && candidate.segment === point.segment
        ))
        : undefined;
      const delta = finite(point.summary?.averageScore)
        && finite(previousComparable?.summary?.averageScore)
        ? point.summary.averageScore - previousComparable.summary.averageScore
        : null;
      const versionChanged = Boolean(
        previousObserved
        && point.version !== null
        && previousObserved.version !== null
        && point.version !== previousObserved.version,
      );
      return {
        ...point,
        baselineRunId: previousComparable?.runId ?? null,
        delta,
        versionChanged,
        state: pointState(point.summary),
      };
    });
    const latestPoint = [...points].reverse().find(point => point.summary) ?? points.at(-1)!;
    const deltas = points.flatMap(point => finite(point.delta) ? [point.delta] : []);
    return {
      evaluatorCode: meta.evaluatorCode,
      evaluatorName: meta.evaluatorName,
      evaluatorDescription: meta.evaluatorDescription,
      familyCode: meta.familyCode,
      scoreGroupId: meta.scoreGroupId,
      groupCode: pushEvaluatorGroupCodeForFamily(meta.familyCode),
      groupLabel: pushEvaluatorGroupLabelForFamily(meta.familyCode),
      points,
      latestPoint,
      worstDelta: deltas.length > 0 ? Math.min(...deltas) : null,
    };
  }).sort((left, right) => (
    (groupOrder.get(left.groupCode) ?? Number.MAX_SAFE_INTEGER)
      - (groupOrder.get(right.groupCode) ?? Number.MAX_SAFE_INTEGER)
    || left.familyCode.localeCompare(right.familyCode, 'ru')
    || left.evaluatorName.localeCompare(right.evaluatorName, 'ru')
  ));
};

export const buildPushCheckMatrixHierarchy = (
  rows: readonly PushCheckMatrixRow[],
): PushCheckMatrixHierarchyGroup[] => PUSH_EVALUATOR_GROUPS.flatMap((group) => {
  const groupRows = rows.filter(row => row.groupCode === group.groupCode);
  if (groupRows.length === 0) return [];
  const families = [...new Set(groupRows.map(row => row.familyCode))]
    .sort((left, right) => left.localeCompare(right, 'ru'))
    .map(familyCode => ({
      familyCode,
      label: familyCode,
      count: groupRows.filter(row => row.familyCode === familyCode).length,
    }));
  return [{
    groupCode: group.groupCode,
    label: group.label,
    count: groupRows.length,
    families,
}];
});

export const pushCheckMatrixCellDisplayKind = (
  point: PushCheckMatrixPoint,
  metric: PushCheckMatrixMetric,
): PushCheckMatrixCellDisplayKind => {
  if (!point.summary) return 'missing-result';
  if (point.state === 'failed') return 'failed';
  if (point.state === 'not-calculated') return 'not-calculated';
  if (metric === 'delta' && !finite(point.delta)) return 'no-baseline';
  return 'value';
};

export const pushCheckMatrixCellTone = (
  point: PushCheckMatrixPoint,
  metric: PushCheckMatrixMetric,
): 'excellent' | 'good' | 'neutral' | 'watch' | 'risk' | 'missing' => {
  if (!point.summary || point.state === 'not-calculated') return 'missing';
  if (point.state === 'failed') return 'risk';
  if (point.state === 'partial' && metric === 'state') return 'watch';
  if (metric === 'delta') {
    if (!finite(point.delta)) return 'missing';
    if (point.delta <= -0.1) return 'risk';
    if (point.delta < -0.02) return 'watch';
    if (point.delta >= 0.1) return 'excellent';
    if (point.delta > 0.02) return 'good';
    return 'neutral';
  }
  if (metric === 'state') return point.state === 'completed' ? 'good' : 'watch';
  return pushQualityScoreCellTone(point.summary.averageScore);
};

export const pushCheckMatrixStatusMatches = (
  row: PushCheckMatrixRow,
  status: string,
): boolean => {
  if (status === 'all') return true;
  if (status === 'changed') {
    return row.points.some(point => finite(point.delta) && Math.abs(point.delta) >= 0.02);
  }
  if (status === 'regressed') {
    return row.points.some(point => finite(point.delta) && point.delta <= -0.02);
  }
  return row.points.some(point => point.state === status);
};

export const pushCheckMatrixSortRows = (
  rows: readonly PushCheckMatrixRow[],
  sort: string,
): PushCheckMatrixRow[] => [...rows].sort((left, right) => {
  if (sort === 'regression') {
    return (left.worstDelta ?? Number.POSITIVE_INFINITY)
      - (right.worstDelta ?? Number.POSITIVE_INFINITY)
      || left.evaluatorName.localeCompare(right.evaluatorName, 'ru');
  }
  if (sort === 'score') {
    return (left.latestPoint.summary?.averageScore ?? Number.POSITIVE_INFINITY)
      - (right.latestPoint.summary?.averageScore ?? Number.POSITIVE_INFINITY)
      || left.evaluatorName.localeCompare(right.evaluatorName, 'ru');
  }
  return left.evaluatorName.localeCompare(right.evaluatorName, 'ru');
});
