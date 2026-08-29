import React, { useMemo, useState } from 'react';
import {
  ArrowLeft,
  BadgeCheck,
  CheckCircle2,
  CircleDot,
  Code2,
  PlayCircle,
  PlusCircle,
  RefreshCw,
  Settings2,
  StopCircle,
} from 'lucide-react';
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
import {
  Button,
  Field,
  Input,
  Modal,
  SearchInput,
  Textarea,
  platformToast,
} from '../../../../components';
import { DataTable, type ColumnDef } from '../../../../components/table';
import { confirmAction } from '../../../../components/confirmation/confirmAction';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import { useUserStore } from '../../../../state/useUserStore';
import { AgentOpsGovernanceTemplate } from '../../governance/templates/AgentOpsGovernanceTemplate';
import { MetricsFilterBar } from '../../metrics/components/MetricsFilterBar';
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
  AbExperimentListItem,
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
  const { data, isLoading, isError, error, isFetching, refetch } = useAbExperiments({ limit: 50 });
  const createExperiment = useCreateAbExperiment();
  const [isCreateOpen, setCreateOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [createForm, setCreateForm] = useState<CreateFormState>(initialCreateForm);
  const [createError, setCreateError] = useState<string | null>(null);
  const listError = isError ? errorText(error, 'Не удалось загрузить список экспериментов.') : null;
  const experiments = useMemo(() => {
    const query = searchQuery.trim().toLocaleLowerCase('ru');
    if (!query) return data?.items ?? [];

    return (data?.items ?? []).filter((item) => [
      item.name,
      item.code,
      item.description,
      item.scenarioName,
      item.agentName,
      item.environment,
      item.ownerName,
    ].some((value) => value?.toLocaleLowerCase('ru').includes(query)));
  }, [data?.items, searchQuery]);
  const experimentColumns: ColumnDef<AbExperimentListItem>[] = [
    {
      key: 'experiment',
      label: 'Эксперимент',
      width: 'minmax(250px, 1.4fr)',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: (item) => item.name,
      render: (item) => (
        <div className={styles.experimentIdentity}>
          <strong>{item.name}</strong>
          <span>{item.description ?? item.code ?? DASH}</span>
        </div>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      width: 'minmax(140px, 0.7fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: (item) => (
        <span className={`${styles.statusPill} ${cssTone(item.status)}`}>{statusLabel(item.status)}</span>
      ),
    },
    {
      key: 'context',
      label: 'Контекст',
      width: 'minmax(210px, 1fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: (item) => (
        <div className={styles.experimentContext}>
          <strong>{item.agentName ?? item.scenarioName ?? 'Общий эксперимент'}</strong>
          <span>{[item.environment, item.modelName].filter(Boolean).join(' · ') || DASH}</span>
        </div>
      ),
    },
    {
      key: 'period',
      label: 'Период',
      width: 'minmax(180px, 0.8fr)',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: (item) => item.periodStart ?? '',
      render: (item) => `${formatDate(item.periodStart)} – ${formatDate(item.periodEnd)}`,
    },
    {
      key: 'confidence',
      label: 'Уверенность',
      width: 'minmax(125px, 0.6fr)',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: (item) => item.confidence ?? -1,
      render: (item) => formatPercent(item.confidence),
    },
  ];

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
      platformToast.success('A/B-эксперимент создан');
      setCreateForm(initialCreateForm);
      setCreateOpen(false);
      navigate(`/agentops/ab-experiments/${created.header.id}`);
    } catch (submitError) {
      setCreateError(errorText(submitError, 'Не удалось создать A/B-эксперимент.'));
    }
  };

  return (
    <AgentOpsGovernanceTemplate
      title="A/B-эксперименты"
      subtitle="Сравнение версий промптов, метрик качества и решений по продвижению."
      toolbar={(
        <Button appearance="primary" icon={<PlusCircle size={18} />} onClick={() => setCreateOpen(true)}>
          Создать эксперимент
        </Button>
      )}
    >
      <MetricsFilterBar
        label="Фильтры экспериментов"
        resultCount={experiments.length}
        resultLabel="экспериментов"
        isRefreshing={isFetching}
        onRefresh={() => void refetch()}
        onReset={() => setSearchQuery('')}
        showReset={Boolean(searchQuery)}
      >
        <Field label="Поиск">
          <SearchInput
            value={searchQuery}
            onChange={setSearchQuery}
            aria-label="Поиск"
            placeholder="Название, код, агент или среда"
          />
        </Field>
      </MetricsFilterBar>

      {listError ? <div className={styles.emptyState}>{listError}</div> : (
        <DataTable
          className={styles.experimentsGrid}
          data={experiments}
          columns={experimentColumns}
          getItemId={(item) => item.id}
          getRowLabel={(item) => `${item.name}, ${statusLabel(item.status)}`}
          ariaLabel="A/B-эксперименты"
          isLoading={isLoading}
          loadingMessage="Загрузка A/B-экспериментов…"
          emptyMessage={searchQuery
            ? 'Эксперименты не найдены. Измените поисковый запрос или сбросьте фильтр.'
            : 'Пока нет A/B-экспериментов. Создайте первый эксперимент для сравнения версий промпта.'}
          onRowClick={(item) => navigate(`/agentops/ab-experiments/${item.id}`)}
          pagination={{ initialPageSize: 20 }}
          responsiveCards
        />
      )}

      <Modal
          isOpen={isCreateOpen}
          maxWidth="1080px"
          title="Создать A/B-эксперимент"
          onClose={closeCreateDialog}
          beforeClose={() => (
            !createExperiment.isPending
            && (
              !Object.values(createForm).some((value) => value.trim())
              || confirmAction({
                title: 'Закрыть окно?',
                message: 'Несохранённые данные эксперимента будут потеряны.',
                confirmLabel: 'Закрыть',
                tone: 'warning',
              })
            )
          )}
          footer={(
            <>
              <Button appearance="secondary" onClick={closeCreateDialog} disabled={createExperiment.isPending}>
                Отмена
              </Button>
              <Button
                appearance="primary"
                type="submit"
                form="ab-create-form"
                icon={<PlusCircle size={18} />}
                disabled={createExperiment.isPending}
              >
                {createExperiment.isPending ? 'Создание…' : 'Создать'}
              </Button>
            </>
          )}
        >
          <form id="ab-create-form" className={styles.createDialogForm} onSubmit={handleCreateSubmit}>
            <p className={styles.eyebrow}>Новый эксперимент: задайте контекст и две версии промпта для сравнения.</p>
            <div className={styles.createFormGrid}>
              <Field label="Название" required>
                <Input value={createForm.name} onChange={updateCreateField('name')} required />
              </Field>
              <Field label="Код">
                <Input value={createForm.code} onChange={updateCreateField('code')} placeholder="Если пусто, будет создан из названия" />
              </Field>
              <Field label="Описание" className={styles.wideField}>
                <Input value={createForm.description} onChange={updateCreateField('description')} />
              </Field>
              <Field label="Сценарий">
                <Input value={createForm.scenarioName} onChange={updateCreateField('scenarioName')} />
              </Field>
              <Field label="Пакет сценариев">
                <Input value={createForm.packageCode} onChange={updateCreateField('packageCode')} />
              </Field>
              <Field label="Агент">
                <Input value={createForm.agentName} onChange={updateCreateField('agentName')} />
              </Field>
              <Field label="Уровень">
                <Input value={createForm.agentLevel} onChange={updateCreateField('agentLevel')} />
              </Field>
              <Field label="Среда">
                <Input value={createForm.environment} onChange={updateCreateField('environment')} />
              </Field>
              <Field label="Язык">
                <Input value={createForm.language} onChange={updateCreateField('language')} />
              </Field>
              <Field label="Модель">
                <Input value={createForm.modelName} onChange={updateCreateField('modelName')} />
              </Field>
              <Field label="Температура">
                <Input value={createForm.temperature} onChange={updateCreateField('temperature')} inputMode="decimal" />
              </Field>
              <Field label="Владелец">
                <Input value={createForm.ownerName} onChange={updateCreateField('ownerName')} />
              </Field>
            </div>

            <div className={styles.promptCreateGrid}>
              <section>
                <div className={styles.promptCreateHeader}>
                  <strong>Базовая версия</strong>
                  <Input aria-label="Версия базового промпта" value={createForm.baselineVersionLabel} onChange={updateCreateField('baselineVersionLabel')} placeholder="Версия" />
                </div>
                <Input aria-label="Название базовой версии" value={createForm.baselineLabel} onChange={updateCreateField('baselineLabel')} placeholder="Название версии" />
                <Textarea
                  aria-label="Промпт базовой версии"
                  value={createForm.baselinePromptContent}
                  onChange={updateCreateField('baselinePromptContent')}
                  required
                  rows={9}
                />
              </section>
              <section>
                <div className={styles.promptCreateHeader}>
                  <strong>Вариант</strong>
                  <Input aria-label="Версия экспериментального промпта" value={createForm.variantVersionLabel} onChange={updateCreateField('variantVersionLabel')} placeholder="Версия" />
                </div>
                <Input aria-label="Название экспериментальной версии" value={createForm.variantLabel} onChange={updateCreateField('variantLabel')} placeholder="Название версии" />
                <Textarea
                  aria-label="Промпт экспериментальной версии"
                  value={createForm.variantPromptContent}
                  onChange={updateCreateField('variantPromptContent')}
                  required
                  rows={9}
                />
              </section>
            </div>

            {createError ? <div className={styles.formError}>{createError}</div> : null}
          </form>
      </Modal>
    </AgentOpsGovernanceTemplate>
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
          <Button type="button" title="Переменные" className={styles.iconButton}>
            <Settings2 size={16} />
            <span>Переменные</span>
          </Button>
          <Button type="button" className={styles.secondaryButtonSmall} disabled={isActionBusy} onClick={onRun}>
            Проверить
          </Button>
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
              <i
                key={`${row.metricCode}-${index}`}
                className={cspClassName({ height: `${Math.max(6, Math.min(26, value * 28))}px` })}
              />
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

  const baselineLabel = displayVariantLabel(data.trend.baselineLabel, 'BASELINE');
  const variantLabel = displayVariantLabel(data.trend.variantLabel, 'VARIANT');
  const latestPoint = chartData.at(-1);
  const chartSummary = latestPoint
    ? `${latestPoint.label}: ${baselineLabel} — ${formatNumber(latestPoint.baseline, 3)}, ${variantLabel} — ${formatNumber(latestPoint.variant, 3)}.`
    : 'Данных для тренда пока нет.';

  return (
    <section className={styles.panel}>
      <div className={styles.panelHeader}>
        <h2>{data.trend.title}</h2>
        <span className={styles.segmentControl}>По дням</span>
      </div>
      <div className={styles.chartWrap} role="img" aria-label={`${data.trend.title}. ${chartSummary}`}>
        <ResponsiveContainer width="100%" height={190}>
          <LineChart data={chartData} margin={{ top: 12, right: 18, bottom: 0, left: -14 }}>
            <CartesianGrid stroke="hsl(var(--border))" strokeDasharray="3 3" vertical={false} />
            <XAxis dataKey="label" tick={{ fontSize: 12, fill: 'hsl(var(--muted-foreground))' }} axisLine={false} tickLine={false} />
            <YAxis domain={[0, 1]} tick={{ fontSize: 12, fill: 'hsl(var(--muted-foreground))' }} axisLine={false} tickLine={false} />
            <Tooltip />
            <Line
              type="monotone"
              dataKey="baseline"
              name={baselineLabel}
              stroke="hsl(var(--chart-1))"
              strokeWidth={2}
              dot={{ r: 3 }}
              isAnimationActive={false}
            />
            <Line
              type="monotone"
              dataKey="variant"
              name={variantLabel}
              stroke="hsl(var(--chart-2))"
              strokeWidth={2}
              dot={{ r: 3 }}
              isAnimationActive={false}
            />
          </LineChart>
        </ResponsiveContainer>
      </div>
      <p className={styles.chartCaption}>{chartSummary}</p>
      <table className={styles.visuallyHidden}>
        <caption>Значения графика «{data.trend.title}»</caption>
        <thead><tr><th>Период</th><th>{baselineLabel}</th><th>{variantLabel}</th></tr></thead>
        <tbody>
          {chartData.map((point) => (
            <tr key={point.label}><th>{point.label}</th><td>{formatNumber(point.baseline, 3)}</td><td>{formatNumber(point.variant, 3)}</td></tr>
          ))}
        </tbody>
      </table>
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
        <i className={cspClassName({ width: `${Math.max(0, Math.min(100, data.recommendations.confidence ?? 0))}%` })} />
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
        <i className={cspClassName({ width: `${Math.max(0, Math.min(100, progress.progressPercent ?? 0))}%` })} />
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
  const [promoteConfirmOpen, setPromoteConfirmOpen] = useState(false);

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
      platformToast.success('A/B-запуск начат');
    } catch (error) {
      platformToast.error(error instanceof Error ? error.message : 'Не удалось запустить A/B-проверку');
    }
  };

  const handlePromote = () => {
    if (!variant) {
      return;
    }
    setPromoteConfirmOpen(true);
  };

  const confirmPromote = async () => {
    if (!variant) return;
    try {
      await promoteVariant.mutateAsync({ experimentId, payload: { variantId: variant.id, requestedBy: userIdentity(currentUser) } });
      platformToast.success('Вариант назначен основной версией');
      setPromoteConfirmOpen(false);
    } catch (error) {
      platformToast.error(error instanceof Error ? error.message : 'Не удалось назначить вариант основным');
    }
  };

  const handleCancel = async () => {
    try {
      await cancelRun.mutateAsync(experimentId);
      platformToast.success('A/B-запуск отменён');
    } catch (error) {
      platformToast.error(error instanceof Error ? error.message : 'Не удалось отменить A/B-запуск');
    }
  };

  if (detailsQuery.isLoading && !data) {
    return <div className={styles.emptyState}>Загрузка A/B-эксперимента...</div>;
  }

  if (detailsQuery.isError || !data) {
    return <div className={styles.emptyState}>Не удалось открыть A/B-эксперимент.</div>;
  }

  return (
    <AgentOpsGovernanceTemplate
      title={data.header.name}
      subtitle={data.header.description ?? 'Результаты сравнения базовой и экспериментальной версий.'}
      meta={(
        <div className={styles.detailsMeta}>
          <span className={styles.idBadge}>ID: {data.header.code}</span>
          <span className={`${styles.statusPill} ${cssTone(data.header.status)}`}>{statusLabel(data.header.status)}</span>
          <span className={styles.dateBadge}>
            {formatDate(data.header.periodStart)} – {formatDate(data.header.periodEnd)}
          </span>
        </div>
      )}
      toolbar={(
        <>
          <Button appearance="secondary" icon={<ArrowLeft size={16} />} onClick={() => navigate('/agentops/ab-experiments')}>
            К экспериментам
          </Button>
          <Button
            appearance="subtle"
            icon={<RefreshCw size={17} />}
            aria-label="Обновить эксперимент"
            onClick={() => void detailsQuery.refetch()}
          >
            Обновить
          </Button>
        </>
      )}
    >
      <div className={styles.detailsPage}>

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
        <div className={styles.actionCluster}>
          {data.actions.canCancelRun ? (
            <Button type="button" className={styles.dangerButton} disabled={isActionBusy} onClick={handleCancel}>
              <StopCircle size={18} />
              Отменить запуск
            </Button>
          ) : null}
          <Button type="button" className={styles.primaryButton} disabled={!data.actions.canLaunchRun || isActionBusy} onClick={handleLaunch}>
            <PlayCircle size={18} />
            Запустить A/B
          </Button>
          <Button
            type="button"
            className={styles.successButton}
            disabled={!data.actions.canPromoteVariant || isActionBusy}
            title={data.actions.promoteDisabledReason ?? undefined}
            onClick={handlePromote}
          >
            <CheckCircle2 size={18} />
            Сделать вариант основным
          </Button>
        </div>
      </footer>
      {variant ? (
        <Modal
          isOpen={promoteConfirmOpen}
          title="Сделать вариант основным?"
          onClose={() => !promoteVariant.isPending && setPromoteConfirmOpen(false)}
          beforeClose={() => !promoteVariant.isPending}
          footer={(
            <>
              <Button appearance="secondary" onClick={() => setPromoteConfirmOpen(false)} disabled={promoteVariant.isPending}>Отмена</Button>
              <Button appearance="primary" onClick={() => void confirmPromote()} disabled={promoteVariant.isPending}>
                {promoteVariant.isPending ? 'Назначаем…' : 'Сделать основным'}
              </Button>
            </>
          )}
        >
          <p>
            Вариант «{displayVariantLabel(variant.label, variant.role)}» станет основной версией
            для эксперимента «{data.header.name}». Текущая базовая версия будет заменена.
          </p>
        </Modal>
      ) : null}
      </div>
    </AgentOpsGovernanceTemplate>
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
