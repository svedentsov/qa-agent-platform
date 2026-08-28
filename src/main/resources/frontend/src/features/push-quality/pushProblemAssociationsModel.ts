import type {
  PushProblemAssociationEvaluator,
  PushProblemAssociationMetricScale,
  PushProblemAssociationPair,
  PushProblemAssociationsResponse,
} from './pushQualityApiContract.generated';
import type { PushProblemAssociationFilters } from './api';

export type PushProblemAssociationMetric = 'jaccard' | 'count' | 'lift';
export type PushProblemAssociationGrouping = 'macro' | 'score';
export type PushProblemAssociationView = 'matrix' | 'table';
export type PushProblemAssociationLowSupport = 'hide' | 'dim';
export type PushProblemAssociationDetailTab = 'runs' | 'rows' | 'result';

export type PushProblemAssociationUrlState = {
  filters: PushProblemAssociationFilters;
  metric: PushProblemAssociationMetric;
  grouping: PushProblemAssociationGrouping;
  view: PushProblemAssociationView;
  lowSupport: PushProblemAssociationLowSupport;
  query: string;
  leftEvaluator: string;
  rightEvaluator: string;
  detailTab: PushProblemAssociationDetailTab;
};

export type PushProblemAssociationGroup = {
  id: string;
  label: string;
  evaluators: PushProblemAssociationEvaluator[];
};

const WINDOW_DAYS = new Set([7, 30, 90]);
const RUN_TYPES = new Set(['INITIAL', 'FULL_RESCORE']);
const ROW_VERDICTS = new Set(['PASS', 'REVIEW', 'BLOCK']);

export const PUSH_PROBLEM_ASSOCIATION_DEFAULT_FILTERS:
PushProblemAssociationFilters = {
  windowDays: 90,
  runTypes: ['INITIAL', 'FULL_RESCORE'],
  rowVerdicts: [],
  minimumSupportRows: 10,
  minimumSupportRuns: 3,
  includeLowSupport: true,
};

const positiveInteger = (
  value: string | null,
  fallback: number,
  maximum: number,
): number => {
  const parsed = Number.parseInt(value ?? '', 10);
  return Number.isInteger(parsed) && parsed >= 1 && parsed <= maximum
    ? parsed
    : fallback;
};

const csv = (value: string | null, allowed: ReadonlySet<string>): string[] => (
  Array.from(new Set((value ?? '')
    .split(',')
    .map(item => item.trim().toUpperCase())
    .filter(item => allowed.has(item))))
);

export const parsePushProblemAssociationUrlState = (
  search: string,
): PushProblemAssociationUrlState => {
  const parameters = new URLSearchParams(search);
  const from = parameters.get('from') ?? undefined;
  const to = parameters.get('to') ?? undefined;
  const requestedWindow = Number(parameters.get('windowDays'));
  const windowDays = WINDOW_DAYS.has(requestedWindow) ? requestedWindow : 90;
  const runTypes = csv(parameters.get('runTypes'), RUN_TYPES);
  const lowSupport = parameters.get('lowSupport') === 'hide' ? 'hide' : 'dim';
  return {
    filters: {
      ...PUSH_PROBLEM_ASSOCIATION_DEFAULT_FILTERS,
      ...(from && to ? { from, to, windowDays: undefined } : { windowDays }),
      segmentId: parameters.get('segmentId') ?? undefined,
      profileId: parameters.get('profileId') ?? undefined,
      source: parameters.get('source') ?? undefined,
      runTypes: (runTypes.length > 0
        ? runTypes
        : PUSH_PROBLEM_ASSOCIATION_DEFAULT_FILTERS.runTypes
      ) as PushProblemAssociationFilters['runTypes'],
      rowVerdicts: csv(
        parameters.get('rowVerdicts'),
        ROW_VERDICTS,
      ) as PushProblemAssociationFilters['rowVerdicts'],
      minimumSupportRows: positiveInteger(
        parameters.get('minimumSupportRows'),
        10,
        100000,
      ),
      minimumSupportRuns: positiveInteger(
        parameters.get('minimumSupportRuns'),
        3,
        10000,
      ),
      includeLowSupport: lowSupport === 'dim',
    },
    metric: parameters.get('metric') === 'count'
      || parameters.get('metric') === 'lift'
      ? parameters.get('metric') as PushProblemAssociationMetric
      : 'jaccard',
    grouping: parameters.get('grouping') === 'score' ? 'score' : 'macro',
    view: parameters.get('view') === 'table' ? 'table' : 'matrix',
    lowSupport,
    query: parameters.get('q') ?? '',
    leftEvaluator: parameters.get('leftEvaluator') ?? '',
    rightEvaluator: parameters.get('rightEvaluator') ?? '',
    detailTab: parameters.get('detailTab') === 'runs'
      || parameters.get('detailTab') === 'result'
      ? parameters.get('detailTab') as PushProblemAssociationDetailTab
      : 'rows',
  };
};

export const writePushProblemAssociationUrlState = (
  currentSearch: string,
  state: PushProblemAssociationUrlState,
  projectId: string,
): string => {
  const parameters = new URLSearchParams(currentSearch);
  const write = (key: string, value: string | undefined) => {
    if (value) parameters.set(key, value);
    else parameters.delete(key);
  };
  write('projectId', projectId || undefined);
  if (state.filters.from && state.filters.to) {
    write('from', state.filters.from);
    write('to', state.filters.to);
    parameters.delete('windowDays');
  } else {
    write('windowDays', String(state.filters.windowDays ?? 90));
    parameters.delete('from');
    parameters.delete('to');
  }
  write('segmentId', state.filters.segmentId);
  write('profileId', state.filters.profileId);
  write('source', state.filters.source);
  write('runTypes', state.filters.runTypes.join(','));
  write('rowVerdicts', state.filters.rowVerdicts.join(','));
  write('minimumSupportRows', String(state.filters.minimumSupportRows));
  write('minimumSupportRuns', String(state.filters.minimumSupportRuns));
  write('lowSupport', state.lowSupport);
  write('metric', state.metric);
  write('grouping', state.grouping);
  write('view', state.view);
  write('q', state.query.trim() || undefined);
  write('leftEvaluator', state.leftEvaluator || undefined);
  write('rightEvaluator', state.rightEvaluator || undefined);
  write('detailTab', state.leftEvaluator && state.rightEvaluator
    ? state.detailTab
    : undefined);
  return parameters.toString();
};

export const pushProblemAssociationPairKey = (
  leftOrdinal: number,
  rightOrdinal: number,
): string => leftOrdinal < rightOrdinal
  ? `${leftOrdinal}:${rightOrdinal}`
  : `${rightOrdinal}:${leftOrdinal}`;

export const pushProblemAssociationPairIndex = (
  pairs: readonly PushProblemAssociationPair[],
): ReadonlyMap<string, PushProblemAssociationPair> => new Map(
  pairs.map(pair => [
    pushProblemAssociationPairKey(pair.leftOrdinal, pair.rightOrdinal),
    pair,
  ]),
);

const close = (left: number | null, right: number | null): boolean => {
  if (left === null || right === null) return left === right;
  return Math.abs(left - right) <= 1e-8;
};

export const validatePushProblemAssociations = (
  value: PushProblemAssociationsResponse,
): PushProblemAssociationsResponse => {
  if (value.contractVersion !== 'push-evaluator-problem-associations-v1') {
    throw new Error('Сервер вернул неподдерживаемую версию матрицы связей.');
  }
  const ordinals = new Set<number>();
  value.evaluators.forEach((evaluator, index) => {
    if (evaluator.ordinal !== index || ordinals.has(evaluator.ordinal)) {
      throw new Error('Каталог проверок в снимке не имеет стабильного порядка.');
    }
    ordinals.add(evaluator.ordinal);
  });
  const keys = new Set<string>();
  value.pairs.forEach((pair) => {
    const key = pushProblemAssociationPairKey(
      pair.leftOrdinal,
      pair.rightOrdinal,
    );
    const expectedJaccard = pair.unionProblemRows > 0
      ? pair.coAffectedRows / pair.unionProblemRows
      : null;
    const expectedRate = pair.eligibleRows > 0
      ? pair.coAffectedRows / pair.eligibleRows
      : null;
    const expectedLift = pair.eligibleRows > 0
      && pair.leftProblemRows > 0
      && pair.rightProblemRows > 0
      ? (pair.coAffectedRows * pair.eligibleRows)
        / (pair.leftProblemRows * pair.rightProblemRows)
      : null;
    if (pair.leftOrdinal >= pair.rightOrdinal
      || !ordinals.has(pair.leftOrdinal)
      || !ordinals.has(pair.rightOrdinal)
      || keys.has(key)
      || pair.coAffectedRows > pair.leftProblemRows
      || pair.coAffectedRows > pair.rightProblemRows
      || pair.unionProblemRows > pair.eligibleRows
      || !close(pair.jaccard, expectedJaccard)
      || !close(pair.coProblemRate, expectedRate)
      || !close(pair.lift, expectedLift)) {
      throw new Error('Снимок содержит несогласованную пару проверок.');
    }
    keys.add(key);
  });
  return value;
};

export const pushProblemAssociationMetricValue = (
  pair: PushProblemAssociationPair,
  metric: PushProblemAssociationMetric,
): number | null => {
  if (metric === 'count') return pair.coAffectedRows;
  return pair[metric];
};

export const formatPushProblemAssociationMetric = (
  pair: PushProblemAssociationPair,
  metric: PushProblemAssociationMetric,
): string => {
  const value = pushProblemAssociationMetricValue(pair, metric);
  if (value === null || !Number.isFinite(value)) return '—';
  if (metric === 'count') return value.toLocaleString('ru-RU');
  const formatted = value.toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
  return metric === 'lift' ? `${formatted}×` : formatted;
};

export const pushProblemAssociationMetricBin = (
  pair: PushProblemAssociationPair,
  metric: PushProblemAssociationMetric,
  scale: PushProblemAssociationMetricScale,
): number | null => {
  const value = pushProblemAssociationMetricValue(pair, metric);
  if (value === null || !Number.isFinite(value)) return null;
  const boundaries = scale.boundaries;
  if (boundaries.length < 2) return 0;
  for (let index = 1; index < boundaries.length; index += 1) {
    if (value < boundaries[index]) return index - 1;
  }
  return boundaries.length - 2;
};

const MACRO_GROUP_LABELS: Record<string, string> = {
  STRUCTURE: 'Структура',
  LANGUAGE_STYLE: 'Язык и стиль',
  PRESENTATION: 'Оформление',
  CONTEXT_DATA: 'Контекст и данные',
  MARKETING_BRAND: 'Маркетинг и бренд',
  SAFETY_ETHICS: 'Этика и риски',
  OTHER: 'Прочее',
};

const MACRO_GROUP_ORDER = Object.keys(MACRO_GROUP_LABELS);

export const pushProblemAssociationGroupLabel = (
  grouping: PushProblemAssociationGrouping,
  id: string,
): string => grouping === 'macro'
  ? MACRO_GROUP_LABELS[id] ?? 'Прочее'
  : id === 'UNGROUPED' ? 'Без score-группы' : id;

export const groupPushProblemAssociationEvaluators = (
  evaluators: readonly PushProblemAssociationEvaluator[],
  grouping: PushProblemAssociationGrouping,
): PushProblemAssociationGroup[] => {
  const groups = new Map<string, PushProblemAssociationEvaluator[]>();
  evaluators.forEach((evaluator) => {
    const id = grouping === 'macro'
      ? evaluator.uiMacroGroupCode || 'OTHER'
      : evaluator.scoreGroupId || 'UNGROUPED';
    groups.set(id, [...(groups.get(id) ?? []), evaluator]);
  });
  return Array.from(groups, ([id, items]) => ({
    id,
    label: pushProblemAssociationGroupLabel(grouping, id),
    evaluators: [...items].sort((left, right) => (
      left.ordinal - right.ordinal
      || left.evaluatorName.localeCompare(right.evaluatorName, 'ru')
    )),
  })).sort((left, right) => grouping === 'macro'
    ? (MACRO_GROUP_ORDER.indexOf(left.id) - MACRO_GROUP_ORDER.indexOf(right.id))
    : (left.evaluators[0]?.ordinal ?? 0) - (right.evaluators[0]?.ordinal ?? 0));
};

export const filterPushProblemAssociationEvaluators = (
  evaluators: readonly PushProblemAssociationEvaluator[],
  query: string,
): PushProblemAssociationEvaluator[] => {
  const normalized = query.trim().toLocaleLowerCase('ru-RU');
  if (!normalized) return [...evaluators];
  return evaluators.filter(evaluator => [
    evaluator.evaluatorCode,
    evaluator.evaluatorName,
    evaluator.familyCode,
    evaluator.scoreGroupId,
    pushProblemAssociationGroupLabel('macro', evaluator.uiMacroGroupCode),
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalized)));
};

export const sortPushProblemAssociationPairs = (
  pairs: readonly PushProblemAssociationPair[],
  metric: PushProblemAssociationMetric,
): PushProblemAssociationPair[] => [...pairs].sort((left, right) => {
  const leftValue = pushProblemAssociationMetricValue(left, metric);
  const rightValue = pushProblemAssociationMetricValue(right, metric);
  if (leftValue === null && rightValue !== null) return 1;
  if (leftValue !== null && rightValue === null) return -1;
  if (leftValue !== null && rightValue !== null && leftValue !== rightValue) {
    return rightValue - leftValue;
  }
  return right.coAffectedRows - left.coAffectedRows
    || right.supportRuns - left.supportRuns
    || left.leftOrdinal - right.leftOrdinal
    || left.rightOrdinal - right.rightOrdinal;
});
