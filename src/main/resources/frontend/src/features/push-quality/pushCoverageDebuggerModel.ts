import type {
  PushNumericScoreBreakdownV1,
  PushNumericScoreGroupBreakdownV1,
  PushScoreExplanationV1,
} from './pushQualityAuditApiContract.generated';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

export type PushCoverageTrustTone = 'success' | 'warning' | 'danger' | 'neutral';

export type PushCoverageTrustSignal = {
  id: string;
  label: string;
  value: string;
  tone: PushCoverageTrustTone | 'neutral';
};

export type PushCoverageTrust = {
  tone: PushCoverageTrustTone;
  label: string;
  summary: string;
  hardGateCount: number;
  warningCount: number;
  signals: PushCoverageTrustSignal[];
};

export type PushCoverageLossReason = {
  id: 'not-applicable' | 'failed' | 'missing' | 'partial' | 'empty';
  label: string;
  count: number;
  denominator: number;
  reasonCode: string;
  explanation: string;
};

export type PushFormulaGroupState =
  | 'AVAILABLE'
  | 'PARTIAL'
  | 'N/A'
  | 'EMPTY';

export type PushFormulaGroupRow = PushNumericScoreGroupBreakdownV1 & {
  state: PushFormulaGroupState;
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatNumber = (value: number, maximumFractionDigits = 1): string => (
  new Intl.NumberFormat('ru-RU', { maximumFractionDigits }).format(value)
);

export const pushCoveragePercent = (
  value: number | null | undefined,
): number | null => {
  if (!finite(value)) return null;
  return Math.abs(value) <= 1 ? value * 100 : value;
};

const formatPercent = (value: number | null | undefined): string => {
  const percent = pushCoveragePercent(value);
  return percent === null ? '—' : `${formatNumber(percent, 1)}%`;
};

const numericScore = (
  explanation: PushScoreExplanationV1 | null,
): PushNumericScoreBreakdownV1 | null => explanation?.numericScore ?? null;

export const buildPushCoverageTrust = (
  run: PushEvaluationHistoryItem | null,
  explanation: PushScoreExplanationV1 | null,
  summary: PushEvaluatorResultSummary | null,
): PushCoverageTrust => {
  const numeric = numericScore(explanation);
  const failedRows = summary?.items.reduce(
    (total, item) => total + item.failedRows,
    0,
  ) ?? 0;
  const missingRows = summary?.items.reduce(
    (total, item) => total + item.missingRows,
    0,
  ) ?? 0;
  const partialEvaluators = summary?.items.filter(
    item => item.status === 'PARTIAL',
  ).length ?? 0;
  const unavailableEvaluators = summary?.items.filter(
    item => item.status === 'NOT_CALCULATED',
  ).length ?? 0;
  const coverage = pushCoveragePercent(numeric?.coverage);
  const minimumCoverage = pushCoveragePercent(numeric?.minimumCoverage);
  const executionCoverage = run && run.totalChecks > 0
    ? (run.completedChecks / run.totalChecks) * 100
    : null;

  const hardGateCount = [
    run?.status === 'FAILED',
    explanation ? !explanation.totalsMatch : false,
    numeric?.scoreState === 'UNAVAILABLE',
  ].filter(Boolean).length;
  const warningCount = [
    numeric?.scoreState === 'INCOMPLETE',
    coverage !== null
      && minimumCoverage !== null
      && coverage < minimumCoverage,
    failedRows > 0,
    missingRows > 0,
    partialEvaluators > 0,
    unavailableEvaluators > 0,
    explanation ? !explanation.versionsConsistent : false,
    executionCoverage !== null && executionCoverage < 100,
  ].filter(Boolean).length;

  // Отсутствие полного набора серверных доказательств — это неизвестный
  // результат, а не подтверждённый успех. Так мы не выдаём пустой экран за
  // успешно рассчитанный охват.
  const hasCompleteEvidence = Boolean(
    run
    && explanation
    && numeric?.scoreState === 'COMPLETE'
    && summary
    && run.totalChecks > 0
    && summary.items.length > 0,
  );

  const tone: PushCoverageTrustTone = hardGateCount > 0
    ? 'danger'
    : warningCount > 0
      ? 'warning'
      : hasCompleteEvidence
        ? 'success'
        : 'neutral';
  const label = tone === 'success'
    ? 'Оценка подтверждена'
    : tone === 'warning'
      ? 'Доверять с оговорками'
      : tone === 'danger'
        ? 'Оценка не подтверждена'
        : 'Нет подтверждённого результата';
  const summaryText = tone === 'success'
    ? 'Формула и полнота выполнения согласованы.'
    : tone === 'warning'
      ? 'Оценка рассчитана, но часть знаменателя требует проверки.'
      : tone === 'danger'
        ? 'Есть нарушение целостности, блокирующее доверие к оценке.'
        : 'Недостаточно данных, чтобы подтвердить итоговую оценку.';

  return {
    tone,
    label,
    summary: summaryText,
    hardGateCount,
    warningCount,
    signals: [
      {
        id: 'formula-state',
        label: 'Состояние формулы',
        value: numeric?.scoreState ?? 'Нет данных',
        tone: numeric?.scoreState === 'COMPLETE'
          ? 'success'
          : numeric?.scoreState === 'UNAVAILABLE'
            ? 'danger'
            : numeric?.scoreState === 'INCOMPLETE'
              ? 'warning'
              : 'neutral',
      },
      {
        id: 'formula-integrity',
        label: 'Пересчёт совпадает',
        value: explanation ? (explanation.totalsMatch ? 'Да' : 'Нет') : '—',
        tone: explanation
          ? (explanation.totalsMatch ? 'success' : 'danger')
          : 'neutral',
      },
      {
        id: 'versions',
        label: 'Версии согласованы',
        value: explanation ? (explanation.versionsConsistent ? 'Да' : 'Нет') : '—',
        tone: explanation
          ? (explanation.versionsConsistent ? 'success' : 'warning')
          : 'neutral',
      },
      {
        id: 'coverage',
        label: 'Coverage формулы',
        value: formatPercent(numeric?.coverage),
        tone: coverage !== null
          && minimumCoverage !== null
          && coverage >= minimumCoverage
          ? 'success'
          : coverage !== null && minimumCoverage !== null
            ? 'warning'
            : 'neutral',
      },
    ],
  };
};

export const buildPushCoverageLossReasons = (
  summary: PushEvaluatorResultSummary | null,
): PushCoverageLossReason[] => {
  const items = summary?.items ?? [];
  const expectedResults = items.reduce(
    (total, item) => total + item.expectedRows,
    0,
  );
  const totalEvaluators = summary?.totalEvaluators ?? items.length;
  const notApplicable = items.reduce(
    (total, item) => total + item.notApplicableRows,
    0,
  );
  const failed = items.reduce(
    (total, item) => total + item.failedRows,
    0,
  );
  const missing = items.reduce(
    (total, item) => total + item.missingRows,
    0,
  );
  const partial = items.filter(item => item.status === 'PARTIAL').length;
  const empty = items.filter(item => item.expectedRows === 0).length;

  return [
    {
      id: 'not-applicable',
      label: 'Не применимо',
      count: notApplicable,
      denominator: expectedResults,
      reasonCode: 'NOT_APPLICABLE',
      explanation: 'Исключено из знаменателя; важно проверить область применимости.',
    },
    {
      id: 'failed',
      label: 'Ошибка проверки',
      count: failed,
      denominator: expectedResults,
      reasonCode: 'EVALUATOR_FAILED',
      explanation: 'Результат не получен и не считается нулевой оценкой.',
    },
    {
      id: 'missing',
      label: 'Результат отсутствует',
      count: missing,
      denominator: expectedResults,
      reasonCode: 'MISSING_RESULT',
      explanation: 'Оценка неизвестна: ячейка осталась вне рассчитанного score.',
    },
    {
      id: 'partial',
      label: 'Частичное выполнение',
      count: partial,
      denominator: totalEvaluators,
      reasonCode: 'EXEC_PARTIAL',
      explanation: 'Не все ожидаемые строки проверки завершены.',
    },
    {
      id: 'empty',
      label: 'Пустая популяция',
      count: empty,
      denominator: totalEvaluators,
      reasonCode: 'EMPTY_POPULATION',
      explanation: 'Для проверки не было ожидаемых строк.',
    },
  ];
};

export const pushFormulaGroupState = (
  group: PushNumericScoreGroupBreakdownV1,
): PushFormulaGroupState => {
  if (group.applicableWeight <= 0) return 'N/A';
  if (group.completedWeight <= 0 && group.scoredRowCount <= 0) return 'EMPTY';
  if (
    group.failedWeight > 0
    || group.completedWeight + Number.EPSILON < group.applicableWeight
  ) return 'PARTIAL';
  return 'AVAILABLE';
};

export const buildPushFormulaGroupRows = (
  breakdown: PushNumericScoreBreakdownV1 | null,
): PushFormulaGroupRow[] => (breakdown?.groups ?? []).map(group => ({
  ...group,
  state: pushFormulaGroupState(group),
}));

const evaluatorPriority = (item: PushEvaluatorResultSummaryItem): number => {
  const statusPenalty = item.status === 'NOT_CALCULATED'
    ? 100_000
    : item.status === 'PARTIAL'
      ? 50_000
      : 0;
  const missingPenalty = item.missingRows * 500;
  const failedPenalty = item.failedRows * 750;
  const coveragePenalty = Math.max(0, 100 - item.coveragePercent) * 100;
  const scorePenalty = item.averageScore === null
    ? 1_000
    : Math.max(0, 100 - item.averageScore);
  return statusPenalty + missingPenalty + failedPenalty + coveragePenalty + scorePenalty;
};

export const prioritizePushCoverageEvaluators = (
  items: readonly PushEvaluatorResultSummaryItem[],
): PushEvaluatorResultSummaryItem[] => [...items].sort((left, right) => (
  evaluatorPriority(right) - evaluatorPriority(left)
  || left.evaluatorName.localeCompare(right.evaluatorName, 'ru')
));

export const pushCoverageExpectedResults = (
  summary: PushEvaluatorResultSummary | null,
): number => (summary?.items ?? []).reduce(
  (total, item) => total + item.expectedRows,
  0,
);
