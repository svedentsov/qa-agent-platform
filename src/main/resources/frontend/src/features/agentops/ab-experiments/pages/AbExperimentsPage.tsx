import React, { useMemo, useState } from 'react';
import {
  ArrowLeft,
  BadgeCheck,
  CalendarDays,
  CheckCircle2,
  ChevronRight,
  CircleDot,
  Code2,
  PlayCircle,
  PlusCircle,
  RefreshCw,
  Search,
  Settings2,
  StopCircle,
  X,
} from 'lucide-react';
import toast from 'react-hot-toast';
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { useRouter } from '../../../../hooks/useRouter';
import { useUserStore } from '../../../../state/useUserStore';
import {
  useCreateAbExperiment,
  useAbExperimentDetails,
  useAbExperiments,
  useCancelAbRun,
  useLaunchAbRun,
  usePromoteAbVariant,
} from '../hooks/useAbExperimentQueries';
import {
  AbExperimentCreateRequest,
  AbExperimentDetailsResponse,
  AbMetricComparisonRow,
  AbPromptDiff,
  AbRunProgress,
  AbVariantPane,
} from '../types';
import styles from '../styles/AbExperimentsPage.module.css';

const STATUS_LABELS: Record<string, string> = {
  COMPLETED: 'Завершён',
  RUNNING: 'В работе',
  PROMOTED: 'Вариант основной',
  DRAFT: 'Черновик',
  CANCELLED: 'Отменён',
  FAILED: 'Ошибка',
  NO_RUN: 'Нет запуска',
};

const PRIORITY_LABELS: Record<string, string> = {
  HIGH: 'Высокий',
  MEDIUM: 'Средний',
  LOW: 'Низкий',
};

const DASH = '—';

type CreateFormState = {
  code: string;
  name: string;
  description: string;
  scenarioName: string;
  environment: string;
  packageCode: string;
  agentName: string;
  agentLevel: string;
  language: string;
  modelName: string;
  temperature: string;
  ownerName: string;
  baselineLabel: string;
  baselineVersionLabel: string;
  baselinePromptContent: string;
  variantLabel: string;
  variantVersionLabel: string;
  variantPromptContent: string;
};

const initialCreateForm: CreateFormState = {
  code: '',
  name: '',
  description: '',
  scenarioName: '',
  environment: '',
  packageCode: '',
  agentName: '',
  agentLevel: '',
  language: '',
  modelName: '',
  temperature: '',
  ownerName: '',
  baselineLabel: '',
  baselineVersionLabel: '',
  baselinePromptContent: '',
  variantLabel: '',
  variantVersionLabel: '',
  variantPromptContent: '',
};

const optionalText = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed ? trimmed : undefined;
};

const errorText = (error: unknown, fallback: string): string => {
  const responseMessage = (error as { responseBody?: { message?: unknown } })?.responseBody?.message;
  if (typeof responseMessage === 'string' && responseMessage.trim()) {
    return responseMessage.trim();
  }
  if (error instanceof Error && error.message.trim()) {
    return error.message.trim();
  }
  return fallback;
};

const userIdentity = (user?: { email?: string; name?: string; id?: string } | null): string | undefined =>
  optionalText(user?.email ?? '') ?? optionalText(user?.name ?? '') ?? optionalText(user?.id ?? '');

const formatNumber = (value?: number | null, digits = 3): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return DASH;
  }
  return Number(value).toFixed(digits).replace(/\.?0+$/, '');
};

const formatMetricValue = (row: AbMetricComparisonRow, value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return DASH;
  }
  if (row.unit === 'мс') {
    return `${formatNumber(value, 0)} мс`;
  }
  if (row.unit === '$') {
    return `$${formatNumber(value, 3)}`;
  }
  if (row.unit === '%') {
    return `${formatNumber(Math.abs(value) <= 1 ? value * 100 : value, 1)}%`;
  }
  return formatNumber(value, value >= 10 ? 1 : 3);
};

const formatDelta = (row: AbMetricComparisonRow): string => {
  const value = row.deltaValue;
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return DASH;
  }
  const sign = value > 0 ? '+' : '';
  if (row.unit === 'мс') {
    return `${sign}${formatNumber(value, 0)} мс`;
  }
  if (row.unit === '$') {
    return `${sign}$${formatNumber(value, 3)}`;
  }
  return `${sign}${formatNumber(value, Math.abs(value) >= 10 ? 1 : 3)}`;
};

const formatPercent = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return DASH;
  }
  return `${value > 0 ? '+' : ''}${formatNumber(value, 2)}%`;
};

const formatDate = (value?: string | null): string => {
  if (!value) {
    return DASH;
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short', year: 'numeric' }).format(date);
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return DASH;
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const statusLabel = (status?: string | null): string => {
  const normalized = (status ?? '').toUpperCase();
  return STATUS_LABELS[normalized] ?? status ?? DASH;
};

const cssTone = (value?: string | null): string => {
  const normalized = (value ?? '').toLowerCase();
  if (normalized.includes('positive') || normalized.includes('completed') || normalized.includes('promoted')) {
    return styles.positive;
  }
  if (normalized.includes('warning') || normalized.includes('running') || normalized.includes('draft')) {
    return styles.warning;
  }
  if (normalized.includes('negative') || normalized.includes('failed') || normalized.includes('cancelled')) {
    return styles.negative;
  }
  return styles.neutral;
};

const variantByRole = (variants: AbVariantPane[], role: string): AbVariantPane | undefined =>
  variants.find((variant) => variant.role.toUpperCase() === role);

const displayVariantLabel = (label?: string | null, role?: string | null): string => {
  const normalizedLabel = (label ?? '').trim().toLowerCase();
  if (normalizedLabel === 'baseline') {
    return 'Базовая версия';
  }
  if (normalizedLabel === 'variant') {
    return 'Вариант';
  }
  if (label?.trim()) {
    return label.trim();
  }
  if (role?.toUpperCase() === 'BASELINE') {
    return 'Базовая версия';
  }
  if (role?.toUpperCase() === 'VARIANT') {
    return 'Вариант';
  }
  return DASH;
};

const codeLines = (content: string): string[] => content.split(/\r?\n/);

const AbExperimentsList: React.FC = () => {
  const { navigate } = useRouter();
  const currentUser = useUserStore((state) => state.user);
  const { data, isLoading, isError, error } = useAbExperiments({ limit: 50 });
  const createExperiment = useCreateAbExperiment();
  const [isCreateOpen, setCreateOpen] = useState(false);
  const [createForm, setCreateForm] = useState<CreateFormState>(initialCreateForm);
  const [createError, setCreateError] = useState<string | null>(null);
  const listError = isError ? errorText(error, 'Не удалось загрузить список экспериментов.') : null;

  const updateCreateField = (field: keyof CreateFormState) => (
    event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>
  ) => {
    const { value } = event.currentTarget;
    setCreateError(null);
    setCreateForm((current) => ({ ...current, [field]: value }));
  };

  const closeCreateDialog = () => {
    if (createExperiment.isPending) {
      return;
    }
    setCreateOpen(false);
    setCreateError(null);
  };

  const handleCreateSubmit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const temperatureText = createForm.temperature.trim().replace(',', '.');
    const temperature = temperatureText ? Number(temperatureText) : undefined;
    if (!createForm.name.trim()) {
      setCreateError('Укажите название эксперимента.');
      return;
    }
    if (!createForm.baselinePromptContent.trim()) {
      setCreateError('Добавьте промпт базовой версии.');
      return;
    }
    if (!createForm.variantPromptContent.trim()) {
      setCreateError('Добавьте промпт варианта.');
      return;
    }
    if (temperatureText && Number.isNaN(temperature)) {
      setCreateError('Температура должна быть числом.');
      return;
    }

    const payload: AbExperimentCreateRequest = {
      code: optionalText(createForm.code),
      name: createForm.name.trim(),
      description: optionalText(createForm.description),
      experimentType: 'PROMPT',
      scenarioName: optionalText(createForm.scenarioName),
      environment: optionalText(createForm.environment),
      packageCode: optionalText(createForm.packageCode),
      agentName: optionalText(createForm.agentName),
      agentLevel: optionalText(createForm.agentLevel),
      language: optionalText(createForm.language),
      modelName: optionalText(createForm.modelName),
      temperature,
      ownerName: optionalText(createForm.ownerName),
      baselineLabel: optionalText(createForm.baselineLabel),
      baselineVersionLabel: optionalText(createForm.baselineVersionLabel),
      baselinePromptContent: createForm.baselinePromptContent.trim(),
      variantLabel: optionalText(createForm.variantLabel),
      variantVersionLabel: optionalText(createForm.variantVersionLabel),
      variantPromptContent: createForm.variantPromptContent.trim(),
      createdBy: userIdentity(currentUser),
    };

    try {
      const created = await createExperiment.mutateAsync(payload);
      toast.success('A/B-эксперимент создан');
      setCreateForm(initialCreateForm);
      setCreateOpen(false);
      navigate(`/agentops/ab-experiments/${created.header.id}`);
    } catch (submitError) {
      setCreateError(errorText(submitError, 'Не удалось создать A/B-эксперимент.'));
    }
  };

  return (
    <main className={styles.listPage}>
      <header className={styles.listHeader}>
        <div>
          <p className={styles.eyebrow}>AgentOps</p>
          <h1>A/B-эксперименты</h1>
          <p>Сравнение базовой и экспериментальной версий промптов, метрик качества, проблемных кейсов и решений по продвижению.</p>
        </div>
        <button type="button" className={styles.listCreateButton} onClick={() => setCreateOpen(true)}>
          <PlusCircle size={18} />
          Создать эксперимент
        </button>
      </header>

      <section className={styles.listPanel}>
        <div className={styles.listPanelHeader}>
          <div className={styles.searchBox}>
            <Search size={16} />
            <span>Все эксперименты</span>
          </div>
          <span className={styles.countBadge}>{data?.total ?? 0}</span>
        </div>
        {isLoading ? <div className={styles.emptyState}>Загрузка A/B-экспериментов...</div> : null}
        {listError ? <div className={styles.emptyState}>{listError}</div> : null}
        {!isLoading && !isError && !data?.items.length ? (
          <div className={styles.emptyState}>Пока нет A/B-экспериментов.</div>
        ) : null}
        {data?.items.length ? (
          <div className={styles.listTable}>
            <div className={styles.listHead}>
              <span>Эксперимент</span>
              <span>Статус</span>
              <span>Период</span>
              <span>Уверенность</span>
              <span />
            </div>
            {data.items.map((item) => (
              <button
                type="button"
                key={item.id}
                className={styles.listRow}
                onClick={() => navigate(`/agentops/ab-experiments/${item.id}`)}
              >
                <span>
                  <strong>{item.name}</strong>
                  <small>{item.description ?? item.code}</small>
                </span>
                <span className={`${styles.statusPill} ${cssTone(item.status)}`}>{statusLabel(item.status)}</span>
                <span>{formatDate(item.periodStart)} - {formatDate(item.periodEnd)}</span>
                <span>{formatPercent(item.confidence)}</span>
                <ChevronRight size={18} />
              </button>
            ))}
          </div>
        ) : null}
      </section>

      {isCreateOpen ? (
        <div className={styles.modalBackdrop} role="presentation">
          <form className={styles.createDialog} onSubmit={handleCreateSubmit} aria-labelledby="ab-create-title" aria-modal="true" role="dialog">
            <div className={styles.createDialogHeader}>
              <div>
                <p className={styles.eyebrow}>Новый A/B</p>
                <h2 id="ab-create-title">Создать эксперимент</h2>
              </div>
              <button type="button" className={styles.iconOnlyButton} onClick={closeCreateDialog} title="Закрыть">
                <X size={17} />
              </button>
            </div>

            <div className={styles.createFormGrid}>
              <label>
                <span>Название</span>
                <input value={createForm.name} onChange={updateCreateField('name')} required />
              </label>
              <label>
                <span>Код</span>
                <input value={createForm.code} onChange={updateCreateField('code')} placeholder="Если пусто, будет создан из названия" />
              </label>
              <label className={styles.wideField}>
                <span>Описание</span>
                <input value={createForm.description} onChange={updateCreateField('description')} />
              </label>
              <label>
                <span>Сценарий</span>
                <input value={createForm.scenarioName} onChange={updateCreateField('scenarioName')} />
              </label>
              <label>
                <span>Пакет сценариев</span>
                <input value={createForm.packageCode} onChange={updateCreateField('packageCode')} />
              </label>
              <label>
                <span>Агент</span>
                <input value={createForm.agentName} onChange={updateCreateField('agentName')} />
              </label>
              <label>
                <span>Уровень</span>
                <input value={createForm.agentLevel} onChange={updateCreateField('agentLevel')} />
              </label>
              <label>
                <span>Среда</span>
                <input value={createForm.environment} onChange={updateCreateField('environment')} />
              </label>
              <label>
                <span>Язык</span>
                <input value={createForm.language} onChange={updateCreateField('language')} />
              </label>
              <label>
                <span>Модель</span>
                <input value={createForm.modelName} onChange={updateCreateField('modelName')} />
              </label>
              <label>
                <span>Температура</span>
                <input value={createForm.temperature} onChange={updateCreateField('temperature')} inputMode="decimal" />
              </label>
              <label>
                <span>Владелец</span>
                <input value={createForm.ownerName} onChange={updateCreateField('ownerName')} />
              </label>
            </div>

            <div className={styles.promptCreateGrid}>
              <section>
                <div className={styles.promptCreateHeader}>
                  <strong>Базовая версия</strong>
                  <input value={createForm.baselineVersionLabel} onChange={updateCreateField('baselineVersionLabel')} placeholder="Версия" />
                </div>
                <input value={createForm.baselineLabel} onChange={updateCreateField('baselineLabel')} placeholder="Название версии" />
                <textarea
                  value={createForm.baselinePromptContent}
                  onChange={updateCreateField('baselinePromptContent')}
                  required
                  rows={9}
                />
              </section>
              <section>
                <div className={styles.promptCreateHeader}>
                  <strong>Вариант</strong>
                  <input value={createForm.variantVersionLabel} onChange={updateCreateField('variantVersionLabel')} placeholder="Версия" />
                </div>
                <input value={createForm.variantLabel} onChange={updateCreateField('variantLabel')} placeholder="Название версии" />
                <textarea
                  value={createForm.variantPromptContent}
                  onChange={updateCreateField('variantPromptContent')}
                  required
                  rows={9}
                />
              </section>
            </div>

            {createError ? <div className={styles.formError}>{createError}</div> : null}

            <div className={styles.createDialogFooter}>
              <button type="button" className={styles.secondaryButton} onClick={closeCreateDialog} disabled={createExperiment.isPending}>
                Отмена
              </button>
              <button type="submit" className={styles.primaryButton} disabled={createExperiment.isPending}>
                <PlusCircle size={18} />
                {createExperiment.isPending ? 'Создание...' : 'Создать'}
              </button>
            </div>
          </form>
        </div>
      ) : null}
    </main>
  );
};

const PromptPane: React.FC<{
  variant: AbVariantPane;
  onRun: () => void;
  isActionBusy: boolean;
}> = ({ variant, onRun, isActionBusy }) => {
  const lines = codeLines(variant.promptContent);
  const isVariant = variant.role.toUpperCase() === 'VARIANT';

  return (
    <section className={`${styles.promptPane} ${isVariant ? styles.variantPane : ''}`}>
      <div className={styles.promptHeader}>
        <div className={styles.promptTitleRow}>
          <h2>{displayVariantLabel(variant.label, variant.role)}</h2>
          <span className={styles.versionBadge}>{variant.versionLabel ?? variant.promptVersion ?? 'v1'}</span>
          {variant.primaryVariant ? <span className={styles.primaryBadge}>Основной</span> : null}
          {variant.authorName ? <span className={styles.authorText}>{variant.authorName}</span> : null}
        </div>
        <div className={styles.promptActions}>
          <button type="button" title="Переменные" className={styles.iconButton}>
            <Settings2 size={16} />
            <span>Переменные</span>
          </button>
          <button type="button" className={styles.secondaryButtonSmall} disabled={isActionBusy} onClick={onRun}>
            Проверить
          </button>
        </div>
      </div>
      <div className={styles.codeBox}>
        {lines.map((line, index) => (
          <div className={styles.codeLine} key={`${variant.id}-${index}`}>
            <span className={styles.lineNo}>{index + 1}</span>
            <code>{line || ' '}</code>
          </div>
        ))}
      </div>
      <div className={styles.promptFooter}>
        <span>Токены: {variant.tokenCount}</span>
        {isVariant && variant.tokenDeltaPercent ? (
          <span className={variant.tokenDeltaPercent > 0 ? styles.positiveText : styles.negativeText}>
            {formatPercent(variant.tokenDeltaPercent)}
          </span>
        ) : null}
      </div>
    </section>
  );
};

const MetricsPanel: React.FC<{ metrics: AbMetricComparisonRow[] }> = ({ metrics }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Сравнение метрик</h2>
    </div>
    <div className={styles.metricsTable}>
      <div className={styles.metricsHead}>
        <span>Метрика</span>
        <span>Базовая версия</span>
        <span>Вариант</span>
        <span>Дельта</span>
        <span>Дельта (%)</span>
        <span>График</span>
      </div>
      {metrics.map((row) => (
        <div className={styles.metricsRow} key={row.metricCode}>
          <span>{row.metricName}</span>
          <span>{formatMetricValue(row, row.baselineValue)}</span>
          <span>{formatMetricValue(row, row.variantValue)}</span>
          <span className={cssTone(row.status)}>{formatDelta(row)}</span>
          <span className={cssTone(row.status)}>{formatPercent(row.deltaPercent)}</span>
          <span className={styles.sparkline}>
            {row.sparkline.slice(0, 16).map((value, index) => (
              <i key={`${row.metricCode}-${index}`} style={{ height: `${Math.max(6, Math.min(26, value * 28))}px` }} />
            ))}
          </span>
        </div>
      ))}
    </div>
  </section>
);

const TrendPanel: React.FC<{ data: AbExperimentDetailsResponse }> = ({ data }) => {
  const chartData = data.trend.points.map((point) => ({
    label: point.label,
    baseline: point.baseline,
    variant: point.variant,
  }));

  return (
    <section className={styles.panel}>
      <div className={styles.panelHeader}>
        <h2>{data.trend.title}</h2>
        <span className={styles.segmentControl}>По дням</span>
      </div>
      <div className={styles.chartWrap}>
        <ResponsiveContainer width="100%" height={190}>
          <LineChart data={chartData} margin={{ top: 12, right: 18, bottom: 0, left: -14 }}>
            <CartesianGrid stroke="#e5e7eb" strokeDasharray="3 3" vertical={false} />
            <XAxis dataKey="label" tick={{ fontSize: 12, fill: '#64748b' }} axisLine={false} tickLine={false} />
            <YAxis domain={[0, 1]} tick={{ fontSize: 12, fill: '#64748b' }} axisLine={false} tickLine={false} />
            <Tooltip />
            <Line
              type="monotone"
              dataKey="baseline"
              name={displayVariantLabel(data.trend.baselineLabel, 'BASELINE')}
              stroke="#2563eb"
              strokeWidth={2}
              dot={{ r: 3 }}
            />
            <Line
              type="monotone"
              dataKey="variant"
              name={displayVariantLabel(data.trend.variantLabel, 'VARIANT')}
              stroke="#16a34a"
              strokeWidth={2}
              dot={{ r: 3 }}
            />
          </LineChart>
        </ResponsiveContainer>
      </div>
    </section>
  );
};

const ProblemCasesPanel: React.FC<{ data: AbExperimentDetailsResponse }> = ({ data }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Проблемные кейсы</h2>
      <span className={styles.countBadge}>{data.problemCases.length}</span>
    </div>
    <div className={styles.problemTable}>
      <div className={styles.problemHead}>
        <span>Запрос пользователя</span>
        <span>Базовая версия</span>
        <span>Вариант</span>
        <span>Проблема</span>
        <span>Приоритет</span>
      </div>
      {data.problemCases.map((item) => (
        <a className={styles.problemRow} href={item.inspectorPath ?? '/agentops/run-inspector'} key={item.question}>
          <span>{item.question}</span>
          <span>{item.baselineResult}</span>
          <span>{item.variantResult}</span>
          <span>{item.problemType}</span>
          <span className={`${styles.priorityPill} ${styles[`priority${item.priority}`] ?? styles.priorityLOW}`}>
            {PRIORITY_LABELS[item.priority] ?? item.priority}
          </span>
        </a>
      ))}
    </div>
  </section>
);

const RecommendationsPanel: React.FC<{ data: AbExperimentDetailsResponse }> = ({ data }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Рекомендации</h2>
      <BadgeCheck size={18} />
    </div>
    <ul className={styles.recommendationList}>
      {data.recommendations.items.map((item) => (
        <li key={item.text}>
          <CircleDot className={cssTone(item.tone)} size={14} />
          <span>{item.text}</span>
        </li>
      ))}
    </ul>
    <div className={styles.confidenceLine}>
      <span>Уверенность рекомендации</span>
      <div className={styles.progressTrack}>
        <i style={{ width: `${Math.max(0, Math.min(100, data.recommendations.confidence ?? 0))}%` }} />
      </div>
      <strong>{formatPercent(data.recommendations.confidence)}</strong>
    </div>
  </section>
);

const DiffPanel: React.FC<{ diff: AbPromptDiff }> = ({ diff }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Изменения промпта</h2>
      <Code2 size={18} />
    </div>
    <div className={styles.diffBox}>
      {diff.lines.map((line, index) => (
        <div className={`${styles.diffLine} ${styles[`diff${line.type}`] ?? ''}`} key={`${line.type}-${index}-${line.content}`}>
          <span>{line.variantLine || line.baselineLine || ''}</span>
          <b>{line.type === 'ADDED' ? '+' : line.type === 'REMOVED' ? '-' : ' '}</b>
          <code>{line.content || ' '}</code>
        </div>
      ))}
    </div>
  </section>
);

const ProgressPanel: React.FC<{ progress: AbRunProgress }> = ({ progress }) => {
  if (!progress.runId) {
    return null;
  }

  return (
    <section className={styles.progressPanel}>
      <div className={styles.progressPanelTop}>
        <strong>Прогресс A/B-запуска</strong>
        <span className={`${styles.statusPill} ${cssTone(progress.status)}`}>{statusLabel(progress.status)}</span>
        <small>{formatDateTime(progress.startedAt)} - {formatDateTime(progress.completedAt)}</small>
      </div>
      <div className={styles.progressTrackWide}>
        <i style={{ width: `${Math.max(0, Math.min(100, progress.progressPercent ?? 0))}%` }} />
      </div>
      <div className={styles.stepStrip}>
        {progress.steps.map((step) => (
          <span key={step.stepKey} className={cssTone(step.status)}>
            {step.order}. {step.title}
          </span>
        ))}
      </div>
    </section>
  );
};

const DetailsPage: React.FC<{ experimentId: string }> = ({ experimentId }) => {
  const { navigate } = useRouter();
  const currentUser = useUserStore((state) => state.user);
  const detailsQuery = useAbExperimentDetails(experimentId);
  const running = detailsQuery.data?.runProgress.status === 'RUNNING';
  const pollingQuery = useAbExperimentDetails(experimentId, running);
  const data = pollingQuery.data ?? detailsQuery.data;
  const launchRun = useLaunchAbRun();
  const promoteVariant = usePromoteAbVariant();
  const cancelRun = useCancelAbRun();

  const baseline = useMemo(() => (data ? variantByRole(data.variants, 'BASELINE') : undefined), [data]);
  const variant = useMemo(() => (data ? variantByRole(data.variants, 'VARIANT') : undefined), [data]);
  const isActionBusy = launchRun.isPending || promoteVariant.isPending || cancelRun.isPending;
  const runtimeMeta = useMemo(() => {
    if (!data) {
      return [];
    }
    const { header } = data;
    return [
      { label: 'Пакет сценариев', value: header.packageCode },
      { label: 'Агент', value: header.agentName },
      { label: 'Уровень', value: header.agentLevel },
      { label: 'Язык', value: header.language },
      { label: 'Модель', value: header.modelName },
      {
        label: 'Температура',
        value: header.temperature === undefined || header.temperature === null ? null : formatNumber(header.temperature, 2),
      },
    ].filter((item): item is { label: string; value: string } => Boolean(item.value));
  }, [data]);

  const handleLaunch = async () => {
    try {
      await launchRun.mutateAsync({ experimentId, payload: { requestedBy: userIdentity(currentUser), forceRecalculate: true } });
      toast.success('A/B-запуск начат');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось запустить A/B-проверку');
    }
  };

  const handlePromote = async () => {
    if (!variant) {
      return;
    }
    const confirmed = window.confirm(
      `Сделать вариант "${displayVariantLabel(variant.label, variant.role)}" основной версией для эксперимента "${data?.header.name ?? experimentId}"?`
    );
    if (!confirmed) {
      return;
    }
    try {
      await promoteVariant.mutateAsync({ experimentId, payload: { variantId: variant.id, requestedBy: userIdentity(currentUser) } });
      toast.success('Вариант назначен основной версией');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось назначить вариант основным');
    }
  };

  const handleCancel = async () => {
    try {
      await cancelRun.mutateAsync(experimentId);
      toast.success('A/B-запуск отменён');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось отменить A/B-запуск');
    }
  };

  if (detailsQuery.isLoading && !data) {
    return <div className={styles.emptyState}>Загрузка A/B-эксперимента...</div>;
  }

  if (detailsQuery.isError || !data) {
    return <div className={styles.emptyState}>Не удалось открыть A/B-эксперимент.</div>;
  }

  return (
    <main className={styles.detailsPage}>
      <header className={styles.topBar}>
        <div className={styles.breadcrumbs}>
          <button type="button" onClick={() => navigate('/agentops/ab-experiments')} className={styles.backLink}>
            <ArrowLeft size={16} />
          </button>
          <span>A/B-эксперименты</span>
          <ChevronRight size={15} />
          <strong>{data.header.name}</strong>
          <span className={styles.idBadge}>ID: {data.header.code}</span>
          <span className={`${styles.statusPill} ${cssTone(data.header.status)}`}>{statusLabel(data.header.status)}</span>
        </div>
        <div className={styles.headerActions}>
          <span className={styles.dateBadge}>
            <CalendarDays size={16} />
            {formatDate(data.header.periodStart)} - {formatDate(data.header.periodEnd)}
          </span>
          <button type="button" className={styles.iconOnlyButton} title="Обновить" onClick={() => void detailsQuery.refetch()}>
            <RefreshCw size={17} />
          </button>
        </div>
      </header>

      {runtimeMeta.length ? (
        <section className={styles.runtimeStrip} aria-label="Параметры запуска">
          {runtimeMeta.map((item) => (
            <span key={item.label} className={styles.runtimeChip}>
              <Settings2 size={14} />
              <small>{item.label}</small>
              <strong>{item.value}</strong>
            </span>
          ))}
        </section>
      ) : null}

      <section className={styles.promptGrid}>
        {baseline ? <PromptPane variant={baseline} onRun={handleLaunch} isActionBusy={isActionBusy} /> : null}
        {variant ? <PromptPane variant={variant} onRun={handleLaunch} isActionBusy={isActionBusy} /> : null}
      </section>

      <section className={styles.middleGrid}>
        <MetricsPanel metrics={data.metrics} />
        <TrendPanel data={data} />
      </section>

      <section className={styles.bottomGrid}>
        <ProblemCasesPanel data={data} />
        <RecommendationsPanel data={data} />
        <DiffPanel diff={data.promptDiff} />
      </section>

      <ProgressPanel progress={data.runProgress} />

      <footer className={styles.actionBar}>
        <button type="button" className={styles.secondaryButton} onClick={() => navigate('/agentops/ab-experiments')}>
          <ArrowLeft size={17} />
          Назад к экспериментам
        </button>
        <div className={styles.actionCluster}>
          {data.actions.canCancelRun ? (
            <button type="button" className={styles.dangerButton} disabled={isActionBusy} onClick={handleCancel}>
              <StopCircle size={18} />
              Отменить запуск
            </button>
          ) : null}
          <button type="button" className={styles.primaryButton} disabled={!data.actions.canLaunchRun || isActionBusy} onClick={handleLaunch}>
            <PlayCircle size={18} />
            Запустить A/B
          </button>
          <button
            type="button"
            className={styles.successButton}
            disabled={!data.actions.canPromoteVariant || isActionBusy}
            title={data.actions.promoteDisabledReason ?? undefined}
            onClick={handlePromote}
          >
            <CheckCircle2 size={18} />
            Сделать вариант основным
          </button>
        </div>
      </footer>
    </main>
  );
};

export const AbExperimentsPage: React.FC = () => {
  const { pathname } = useRouter();
  const match = pathname.match(/^\/agentops\/ab-experiments\/([^/]+)/);
  const experimentId = match?.[1];

  if (!experimentId) {
    return <AbExperimentsList />;
  }

  return <DetailsPage experimentId={decodeURIComponent(experimentId)} />;
};
