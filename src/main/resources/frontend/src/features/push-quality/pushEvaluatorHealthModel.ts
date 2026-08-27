import {
  PUSH_EVALUATOR_GROUPS,
  pushEvaluatorGroupCodeForFamily,
} from './pushQualityEvaluatorGroups';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

export type PushEvaluatorHealthState =
  | 'stable'
  | 'regressed'
  | 'incomplete'
  | 'failed'
  | 'version-changed';

export type PushEvaluatorHealthPoint = {
  runId: string;
  occurredAt: string;
  summary: PushEvaluatorResultSummaryItem | null;
  version: number | null;
  comparableRunId: string | null;
  delta: number | null;
  versionChanged: boolean;
  state: PushEvaluatorHealthState | 'missing';
};

export type PushEvaluatorHealthRow = {
  evaluatorCode: string;
  evaluatorName: string;
  evaluatorDescription: string | null;
  familyCode: string;
  scoreGroupId: string;
  groupCode: string;
  points: PushEvaluatorHealthPoint[];
  latestPoint: PushEvaluatorHealthPoint;
  volatility: number | null;
  unstable: boolean;
  state: PushEvaluatorHealthState;
};

export type PushEvaluatorHealthCounts = Record<
  PushEvaluatorHealthState,
  number
> & { total: number; unstable: number };

export type PushEvaluatorGroupHealthPoint = {
  runId: string;
  score: number | null;
  coverage: number | null;
  evaluatorCount: number;
};

export type PushEvaluatorGroupHealth = {
  groupCode: string;
  label: string;
  points: PushEvaluatorGroupHealthPoint[];
};

export type PushEvaluatorVersionIndex = ReadonlyMap<
  string,
  ReadonlyMap<string, number>
>;

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const occurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const standardDeviation = (values: number[]): number | null => {
  if (values.length < 3) return null;
  const mean = values.reduce((sum, value) => sum + value, 0) / values.length;
  const variance = values.reduce(
    (sum, value) => sum + ((value - mean) ** 2),
    0,
  ) / values.length;
  return Math.sqrt(variance);
};

const isUnstable = (values: number[], deviation: number | null): boolean => {
  if (values.length < 4 || deviation === null) return false;
  const spread = Math.max(...values) - Math.min(...values);
  return deviation >= 1.5 || spread >= 4;
};

const pointState = (
  summary: PushEvaluatorResultSummaryItem,
  delta: number | null,
  versionChanged: boolean,
): PushEvaluatorHealthState => {
  if (
    summary.status === 'NOT_CALCULATED'
    || (summary.failedRows > 0 && summary.scoredRows === 0)
  ) return 'failed';
  if (
    summary.status === 'PARTIAL'
    || summary.missingRows > 0
    || summary.coveragePercent < 80
  ) return 'incomplete';
  if (versionChanged) return 'version-changed';
  if (finite(delta) && delta <= -1) return 'regressed';
  return 'stable';
};

const evaluatorMetadata = (
  summaries: PushEvaluatorResultSummary[],
): Map<string, PushEvaluatorResultSummaryItem> => {
  const metadata = new Map<string, PushEvaluatorResultSummaryItem>();
  summaries.forEach(summary => summary.items.forEach(item => {
    metadata.set(item.evaluatorCode, item);
  }));
  return metadata;
};

export const buildPushEvaluatorHealthRows = (
  runs: readonly PushEvaluationHistoryItem[],
  summariesByRun: ReadonlyMap<string, PushEvaluatorResultSummary>,
  versionsByRun: PushEvaluatorVersionIndex = new Map(),
): PushEvaluatorHealthRow[] => {
  const orderedRuns = [...runs].sort(
    (left, right) => Date.parse(occurredAt(left)) - Date.parse(occurredAt(right)),
  );
  const summaries = orderedRuns.flatMap(run => {
    const summary = summariesByRun.get(run.runId);
    return summary ? [summary] : [];
  });
  const metadata = evaluatorMetadata(summaries);

  return [...metadata.values()].map((meta) => {
    const rawPoints = orderedRuns.map((run) => {
      const summary = summariesByRun.get(run.runId)?.items.find(
        item => item.evaluatorCode === meta.evaluatorCode,
      ) ?? null;
      return {
        runId: run.runId,
        occurredAt: occurredAt(run),
        summary,
        version: versionsByRun.get(run.runId)?.get(meta.evaluatorCode) ?? null,
      };
    });
    const allScores = rawPoints.flatMap(point => finite(point.summary?.averageScore)
      ? [point.summary.averageScore]
      : []);
    const volatility = standardDeviation(allScores);
    const unstable = isUnstable(allScores, volatility);
    const points: PushEvaluatorHealthPoint[] = rawPoints.map((point, index) => {
      if (!point.summary) {
        return {
          ...point,
          comparableRunId: null,
          delta: null,
          versionChanged: false,
          state: 'missing',
        };
      }
      const previousObserved = rawPoints.slice(0, index).reverse().find(
        candidate => candidate.summary !== null,
      );
      const versionChanged = Boolean(
        previousObserved
        && point.version !== null
        && previousObserved.version !== null
        && point.version !== previousObserved.version,
      );
      const previousComparable = rawPoints.slice(0, index).reverse().find(
        candidate => candidate.summary !== null && (
          point.version === null
          || candidate.version === null
          || candidate.version === point.version
        ),
      );
      const delta = finite(point.summary.averageScore)
        && finite(previousComparable?.summary?.averageScore)
        ? point.summary.averageScore - previousComparable.summary.averageScore
        : null;
      return {
        ...point,
        comparableRunId: previousComparable?.runId ?? null,
        delta,
        versionChanged,
        state: pointState(point.summary, delta, versionChanged),
      };
    });
    const latestPoint = [...points].reverse().find(
      point => point.summary !== null,
    )!;
    return {
      evaluatorCode: meta.evaluatorCode,
      evaluatorName: meta.evaluatorName,
      evaluatorDescription: meta.evaluatorDescription,
      familyCode: meta.familyCode,
      scoreGroupId: latestPoint.summary?.scoreGroupId ?? meta.scoreGroupId,
      groupCode: pushEvaluatorGroupCodeForFamily(meta.familyCode),
      points,
      latestPoint,
      volatility,
      unstable,
      state: latestPoint.state === 'missing' ? 'incomplete' : latestPoint.state,
    };
  });
};

export const summarizePushEvaluatorHealth = (
  rows: readonly PushEvaluatorHealthRow[],
): PushEvaluatorHealthCounts => rows.reduce<PushEvaluatorHealthCounts>(
  (counts, row) => ({
    ...counts,
    total: counts.total + 1,
    [row.state]: counts[row.state] + 1,
    unstable: counts.unstable + (row.unstable ? 1 : 0),
  }),
  {
    total: 0,
    stable: 0,
    regressed: 0,
    incomplete: 0,
    failed: 0,
    'version-changed': 0,
    unstable: 0,
  },
);

const weightedScore = (
  summaries: Array<PushEvaluatorResultSummaryItem | null>,
): number | null => {
  const scored = summaries.filter(
    (summary): summary is PushEvaluatorResultSummaryItem => Boolean(
      summary && finite(summary.averageScore) && summary.scoredRows > 0,
    ),
  );
  const weight = scored.reduce((sum, summary) => sum + summary.scoredRows, 0);
  if (weight === 0) return null;
  return scored.reduce(
    (sum, summary) => sum + (summary.averageScore! * summary.scoredRows),
    0,
  ) / weight;
};

const weightedCoverage = (
  summaries: Array<PushEvaluatorResultSummaryItem | null>,
): number | null => {
  const present = summaries.filter(
    (summary): summary is PushEvaluatorResultSummaryItem => summary !== null,
  );
  const expected = present.reduce((sum, summary) => sum + summary.expectedRows, 0);
  if (expected === 0) return null;
  const covered = present.reduce((sum, summary) => sum + summary.scoredRows, 0);
  return (covered / expected) * 100;
};

export const buildPushEvaluatorGroupHealth = (
  runs: readonly PushEvaluationHistoryItem[],
  rows: readonly PushEvaluatorHealthRow[],
): PushEvaluatorGroupHealth[] => PUSH_EVALUATOR_GROUPS.map(definition => {
  const groupRows = rows.filter(row => row.groupCode === definition.groupCode);
  return {
    groupCode: definition.groupCode,
    label: definition.label,
    points: runs.map((run, index) => {
      const summaries = groupRows.map(row => row.points[index]?.summary ?? null);
      return {
        runId: run.runId,
        score: weightedScore(summaries),
        coverage: weightedCoverage(summaries),
        evaluatorCount: summaries.filter(Boolean).length,
      };
    }),
  };
});

export const pushEvaluatorHealthPriority = (
  state: PushEvaluatorHealthState,
  unstable = false,
): number => ({
  failed: 0,
  incomplete: 1,
  regressed: 2,
  'version-changed': 3,
  stable: unstable ? 4 : 5,
}[state]);
