import {
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import type {
  PushDashboardResponse,
  PushEvaluationResponse,
  PushEvaluationRow,
  PushEvaluationRowsResponse,
} from './types';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';

export type PushRunV2Tone = 'critical' | 'warning' | 'success' | 'neutral';

export type PushRunV2Scope =
  | 'complete'
  | 'partial'
  | 'untrusted'
  | 'unavailable';

export type PushRunV2Summary = {
  statusCode: string;
  statusLabel: string;
  verdictCode: string | null;
  verdictLabel: string;
  title: string;
  description: string;
  nextStep: string;
  tone: PushRunV2Tone;
  score: number | null;
  progressPercent: number | null;
  processedRows: number;
  totalRows: number;
  partialFailureCount: number;
  isFinal: boolean;
};

export type PushRunV2DistributionItem = {
  code: string;
  label: string;
  count: number;
  ratio: number | null;
  tone: PushRunV2Tone;
};

export type PushRunV2Distribution = {
  scope: PushRunV2Scope;
  observedRows: number;
  totalRows: number;
  items: PushRunV2DistributionItem[];
};

export type PushRunV2AttentionReason = {
  code: string;
  label: string;
  tone: PushRunV2Tone;
};

export type PushRunV2AttentionRow = {
  rowId: string;
  rowNumber: number;
  maskedUserId: string;
  title: string | null;
  description: string | null;
  verdictCode: string | null;
  verdictLabel: string;
  qualityScore: number | null;
  maxSeverity: string | null;
  semanticState: string;
  reviewState: string;
  completedChecks: number;
  totalChecks: number;
  reasons: PushRunV2AttentionReason[];
};

export type PushRunV2EvaluatorSignal = {
  code: string;
  averageScore: number | null;
  averageContribution: number | null;
  weightPercent: number | null;
  tone: PushRunV2Tone;
};

export type PushRunV2EvaluatorSignals = {
  scope: PushRunV2Scope;
  source: 'score-explanation' | 'dashboard' | null;
  registeredEvaluatorCount: number | null;
  scoredDimensionCount: number;
  note: string;
  items: PushRunV2EvaluatorSignal[];
};

export type PushRunV2Coverage = {
  includedRows: number | null;
  excludedRows: number | null;
  minimumRowScore: number | null;
  maximumRowScore: number | null;
  semanticAttemptCount: number | null;
  completedSemanticAttemptCount: number | null;
};

export type PushRunV2Provenance = {
  runId: string;
  projectId: string;
  sourceLabel: string;
  sourceState: string;
  runType: string;
  profileVersion: number | null;
  evaluatorCount: number | null;
  decisionVersion: number;
  createdAt: string;
  startedAt: string | null;
  completedAt: string | null;
  updatedAt: string;
};

export type PushRunV2Model = {
  summary: PushRunV2Summary;
  coverage: PushRunV2Coverage;
  verdictDistribution: PushRunV2Distribution;
  severityDistribution: PushRunV2Distribution;
  semanticDistribution: PushRunV2Distribution;
  reviewDistribution: PushRunV2Distribution;
  scoreDistribution: PushRunV2Distribution;
  attentionRows: PushRunV2AttentionRow[];
  attentionRowsScope: PushRunV2Scope;
  evaluatorSignals: PushRunV2EvaluatorSignals;
  provenance: PushRunV2Provenance;
  warnings: string[];
};

export type BuildPushRunV2ModelInput = {
  run: PushEvaluationResponse;
  rows?: PushEvaluationRowsResponse | null;
  dashboard?: PushDashboardResponse | null;
  score?: PushScoreExplanationV1 | null;
  attentionLimit?: number;
};

const TERMINAL_STATUSES = new Set(['COMPLETED', 'FAILED', 'CANCELLED']);

const VERDICT_ORDER = ['BLOCK', 'REVIEW', 'WARN', 'PASS', 'READY', 'UNKNOWN'];
const SEVERITY_ORDER = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'NONE'];
const ATTENTION_SEVERITIES = new Set(['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']);
const SEMANTIC_ORDER = ['FAILED', 'PARTIAL', 'PENDING', 'RUNNING', 'COMPLETED', 'UNKNOWN'];
const REVIEW_ORDER = ['BLOCKED', 'PENDING', 'IN_REVIEW', 'APPROVED', 'NONE', 'UNKNOWN'];

const verdictTone = (code: string | null | undefined): PushRunV2Tone => {
  switch ((code ?? '').toUpperCase()) {
    case 'BLOCK':
    case 'BLOCKED':
    case 'FAIL':
      return 'critical';
    case 'REVIEW':
    case 'WARN':
      return 'warning';
    case 'PASS':
    case 'READY':
    case 'APPROVED':
      return 'success';
    default:
      return 'neutral';
  }
};

const severityTone = (code: string): PushRunV2Tone => {
  if (code === 'CRITICAL' || code === 'HIGH') return 'critical';
  if (code === 'MEDIUM' || code === 'LOW') return 'warning';
  return 'neutral';
};

const scoreTone = (score: number | null): PushRunV2Tone => {
  if (score == null) return 'neutral';
  if (score < 80) return 'critical';
  if (score < 90) return 'warning';
  return 'success';
};

const finiteNumber = (value: unknown): number | null => (
  typeof value === 'number' && Number.isFinite(value) ? value : null
);

const boundedProgress = (value: unknown): number | null => {
  const parsed = finiteNumber(value);
  if (parsed == null) return null;
  return Math.max(0, Math.min(100, parsed * 100));
};

const hasAppliedFilters = (filters: Record<string, unknown>): boolean => (
  Object.values(filters).some((value) => {
    if (value == null || value === '') return false;
    if (Array.isArray(value)) return value.length > 0;
    if (typeof value === 'object') {
      return hasAppliedFilters(value as Record<string, unknown>);
    }
    return true;
  })
);

const scoreScopeMatches = (
  run: PushEvaluationResponse,
  score: PushScoreExplanationV1 | null | undefined,
): score is PushScoreExplanationV1 => Boolean(
  score
  && score.runId === run.runId
  && score.projectId === run.projectId
  && score.totalRowCount === run.totalRows
);

export const pushRunV2RowsScope = (
  run: PushEvaluationResponse,
  rows: PushEvaluationRowsResponse | null | undefined,
): PushRunV2Scope => {
  if (!rows) return 'unavailable';
  if (rows.runId !== run.runId
    || rows.isCurrent !== true
    || hasAppliedFilters(rows.appliedFilters)
    || rows.totalItems !== run.totalRows
    || rows.runDecisionVersion !== run.decisionVersion) {
    return 'untrusted';
  }
  return rows.items.length >= rows.totalItems ? 'complete' : 'partial';
};

export const pushRunV2DashboardScope = (
  run: PushEvaluationResponse,
  dashboard: PushDashboardResponse | null | undefined,
): PushRunV2Scope => {
  if (!dashboard) return 'unavailable';
  if (dashboard.runId !== run.runId
    || dashboard.runDecisionVersion !== run.decisionVersion
    || dashboard.isCurrent !== true
    || hasAppliedFilters(dashboard.appliedFilters)
    || dashboard.totalPopulation !== run.totalRows
    || dashboard.filteredPopulation !== dashboard.totalPopulation) {
    return 'untrusted';
  }
  return 'complete';
};

const summaryFor = (run: PushEvaluationResponse): PushRunV2Summary => {
  const status = run.status.toUpperCase();
  const verdict = run.verdict?.toUpperCase() ?? null;
  const common = {
    statusCode: status,
    statusLabel: pushMachineValueLabel(status),
    verdictCode: verdict,
    verdictLabel: verdict
      ? pushMachineValueLabel(verdict)
      : 'Итог ещё не сформирован',
    score: finiteNumber(run.totalScore),
    progressPercent: boundedProgress(run.progress),
    processedRows: run.processedRows,
    totalRows: run.totalRows,
    partialFailureCount: run.partialFailureCount,
    isFinal: TERMINAL_STATUSES.has(status),
  };

  if (status === 'FAILED') {
    return {
      ...common,
      title: 'Оценку файла не удалось завершить',
      description: 'Итоговые показатели могут быть неполными и не должны использоваться как решение о выпуске.',
      nextStep: 'Проверьте причину сбоя и состояние обработанных строк.',
      tone: 'critical',
    };
  }
  if (status === 'CANCELLED') {
    return {
      ...common,
      title: 'Оценка файла отменена',
      description: 'Обработка остановлена до формирования полного результата.',
      nextStep: 'Используйте классическую страницу, если нужно повторить запуск.',
      tone: 'neutral',
    };
  }
  if (status !== 'COMPLETED') {
    return {
      ...common,
      title: 'Оценка файла выполняется',
      description: 'Сводка отражает только уже обработанную часть файла.',
      nextStep: 'Дождитесь завершения расчёта перед итоговым решением.',
      tone: 'neutral',
    };
  }
  if (verdictTone(verdict) === 'critical') {
    return {
      ...common,
      title: 'Выпуск файла заблокирован',
      description: 'Итоговый вердикт важнее среднего балла: в строках есть блокирующие условия.',
      nextStep: 'Начните со строк и проверок в верхней части очереди внимания.',
      tone: 'critical',
    };
  }
  if (verdictTone(verdict) === 'warning') {
    return {
      ...common,
      title: 'Файл требует ручной проверки',
      description: 'Автоматическая оценка завершена, но итог нельзя принять без проверки отклонений.',
      nextStep: 'Просмотрите очередь внимания и подтвердите решение на классической странице.',
      tone: 'warning',
    };
  }
  if (verdictTone(verdict) === 'success') {
    return {
      ...common,
      title: 'Файл прошёл автоматическую проверку',
      description: 'Блокирующих условий в итоговом вердикте не обнаружено.',
      nextStep: 'Дополнительная проверка нужна только по внутреннему процессу команды.',
      tone: 'success',
    };
  }
  return {
    ...common,
    title: 'Итоговый вердикт не распознан',
    description: 'Расчёт завершён, но ответ не содержит известного решения о выпуске.',
    nextStep: 'Сверьте технические данные и результаты строк.',
    tone: 'neutral',
  };
};

const distribution = (
  codes: readonly string[],
  order: readonly string[],
  scope: PushRunV2Scope,
  totalRows: number,
  label: (code: string) => string,
  tone: (code: string) => PushRunV2Tone,
): PushRunV2Distribution => {
  const counts = new Map<string, number>();
  codes.forEach(code => counts.set(code, (counts.get(code) ?? 0) + 1));
  const observedRows = codes.length;
  const orderedCodes = [
    ...order.filter(code => counts.has(code)),
    ...[...counts.keys()].filter(code => !order.includes(code)).sort(),
  ];
  return {
    scope,
    observedRows,
    totalRows,
    items: orderedCodes.map(code => ({
      code,
      label: label(code),
      count: counts.get(code) ?? 0,
      ratio: observedRows > 0 ? (counts.get(code) ?? 0) / observedRows : null,
      tone: tone(code),
    })),
  };
};

const normalizedCode = (value: string | null | undefined): string => (
  value?.trim().toUpperCase() || 'UNKNOWN'
);

const verdictDistributionFromRows = (
  run: PushEvaluationResponse,
  rows: readonly PushEvaluationRow[],
  scope: PushRunV2Scope,
): PushRunV2Distribution => distribution(
  rows.map(row => normalizedCode(row.effectiveVerdict ?? row.systemVerdict)),
  VERDICT_ORDER,
  scope,
  run.totalRows,
  code => code === 'UNKNOWN' ? 'Нет вердикта' : pushMachineValueLabel(code),
  verdictTone,
);

const verdictDistributionFromScore = (
  run: PushEvaluationResponse,
  score: PushScoreExplanationV1,
): PushRunV2Distribution => {
  const codes = score.verdicts.flatMap(item => (
    Array.from({ length: Math.max(0, item.rowCount) }, () => item.verdict)
  ));
  return distribution(
    codes,
    VERDICT_ORDER,
    codes.length === score.totalRowCount ? 'complete' : 'partial',
    run.totalRows,
    pushMachineValueLabel,
    verdictTone,
  );
};

const scoreHistogramFromDashboard = (
  run: PushEvaluationResponse,
  dashboard: PushDashboardResponse | null | undefined,
  scope: PushRunV2Scope,
): PushRunV2Distribution => {
  if (!dashboard || scope !== 'complete') {
    return {
      scope,
      observedRows: 0,
      totalRows: run.totalRows,
      items: [],
    };
  }
  const metric = dashboard.metrics.find(item => (
    item.metricKey === 'soft_score_histogram'
    && (item.status === 'AVAILABLE' || item.status === 'PARTIAL')
  ));
  if (!metric || !Array.isArray(metric.buckets)) {
    return {
      scope: 'unavailable',
      observedRows: 0,
      totalRows: run.totalRows,
      items: [],
    };
  }
  const items = metric.buckets.flatMap((bucket, index): PushRunV2DistributionItem[] => {
    if (typeof bucket !== 'object' || bucket == null) return [];
    const value = bucket as Record<string, unknown>;
    const count = finiteNumber(value.count);
    if (count == null || count < 0 || !Number.isInteger(count)) return [];
    const lower = value.lower == null ? null : String(value.lower);
    const upper = value.upper == null ? null : String(value.upper);
    const lowerInclusive = value.lowerInclusive !== false;
    const upperInclusive = value.upperInclusive === true;
    const label = lower == null
      ? `До ${upper ?? '∞'}`
      : upper == null
        ? `От ${lower}`
        : `${lowerInclusive ? '[' : '('}${lower}; ${upper}${upperInclusive ? ']' : ')'}`;
    return [{
      code: `BUCKET_${index}`,
      label,
      count,
      ratio: null,
      tone: 'neutral',
    }];
  });
  const observedRows = items.reduce((sum, item) => sum + item.count, 0);
  return {
    scope: metric.status === 'PARTIAL' || observedRows !== run.totalRows
      ? 'partial'
      : 'complete',
    observedRows,
    totalRows: run.totalRows,
    items: items.map(item => ({
      ...item,
      ratio: observedRows > 0 ? item.count / observedRows : null,
    })),
  };
};

const attentionReasons = (row: PushEvaluationRow): PushRunV2AttentionReason[] => {
  const reasons: PushRunV2AttentionReason[] = [];
  const verdict = normalizedCode(row.effectiveVerdict ?? row.systemVerdict);
  if (verdictTone(verdict) === 'critical' || verdictTone(verdict) === 'warning') {
    reasons.push({
      code: `VERDICT_${verdict}`,
      label: pushMachineValueLabel(verdict),
      tone: verdictTone(verdict),
    });
  }
  const severity = normalizedCode(row.maxSeverity);
  if (ATTENTION_SEVERITIES.has(severity)) {
    reasons.push({
      code: `SEVERITY_${severity}`,
      label: `Максимальная важность: ${pushMachineValueLabel(severity)}`,
      tone: severityTone(severity),
    });
  }
  if (row.semanticState && normalizedCode(row.semanticState) !== 'COMPLETED') {
    const state = normalizedCode(row.semanticState);
    reasons.push({
      code: `SEMANTIC_${state}`,
      label: `Semantic-проверка: ${pushMachineValueLabel(state)}`,
      tone: state === 'FAILED' ? 'critical' : 'warning',
    });
  }
  if (row.completedChecks < row.totalChecks) {
    reasons.push({
      code: 'CHECKS_INCOMPLETE',
      label: `Завершено проверок: ${row.completedChecks} из ${row.totalChecks}`,
      tone: 'warning',
    });
  }
  if (row.requiresHumanReview) {
    reasons.push({
      code: 'HUMAN_REVIEW_REQUIRED',
      label: 'Нужна ручная проверка',
      tone: 'warning',
    });
  }
  if (row.sourceState !== 'AVAILABLE') {
    reasons.push({
      code: `SOURCE_${normalizedCode(row.sourceState)}`,
      label: 'Исходный текст недоступен',
      tone: 'neutral',
    });
  }
  return reasons;
};

const severityRank = (value: string | null): number => {
  const rank = SEVERITY_ORDER.indexOf(normalizedCode(value ?? 'NONE'));
  return rank < 0 ? SEVERITY_ORDER.length : rank;
};

const verdictRank = (value: string | null): number => {
  const rank = VERDICT_ORDER.indexOf(normalizedCode(value));
  return rank < 0 ? VERDICT_ORDER.length : rank;
};

export const selectPushRunV2AttentionRows = (
  rows: readonly PushEvaluationRow[],
  limit = 12,
): PushRunV2AttentionRow[] => rows
  .map(row => ({ row, reasons: attentionReasons(row) }))
  .filter(item => item.reasons.length > 0)
  .sort((left, right) => {
    const severityDelta = severityRank(left.row.maxSeverity)
      - severityRank(right.row.maxSeverity);
    if (severityDelta !== 0) return severityDelta;
    const verdictDelta = verdictRank(
      left.row.effectiveVerdict ?? left.row.systemVerdict,
    ) - verdictRank(right.row.effectiveVerdict ?? right.row.systemVerdict);
    if (verdictDelta !== 0) return verdictDelta;
    const semanticDelta = Number(left.row.semanticState === 'COMPLETED')
      - Number(right.row.semanticState === 'COMPLETED');
    if (semanticDelta !== 0) return semanticDelta;
    const scoreDelta = (left.row.qualityScore ?? Number.POSITIVE_INFINITY)
      - (right.row.qualityScore ?? Number.POSITIVE_INFINITY);
    if (scoreDelta !== 0) return scoreDelta;
    return left.row.rowNumber - right.row.rowNumber;
  })
  .slice(0, Math.max(0, limit))
  .map(({ row, reasons }) => ({
    rowId: row.rowId,
    rowNumber: row.rowNumber,
    maskedUserId: row.maskedUserId,
    title: row.content?.title ?? null,
    description: row.content?.description ?? null,
    verdictCode: row.effectiveVerdict ?? row.systemVerdict,
    verdictLabel: row.effectiveVerdict || row.systemVerdict
      ? pushMachineValueLabel(row.effectiveVerdict ?? row.systemVerdict ?? '')
      : 'Нет вердикта',
    qualityScore: row.qualityScore,
    maxSeverity: row.maxSeverity,
    semanticState: row.semanticState,
    reviewState: row.reviewState,
    completedChecks: row.completedChecks,
    totalChecks: row.totalChecks,
    reasons,
  }));

const dashboardEvaluatorSignals = (
  dashboard: PushDashboardResponse,
): PushRunV2EvaluatorSignal[] => {
  const metric = dashboard.metrics.find(item => (
    item.metricKey === 'quality_dimension_summary'
    && (item.status === 'AVAILABLE' || item.status === 'PARTIAL')
  ));
  if (!metric || !Array.isArray(metric.buckets)) return [];
  return metric.buckets.flatMap((bucket): PushRunV2EvaluatorSignal[] => {
    if (typeof bucket !== 'object' || bucket == null) return [];
    const item = bucket as Record<string, unknown>;
    if (typeof item.key !== 'string' || !item.key.trim()) return [];
    const averageScore = finiteNumber(item.value);
    if (averageScore == null) return [];
    return [{
      code: item.key,
      averageScore,
      averageContribution: null,
      weightPercent: null,
      tone: scoreTone(averageScore),
    }];
  });
};

const evaluatorSignalsFor = (
  run: PushEvaluationResponse,
  score: PushScoreExplanationV1 | null | undefined,
  dashboard: PushDashboardResponse | null | undefined,
): PushRunV2EvaluatorSignals => {
  const scoreMatches = scoreScopeMatches(run, score);
  const dashboardScope = pushRunV2DashboardScope(run, dashboard);
  const fromScore = scoreMatches
    ? score.dimensions.map(dimension => ({
      code: dimension.code,
      averageScore: dimension.averageScore,
      averageContribution: dimension.averageContribution,
      weightPercent: dimension.weightPercent,
      tone: scoreTone(dimension.averageScore),
    }))
    : [];
  const fromDashboard = dashboardScope === 'complete' && dashboard
    ? dashboardEvaluatorSignals(dashboard)
    : [];
  const source = fromScore.length > 0
    ? 'score-explanation'
    : fromDashboard.length > 0
      ? 'dashboard'
      : null;
  const items = (fromScore.length > 0 ? fromScore : fromDashboard).sort(
    (left, right) => {
      if (left.averageScore == null && right.averageScore != null) return -1;
      if (left.averageScore != null && right.averageScore == null) return 1;
      const scoreDelta = (left.averageScore ?? 0) - (right.averageScore ?? 0);
      return scoreDelta || left.code.localeCompare(right.code, 'en');
    },
  );
  return {
    scope: source === 'score-explanation' || source === 'dashboard'
      ? 'complete'
      : dashboardScope === 'untrusted' ? 'untrusted' : 'unavailable',
    source,
    registeredEvaluatorCount: run.evaluatorPlan?.bindings.length ?? null,
    scoredDimensionCount: items.length,
    note: source
      ? 'Показаны средние баллы только для измерений, вошедших в расчёт. Это не распределение всех исходов evaluators.'
      : 'API запуска не предоставил сопоставимую полную сводку по измерениям.',
    items,
  };
};

const buildWarnings = (
  run: PushEvaluationResponse,
  rowsScope: PushRunV2Scope,
  dashboardScope: PushRunV2Scope,
  dashboardSupplied: boolean,
  score: PushScoreExplanationV1 | null | undefined,
): string[] => {
  const warnings: string[] = [];
  if (run.partialFailureCount > 0) {
    warnings.push(
      `Строк с частичным результатом: ${run.partialFailureCount.toLocaleString('ru-RU')}.`,
    );
  }
  if (rowsScope === 'partial') {
    warnings.push('Распределения по строкам рассчитаны только по загруженной части списка.');
  } else if (rowsScope === 'untrusted') {
    warnings.push('Список строк относится к другому срезу или версии решения и исключён из сводки.');
  }
  if (dashboardSupplied && dashboardScope === 'untrusted') {
    warnings.push('Dashboard содержит фильтрованный или устаревший срез и не используется для итогов файла.');
  }
  if (score && !scoreScopeMatches(run, score)) {
    warnings.push('Объяснение оценки не совпадает с областью текущего запуска.');
  } else if (score && !score.totalsMatch) {
    warnings.push('Сохранённый и повторно рассчитанный итоговый балл не совпадают.');
  }
  if (scoreScopeMatches(run, score) && !score.versionsConsistent) {
    warnings.push('Версии правил расчёта внутри запуска не согласованы.');
  }
  return warnings;
};

export const buildPushRunV2Model = ({
  run,
  rows,
  dashboard,
  score,
  attentionLimit = 12,
}: BuildPushRunV2ModelInput): PushRunV2Model => {
  const rowsScope = pushRunV2RowsScope(run, rows);
  const dashboardScope = pushRunV2DashboardScope(run, dashboard);
  const trustedRows = rowsScope === 'complete' || rowsScope === 'partial'
    ? rows?.items ?? []
    : [];
  const trustedScore = scoreScopeMatches(run, score) ? score : null;
  const emptyDistribution = (): PushRunV2Distribution => ({
    scope: rowsScope,
    observedRows: 0,
    totalRows: run.totalRows,
    items: [],
  });

  const verdictDistribution = trustedScore
    ? verdictDistributionFromScore(run, trustedScore)
    : trustedRows.length > 0
      ? verdictDistributionFromRows(run, trustedRows, rowsScope)
      : emptyDistribution();
  const severityDistribution = trustedRows.length > 0
    ? distribution(
      trustedRows.map(row => normalizedCode(row.maxSeverity ?? 'NONE')),
      SEVERITY_ORDER,
      rowsScope,
      run.totalRows,
      code => code === 'NONE' ? 'Без замечаний' : pushMachineValueLabel(code),
      severityTone,
    )
    : emptyDistribution();
  const semanticDistribution = trustedRows.length > 0
    ? distribution(
      trustedRows.map(row => normalizedCode(row.semanticState)),
      SEMANTIC_ORDER,
      rowsScope,
      run.totalRows,
      pushMachineValueLabel,
      code => code === 'FAILED' ? 'critical'
        : code === 'PARTIAL' || code === 'PENDING' ? 'warning'
          : code === 'COMPLETED' ? 'success' : 'neutral',
    )
    : emptyDistribution();
  const reviewDistribution = trustedRows.length > 0
    ? distribution(
      trustedRows.map(row => normalizedCode(row.reviewState)),
      REVIEW_ORDER,
      rowsScope,
      run.totalRows,
      pushMachineValueLabel,
      code => code === 'BLOCKED' ? 'critical'
        : code === 'PENDING' || code === 'IN_REVIEW' ? 'warning'
          : code === 'APPROVED' ? 'success' : 'neutral',
    )
    : emptyDistribution();
  const scoreDistribution = scoreHistogramFromDashboard(
    run,
    dashboard,
    dashboardScope,
  );

  return {
    summary: summaryFor(run),
    coverage: {
      includedRows: trustedScore?.includedRowCount ?? null,
      excludedRows: trustedScore?.excludedRowCount ?? null,
      minimumRowScore: trustedScore?.minimumRowScore ?? null,
      maximumRowScore: trustedScore?.maximumRowScore ?? null,
      semanticAttemptCount: trustedScore?.semanticUsage.attemptCount ?? null,
      completedSemanticAttemptCount:
        trustedScore?.semanticUsage.completedAttemptCount ?? null,
    },
    verdictDistribution,
    severityDistribution,
    semanticDistribution,
    reviewDistribution,
    scoreDistribution,
    attentionRows: selectPushRunV2AttentionRows(trustedRows, attentionLimit),
    attentionRowsScope: rowsScope,
    evaluatorSignals: evaluatorSignalsFor(run, score, dashboard),
    provenance: {
      runId: run.runId,
      projectId: run.projectId,
      sourceLabel: run.sourceFilename
        ?? `CSV · ${run.sourceSha256.slice(0, 12)}`,
      sourceState: run.sourceState,
      runType: run.runType,
      profileVersion: run.evaluatorPlan?.profileVersion ?? null,
      evaluatorCount: run.evaluatorPlan?.bindings.length ?? null,
      decisionVersion: run.decisionVersion,
      createdAt: run.createdAt,
      startedAt: run.startedAt,
      completedAt: run.completedAt,
      updatedAt: run.updatedAt,
    },
    warnings: buildWarnings(
      run,
      rowsScope,
      dashboardScope,
      Boolean(dashboard),
      score,
    ),
  };
};

export const pushRunV2ReasonLabel = (code: string | null): string => (
  code ? pushReasonLabel(code) : 'Причина не указана'
);
