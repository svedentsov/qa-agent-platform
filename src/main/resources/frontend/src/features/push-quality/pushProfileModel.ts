import type { PushProfileForm } from './pushProfileApi';
import { pushDecisionPolicyErrors } from './pushProfileDecisionPolicy';
import {
  PUSH_SCORE_EVALUATOR_LIMIT,
  PUSH_SCORE_GROUP_LIMIT,
  isPushScoreEntityActive,
  pushScoreFormulaWeightCapacityIssues,
  pushScoreTopLevelWeightTotal,
} from './pushProfileScoreFormula';

export const PUSH_PROFILE_ROOT =
  '/ai-agent-testing/push-quality/profiles';

export const pushProfileWithProject = (
  path: string,
  projectId: string,
): string => {
  if (!projectId) return path;
  return `${path}?${new URLSearchParams({ projectId }).toString()}`;
};

export type PushProfileFamilySelection =
  | { draftId: string; version?: never }
  | { version: number; draftId?: never };

/**
 * Builds the only deep-link shape for a profile family. A selection is
 * explicit so a mutable draft cannot be confused with an immutable version.
 */
export const pushProfileFamilyHref = (
  familyId: string,
  projectId: string,
  selection: PushProfileFamilySelection,
): string => {
  const query = new URLSearchParams();
  if (projectId) query.set('projectId', projectId);
  if ('draftId' in selection) {
    query.set('draftId', selection.draftId);
  } else {
    query.set('version', String(selection.version));
  }
  const suffix = query.size > 0 ? `?${query.toString()}` : '';
  return `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}${suffix}`;
};

export type PushProfileFormField =
  | 'name'
  | 'evaluators'
  | 'formula';

export interface PushProfileFormValidation {
  errors: string[];
  fieldErrors: Partial<Record<PushProfileFormField, string[]>>;
}

const PUSH_GROUP_CODE_PATTERN = /^[A-Z][A-Z0-9_]{0,79}$/;
const PUSH_EVALUATOR_CODE_PATTERN = /^[A-Z][A-Z0-9_]{0,119}$/;
const PUSH_COLOR_TOKEN_PATTERN = /^[a-z][a-z0-9-]*$/;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Structural validation shared by persistence and both server-preview gates.
 * A selected binding without an explicit group is a standalone top-level
 * formula participant; every scoring member must still match one selected
 * exact evaluator version.
 */
export const pushScoreFormulaErrors = (
  formula: PushProfileForm['scoreFormula'],
  evaluatorBindings: PushProfileForm['evaluatorBindings'],
): string[] => {
  if (!formula) return [];
  const errors: string[] = [];
  const exactBindings = new Map(evaluatorBindings.map(binding => [
    binding.evaluatorCode,
    binding.evaluatorVersionId,
  ]));
  const groupIds = formula.groups.map(group => group.groupId);
  const knownGroupIds = new Set(groupIds);
  const evaluatorCodes = formula.evaluatorWeights.map(weight => weight.evaluatorCode);

  if (!['push-profile-score-formula-v2', 'push-profile-score-formula-v3'].includes(formula.schemaVersion)
    || formula.reducer !== 'WEIGHTED_MEAN') {
    errors.push('Версия схемы или reducer формулы не поддерживается.');
  }
  if (formula.groups.length > PUSH_SCORE_GROUP_LIMIT) {
    errors.push(`Формула может содержать не более ${PUSH_SCORE_GROUP_LIMIT} scoring-групп.`);
  }
  if (new Set(groupIds).size !== groupIds.length) {
    errors.push('Коды scoring-групп не должны повторяться.');
  }
  if (formula.groups.some(group => (
    !PUSH_GROUP_CODE_PATTERN.test(group.groupId)
    || !group.label.trim()
    || group.label.length > 160
  ))) {
    errors.push('У каждой scoring-группы должны быть корректные код и название.');
  }
  if (formula.groups.some(group => (
    !['MAXIMUM', 'AVERAGE', 'MINIMUM', 'P50', 'P95', 'P99']
      .includes(group.aggregation ?? 'AVERAGE')
  ))) {
    errors.push('Агрегация scoring-группы должна быть Максимум, Среднее, Минимум, P50, P95 или P99.');
  }
  if (formula.evaluatorWeights.some(weight => (
    !['MAXIMUM', 'AVERAGE', 'MINIMUM', 'P50', 'P95', 'P99']
      .includes(weight.aggregation ?? 'AVERAGE')
  ))) {
    errors.push('Агрегация проверки должна быть Максимум, Среднее, Минимум, P50, P95 или P99.');
  }
  const groupOrders = formula.groups.map(group => group.order);
  if (groupOrders.some(order => !Number.isInteger(order) || order < 0 || order > 99)
    || new Set(groupOrders).size !== groupOrders.length) {
    errors.push('Порядок scoring-групп должен состоять из уникальных целых значений от 0 до 99.');
  }
  if (formula.evaluatorWeights.length === 0) {
    errors.push('Добавьте хотя бы одну проверку в score или отключите числовую формулу.');
  } else if (formula.evaluatorWeights.length > PUSH_SCORE_EVALUATOR_LIMIT) {
    errors.push(`Формула может содержать не более ${PUSH_SCORE_EVALUATOR_LIMIT} scoring-проверок.`);
  }
  if (new Set(evaluatorCodes).size !== evaluatorCodes.length) {
    errors.push('Каждая проверка может входить в score только один раз.');
  }
  if (formula.evaluatorWeights.some(weight => (
    !PUSH_EVALUATOR_CODE_PATTERN.test(weight.evaluatorCode)
    || !UUID_PATTERN.test(weight.evaluatorVersionId)
    || (weight.groupId !== null && !PUSH_GROUP_CODE_PATTERN.test(weight.groupId))
  ))) {
    errors.push('Scoring membership должен содержать корректные коды и UUID точных версий.');
  }
  if (formula.evaluatorWeights.some(weight => (
    exactBindings.get(weight.evaluatorCode) !== weight.evaluatorVersionId
  ))) {
    errors.push('В расчёте оценки можно использовать только выбранные проверки с их точными версиями.');
  }
  if (formula.schemaVersion === 'push-profile-score-formula-v3') {
    if (formula.groups.some(group => typeof group.enabled !== 'boolean')
      || formula.evaluatorWeights.some(weight => typeof weight.enabled !== 'boolean')) {
      errors.push('Для каждой группы и проверки укажите статус включённости.');
    }
    if (formula.evaluatorWeights.some(weight => (
      evaluatorBindings.find(binding => binding.evaluatorCode === weight.evaluatorCode)?.enabled
        !== weight.enabled
    ))) {
      errors.push('Статус проверки в выборе и формуле должен совпадать.');
    }
  }
  if (formula.evaluatorWeights.some(weight => (
    weight.groupId !== null && !knownGroupIds.has(weight.groupId)
  ))) {
    errors.push('Проверка с указанной группой должна относиться к существующей группе.');
  }
  if (pushScoreTopLevelWeightTotal(formula) !== 100) {
    errors.push('Сумма весов групп и самостоятельных проверок должна быть равна 100%.');
  }
  if (formula.groups.some(group => (
    !Number.isInteger(group.weight) || group.weight < 1 || group.weight > 100
  ))) {
    errors.push('Вес каждой группы должен быть целым числом от 1% до 100%.');
  }
  if (formula.evaluatorWeights.some(weight => (
    !Number.isInteger(weight.weight) || weight.weight < 1 || weight.weight > 100
  ))) {
    errors.push('Вес каждой проверки должен быть целым числом от 1% до 100%.');
  }
  for (const issue of pushScoreFormulaWeightCapacityIssues(formula)) {
    errors.push(
      `В группе «${issue.groupLabel}» ${issue.memberCount} проверок: при положительных целых весах и сумме 100% максимум — ${issue.maximumMembers}. Распределите лишние проверки между группами.`,
    );
  }
  for (const group of formula.groups) {
    if (!isPushScoreEntityActive(group)) continue;
    const configuredMembers = formula.evaluatorWeights.filter(weight => weight.groupId === group.groupId);
    const members = configuredMembers.filter(isPushScoreEntityActive);
    if (configuredMembers.length === 0) {
      errors.push(`Группа «${group.label}» не содержит проверок.`);
    } else if (members.reduce((sum, member) => sum + member.weight, 0) !== 100) {
      errors.push(`Сумма весов проверок в группе «${group.label}» должна быть равна 100%.`);
    }
  }
  if (!Number.isFinite(formula.minimumCoverage)
    || formula.minimumCoverage <= 0
    || formula.minimumCoverage > 1) {
    errors.push('Укажите минимальное покрытие от 0,01 до 1.');
  }
  if (formula.displayBands.length === 0) {
    errors.push('Добавьте хотя бы один визуальный диапазон оценки.');
  } else if (formula.displayBands.length > 10) {
    errors.push('Формула может содержать не более 10 визуальных диапазонов оценки.');
  } else {
    const bandCodes = formula.displayBands.map(band => band.bandCode);
    if (new Set(bandCodes).size !== bandCodes.length) {
      errors.push('Коды визуальных диапазонов оценки не должны повторяться.');
    }
    if (formula.displayBands.some(band => (
      !PUSH_GROUP_CODE_PATTERN.test(band.bandCode)
      || !band.label.trim()
      || band.label.length > 160
      || !PUSH_COLOR_TOKEN_PATTERN.test(band.colorToken)
      || band.colorToken.length > 80
    ))) {
      errors.push('У каждого визуального диапазона должны быть корректные код, название и color token.');
    }
    let expectedLower = 0;
    for (const band of formula.displayBands) {
      if (!Number.isFinite(band.lowerInclusive)
        || !Number.isFinite(band.upperExclusive)
        || band.lowerInclusive < 0
        || band.upperExclusive > 1
        || band.lowerInclusive !== expectedLower
        || band.upperExclusive <= band.lowerInclusive) {
        errors.push('Диапазоны оценки должны без разрывов покрывать значения от 0 до 1.');
        break;
      }
      expectedLower = band.upperExclusive;
    }
    if (expectedLower !== 1) {
      errors.push('Последний диапазон оценки должен заканчиваться значением 1.');
    }
  }
  if (formula.missingResultPolicy !== 'EXCLUDE_WITH_COVERAGE'
    && formula.missingResultPolicy !== 'NO_SCORE_IF_INCOMPLETE') {
    errors.push('Политика отсутствующего результата формулы не поддерживается.');
  }
  if (formula.roundingPolicy.mode !== 'HALF_UP'
    || !Number.isInteger(formula.roundingPolicy.displayScale)
    || formula.roundingPolicy.displayScale < 0
    || formula.roundingPolicy.displayScale > 3) {
    errors.push('Формула поддерживает только HALF_UP и display scale от 0 до 3.');
  }
  return Array.from(new Set(errors));
};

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
  const formula = form.scoreFormula;
  if (form.evaluatorBindings.length === 0) {
    addError('evaluators', 'Выберите хотя бы одну проверку.');
  } else if (form.schemaVersion === 'push-evaluation-profile-v2') {
    const disabledGroups = new Set(formula?.groups
      .filter(group => group.enabled === false)
      .map(group => group.groupId) ?? []);
    const groupByEvaluator = new Map(formula?.evaluatorWeights.map(weight => [
      weight.evaluatorCode,
      weight.groupId,
    ]) ?? []);
    if (!form.evaluatorBindings.some(binding => binding.enabled === true
      && !disabledGroups.has(groupByEvaluator.get(binding.evaluatorCode) ?? ''))) {
      addError('evaluators', 'Включите хотя бы одну проверку вне выключенной группы.');
    }
  }
  if (form.evaluatorBindings.some(binding => !binding.evaluatorVersionId)) {
    addError('evaluators', 'Выберите версию для каждой проверки.');
  }
  for (const message of pushScoreFormulaErrors(formula, form.evaluatorBindings)) {
    addError('formula', message);
  }
  for (const message of pushDecisionPolicyErrors(form.decisionPolicy, {
    scoreFormula: formula,
    evaluatorBindings: form.evaluatorBindings,
  })) {
    addError('formula', message);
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
