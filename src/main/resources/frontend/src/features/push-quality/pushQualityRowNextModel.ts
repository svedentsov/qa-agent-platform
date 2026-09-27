import {
  orderTableData,
  type SortState,
  type TableStatusTone,
} from '../../components/table';
import {
  formatPushScore,
  formatPushScoreBadge,
  humanizePushEvaluatorReason,
} from './pushQualityFormatting';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { buildPushQualityRowNextRoute } from './pushQualityRowNextRoute';
import {
  countV2EvaluatorCategories,
  matchV2EvaluatorStages,
  v2EvaluatorCategory,
  v2EvaluatorKey,
  v2EvaluatorNeedsAttention,
  v2EvaluatorStatusLabel,
  v2EvaluatorSummary,
  type V2EvaluatorCategory,
  type V2EvaluatorResult,
} from './pushQualityRowV2Presentation';
import type { PushEvaluatorRow, PushSemanticStageDetail } from './types';

export type MatrixFilter = 'all' | 'attention' | V2EvaluatorCategory;
export type EvaluatorRowFilter = 'all' | 'attention' | 'scored' | 'unresolved';

export const MATRIX_FILTERS: Array<{ id: MatrixFilter; label: string }> = [
  { id: 'all', label: 'Все' },
  { id: 'attention', label: 'Требуют внимания' },
  { id: 'scored', label: 'С оценкой' },
  { id: 'violation', label: 'Нарушения' },
  { id: 'review', label: 'Ручная проверка' },
  { id: 'abstain', label: 'Без решения' },
  { id: 'compliant', label: 'Соответствуют' },
];

export const EVALUATOR_ROW_FILTERS: Array<{
  id: EvaluatorRowFilter;
  label: string;
}> = [
  { id: 'all', label: 'Все' },
  { id: 'attention', label: 'Требуют внимания' },
  { id: 'scored', label: 'С оценкой' },
  { id: 'unresolved', label: 'Без решения' },
];

type EvaluatorRowSortableValue = string | number | null;

export type MatrixCounts = ReturnType<typeof countV2EvaluatorCategories> & {
  attention: number;
};

export const matrixNeedsAttention = (result: V2EvaluatorResult): boolean => (
  v2EvaluatorNeedsAttention(result)
  || result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
    && result.status === 'COMPLETED'
    && result.effectiveFormulaWeight !== null
    && result.weightedFormulaContribution !== null
    && result.weightedFormulaContribution + Number.EPSILON
      < result.effectiveFormulaWeight
);

export const matchesMatrixFilter = (
  result: V2EvaluatorResult,
  filter: MatrixFilter,
): boolean => {
  if (filter === 'all') return true;
  if (filter === 'attention') return matrixNeedsAttention(result);
  return v2EvaluatorCategory(result) === filter;
};

export const matrixStatusTone = (result: V2EvaluatorResult): TableStatusTone => {
  if (result.status === 'FAILED') return 'danger';
  if (result.status === 'COMPLETED') return 'success';
  if (result.status === 'ABSTAINED' || result.status === 'UNAVAILABLE') {
    return 'warning';
  }
  return 'neutral';
};

export const percentText = (value: number | null): string => (
  value === null
    ? '—'
    : `${(value * 100).toLocaleString('ru-RU', { maximumFractionDigits: 2 })}%`
);

export const evaluatorMatrixScoreValue = (result: V2EvaluatorResult): number | null => (
  !result.applicable || result.status === 'SKIPPED' ? null : result.score
);

export const evaluatorMatrixScore = (result: V2EvaluatorResult): string => (
  formatPushScoreBadge(evaluatorMatrixScoreValue(result))
);

export const evaluatorRowStatusLabel = (status: PushEvaluatorRow['status']): string => ({
  COMPLETED: 'Рассчитано',
  ABSTAINED: 'Без решения',
  SKIPPED: 'Не участвует',
  UNAVAILABLE: 'Недоступно',
  FAILED: 'Ошибка',
  NOT_CALCULATED: 'Не рассчитано',
}[status]);

export const evaluatorRowStatusTone = (
  status: PushEvaluatorRow['status'],
): TableStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'FAILED') return 'danger';
  if (status === 'ABSTAINED' || status === 'UNAVAILABLE') return 'warning';
  return 'neutral';
};

export const evaluatorRowNeedsAttention = (item: PushEvaluatorRow): boolean => (
  item.status !== 'COMPLETED'
  || item.score === null
  || item.score < 100
);

export const matchesEvaluatorRowFilter = (
  item: PushEvaluatorRow,
  filter: EvaluatorRowFilter,
): boolean => {
  if (filter === 'all') return true;
  if (filter === 'attention') return evaluatorRowNeedsAttention(item);
  if (filter === 'scored') return item.status === 'COMPLETED' && item.score !== null;
  return item.status !== 'COMPLETED' || item.score === null;
};

export const evaluatorRowReason = (item: PushEvaluatorRow): string => (
  humanizePushEvaluatorReason(item.reason) ?? ''
);

export const evaluatorRowDetailHref = (
  runId: string,
  rowId: string,
  projectId?: string | null,
): string => {
  const base = buildPushQualityRowNextRoute({ runId, rowId });
  return projectId
    ? `${base}?projectId=${encodeURIComponent(projectId)}`
    : base;
};

export const matchesEvaluatorRowSearch = (
  item: PushEvaluatorRow,
  query: string,
): boolean => {
  const normalized = query.trim().toLocaleLowerCase('ru-RU');
  if (!normalized) return true;
  return [
    String(item.rowNumber),
    item.content?.title,
    item.content?.description,
    evaluatorRowStatusLabel(item.status),
    item.score == null ? null : formatPushScore(item.score),
    evaluatorRowReason(item),
  ].some(value => value?.toLocaleLowerCase('ru-RU').includes(normalized));
};

export const selectEvaluatorRows = (
  items: PushEvaluatorRow[],
  filter: EvaluatorRowFilter,
  query: string,
): PushEvaluatorRow[] => items.filter(item => (
  matchesEvaluatorRowFilter(item, filter)
  && matchesEvaluatorRowSearch(item, query)
));

const evaluatorRowSortValue = (
  item: PushEvaluatorRow,
  field: string,
): EvaluatorRowSortableValue => {
  if (field === 'rowNumber') return item.rowNumber;
  if (field === 'title') return item.content?.title ?? '';
  if (field === 'description') return item.content?.description ?? '';
  if (field === 'status') return evaluatorRowStatusLabel(item.status);
  if (field === 'score') return item.score;
  if (field === 'tokens') {
    return item.usageAvailable
      ? item.inputTokens + item.outputTokens
      : null;
  }
  if (field === 'processingDurationMillis') {
    return item.processingDurationMillis > 0 || item.usageAvailable
      ? item.processingDurationMillis
      : null;
  }
  if (field === 'reason') return evaluatorRowReason(item);
  return null;
};

export const sortEvaluatorRows = (
  items: PushEvaluatorRow[],
  sortState: SortState,
): PushEvaluatorRow[] => orderTableData({
  data: items,
  sortStates: sortState.field ? [sortState] : [],
  getSortValue: evaluatorRowSortValue,
});

const matrixResultSortValue = (
  result: V2EvaluatorResult,
  field: string,
  evaluatorLabels: ReadonlyMap<string, string>,
  evaluatorDescriptions: ReadonlyMap<string, string>,
  stageCountByEvaluatorKey: ReadonlyMap<string, number>,
): EvaluatorRowSortableValue => {
  if (field === 'evaluatorLabel') {
    return evaluatorLabels.get(result.evaluatorCode) ?? result.evaluatorCode;
  }
  if (field === 'evaluatorDescription') {
    return evaluatorDescriptions.get(result.evaluatorCode) ?? '';
  }
  if (field === 'evaluatorCode') return result.evaluatorCode;
  if (field === 'status') return v2EvaluatorStatusLabel(result);
  if (field === 'score') return result.score;
  if (field === 'summary') return v2EvaluatorSummary(result);
  if (field === 'effectiveFormulaWeight') return result.effectiveFormulaWeight;
  if (field === 'llmCalls') {
    return stageCountByEvaluatorKey.get(v2EvaluatorKey(result)) ?? 0;
  }
  return null;
};

export const selectMatrixCounts = (results: V2EvaluatorResult[]): MatrixCounts => ({
  ...countV2EvaluatorCategories(results),
  attention: results.filter(matrixNeedsAttention).length,
});

export const selectMatrixResults = (
  results: V2EvaluatorResult[],
  filter: MatrixFilter,
  query: string,
  evaluatorLabels: ReadonlyMap<string, string>,
  evaluatorDescriptions: ReadonlyMap<string, string>,
): V2EvaluatorResult[] => {
  const normalizedSearch = query.trim().toLocaleLowerCase('ru-RU');
  return results.filter((result) => {
    if (!matchesMatrixFilter(result, filter)) return false;
    if (!normalizedSearch) return true;
    return [
      evaluatorLabels.get(result.evaluatorCode) ?? '',
      evaluatorDescriptions.get(result.evaluatorCode) ?? '',
      result.evaluatorCode,
      pushMachineValueLabel(result.familyCode || 'OTHER'),
      v2EvaluatorStatusLabel(result),
      evaluatorMatrixScore(result),
      v2EvaluatorSummary(result),
    ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalizedSearch));
  });
};

export const sortMatrixResults = (
  items: V2EvaluatorResult[],
  sortState: SortState,
  evaluatorLabels: ReadonlyMap<string, string>,
  evaluatorDescriptions: ReadonlyMap<string, string>,
  stageCountByEvaluatorKey: ReadonlyMap<string, number>,
): V2EvaluatorResult[] => orderTableData({
  data: items,
  sortStates: sortState.field ? [sortState] : [],
  getSortValue: (result, field) => matrixResultSortValue(
    result,
    field,
    evaluatorLabels,
    evaluatorDescriptions,
    stageCountByEvaluatorKey,
  ),
});

export const selectPage = <T,>(
  items: T[],
  page: number,
  pageSize: number,
): T[] => {
  const start = page * pageSize;
  return items.slice(start, start + pageSize);
};

export const selectEvaluatorRowFilterTabs = (
  items: PushEvaluatorRow[],
): Array<{ id: EvaluatorRowFilter; label: string; count: number }> => (
  EVALUATOR_ROW_FILTERS.map(item => ({
    ...item,
    count: items.filter(row => matchesEvaluatorRowFilter(row, item.id)).length,
  }))
);

export const matrixFilterCount = (
  filter: MatrixFilter,
  counts: MatrixCounts,
): number => {
  if (filter === 'all') return counts.total;
  if (filter === 'attention') return counts.attention;
  return counts[filter];
};

export const selectMatrixFilterTabs = (
  counts: MatrixCounts,
): Array<{ id: MatrixFilter; label: string; count: number }> => (
  MATRIX_FILTERS.map(item => ({
    ...item,
    count: matrixFilterCount(item.id, counts),
  }))
);

export const selectStageCountByEvaluatorKey = (
  results: V2EvaluatorResult[],
  stages: PushSemanticStageDetail[],
): Map<string, number> => new Map(
  results.map(result => [
    v2EvaluatorKey(result),
    matchV2EvaluatorStages(result, stages).length,
  ]),
);
