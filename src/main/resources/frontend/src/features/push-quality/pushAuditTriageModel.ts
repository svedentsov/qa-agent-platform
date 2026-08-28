import type {
  PushEvaluatorTriageMatrixCell,
  PushEvaluatorTriageMatrixColumn,
  PushEvaluatorTriageMatrixRow,
} from './pushQualityApiContract.generated';
import {
  PUSH_EVALUATOR_GROUPS,
  pushEvaluatorGroupForFamily,
  type PushEvaluatorGroupDefinition,
} from './pushQualityEvaluatorGroups';
import { pushQualityScoreCellTone } from './pushQualityScoreCellTone';

export type PushTriageMode = 'score' | 'state';
export type PushTriageDirection = 'asc' | 'desc';
export type PushTriageSort =
  | 'row-number'
  | 'row-score'
  | 'attention'
  | 'worst-score';

export type PushTriageFilters = {
  query: string;
  attentionOnly: boolean;
  systemVerdict: string;
  effectiveVerdict: string;
  severity: string;
  reviewState: string;
  duplicate: string;
  clusterId: string;
  resultPresence: string;
  status: string;
  minimumScore: number | null;
  maximumScore: number | null;
};

export type PushTriageColumnGroup = {
  definition: PushEvaluatorGroupDefinition;
  columns: PushEvaluatorTriageMatrixColumn[];
};

export type PushTriageCellTone =
  | 'excellent'
  | 'good'
  | 'watch'
  | 'risk'
  | 'neutral'
  | 'missing';

export const PUSH_TRIAGE_STATUS_LABELS: Record<
  PushEvaluatorTriageMatrixCell['status'],
  string
> = {
  COMPLETED: 'Выполнено',
  ABSTAINED: 'Без оценки',
  SKIPPED: 'Пропущено',
  UNAVAILABLE: 'Недоступно',
  FAILED: 'Ошибка',
  NOT_CALCULATED: 'Не рассчитано',
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

export const pushTriageScoreTone = (
  score: number | null | undefined,
): PushTriageCellTone => pushQualityScoreCellTone(score);

export const pushTriageCellRequiresAttention = (
  cell: PushEvaluatorTriageMatrixCell,
  scoreBelow: number,
): boolean => (
  cell.status === 'FAILED'
  || cell.status === 'UNAVAILABLE'
  || cell.status === 'COMPLETED'
    && finite(cell.score)
    && cell.score < scoreBelow
);

export const pushTriageCellTone = (
  cell: PushEvaluatorTriageMatrixCell,
  mode: PushTriageMode,
): PushTriageCellTone => {
  if (cell.resultPresence === 'ABSENT') return 'missing';
  if (cell.status === 'FAILED') return 'risk';
  if (cell.status === 'UNAVAILABLE') return 'watch';
  if (cell.status === 'NOT_CALCULATED') return 'missing';
  if (cell.status === 'ABSTAINED' || cell.status === 'SKIPPED') {
    return 'neutral';
  }
  return mode === 'state' ? 'good' : pushTriageScoreTone(cell.score);
};

export const pushTriageCellText = (
  cell: PushEvaluatorTriageMatrixCell,
  mode: PushTriageMode,
): string => {
  if (cell.resultPresence === 'ABSENT') return '∅';
  if (cell.status === 'FAILED') return '!';
  if (cell.status === 'UNAVAILABLE') return 'НД';
  if (cell.status === 'NOT_CALCULATED') return '—';
  if (cell.status === 'ABSTAINED') return 'А';
  if (cell.status === 'SKIPPED') return 'П';
  if (mode === 'state') return '✓';
  return finite(cell.score)
    ? cell.score.toLocaleString('ru-RU', { maximumFractionDigits: 0 })
    : '—';
};

export const pushTriageCellAccessibleName = (
  row: PushEvaluatorTriageMatrixRow,
  column: PushEvaluatorTriageMatrixColumn,
  cell: PushEvaluatorTriageMatrixCell,
  scoreBelow: number,
): string => {
  const score = finite(cell.score) ? `, оценка ${cell.score} из 100` : '';
  const presence = cell.resultPresence === 'ABSENT'
    ? ', результат отсутствует'
    : '';
  const attention = pushTriageCellRequiresAttention(cell, scoreBelow)
    ? ', требует внимания'
    : '';
  return `Строка ${row.row.rowNumber}, проверка ${column.evaluatorCode}`
    + ` «${column.evaluatorName}»${score}, статус `
    + `«${PUSH_TRIAGE_STATUS_LABELS[cell.status]}»${presence}${attention}`;
};

export const groupPushTriageColumns = (
  columns: readonly PushEvaluatorTriageMatrixColumn[],
): PushTriageColumnGroup[] => {
  const groups = new Map<string, PushTriageColumnGroup>();
  for (const column of columns) {
    const definition = pushEvaluatorGroupForFamily(column.familyCode);
    const current = groups.get(definition.groupCode);
    if (current) {
      current.columns.push(column);
    } else {
      groups.set(definition.groupCode, { definition, columns: [column] });
    }
  }
  return PUSH_EVALUATOR_GROUPS.flatMap(definition => {
    const group = groups.get(definition.groupCode);
    return group ? [group] : [];
  });
};

const normalizedText = (value: string): string => (
  value.trim().toLocaleLowerCase('ru-RU')
);

const rowMatchesQuery = (
  item: PushEvaluatorTriageMatrixRow,
  query: string,
): boolean => {
  if (!query) return true;
  const content = item.row.content;
  return [
    String(item.row.rowNumber),
    item.row.id ?? '',
    content?.title ?? '',
    content?.description ?? '',
    content?.insightTitle ?? '',
    content?.insightDescription ?? '',
  ].some(value => normalizedText(value).includes(query));
};

const cellMatches = (
  cell: PushEvaluatorTriageMatrixCell,
  filters: PushTriageFilters,
  scoreBelow: number,
): boolean => {
  if (filters.resultPresence && cell.resultPresence !== filters.resultPresence) {
    return false;
  }
  if (filters.status && cell.status !== filters.status) return false;
  if (filters.minimumScore !== null
    && (!finite(cell.score) || cell.score < filters.minimumScore)) return false;
  if (filters.maximumScore !== null
    && (!finite(cell.score) || cell.score > filters.maximumScore)) return false;
  if (filters.attentionOnly
    && !pushTriageCellRequiresAttention(cell, scoreBelow)) return false;
  return true;
};

const duplicateMatches = (
  item: PushEvaluatorTriageMatrixRow,
  duplicate: string,
): boolean => {
  if (!duplicate) return true;
  if (duplicate === 'NEAR_DUPLICATE') return item.row.semanticNearDuplicate;
  if (duplicate === 'CLUSTERED') return item.row.clusterSize > 1;
  if (duplicate === 'UNIQUE') {
    return !item.row.semanticNearDuplicate && item.row.clusterSize <= 1;
  }
  return true;
};

export const filterPushTriageRows = (
  rows: readonly PushEvaluatorTriageMatrixRow[],
  filters: PushTriageFilters,
  scoreBelow: number,
): PushEvaluatorTriageMatrixRow[] => {
  const query = normalizedText(filters.query);
  const hasCellFilter = Boolean(
    filters.status
    || filters.resultPresence
    || filters.attentionOnly
    || filters.minimumScore !== null
    || filters.maximumScore !== null,
  );
  return rows.filter(item => (
    rowMatchesQuery(item, query)
    && (!filters.systemVerdict
      || item.row.systemVerdict === filters.systemVerdict)
    && (!filters.effectiveVerdict
      || item.row.effectiveVerdict === filters.effectiveVerdict)
    && (!filters.severity || item.row.maxSeverity === filters.severity)
    && (!filters.reviewState || item.row.reviewState === filters.reviewState)
    && duplicateMatches(item, filters.duplicate)
    && (!filters.clusterId || item.row.clusterId === filters.clusterId)
    && (!hasCellFilter
      || item.cells.some(cell => cellMatches(cell, filters, scoreBelow)))
  ));
};

export const sortPushTriageRows = (
  rows: readonly PushEvaluatorTriageMatrixRow[],
  sort: PushTriageSort,
  direction?: PushTriageDirection,
): PushEvaluatorTriageMatrixRow[] => [...rows].sort((left, right) => {
  const effectiveDirection = direction ?? (sort === 'attention' ? 'desc' : 'asc');
  let comparison: number;
  if (sort === 'row-score') {
    comparison = (left.row.qualityScore ?? Number.POSITIVE_INFINITY)
      - (right.row.qualityScore ?? Number.POSITIVE_INFINITY)
  } else if (sort === 'attention') {
    comparison = left.attentionCount - right.attentionCount;
  } else if (sort === 'worst-score') {
    comparison = (left.worstNumericScore ?? Number.POSITIVE_INFINITY)
      - (right.worstNumericScore ?? Number.POSITIVE_INFINITY)
  } else {
    comparison = left.row.rowNumber - right.row.rowNumber;
  }
  return (effectiveDirection === 'desc' ? -comparison : comparison)
    || left.row.rowNumber - right.row.rowNumber;
});

export const pushTriageRowMatchesCellFilter = (
  cell: PushEvaluatorTriageMatrixCell,
  filters: PushTriageFilters,
  scoreBelow: number,
): boolean => cellMatches(cell, filters, scoreBelow);
