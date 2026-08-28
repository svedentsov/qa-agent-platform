import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummaryItem,
} from './types';
import {
  pushEvaluatorGroupCodeForFamily,
  pushEvaluatorGroupLabel,
} from './pushQualityEvaluatorGroups';

export type PushRegressionGroupMode = 'ui-groups' | 'formula-groups';
export type PushRegressionRowState = 'REGRESSION' | 'IMPROVED' | 'STABLE';

export type PushRegressionEvaluatorRow = {
  code: string;
  name: string;
  familyCode: string;
  formulaGroupId: string;
  groupCode: string;
  groupLabel: string;
  baselineScore: number | null;
  candidateScore: number | null;
  delta: number | null;
  baselineCoverage: number | null;
  candidateCoverage: number | null;
  coverageDelta: number | null;
  expectedRows: number;
  observedRows: number;
  scoredRows: number;
  notApplicableRows: number;
  failedRows: number;
  missingRows: number;
  baselineTokens: number;
  candidateTokens: number;
  baselineDurationMillis: number;
  candidateDurationMillis: number;
  affectedRows: number;
  state: PushRegressionRowState;
};

export type PushWeightedContribution = {
  groupId: string;
  label: string;
  baseline: number;
  candidate: number;
  delta: number;
};

export type PushWeightedContributionResult = {
  available: boolean;
  reason: string | null;
  items: PushWeightedContribution[];
};

type NumericGroupLike = {
  groupId: string;
  label: string;
  weightedContribution: number | null;
};

type ScoreExplanationLike = {
  numericScore: {
    formulaDigest: string;
    scoreState: 'COMPLETE' | 'INCOMPLETE' | 'UNAVAILABLE';
    groups: NumericGroupLike[];
  } | null;
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const scoreDelta = (
  baseline: number | null | undefined,
  candidate: number | null | undefined,
  comparable: boolean,
): number | null => comparable && finite(baseline) && finite(candidate)
  ? candidate - baseline
  : null;

const rowState = (
  delta: number | null,
  coverageDelta: number | null,
  baseline: PushEvaluatorResultSummaryItem | undefined,
  candidate: PushEvaluatorResultSummaryItem | undefined,
): PushRegressionRowState => {
  const failedGrowth = (candidate?.failedRows ?? 0) - (baseline?.failedRows ?? 0);
  if ((finite(delta) && delta <= -0.25)
    || (finite(coverageDelta) && coverageDelta <= -1)
    || failedGrowth > 0) return 'REGRESSION';
  if ((finite(delta) && delta >= 0.25)
    || (finite(coverageDelta) && coverageDelta >= 1)
    || failedGrowth < 0) return 'IMPROVED';
  return 'STABLE';
};

const groupIdentity = (
  item: PushEvaluatorResultSummaryItem,
  mode: PushRegressionGroupMode,
): { code: string; label: string } => {
  if (mode === 'formula-groups') {
    return {
      code: item.scoreGroupId,
      label: item.scoreGroupId,
    };
  }
  const code = pushEvaluatorGroupCodeForFamily(item.familyCode);
  return { code, label: pushEvaluatorGroupLabel(code) };
};

export const buildPushRegressionRows = (
  baselineItems: readonly PushEvaluatorResultSummaryItem[],
  candidateItems: readonly PushEvaluatorResultSummaryItem[],
  comparable: boolean,
  mode: PushRegressionGroupMode,
): PushRegressionEvaluatorRow[] => {
  const baselineByCode = new Map(baselineItems.map(item => [item.evaluatorCode, item]));
  const candidateByCode = new Map(candidateItems.map(item => [item.evaluatorCode, item]));
  const codes = Array.from(new Set([
    ...baselineByCode.keys(),
    ...candidateByCode.keys(),
  ]));

  return codes.map((code): PushRegressionEvaluatorRow => {
    const baseline = baselineByCode.get(code);
    const candidate = candidateByCode.get(code);
    const identitySource = candidate ?? baseline!;
    const group = groupIdentity(identitySource, mode);
    const delta = scoreDelta(
      baseline?.averageScore,
      candidate?.averageScore,
      comparable,
    );
    const coverageDelta = scoreDelta(
      baseline?.coveragePercent,
      candidate?.coveragePercent,
      comparable,
    );
    const affectedRows = Math.max(
      Math.abs((candidate?.scoredRows ?? 0) - (baseline?.scoredRows ?? 0)),
      candidate?.failedRows ?? 0,
      candidate?.missingRows ?? 0,
    );
    return {
      code,
      name: identitySource.evaluatorName,
      familyCode: identitySource.familyCode,
      formulaGroupId: identitySource.scoreGroupId,
      groupCode: group.code,
      groupLabel: group.label,
      baselineScore: baseline?.averageScore ?? null,
      candidateScore: candidate?.averageScore ?? null,
      delta,
      baselineCoverage: baseline?.coveragePercent ?? null,
      candidateCoverage: candidate?.coveragePercent ?? null,
      coverageDelta,
      expectedRows: candidate?.expectedRows ?? baseline?.expectedRows ?? 0,
      observedRows: candidate?.observedRows ?? baseline?.observedRows ?? 0,
      scoredRows: candidate?.scoredRows ?? baseline?.scoredRows ?? 0,
      notApplicableRows: candidate?.notApplicableRows ?? baseline?.notApplicableRows ?? 0,
      failedRows: candidate?.failedRows ?? baseline?.failedRows ?? 0,
      missingRows: candidate?.missingRows ?? baseline?.missingRows ?? 0,
      baselineTokens: (baseline?.inputTokens ?? 0) + (baseline?.outputTokens ?? 0),
      candidateTokens: (candidate?.inputTokens ?? 0) + (candidate?.outputTokens ?? 0),
      baselineDurationMillis: baseline?.processingDurationMillis ?? 0,
      candidateDurationMillis: candidate?.processingDurationMillis ?? 0,
      affectedRows,
      state: rowState(delta, coverageDelta, baseline, candidate),
    };
  }).sort((left, right) => (
    left.groupLabel.localeCompare(right.groupLabel, 'ru')
    || (left.delta ?? 0) - (right.delta ?? 0)
    || left.name.localeCompare(right.name, 'ru')
  ));
};

export const buildPushWeightedContributions = (
  baseline: ScoreExplanationLike | null | undefined,
  candidate: ScoreExplanationLike | null | undefined,
  comparable: boolean,
): PushWeightedContributionResult => {
  if (!comparable) {
    return {
      available: false,
      reason: 'Вклад не рассчитывается для несовместимой пары запусков.',
      items: [],
    };
  }
  if (!baseline?.numericScore || !candidate?.numericScore) {
    return {
      available: false,
      reason: 'Для одного из запусков нет weighted score breakdown.',
      items: [],
    };
  }
  if (baseline.numericScore.scoreState === 'UNAVAILABLE'
    || candidate.numericScore.scoreState === 'UNAVAILABLE') {
    return {
      available: false,
      reason: 'Weighted score breakdown недоступен.',
      items: [],
    };
  }
  if (baseline.numericScore.formulaDigest !== candidate.numericScore.formulaDigest) {
    return {
      available: false,
      reason: 'Формулы score различаются; вклад нельзя вычитать как одну шкалу.',
      items: [],
    };
  }
  const baselineById = new Map(
    baseline.numericScore.groups.map(group => [group.groupId, group]),
  );
  const candidateIds = new Set(candidate.numericScore.groups.map(group => group.groupId));
  const sameGroups = baselineById.size === candidateIds.size
    && Array.from(baselineById.keys()).every(id => candidateIds.has(id));
  if (!sameGroups) {
    return {
      available: false,
      reason: 'Состав score-групп различается; waterfall скрыт.',
      items: [],
    };
  }
  const items = candidate.numericScore.groups.flatMap((group) => {
    const baselineGroup = baselineById.get(group.groupId);
    if (!finite(group.weightedContribution)
      || !finite(baselineGroup?.weightedContribution)) return [];
    return [{
      groupId: group.groupId,
      label: group.label,
      baseline: baselineGroup.weightedContribution,
      candidate: group.weightedContribution,
      delta: group.weightedContribution - baselineGroup.weightedContribution,
    }];
  });
  if (items.length === 0) {
    return {
      available: false,
      reason: 'В формуле нет доступных weighted contributions.',
      items: [],
    };
  }
  return {
    available: true,
    reason: null,
    items: items.sort((left, right) => Math.abs(right.delta) - Math.abs(left.delta)),
  };
};

export const previousComparablePushRunId = (
  runs: readonly PushEvaluationHistoryItem[],
  candidateRunId: string | null,
  segmentByRun: ReadonlyMap<string, string>,
): string | null => {
  const candidateIndex = runs.findIndex(run => run.runId === candidateRunId);
  if (candidateIndex <= 0) return null;
  const candidateSegment = segmentByRun.get(runs[candidateIndex]!.runId);
  if (!candidateSegment || candidateSegment === 'unknown') return null;
  for (let index = candidateIndex - 1; index >= 0; index -= 1) {
    const run = runs[index]!;
    if (segmentByRun.get(run.runId) === candidateSegment) return run.runId;
  }
  return null;
};

export const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);
