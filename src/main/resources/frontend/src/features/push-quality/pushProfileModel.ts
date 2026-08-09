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
