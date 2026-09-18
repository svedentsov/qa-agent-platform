export const PUSH_QUALITY_COLUMN_LABELS = {
  pushTitle: 'Заголовок пуша',
  pushText: 'Текст пуша',
  insightTitle: 'Название инсайта',
  insightDescription: 'Описание инсайта',
  evaluatorName: 'Название проверки',
  evaluatorDescription: 'Описание проверки',
  scoreRationale: 'Обоснование оценки',
} as const;

const MACHINE_VALUE_LABELS: Record<string, string> = {
  'N/A': 'Нет данных',
  AVAILABLE: 'Доступно',
  PARTIAL: 'Частично',
  NOT_AVAILABLE: 'Недоступно',
  NOT_APPLICABLE: 'Неприменимо',
  EMPTY: 'Нет наблюдений',
  PASS: 'Пройдено',
  WARN: 'Предупреждение',
  REVIEW: 'Требует проверки',
  BLOCK: 'Заблокировано',
  CRITICAL: 'Критическая',
  HIGH: 'Высокая',
  MEDIUM: 'Средняя',
  LOW: 'Низкая',
  INFO: 'Информационная',
  PENDING: 'Ожидает проверки',
  UNREVIEWED: 'Не проверено',
  APPROVED: 'Подтверждено',
  REJECTED: 'Отклонено',
  OVERRIDDEN: 'Переопределено',
  NOT_REQUESTED: 'Не запрошено',
  UNKNOWN: 'Неизвестно',
  INITIAL: 'Первичная проверка',
  FULL_RESCORE: 'Полный повторный расчёт',
  ROW_CORRECTION: 'Проверка исправленной строки',
  BATCH_INITIAL: 'Первичная пакетная проверка',
  BATCH_CHILD: 'Проверка исправленной версии пакета',
  SAME_CONTENT: 'Повторная проверка того же текста',
  EDITED_CONTENT: 'Проверка изменённого текста',
  UPLOADED: 'Файл загружен',
  VALIDATING: 'Проверяется',
  EVALUATING: 'Оценивается',
  AGGREGATING: 'Формируется итог',
  CANCELLED: 'Отменено',
  NEEDS_MAPPING: 'Нужно сопоставить колонки',
  INVALID_SCHEMA: 'Формат файла не поддерживается',
  QUEUED: 'В очереди',
  RUNNING: 'Выполняется',
  COMPLETE: 'Завершено',
  COMPLETED: 'Завершено',
  ABSTAIN: 'Модель воздержалась',
  ABSTAINED: 'Модель воздержалась',
  FAILED: 'Ошибка',
  UNCALIBRATED: 'Не откалибровано',
  CALIBRATED: 'Откалибровано',
  DEGRADED: 'Ограниченный режим',
  NOT_REQUIRED: 'Не требуется',
  RETRYABLE_FAILURE: 'Можно повторить',
  INVALID_OUTPUT: 'Некорректный ответ модели',
  UNAVAILABLE: 'Недоступно',
  SATISFIED: 'Порог соблюдён',
  BREACHED: 'Порог нарушен',
  INCOMPLETE: 'Не завершено',
  BUDGET_EXHAUSTED: 'Лимит вычислений исчерпан',
  REJECTED_BY_VALIDATOR: 'Отклонено проверкой ответа',
  NO_FINDINGS: 'Нарушений не найдено',
  ELIGIBLE: 'Допустимо',
  INELIGIBLE: 'Недопустимо',
  NOT_EVALUATED: 'Не оценено',
  NOT_READY: 'Не готово',
  READY: 'Готово',
  ACTIVE: 'Активно',
  COMPARABLE: 'Сопоставимо',
  INCOMPATIBLE: 'Несопоставимо',
  COMPATIBLE: 'Совместимо',
  DIFFERENT: 'Различается',
  KPI: 'Ключевой показатель',
  CHART: 'Диаграмма с таблицей',
  TABLE: 'Таблица',
  RANDOMIZED_EXPERIMENT: 'Рандомизированный эксперимент',
  CONTEXTUAL_BANDIT: 'Контекстный бандит',
  DISPATCHED: 'Передано провайдеру',
  DELIVERED: 'Доставлено',
  BOUNCED: 'Отклонено провайдером',
  OPEN: 'Открыто',
  CLICK: 'Клик',
  CONVERSION: 'Конверсия',
  REVENUE: 'Выручка',
  UNSUBSCRIBE: 'Отписка',
  RETENTION: 'Удержание',
  INSUFFICIENT_DATA: 'Недостаточно данных',
  NO_CONTROL: 'Нет контрольной группы',
  NO_OVERLAP: 'Нет статистического перекрытия',
  ALLOW_REUSE: 'Разрешить повторное использование',
  BYPASS: 'Обойти кеш',
  REUSED: 'Использован кеш',
  BYPASSED: 'Кеш обойдён',
  HIT: 'Попадание в кеш',
  MISS: 'Промах кеша',
  FULL: 'Полный текст',
  EXPIRED: 'Срок хранения истёк',
  ACCEPTED: 'Принято',
  DISMISSED: 'Отклонено проверяющим',
  DETERMINISTIC: 'Детерминированная проверка',
  SEMANTIC: 'Семантическая проверка',
  ROW_BAND: 'Диапазон решения строки',
  COMPLETENESS: 'Полнота результата',
  FLOOR: 'Нижний порог',
  BATCH: 'Пакетная политика',
  PLATFORM_HARD_GATE: 'Обязательное системное ограничение',
  EVALUATOR: 'Проверка',
  GROUP: 'Группа',
  RULE_TEMPLATE: 'Шаблон правила',
  SEMANTIC_TEMPLATE: 'Семантический шаблон',
  VALIDATED: 'Проверено',
  VERIFIED: 'Подтверждено проверкой',
  NORMALIZED_ACCEPTED_TYPED_RESULT: 'Проверенный структурированный результат',
  NEEDS_CONTEXT: 'Нужен дополнительный контекст',
  ACCEPT: 'Принять',
  REJECT: 'Отклонить',
  AUTOMATIC_GATE_ELIGIBLE: 'Допустимо для автоматического решения',
  DECISION_ELIGIBLE: 'Влияет на решение',
  ADVISORY_ONLY: 'Только рекомендация',
  CLAIM_EXTRACT: 'Извлечение утверждений',
  LANGUAGE_RELATION_EVALUATE: 'Проверка языка',
  TONE_SAFETY_CLASSIFY: 'Проверка тона и безопасности',
  CONFIGURABLE_EVALUATOR_EXECUTE: 'Настраиваемая проверка',
  FINDING_VERIFY: 'Проверка найденного нарушения',
  COMPLIANT: 'Соответствует правилу',
  MINOR_DEVIATION: 'Небольшое отклонение',
  MAJOR_DEVIATION: 'Существенное отклонение',
  VIOLATION: 'Нарушение',
  MISSING: 'Результат отсутствует',
  NOT_ELIGIBLE: 'Не участвует в расчёте',
  CHECKED_IN_OTHER_EVALUATION: 'Проверяется в другой оценке',
  BATCH_COMPUTED: 'Рассчитано для пакета',
  DEFERRED: 'Отложено',
  MANUAL_REQUIRED: 'Нужна ручная проверка',
  LENGTH: 'Длина текста',
  COMPOSITION: 'Структура сообщения',
  STYLE: 'Стиль',
  PUNCTUATION: 'Пунктуация',
  REPETITION: 'Повторы',
  PROMO: 'Промо-коммуникация',
  LEXICON: 'Лексика',
  NUMBERS: 'Числа',
  BRAND: 'Упоминание бренда',
  EMOJI: 'Эмодзи',
  CALL_TO_ACTION: 'Призыв к действию',
  ETHICS: 'Этика коммуникации',
  INDEPENDENCE: 'Самодостаточность частей сообщения',
  CULTURE: 'Культурный контекст',
  ALCOHOL: 'Коммуникация об алкоголе',
  HEALTH: 'Коммуникация о здоровье',
  PERSONALIZATION: 'Персонализация',
  PRIVACY: 'Конфиденциальность',
  INSIGHT_QUALITY: 'Качество инсайта',
  FORMAT: 'Формат сообщения',
  COUNTRY: 'Страна',
  ADDRESS: 'Адрес',
  CALENDAR: 'Дата и время',
  TITLE: 'Заголовок',
  DESCRIPTION: 'Текст сообщения',
  UTF16_CODE_UNIT: 'позиции UTF-16',
  UNICODE_CODE_POINT: 'символы Unicode',
  EXACT: 'Точное совпадение',
  NEAR: 'Близкое совпадение',
  NONE: 'Нет',
  CLAIMED: 'Взято в обработку',
  RETRY_WAIT: 'Ожидает повторной попытки',
  TRUE: 'Да',
  FALSE: 'Нет',
};

const REASON_LABELS: Record<string, string> = {
  INSUFFICIENT_CONTEXT: 'Недостаточно контекста для надёжной оценки',
  NO_SAMPLES: 'За выбранный период нет наблюдений',
  NO_SEND_CONTROL_MISSING: 'Отсутствует контрольная группа без отправки',
  MINIMUM_200_AND_80_PERCENT_OUTCOME_COVERAGE_PER_ARM_REQUIRED:
    'Для каждого варианта нужны минимум 200 назначений и 80% результатов',
  MINIMUM_1000_OBSERVED_MATURE_DECISIONS_REQUIRED:
    'Нужны минимум 1000 зрелых решений с наблюдаемым результатом',
  TARGET_POLICY_SUPPORT_BELOW_95_PERCENT:
    'Поддержка целевой политики ниже 95%',
  OUTCOME_COVERAGE_BELOW_80_PERCENT:
    'Покрытие результатами ниже 80%',
  PARTIAL_COVERAGE:
    'Оценена только часть допустимой выборки',
  EFFECTIVE_SAMPLE_SIZE_BELOW_500:
    'Эффективный размер выборки меньше 500',
  IMPORTANCE_WEIGHT_CLIPPING_ABOVE_20_PERCENT:
    'Более 20% весов значимости пришлось ограничить',
  MINIMUM_10000_DECISIONS_REQUIRED:
    'Нужны минимум 10 000 решений',
  MINIMUM_1000_DECISIONS_PER_ACTION_REQUIRED:
    'Для каждого действия нужны минимум 1000 решений',
  LOGGED_PROPENSITY_BELOW_5_PERCENT:
    'Зарегистрированная вероятность выбора ниже 5%',
  ACTIVE_POLICY_SUSPENDED:
    'Активная политика приостановлена из-за невыполненных ограничений',
  NO_COMPLETED_SAMPLES:
    'Нет завершённых наблюдений для расчёта',
  NO_LLM_CALLS:
    'За выбранный период нет обращений к языковой модели',
  NO_MANUAL_REVIEWS:
    'За выбранный период нет ручных проверок',
  NO_PROJECT_CACHE_SAMPLES:
    'Нет проектных наблюдений о работе кеша',
  NO_PROJECT_QUERY_SAMPLES:
    'Нет проектных наблюдений о запросах сводки',
  NO_PROJECT_STALE_SAMPLES:
    'Нет наблюдений об устаревании сводки',
  NO_ROW_EVALUATIONS:
    'За выбранный период нет проверок строк',
  NO_TERMINAL_RUNS:
    'Нет завершённых запусков',
  PROJECT_CONFLICT_EVENTS_NOT_PERSISTED:
    'События конфликтов по проекту пока не сохраняются',
  QUEUE_HISTORY_NOT_PERSISTED:
    'История глубины очереди пока не сохраняется',
  LOCAL_MODEL_COST_NOT_CONFIGURED:
    'Стоимость локальной модели не настроена',
  SOURCE_EXPIRED:
    'Исходный текст удалён по политике хранения',
  HISTORICAL_REVISION_IMMUTABLE:
    'Действие доступно только для последней версии оценки',
  TECHNICAL_RETRY_REQUIRED:
    'Сначала повторите технический этап с ошибкой',
  ROW_EVALUATION_ACTIVE:
    'Дождитесь завершения текущей оценки',
  INDIVIDUAL_REVISION_REQUIRED:
    'Технический повтор доступен только для отдельной версии строки',
  FAILED_REVISION_REQUIRED:
    'Технический повтор доступен только для версии с ошибкой',
  EDITED_COMPLETED_REVISION_REQUIRED:
    'Сначала создайте и завершите оценку исправленного текста',
  FINDING_REQUIRED:
    'Для этого действия нужно хотя бы одно замечание',
  ROW_EVALUATION_NOT_COMPLETED:
    'Дождитесь завершения оценки строки',
  DETERMINISTIC_BLOCK_IMMUTABLE:
    'Детерминированное блокирующее правило нельзя отменить вручную',
  ALREADY_BLOCKED:
    'Строка уже заблокирована',
  CORRECTED_RUN_UI_NOT_AVAILABLE:
    'Проверка исправления во всём файле сейчас недоступна',
  CORRECTED_RUN_NOT_AVAILABLE:
    'Проверка исправления во всём файле сейчас недоступна',
  CONFIRMED_PERSONAL_IDENTIFIER:
    'В тексте подтверждён персональный идентификатор',
  REFERENCE_SOURCE_MISSING:
    'Не найден обязательный справочный источник',
  SENSITIVE_CONTEXT_REQUIRED:
    'Для безопасного исправления нужен закрытый контекст',
  SAFE_TEMPLATE_UNAVAILABLE:
    'Безопасный шаблон исправления недоступен',
  SEMANTIC_EVALUATION_INCOMPLETE:
    'Семантическая проверка не завершена',
  HISTORICAL_PROMPT_VERSION_UNAVAILABLE:
    'Точный текст этой исторической версии промпта недоступен; текущий шаблон вместо него не показывается',
};

const OPERATIONAL_GROUP_LABELS: Record<string, string> = {
  THROUGHPUT: 'Пропускная способность',
  UPLOAD_PREFLIGHT: 'Загрузка и предварительная проверка',
  LATENCY: 'Время выполнения',
  FAILURES: 'Ошибки',
  QUEUE: 'Очередь',
  LLM: 'Обращения к языковой модели и стоимость',
  CACHE: 'Работа кеша',
  REVIEW_BLOCK: 'Ручная проверка и блокировки',
  ROW_REEVALUATION: 'Индивидуальная повторная проверка',
  CORRECTED_RUNS: 'Запуски с исправлениями',
  DASHBOARD_HEALTH: 'Работоспособность сводки',
};

const OPERATIONAL_METRIC_LABELS: Record<string, string> = {
  runs_total: 'Запуски за период',
  rows_processed_total: 'Обработанные строки',
  completed_runs_total: 'Завершённые запуски',
  failed_runs_total: 'Неуспешные запуски',
  cancelled_runs_total: 'Отменённые запуски',
  terminal_run_failure_rate: 'Доля ошибок среди завершённых запусков',
  abandoned_drafts_total: 'Отменённые незапущенные черновики',
  run_duration: 'Длительность запуска',
  preflight_duration: 'Длительность загрузки и предварительной проверки',
  runs_per_day: 'Запуски по дням',
  rows_processed_per_day: 'Обработанные строки по дням',
  failed_runs_per_day: 'Неуспешные запуски по дням',
  blocked_runs_per_day: 'Заблокированные запуски по дням',
  corrected_runs_per_day: 'Запуски с исправлениями по дням',
  failure_reason_distribution: 'Причины ошибок',
  queue_depth: 'Текущая глубина очереди',
  active_run_jobs: 'Активные пакетные задания',
  active_row_jobs: 'Активные задания проверки строк',
  pending_publications: 'Публикации в AgentOps',
  queue_depth_history: 'История глубины очереди',
  llm_calls_total: 'Обращения к языковой модели',
  llm_input_tokens_total: 'Входные токены',
  llm_output_tokens_total: 'Выходные токены',
  llm_failure_rate: 'Доля ошибок языковой модели',
  llm_call_latency: 'Время ответа языковой модели',
  llm_cost_units_total: 'Стоимость обращений к языковой модели',
  llm_calls_per_day: 'Обращения к языковой модели по дням',
  llm_tokens_per_day: 'Токены языковой модели по дням',
  semantic_cache_hit_rate: 'Доля попаданий в семантический кеш',
  semantic_cache_status_distribution: 'Состояния семантического кеша',
  manual_reviews_total: 'Ручные проверки',
  manual_review_block_rate: 'Доля блокировок после ручной проверки',
  row_evaluations_total: 'Проверки строк',
  individual_reevaluations_total: 'Индивидуальные повторные проверки',
  row_evaluation_failure_rate: 'Доля ошибок проверки строк',
  row_evaluation_duration: 'Длительность проверки строки',
  row_evaluation_conflicts_total: 'Конфликты повторной проверки',
  manual_review_action_distribution: 'Действия ручной проверки',
  corrected_runs_total: 'Дочерние запуски с исправлениями',
  corrected_run_status_distribution:
    'Состояния запусков с исправлениями',
  corrected_run_duration: 'Длительность запуска с исправлениями',
  dashboard_snapshots_total: 'Созданные снимки сводки',
  expired_dashboard_snapshots_total: 'Истёкшие снимки сводки',
  dashboard_filter_combinations: 'Комбинации фильтров',
  dashboard_queries_total: 'Запросы сводки',
  dashboard_query_failures_total: 'Ошибки запросов сводки',
  dashboard_query_unavailable_total: 'Недоступные запросы сводки',
  dashboard_query_success_rate: 'Доля успешных запросов сводки',
  dashboard_query_latency: 'Время выполнения запроса сводки',
  dashboard_cache_hit_rate: 'Доля попаданий в кеш сводки',
  dashboard_cache_status_distribution: 'Состояния кеша сводки',
  dashboard_stale_reason_distribution: 'Причины устаревания сводки',
};

const UNIT_LABELS: Record<string, string> = {
  ratio: 'доля',
  runs: 'запуски',
  rows: 'строки',
  drafts: 'черновики',
  jobs: 'задания',
  failures: 'ошибки',
  calls: 'обращения',
  tokens: 'токены',
  cost_units: 'единицы стоимости',
  reviews: 'проверки',
  evaluations: 'проверки',
  conflicts: 'конфликты',
  actions: 'действия',
  snapshots: 'снимки',
  combinations: 'комбинации',
  queries: 'запросы',
  events: 'события',
  seconds: 'секунды',
  currency_minimal_units: 'минимальные единицы валюты',
};

const UNIT_FORMS: Record<string, readonly [string, string, string]> = {
  runs: ['запуск', 'запуска', 'запусков'],
  rows: ['строка', 'строки', 'строк'],
  drafts: ['черновик', 'черновика', 'черновиков'],
  jobs: ['задание', 'задания', 'заданий'],
  failures: ['ошибка', 'ошибки', 'ошибок'],
  calls: ['обращение', 'обращения', 'обращений'],
  tokens: ['токен', 'токена', 'токенов'],
  reviews: ['проверка', 'проверки', 'проверок'],
  evaluations: ['проверка', 'проверки', 'проверок'],
  conflicts: ['конфликт', 'конфликта', 'конфликтов'],
  actions: ['действие', 'действия', 'действий'],
  snapshots: ['снимок', 'снимка', 'снимков'],
  combinations: ['комбинация', 'комбинации', 'комбинаций'],
  queries: ['запрос', 'запроса', 'запросов'],
  events: ['событие', 'события', 'событий'],
  seconds: ['секунда', 'секунды', 'секунд'],
};

const CYRILLIC_TEXT = /[А-Яа-яЁё]/;

const EVALUATOR_LIFECYCLE_LABELS: Record<string, string> = {
  ACTIVE: 'Активна',
  ARCHIVED: 'В архиве',
  DRAFT: 'Черновик',
};

export const pushEvaluatorLifecycleLabel = (
  value: string | null | undefined,
): string => {
  if (!value) return 'Состояние не указано';
  return EVALUATOR_LIFECYCLE_LABELS[value]
    ?? `Неизвестное состояние (${value})`;
};

export const pushMachineValueLabel = (
  value: string | null | undefined,
): string => {
  if (!value) return 'Нет данных';
  return MACHINE_VALUE_LABELS[value] ?? `Неизвестное значение (${value})`;
};

export const pushReasonLabel = (
  value: string | null | undefined,
): string => {
  if (!value) return 'Причина не указана';
  return REASON_LABELS[value] ?? 'Диагностическая причина';
};

export const pushBooleanLabel = (value: boolean): string => (
  value ? 'Да' : 'Нет'
);

export const pushOperationalGroupLabel = (
  groupKey: string,
  fallback?: string | null,
): string => {
  const known = OPERATIONAL_GROUP_LABELS[groupKey];
  if (known) return known;
  if (fallback && CYRILLIC_TEXT.test(fallback)) return fallback;
  return `Группа метрик (${fallback ?? groupKey})`;
};

export const pushOperationalMetricLabel = (
  metricKey: string,
  fallback?: string | null,
): string => {
  const known = OPERATIONAL_METRIC_LABELS[metricKey];
  if (known) return known;
  if (fallback && CYRILLIC_TEXT.test(fallback)) return fallback;
  return `Метрика (${fallback ?? metricKey})`;
};

export const pushUnitLabel = (
  unit: string | null | undefined,
  value?: number | null,
): string => {
  if (!unit) return 'без единицы измерения';
  const forms = UNIT_FORMS[unit];
  if (forms && value != null && Number.isInteger(value)) {
    const absolute = Math.abs(value);
    const mod100 = absolute % 100;
    const mod10 = absolute % 10;
    if (mod100 >= 11 && mod100 <= 14) return forms[2];
    if (mod10 === 1) return forms[0];
    if (mod10 >= 2 && mod10 <= 4) return forms[1];
    return forms[2];
  }
  return UNIT_LABELS[unit] ?? `единица измерения: ${unit}`;
};

const HTTP_ERROR_LABELS: Record<number, string> = {
  400: 'Параметры запроса некорректны.',
  401: 'Сеанс истёк. Войдите снова.',
  403: 'Недостаточно прав для этого действия.',
  404: 'Запрошенные данные не найдены.',
  409: 'Данные изменились или операция уже выполняется. Обновите данные.',
  412: 'Данные изменились. Обновите страницу и повторите действие.',
  422: 'Сервер отклонил параметры запроса. Проверьте заполненные поля.',
  429: 'Слишком много запросов. Повторите позже.',
  500: 'Сервер временно недоступен.',
  502: 'Сервер временно недоступен.',
  503: 'Сервер временно недоступен.',
  504: 'Сервер не ответил вовремя.',
};

const knownTechnicalErrorLabel = (message: string): string | null => {
  const normalized = message.trim().toLowerCase();
  if (/^CSV_REQUIRED_VALUE(?:\b|:)/i.test(message.trim())) {
    return 'В одной из записей CSV пустое обязательное поле («Заголовок пуша» или «Текст пуша»). Исправьте CSV и загрузите его снова.';
  }
  if (/^(request failed|failed to fetch|network|offline|connection (lost|closed)|unavailable)$/i.test(message)
    || normalized.includes('networkerror')) {
    return 'Сервер или сеть временно недоступны.';
  }
  if (/^(timeout|timed out)$/i.test(message)) return 'Сервер не ответил вовремя.';
  if (/^clipboard (unavailable|denied)$/i.test(message)) return 'Буфер обмена недоступен.';
  if (/^(wrong context|execution_identity_mismatch|diagnostic_identity_mismatch)$/i.test(message)) {
    return 'Сервер вернул данные другого контекста. Обновите выбранные данные.';
  }
  if (/^(evaluator_attempt_exchange_invalid|execution_attempt_result_invalid|execution_lineage_invalid)$/i.test(message)) {
    return 'Сервер вернул несовместимые сведения о сохранённом вызове. Обновите данные.';
  }
  if (/^golden_intake_response_invalid$/i.test(message)) {
    return 'Сервер вернул несовместимый ответ подготовки эталонных данных.';
  }
  return null;
};

const errorStatus = (error: unknown): number | null => {
  if (!error || typeof error !== 'object') return null;
  const value = (error as { status?: unknown }).status;
  return typeof value === 'number' && Number.isInteger(value) ? value : null;
};

const appendErrorExplanation = (fallback: string, explanation: string): string => (
  `${fallback.trim().replace(/[.!?]+$/, '')}. ${explanation}`
);

export const pushErrorText = (
  error: unknown,
  fallback: string,
): string => {
  const message = error instanceof Error ? error.message.trim() : '';
  if (!message) return fallback;
  if (CYRILLIC_TEXT.test(message)) return message;
  const knownExplanation = knownTechnicalErrorLabel(message);
  if (knownExplanation) return appendErrorExplanation(fallback, knownExplanation);
  const statusExplanation = HTTP_ERROR_LABELS[errorStatus(error) ?? -1];
  if (statusExplanation) return appendErrorExplanation(fallback, statusExplanation);
  return `${fallback.replace(/[.!?]+$/, '')}. Техническая причина: ${message}`;
};

export const PUSH_STALE_DATA_MESSAGE = [
  'Связь с сервером прервана.',
  'Показаны последние успешно загруженные данные;',
  'обновление временно недоступно.',
].join(' ');

export const pushPreflightErrorLabel = (
  code: string,
  field: string | null | undefined,
  message: string | null | undefined,
): string => {
  if (code === 'MAPPING_REQUIRED') {
    const labels: Record<string, string> = {
      id: 'идентификатора пользователя',
      insightTitle: 'названия инсайта',
      insightDescription: 'описания инсайта',
      pushTitle: 'заголовка push',
      pushText: 'текста push',
    };
    return `Выберите колонку для ${labels[field ?? ''] ?? 'обязательного поля'}.`;
  }
  if (code === 'LEGACY_INPUT_SCHEMA_REJECTED') {
    return 'Автоматически распознаны только canonical-названия. Сопоставьте заголовок и текст push вручную.';
  }
  if (code === 'CSV_REQUIRED_HEADERS_MISSING') {
    return 'В файле нет одной или нескольких обязательных колонок: push_title и push_text.';
  }
  if (code === 'INSIGHT_PAIR_INCOMPLETE') {
    return 'Для инсайта выберите одновременно название и описание либо не используйте оба поля.';
  }
  if (code === 'DUPLICATE_CANDIDATE_ROW') {
    return 'В файле повторяется один и тот же кандидат сообщения для одного пользователя. Удалите точный дубликат строки.';
  }
  if (code === 'XLSX_FORMULA_UNSUPPORTED') {
    return 'В XLSX есть формулы. Замените их вычисленными значениями и загрузите файл повторно.';
  }
  if (code === 'XLSX_EMPTY') {
    return 'В XLSX должны быть строка заголовков и хотя бы одна строка данных.';
  }
  if (code.startsWith('XLSX_')) {
    return 'Не удалось прочитать XLSX. Проверьте, что это корректная книга Excel с табличными данными на первом видимом листе.';
  }
  if (message && CYRILLIC_TEXT.test(message)) return message;
  return `Ошибка предварительной проверки (${code || 'UNKNOWN'})`;
};
