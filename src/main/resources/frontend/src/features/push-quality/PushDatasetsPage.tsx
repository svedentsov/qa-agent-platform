import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  PushTextarea,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import {
  ArrowLeft,
  ExternalLink,
  Pencil,
  Plus,
  RefreshCw,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import {
  useMutation,
  useQueries,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  DATE_TIME_COLUMN_WIDTH,
  DateCell,
  orderTableData,
  TableCellValue,
  TitleCell,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import {
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '../../components/confirmation/confirmAction';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  listPushEvaluationProfiles,
  listPushEvaluationProjects,
} from './api';
import { PushAsyncState } from './PushAsyncState';
import { PushDataTable } from './PushDataTable';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import {
  createPushDatasetItemMvp,
  createPushDatasetMvp,
  createPushDatasetRevision,
  deletePushDatasetMvp,
  getPushDatasetMvp,
  launchPushDatasetTestRun,
  listPushDatasetRevisions,
  listPushDatasetTestRunItems,
  listPushDatasetTestRuns,
  listPushDatasetsMvp,
  pushDatasetRunPollInterval,
  retryPushDatasetTestRun,
  updatePushDatasetMvp,
  type PushDataset,
  type PushDatasetDecision,
  type PushDatasetEvaluatorVersionSelection,
  type PushDatasetItem,
  type PushDatasetPurpose,
  type PushDatasetSummary,
  type PushDatasetTestRun,
  type PushDatasetVerdict,
} from './pushDatasetMvpStore';
import { getPushEvaluatorProfileV1Publication } from './pushEvaluatorProfileV1Api';
import { getGlobalPushEvaluator } from './pushGlobalEvaluatorApi';
import {
  matchPushDatasetRoute,
  pushDatasetCatalogHref,
  pushDatasetHref,
  pushDatasetItemHref,
} from './pushDatasetRoute';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import { PUSH_QUALITY_INPUT_COLUMN_WIDTHS } from './pushQualityInputColumnPresentation';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushDatasetsPage.module.css';

const PURPOSE_LABELS: Record<PushDatasetPurpose, string> = {
  REGRESSION: 'Регрессия',
  CALIBRATION: 'Калибровка',
  HELD_OUT: 'Контрольная выборка',
};

const DEFAULT_DATASET_SORT_STATE: SortState = {
  field: 'name',
  desc: false,
};
const DEFAULT_DATASET_ITEM_SORT_STATE: SortState = {
  field: 'push',
  desc: false,
};

const VERDICT_LABELS: Record<PushDatasetVerdict, string> = {
  PASS: 'Пропустить',
  WARN: 'Предупредить',
  REVIEW: 'На проверку',
  BLOCK: 'Заблокировать',
};

const VERDICT_TONES: Record<PushDatasetVerdict, PushStatusTone> = {
  PASS: 'success',
  WARN: 'warning',
  REVIEW: 'warning',
  BLOCK: 'danger',
};

const decisionLabel = (decision: PushDatasetDecision): string => (
  decision === 'ABSTAIN'
    ? 'Воздержаться (ABSTAIN)'
    : `${VERDICT_LABELS[decision]} (${decision})`
);

const scoreRangeLabel = (minimum: number | null, maximum: number | null): string => {
  if (minimum == null && maximum == null) return 'Не проверяется';
  if (minimum != null && maximum != null) {
    return minimum === maximum ? String(minimum) : `${minimum}–${maximum}`;
  }
  return minimum != null ? `Не ниже ${minimum}` : `Не выше ${maximum}`;
};

const LABEL_STATUS_LABELS: Record<PushDatasetItem['labelStatus'], string> = {
  UNLABELED: 'Без разметки',
  LABELED: 'Размечен',
  REVIEWED: 'Проверен',
  ADJUDICATED: 'Согласован',
};

const RUN_STATUS_LABELS: Record<PushDatasetTestRun['status'], string> = {
  PREPARING: 'Подготовка',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершён',
  PARTIAL: 'Частично',
  FAILED: 'Ошибка',
};

const RUN_STATUS_TONES: Record<PushDatasetTestRun['status'], PushStatusTone> = {
  PREPARING: 'informative',
  RUNNING: 'informative',
  COMPLETED: 'success',
  PARTIAL: 'warning',
  FAILED: 'danger',
};

const PLATFORM_LABELS: Record<PushDatasetItem['platform'], string> = {
  ANDROID: 'Android',
  IOS: 'iOS',
};

const DATASET_FIELD_LIMITS = {
  name: 160,
  description: 2_000,
  itemTitle: 160,
  itemBody: 1_000,
  locale: 32,
  userId: 128,
  insightTitle: 160,
  insightDescription: 2_000,
  subjectGroupKey: 128,
} as const;

const LOCALE_PATTERN = /^[a-z]{2,3}(?:-[A-Z]{2})?$/;
const EXACT_VERSION_BATCH_SIZE = 12;

const CREATE_ERROR_MESSAGES: Record<string, string> = {
  PUSH_DATASET_NAME_INVALID: 'Укажите название датасета длиной от 1 до 160 символов.',
  PUSH_DATASET_DESCRIPTION_INVALID: 'Описание датасета не должно превышать 2000 символов.',
  PUSH_DATASET_PURPOSE_REQUIRED: 'Выберите назначение датасета.',
  PUSH_DATASET_ITEM_NAME_INVALID: 'Заголовок push-сообщения должен содержать от 1 до 160 символов.',
  PUSH_DATASET_INPUT_REQUIRED: 'Заполните данные push-сообщения.',
  PUSH_DATASET_TITLE_INVALID: 'Заголовок push-сообщения не должен превышать 160 символов.',
  PUSH_DATASET_BODY_INVALID: 'Текст push-сообщения должен содержать от 1 до 1000 символов.',
  PUSH_DATASET_LOCALE_INVALID: 'Используйте локаль в формате ru или ru-RU.',
  PUSH_DATASET_USER_ID_INVALID: 'ID пользователя не должен превышать 128 символов.',
  PUSH_DATASET_INSIGHT_TITLE_INVALID: 'Название инсайта не должно превышать 160 символов.',
  PUSH_DATASET_INSIGHT_DESCRIPTION_INVALID: 'Описание инсайта не должно превышать 2000 символов.',
  PUSH_DATASET_INSIGHT_PAIR_REQUIRED: 'Заполните название и описание инсайта вместе.',
  PUSH_DATASET_SUBJECT_GROUP_KEY_INVALID: 'Ключ тестовой группы не должен превышать 128 символов.',
};

const requestErrorMessage = (
  error: unknown,
  fallback: string,
): string => {
  if (!(error instanceof Error)) return fallback;

  const knownCode = Object.keys(CREATE_ERROR_MESSAGES)
    .find(code => error.message.includes(code));
  if (knownCode) return CREATE_ERROR_MESSAGES[knownCode];
  if (/\b(?:401|403)\b/.test(error.message)) {
    return 'Недостаточно прав для изменения датасета. Обновите сессию или обратитесь к администратору.';
  }
  if (/\b(?:409|412)\b/.test(error.message)) {
    return 'Датасет изменился в другой сессии. Обновите страницу и повторите действие.';
  }
  if (/\b429\b/.test(error.message)) {
    return 'Слишком много запросов. Подождите немного и повторите действие.';
  }
  if (/Failed to fetch|NetworkError|Load failed/i.test(error.message)) {
    return 'Не удалось связаться с сервером. Проверьте подключение и повторите действие.';
  }
  if (/\b5\d{2}\b/.test(error.message)) {
    return 'Сервис датасетов временно недоступен. Повторите действие позже.';
  }

  return fallback;
};

const createErrorMessage = (error: unknown): string => (
  error == null
    ? ''
    : requestErrorMessage(
      error,
      'Не удалось сохранить изменения. Проверьте данные и повторите действие.',
    )
);

const CAMPAIGN_LABELS: Record<PushDatasetItem['campaignType'], string> = {
  PROMO: 'Промо',
  REACTIVATION: 'Реактивация',
  SERVICE: 'Сервисный',
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const formatPercent = (value: number): string => new Intl.NumberFormat('ru-RU', {
  style: 'percent',
  maximumFractionDigits: 1,
}).format(value);

const formatRuCount = (
  count: number,
  one: string,
  few: string,
  many: string,
): string => {
  const lastTwoDigits = Math.abs(count) % 100;
  const lastDigit = lastTwoDigits % 10;
  const form = lastTwoDigits >= 11 && lastTwoDigits <= 14
    ? many
    : lastDigit === 1
      ? one
      : lastDigit >= 2 && lastDigit <= 4
        ? few
        : many;
  return `${count} ${form}`;
};

const labeledCount = (dataset: PushDatasetSummary): number => dataset.labeledItemCount;

const toDatasetSummary = ({
  items: _items,
  ...summary
}: PushDataset): PushDatasetSummary => summary;

const matchesDataset = (dataset: PushDatasetSummary, query: string): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    dataset.name,
    dataset.description,
    PURPOSE_LABELS[dataset.purpose],
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

const matchesItem = (item: PushDatasetItem, query: string): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    item.title,
    item.description,
    item.userId ?? '',
    item.insightTitle ?? '',
    item.insightDescription ?? '',
    item.subjectGroupKey ?? '',
    item.locale,
    ...item.tags,
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

const DatasetMvpNotice = () => (
  <PushFeedbackBanner
    intent="info"
    title="О хранении данных"
    className={styles.mvpNotice}
  >
    Датасеты и примеры хранятся внутри выбранного проекта. Эталонные ответы
    контрольных наборов скрыты. Импорт и экспорт пока недоступны.
  </PushFeedbackBanner>
);

const DatasetRetryBanner = ({
  title,
  message,
  onRetry,
}: {
  title: string;
  message: string;
  onRetry: () => void;
}) => (
  <PushFeedbackBanner intent="error" title={title} className={styles.runFeedback}>
    <PushFeedbackBody>
      <span>{message}</span>
      <PushButton size="small" onClick={onRetry}>Повторить</PushButton>
    </PushFeedbackBody>
  </PushFeedbackBanner>
);

const DatasetCreatePanel = ({
  panelId,
  busy,
  dataset,
  error,
  onCancel,
  onCreate,
}: {
  panelId: string;
  busy: boolean;
  dataset?: PushDatasetSummary | null;
  error: string;
  onCancel: () => void;
  onCreate: (input: {
    name: string;
    description: string;
    purpose: PushDatasetPurpose;
  }) => void;
}) => {
  const isEditing = Boolean(dataset);
  const [name, setName] = useState(dataset?.name ?? '');
  const [description, setDescription] = useState(dataset?.description ?? '');
  const [purpose, setPurpose] = useState<PushDatasetPurpose>(
    dataset?.purpose ?? 'REGRESSION',
  );

  return (
    <form
      id={panelId}
      className={styles.createPanel}
      aria-busy={busy || undefined}
      aria-labelledby={`${panelId}-heading`}
      onSubmit={(event) => {
        event.preventDefault();
        if (name.trim()) {
          onCreate({
            name: name.trim(),
            description: description.trim(),
            purpose,
          });
        }
      }}
    >
      <div className={styles.panelHeading}>
        <div>
          <h2 id={`${panelId}-heading`}>
            {isEditing ? 'Редактировать датасет' : 'Создать датасет'}
          </h2>
          <p>
            {isEditing
              ? 'Измените название и описание набора. Назначение задаётся при создании.'
              : 'Соберите размеченные push-сообщения в отдельный набор для повторных проверок.'}
          </p>
        </div>
      </div>
      {error && (
        <PushFeedbackBanner
          intent="error"
          title={isEditing
            ? 'Не удалось сохранить датасет'
            : 'Не удалось создать датасет'}
        >
          {error}
        </PushFeedbackBanner>
      )}
      <div className={styles.formGrid}>
        <PushField label="Название датасета" required hint="До 160 символов">
          <PushInput
            autoFocus
            maxLength={DATASET_FIELD_LIMITS.name}
            value={name}
            onChange={(_, data) => setName(data.value)}
            placeholder="Например, Регрессия сервисных пушей"
          />
        </PushField>
        <PushField label="Назначение датасета">
          <PushSelect
            value={purpose}
            disabled={isEditing}
            onChange={(_, data) => setPurpose(data.value as PushDatasetPurpose)}
          >
            {Object.entries(PURPOSE_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </PushSelect>
        </PushField>
        <PushField className={styles.fullWidth} label="Описание датасета" hint="До 2000 символов">
          <PushTextarea
            maxLength={DATASET_FIELD_LIMITS.description}
            resize="vertical"
            value={description}
            onChange={(_, data) => setDescription(data.value)}
            placeholder="Что проверяет набор и когда его использовать"
          />
        </PushField>
      </div>
      <div className={styles.formActions}>
        <PushButton type="button" disabled={busy} onClick={onCancel}>Отмена</PushButton>
        <PushButton
          appearance="primary"
          type="submit"
          disabled={busy || !name.trim()}
        >
          {busy
            ? isEditing ? 'Сохраняем…' : 'Создаём…'
            : isEditing ? 'Сохранить изменения' : 'Создать датасет'}
        </PushButton>
      </div>
    </form>
  );
};

const ItemCreatePanel = ({
  panelId,
  busy,
  error,
  onCancel,
  onCreate,
}: {
  panelId: string;
  busy: boolean;
  error: string;
  onCancel: () => void;
  onCreate: (input: {
    title: string;
    description: string;
    locale: string;
    platform: PushDatasetItem['platform'];
    campaignType: PushDatasetItem['campaignType'];
    userId: string | null;
    insightTitle: string | null;
    insightDescription: string | null;
    subjectGroupKey: string | null;
    expectedVerdict: PushDatasetVerdict;
  }) => void;
}) => {
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [locale, setLocale] = useState('ru-RU');
  const [platform, setPlatform] = useState<PushDatasetItem['platform']>('ANDROID');
  const [campaignType, setCampaignType] = useState<PushDatasetItem['campaignType']>('PROMO');
  const [userId, setUserId] = useState('');
  const [insightTitle, setInsightTitle] = useState('');
  const [insightDescription, setInsightDescription] = useState('');
  const [subjectGroupKey, setSubjectGroupKey] = useState('');
  const [expectedVerdict, setExpectedVerdict] = useState<PushDatasetVerdict>('PASS');
  const insightPairComplete = Boolean(insightTitle.trim()) === Boolean(insightDescription.trim());
  const normalizedLocale = locale.trim();
  const localeValid = LOCALE_PATTERN.test(normalizedLocale);

  return (
    <form
      id={panelId}
      className={styles.createPanel}
      aria-busy={busy || undefined}
      aria-labelledby={`${panelId}-heading`}
      onSubmit={(event) => {
        event.preventDefault();
        if (title.trim() && description.trim() && insightPairComplete && localeValid) {
          onCreate({
            title: title.trim(),
            description: description.trim(),
            locale: normalizedLocale,
            platform,
            campaignType,
            userId: userId.trim() || null,
            insightTitle: insightTitle.trim() || null,
            insightDescription: insightDescription.trim() || null,
            subjectGroupKey: subjectGroupKey.trim() || null,
            expectedVerdict,
          });
        }
      }}
    >
      <div className={styles.panelHeading}>
        <div>
          <h2 id={`${panelId}-heading`}>Добавить пример</h2>
          <p>Укажите push-сообщение и результат, который должна вернуть проверка.</p>
        </div>
      </div>
      {error && (
        <PushFeedbackBanner intent="error" title="Не удалось добавить пример">
          {error}
        </PushFeedbackBanner>
      )}
      <div className={styles.formGrid}>
        <PushField label="Заголовок push-сообщения" required hint="До 160 символов">
          <PushInput
            autoFocus
            maxLength={DATASET_FIELD_LIMITS.itemTitle}
            value={title}
            onChange={(_, data) => setTitle(data.value)}
          />
        </PushField>
        <PushField label="Ожидаемый результат">
          <PushSelect
            value={expectedVerdict}
            onChange={(_, data) => setExpectedVerdict(data.value as PushDatasetVerdict)}
          >
            {Object.entries(VERDICT_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </PushSelect>
        </PushField>
        <PushField className={styles.fullWidth} label="Текст push-сообщения" required hint="До 1000 символов">
          <PushTextarea
            maxLength={DATASET_FIELD_LIMITS.itemBody}
            resize="vertical"
            value={description}
            onChange={(_, data) => setDescription(data.value)}
          />
        </PushField>
        <PushField label="Название инсайта" hint="До 160 символов">
          <PushInput
            maxLength={DATASET_FIELD_LIMITS.insightTitle}
            value={insightTitle}
            onChange={(_, data) => setInsightTitle(data.value)}
            placeholder="Например, Пользователь любит кофе"
          />
        </PushField>
        <PushField label="ID пользователя" hint="До 128 символов">
          <PushInput
            maxLength={DATASET_FIELD_LIMITS.userId}
            value={userId}
            onChange={(_, data) => setUserId(data.value)}
            placeholder="Например, customer-42"
          />
        </PushField>
        <PushField label="Тестовая группа" hint="До 128 символов">
          <PushInput
            maxLength={DATASET_FIELD_LIMITS.subjectGroupKey}
            value={subjectGroupKey}
            onChange={(_, data) => setSubjectGroupKey(data.value)}
            placeholder="Например, coffee-cohort"
          />
        </PushField>
        <PushField
          className={styles.fullWidth}
          label="Описание инсайта"
          validationMessage={!insightPairComplete
            ? 'Заполните название и описание инсайта вместе.'
            : undefined}
          validationState={!insightPairComplete ? 'error' : 'none'}
        >
          <PushTextarea
            maxLength={DATASET_FIELD_LIMITS.insightDescription}
            resize="vertical"
            value={insightDescription}
            onChange={(_, data) => setInsightDescription(data.value)}
            placeholder="Факты, на которых должна основываться персонализация"
          />
        </PushField>
        <PushField
          label="Локаль"
          required
          hint="Например, ru или ru-RU"
          validationMessage={!localeValid ? 'Используйте формат ru или ru-RU.' : undefined}
          validationState={!localeValid ? 'error' : 'none'}
        >
          <PushInput
            required
            maxLength={DATASET_FIELD_LIMITS.locale}
            pattern="[a-z]{2,3}(?:-[A-Z]{2})?"
            value={locale}
            onChange={(_, data) => setLocale(data.value)}
          />
        </PushField>
        <PushField label="Платформа">
          <PushSelect
            value={platform}
            onChange={(_, data) => setPlatform(data.value as PushDatasetItem['platform'])}
          >
            <option value="ANDROID">Android</option>
            <option value="IOS">iOS</option>
          </PushSelect>
        </PushField>
        <PushField label="Тип кампании">
          <PushSelect
            value={campaignType}
            onChange={(_, data) => setCampaignType(data.value as PushDatasetItem['campaignType'])}
          >
            {Object.entries(CAMPAIGN_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </PushSelect>
        </PushField>
      </div>
      <div className={styles.formActions}>
        <PushButton type="button" disabled={busy} onClick={onCancel}>Отмена</PushButton>
        <PushButton
          appearance="primary"
          type="submit"
          disabled={busy || !title.trim() || !description.trim() || !insightPairComplete || !localeValid}
        >
          {busy ? 'Добавляем…' : 'Добавить пример'}
        </PushButton>
      </div>
    </form>
  );
};

const Catalog = ({
  datasets,
  projectId,
  query,
  onQueryChange,
  onCreate,
  onOpen,
  onEdit,
  onDelete,
  hrefForDataset,
  isRefreshing,
  onRefresh,
  processingDatasetId,
}: {
  datasets: PushDatasetSummary[];
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onCreate: () => void;
  onOpen: (dataset: PushDatasetSummary) => void;
  onEdit: (dataset: PushDatasetSummary) => void;
  onDelete: (dataset: PushDatasetSummary) => void;
  hrefForDataset: (dataset: PushDatasetSummary) => string;
  isRefreshing: boolean;
  onRefresh: () => void;
  processingDatasetId?: string;
}) => {
  const rows = useMemo(
    () => datasets.filter(dataset => matchesDataset(dataset, query)),
    [datasets, query],
  );
  const columns = useMemo<ColumnDef<PushDatasetSummary>[]>(() => [
    {
      key: 'name',
      label: 'Датасет',
      width: 'minmax(320px, 1.35fr)',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: dataset => dataset.name,
      render: dataset => (
        <TitleCell
          title={dataset.name}
          href={hrefForDataset(dataset)}
          onClick={() => onOpen(dataset)}
        />
      ),
    },
    {
      key: 'description',
      label: 'Описание',
      width: 'minmax(280px, 1.4fr)',
      sortable: true,
      visible: true,
      order: 1,
      sortValue: dataset => dataset.description || '',
      renderValue: dataset => dataset.description || 'Без описания',
    },
    {
      key: 'purpose',
      label: 'Назначение',
      width: '160px',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: dataset => PURPOSE_LABELS[dataset.purpose],
      render: dataset => (
        <PushStatusBadge className={styles.metadataBadge} tone="neutral">
          {PURPOSE_LABELS[dataset.purpose]}
        </PushStatusBadge>
      ),
    },
    {
      key: 'items',
      label: 'Примеры',
      width: '96px',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: dataset => dataset.itemCount,
      renderValue: dataset => dataset.itemCount,
    },
    {
      key: 'labeled',
      label: 'Размечено',
      width: '112px',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: labeledCount,
      renderValue: dataset => `${labeledCount(dataset)} / ${dataset.itemCount}`,
    },
    {
      key: 'revision',
      label: 'Ревизия',
      width: '92px',
      sortable: true,
      visible: true,
      order: 5,
      sortValue: dataset => dataset.revision,
      renderValue: dataset => `r${dataset.revision}`,
    },
    {
      key: 'createdAt',
      label: 'Создано',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 6,
      stretch: false,
      sortValue: dataset => Date.parse(dataset.createdAt),
      render: dataset => <DateCell date={dataset.createdAt} includeTime />,
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 7,
      stretch: false,
      sortValue: dataset => Date.parse(dataset.updatedAt),
      render: dataset => <DateCell date={dataset.updatedAt} includeTime />,
    },
  ], [hrefForDataset, onOpen]);
  const getContextMenuItems = useCallback((
    dataset: PushDatasetSummary,
  ): ContextMenuItem[] => [{
    key: 'open',
    label: 'Открыть',
    icon: <ExternalLink size={16} />,
    onClick: () => onOpen(dataset),
  }, {
    key: 'edit',
    label: 'Редактировать',
    icon: <Pencil size={16} />,
    onClick: () => onEdit(dataset),
  }, {
    key: 'create',
    label: 'Новый датасет',
    icon: <Plus size={16} />,
    onClick: onCreate,
  }, {
    key: 'delete',
    label: 'Удалить',
    icon: <Trash2 size={16} />,
    onClick: () => onDelete(dataset),
    variant: 'danger',
    disabled: Boolean(processingDatasetId),
  }], [onCreate, onDelete, onEdit, onOpen, processingDatasetId]);
  const processingIds = useMemo(
    () => processingDatasetId ? new Set([processingDatasetId]) : undefined,
    [processingDatasetId],
  );

  return (
    <section
      className={`${styles.catalogWorkspace} table-section-shell`}
      data-table-section="true"
      aria-label="Датасеты проекта"
      aria-busy={isRefreshing || Boolean(processingDatasetId) || undefined}
    >
      <PushDataTable
        ariaLabel="Датасеты проекта"
        tableId={`push-datasets-mvp-${projectId}`}
        className={styles.catalogTableFrame}
        data={rows}
        defaultSortState={DEFAULT_DATASET_SORT_STATE}
        defaultColumns={columns}
        columnOrderRevision={1}
        columnVisibilityRevision={1}
        configurable
        pagination={{ initialPageSize: 10 }}
        getItemId={dataset => dataset.id}
        getRowLabel={dataset => dataset.name}
        getAdditionalContextMenuItems={getContextMenuItems}
        processingIds={processingIds}
        toolbar={{
          className: styles.catalogToolbar,
          layout: 'table',
          left: (
            <SearchInput
              aria-label="Поиск датасетов"
              value={query}
              onChange={onQueryChange}
              placeholder="Найти датасет…"
              wrapperClassName={styles.catalogSearch}
            />
          ),
          right: (
            <TableToolbarButton
              type="button"
              icon={isRefreshing
                ? <PushSpinner size="tiny" />
                : <RefreshCw size={16} aria-hidden="true" />}
              tooltip="Обновить датасеты"
              aria-label="Обновить датасеты"
              disabled={isRefreshing}
              onClick={onRefresh}
            />
          ),
        }}
        renderEmptyState={() => (
          <PushPageState
            className={styles.catalogEmptyState}
            kind={query ? 'no-results' : 'empty'}
            variant="compact"
            title={query ? 'Ничего не найдено' : 'Пока нет датасетов'}
            description={query
              ? 'Измените запрос или очистите поиск.'
              : 'Создайте первый набор и добавьте в него примеры.'}
          />
        )}
      />
    </section>
  );
};

const DatasetRunsPanel = ({ dataset, projectId }: {
  dataset: PushDataset;
  projectId: string;
}) => {
  const queryClient = useQueryClient();
  const [selectionMode, setSelectionMode] = useState<'PROFILE' | 'EXACT'>('PROFILE');
  const [selectedVersions, setSelectedVersions] = useState<Record<string, string>>({});
  const [selectedProfileKey, setSelectedProfileKey] = useState('');
  const [selectedRunId, setSelectedRunId] = useState('');
  const [versionQuery, setVersionQuery] = useState('');
  const [visibleVersionCount, setVisibleVersionCount] = useState(
    EXACT_VERSION_BATCH_SIZE,
  );

  const revisions = useQuery({
    queryKey: ['push-dataset-revisions', projectId, dataset.id],
    queryFn: () => listPushDatasetRevisions(projectId, dataset.id),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const runs = useQuery({
    queryKey: ['push-dataset-test-runs', projectId, dataset.id],
    queryFn: () => listPushDatasetTestRuns(projectId, dataset.id),
    enabled: Boolean(projectId),
    refetchInterval: query => pushDatasetRunPollInterval(query.state.data),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const profiles = useQuery({
    queryKey: ['push-dataset-profiles', projectId],
    queryFn: () => listPushEvaluationProfiles(projectId),
    enabled: Boolean(projectId),
    retry: false,
    ...pushIdentityQuery,
  });
  const selectedProfile = profiles.data?.find(profile => (
    `${profile.id}:${profile.version}` === selectedProfileKey
  ));
  const profilePublication = useQuery({
    queryKey: [
      'push-dataset-profile-publication',
      projectId,
      selectedProfile?.id,
      selectedProfile?.version,
    ],
    queryFn: () => getPushEvaluatorProfileV1Publication(
      projectId,
      selectedProfile!.id,
      selectedProfile!.version,
    ),
    enabled: Boolean(selectedProfile),
    retry: false,
    ...pushIdentityQuery,
  });
  const bindings = useMemo(
    () => profilePublication.data?.publication.bindings ?? [],
    [profilePublication.data],
  );
  const matchingBindings = useMemo(() => {
    const needle = versionQuery.trim().toLocaleLowerCase('ru-RU');
    if (!needle) return bindings;
    return bindings.filter(binding => (
      binding.evaluatorCode.toLocaleLowerCase('ru-RU').includes(needle)
    ));
  }, [bindings, versionQuery]);
  const visibleBindings = useMemo(
    () => matchingBindings.slice(0, visibleVersionCount),
    [matchingBindings, visibleVersionCount],
  );
  const versionQueries = useQueries({
    queries: visibleBindings.map(binding => ({
      queryKey: ['push-dataset-evaluator-history', binding.evaluatorCode],
      queryFn: () => getGlobalPushEvaluator(binding.evaluatorCode),
      enabled: selectionMode === 'EXACT',
      staleTime: 30_000,
      ...pushIdentityQuery,
    })),
  });
  const selectedRun = runs.data?.find(run => run.id === selectedRunId);
  const runItems = useQuery({
    queryKey: ['push-dataset-test-run-items', projectId, selectedRunId],
    queryFn: () => listPushDatasetTestRunItems(projectId, selectedRunId),
    enabled: Boolean(selectedRunId),
    refetchInterval: pushDatasetRunPollInterval(selectedRun ? [selectedRun] : undefined),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!profiles.data?.length || selectedProfileKey) return;
    const initial = profiles.data.find(profile => profile.defaultProfile)
      ?? profiles.data[0];
    setSelectedProfileKey(`${initial.id}:${initial.version}`);
  }, [profiles.data, selectedProfileKey]);

  useEffect(() => {
    if (!bindings.length) return;
    setSelectedVersions(Object.fromEntries(bindings.map(binding => [
      binding.evaluatorCode,
      binding.evaluatorVersionId,
    ])));
  }, [selectedProfileKey, bindings]);

  useEffect(() => {
    setVersionQuery('');
    setVisibleVersionCount(EXACT_VERSION_BATCH_SIZE);
  }, [selectedProfileKey]);

  useEffect(() => {
    const availableRuns = runs.data ?? [];
    if (availableRuns.length === 0) {
      if (selectedRunId) setSelectedRunId('');
      return;
    }
    if (!availableRuns.some(run => run.id === selectedRunId)) {
      setSelectedRunId(availableRuns[0].id);
    }
  }, [runs.data, selectedRunId]);

  const launch = useMutation({
    mutationFn: async () => {
      const publication = profilePublication.data;
      if (!publication) throw new Error('Сначала опубликуйте и выберите профиль проверок.');
      let revision = revisions.data?.find(item => item.datasetRevision === dataset.revision);
      if (!revision) {
        revision = await createPushDatasetRevision(projectId, dataset.id, dataset.revision);
      }
      const evaluatorVersions: PushDatasetEvaluatorVersionSelection[] = selectionMode === 'EXACT'
        ? bindings.flatMap((binding) => {
          const evaluatorVersionId = selectedVersions[binding.evaluatorCode]
            ?? binding.evaluatorVersionId;
          return evaluatorVersionId === binding.evaluatorVersionId
            ? []
            : [{ evaluatorCode: binding.evaluatorCode, evaluatorVersionId }];
        })
        : [];
      return launchPushDatasetTestRun(projectId, dataset.id, {
        datasetRevisionId: revision.id,
        profilePublicationId: publication.id,
        evaluatorVersions,
      });
    },
    onSuccess: async (run) => {
      setSelectedRunId(run.id);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['push-dataset-revisions', projectId, dataset.id] }),
        queryClient.invalidateQueries({ queryKey: ['push-dataset-test-runs', projectId, dataset.id] }),
      ]);
    },
  });
  const retryRun = useMutation({
    mutationFn: (runId: string) => retryPushDatasetTestRun(projectId, runId),
    onSuccess: async (run) => {
      setSelectedRunId(run.id);
      await queryClient.invalidateQueries({
        queryKey: ['push-dataset-test-runs', projectId, dataset.id],
      });
    },
  });

  const latestRevision = revisions.data?.[0];
  const exactReady = selectionMode === 'PROFILE'
    || bindings.every(binding => selectedVersions[binding.evaluatorCode]);
  const canLaunch = labeledCount(dataset) > 0
    && Boolean(profilePublication.data)
    && bindings.length > 0
    && exactReady
    && !revisions.isError
    && !launch.isPending;
  return (
    <section className={styles.runsPanel} aria-labelledby="dataset-runs-heading">
      <div className={styles.runsHeading}>
        <div>
          <h2 id="dataset-runs-heading">Тестовые прогоны</h2>
          <p>Запустите опубликованный профиль на текущей версии датасета. Перед запуском система сохранит неизменяемый снимок разметки.</p>
        </div>
        <div className={styles.runActions}>
          <PushSelect
            aria-label="Профиль проверок"
            disabled={!profiles.data?.length}
            value={selectedProfileKey}
            onChange={(_, data) => {
              setSelectedProfileKey(data.value);
              setSelectedVersions({});
            }}
          >
            {!profiles.data?.length && (
              <option value="">
                {profiles.isError
                  ? 'Профили недоступны'
                  : profiles.isLoading
                    ? 'Загружаем профили…'
                    : 'Нет опубликованных профилей'}
              </option>
            )}
            {profiles.data?.map(profile => (
              <option
                key={`${profile.id}:${profile.version}`}
                value={`${profile.id}:${profile.version}`}
              >
                {profile.name} · v{profile.version}{profile.defaultProfile ? ' · по умолчанию' : ''}
              </option>
            ))}
          </PushSelect>
          <PushSelect
            aria-label="Способ выбора версий проверок"
            disabled={!profiles.data?.length || !selectedProfileKey}
            value={selectionMode}
            onChange={(_, data) => setSelectionMode(data.value as 'PROFILE' | 'EXACT')}
          >
            <option value="PROFILE">Опубликованный профиль</option>
            <option value="EXACT">Конкретные версии</option>
          </PushSelect>
          <PushButton
            appearance="primary"
            className={styles.primaryAction}
            disabled={!canLaunch}
            onClick={() => launch.mutate()}
          >
            {launch.isPending ? 'Запускаем…' : 'Запустить прогон'}
          </PushButton>
        </div>
      </div>

      {profiles.isLoading || profilePublication.isLoading || revisions.isLoading ? (
        <div className={styles.runMessage} role="status">Загружаем профиль и версии проверок…</div>
      ) : profiles.isError || profilePublication.isError || revisions.isError ? (
        <DatasetRetryBanner
          title="Не удалось подготовить запуск"
          message="Профиль или снимок разметки недоступен. Проверьте подключение и повторите загрузку."
          onRetry={() => {
            void profiles.refetch();
            void profilePublication.refetch();
            void revisions.refetch();
          }}
        />
      ) : !profiles.data?.length ? (
        <div className={styles.runMessage} role="status">
          Для запуска сначала опубликуйте профиль проверок.
        </div>
      ) : bindings.length === 0 ? (
        <div className={styles.runMessage} role="status">
          <span>В выбранном профиле нет проверок. Добавьте проверки и опубликуйте новую версию профиля.</span>
          <PushButton
            as="a"
            size="small"
            href={`/ai-agent-testing/push-quality/profiles?projectId=${encodeURIComponent(projectId)}`}
          >
            Открыть профили
          </PushButton>
        </div>
      ) : labeledCount(dataset) === 0 ? (
        <div className={styles.runMessage} role="status">Для запуска нужен хотя бы один размеченный пример.</div>
      ) : (
        <div className={styles.runMeta}>
          <span>{selectedProfile?.name} · v{selectedProfile?.version}</span>
          {!selectedProfile?.defaultProfile && <span>Профиль не по умолчанию</span>}
          <span>{formatRuCount(bindings.length, 'проверка', 'проверки', 'проверок')}</span>
          <span>{latestRevision?.datasetRevision === dataset.revision
            ? `Снимок разметки r${latestRevision.revisionNumber} готов`
            : 'Снимок разметки будет создан при запуске'}</span>
        </div>
      )}

      {selectionMode === 'EXACT' && (
        <section className={styles.versionPanel} aria-labelledby="dataset-version-selection-heading">
          <div className={styles.versionToolbar}>
            <div>
              <h3 id="dataset-version-selection-heading">Конкретные версии проверок</h3>
              <p>Версии из профиля уже выбраны. Загружаются только видимые строки.</p>
            </div>
            <SearchInput
              aria-label="Поиск проверок по коду"
              value={versionQuery}
              onChange={(value) => {
                setVersionQuery(value);
                setVisibleVersionCount(EXACT_VERSION_BATCH_SIZE);
              }}
              placeholder="Код проверки…"
              wrapperClassName={styles.versionSearch}
            />
          </div>
          {matchingBindings.length === 0 ? (
            <PushPageState
              className={styles.versionEmpty}
              kind="no-results"
              variant="compact"
              title="Проверка не найдена"
              description="Введите другой код или очистите поиск."
              actionLabel="Очистить поиск"
              onAction={() => setVersionQuery('')}
            />
          ) : (
            <>
              <div className={styles.versionGrid} aria-label="Версии проверок">
                {visibleBindings.map((binding, index) => {
                  const historyQuery = versionQueries[index];
                  const detail = historyQuery?.data?.resource;
                  const label = detail?.definition.label || binding.evaluatorCode;
                  return (
                    <div key={binding.evaluatorCode} className={styles.versionField}>
                      <PushField
                        label={label}
                        hint={detail ? binding.evaluatorCode : undefined}
                        validationState={historyQuery?.isError ? 'error' : 'none'}
                        validationMessage={historyQuery?.isError
                          ? 'Не удалось загрузить доступные версии.'
                          : undefined}
                      >
                        <PushSelect
                          aria-label={`Версия проверки ${label}`}
                          disabled={!detail}
                          value={selectedVersions[binding.evaluatorCode]
                            ?? binding.evaluatorVersionId}
                          onChange={(_, data) => setSelectedVersions(current => ({
                            ...current,
                            [binding.evaluatorCode]: data.value,
                          }))}
                        >
                          {detail ? detail.versions.map(version => (
                            <option key={version.versionId} value={version.versionId}>
                              v{version.version}{version.production ? ' · production' : ''}{version.current ? ' · последняя' : ''}
                            </option>
                          )) : (
                            <option value={binding.evaluatorVersionId}>
                              v{binding.evaluatorVersion} · {historyQuery?.isError ? 'недоступно' : 'загружаем…'}
                            </option>
                          )}
                        </PushSelect>
                      </PushField>
                      {historyQuery?.isError && (
                        <PushButton
                          size="small"
                          appearance="subtle"
                          onClick={() => void historyQuery.refetch()}
                        >
                          Повторить
                        </PushButton>
                      )}
                    </div>
                  );
                })}
              </div>
              <div className={styles.versionFooter}>
                <span aria-live="polite">
                  Показано {visibleBindings.length} из {matchingBindings.length}
                </span>
                <div className={styles.versionFooterActions}>
                  {visibleBindings.length < matchingBindings.length && (
                    <PushButton
                      size="small"
                      onClick={() => setVisibleVersionCount(current => (
                        current + EXACT_VERSION_BATCH_SIZE
                      ))}
                    >
                      Показать ещё {Math.min(
                        EXACT_VERSION_BATCH_SIZE,
                        matchingBindings.length - visibleBindings.length,
                      )}
                    </PushButton>
                  )}
                  {visibleVersionCount > EXACT_VERSION_BATCH_SIZE && (
                    <PushButton
                      size="small"
                      appearance="subtle"
                      onClick={() => setVisibleVersionCount(EXACT_VERSION_BATCH_SIZE)}
                    >
                      Свернуть
                    </PushButton>
                  )}
                </div>
              </div>
            </>
          )}
        </section>
      )}

      {(launch.error || retryRun.error) && (
        <PushFeedbackBanner intent="error" title="Прогон не запущен" className={styles.runFeedback}>
          {requestErrorMessage(
            launch.error ?? retryRun.error,
            'Не удалось запустить или повторить прогон. Повторите действие.',
          )}
        </PushFeedbackBanner>
      )}

      {runs.isError ? (
        <DatasetRetryBanner
          title="История прогонов недоступна"
          message="Не удалось загрузить прогоны этого датасета."
          onRetry={() => void runs.refetch()}
        />
      ) : runs.data?.length ? (
        <div className={styles.runLayout}>
          <ul className={styles.runList} aria-label="История тестовых прогонов">
            {runs.data.slice(0, 8).map(run => (
              <li key={run.id}>
                <PushButton
                  type="button"
                  appearance="transparent"
                  className={`${styles.runRow} ${selectedRunId === run.id ? styles.runRowSelected : ''}`}
                  aria-pressed={selectedRunId === run.id}
                  onClick={() => setSelectedRunId(run.id)}
                >
                  <PushStatusBadge
                    className={styles.runStatus}
                    tone={RUN_STATUS_TONES[run.status]}
                  >
                    {RUN_STATUS_LABELS[run.status]}
                  </PushStatusBadge>
                  <div className={styles.runRowCopy}>
                    <strong>{formatDateTime(run.createdAt)}</strong>
                    <span
                      title={`Обработано ${run.completedItemCount} из ${run.itemCount} · попытка ${run.attempt}`}
                    >
                      {run.completedItemCount} из {run.itemCount} · попытка {run.attempt}
                    </span>
                  </div>
                </PushButton>
              </li>
            ))}
          </ul>
          {selectedRun ? (
            <div className={styles.runDetail} aria-live="polite">
              <div className={styles.runDetailHeading}>
                <div>
                  <h3>Результат прогона</h3>
                  <p>{RUN_STATUS_LABELS[selectedRun.status]} · профиль v{selectedRun.profileVersion}</p>
                </div>
                {(selectedRun.status === 'FAILED' || selectedRun.status === 'PARTIAL') && (
                  <PushButton
                    size="small"
                    disabled={retryRun.isPending}
                    onClick={() => retryRun.mutate(selectedRun.id)}
                  >
                    {retryRun.isPending ? 'Повторяем…' : 'Повторить'}
                  </PushButton>
                )}
              </div>
              {selectedRun.failureCode && (
                <div className={styles.failureCode} role="alert">
                  <span>Код ошибки</span>
                  <code>{selectedRun.failureCode}</code>
                </div>
              )}
              {selectedRun.metrics && Object.entries(selectedRun.metrics.evaluators).length > 0 ? (
                <div className={styles.metricTable}>
                  <div className={styles.metricHeader}><span>Проверка</span><span>Точность</span><span>F1</span><span>Без решения</span></div>
                  {Object.entries(selectedRun.metrics.evaluators).map(([code, metric]) => (
                    <div key={code} className={styles.metricRow}>
                      <strong title={code}>{code}</strong>
                      <span>{formatPercent(metric.accuracy)}</span>
                      <span>{formatPercent(metric.f1)}</span>
                      <span>{metric.abstained}</span>
                    </div>
                  ))}
                </div>
              ) : (
                <p className={styles.runEmptyDetail}>Метрики появятся после завершения прогона.</p>
              )}
              {runItems.isLoading ? (
                <p className={styles.runEmptyDetail}>Загружаем примеры…</p>
              ) : runItems.isError ? (
                <DatasetRetryBanner
                  title="Примеры прогона недоступны"
                  message="Не удалось загрузить состояние примеров."
                  onRetry={() => void runItems.refetch()}
                />
              ) : runItems.data?.length ? (
                <ul className={styles.runItemList}>
                  {runItems.data.slice(0, 5).map((item) => {
                    const itemMetrics = Object.values(item.quality ?? {});
                    const metricLabel = item.detailsRedacted
                      ? 'Детали скрыты'
                      : itemMetrics.length
                        ? `${formatPercent(itemMetrics[0].exactDecisionAccuracy)} совпадений`
                        : item.status === 'COMPLETED'
                          ? 'Готово'
                          : item.status === 'FAILED' ? 'Ошибка' : 'В очереди';
                    return (
                      <li key={item.itemId}>
                        <span>{item.name}</span>
                        <strong>{metricLabel}</strong>
                      </li>
                    );
                  })}
                </ul>
              ) : selectedRun.itemCount > 0 ? (
                <p className={styles.runEmptyDetail}>Состояние примеров пока не сохранено.</p>
              ) : null}
            </div>
          ) : (
            <div className={styles.runEmptyDetail}>Выберите прогон, чтобы увидеть метрики и состояние примеров.</div>
          )}
        </div>
      ) : (
        <div className={styles.runEmptyDetail}>Прогонов пока нет. Первый запуск сохранит неизменяемый снимок текущей разметки.</div>
      )}
    </section>
  );
};

const DatasetWorkspace = ({
  dataset,
  projectId,
  query,
  onQueryChange,
  onOpenItem,
  hrefForItem,
  isRefreshing,
  onRefresh,
}: {
  dataset: PushDataset;
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onOpenItem: (item: PushDatasetItem) => void;
  hrefForItem: (item: PushDatasetItem) => string;
  isRefreshing: boolean;
  onRefresh: () => void;
}) => {
  const rows = useMemo(
    () => orderTableData({
      data: dataset.items.filter(item => matchesItem(item, query)),
      sortStates: [DEFAULT_DATASET_ITEM_SORT_STATE],
      getSortValue: item => item.title,
    }),
    [dataset.items, query],
  );
  const columns = useMemo<ColumnDef<PushDatasetItem>[]>(() => [
    {
      key: 'push',
      label: PUSH_QUALITY_COLUMN_LABELS.pushTitle,
      width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle,
      sortable: true,
      visible: true,
      order: 0,
      sortValue: item => item.title,
      render: item => (
        <PushQualityNavigationLink
          className={styles.cellLink}
          href={hrefForItem(item)}
          onNavigate={() => onOpenItem(item)}
        >
          <TableCellValue title={item.title}>{item.title}</TableCellValue>
        </PushQualityNavigationLink>
      ),
    },
    {
      key: 'description',
      label: PUSH_QUALITY_COLUMN_LABELS.pushText,
      width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushText,
      sortable: true,
      visible: true,
      order: 1,
      sortValue: item => item.description,
      renderValue: item => item.description || '—',
    },
    {
      key: 'verdict',
      label: 'Ожидаемый результат',
      width: '132px',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: item => item.oracleVisible ? item.expectedVerdict : '',
      render: item => (
        <PushStatusBadge
          className={styles.metadataBadge}
          tone={item.oracleVisible ? VERDICT_TONES[item.expectedVerdict] : 'neutral'}
        >
          {item.oracleVisible ? VERDICT_LABELS[item.expectedVerdict] : 'Скрыто'}
        </PushStatusBadge>
      ),
    },
    {
      key: 'context',
      label: 'Контекст',
      width: '164px',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: item => `${item.locale}-${item.platform}`,
      renderValue: item => `${item.locale} · ${PLATFORM_LABELS[item.platform]}`,
    },
    {
      key: 'labelStatus',
      label: 'Разметка',
      width: '112px',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: item => item.labelStatus,
      renderValue: item => LABEL_STATUS_LABELS[item.labelStatus],
    },
    {
      key: 'updatedAt',
      label: 'Обновлён',
      width: '132px',
      sortable: true,
      visible: true,
      order: 5,
      sortValue: item => item.updatedAt,
      renderValue: item => formatDate(item.updatedAt),
    },
  ], [hrefForItem, onOpenItem]);

  return (
    <div className={styles.datasetWorkspace}>
      <div className={styles.datasetOverview}>
        <section className={styles.summary} aria-label="Сводка датасета">
          <div><span>Назначение</span><strong>{PURPOSE_LABELS[dataset.purpose]}</strong></div>
          <div><span>Ревизия</span><strong>r{dataset.revision}</strong></div>
          <div><span>Примеры</span><strong>{dataset.itemCount}</strong></div>
          <div><span>Размечено</span><strong>{labeledCount(dataset)}</strong></div>
        </section>
        <DatasetRunsPanel dataset={dataset} projectId={projectId} />
      </div>
      <section
        className={`${styles.examplesSection} table-section-shell`}
        data-table-section="true"
        aria-labelledby="dataset-examples-heading"
        aria-busy={isRefreshing || undefined}
      >
        <div className={styles.examplesHeading}>
          <h2 id="dataset-examples-heading">Примеры</h2>
          <p>{dataset.description || 'Размеченные push-сообщения этого набора.'}</p>
        </div>
        <PushDataTable
          ariaLabel="Примеры датасета"
          tableId={`push-dataset-items-mvp-${projectId}-${dataset.id}`}
          className={styles.examplesTableFrame}
          contained
          data={rows}
          defaultSortState={DEFAULT_DATASET_ITEM_SORT_STATE}
          defaultColumns={columns}
          configurable
          pagination={{ initialPageSize: 10 }}
          responsiveCards
          getItemId={item => item.id}
          onRowClick={onOpenItem}
          toolbar={{
            className: styles.examplesToolbar,
            layout: 'table',
            left: (
              <SearchInput
                aria-label="Поиск примеров"
                value={query}
                onChange={onQueryChange}
                placeholder="Текст, локаль или тег…"
                wrapperClassName={styles.examplesSearch}
              />
            ),
            right: (
              <TableToolbarButton
                type="button"
                icon={isRefreshing
                  ? <PushSpinner size="tiny" />
                  : <RefreshCw size={16} aria-hidden="true" />}
                tooltip="Обновить примеры"
                aria-label="Обновить примеры"
                disabled={isRefreshing}
                onClick={onRefresh}
              />
            ),
          }}
          renderEmptyState={() => (
            <PushPageState
              className={styles.examplesEmptyState}
              kind={query ? 'no-results' : 'empty'}
              variant="compact"
              title={query ? 'Ничего не найдено' : 'В датасете пока нет примеров'}
              description={query
                ? 'Измените запрос или очистите поиск.'
                : 'Добавьте первое push-сообщение и ожидаемый результат проверки.'}
            />
          )}
        />
      </section>
    </div>
  );
};

const ExpectedOutput = ({ item }: { item: PushDatasetItem }) => {
  if (!item.oracleVisible) {
    return (
      <div className={styles.expectationNotice}>
        <strong>Эталонный результат скрыт</strong>
        <p>Для контрольного набора эталон хранится на сервере и используется только при сравнении результатов.</p>
      </div>
    );
  }

  if (item.evaluatorExpectations.length === 0) {
    return (
      <>
        <div className={styles.expectedOutput}>
          <h3>Ожидаемый результат проверки</h3>
          <dl className={styles.outputGrid}>
            <div><dt>Решение <code>decision</code></dt><dd>{decisionLabel(item.expectedVerdict)}</dd></div>
            <div><dt>Оценка <code>score</code></dt><dd>Не проверяется</dd></div>
            <div><dt>Коды нарушений <code>findingCodes</code></dt><dd>Не проверяются</dd></div>
          </dl>
        </div>
        <div className={styles.expectationNotice}>
          <strong>Задано только общее решение</strong>
          <p>Проверку и её версию выбирают при запуске. Для этого примера система сравнит только общий результат; оценка и коды нарушений не проверяются.</p>
        </div>
      </>
    );
  }

  return (
    <div className={styles.expectedOutput}>
      <h3>Ожидаемые результаты по проверкам</h3>
      <div className={styles.expectationList}>
        {item.evaluatorExpectations.map(expectation => (
          <section key={expectation.code} className={styles.expectationItem} aria-label={expectation.code}>
            <strong><code>{expectation.code}</code></strong>
            <dl className={styles.outputGrid}>
              <div><dt>Решение <code>decision</code></dt><dd>{decisionLabel(expectation.decision)}</dd></div>
              <div><dt>Оценка <code>score</code></dt><dd>{scoreRangeLabel(expectation.minimumScore, expectation.maximumScore)}</dd></div>
              <div>
                <dt>Коды нарушений <code>findingCodes</code></dt>
                <dd>{expectation.findingCodes.length ? expectation.findingCodes.join(', ') : 'Не проверяются'}</dd>
              </div>
            </dl>
          </section>
        ))}
      </div>
    </div>
  );
};

const ItemDetail = ({ dataset, item }: {
  dataset: PushDataset;
  item: PushDatasetItem;
}) => (
  <div className={styles.detailGrid}>
    <section className={styles.detailSection} aria-labelledby="dataset-item-input-heading">
      <div className={styles.detailHeading}>
        <div>
          <h2 id="dataset-item-input-heading">Что отправится в проверку</h2>
          <p>Данные, которые получит выбранная проверка во время прогона.</p>
        </div>
      </div>
      <div className={styles.contextBlock}>
        <h3>Что проверяем</h3>
        <p>Текст push-сообщения.</p>
        <div className={styles.payloadFields}>
          <div className={styles.payloadField}>
            <code>push_title</code>
            <p>{item.title}</p>
          </div>
          <div className={styles.payloadField}>
            <code>push_text</code>
            <p>{item.description}</p>
          </div>
        </div>
      </div>
      <div className={styles.contextBlock}>
        <h3>Контекст персонализации</h3>
        {item.insightTitle && item.insightDescription ? (
          <div className={styles.payloadFields}>
            <div className={styles.payloadField}>
              <code>insight_title</code>
              <p>{item.insightTitle}</p>
            </div>
            <div className={styles.payloadField}>
              <code>insight_description</code>
              <p>{item.insightDescription}</p>
            </div>
          </div>
        ) : (
          <p>Инсайт не задан. Проверки, которым он нужен, вернут «не применимо» без обращения к языковой модели.</p>
        )}
      </div>
      <div className={`${styles.payloadField} ${styles.payloadMeta}`}>
        <code>id</code>
        <p>
          {item.userId
            ? item.userId
            : item.subjectGroupKey
              ? `Синтетическая тестовая группа «${item.subjectGroupKey}»`
              : 'Не указан'}
          <span>
            Значение используется для группировки и показывается без маскирования.
            Отдельно языковой модели оно не передаётся.
          </span>
        </p>
      </div>
      <div className={styles.contextBlock}>
        <h3>Контекст датасета</h3>
        <p>Эти поля помогают воспроизводить сценарий и не являются персональными данными.</p>
        <dl className={styles.definitionGrid}>
          <div><dt>Локаль</dt><dd>{item.locale}</dd></div>
          <div><dt>Платформа</dt><dd>{PLATFORM_LABELS[item.platform]}</dd></div>
          <div><dt>Кампания</dt><dd>{CAMPAIGN_LABELS[item.campaignType]}</dd></div>
          <div><dt>Датасет</dt><dd>{dataset.name}</dd></div>
        </dl>
      </div>
    </section>
    <section className={styles.detailSection} aria-labelledby="dataset-item-oracle-heading">
      <div className={styles.oracleHeadline}>
        <div>
          <h2 id="dataset-item-oracle-heading">Что считается правильным</h2>
          <p>Эталон, с которым система сравнит результат проверки.</p>
        </div>
        <PushStatusBadge
          className={styles.metadataBadge}
          tone={item.oracleVisible ? VERDICT_TONES[item.expectedVerdict] : 'neutral'}
        >
          {item.oracleVisible ? VERDICT_LABELS[item.expectedVerdict] : 'Скрыто'}
        </PushStatusBadge>
      </div>
      <div className={styles.oracleBoundary} role="note">
        <strong>Не передаётся языковой модели</strong>
        <span>Система сравнит эталон с ответом после выполнения проверки.</span>
      </div>
      <ExpectedOutput item={item} />
      <dl className={styles.detailMeta}>
        <div><dt>Статус разметки</dt><dd>{LABEL_STATUS_LABELS[item.labelStatus]}</dd></div>
        <div><dt>Обновлён</dt><dd>{formatDate(item.updatedAt)}</dd></div>
      </dl>
      {item.tags.length > 0 && (
        <div className={styles.tags} aria-label="Теги">
          {item.tags.map(tag => <span key={tag}>#{tag}</span>)}
        </div>
      )}
    </section>
  </div>
);

export const PushDatasetsPage: React.FC = () => {
  const { navigate, pathname, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [query, setQuery] = useState('');
  const [showCreate, setShowCreate] = useState(false);
  const [editingDataset, setEditingDataset] = useState<PushDatasetSummary | null>(null);
  const createPanelId = useId();
  const createTriggerRef = useRef<HTMLButtonElement>(null);
  const restoreCreateFocusRef = useRef(false);
  const route = useMemo(() => matchPushDatasetRoute(pathname), [pathname]);
  const routeDatasetId = route?.kind === 'dataset' || route?.kind === 'item'
    ? route.datasetId
    : '';

  const closeCreatePanel = useCallback(() => {
    restoreCreateFocusRef.current = true;
    setShowCreate(false);
    setEditingDataset(null);
  }, []);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const datasets = useQuery({
    queryKey: pushQualityKeys.datasets(projectId),
    queryFn: () => listPushDatasetsMvp(projectId),
    enabled: Boolean(projectId && route?.kind === 'catalog'),
    ...pushIdentityQuery,
  });
  const datasetDetails = useQuery({
    queryKey: pushQualityKeys.dataset(projectId, routeDatasetId),
    queryFn: () => getPushDatasetMvp(projectId, routeDatasetId),
    enabled: Boolean(projectId && routeDatasetId),
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      const suffix = pathname.slice('/ai-agent-testing/push-quality/datasets'.length);
      replace(`${pushDatasetCatalogHref(next).split('?')[0]}${suffix}?projectId=${encodeURIComponent(next)}`);
    }
  }, [
    pathname,
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    setQuery('');
    setShowCreate(false);
    setEditingDataset(null);
  }, [pathname]);

  useEffect(() => {
    if (showCreate || editingDataset || !restoreCreateFocusRef.current) return;
    restoreCreateFocusRef.current = false;
    createTriggerRef.current?.focus({ preventScroll: true });
  }, [editingDataset, showCreate]);

  const currentDataset = routeDatasetId ? datasetDetails.data ?? null : null;
  const currentItem = route?.kind === 'item'
    ? currentDataset?.items.find(item => item.id === route.itemId) ?? null
    : null;

  const createDataset = useMutation({
    mutationFn: (input: Parameters<typeof createPushDatasetMvp>[1]) => (
      createPushDatasetMvp(projectId, input)
    ),
    onSuccess: (created) => {
      queryClient.setQueryData<PushDatasetSummary[]>(
        pushQualityKeys.datasets(projectId),
        current => [
          toDatasetSummary(created),
          ...(current ?? []).filter(dataset => dataset.id !== created.id),
        ],
      );
      queryClient.setQueryData(
        pushQualityKeys.dataset(projectId, created.id),
        created,
      );
      setShowCreate(false);
      navigate(pushDatasetHref(projectId, created.id));
    },
  });
  const updateDatasetMutation = useMutation({
    mutationFn: ({
      dataset,
      input,
    }: {
      dataset: PushDatasetSummary;
      input: Parameters<typeof updatePushDatasetMvp>[3];
    }) => updatePushDatasetMvp(
      projectId,
      dataset.id,
      dataset.revision,
      input,
    ),
    onSuccess: (updated) => {
      queryClient.setQueryData<PushDatasetSummary[]>(
        pushQualityKeys.datasets(projectId),
        current => current?.map(dataset => (
          dataset.id === updated.id ? updated : dataset
        )),
      );
      queryClient.setQueryData<PushDataset | null>(
        pushQualityKeys.dataset(projectId, updated.id),
        current => current ? { ...current, ...updated } : current,
      );
      restoreCreateFocusRef.current = true;
      setEditingDataset(null);
      setShowCreate(false);
    },
  });
  const deleteDatasetMutation = useMutation({
    mutationFn: (dataset: PushDatasetSummary) => deletePushDatasetMvp(
      projectId,
      dataset.id,
      dataset.revision,
    ),
    onSuccess: (_result, deleted) => {
      queryClient.setQueryData<PushDatasetSummary[]>(
        pushQualityKeys.datasets(projectId),
        current => current?.filter(dataset => dataset.id !== deleted.id),
      );
      queryClient.removeQueries({
        queryKey: pushQualityKeys.dataset(projectId, deleted.id),
      });
    },
  });
  const createItem = useMutation({
    mutationFn: (input: Parameters<typeof createPushDatasetItemMvp>[2]) => {
      if (!currentDataset) throw new Error('Датасет не найден');
      return createPushDatasetItemMvp(projectId, currentDataset.id, input);
    },
    onSuccess: (created) => {
      const isLabeled = created.labelStatus !== 'UNLABELED';
      queryClient.setQueryData<PushDataset | null>(
        pushQualityKeys.dataset(projectId, created.datasetId),
        current => current ? {
          ...current,
          revision: current.revision + 1,
          updatedAt: created.updatedAt,
          itemCount: current.itemCount + 1,
          labeledItemCount: current.labeledItemCount + Number(isLabeled),
          items: [created, ...current.items.filter(item => item.id !== created.id)],
        } : current,
      );
      queryClient.setQueryData<PushDatasetSummary[]>(
        pushQualityKeys.datasets(projectId),
        current => current?.map(dataset => dataset.id === created.datasetId ? {
          ...dataset,
          revision: dataset.revision + 1,
          updatedAt: created.updatedAt,
          itemCount: dataset.itemCount + 1,
          labeledItemCount: dataset.labeledItemCount + Number(isLabeled),
        } : dataset),
      );
      setShowCreate(false);
      navigate(pushDatasetItemHref(projectId, created.datasetId, created.id));
    },
  });

  const changeProject = useCallback((next: string) => {
    setProjectId(next);
    setStoredProjectId(next || null);
    navigate(pushDatasetCatalogHref(next));
  }, [navigate, setStoredProjectId]);
  const openDataset = useCallback((dataset: PushDatasetSummary) => {
    navigate(pushDatasetHref(projectId, dataset.id));
  }, [navigate, projectId]);
  const openDatasetCreatePanel = useCallback(() => {
    createDataset.reset();
    updateDatasetMutation.reset();
    setEditingDataset(null);
    setShowCreate(true);
  }, [createDataset, updateDatasetMutation]);
  const editDataset = useCallback((dataset: PushDatasetSummary) => {
    createDataset.reset();
    updateDatasetMutation.reset();
    setShowCreate(false);
    setEditingDataset(dataset);
  }, [createDataset, updateDatasetMutation]);
  const deleteDataset = useCallback(async (dataset: PushDatasetSummary) => {
    deleteDatasetMutation.reset();
    const confirmed = await confirmAction({
      title: `Удалить датасет «${dataset.name}»?`,
      message: 'Датасет и его примеры станут недоступны в каталоге. '
        + 'Это действие нельзя отменить через интерфейс.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    });
    if (!confirmed) return;
    try {
      await deleteDatasetMutation.mutateAsync(dataset);
    } catch {
      // Ошибка остаётся в mutation state и показывается рядом с каталогом.
    }
  }, [deleteDatasetMutation]);
  const hrefForDataset = useCallback((dataset: PushDatasetSummary) => (
    pushDatasetHref(projectId, dataset.id)
  ), [projectId]);
  const openItem = useCallback((item: PushDatasetItem) => {
    if (!currentDataset) return;
    navigate(pushDatasetItemHref(projectId, currentDataset.id, item.id));
  }, [currentDataset, navigate, projectId]);
  const hrefForItem = useCallback((item: PushDatasetItem) => (
    currentDataset
      ? pushDatasetItemHref(projectId, currentDataset.id, item.id)
      : '#'
  ), [currentDataset, projectId]);

  const pageTitle = route?.kind === 'item'
    ? currentItem?.title ?? 'Пример датасета'
    : route?.kind === 'dataset'
      ? currentDataset?.name ?? 'Датасет'
      : 'Датасеты';
  const createError = createErrorMessage(
    editingDataset
      ? updateDatasetMutation.error
      : createDataset.error ?? createItem.error,
  );
  const deleteError = createErrorMessage(deleteDatasetMutation.error);
  const invalidRoute = route === null;

  const actions = route?.kind === 'catalog' ? (
    <>
      <PushButton
        as="a"
        appearance="secondary"
        icon={<ShieldCheck />}
        disabled={!projectId}
        href={`/ai-agent-testing/push-quality/datasets/golden?projectId=${encodeURIComponent(projectId)}`}
      >
        Golden-набор
      </PushButton>
      <PushButton
        ref={createTriggerRef}
        appearance="primary"
        className={styles.primaryAction}
        icon={<Plus />}
        disabled={!projectId}
        aria-controls={showCreate ? createPanelId : undefined}
        aria-expanded={showCreate}
        onClick={() => {
          if (showCreate && !editingDataset) {
            closeCreatePanel();
            return;
          }
          openDatasetCreatePanel();
        }}
      >
        Новый датасет
      </PushButton>
    </>
  ) : route?.kind === 'dataset' && currentDataset ? (
    <PushButton
      ref={createTriggerRef}
      appearance="primary"
      className={styles.primaryAction}
      icon={<Plus />}
      aria-controls={showCreate ? createPanelId : undefined}
      aria-expanded={showCreate}
      onClick={() => {
        createItem.reset();
        setShowCreate(value => !value);
      }}
    >
      Добавить пример
    </PushButton>
  ) : undefined;

  return (
    <PushQualitySectionShell
      activeSection="datasets"
      projectId={projectId}
      onProjectChange={changeProject}
      title={pageTitle}
      actions={actions}
      navigationActions={route?.kind === 'item' && currentDataset ? (
        <PushButton
          as="a"
          appearance="subtle"
          icon={<ArrowLeft />}
          href={pushDatasetHref(projectId, currentDataset.id)}
        >
          К примерам
        </PushButton>
      ) : undefined}
      breadcrumbFileName={route?.kind === 'item' ? currentDataset?.name : undefined}
      breadcrumbFileHref={route?.kind === 'item' && currentDataset
        ? pushDatasetHref(projectId, currentDataset.id)
        : undefined}
    >
      <main className={`${styles.workspace} ${
        route?.kind === 'catalog' || route?.kind === 'dataset'
          ? styles.tablePageWorkspace
          : ''
      } ${route?.kind === 'catalog' ? styles.catalogPageWorkspace : ''}`}>
        <DatasetMvpNotice />
        {(showCreate || editingDataset) && route?.kind === 'catalog' && (
          <DatasetCreatePanel
            key={editingDataset?.id ?? 'new-dataset'}
            panelId={createPanelId}
            busy={editingDataset
              ? updateDatasetMutation.isPending
              : createDataset.isPending}
            dataset={editingDataset}
            error={createError}
            onCancel={closeCreatePanel}
            onCreate={input => {
              if (editingDataset) {
                updateDatasetMutation.mutate({
                  dataset: editingDataset,
                  input: {
                    name: input.name,
                    description: input.description,
                  },
                });
                return;
              }
              createDataset.mutate(input);
            }}
          />
        )}
        {showCreate && route?.kind === 'dataset' && currentDataset && (
          <ItemCreatePanel
            panelId={createPanelId}
            busy={createItem.isPending}
            error={createError}
            onCancel={closeCreatePanel}
            onCreate={input => createItem.mutate(input)}
          />
        )}
        {route?.kind === 'catalog' && deleteError && (
          <PushFeedbackBanner intent="error" title="Не удалось удалить датасет">
            {deleteError}
          </PushFeedbackBanner>
        )}
        {projects.isLoading ? (
          <div className={styles.asyncState} role="status">Загружаем проекты…</div>
        ) : projects.isError ? (
          <div className={styles.asyncState} role="alert">
            Не удалось загрузить проекты. <PushButton size="small" onClick={() => void projects.refetch()}>Повторить</PushButton>
          </div>
        ) : !projectId ? (
          <PushPageState
            className={styles.emptyState}
            kind="empty"
            variant="compact"
            title="Выберите проект"
            description="Датасеты создаются отдельно для каждого проекта."
          />
        ) : invalidRoute ? (
          <PushPageState
            className={styles.emptyState}
            kind="empty"
            variant="compact"
            title="Некорректная ссылка"
            description="Откройте каталог датасетов и выберите нужный набор."
          />
        ) : route.kind === 'catalog' ? (
          <PushAsyncState
            resource={datasets}
            label="датасеты проекта"
            className={`${styles.resourceState} ${styles.catalogResourceState}`}
          >
            {(loaded) => (
              <Catalog
                datasets={loaded}
                projectId={projectId}
                query={query}
                onQueryChange={setQuery}
                onCreate={openDatasetCreatePanel}
                onOpen={openDataset}
                onEdit={editDataset}
                onDelete={dataset => void deleteDataset(dataset)}
                hrefForDataset={hrefForDataset}
                isRefreshing={datasets.isFetching}
                onRefresh={() => void datasets.refetch()}
                processingDatasetId={deleteDatasetMutation.isPending
                  ? deleteDatasetMutation.variables?.id
                  : undefined}
              />
            )}
          </PushAsyncState>
        ) : (
          <PushAsyncState resource={datasetDetails} label="датасет" className={styles.resourceState}>
            {(loaded) => !loaded ? (
              <PushPageState
                className={styles.emptyState}
                kind="empty"
                variant="compact"
                title="Датасет не найден"
                description="Вернитесь к каталогу датасетов и выберите другой набор."
              />
            ) : route.kind === 'dataset' ? (
              <DatasetWorkspace
                dataset={loaded}
                projectId={projectId}
                query={query}
                onQueryChange={setQuery}
                onOpenItem={openItem}
                hrefForItem={hrefForItem}
                isRefreshing={datasetDetails.isFetching}
                onRefresh={() => void datasetDetails.refetch()}
              />
            ) : currentItem ? (
              <ItemDetail dataset={loaded} item={currentItem} />
            ) : (
              <PushPageState
                className={styles.emptyState}
                kind="empty"
                variant="compact"
                title="Пример не найден"
                description="Вернитесь к списку примеров и выберите другой."
              />
            )}
          </PushAsyncState>
        )}
      </main>
    </PushQualitySectionShell>
  );
};

export default PushDatasetsPage;
