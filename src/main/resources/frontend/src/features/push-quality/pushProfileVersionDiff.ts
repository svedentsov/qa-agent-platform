import type { PushProfileForm } from './pushProfileApi';

export type PushProfileVersionDiffChange = 'ADDED' | 'REMOVED' | 'MODIFIED';

export interface PushProfileVersionDiffItem {
  key: string;
  label: string;
  change: PushProfileVersionDiffChange;
  summary: string;
  evaluatorCodes?: string[];
  before?: string;
  after?: string;
}

export interface PushProfileVersionDiffSection {
  id: 'identity' | 'groups' | 'evaluators' | 'calculation' | 'thresholds' | 'policy';
  label: string;
  items: PushProfileVersionDiffItem[];
}

export interface PushProfileVersionDiff {
  sections: PushProfileVersionDiffSection[];
  changedItemCount: number;
}

type ComparableEntry = { label: string; value: unknown; evaluatorCodes?: string[] };
type EntryMap = Map<string, ComparableEntry>;

const stableValue = (value: unknown): unknown => {
  if (Array.isArray(value)) return value.map(stableValue).sort(compareStableValues);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value as Record<string, unknown>)
      .sort(([left], [right]) => left.localeCompare(right))
      .map(([key, nested]) => [key, stableValue(nested)]));
  }
  return value ?? null;
};

const compareStableValues = (left: unknown, right: unknown): number => (
  JSON.stringify(left).localeCompare(JSON.stringify(right))
);

const equivalent = (left: unknown, right: unknown): boolean => (
  JSON.stringify(stableValue(left)) === JSON.stringify(stableValue(right))
);

const present = (value: unknown): string => {
  if (value === null || value === undefined || value === '') return 'Не задано';
  if (typeof value === 'boolean') return value ? 'Включено' : 'Выключено';
  if (typeof value === 'number') return String(value);
  if (typeof value === 'string') return value;
  if (Array.isArray(value)) return value.length === 0
    ? 'Нет'
    : value.map(present).join(', ');
  return Object.entries(value as Record<string, unknown>)
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([key, nested]) => `${key}: ${present(nested)}`)
    .join('; ');
};

const reviewFieldLabels: Record<string, string> = {
  version: 'закреплённая версия проверки',
  enabled: 'статус',
  references: 'версии справочников',
  referenceEntries: 'записи справочников',
  group: 'группа расчёта',
  participatesInCalculation: 'участие в расчёте',
  weight: 'вес',
  aggregation: 'агрегация',
  label: 'название',
  from: 'нижняя граница',
  to: 'верхняя граница',
  color: 'цветовая зона',
  red: 'красная граница',
  yellow: 'жёлтая граница',
  green: 'зелёная граница',
  minimum: 'минимальная оценка',
  operator: 'условие порога',
  action: 'действие при нарушении',
  advisory: 'учёт рекомендаций',
  hardGate: 'блокирующее правило',
  mode: 'способ округления',
  displayScale: 'точность отображения',
  inheritWorstRowVerdict: 'учёт худшего результата',
  partialFailureAction: 'действие при частичной ошибке',
  incompleteAuditAction: 'действие при неполной проверке',
  minimumScore: 'минимальная оценка',
  belowMinimumAction: 'действие ниже порога',
};

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const isTechnicalIdentifier = (value: string): boolean => (
  /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(value)
  || /^GROUP_[A-Z0-9]+$/.test(value)
);

const presentForReview = (value: unknown): string => {
  if (typeof value === 'string' && isTechnicalIdentifier(value)) return 'закреплённый ID';
  if (Array.isArray(value)) return `${value.length} элем.`;
  if (isRecord(value)) return `${Object.keys(value).length} настроек`;
  return present(value);
};

const reviewSummary = (before: unknown, after: unknown): string => {
  if (isRecord(before) || isRecord(after)) {
    const left = isRecord(before) ? before : {};
    const right = isRecord(after) ? after : {};
    const changedFields = Array.from(new Set([...Object.keys(left), ...Object.keys(right)]))
      .filter(key => !equivalent(left[key], right[key]))
      .map(key => reviewFieldLabels[key] ?? key);
    return changedFields.length > 0
      ? `${before === undefined ? 'Настроены' : after === undefined ? 'Удалены' : 'Изменены'}: ${changedFields.join(', ')}.`
      : 'Настройки изменены.';
  }
  if (before === undefined) return presentForReview(after);
  if (after === undefined) return presentForReview(before);
  if (typeof before === 'string' && typeof after === 'string'
    && isTechnicalIdentifier(before) && isTechnicalIdentifier(after)) {
    return 'Закреплённая версия изменена.';
  }
  return `${presentForReview(before)} → ${presentForReview(after)}`;
};

const item = (
  key: string,
  label: string,
  before: unknown,
  after: unknown,
): PushProfileVersionDiffItem | null => {
  if (equivalent(before, after)) return null;
  const summary = reviewSummary(before, after);
  if (before === undefined) return { key, label, change: 'ADDED', summary, after: present(after) };
  if (after === undefined) return { key, label, change: 'REMOVED', summary, before: present(before) };
  return { key, label, change: 'MODIFIED', summary, before: present(before), after: present(after) };
};

const mapItems = (before: EntryMap, after: EntryMap): PushProfileVersionDiffItem[] => {
  const keys = Array.from(new Set([...before.keys(), ...after.keys()])).sort((left, right) => (
    left.localeCompare(right)
  ));
  return keys.flatMap(key => {
    const left = before.get(key);
    const right = after.get(key);
    const change = item(key, right?.label ?? left?.label ?? key, left?.value, right?.value);
    if (change) change.evaluatorCodes = right?.evaluatorCodes ?? left?.evaluatorCodes;
    return change ? [change] : [];
  });
};

const section = (
  id: PushProfileVersionDiffSection['id'],
  label: string,
  items: Array<PushProfileVersionDiffItem | null>,
): PushProfileVersionDiffSection | null => {
  const changes = items.filter((candidate): candidate is PushProfileVersionDiffItem => candidate !== null);
  return changes.length > 0 ? { id, label, items: changes } : null;
};

const mapOf = (entries: Array<[string, ComparableEntry]>): EntryMap => new Map(entries);

const groupLabel = (form: PushProfileForm, groupId: string): string => (
  form.scoreFormula?.groups.find(group => group.groupId === groupId)?.label ?? 'без названия'
);

const evaluatorBindings = (form: PushProfileForm): EntryMap => mapOf(
  form.evaluatorBindings.map((binding): [string, ComparableEntry] => {
    return [binding.evaluatorCode, {
      label: `Проверка ${binding.evaluatorCode}`,
      evaluatorCodes: [binding.evaluatorCode],
      value: {
        version: binding.evaluatorVersionId,
        enabled: binding.enabled ?? true,
        references: binding.referenceBindings ?? {},
        referenceEntries: binding.referenceEntryBindings ?? {},
      },
    }];
  }),
);

const scoringGroups = (form: PushProfileForm): EntryMap => mapOf(
  (form.scoreFormula?.groups ?? []).map((group): [string, ComparableEntry] => [group.groupId, {
    label: `Группа ${group.label}`,
    value: {
      label: group.label,
      enabled: group.enabled ?? true,
      participatesInCalculation: group.participatesInCalculation ?? true,
      weight: group.weight,
      aggregation: group.aggregation,
    },
  }]),
);

const scoringMembers = (form: PushProfileForm): EntryMap => mapOf(
  (form.scoreFormula?.evaluatorWeights ?? []).map((member): [string, ComparableEntry] => [
    member.evaluatorCode,
    {
      label: `Расчёт проверки ${member.evaluatorCode}`,
      evaluatorCodes: [member.evaluatorCode],
      value: {
        version: member.evaluatorVersionId,
        group: member.groupId,
        enabled: member.enabled ?? true,
        participatesInCalculation: member.participatesInCalculation ?? true,
        weight: member.weight,
        aggregation: member.aggregation,
      },
    },
  ]),
);

const displayBands = (form: PushProfileForm): EntryMap => mapOf(
  (form.scoreFormula?.displayBands ?? []).map((band): [string, ComparableEntry] => [band.bandCode, {
    label: `Диапазон ${band.label}`,
    value: {
      label: band.label,
      from: band.lowerInclusive,
      to: band.upperExclusive,
      color: band.colorToken,
    },
  }]),
);

const scoreBandOverrides = (form: PushProfileForm): EntryMap => mapOf(
  (form.scoreFormula?.scoreBandOverrides ?? []).map((override): [string, ComparableEntry] => {
    const key = `${override.scope}:${override.target}`;
    return [key, {
      label: `Порог ${override.scope === 'GROUP' ? 'группы' : 'проверки'} ${override.scope === 'GROUP' ? groupLabel(form, override.target) : override.target}`,
      evaluatorCodes: override.scope === 'EVALUATOR' ? [override.target] : undefined,
      value: {
        red: override.redLowerInclusive,
        yellow: override.yellowLowerInclusive,
        green: override.greenLowerInclusive,
      },
    }];
  }),
);

const floorRules = (form: PushProfileForm): EntryMap => mapOf(
  (form.decisionPolicy?.floorRules ?? []).map((rule): [string, ComparableEntry] => {
    const targets = [...rule.targets].sort((left, right) => left.localeCompare(right));
    const key = `${rule.scope}:${targets.join(',')}`;
    return [key, {
      label: `Правило блокировки ${rule.scope === 'GROUP' ? 'группы' : 'проверки'}: ${rule.scope === 'GROUP' ? targets.map(target => groupLabel(form, target)).join(', ') : targets.join(', ')}`,
      evaluatorCodes: rule.scope === 'EVALUATOR' ? targets : undefined,
      value: {
        minimum: rule.minimumScore,
        operator: rule.operator,
        action: rule.onBreach,
        advisory: rule.allowAdvisory,
        hardGate: rule.hardGate,
      },
    }];
  }),
);

const verdictBands = (form: PushProfileForm): EntryMap => mapOf(
  (form.decisionPolicy?.rowVerdictBands ?? []).map((band): [string, ComparableEntry] => [band.verdict, {
    label: `Вердикт ${band.verdict}`,
    value: {
      from: band.minInclusive,
      to: band.maxExclusive ?? band.maxInclusive ?? null,
    },
  }]),
);

const zoneRules = (form: PushProfileForm): EntryMap => mapOf(
  (form.decisionPolicy?.zoneRules ?? []).map((rule): [string, ComparableEntry] => {
    const key = `${rule.scope}:${rule.zone}`;
    return [key, {
      label: `Зона ${rule.scope}: ${rule.zone}`,
      value: rule.action,
    }];
  }),
);

/**
 * Compares only the semantic configuration of two profile forms. Collection
 * order and schema-only v1→v2 defaults do not create a change.
 */
export const diffPushProfileForms = (
  base: PushProfileForm,
  draft: PushProfileForm,
): PushProfileVersionDiff => {
  const formula = section('calculation', 'Расчёт оценки', [
    item('formula-present', 'Формула расчёта', Boolean(base.scoreFormula), Boolean(draft.scoreFormula)),
    item('formula-reducer', 'Способ расчёта', base.scoreFormula?.reducer, draft.scoreFormula?.reducer),
    item('formula-missing-results', 'Обработка неполных результатов', base.scoreFormula?.missingResultPolicy, draft.scoreFormula?.missingResultPolicy),
    item('formula-minimum-coverage', 'Минимальное покрытие', base.scoreFormula?.minimumCoverage, draft.scoreFormula?.minimumCoverage),
    item('formula-rounding', 'Округление', base.scoreFormula?.roundingPolicy, draft.scoreFormula?.roundingPolicy),
    ...mapItems(scoringMembers(base), scoringMembers(draft)),
  ]);
  const thresholds = section('thresholds', 'Пороги и блокировки', [
    ...mapItems(displayBands(base), displayBands(draft)),
    ...mapItems(scoreBandOverrides(base), scoreBandOverrides(draft)),
    ...mapItems(floorRules(base), floorRules(draft)),
  ]);
  const policy = section('policy', 'Политика решения', [
    item('policy-present', 'Политика решения', Boolean(base.decisionPolicy), Boolean(draft.decisionPolicy)),
    item('policy-incomplete', 'Действие при неполном результате', base.decisionPolicy?.incompleteResultAction, draft.decisionPolicy?.incompleteResultAction),
    item('policy-batch', 'Правила пакетного решения', base.decisionPolicy?.batchPolicy, draft.decisionPolicy?.batchPolicy),
    item('policy-platform-gates', 'Версия системных ограничений', base.decisionPolicy?.platformHardGatePolicyVersion, draft.decisionPolicy?.platformHardGatePolicyVersion),
    ...mapItems(verdictBands(base), verdictBands(draft)),
    ...mapItems(zoneRules(base), zoneRules(draft)),
  ]);
  const sections = [
    section('identity', 'Название и описание', [
      item('name', 'Название', base.name, draft.name),
      item('description', 'Описание', base.description, draft.description),
    ]),
    section('groups', 'Группы', mapItems(scoringGroups(base), scoringGroups(draft))),
    section('evaluators', 'Проверки и версии справочников', mapItems(
      evaluatorBindings(base),
      evaluatorBindings(draft),
    )),
    formula,
    thresholds,
    policy,
  ].filter((candidate): candidate is PushProfileVersionDiffSection => candidate !== null);
  return {
    sections,
    changedItemCount: sections.reduce((total, candidate) => total + candidate.items.length, 0),
  };
};
