import type {
  PushProfileForm,
  PushProfileReferenceType,
} from './pushProfileApi';

export const PUSH_PROFILE_ROOT =
  '/ai-agent-testing/push-quality/profiles';

export const pushProfileWithProject = (
  path: string,
  projectId: string,
): string => {
  if (!projectId) return path;
  return `${path}?${new URLSearchParams({ projectId }).toString()}`;
};

export const pushProfileFormErrors = (
  form: PushProfileForm,
): string[] => {
  const errors: string[] = [];
  if (!form.name.trim()) errors.push('Укажите название профиля.');
  if (form.scope.campaignTypes.length === 0) errors.push('Выберите хотя бы один тип кампании.');
  if (form.scope.platforms.length === 0) errors.push('Выберите хотя бы одну платформу.');
  if (form.scope.providers.length === 0) errors.push('Выберите хотя бы одного провайдера.');
  if (form.evaluatorBindings.length === 0) {
    errors.push('Выберите хотя бы одну проверку и её точную версию.');
  }
  if (form.evaluatorBindings.some(binding => !binding.evaluatorVersionId)) {
    errors.push('Для каждой проверки выберите точную версию.');
  }
  const formula = form.scoreFormula;
  if (formula) {
    const exactBindings = new Map(form.evaluatorBindings.map(binding => [
      binding.evaluatorCode,
      binding.evaluatorVersionId,
    ]));
    if (formula.evaluatorWeights.length !== exactBindings.size
      || formula.evaluatorWeights.some(weight => (
        exactBindings.get(weight.evaluatorCode) !== weight.evaluatorVersionId
      ))) {
      errors.push('Числовая формула должна включать точную версию каждой выбранной проверки.');
    }
    if (formula.groups.reduce((sum, group) => sum + group.weight, 0) !== 100) {
      errors.push('Сумма весов групп должна быть равна 100%.');
    }
    for (const group of formula.groups) {
      const members = formula.evaluatorWeights.filter(
        weight => weight.groupId === group.groupId,
      );
      if (members.length === 0) {
        errors.push(`Группа «${group.label}» не содержит проверок.`);
      } else if (members.reduce((sum, member) => sum + member.weight, 0) !== 100) {
        errors.push(`Сумма весов проверок в группе «${group.label}» должна быть равна 100%.`);
      }
    }
    if (formula.minimumCoverage <= 0 || formula.minimumCoverage > 1) {
      errors.push('Минимальное покрытие должно быть больше 0 и не больше 1.');
    }
    let expectedLower = 0;
    for (const band of formula.displayBands) {
      if (band.lowerInclusive !== expectedLower
        || band.upperExclusive <= band.lowerInclusive) {
        errors.push('Диапазоны оценки должны непрерывно покрывать интервал от 0 до 1.');
        break;
      }
      expectedLower = band.upperExclusive;
    }
    if (expectedLower !== 1) {
      errors.push('Диапазоны оценки должны заканчиваться значением 1.');
    }
  }
  return errors;
};

export const PUSH_PROFILE_REFERENCE_LABELS: Record<
  PushProfileReferenceType,
  string
> = {
  COUNTRY_POLICY: 'Правила страны',
  HOLIDAY_POLICY: 'Праздничные правила',
  LEGAL_REFERENCE: 'Юридические ограничения',
  EMOJI_COMPATIBILITY_POLICY: 'Совместимость emoji',
  PRODUCT_CATALOG: 'Каталог продуктов',
  EDITORIAL_LEXICON: 'Редакционный словарь',
  PAIN_WORD_LIST: 'Нежелательные слова',
  BRAND_DICTIONARY: 'Написание брендов',
  WORD_REPLACEMENTS: 'Замены слов',
  EXCEPTIONS: 'Исключения',
  EMOJI_ALLOWLIST: 'Разрешённые emoji',
};

export const pushProfileErrorMessage = (error: unknown): string => (
  error instanceof Error && error.message
    ? error.message
    : 'Не удалось выполнить операцию. Повторите попытку.'
);
