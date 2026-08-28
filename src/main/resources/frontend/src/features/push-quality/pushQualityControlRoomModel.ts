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

export type PushControlRoomCheckChange = {
  evaluatorCode: string;
  evaluatorName: string;
  evaluatorDescription: string | null;
  groupCode: string;
  groupLabel: string;
  currentScore: number | null;
  baselineScore: number | null;
  delta: number | null;
  currentCoverage: number | null;
  baselineCoverage: number | null;
  coverageDelta: number | null;
  affectedRows: number;
  coverageCounts: string;
  inputTokens: number;
  outputTokens: number;
  durationMillis: number;
  status: PushEvaluatorResultSummaryItem['status'];
};

export type PushControlRoomTrustSignal = {
  code:
    | 'VERDICT_ATTENTION'
    | 'FORMULA_INCOMPLETE'
    | 'TOTAL_MISMATCH'
    | 'VERSION_MISMATCH';
  label: string;
};

export type PushControlRoomVerdictCounts = Record<
  'PASS' | 'WARN' | 'REVIEW' | 'BLOCK',
  number
>;

export type PushControlRoomDataFailureInput = {
  trendFailed: boolean;
  explanationFailed: boolean;
  failedSummaryCount: number;
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const difference = (
  current: number | null | undefined,
  baseline: number | null | undefined,
): number | null => (
  finite(current) && finite(baseline) ? current - baseline : null
);

export const findPreviousComparablePushRun = (
  runs: readonly PushEvaluationHistoryItem[],
  selectedRunId: string | null,
  segmentByRun: ReadonlyMap<string, string>,
): PushEvaluationHistoryItem | null => {
  const index = runs.findIndex(run => run.runId === selectedRunId);
  if (index <= 0) return null;
  const selected = runs[index];
  const baseline = runs[index - 1];
  if (!selected || !baseline) return null;
  const selectedSegment = segmentByRun.get(selected.runId);
  const baselineSegment = segmentByRun.get(baseline.runId);
  if (!selectedSegment || !baselineSegment) return null;
  return selectedSegment === baselineSegment ? baseline : null;
};

export const pushControlRoomFailedDataSources = ({
  trendFailed,
  explanationFailed,
  failedSummaryCount,
}: PushControlRoomDataFailureInput): string[] => {
  const sources: string[] = [];
  if (trendFailed) sources.push('группы сравнения');
  if (failedSummaryCount > 0) {
    sources.push(`сводки проверок (${failedSummaryCount})`);
  }
  if (explanationFailed) sources.push('расчёт оценки и решения по строкам');
  return sources;
};

export const buildPushControlRoomCheckChanges = (
  current: PushEvaluatorResultSummary | null | undefined,
  baseline: PushEvaluatorResultSummary | null | undefined,
): PushControlRoomCheckChange[] => {
  const baselineByCode = new Map(
    (baseline?.items ?? []).map(item => [item.evaluatorCode, item]),
  );

  return (current?.items ?? []).map((item): PushControlRoomCheckChange => {
    const previous = baselineByCode.get(item.evaluatorCode);
    return {
      evaluatorCode: item.evaluatorCode,
      evaluatorName: item.evaluatorName,
      evaluatorDescription: item.evaluatorDescription,
      groupCode: pushEvaluatorGroupCodeForFamily(item.familyCode),
      groupLabel: pushEvaluatorGroupLabelForFamily(item.familyCode),
      currentScore: item.averageScore,
      baselineScore: previous?.averageScore ?? null,
      delta: difference(item.averageScore, previous?.averageScore),
      currentCoverage: finite(item.coveragePercent) ? item.coveragePercent : null,
      baselineCoverage: finite(previous?.coveragePercent)
        ? previous.coveragePercent
        : null,
      coverageDelta: difference(item.coveragePercent, previous?.coveragePercent),
      affectedRows: item.failedRows + item.missingRows,
      coverageCounts: [
        item.expectedRows,
        item.observedRows,
        item.scoredRows,
        item.notApplicableRows,
        item.failedRows,
        item.missingRows,
      ].join('/'),
      inputTokens: item.inputTokens,
      outputTokens: item.outputTokens,
      durationMillis: item.processingDurationMillis,
      status: item.status,
    };
  }).sort((left, right) => {
    if (left.delta !== null && right.delta !== null) {
      return left.delta - right.delta
        || (left.coverageDelta ?? 0) - (right.coverageDelta ?? 0)
        || right.affectedRows - left.affectedRows;
    }
    if (left.delta !== null) return -1;
    if (right.delta !== null) return 1;
    return (left.coverageDelta ?? 0) - (right.coverageDelta ?? 0)
      || right.affectedRows - left.affectedRows;
  });
};

export const pushControlRoomVerdictCounts = (
  explanation: PushScoreExplanationV1 | null | undefined,
): PushControlRoomVerdictCounts => {
  const counts: PushControlRoomVerdictCounts = {
    PASS: 0,
    WARN: 0,
    REVIEW: 0,
    BLOCK: 0,
  };
  explanation?.verdicts.forEach(({ verdict, rowCount }) => {
    counts[verdict] += rowCount;
  });
  return counts;
};

export const pushControlRoomCoveragePercent = (
  explanation: PushScoreExplanationV1 | null | undefined,
): number | null => {
  const coverage = explanation?.numericScore?.coverage;
  if (!finite(coverage)) return null;
  return coverage >= 0 && coverage <= 1 ? coverage * 100 : coverage;
};

export const buildPushControlRoomTrustSignals = (
  run: PushEvaluationHistoryItem | null | undefined,
  explanation: PushScoreExplanationV1 | null | undefined,
): PushControlRoomTrustSignal[] => {
  const signals: PushControlRoomTrustSignal[] = [];
  if (run?.verdict === 'REVIEW' || run?.verdict === 'BLOCK') {
    signals.push({
      code: 'VERDICT_ATTENTION',
      label: run.verdict === 'BLOCK'
        ? 'Итоговое решение блокирует выпуск'
        : 'Итоговое решение требует ручной проверки',
    });
  }
  if (explanation?.numericScore
    && explanation.numericScore.scoreState !== 'COMPLETE') {
    signals.push({
      code: 'FORMULA_INCOMPLETE',
      label: 'Расчёт формулы выполнен не полностью',
    });
  }
  if (explanation && !explanation.totalsMatch) {
    signals.push({
      code: 'TOTAL_MISMATCH',
      label: 'Сохранённая и пересчитанная оценки расходятся',
    });
  }
  if (explanation && !explanation.versionsConsistent) {
    signals.push({
      code: 'VERSION_MISMATCH',
      label: 'Версии правил внутри аудита несогласованы',
    });
  }
  return signals;
};

export const hasPushControlRoomParadox = (
  run: PushEvaluationHistoryItem | null | undefined,
  explanation: PushScoreExplanationV1 | null | undefined,
): boolean => finite(run?.totalScore)
  && run.totalScore >= 95
  && buildPushControlRoomTrustSignals(run, explanation).length > 0;
