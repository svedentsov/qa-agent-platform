import type { PushEvaluatorResultSummaryItem } from './types';

export type PushEvaluatorGroupDefinition = {
  groupCode: string;
  label: string;
  chartLabel: string;
  familyCodes: readonly string[];
};

export type PushEvaluatorGroupSummary = PushEvaluatorGroupDefinition & {
  evaluatorCount: number;
  averageScore: number | null;
  coveragePercent: number | null;
};

/**
 * UI-level groups keep the detailed backend familyCode untouched while making
 * the score overview aligned with the six-sector reference chart.
 */
export const PUSH_EVALUATOR_GROUPS: readonly PushEvaluatorGroupDefinition[] = [
  {
    groupCode: 'STRUCTURE',
    label: 'Структура',
    chartLabel: 'Структура',
    familyCodes: ['LENGTH', 'COMPOSITION', 'INDEPENDENCE'],
  },
  {
    groupCode: 'LANGUAGE_STYLE',
    label: 'Язык и стиль',
    chartLabel: 'Язык и стиль',
    familyCodes: ['LEXICON', 'REPETITION', 'STYLE'],
  },
  {
    groupCode: 'PRESENTATION',
    label: 'Оформление',
    chartLabel: 'Оформление',
    familyCodes: ['PUNCTUATION', 'FORMAT', 'EMOJI'],
  },
  {
    groupCode: 'CONTEXT_DATA',
    label: 'Контекст и данные',
    chartLabel: 'Контекст',
    familyCodes: ['ADDRESS', 'CALENDAR', 'COUNTRY', 'CULTURE', 'NUMBERS'],
  },
  {
    groupCode: 'MARKETING_BRAND',
    label: 'Маркетинг и бренд',
    chartLabel: 'Маркетинг',
    familyCodes: ['CALL_TO_ACTION', 'PROMO', 'BRAND'],
  },
  {
    groupCode: 'SAFETY_ETHICS',
    label: 'Этика и риски',
    chartLabel: 'Этика и риски',
    familyCodes: ['HEALTH', 'ALCOHOL', 'ETHICS'],
  },
];

const groupByCode = new Map(
  PUSH_EVALUATOR_GROUPS.map(group => [group.groupCode, group]),
);

const groupByFamilyCode = new Map(
  PUSH_EVALUATOR_GROUPS.flatMap(group => group.familyCodes.map(
    familyCode => [familyCode, group] as const,
  )),
);

const FALLBACK_GROUP = PUSH_EVALUATOR_GROUPS.find(
  group => group.groupCode === 'CONTEXT_DATA',
) ?? PUSH_EVALUATOR_GROUPS[0]!;

const finiteAverage = (values: Array<number | null>): number | null => {
  const finiteValues = values.filter(
    (value): value is number => value !== null && Number.isFinite(value),
  );
  if (finiteValues.length === 0) return null;
  return finiteValues.reduce((sum, value) => sum + value, 0)
    / finiteValues.length;
};

export const pushEvaluatorGroupForFamily = (
  familyCode: string,
): PushEvaluatorGroupDefinition => groupByFamilyCode.get(familyCode)
  ?? FALLBACK_GROUP;

export const pushEvaluatorGroupCodeForFamily = (
  familyCode: string,
): string => pushEvaluatorGroupForFamily(familyCode).groupCode;

export const pushEvaluatorGroupLabel = (groupCode: string): string => (
  groupByCode.get(groupCode)?.label
  ?? groupCode
);

export const pushEvaluatorGroupLabelForFamily = (
  familyCode: string,
): string => pushEvaluatorGroupForFamily(familyCode).label;

export const averagePushEvaluatorGroupScore = (
  items: PushEvaluatorResultSummaryItem[],
): number | null => finiteAverage(items.map(item => item.averageScore));

export const summarizePushEvaluatorGroups = (
  items: PushEvaluatorResultSummaryItem[],
  options: { includeEmpty?: boolean } = {},
): PushEvaluatorGroupSummary[] => {
  const groupedItems = new Map<string, PushEvaluatorResultSummaryItem[]>();
  for (const item of items) {
    const groupCode = pushEvaluatorGroupCodeForFamily(item.familyCode);
    groupedItems.set(groupCode, [...(groupedItems.get(groupCode) ?? []), item]);
  }

  return PUSH_EVALUATOR_GROUPS.flatMap((definition) => {
    const groupItems = groupedItems.get(definition.groupCode);
    if (!groupItems?.length) {
      return options.includeEmpty ? [{
        ...definition,
        familyCodes: [],
        evaluatorCount: 0,
        averageScore: null,
        coveragePercent: null,
      }] : [];
    }
    const familyCodes = Array.from(new Set(
      groupItems.map(item => item.familyCode),
    ));
    return [{
      ...definition,
      familyCodes,
      evaluatorCount: groupItems.length,
      averageScore: averagePushEvaluatorGroupScore(groupItems),
      coveragePercent: finiteAverage(
        groupItems.map(item => Number.isFinite(item.coveragePercent)
          ? item.coveragePercent
          : null),
      ),
    }];
  });
};
