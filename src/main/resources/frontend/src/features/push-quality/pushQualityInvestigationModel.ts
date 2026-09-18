import type {
  PushInvestigationAnomaly,
  PushInvestigationCell,
  PushInvestigationDenominatorValue,
  PushInvestigationHierarchyRow,
  PushInvestigationMetric,
  PushInvestigationRun,
  PushInvestigationSeverity,
  PushInvestigationSummaryFact,
} from './pushQualityInvestigationTypes';
import type { PushStatusTone } from './PushQualityPlatformUi';

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const normalizedPercent = (
  numerator: number | null,
  denominator: number | null,
): number | null => finite(numerator) && finite(denominator) && denominator > 0
  ? (numerator / denominator) * 100
  : null;

export const formatPushInvestigationNumber = (
  value: number | null | undefined,
  digits = 1,
): string => finite(value)
  ? value.toLocaleString('ru-RU', {
      minimumFractionDigits: digits,
      maximumFractionDigits: digits,
    })
  : '—';

export const pushInvestigationEvaluatorScorePresentation = (
  score: number | null | undefined,
): { value: string; context: string } => finite(score)
  ? {
      value: formatPushInvestigationNumber(score, 1),
      context: 'из 100',
    }
  : {
      value: '—',
      context: 'без числовой оценки',
    };

export const formatPushInvestigationDelta = (
  value: number | null | undefined,
): string => {
  if (!finite(value)) return 'нет базового запуска';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${Math.abs(value).toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
};

export const formatPushInvestigationDate = (
  value: string | null | undefined,
  includeTime = false,
): string => {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  return new Intl.DateTimeFormat('ru-RU', includeTime ? {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  } : {
    day: '2-digit',
    month: '2-digit',
  }).format(date);
};

export const pushInvestigationVerdictTone = (
  verdict: string | null | undefined,
): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'BLOCK') return 'danger';
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning';
  return 'neutral';
};

export const pushInvestigationStatusTone = (
  status: string | null | undefined,
): PushStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'FAILED' || status === 'CANCELLED') return 'danger';
  if (status === 'PARTIAL' || status === 'UNAVAILABLE') return 'warning';
  if (status === 'UPLOADED' || status === 'VALIDATING'
    || status === 'EVALUATING' || status === 'AGGREGATING') return 'informative';
  return 'neutral';
};

const unknownInvestigationLabel = (kind: string, value: string | null | undefined): string => (
  `${kind} (${value?.trim() || 'не указан'})`
);

export const pushInvestigationRunStatusLabel = (
  status: string | null | undefined,
): string => ({
  UPLOADED: 'Загружен',
  VALIDATING: 'Проверяется',
  EVALUATING: 'Оценивается',
  AGGREGATING: 'Сводится',
  COMPLETED: 'Завершён',
  PARTIAL: 'Частично выполнен',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменён',
  UNAVAILABLE: 'Недоступен',
}[status ?? ''] ?? unknownInvestigationLabel('Неизвестный статус запуска', status));

export const pushInvestigationVerdictLabel = (
  verdict: string | null | undefined,
): string => ({
  PASS: 'Пройдено',
  WARN: 'Предупреждение',
  REVIEW: 'Нужна проверка',
  BLOCK: 'Заблокировано',
}[verdict ?? ''] ?? unknownInvestigationLabel('Неизвестный вердикт', verdict));

export const pushInvestigationCompatibilityLabel = (
  status: string | null | undefined,
): string => ({
  COMPATIBLE: 'совместима',
  DIFFERENT: 'иная популяция',
  NO_BASELINE: 'нет базового запуска',
}[status ?? ''] ?? unknownInvestigationLabel('неизвестная совместимость', status));

export const pushInvestigationComparabilityLabel = (
  status: string | null | undefined,
): string => ({
  COMPARABLE: 'сравнимо',
  INCOMPATIBLE: 'несовместимо',
  NO_BASELINE: 'нет базового запуска',
}[status ?? ''] ?? unknownInvestigationLabel('неизвестная сопоставимость', status));

export const pushInvestigationSeverityTone = (
  severity: PushInvestigationSeverity,
): PushStatusTone => {
  const value = severity.toLowerCase();
  if (value === 'danger') return 'danger';
  if (value === 'warning') return 'warning';
  if (value === 'informative') return 'informative';
  return 'neutral';
};

export const pushInvestigationMetricStatusLabel = (status: string): string => ({
  AVAILABLE: 'доступно',
  PARTIAL: 'частично',
  N_A: 'не применимо',
  FAILED: 'ошибка',
  NOT_CALCULATED: 'не рассчитано',
  NO_BASELINE: 'нет базового запуска',
  INCOMPATIBLE: 'несовместимо',
}[status] ?? unknownInvestigationLabel('неизвестный статус метрики', status));

export const formatPushInvestigationDenominator = (
  value: PushInvestigationDenominatorValue,
): string => {
  const parts: string[] = [];
  if (value.status !== 'AVAILABLE') parts.push(pushInvestigationMetricStatusLabel(value.status));
  if (finite(value.numerator) && finite(value.denominator)) {
    parts.push(`${formatPushInvestigationNumber(value.numerator, 0)}/${formatPushInvestigationNumber(value.denominator, 0)}`);
  }
  if (finite(value.percent)) {
    parts.push(`${formatPushInvestigationNumber(value.percent, 0)}%`);
  }
  if (value.denominatorCode?.trim()) parts.push(value.denominatorCode.trim());
  if (parts.length > 0) return parts.join(' · ');
  return value.status === 'AVAILABLE'
    ? 'знаменатель не указан'
    : pushInvestigationMetricStatusLabel(value.status);
};

export const pushInvestigationCellText = (
  cell: PushInvestigationCell,
  metric: PushInvestigationMetric,
): string => {
  if (metric === 'delta') {
    if (
      cell.populationCompatibilityStatus === 'NO_BASELINE'
      || cell.metricComparabilityStatus === 'NO_BASELINE'
    ) return 'нет базового запуска';
    if (cell.populationCompatibilityStatus === 'DIFFERENT') return 'иная популяция';
    if (cell.metricComparabilityStatus === 'INCOMPATIBLE') return 'несовместимо';
    if (cell.metricStatus !== 'AVAILABLE') return pushInvestigationMetricStatusLabel(cell.metricStatus);
    return formatPushInvestigationDelta(cell.delta);
  }
  if (metric !== 'state' && cell.metricStatus !== 'AVAILABLE') {
    return pushInvestigationMetricStatusLabel(cell.metricStatus);
  }
  if (metric === 'score') {
    return finite(cell.score)
      ? formatPushInvestigationNumber(cell.score, 1)
      : pushInvestigationMetricStatusLabel(cell.metricStatus);
  }
  if (metric === 'coverage') {
    return formatPushInvestigationDenominator({
      status: cell.metricStatus,
      numerator: cell.coverageNumerator,
      denominator: cell.coverageDenominator,
      percent: normalizedPercent(
        cell.coverageNumerator,
        cell.coverageDenominator,
      ),
      denominatorCode: cell.coverageCode,
    });
  }
  return cell.executionStatus
    ?? cell.effectiveVerdict
    ?? pushInvestigationMetricStatusLabel(cell.metricStatus);
};

export const pushInvestigationCellTone = (
  cell: PushInvestigationCell,
  metric: PushInvestigationMetric,
): 'positive' | 'neutral' | 'warning' | 'danger' | 'missing' => {
  if (
    cell.metricStatus !== 'AVAILABLE'
    || (metric === 'delta' && (
      cell.populationCompatibilityStatus !== 'COMPATIBLE'
      || cell.metricComparabilityStatus !== 'COMPARABLE'
    ))
  ) {
    if (cell.metricStatus === 'FAILED') return 'danger';
    if (cell.metricStatus === 'PARTIAL') return 'warning';
    return 'missing';
  }
  if (metric === 'delta' && finite(cell.delta)) {
    if (cell.delta < -0.05) return 'danger';
    if (cell.delta > 0.05) return 'positive';
    return 'neutral';
  }
  if (metric === 'score' && finite(cell.score)) {
    if (cell.score < 80) return 'danger';
    if (cell.score < 95) return 'warning';
    return 'positive';
  }
  if (metric === 'coverage') {
    const percent = normalizedPercent(
      cell.coverageNumerator,
      cell.coverageDenominator,
    );
    if (!finite(percent)) return 'missing';
    if (percent < 80) return 'danger';
    if (percent < 100) return 'warning';
    return 'positive';
  }
  if (cell.executionStatus === 'FAILED' || cell.effectiveVerdict === 'BLOCK') {
    return 'danger';
  }
  if (cell.effectiveVerdict === 'REVIEW' || cell.effectiveVerdict === 'WARN') {
    return 'warning';
  }
  return 'neutral';
};

export const pushInvestigationCellAccessibleName = (
  row: PushInvestigationHierarchyRow,
  run: PushInvestigationRun,
  cell: PushInvestigationCell,
  metric: PushInvestigationMetric,
): string => {
  const affected = cell.affectedRowCount == null
    ? 'число затронутых строк недоступно'
    : cell.affectedRowCount === 0
      ? 'нет затронутых строк'
      : cell.affectedRowCount === 1
        ? '1 затронутая строка'
        : `${cell.affectedRowCount} затронутых строк`;
  const value = pushInvestigationCellText(cell, metric);
  const denominator = metric === 'coverage'
    ? formatPushInvestigationDenominator({
        status: cell.metricStatus,
        numerator: cell.coverageNumerator,
        denominator: cell.coverageDenominator,
        percent: normalizedPercent(
          cell.coverageNumerator,
          cell.coverageDenominator,
        ),
        denominatorCode: cell.coverageCode,
      })
    : null;
  return [
    `${row.name}, запуск ${run.shortLabel}`,
    `${metric}: ${value}`,
    `статус метрики: ${pushInvestigationMetricStatusLabel(cell.metricStatus)}`,
    denominator && denominator !== value
      ? `доступная часть coverage: ${denominator}`
      : null,
    affected,
    `популяция: ${pushInvestigationCompatibilityLabel(cell.populationCompatibilityStatus)}`,
    `сравнение: ${pushInvestigationComparabilityLabel(cell.metricComparabilityStatus)}`,
  ].filter(Boolean).join('. ');
};

const comparableEvaluatorVersion = (
  value: string | number | null | undefined,
): number | null => {
  if (value == null) return null;
  const match = String(value).trim().match(/^v?(\d+)(?::|$)/i);
  if (!match) return null;
  const version = Number(match[1]);
  return Number.isSafeInteger(version) ? version : null;
};

export const pushInvestigationHasVersionMismatch = (
  frozenVersion: string | null | undefined,
  evaluatorVersion: string | number | null | undefined,
): boolean => {
  const frozen = comparableEvaluatorVersion(frozenVersion);
  const evaluated = comparableEvaluatorVersion(evaluatorVersion);
  return frozen != null && evaluated != null && frozen !== evaluated;
};

export const defaultPushInvestigationExpandedRows = (
  rows: readonly PushInvestigationHierarchyRow[],
): Set<string> => new Set(
  rows.filter(row => row.depth === 0 && row.hasChildren).map(row => row.nodeId),
);

export const visiblePushInvestigationHierarchyRows = (
  rows: readonly PushInvestigationHierarchyRow[],
  expanded: ReadonlySet<string>,
  query: string,
): PushInvestigationHierarchyRow[] => {
  const byId = new Map(rows.map(row => [row.nodeId, row] as const));
  const normalizedQuery = query.trim().toLocaleLowerCase('ru-RU');
  const matches = new Set<string>();

  if (normalizedQuery) {
    rows.forEach(row => {
      if (`${row.name} ${row.code}`.toLocaleLowerCase('ru-RU').includes(normalizedQuery)) {
        matches.add(row.nodeId);
        let parentId = row.parentNodeId;
        while (parentId) {
          matches.add(parentId);
          parentId = byId.get(parentId)?.parentNodeId ?? null;
        }
      }
    });
  }

  return rows.filter(row => {
    if (normalizedQuery && !matches.has(row.nodeId)) return false;
    let parentId = row.parentNodeId;
    while (parentId) {
      if (!normalizedQuery && !expanded.has(parentId)) return false;
      parentId = byId.get(parentId)?.parentNodeId ?? null;
    }
    return true;
  });
};

export const filterPushInvestigationRuns = (
  runs: readonly PushInvestigationRun[],
  query: string,
): PushInvestigationRun[] => {
  const normalizedQuery = query.trim().toLocaleLowerCase('ru-RU');
  if (!normalizedQuery) return [...runs];
  return runs.filter(run => [
    run.runId,
    run.shortLabel,
    run.occurredAt,
    run.sourceFilename,
    run.sourceState,
    run.runType,
    run.status,
    run.systemBatchVerdict,
    run.effectiveBatchVerdict,
    run.segmentId,
    run.profileId,
    run.profileVersion,
  ].filter(Boolean).join(' ').toLocaleLowerCase('ru-RU').includes(normalizedQuery));
};

const parameterString = (
  fact: { parameters: Record<string, unknown> },
  key: string,
): string | null => {
  const value = fact.parameters[key];
  return typeof value === 'string' || typeof value === 'number'
    ? String(value)
    : null;
};

const parameterNumber = (
  fact: { parameters: Record<string, unknown> },
  key: string,
): number | null => {
  const value = fact.parameters[key];
  const parsed = typeof value === 'number'
    ? value
    : typeof value === 'string' && value.trim()
      ? Number(value)
      : Number.NaN;
  return Number.isFinite(parsed) ? parsed : null;
};

export const pushInvestigationSummaryFactText = (
  fact: PushInvestigationSummaryFact,
  runs: readonly PushInvestigationRun[],
): string => {
  const run = runs.find(item => item.runId === fact.runId);
  const baseline = runs.find(item => item.runId === fact.baselineRunId);
  const value = parameterString(fact, 'value');
  const count = parameterString(fact, 'count');
  const label = parameterString(fact, 'label')
    ?? parameterString(fact, 'name');
  switch (fact.code) {
    case 'OVERALL_SCORE_CHANGED': {
      const candidateScore = parameterNumber(fact, 'candidate');
      const baselineScore = parameterNumber(fact, 'baseline');
      const delta = parameterNumber(fact, 'delta');
      return `Итоговая оценка ${run?.shortLabel ?? 'проверяемой версии'}: ${formatPushInvestigationNumber(candidateScore, 2)}; ${baseline?.shortLabel ?? 'базового запуска'}: ${formatPushInvestigationNumber(baselineScore, 2)}; Δ ${delta == null ? 'не указана' : formatPushInvestigationDelta(delta)}.`;
    }
    case 'SCORE_DELTA':
    case 'OVERALL_SCORE_DELTA':
      return `${run?.shortLabel ?? 'Проверяемая версия'} относительно ${baseline?.shortLabel ?? 'базового запуска'}: итоговая оценка ${value ?? 'изменена'}.`;
    case 'REVIEW_ROWS':
      return `${count ?? 'Несколько'} строк требуют проверки.`;
    case 'LARGEST_CONFIRMED_REGRESSION': {
      const evaluatorCode = parameterString(fact, 'evaluatorCode')
        ?? label
        ?? 'проверка';
      const delta = parameterNumber(fact, 'delta');
      return `Наибольшее подтверждённое снижение: ${evaluatorCode}${delta == null ? '' : `, Δ ${formatPushInvestigationDelta(delta)}`}.`;
    }
    case 'TOP_REGRESSION':
      return `Наибольшее подтверждённое снижение: ${label ?? 'проверка'}${value ? `, ${value}` : ''}.`;
    case 'EFFECTIVE_VERDICT':
      return `Итоговый вердикт ${run?.shortLabel ?? 'проверяемой версии'}: ${pushInvestigationVerdictLabel(parameterString(fact, 'verdict'))}.`;
    case 'EVALUATOR_COVERAGE':
      return `Охват проверок: ${value ?? 'указан в матрице'}.`;
    case 'NO_COMPARABLE_BASELINE':
    case 'NO_BASELINE':
      return 'Сравнение недоступно: в сегменте нет предыдущего совместимого запуска.';
    case 'BASELINE_INCOMPATIBLE':
      return `Сравнение ${run?.shortLabel ?? 'проверяемой версии'} с ${baseline?.shortLabel ?? 'базовым запуском'} недоступно: запуски несовместимы.`;
    case 'EXECUTION_INCOMPLETE':
      return `Выполнение неполное: получено ${parameterString(fact, 'observed') ?? 'неизвестное число'} из ${parameterString(fact, 'expected') ?? 'ожидаемых'} результатов.`;
    case 'NO_RUNS':
      return 'За выбранный период запусков нет.';
    case 'PARTIAL_DATA':
      return 'Снимок неполный: выводы построены только по доступной части данных.';
    default:
      return label ?? `Неизвестный факт (${fact.code})`;
  }
};

export const pushInvestigationAnomalyTitle = (
  anomaly: PushInvestigationAnomaly,
): string => {
  const serverTitle = anomaly.parameters.title;
  if (typeof serverTitle === 'string' && serverTitle.trim()) return serverTitle;
  return ({
    REGRESSION: 'Подтверждённая регрессия',
    COVERAGE_LOSS: 'Снижение охвата',
    EXECUTION_INCOMPLETE: 'Неполное выполнение',
    NEW_HARD_GATE: 'Новое жёсткое ограничение',
    FREQUENT_REVIEW: 'Частая проверка',
    VERSION_CHANGE: 'Изменение версии',
    FAILED_RUN: 'Ошибка запуска',
    SOURCE_EXPIRED: 'Источник недоступен',
}[anomaly.type] ?? `Неизвестный тип отклонения (${anomaly.titleCode || anomaly.type})`);
};

export const pushInvestigationAnomalyExplanation = (
  anomaly: PushInvestigationAnomaly,
): string => {
  const explanation = anomaly.parameters.explanation;
  if (typeof explanation === 'string' && explanation.trim()) return explanation;
  const rankReason = anomaly.rankReasonCode?.trim()
    ? `Причина ранжирования: ${anomaly.rankReasonCode}`
    : 'Причина ранжирования не указана';
  return anomaly.metricComparabilityStatus === 'COMPARABLE'
    ? rankReason
    : `${rankReason}. Сравнение: ${pushInvestigationComparabilityLabel(anomaly.metricComparabilityStatus)}`;
};

export type PushInvestigationTimelinePoint = {
  run: PushInvestigationRun;
  x: number;
  y: number;
};

export type PushInvestigationTimelineLine = {
  id: string;
  points: PushInvestigationTimelinePoint[];
  path: string;
};

export const buildPushInvestigationTimelineLines = (
  runs: readonly PushInvestigationRun[],
): PushInvestigationTimelineLine[] => {
  if (runs.length === 0) return [];
  const step = runs.length === 1 ? 0 : 920 / (runs.length - 1);
  const lines: PushInvestigationTimelineLine[] = [];
  let current: PushInvestigationTimelinePoint[] = [];
  let currentSegment = '';
  const flush = () => {
    if (current.length > 0) {
      lines.push({
        id: `${currentSegment}-${lines.length}`,
        points: current,
        path: current.map((point, index) => (
          `${index === 0 ? 'M' : 'L'} ${point.x.toFixed(1)} ${point.y.toFixed(1)}`
        )).join(' '),
      });
    }
    current = [];
  };

  runs.forEach((run, index) => {
    if (!finite(run.score.value) || run.score.status !== 'AVAILABLE') {
      flush();
      currentSegment = run.segmentId;
      return;
    }
    if (current.length > 0 && currentSegment !== run.segmentId) flush();
    currentSegment = run.segmentId;
    current.push({
      run,
      x: 40 + index * step,
      y: 104 - Math.max(0, Math.min(100, run.score.value)) * 0.84,
    });
  });
  flush();
  return lines;
};
