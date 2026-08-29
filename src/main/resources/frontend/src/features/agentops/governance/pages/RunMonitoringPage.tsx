import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { CSSProperties, useEffect, useMemo, useState } from 'react';
import { Button, Field, Input, Label, SearchBox, Textarea } from '../components/GovernanceControls';
import {
  Activity,
  AlertTriangle,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Circle,
  CircleX,
  Clock3,
  FilePlus2,
  FolderOpen,
  Info,
  Maximize2,
  Pause,
  Play,
  RefreshCw,
  RotateCcw,
  TriangleAlert,
  X,
} from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import toast from 'react-hot-toast';
import { useRouter } from '../../../../hooks/useRouter';
import { GovernanceDialog } from '../components/GovernanceSurfaces';
import {
  useRetryFailureDiagnosticsRun,
  useCreateRunScenarioDraft,
  useRecentRunMonitoringRuns,
  useRunMonitoring,
  useRunMonitoringAction,
  useRunMonitoringDecision,
  useRunMonitoringStream,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import type {
  RunMonitoringActionButton,
  RunMonitoringCounter,
  RunMonitoringEventItem,
  RunMonitoringMetricTile,
  RunMonitoringPipelineStep,
  RunMonitoringRecentRun,
  RunMonitoringQuery,
  RunMonitoringResponse,
  RunMonitoringTone,
} from '../types';
import styles from './RunMonitoringPage.module.css';

type Decision = 'accepted' | 'rejected' | 'needs_changes' | 'overridden';
type TimelineView = 'timeline' | 'dag';
type EventFilter = 'all' | 'error' | 'warning' | 'runtime' | 'decision' | 'agent' | 'tool' | 'quality' | 'input' | 'output';

const actionIcons: Record<string, LucideIcon> = {
  Pause,
  Play,
  RotateCcw,
  Check,
  X,
  CircleX,
  FilePlus2,
  FolderOpen,
};

const eventIcons: Record<string, LucideIcon> = {
  CheckCircle2,
  CircleX,
  TriangleAlert,
  AlertTriangle,
  Info,
  Circle,
};

const eventFilters: Array<{ key: EventFilter; label: string }> = [
  { key: 'all', label: 'Все' },
  { key: 'error', label: 'Ошибки' },
  { key: 'warning', label: 'Предупреждения' },
  { key: 'runtime', label: 'Выполнение' },
  { key: 'decision', label: 'Решения' },
  { key: 'agent', label: 'Агенты' },
  { key: 'tool', label: 'Инструменты' },
  { key: 'quality', label: 'Оценка' },
  { key: 'input', label: 'Входы' },
  { key: 'output', label: 'Выходы' },
];

const buildSearch = (params: Record<string, string | undefined | null>): string => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value?.trim()) {
      search.set(key, value.trim());
    }
  });
  const query = search.toString();
  return query ? `?${query}` : '';
};

const resolveRunIdFromPath = (pathname: string): string | undefined => {
  const match = pathname.match(/^\/agentops\/runs\/([^/]+)\/monitoring/);
  return match?.[1] ? decodeURIComponent(match[1]) : undefined;
};

const toneClass = (tone?: RunMonitoringTone | null): string => {
  switch (tone) {
    case 'success':
      return styles.toneSuccess;
    case 'info':
      return styles.toneInfo;
    case 'warning':
      return styles.toneWarning;
    case 'danger':
      return styles.toneDanger;
    default:
      return styles.toneNeutral;
  }
};

const display = (value?: string | number | null): string => {
  if (value === undefined || value === null || String(value).trim() === '') {
    return '-';
  }
  return String(value);
};

const displaySource = (value?: string | number | null): string => {
  const raw = display(value);
  const normalized = raw.toLowerCase().replace(/[_-]+/g, ' ');
  const dictionary: Record<string, string> = {
    baseline: 'базовая линия',
    panel: 'панель оценки',
    inspector: 'инспектор прогона',
    'run inspector': 'инспектор прогона',
    runtime: 'сигналы выполнения',
    'runtime metric': 'метрика выполнения',
    'evaluation panel': 'панель оценки',
    'metric impact': 'влияние метрик',
    scorecard: 'оценочная карта',
  };
  return dictionary[normalized] ?? raw;
};

const formatDuration = (durationMs?: number | null): string => {
  if (durationMs === undefined || durationMs === null) {
    return '-';
  }
  const seconds = Math.max(0, Math.round(durationMs / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  const rest = seconds % 60;
  return `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(rest).padStart(2, '0')}`;
};

const formatDateTime = (value?: string | null): string => (value ? new Date(value).toLocaleString('ru-RU') : '-');

const formatNumber = (value?: number | null): string => (
  value === undefined || value === null ? '-' : new Intl.NumberFormat('ru-RU').format(value)
);

const formatCost = (value?: number | null): string => (
  value === undefined || value === null ? '-' : new Intl.NumberFormat('ru-RU', {
    style: 'currency',
    currency: 'USD',
    maximumFractionDigits: 4,
  }).format(value)
);

const formatEta = (durationMs?: number | null): string => {
  const formatted = formatDuration(durationMs);
  return formatted === '-' ? '-' : `~ ${formatted}`;
};

const clamp = (value?: number | null): number => Math.max(0, Math.min(100, value ?? 0));

const eventMatchesFilter = (event: RunMonitoringEventItem, filter: EventFilter): boolean => {
  if (filter === 'all') {
    return true;
  }
  const haystack = `${event.category ?? ''} ${event.severity ?? ''} ${event.tone ?? ''} ${event.title}`.toLowerCase();
  if (filter === 'decision') {
    return haystack.includes('decision') || haystack.includes('review') || haystack.includes('решен');
  }
  return haystack.includes(filter);
};

const eventMatchesSearch = (event: RunMonitoringEventItem, query: string): boolean => {
  const normalized = query.trim().toLowerCase();
  if (!normalized) {
    return true;
  }
  return [event.title, event.id, event.category, event.severity, ...event.details]
    .filter(Boolean)
    .join(' ')
    .toLowerCase()
    .includes(normalized);
};

const streamStatusLabel = (status: string, freshnessSeconds?: number | null): string => {
  const freshness = freshnessSeconds === undefined || freshnessSeconds === null ? 'н/д' : `${freshnessSeconds} сек. назад`;
  if (status === 'live') {
    return `Поток активен · обновлено ${freshness}`;
  }
  if (status === 'reconnect') {
    return `Поток переподключается · обновлено ${freshness}`;
  }
  return `Опрос · обновлено ${freshness}`;
};

const sparklinePoints = (values: number[], width = 92, height = 34): string => {
  if (!values.length) {
    return '';
  }
  const min = Math.min(...values);
  const max = Math.max(...values);
  const range = max - min || 1;
  return values
    .map((value, index) => {
      const x = values.length === 1 ? width : (index / (values.length - 1)) * width;
      const y = height - ((value - min) / range) * height;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');
};

const stepGridStyle = (index: number): CSSProperties => {
  const row = index < 4 ? 1 : 2;
  const col = index < 4 ? index + 1 : index - 3;
  return { gridColumn: `${col} / span 1`, gridRow: `${row} / span 1` };
};

const DecisionDialog: React.FC<{
  decision: Decision;
  onCancel: () => void;
  onSubmit: (comment: string) => void;
  busy: boolean;
}> = ({ decision, onCancel, onSubmit, busy }) => {
  const [comment, setComment] = useState('');
  const title = decision === 'accepted' ? 'Утвердить' : decision === 'rejected' ? 'Отклонить' : 'Нужны правки';

  return (
    <GovernanceDialog
      open
      onOpenChange={(open) => !open && !busy && onCancel()}
      title={title}
      width={520}
      actions={(
        <>
          <Button appearance="secondary" onClick={onCancel} disabled={busy}>Отмена</Button>
          <Button appearance="primary" onClick={() => onSubmit(comment)} disabled={busy}>
            {busy ? 'Сохранение…' : 'Сохранить'}
          </Button>
        </>
      )}
    >
      <Field label="Комментарий к решению">
        <Textarea
          value={comment}
          onChange={(_, data) => setComment(data.value)}
          rows={4}
          resize="vertical"
          placeholder="Комментарий к решению"
        />
      </Field>
    </GovernanceDialog>
  );
};

export const RunMonitoringPage: React.FC = () => {
  const { pathname, search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const runId = resolveRunIdFromPath(pathname) ?? searchParams.get('runId') ?? undefined;
  const query = useMemo<RunMonitoringQuery>(
    () => ({
      modelVersionId: searchParams.get('modelVersionId') ?? undefined,
      projectId: searchParams.get('projectId') ?? undefined,
    }),
    [searchParams]
  );
  const recentRunsQuery = useRecentRunMonitoringRuns(
    { projectId: query.projectId, limit: 12 },
    !runId
  );
  const monitoringQuery = useRunMonitoring(runId, query);
  const stream = useRunMonitoringStream(runId, query, Boolean(runId));
  const retryMutation = useRetryFailureDiagnosticsRun();
  const actionMutation = useRunMonitoringAction();
  const decisionMutation = useRunMonitoringDecision();
  const scenarioDraftMutation = useCreateRunScenarioDraft();
  const [activeView, setActiveView] = useState<TimelineView>(searchParams.get('view') === 'dag' ? 'dag' : 'timeline');
  const [decision, setDecision] = useState<Decision | null>(null);
  const [eventFilter, setEventFilter] = useState<EventFilter>('all');
  const [eventSearch, setEventSearch] = useState('');
  const [selectedStepId, setSelectedStepId] = useState<string | null>(searchParams.get('step'));
  const [selectedEventId, setSelectedEventId] = useState<string | null>(searchParams.get('event'));
  const [selectedMetricKey, setSelectedMetricKey] = useState<string | null>(searchParams.get('metric'));
  const data = monitoringQuery.data;

  useEffect(() => {
    setActiveView(searchParams.get('view') === 'dag' ? 'dag' : 'timeline');
    setSelectedStepId(searchParams.get('step'));
    setSelectedEventId(searchParams.get('event'));
    setSelectedMetricKey(searchParams.get('metric'));
  }, [searchParams]);

  const updateMonitoringLink = (params: Record<string, string | null | undefined>) => {
    const next = new URLSearchParams(search);
    Object.entries(params).forEach(([key, value]) => {
      if (value?.trim()) {
        next.set(key, value.trim());
      } else {
        next.delete(key);
      }
    });
    const queryString = next.toString();
    navigate(`${pathname}${queryString ? `?${queryString}` : ''}`);
  };

  const handleViewChange = (view: TimelineView) => {
    setActiveView(view);
    updateMonitoringLink({ view: view === 'timeline' ? null : view });
  };

  const handleStepSelect = (stepId: string) => {
    setSelectedStepId(stepId);
    updateMonitoringLink({ step: stepId });
  };

  const handleEventSelect = (eventId: string) => {
    setSelectedEventId(eventId);
    updateMonitoringLink({ event: eventId });
  };

  const handleMetricSelect = (metricKey: string) => {
    setSelectedMetricKey(metricKey);
    updateMonitoringLink({ metric: metricKey });
  };

  const selectedStep = useMemo(() => {
    if (!data?.timeline?.steps?.length) {
      return null;
    }
    return (
      data.timeline.steps.find((step) => step.id === selectedStepId) ??
      data.timeline.steps.find((step) => step.title === selectedStepId) ??
      data.timeline.steps.find((step) => step.active) ??
      data.timeline.steps[0]
    );
  }, [data, selectedStepId]);
  const filteredEvents = useMemo(
    () =>
      data?.eventLog?.filter((event) => eventMatchesFilter(event, eventFilter) && eventMatchesSearch(event, eventSearch)) ?? [],
    [data, eventFilter, eventSearch]
  );

  const refresh = () => {
    void monitoringQuery.refetch();
  };

  const openArtifacts = () => {
    if (!runId) {
      return;
    }
    navigate(`/agentops/evidence-trace${buildSearch({ runId, ...query })}`);
  };

  const retryRun = async () => {
    if (!runId) {
      return;
    }
    try {
      const response = await retryMutation.mutateAsync({
        runId,
        payload: {
          retryFrom: 'failed_scenario',
          mode: 'same_configuration',
        },
      });
      toast.success('Повторный прогон запущен');
      if (response.runId) {
        navigate(`/agentops/runs/${encodeURIComponent(response.runId)}/monitoring`);
      }
    } catch {
      toast.error('Не удалось запустить повтор');
    }
  };

  const submitControlAction = async (action: 'pause' | 'resume' | 'cancel', comment: string, successMessage: string, errorMessage: string) => {
    if (!runId) {
      return;
    }
    try {
      const response = await actionMutation.mutateAsync({
        runId,
        payload: {
          projectId: query.projectId,
          action,
          comment,
          provenance: { source: 'run_monitoring_page' },
        },
      });
      toast.success(response.message ?? successMessage);
    } catch {
      toast.error(errorMessage);
    }
  };

  const pauseRun = async () => {
    await submitControlAction(
      'pause',
      'Пауза запрошена со страницы мониторинга',
      'Прогон поставлен на паузу',
      'Не удалось поставить прогон на паузу'
    );
  };

  const resumeRun = async () => {
    await submitControlAction(
      'resume',
      'Возобновление запрошено со страницы мониторинга',
      'Прогон возобновлен',
      'Не удалось возобновить прогон'
    );
  };

  const cancelRun = async () => {
    await submitControlAction(
      'cancel',
      'Отмена запрошена со страницы мониторинга',
      'Прогон отменен',
      'Не удалось отменить прогон'
    );
  };

  const createScenarioDraft = async () => {
    if (!runId) {
      return;
    }
    try {
      const response = await scenarioDraftMutation.mutateAsync({
        runId,
        payload: {
          projectId: query.projectId,
          checkType: 'regression',
          requireHumanApproval: true,
          compareWithBaseline: false,
          labels: { source: 'run_monitoring_page' },
        },
      });
      toast.success('Черновик сценария создан');
      const path = response.promotionContext?.scenarioBuilderPath;
      if (typeof path === 'string' && path.trim()) {
        navigate(path);
      } else if (response.draft?.draftId) {
        navigate(`/ai-agent-testing/scenarios/new?draftId=${encodeURIComponent(response.draft.draftId)}&sourceRunId=${encodeURIComponent(runId)}`);
      }
    } catch {
      toast.error('Не удалось создать сценарий');
    }
  };

  const submitDecision = async (comment: string) => {
    if (!runId || !decision) {
      return;
    }
    try {
      await decisionMutation.mutateAsync({
        runId,
        payload: {
          projectId: query.projectId,
          decision,
          comment: comment.trim() || undefined,
          reviewedAt: new Date().toISOString(),
          qualityStatus: decision === 'accepted' ? 'high' : 'needs_review',
          provenance: { source: 'run_monitoring_page' },
        },
      });
      setDecision(null);
      toast.success('Решение сохранено');
    } catch {
      toast.error('Не удалось сохранить решение');
    }
  };

  if (!runId) {
    return (
      <AgentOpsGovernanceTemplate title="Мониторинг тестового прогона" subtitle="Последние прогоны">
        <RecentRunsStartPage
          runs={recentRunsQuery.data?.runs ?? []}
          loading={recentRunsQuery.isLoading}
          emptyReason={recentRunsQuery.data?.emptyReason}
          onRefresh={() => void recentRunsQuery.refetch()}
          onOpen={(path) => navigate(path)}
        />
      </AgentOpsGovernanceTemplate>
    );
  }

  if (monitoringQuery.isLoading && !data) {
    return (
      <AgentOpsGovernanceTemplate title="Мониторинг тестового прогона" subtitle="Загрузка">
        <div className={styles.monitorPage}>
          <div className={styles.skeletonHeader} />
          <div className={styles.skeletonMeta} />
          <div className={styles.skeletonGrid} />
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (monitoringQuery.isError || !data) {
    return (
      <AgentOpsGovernanceTemplate title="Мониторинг тестового прогона" subtitle="Ошибка">
        <div className={styles.errorState}>
          <strong>Не удалось загрузить мониторинг</strong>
          <span>Запуск: {runId}</span>
          <Button type="button" className={styles.secondaryButton} onClick={refresh}>
            Повторить
          </Button>
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  return (
    <AgentOpsGovernanceTemplate
      title="Мониторинг тестового прогона"
      subtitle={runId}
      meta={(
        <>
          <span className={`${styles.statusPill} ${toneClass(data.header.tone)}`}>
            <span className={styles.statusDot} />
            {data.header.statusLabel}
          </span>
          <span className={`${styles.refreshState} ${data.header.stale ? styles.refreshStale : ''}`}>
            <RefreshCw size={14} />
            {streamStatusLabel(stream.status, data.pageState.freshnessSeconds)}
          </span>
        </>
      )}
      toolbar={(
        <Button type="button" className={styles.refreshButton} onClick={refresh} disabled={monitoringQuery.isFetching}>
          <RefreshCw size={15} className={monitoringQuery.isFetching ? styles.spin : undefined} />
          Обновить
        </Button>
      )}
    >
      <div className={styles.monitorPage}>
        <MetadataStrip data={data} />
        <div className={styles.monitorGrid}>
          <EventLog
            events={filteredEvents}
            totalEvents={data.eventLog.length}
            filter={eventFilter}
            search={eventSearch}
            selectedEventId={selectedEventId}
            onFilterChange={setEventFilter}
            onSearchChange={setEventSearch}
            onEventSelect={handleEventSelect}
          />
          <section className={styles.centerColumn}>
            <TimelinePanel
              data={data}
              activeView={activeView}
              onViewChange={handleViewChange}
              selectedStep={selectedStep}
              onStepSelect={handleStepSelect}
            />
            <DiagnosticsPanel data={data} />
            <PipelineComparisonPanel data={data} />
            <CurrentTaskPanel data={data} />
          </section>
          <RightRail
            data={data}
            onPause={pauseRun}
            pauseBusy={actionMutation.isPending}
            onResume={resumeRun}
            resumeBusy={actionMutation.isPending}
            onCancel={cancelRun}
            cancelBusy={actionMutation.isPending}
            onRetry={retryRun}
            retryBusy={retryMutation.isPending}
            onDecision={setDecision}
            decisionBusy={decisionMutation.isPending}
            onScenarioDraft={createScenarioDraft}
            scenarioDraftBusy={scenarioDraftMutation.isPending}
            onArtifacts={openArtifacts}
            selectedMetricKey={selectedMetricKey}
            onMetricSelect={handleMetricSelect}
          />
        </div>
      </div>
      {decision ? (
        <DecisionDialog
          decision={decision}
          onCancel={() => setDecision(null)}
          onSubmit={submitDecision}
          busy={decisionMutation.isPending}
        />
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

const RecentRunsStartPage: React.FC<{
  runs: RunMonitoringRecentRun[];
  loading: boolean;
  emptyReason?: string | null;
  onRefresh: () => void;
  onOpen: (path: string) => void;
}> = ({ runs, loading, emptyReason, onRefresh, onOpen }) => (
  <div className={styles.recentRunsPage}>
    <header className={styles.recentRunsHeader}>
      <div>
        <h1>Мониторинг тестового прогона</h1>
        <span>Выберите один из последних прогонов оценки</span>
      </div>
      <Button type="button" className={styles.refreshButton} onClick={onRefresh} disabled={loading}>
        <RefreshCw size={15} className={loading ? styles.spin : undefined} />
        Обновить
      </Button>
    </header>
    {loading ? (
      <div className={styles.skeletonGrid} />
    ) : runs.length ? (
      <section className={styles.recentRunsGrid} aria-label="Последние прогоны оценки">
        {runs.map((run) => (
          <article key={run.runId} className={styles.recentRunCard}>
            <header>
              <strong>{run.title}</strong>
              <span className={`${styles.statusPill} ${toneClass(run.tone)}`}>
                <span className={styles.statusDot} />
                {run.statusLabel}
              </span>
            </header>
            <dl>
              <div>
                <dt>Агент</dt>
                <dd>{display(run.agentName)}</dd>
              </div>
              <div>
                <dt>Модель</dt>
                <dd>{display(run.modelName)}</dd>
              </div>
              <div>
                <dt>Старт</dt>
                <dd>{formatDateTime(run.startedAt)}</dd>
              </div>
              <div>
                <dt>Длительность</dt>
                <dd>{formatDuration(run.durationMs)}</dd>
              </div>
              <div>
                <dt>Токены</dt>
                <dd>{formatNumber(run.totalTokens)}</dd>
              </div>
              <div>
                <dt>Стоимость</dt>
                <dd>{formatCost(run.costUsd)}</dd>
              </div>
            </dl>
            <Button
              type="button"
              className={styles.primaryButton}
              onClick={() => onOpen(run.monitoringPath ?? `/agentops/runs/${encodeURIComponent(run.runId)}/monitoring`)}
            >
              Открыть мониторинг
            </Button>
          </article>
        ))}
      </section>
    ) : (
      <div className={styles.emptyState}>
        <strong>Прогоны не найдены</strong>
        <span>{emptyReason ?? 'В модели чтения пока нет прогонов оценки для мониторинга.'}</span>
      </div>
    )}
  </div>
);

const RunMonitoringHeader: React.FC<{
  data: RunMonitoringResponse;
  streamStatus: string;
  onRefresh: () => void;
  refreshing: boolean;
}> = ({ data, streamStatus, onRefresh, refreshing }) => (
  <header className={styles.topHeader}>
    <div className={styles.brandMark} aria-hidden="true">
      <Activity size={20} />
    </div>
    <h1>Мониторинг тестового прогона</h1>
    <span className={`${styles.statusPill} ${toneClass(data.header.tone)}`}>
      <span className={styles.statusDot} />
      {data.header.statusLabel}
    </span>
    <div className={styles.headerSpacer} />
    <span className={`${styles.refreshState} ${data.header.stale ? styles.refreshStale : ''}`}>
      <RefreshCw size={14} />
      {streamStatusLabel(streamStatus, data.pageState.freshnessSeconds)}
      {data.header.stale ? ' · данные устарели' : ''}
    </span>
    <Button type="button" className={styles.refreshButton} onClick={onRefresh} disabled={refreshing} aria-label="Обновить сейчас">
      <RefreshCw size={15} className={refreshing ? styles.spin : undefined} />
      Обновить
    </Button>
  </header>
);

const MetadataStrip: React.FC<{ data: RunMonitoringResponse }> = ({ data }) => (
  <section className={styles.metaStrip} aria-label="Параметры прогона">
    {data.metadata.map((item) => (
      <div key={item.key} className={styles.metaItem}>
        <span>{item.label}</span>
        <strong className={toneClass(item.tone)}>{item.value}</strong>
        {item.secondary ? <small>{item.secondary}</small> : null}
      </div>
    ))}
  </section>
);

const EventLog: React.FC<{
  events: RunMonitoringEventItem[];
  totalEvents: number;
  filter: EventFilter;
  search: string;
  selectedEventId: string | null;
  onFilterChange: (filter: EventFilter) => void;
  onSearchChange: (search: string) => void;
  onEventSelect: (eventId: string) => void;
}> = ({ events, totalEvents, filter, search, selectedEventId, onFilterChange, onSearchChange, onEventSelect }) => (
  <aside className={styles.eventPanel}>
    <header className={styles.panelHeader}>
      <strong>Лог событий</strong>
      <span>{events.length} / {totalEvents}</span>
    </header>
    <div className={styles.eventTools}>
      <SearchBox
        className={styles.searchBox}
        size="medium"
        value={search}
        onChange={(event) => onSearchChange(event.target.value)}
        placeholder="Поиск события"
        aria-label="Поиск по событиям"
      />
      <div className={styles.eventFilters} aria-label="Фильтры событий">
        {eventFilters.map((item) => (
          <Button
            type="button"
            key={item.key}
            className={filter === item.key ? styles.activeFilter : undefined}
            onClick={() => onFilterChange(item.key)}
          >
            {item.label}
          </Button>
        ))}
      </div>
    </div>
    <div className={styles.eventList}>
      {events.length ? events.map((event) => {
        const Icon = eventIcons[event.icon] ?? Circle;
        return (
          <Button
            type="button"
            key={event.id}
            className={`${styles.eventRow} ${selectedEventId === event.id ? styles.eventRowSelected : ''}`}
            onClick={() => onEventSelect(event.id)}
            aria-pressed={selectedEventId === event.id}
          >
            <time>{event.timeLabel}</time>
            <div className={styles.eventRail}>
              <span className={`${styles.eventDot} ${toneClass(event.tone)}`}>
                <Icon size={12} />
              </span>
            </div>
            <div className={styles.eventContent}>
              <strong>{event.title}</strong>
              {event.details.slice(0, 3).map((detail) => (
                <small key={detail}>{detail}</small>
              ))}
            </div>
          </Button>
        );
      }) : <div className={styles.eventEmpty}>События по текущему фильтру не найдены.</div>}
    </div>
    <footer className={styles.eventFooter}>Показано: {events.length}</footer>
  </aside>
);

const TimelinePanel: React.FC<{
  data: RunMonitoringResponse;
  activeView: TimelineView;
  onViewChange: (view: TimelineView) => void;
  selectedStep: RunMonitoringPipelineStep | null;
  onStepSelect: (stepId: string) => void;
}> = ({ data, activeView, onViewChange, selectedStep, onStepSelect }) => (
  <section className={styles.timelinePanel}>
    <header className={styles.timelineTabs}>
      <Button
        type="button"
        className={activeView === 'timeline' ? styles.activeTab : undefined}
        onClick={() => onViewChange('timeline')}
      >
        Таймлайн
      </Button>
      <Button
        type="button"
        className={activeView === 'dag' ? styles.activeTab : undefined}
        onClick={() => onViewChange('dag')}
      >
        Граф
      </Button>
      <span className={styles.timelineSpacer} />
      <Button type="button" className={styles.iconButton} aria-label="Развернуть" title="Развернуть">
        <Maximize2 size={15} />
      </Button>
    </header>
    {activeView === 'timeline' ? <TimelineRuler data={data} /> : null}
    <div className={styles.dagCanvas} data-view={activeView}>
      {data.timeline.steps.map((step, index) => (
        <StepCard
          key={step.id}
          step={step}
          index={index}
          selected={selectedStep?.id === step.id}
          onSelect={onStepSelect}
        />
      ))}
    </div>
    <StepDetailsPanel step={selectedStep} />
  </section>
);

const TimelineRuler: React.FC<{ data: RunMonitoringResponse }> = ({ data }) => (
  <div className={styles.timelineRuler}>
    <div className={styles.tickRow}>
      {data.timeline.ticks.map((tick) => (
        <span key={`${tick.label}-${tick.timestamp}`}>{tick.label}</span>
      ))}
    </div>
    <div className={styles.segmentRail}>
      {data.timeline.segments.map((segment) => (
        <span
          key={segment.id}
          className={cspClassName({ flexGrow: Math.max(1, segment.progressPercent ?? 10) }, `${styles.segment} ${toneClass(segment.tone)}`)}
        />
      ))}
      <span  className={cspClassName({ left: `${clamp(data.timeline.overallProgressPercent)}%` }, styles.cursor)} />
    </div>
  </div>
);

const StepCard: React.FC<{
  step: RunMonitoringPipelineStep;
  index: number;
  selected: boolean;
  onSelect: (stepId: string) => void;
}> = ({ step, index, selected, onSelect }) => {
  const Icon = step.blocked ? AlertTriangle : step.active ? RefreshCw : step.progressPercent === 100 ? CheckCircle2 : Clock3;
  return (
    <Button
      type="button"
      className={cspClassName(stepGridStyle(index), `${styles.stepCard} ${toneClass(step.tone)} ${step.active ? styles.stepCardActive : ''} ${selected ? styles.stepCardSelected : ''}`)}
      onClick={() => onSelect(step.id)}
      aria-label={`Открыть детали шага ${step.title}`}
    >
      <header>
        <span className={styles.stepIcon}>
          <Icon size={16} className={step.active ? styles.spinSlow : undefined} />
        </span>
        <strong>{step.title}</strong>
      </header>
      <span className={styles.stepBadge}>{step.statusLabel}</span>
      <div className={styles.stepProgress}>
        <span>
          <i className={cspClassName({ width: `${clamp(step.progressPercent)}%` })} />
        </span>
        <b>{clamp(step.progressPercent)}%</b>
      </div>
      <dl className={styles.stepMeta}>
        <div>
          <dt>Старт:</dt>
          <dd>{step.startedAt ? new Date(step.startedAt).toLocaleTimeString('ru-RU') : '-'}</dd>
        </div>
        <div>
          <dt>Длительность:</dt>
          <dd>{formatDuration(step.durationMs)}</dd>
        </div>
      </dl>
      {step.counters.length ? <StepCounters counters={step.counters} /> : null}
    </Button>
  );
};

const StepDetailsPanel: React.FC<{ step: RunMonitoringPipelineStep | null }> = ({ step }) => (
  <section className={styles.stepDetailsPanel} aria-label="Детали шага">
    <header>
      <strong>Детали шага</strong>
      <span>{step ? step.statusLabel : 'Не выбран'}</span>
    </header>
    {step ? (
      <div className={styles.stepDetailsGrid}>
        <div>
          <span>Шаг</span>
          <strong>{step.title}</strong>
        </div>
        {(step.details?.length ? step.details : []).map((detail) => (
          <div key={`${detail.label}-${detail.value}`}>
            <span>{detail.label}</span>
            <strong className={toneClass(detail.tone)}>{detail.label.toLowerCase().includes('источник') ? displaySource(detail.value) : detail.value}</strong>
          </div>
        ))}
      </div>
    ) : (
      <div className={styles.stepDetailsEmpty}>Выберите шаг на графе выполнения.</div>
    )}
  </section>
);

const StepCounters: React.FC<{ counters: RunMonitoringCounter[] }> = ({ counters }) => (
  <div className={styles.counterBox}>
    {counters.map((counter) => (
      <div key={counter.key}>
        <span>{counter.label}</span>
        <strong className={toneClass(counter.tone)}>{counter.value}</strong>
      </div>
    ))}
  </div>
);

const CurrentTaskPanel: React.FC<{ data: RunMonitoringResponse }> = ({ data }) => {
  const [collapsed, setCollapsed] = useState(false);
  const task = data.currentTask;
  const bodyId = 'run-monitoring-current-task-body';
  const ToggleIcon = collapsed ? ChevronDown : ChevronUp;
  const toggleLabel = collapsed ? 'Развернуть текущую задачу' : 'Свернуть текущую задачу';

  if (!task.visible) {
    return (
      <section className={`${styles.currentTaskPanel} ${collapsed ? styles.currentTaskCollapsed : ''}`}>
        <header>
          <strong>Текущая задача</strong>
          <Button
            type="button"
            className={`${styles.iconButton} ${styles.currentTaskToggle}`}
            onClick={() => setCollapsed((value) => !value)}
            aria-expanded={!collapsed}
            aria-controls={bodyId}
            aria-label={toggleLabel}
            title={toggleLabel}
          >
            <ToggleIcon size={16} />
          </Button>
        </header>
        {collapsed ? null : (
          <div id={bodyId} className={styles.currentTaskEmpty}>
            Активная задача отсутствует.
          </div>
        )}
      </section>
    );
  }
  return (
    <section className={`${styles.currentTaskPanel} ${collapsed ? styles.currentTaskCollapsed : ''}`}>
      <header>
        <strong>Текущая задача</strong>
        <Button
          type="button"
          className={`${styles.iconButton} ${styles.currentTaskToggle}`}
          onClick={() => setCollapsed((value) => !value)}
          aria-expanded={!collapsed}
          aria-controls={bodyId}
          aria-label={toggleLabel}
          title={toggleLabel}
        >
          <ToggleIcon size={16} />
        </Button>
      </header>
      {collapsed ? null : <div id={bodyId} className={styles.currentTaskBody}>
        <div className={styles.currentTaskText}>
          <strong>{display(task.title)}</strong>
          <span>{display(task.description)}</span>
        </div>
        <div className={styles.currentTaskProgress}>
          <span>Прогресс задачи</span>
          <div>
            <i className={cspClassName({ width: `${clamp(task.progressPercent)}%` })} />
          </div>
          <strong>{clamp(task.progressPercent)}%</strong>
        </div>
        <div className={styles.currentTaskEta}>
          <span>Осталось времени</span>
          <strong>{formatEta(task.estimatedRemainingMs)}</strong>
        </div>
      </div>}
    </section>
  );
};

const DiagnosticsPanel: React.FC<{ data: RunMonitoringResponse }> = ({ data }) => {
  const diagnostics = data.diagnostics;
  if (!diagnostics) {
    return null;
  }
  return (
    <section className={styles.diagnosticsPanel}>
      <header>
        <strong>{diagnostics.title}</strong>
        <span className={toneClass(diagnostics.tone)}>{diagnostics.status}</span>
      </header>
      <p>{diagnostics.summary}</p>
      <div className={styles.diagnosticsGrid}>
        {diagnostics.findings.slice(0, 6).map((item) => (
          <div key={item.key}>
            <span>{item.label}</span>
            <strong className={toneClass(item.tone)}>{item.value}</strong>
            {item.sourceLabel ? <small>{displaySource(item.sourceLabel)}</small> : null}
          </div>
        ))}
      </div>
      {diagnostics.recommendedActions.length ? (
        <ul>
          {diagnostics.recommendedActions.map((action) => (
            <li key={action}>{action}</li>
          ))}
        </ul>
      ) : null}
    </section>
  );
};

const PipelineComparisonPanel: React.FC<{ data: RunMonitoringResponse }> = ({ data }) => {
  const comparison = data.pipelineComparison;
  if (!comparison) {
    return null;
  }
  return (
    <section className={styles.pipelineComparisonPanel}>
      <header>
        <strong>План / факт пайплайна</strong>
        <span className={toneClass(comparison.tone)}>{comparison.completenessPercent}%</span>
      </header>
      <div className={styles.pipelineSummary}>
        <div>
          <span>План</span>
          <strong>{comparison.plannedSteps}</strong>
        </div>
        <div>
          <span>Факт</span>
          <strong>{comparison.observedSteps}</strong>
        </div>
        <div>
          <span>Готово</span>
          <strong>{comparison.completedSteps}</strong>
        </div>
        <div>
          <span>Активно</span>
          <strong>{comparison.activeSteps}</strong>
        </div>
        <div>
          <span>Блоки</span>
          <strong className={comparison.blockedSteps > 0 ? toneClass('danger') : undefined}>{comparison.blockedSteps}</strong>
        </div>
        <div>
          <span>Расхождения</span>
          <strong className={(comparison.missingSteps + comparison.unexpectedSteps) > 0 ? toneClass('warning') : undefined}>
            {comparison.missingSteps + comparison.unexpectedSteps}
          </strong>
        </div>
      </div>
      {comparison.items.length ? (
        <div className={styles.pipelineRows}>
          {comparison.items.map((item) => (
            <div key={item.key}>
              <span>{item.label}</span>
              <small>{display(item.plannedStatus)} / {display(item.actualStatus)}</small>
              <b className={toneClass(item.tone)}>{display(item.deltaLabel)}</b>
            </div>
          ))}
        </div>
      ) : null}
    </section>
  );
};

const RightRail: React.FC<{
  data: RunMonitoringResponse;
  onPause: () => void;
  pauseBusy: boolean;
  onResume: () => void;
  resumeBusy: boolean;
  onCancel: () => void;
  cancelBusy: boolean;
  onRetry: () => void;
  retryBusy: boolean;
  onDecision: (decision: Decision) => void;
  decisionBusy: boolean;
  onScenarioDraft: () => void;
  scenarioDraftBusy: boolean;
  onArtifacts: () => void;
  selectedMetricKey: string | null;
  onMetricSelect: (metricKey: string) => void;
}> = ({
  data,
  onPause,
  pauseBusy,
  onResume,
  resumeBusy,
  onCancel,
  cancelBusy,
  onRetry,
  retryBusy,
  onDecision,
  decisionBusy,
  onScenarioDraft,
  scenarioDraftBusy,
  onArtifacts,
  selectedMetricKey,
  onMetricSelect,
}) => {
  const selectedMetric =
    data.metricRail.tiles.find((tile) => tile.key === selectedMetricKey) ??
    data.metricRail.tiles[0] ??
    null;

  return (
    <aside className={styles.rightRail}>
      <section className={styles.actionsPanel}>
        <strong>Управление прогоном</strong>
        <ActionButton action={data.actions.pause} onClick={onPause} busy={pauseBusy} />
        {data.actions.resume ? <ActionButton action={data.actions.resume} onClick={onResume} busy={resumeBusy} /> : null}
        {data.actions.cancel ? <ActionButton action={data.actions.cancel} onClick={onCancel} busy={cancelBusy} /> : null}
        <ActionButton action={data.actions.retry} onClick={onRetry} busy={retryBusy} />
        <ActionButton action={data.actions.approve} onClick={() => onDecision('accepted')} busy={decisionBusy} />
        <ActionButton action={data.actions.reject} onClick={() => onDecision('rejected')} busy={decisionBusy} />
        {data.actions.scenarioDraft ? (
          <ActionButton action={data.actions.scenarioDraft} onClick={onScenarioDraft} busy={scenarioDraftBusy} />
        ) : null}
        <ActionButton action={data.actions.artifacts} onClick={onArtifacts} />
      </section>
      <section className={styles.metricGrid}>
        {data.metricRail.tiles.map((tile) => (
          <MetricTile
            key={tile.key}
            tile={tile}
            selected={selectedMetric?.key === tile.key}
            onSelect={() => onMetricSelect(tile.key)}
          />
        ))}
      </section>
      <MetricExplanation tile={selectedMetric} />
      <DecisionHistoryPanel items={data.decisionHistory ?? []} />
      <section className={styles.baselinePanel}>
        <strong>{data.metricRail.baselineComparison.title}</strong>
        <div className={`${styles.baselineValue} ${toneClass(data.metricRail.baselineComparison.tone)}`}>
          {data.metricRail.baselineComparison.value}
        </div>
        <span>{data.metricRail.baselineComparison.label}</span>
        <Sparkline values={data.metricRail.baselineComparison.sparkline} tone={data.metricRail.baselineComparison.tone} />
        <small>{data.metricRail.baselineComparison.footer}</small>
        {data.metricRail.baselineComparison.explanation ? <small>{data.metricRail.baselineComparison.explanation}</small> : null}
      </section>
      <RunComparisonPanel items={data.runComparison ?? []} />
    </aside>
  );
};

const ActionButton: React.FC<{ action: RunMonitoringActionButton; onClick?: () => void; busy?: boolean }> = ({
  action,
  onClick,
  busy = false,
}) => {
  if (!action.visible) {
    return null;
  }
  const Icon = actionIcons[action.icon] ?? Circle;
  return (
    <div className={styles.actionItem}>
      <Button
        type="button"
        className={`${styles.actionButton} ${toneClass(action.tone)}`}
        onClick={onClick}
        disabled={!action.enabled || busy}
        title={!action.enabled ? action.disabledReason ?? undefined : undefined}
        aria-label={action.label}
      >
        <Icon size={16} />
        <span>{busy ? 'Выполняется...' : action.label}</span>
      </Button>
      {!action.enabled && action.disabledReason ? <small>{action.disabledReason}</small> : null}
    </div>
  );
};

const MetricTile: React.FC<{ tile: RunMonitoringMetricTile; selected: boolean; onSelect: () => void }> = ({
  tile,
  selected,
  onSelect,
}) => (
  <article className={`${styles.metricTile} ${selected ? styles.metricTileSelected : ''}`}>
    <header>
      <span>{tile.title}</span>
      <Button
        type="button"
        className={styles.metricInfoButton}
        onClick={onSelect}
        title={tile.description ?? undefined}
        aria-label={`Описание метрики ${tile.title}`}
      >
        <Info size={12} />
      </Button>
    </header>
    <strong>{tile.value}</strong>
    {tile.delta ? <small className={toneClass(tile.tone)}>{tile.delta}</small> : <small>{tile.deltaLabel}</small>}
    <Sparkline values={tile.sparkline} tone={tile.tone} />
  </article>
);

const MetricExplanation: React.FC<{ tile: RunMonitoringMetricTile | null }> = ({ tile }) => {
  if (!tile) {
    return null;
  }
  return (
    <section className={styles.explainPanel} aria-label="Пояснение метрики">
      <strong>{tile.title}</strong>
      <p>{tile.description ?? 'Описание метрики недоступно.'}</p>
      <dl>
        <div>
          <dt>Источник</dt>
          <dd>{displaySource(tile.sourceLabel)}</dd>
        </div>
        <div>
          <dt>Дата источника</dt>
          <dd>{display(tile.sourceObservedAt)}</dd>
        </div>
        {tile.missingReason ? (
          <div>
            <dt>Причина н/д</dt>
            <dd>{tile.missingReason}</dd>
          </div>
        ) : null}
        <div>
          <dt>Направление</dt>
          <dd>{display(tile.directionLabel)}</dd>
        </div>
        <div>
          <dt>Дельта</dt>
          <dd className={toneClass(tile.tone)}>{display(tile.delta ?? tile.deltaLabel)}</dd>
        </div>
      </dl>
    </section>
  );
};

const DecisionHistoryPanel: React.FC<{ items: NonNullable<RunMonitoringResponse['decisionHistory']> }> = ({ items }) => (
  <section className={styles.decisionPanel}>
    <strong>История решений</strong>
    {items.length ? (
      items.map((item) => (
        <article key={`${item.decision}-${item.reviewedAt ?? item.reviewerId}`} className={styles.decisionItem}>
          <span className={toneClass(item.tone)}>{item.decisionLabel}</span>
          <small>{display(item.reviewerId)} · {item.reviewedAt ? new Date(item.reviewedAt).toLocaleString('ru-RU') : '-'}</small>
          {item.comment ? <p>{item.comment}</p> : null}
          {item.score !== undefined && item.score !== null ? <small>Оценка: {item.score}</small> : null}
        </article>
      ))
    ) : (
      <small>Решения оператора пока не зафиксированы.</small>
    )}
  </section>
);

const RunComparisonPanel: React.FC<{ items: NonNullable<RunMonitoringResponse['runComparison']> }> = ({ items }) => {
  if (!items.length) {
    return null;
  }
  return (
    <section className={styles.comparisonPanel}>
      <strong>Сравнение с базовой линией</strong>
      {items.map((item) => (
        <div key={item.key} className={styles.comparisonRow}>
          <span>{item.label}</span>
          <small>{display(item.currentValue)} / {display(item.baselineValue)}</small>
          <b className={toneClass(item.tone)}>{display(item.delta)}</b>
        </div>
      ))}
    </section>
  );
};

const Sparkline: React.FC<{ values: number[]; tone?: RunMonitoringTone | null }> = ({ values, tone }) => {
  const points = sparklinePoints(values);
  return (
    <svg className={`${styles.sparkline} ${toneClass(tone)}`} viewBox="0 0 92 34" role="img" aria-label="Тренд">
      {points ? <polyline points={points} /> : <line x1="0" x2="92" y1="26" y2="26" />}
    </svg>
  );
};
