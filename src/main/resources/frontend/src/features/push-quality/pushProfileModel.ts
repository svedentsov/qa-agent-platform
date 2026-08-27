import type { PushProfileForm } from './pushProfileApi';

export const PUSH_PROFILE_ROOT =
  '/ai-agent-testing/push-quality/profiles';

export const pushProfileWithProject = (
  path: string,
  projectId: string,
): string => {
  if (!projectId) return path;
  return `${path}?${new URLSearchParams({ projectId }).toString()}`;
};

export type PushProfileFormField =
  | 'name'
  | 'evaluators'
  | 'formula';

export interface PushProfileFormValidation {
  errors: string[];
  fieldErrors: Partial<Record<PushProfileFormField, string[]>>;
}

export const pushProfileFormValidation = (
  form: PushProfileForm,
): PushProfileFormValidation => {
  const errors: string[] = [];
  const fieldErrors: PushProfileFormValidation['fieldErrors'] = {};
  const addError = (field: PushProfileFormField, message: string) => {
    errors.push(message);
    fieldErrors[field] = [...(fieldErrors[field] ?? []), message];
  };

  if (!form.name.trim()) addError('name', 'Укажите название профиля.');
  if (form.evaluatorBindings.length === 0) {
    addError('evaluators', 'Выберите хотя бы одну проверку.');
  }
  if (form.evaluatorBindings.some(binding => !binding.evaluatorVersionId)) {
    addError('evaluators', 'Выберите версию для каждой проверки.');
  }
  const formula = form.scoreFormula;
  if (formula) {
    const exactBindings = new Map(form.evaluatorBindings.map(binding => [
      binding.evaluatorCode,
      binding.evaluatorVersionId,
    ]));
    if (formula.evaluatorWeights.some(weight => (
        exactBindings.get(weight.evaluatorCode) !== weight.evaluatorVersionId
      ))) {
      addError('formula', 'В расчёте оценки можно использовать только выбранные проверки с их точными версиями.');
    }
    if (formula.groups.reduce((sum, group) => sum + group.weight, 0) !== 100) {
      addError('formula', 'Сумма весов групп должна быть равна 100%.');
    }
    for (const group of formula.groups) {
      const members = formula.evaluatorWeights.filter(
        weight => weight.groupId === group.groupId,
      );
      if (members.length === 0) {
        addError('formula', `Группа «${group.label}» не содержит проверок.`);
      } else if (members.reduce((sum, member) => sum + member.weight, 0) !== 100) {
        addError('formula', `Сумма весов проверок в группе «${group.label}» должна быть равна 100%.`);
      }
    }
    if (formula.minimumCoverage <= 0 || formula.minimumCoverage > 1) {
      addError('formula', 'Укажите минимальное покрытие от 0,01 до 1.');
    }
    let expectedLower = 0;
    for (const band of formula.displayBands) {
      if (band.lowerInclusive !== expectedLower
        || band.upperExclusive <= band.lowerInclusive) {
        addError('formula', 'Диапазоны оценки должны без разрывов покрывать значения от 0 до 1.');
        break;
      }
      expectedLower = band.upperExclusive;
    }
    if (expectedLower !== 1) {
      addError('formula', 'Последний диапазон оценки должен заканчиваться значением 1.');
    }
  }
  return { errors, fieldErrors };
};

export const pushProfileFormErrors = (
  form: PushProfileForm,
): string[] => pushProfileFormValidation(form).errors;

const PUSH_PROFILE_ERROR_MESSAGES: Record<string, string> = {
  PROFILE_DRAFT_NOT_FOUND: 'Черновик не найден. Вернитесь к списку профилей и откройте его снова.',
  PROFILE_VERSION_NOT_FOUND: 'Версия профиля не найдена. Вернитесь к списку профилей и обновите страницу.',
  PROFILE_DRAFT_VERSION_CONFLICT: 'На сервере уже сохранена более новая версия черновика.',
  PROFILE_DRAFT_VALIDATION_REQUIRED: 'Профиль изменился после проверки. Проверьте его ещё раз перед публикацией.',
  PROFILE_ACTIVE_DRAFT_EXISTS: 'Для этого профиля уже есть активный черновик. Откройте его в списке профилей.',
  PROFILE_DRAFT_ALREADY_EXISTS: 'Для этого профиля уже есть черновик. Откройте его в списке профилей.',
  PROFILE_PUBLISHED_IMMUTABLE: 'Опубликованную версию нельзя изменить. Создайте следующий черновик.',
  PROFILE_NAME_VERSION_CONFLICT: 'Профиль с таким названием и версией уже существует. Обновите список профилей.',
  PROFILE_DRAFT_IF_MATCH_REQUIRED: 'Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.',
  PROFILE_DRAFT_IF_MATCH_INVALID: 'Версия черновика устарела. Обновите страницу и повторите попытку.',
  IDEMPOTENCY_KEY_REUSED: 'Операция уже была выполнена с другими данными. Обновите страницу и повторите попытку.',
};

export const pushProfileErrorMessage = (error: unknown): string => {
  const rawMessage = error instanceof Error ? error.message.trim() : '';
  const knownCode = Object.keys(PUSH_PROFILE_ERROR_MESSAGES).find(code => (
    rawMessage.includes(code)
  ));
  if (knownCode) return PUSH_PROFILE_ERROR_MESSAGES[knownCode];

  const status = typeof error === 'object' && error && 'status' in error
    ? Number((error as { status?: unknown }).status)
    : null;
  if (status === 401) return 'Сеанс завершён. Войдите снова и повторите попытку.';
  if (status === 403) return 'У вас нет права выполнить это действие с профилем.';
  if (status === 404) return 'Профиль или черновик больше недоступен. Обновите список профилей.';
  if (status === 409 || status === 412) {
    return 'Данные профиля изменились. Загрузите последнюю версию и повторите действие.';
  }
  if (/failed to fetch|networkerror|load failed/i.test(rawMessage)) {
    return 'Нет связи с сервером. Проверьте подключение и повторите попытку.';
  }
  if (/^[A-Z][A-Z0-9_]{4,}$/.test(rawMessage) || /HTTP\s+\d{3}/i.test(rawMessage)) {
    return 'Сервер не смог выполнить операцию с профилем. Повторите попытку.';
  }
  return rawMessage || 'Не удалось выполнить операцию с профилем. Повторите попытку.';
};
