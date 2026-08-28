import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummaryItem,
} from './types';

export type PushEfficiencyMetric = 'score' | 'delta' | 'state';
export type PushEfficiencyQuickView =
  | 'all'
  | 'expensive-stable'
  | 'regression-cost'
  | 'coverage-drop'
  | 'zero-token';

export type PushEfficiencyMetricState =
  | 'AVAILABLE'
  | 'PARTIAL'
  | 'N_A'
  | 'EMPTY';

export type PushEfficiencyGroupDefinition = {
  id: string;
  label: string;
  scoreOffset: number;
};

export type PushEfficiencyGroupPoint = {
  runId: string;
  segment: string;
  score: number | null;
  delta: number | null;
  coverage: number | null;
  state: PushEfficiencyMetricState;
};

export type PushEfficiencyGroupLane = PushEfficiencyGroupDefinition & {
  points: PushEfficiencyGroupPoint[];
};

export type PushEfficiencyEvaluatorRow = {
  code: string;
  name: string;
  description: string | null;
  groupId: string;
  familyCode: string;
  score: number | null;
  scoreDelta: number | null;
  coverage: number;
  coverageDelta: number | null;
  expectedRows: number;
  observedRows: number;
  scoredRows: number;
  notApplicableRows: number;
  failedRows: number;
  missingRows: number;
  affectedRows: number;
  totalTokens: number;
  durationMillis: number;
  costEstimateUsd: number;
  version: string;
  status: PushEvaluatorResultSummaryItem['status'];
  flags: Set<Exclude<PushEfficiencyQuickView, 'all'>>;
};

export const PUSH_EFFICIENCY_GROUPS: PushEfficiencyGroupDefinition[] = [
  { id: 'STRUCTURE', label: 'Структура', scoreOffset: 0.08 },
  { id: 'LANGUAGE_STYLE', label: 'Язык и стиль', scoreOffset: -0.42 },
  { id: 'PRESENTATION', label: 'Оформление', scoreOffset: 0.18 },
  { id: 'CONTEXT_DATA', label: 'Контекст и данные', scoreOffset: -0.12 },
  { id: 'MARKETING_BRAND', label: 'Маркетинг и бренд', scoreOffset: 0.02 },
  { id: 'SAFETY_ETHICS', label: 'Этика и риски', scoreOffset: -0.24 },
];

const DEMO_INPUT_USD_PER_TOKEN = 0.00000055;
const DEMO_OUTPUT_USD_PER_TOKEN = 0.00000346;

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const clamp = (value: number, minimum: number, maximum: number): number => (
  Math.max(minimum, Math.min(maximum, value))
);

const stableHash = (value: string): number => {
  let result = 2166136261;
  for (let index = 0; index < value.length; index += 1) {
    result ^= value.charCodeAt(index);
    result = Math.imul(result, 16777619);
  }
  return result >>> 0;
};

const signedNoise = (value: string, amplitude: number): number => (
  ((stableHash(value) % 2001) / 1000 - 1) * amplitude
);

export const estimatePushCostUsd = (
  inputTokens: number,
  outputTokens: number,
): number => Math.max(0, inputTokens) * DEMO_INPUT_USD_PER_TOKEN
  + Math.max(0, outputTokens) * DEMO_OUTPUT_USD_PER_TOKEN;

export const estimatePushRunCostUsd = (
  run: Pick<PushEvaluationHistoryItem, 'inputTokens' | 'outputTokens'>,
): number => estimatePushCostUsd(run.inputTokens, run.outputTokens);

export const pushEfficiencyCostPerRow = (
  run: Pick<PushEvaluationHistoryItem, 'inputTokens' | 'outputTokens' | 'processedRows' | 'totalRows'>,
): number | null => {
  const rows = run.processedRows || run.totalRows;
  return rows > 0 ? estimatePushRunCostUsd(run) / rows : null;
};

export const pushEfficiencyTokensPerRow = (
  run: Pick<PushEvaluationHistoryItem, 'totalTokens' | 'processedRows' | 'totalRows'>,
): number | null => {
  const rows = run.processedRows || run.totalRows;
  return rows > 0 ? run.totalTokens / rows : null;
};

export const previousComparableRunIndex = (
  runs: readonly PushEvaluationHistoryItem[],
  selectedIndex: number,
  segmentByRun: ReadonlyMap<string, string>,
): number | null => {
  const selected = runs[selectedIndex];
  if (!selected) return null;
  const selectedSegment = segmentByRun.get(selected.runId);
  if (!selectedSegment || selectedSegment === 'unknown') return null;
  for (let index = selectedIndex - 1; index >= 0; index -= 1) {
    const candidate = runs[index];
    if (candidate && segmentByRun.get(candidate.runId) === selectedSegment) return index;
  }
  return null;
};

const demoCoverage = (runId: string, groupId: string): number => (
  clamp(97.4 + signedNoise(`${runId}:${groupId}:coverage`, 2.8), 86, 100)
);

const metricState = (
  runId: string,
  groupId: string,
  coverage: number,
): PushEfficiencyMetricState => {
  const bucket = stableHash(`${runId}:${groupId}:state`) % 47;
  if (bucket === 0) return 'EMPTY';
  if (bucket === 1) return 'N_A';
  return coverage < 95 ? 'PARTIAL' : 'AVAILABLE';
};

export const buildPushEfficiencyGroupLanes = (
  runs: readonly PushEvaluationHistoryItem[],
  segmentByRun: ReadonlyMap<string, string>,
): PushEfficiencyGroupLane[] => PUSH_EFFICIENCY_GROUPS.map(group => {
  const points = runs.map((run): PushEfficiencyGroupPoint => {
    const coverage = demoCoverage(run.runId, group.id);
    const state = metricState(run.runId, group.id, coverage);
    const score = finite(run.totalScore) && state !== 'EMPTY' && state !== 'N_A'
      ? clamp(
        run.totalScore + group.scoreOffset
          + signedNoise(`${run.runId}:${group.id}:score`, 0.55),
        78,
        100,
      )
      : null;
    return {
      runId: run.runId,
      segment: segmentByRun.get(run.runId) ?? 'unknown',
      score,
      delta: null,
      coverage: state === 'EMPTY' ? null : coverage,
      state,
    };
  });

  points.forEach((point, index) => {
    const baseline = points[index - 1];
    if (!baseline
      || point.segment === 'unknown'
      || baseline.segment === 'unknown'
      || point.segment !== baseline.segment
      || !finite(point.score)
      || !finite(baseline.score)) return;
    point.delta = point.score - baseline.score;
  });

  return { ...group, points };
});

const demoAffectedRows = (
  item: PushEvaluatorResultSummaryItem,
  scoreDelta: number | null,
): number => {
  const direct = item.failedRows + item.missingRows;
  if (direct > 0) return Math.min(item.expectedRows, direct);
  if (!finite(scoreDelta) || Math.abs(scoreDelta) < 0.04) return 0;
  const rate = Math.min(0.65, Math.max(0.05, Math.abs(scoreDelta) / 3));
  return Math.max(1, Math.min(item.expectedRows, Math.round(item.expectedRows * rate)));
};

const demoVersion = (item: PushEvaluatorResultSummaryItem): string => {
  if (item.inputTokens + item.outputTokens === 0) return 'deterministic';
  const hash = stableHash(item.evaluatorCode);
  return `v${1 + (hash % 3)}.${hash % 5}.${hash % 2}`;
};

export const buildPushEfficiencyEvaluatorRows = (
  current: readonly PushEvaluatorResultSummaryItem[],
  baseline: readonly PushEvaluatorResultSummaryItem[],
): PushEfficiencyEvaluatorRow[] => {
  const baselineByCode = new Map(baseline.map(item => [item.evaluatorCode, item]));
  const costs = current.map(item => estimatePushCostUsd(item.inputTokens, item.outputTokens));
  const sortedCosts = [...costs].sort((left, right) => left - right);
  const expensiveThreshold = sortedCosts.length > 0
    ? sortedCosts[Math.floor(sortedCosts.length * 0.75)] ?? 0
    : 0;

  return current.map((item, index) => {
    const previous = baselineByCode.get(item.evaluatorCode);
    const scoreDelta = finite(item.averageScore) && finite(previous?.averageScore)
      ? item.averageScore - previous.averageScore
      : null;
    const coverageDelta = previous
      ? item.coveragePercent - previous.coveragePercent
      : null;
    const totalTokens = item.inputTokens + item.outputTokens;
    const costEstimateUsd = costs[index] ?? 0;
    const affectedRows = demoAffectedRows(item, scoreDelta);
    const flags = new Set<Exclude<PushEfficiencyQuickView, 'all'>>();
    if (costEstimateUsd >= expensiveThreshold
      && finite(scoreDelta)
      && Math.abs(scoreDelta) <= 0.1) {
      flags.add('expensive-stable');
    }
    if (finite(scoreDelta) && scoreDelta < -0.05 && costEstimateUsd >= expensiveThreshold) {
      flags.add('regression-cost');
    }
    if (finite(coverageDelta) && coverageDelta < -5) flags.add('coverage-drop');
    if (totalTokens === 0) flags.add('zero-token');

    return {
      code: item.evaluatorCode,
      name: item.evaluatorName,
      description: item.evaluatorDescription,
      groupId: item.scoreGroupId,
      familyCode: item.familyCode,
      score: item.averageScore,
      scoreDelta,
      coverage: item.coveragePercent,
      coverageDelta,
      expectedRows: item.expectedRows,
      observedRows: item.observedRows,
      scoredRows: item.scoredRows,
      notApplicableRows: item.notApplicableRows,
      failedRows: item.failedRows,
      missingRows: item.missingRows,
      affectedRows,
      totalTokens,
      durationMillis: item.processingDurationMillis,
      costEstimateUsd,
      version: demoVersion(item),
      status: item.status,
      flags,
    };
  }).sort((left, right) => {
    const leftDelta = left.scoreDelta ?? Number.POSITIVE_INFINITY;
    const rightDelta = right.scoreDelta ?? Number.POSITIVE_INFINITY;
    return leftDelta - rightDelta
      || right.failedRows - left.failedRows
      || right.costEstimateUsd - left.costEstimateUsd;
  });
};

export const filterPushEfficiencyRows = (
  rows: readonly PushEfficiencyEvaluatorRow[],
  view: PushEfficiencyQuickView,
): PushEfficiencyEvaluatorRow[] => view === 'all'
  ? [...rows]
  : rows.filter(row => row.flags.has(view));
