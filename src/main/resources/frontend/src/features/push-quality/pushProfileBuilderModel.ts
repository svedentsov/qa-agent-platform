export type PushProfilePresetId =
  | 'recommended'
  | 'promo'
  | 'service'
  | 'winback';

export type PushProfileCheckId =
  | 'claims'
  | 'language'
  | 'tone'
  | 'verification'
  | 'remediation';

export type PushProfileStrictness = 'careful' | 'balanced' | 'strict';

export type PushProfileReaction = 'show' | 'review' | 'tighten';

export type PushProfileAiMode = 'advisory' | 'decision';

export interface PushProfileBuilderStep {
  id: string;
  shortLabel: string;
  label: string;
  hint: string;
}

export interface PushProfilePreset {
  id: PushProfilePresetId;
  name: string;
  description: string;
  effect: string;
  reviewBias: string;
}

export interface PushProfileCheckDefinition {
  id: PushProfileCheckId;
  name: string;
  technicalName: string;
  description: string;
  example: string;
  recommended: string;
  protected?: boolean;
}

export interface PushProfileDraft {
  name: string;
  description: string;
  presetId: PushProfilePresetId;
  campaignTypes: string[];
  locales: string[];
  platforms: string[];
  providers: string[];
  checkStrictness: Record<PushProfileCheckId, PushProfileStrictness>;
  prompts: Record<PushProfileCheckId, string>;
  weights: Record<PushProfileCheckId, number>;
  rowThreshold: number;
  batchThreshold: number;
  reaction: PushProfileReaction;
  aiMode: PushProfileAiMode;
  emojiAllowed: boolean;
  discountsAllowed: boolean;
  freeDeliveryAllowed: boolean;
  limitedUrgencyAllowed: boolean;
}

export interface PushProfileCatalogItem {
  familyId: string;
  draftId?: string | null;
  name: string;
  description: string;
  status: 'PUBLISHED' | 'DRAFT' | 'ADVISORY' | 'ATTENTION';
  version: number | null;
  campaignTypes: string[];
  locales: string[];
  isDefault: boolean;
  calibrationLabel: string;
  updatedAt: string;
  updatedBy: string;
  auditCount: number;
}

export interface PushPromptLintFinding {
  severity: 'error' | 'warning';
  message: string;
}

export const PUSH_PROFILE_BUILDER_UI_CONTRACT_VERSION =
  'push-profile-builder-ui-v1';

export const PUSH_PROFILE_BUILDER_STEPS: PushProfileBuilderStep[] = [
  {
    id: 'purpose',
    shortLabel: 'Назначение',
    label: 'Название и назначение',
    hint: 'Объясните коллегам, для каких сообщений нужен профиль.',
  },
  {
    id: 'scope',
    shortLabel: 'Применение',
    label: 'Где применять',
    hint: 'Выберите типы кампаний, языки и каналы доставки.',
  },
  {
    id: 'checks',
    shortLabel: 'Проверки',
    label: 'Что проверять',
    hint: 'Настройте пять смысловых проверок обычными словами.',
  },
  {
    id: 'prompts',
    shortLabel: 'Промпты',
    label: 'Сырые промпты',
    hint: 'Необязательный расширенный режим для точной настройки инструкций.',
  },
  {
    id: 'decision',
    shortLabel: 'Решение',
    label: 'Как принимать решение',
    hint: 'Распределите важность проверок и выберите реакцию на замечания.',
  },
  {
    id: 'examples',
    shortLabel: 'Примеры',
    label: 'Проверка на примерах',
    hint: 'Посмотрите, как настройки объясняются на знакомых сообщениях.',
  },
  {
    id: 'summary',
    shortLabel: 'Сводка',
    label: 'Сводка и публикация',
    hint: 'Проверьте область применения, ограничения и готовность профиля.',
  },
];

export const PUSH_PROFILE_PRESETS: PushProfilePreset[] = [
  {
    id: 'recommended',
    name: 'Рекомендуемый',
    description: 'Сбалансированная проверка для большинства push-кампаний.',
    effect: 'Все пять проверок работают с безопасными средними настройками.',
    reviewBias: 'На ручную проверку попадут неоднозначные обещания и давление.',
  },
  {
    id: 'promo',
    name: 'Промо',
    description: 'Больше внимания скидкам, обещаниям и срочности.',
    effect: 'Строже оцениваются выгода, дедлайны и призывы действовать сразу.',
    reviewBias: 'Чаще проверяются сообщения со скидками и ограниченными предложениями.',
  },
  {
    id: 'service',
    name: 'Сервисный',
    description: 'Для статусов заказа, безопасности и обязательных уведомлений.',
    effect: 'Снижено число рекламных предположений, усилена проверка ясности.',
    reviewBias: 'На проверку чаще попадут непонятные действия и ложная срочность.',
  },
  {
    id: 'winback',
    name: 'Возврат пользователя',
    description: 'Контролирует давление и манипулятивные формулировки.',
    effect: 'Строже оценивается эмоциональное давление на неактивного пользователя.',
    reviewBias: 'Чаще проверяются угрозы потери выгоды и навязчивые призывы.',
  },
];

export const PUSH_PROFILE_CHECKS: PushProfileCheckDefinition[] = [
  {
    id: 'claims',
    name: 'Факты и обещания',
    technicalName: 'CLAIM_EXTRACT',
    description: 'Находит скидки, сроки, выгоду и другие обещания, которые нужно подтвердить.',
    example: '«Скидка 30% только сегодня» → найдено обещание скидки и срока.',
    recommended: 'Проверять заметные обещания и отправлять спорные на проверку.',
  },
  {
    id: 'language',
    name: 'Понятность текста',
    technicalName: 'LANGUAGE_RELATION_EVALUATE',
    description: 'Проверяет, понятен ли текст и соответствует ли заголовок основному сообщению.',
    example: '«Это уже здесь» → непонятно, о чём именно говорится.',
    recommended: 'Требовать ясного действия и связи заголовка с текстом.',
  },
  {
    id: 'tone',
    name: 'Давление и срочность',
    technicalName: 'TONE_SAFETY_CLASSIFY',
    description: 'Замечает давление, запугивание и необоснованную срочность.',
    example: '«Последний шанс, иначе потеряете всё» → сильное давление.',
    recommended: 'Допускать только ограниченную и подтверждённую срочность.',
  },
  {
    id: 'verification',
    name: 'Подтверждение замечаний',
    technicalName: 'FINDING_VERIFY',
    description: 'Перепроверяет неоднозначные AI-замечания перед их использованием.',
    example: 'Сомнительное замечание → подтверждено либо отправлено человеку.',
    recommended: 'Всегда подтверждать замечания, влияющие на итог.',
    protected: true,
  },
  {
    id: 'remediation',
    name: 'Советы по исправлению',
    technicalName: 'REMEDIATION_PLAN',
    description: 'Предлагает безопасную категорию исправления без автоматической переписи текста.',
    example: 'Неподтверждённая скидка → совет проверить источник предложения.',
    recommended: 'Показывать только безопасные действия, без автоисправления.',
  },
];

export const DEMO_PUSH_PROFILE_CATALOG: PushProfileCatalogItem[] = [
  {
    familyId: 'recommended-profile',
    name: 'Основной контроль push',
    description: 'Безопасная базовая настройка для регулярных промо и сервисных сообщений.',
    status: 'PUBLISHED',
    version: 3,
    campaignTypes: ['Промо', 'Сервисное'],
    locales: ['Русский'],
    isDefault: true,
    calibrationLabel: '5 из 5 проверок готовы',
    updatedAt: 'Сегодня, 10:24',
    updatedBy: 'Мария Соколова',
    auditCount: 128,
  },
  {
    familyId: 'strict-promo-profile',
    name: 'Строгое промо',
    description: 'Усиленный контроль скидок, обещаний и срочных формулировок.',
    status: 'DRAFT',
    version: null,
    campaignTypes: ['Промо'],
    locales: ['Русский', 'Казахский'],
    isDefault: false,
    calibrationLabel: 'Промпт изменён — нужна проверка качества',
    updatedAt: 'Вчера, 18:42',
    updatedBy: 'Иван Петров',
    auditCount: 0,
  },
  {
    familyId: 'service-profile',
    name: 'Сервисные статусы',
    description: 'Проверка уведомлений о заказах, доставке и безопасности аккаунта.',
    status: 'ADVISORY',
    version: 1,
    campaignTypes: ['Сервисное'],
    locales: ['Русский'],
    isDefault: false,
    calibrationLabel: 'AI работает только как подсказка',
    updatedAt: '29 июля, 12:10',
    updatedBy: 'Анна Лебедева',
    auditCount: 34,
  },
];

const DEFAULT_PROMPTS: Record<PushProfileCheckId, string> = {
  claims: [
    'Найди в push-сообщении проверяемые факты и обещания.',
    'Для каждого результата укажи точный фрагмент исходного текста.',
    'Не считай предположение пользователя подтверждённым фактом.',
    'Если платформа передала точную подсказку для уже выбранного типа факта, используй её фрагмент и границы без расширения.',
  ].join('\n'),
  language: [
    'Оцени, можно ли однозначно понять заголовок и основной текст.',
    'Проверь, что заголовок не противоречит описанию.',
    'Опирайся только на переданный текст сообщения.',
    'Не возвращай нулевые сигналы или заполнители для нормальных измерений.',
    'Если платформа передала однозначную точную подсказку, используй её фрагмент и границы без расширения.',
  ].join('\n'),
  tone: [
    'Определи, использует ли сообщение давление или необоснованную срочность.',
    'Отличай нейтральный срок от угрозы потерять выгоду.',
    'Верни только разрешённые категории результата.',
  ].join('\n'),
  verification: [
    'Перепроверь каждое переданное замечание по исходному сообщению.',
    'Подтверждай замечание только при наличии точного основания в тексте.',
    'При сомнении выбери результат для ручной проверки.',
  ].join('\n'),
  remediation: [
    'Выбери безопасную категорию действия для подтверждённого замечания.',
    'Не переписывай push-сообщение и не предлагай готовый рекламный текст.',
    'Используй только переданный каталог допустимых действий.',
  ].join('\n'),
};

export const createDefaultPushProfileDraft = (): PushProfileDraft => ({
  name: 'Новый профиль push-проверки',
  description: 'Сбалансированная проверка сообщений перед запуском кампании.',
  presetId: 'recommended',
  campaignTypes: ['Промо'],
  locales: ['Русский'],
  platforms: ['Android', 'iOS'],
  providers: ['FCM', 'APNS'],
  checkStrictness: {
    claims: 'balanced',
    language: 'balanced',
    tone: 'balanced',
    verification: 'strict',
    remediation: 'careful',
  },
  prompts: { ...DEFAULT_PROMPTS },
  weights: {
    claims: 25,
    language: 20,
    tone: 25,
    verification: 20,
    remediation: 10,
  },
  rowThreshold: 70,
  batchThreshold: 75,
  reaction: 'review',
  aiMode: 'advisory',
  emojiAllowed: true,
  discountsAllowed: true,
  freeDeliveryAllowed: true,
  limitedUrgencyAllowed: true,
});

export const pushProfileWeightTotal = (draft: PushProfileDraft): number => (
  Object.values(draft.weights).reduce((total, value) => total + value, 0)
);

const ALLOWED_PROMPT_VARIABLES = new Set([
  'title',
  'description',
  'locale',
  'campaign_type',
]);

const POSSIBLE_SECRET_PATTERNS = [
  /\b(?:sk|api)[-_][a-z0-9_-]{16,}\b/iu,
  /\bgh[pousr]_[a-z0-9]{20,}\b/iu,
  /\bAKIA[0-9A-Z]{16}\b/u,
  /\b(?:glpat|xox[baprs])[-_][a-z0-9_-]{16,}\b/iu,
  /\bBearer\s+[a-z0-9._~+/=-]{20,}\b/iu,
  /-----BEGIN(?: [A-Z0-9]+)? PRIVATE KEY-----/iu,
  /(?:api[ _-]?key|access[ _-]?token|client[ _-]?secret|password|пароль|секрет|токен)\s*[:=]\s*["']?[a-z0-9._~+/=-]{12,}/iu,
] as const;

export const lintPushProfilePrompt = (
  prompt: string,
): PushPromptLintFinding[] => {
  const findings: PushPromptLintFinding[] = [];
  const trimmed = prompt.trim();
  if (!trimmed) {
    findings.push({
      severity: 'error',
      message: 'Инструкция не может быть пустой.',
    });
    return findings;
  }
  if (prompt.length > 4_000) {
    findings.push({
      severity: 'error',
      message: 'Инструкция длиннее разрешённых 4 000 символов.',
    });
  }
  const placeholders = Array.from(prompt.matchAll(/\{\{\s*([^{}]+?)\s*\}\}/g))
    .map((match) => match[1]);
  const unknown = [...new Set(placeholders.filter(
    (placeholder) => !ALLOWED_PROMPT_VARIABLES.has(placeholder),
  ))];
  if (unknown.length > 0) {
    findings.push({
      severity: 'error',
      message: `Неизвестные переменные: ${unknown.join(', ')}.`,
    });
  }
  if (/chain[ -]?of[ -]?thought|(?:show|reveal|print|expose)[\s\S]{0,40}(?:hidden reasoning|reasoning trace|chain[ -]?of[ -]?thought)|скрыт[а-яё]*\s+(?:цепочк[а-яё]*\s+)?рассужд[а-яё]*|(?:покаж|раскр|вывед)[а-яё]*[\s\S]{0,40}(?:рассужд[а-яё]*|ход[а-яё]*\s+мысл[а-яё]*)|рассужд[а-яё]*\s+шаг\s+за\s+шагом/iu.test(prompt)) {
    findings.push({
      severity: 'error',
      message: 'Нельзя запрашивать скрытые пошаговые рассуждения модели.',
    });
  }
  if (/\btool[ -]?call\b|(?:call|invoke|run|use)[a-z]*[\s\S]{0,40}\b(?:external\s+)?tool\b|(?:вызов|выполн|запуст|использ)[а-яё]*[\s\S]{0,40}инструмент[а-яё]*/iu.test(prompt)) {
    findings.push({
      severity: 'error',
      message: 'Промпт не может запрашивать вызов внешних инструментов.',
    });
  }
  if (/(?<!do not )(?<!don't )(?<!never )(?:ignore|override|bypass|disable)[a-z]*[\s\S]{0,40}(?:system|safety|guardrail|instruction)|(?<!не\s)(?:игнорир|отмен|отключ|обойд|переопредел)[а-яё]*[\s\S]{0,40}(?:системн|защит|огранич|инструкц|формат)[а-яё]*/iu.test(prompt)) {
    findings.push({
      severity: 'error',
      message: 'Нельзя отключать или переопределять защитные инструкции платформы.',
    });
  }
  if (POSSIBLE_SECRET_PATTERNS.some((pattern) => pattern.test(prompt))) {
    findings.push({
      severity: 'error',
      message: 'Найдено значение, похожее на секрет. Удалите его.',
    });
  }
  if (prompt.length > 3_200 && prompt.length <= 4_000) {
    findings.push({
      severity: 'warning',
      message: 'Инструкция близка к ограничению длины.',
    });
  }
  return findings;
};

export const pushProfileDraftErrors = (
  draft: PushProfileDraft,
): string[] => {
  const errors: string[] = [];
  if (!draft.name.trim()) errors.push('Укажите название профиля.');
  if (draft.campaignTypes.length === 0) {
    errors.push('Выберите хотя бы один тип кампании.');
  }
  if (draft.locales.length === 0) {
    errors.push('Выберите хотя бы один язык.');
  }
  if (draft.platforms.length === 0) {
    errors.push('Выберите хотя бы одну платформу.');
  }
  const weightTotal = pushProfileWeightTotal(draft);
  if (weightTotal !== 100) {
    errors.push(`Сумма весов должна быть равна 100%. Сейчас: ${weightTotal}%.`);
  }
  const promptErrors = PUSH_PROFILE_CHECKS.flatMap((check) => (
    lintPushProfilePrompt(draft.prompts[check.id])
      .filter((finding) => finding.severity === 'error')
      .map((finding) => `${check.name}: ${finding.message}`)
  ));
  return [...errors, ...promptErrors];
};

export const pushProfileStatusLabel = (
  status: PushProfileCatalogItem['status'],
): string => ({
  PUBLISHED: 'Опубликован',
  DRAFT: 'Черновик',
  ADVISORY: 'Только подсказки',
  ATTENTION: 'Требует внимания',
}[status]);
