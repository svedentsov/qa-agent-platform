import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Checkbox, Select } from '../../components';
import { PageHeader } from '../../components/containers';
import { platformToast as toast } from '../../components/toast';
import {
  Activity,
  ArrowLeft,
  ChevronLeft,
  ChevronRight,
  ExternalLink,
  RefreshCw,
  TriangleAlert,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { rerunAIAgentTestingRun } from './api';
import type {
  RuntimeDiagnosticsAction,
  RuntimeDiagnosticsEventFilter,
  RuntimeDiagnosticsEventRow,
  RuntimeDiagnosticsQuery,
  RuntimeDiagnosticsResponse,
} from './types';
import {
  ChartPanel,
  DetailsDrawer,
  EventTable,
  KpiCard,
  LoadingState,
  PlanFactTimeline,
} from './components/RuntimeDiagnosticsMainPanels';
import { RightRail } from './components/RuntimeDiagnosticsRightRail';
import {
  filterPatch,
  hasEventFilter,
  initialFilters,
  runtimeDiagnosticsQueryKey,
  runtimeLabel,
  useRuntimeDiagnostics,
  type EventFilters,
} from './components/runtimeDiagnosticsState';
import {
  formatDate,
  toneClass,
} from './components/runtimeDiagnosticsUi';
import styles from './AIAgentTestingRuntimeDiagnosticsPage.module.css';

interface Props {
  runId: string;
}

export const AIAgentTestingRuntimeDiagnosticsPage: React.FC<Props> = ({ runId }) => {
  const { search, navigate } = useRouter();
  const queryClient = useQueryClient();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const [filters, setFilters] = useState<EventFilters>(initialFilters);
  const [selectedEvent, setSelectedEvent] = useState<RuntimeDiagnosticsEventRow | null>(null);
  const [autoRefresh, setAutoRefresh] = useState(true);
  const query: RuntimeDiagnosticsQuery = useMemo(() => ({
    modelVersionId: searchParams.get('modelVersionId') || undefined,
    projectId: searchParams.get('projectId') || undefined,
    baselineRunId: searchParams.get('baselineRunId') || undefined,
    includeTracePayload: Boolean(selectedEvent),
    eventSource: filters.eventSource === 'all' ? undefined : filters.eventSource,
    eventType: filters.eventType === 'all' ? undefined : filters.eventType,
    eventStatus: filters.eventStatus === 'all' ? undefined : filters.eventStatus,
    search: filters.search || undefined,
    page: filters.page,
    size: filters.size,
    sort: filters.sort,
  }), [filters, searchParams, selectedEvent]);

  const diagnosticsQuery = useRuntimeDiagnostics(runId, query, autoRefresh);

  useEffect(() => {
    const endpoint = diagnosticsQuery.data?.pageState.sseEndpoint;
    if (!autoRefresh || !endpoint || diagnosticsQuery.data?.pageState.terminal) {
      return undefined;
    }
    const source = new EventSource(endpoint);
    source.onmessage = (event) => {
      try {
        const nextDiagnostics = JSON.parse(event.data) as RuntimeDiagnosticsResponse;
        queryClient.setQueryData(runtimeDiagnosticsQueryKey(runId, query), nextDiagnostics);
      } catch {
        source.close();
      }
    };
    source.addEventListener('diagnostics-terminal', (event) => {
      try {
        const nextDiagnostics = JSON.parse((event as MessageEvent).data) as RuntimeDiagnosticsResponse;
        queryClient.setQueryData(runtimeDiagnosticsQueryKey(runId, query), nextDiagnostics);
      } finally {
        source.close();
      }
    });
    source.onerror = () => {
      source.close();
    };
    return () => source.close();
  }, [autoRefresh, diagnosticsQuery.data?.pageState.sseEndpoint, diagnosticsQuery.data?.pageState.terminal, query, queryClient, runId]);

  const rerunMutation = useMutation({
    mutationFn: () => rerunAIAgentTestingRun(runId),
    onSuccess: (run) => {
      toast.success('Повторный прогон поставлен в очередь');
      void queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      if (run.runId) {
        navigate(`/ai-agent-testing/runs/${encodeURIComponent(run.runId)}/diagnostics`);
      }
    },
    onError: () => toast.error('Не удалось повторить прогон'),
  });

  const updateFilters = (patch: Partial<EventFilters>) => {
    setFilters((current) => ({ ...current, ...patch }));
  };

  const applyEventFilter = (filter?: RuntimeDiagnosticsEventFilter | null) => {
    if (!hasEventFilter(filter)) {
      return;
    }
    updateFilters(filterPatch(filter));
    window.requestAnimationFrame(() => {
      const eventsSection = document.getElementById('events');
      if (typeof eventsSection?.scrollIntoView === 'function') {
        eventsSection.scrollIntoView({ behavior: 'smooth', block: 'start' });
      }
    });
  };

  const openPath = (path?: string | null) => {
    if (path) {
      navigate(path);
    }
  };

  const onAction = (action: RuntimeDiagnosticsAction) => {
    if (!action.enabled) {
      return;
    }
    if (action.key === 'retryRun') {
      rerunMutation.mutate();
      return;
    }
    if (action.path) {
      navigate(action.path);
    }
  };

  if (diagnosticsQuery.isLoading) {
    return (
      <div className={styles.page} data-agent-testing-page="runtime-diagnostics">
        <PageHeader
          title="Диагностика выполнения"
          subtitle={`Загружаем диагностику запуска ${runId}`}
          actions={(
            <Button className={styles.secondaryButton} type="button" onClick={() => navigate(`/ai-agent-testing/runs/${encodeURIComponent(runId)}`)}>
              <ArrowLeft size={16} />
              Детали
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <LoadingState />
        </div>
      </div>
    );
  }

  if (diagnosticsQuery.isError || !diagnosticsQuery.data) {
    return (
      <div className={styles.page} data-agent-testing-page="runtime-diagnostics">
        <PageHeader
          title="Диагностика выполнения"
          subtitle={`Запуск ${runId}`}
          actions={(
            <Button className={styles.secondaryButton} type="button" onClick={() => navigate(`/ai-agent-testing/runs/${encodeURIComponent(runId)}`)}>
              <ArrowLeft size={16} />
              Детали
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <section className={styles.errorState}>
            <TriangleAlert size={24} />
            <h1>Диагностика запуска недоступна</h1>
            <p>Повторите запрос или вернитесь к деталям прогона.</p>
            <div className={styles.headerActions}>
              <Button className={styles.secondaryButton} type="button" onClick={() => navigate(`/ai-agent-testing/runs/${encodeURIComponent(runId)}`)}>
                <ArrowLeft size={16} />
                Детали прогона
              </Button>
              <Button className={styles.primaryButton} type="button" onClick={() => diagnosticsQuery.refetch()}>
                <RefreshCw size={16} />
                Повторить
              </Button>
            </div>
          </section>
        </div>
      </div>
    );
  }

  const diagnostics = diagnosticsQuery.data;
  const header = diagnostics.header;

  return (
    <div className={styles.page} data-agent-testing-page="runtime-diagnostics">
      <PageHeader
        title="Диагностика выполнения"
        subtitle={`${formatDate(header.startedAt)} · ${header.durationText || 'длительность н/д'} · ${header.environment || 'среда н/д'} · ${header.agentName || 'агент н/д'}`}
        actions={(
          <>
              <span className={`${styles.statusPill} ${toneClass(header.live ? 'info' : diagnostics.rightRail.finalVerdict.tone)}`}>
                {header.statusLabel}
              </span>
            <Button className={styles.secondaryButton} type="button" onClick={() => navigate(`/ai-agent-testing/runs/${encodeURIComponent(runId)}`)}>
              <ArrowLeft size={16} />
              Детали
            </Button>
          </>
        )}
      />
      <div className={styles.content} data-agent-testing-body="true">
        <div className={styles.commandBar} data-agent-testing-toolbar="true">
          <div className={styles.headerActions}>
            <Select
              className={styles.runSelect}
              value={header.runId}
              options={[{ value: header.runId, label: header.runDisplayName }]}
              onChange={() => undefined}
              aria-label="Текущий запуск"
            />
            <Button className={styles.iconButton} type="button" aria-label="Предыдущий запуск" disabled><ChevronLeft size={16} /></Button>
            <Button className={styles.iconButton} type="button" aria-label="Следующий запуск" disabled><ChevronRight size={16} /></Button>
          </div>
        </div>

        <nav className={styles.tabs} aria-label="Разделы диагностики">
          {diagnostics.tabs.map((tab) => (
            <Button
              key={tab.key}
              type="button"
              className={tab.active ? styles.tabActive : ''}
              disabled={!tab.enabled}
              onClick={() => tab.targetRoute && tab.targetRoute.startsWith('/') ? navigate(tab.targetRoute) : undefined}
            >
              {tab.label}
              {typeof tab.badgeCount === 'number' ? <span>{tab.badgeCount}</span> : null}
            </Button>
          ))}
        </nav>

        {diagnostics.pageState.warnings.length ? (
          <section className={styles.warningBanner}>
            <TriangleAlert size={16} />
            <span>{diagnostics.pageState.warnings.join(' · ')}</span>
          </section>
        ) : null}

        <section className={styles.layoutGrid}>
          <div className={styles.mainColumn}>
            <PlanFactTimeline steps={diagnostics.planFact.steps} onApplyFilter={applyEventFilter} onOpenPath={openPath} />

            <section className={styles.kpiGrid} id="kpis">
              {diagnostics.kpis.cards.map((card) => <KpiCard key={card.key} card={card} onApplyFilter={applyEventFilter} />)}
            </section>

            {diagnostics.insights?.emptyStates?.length ? (
              <section className={styles.emptyStateGrid} aria-label="Пустые состояния источников данных">
                {diagnostics.insights.emptyStates.map((state) => (
                  <article key={state.key} className={`${styles.emptyStateCard} ${toneClass(state.tone)}`}>
                    <strong>{state.title}</strong>
                    <p>{state.reason}</p>
                    {state.actionPath ? (
                      <Button type="button" className={styles.secondaryButton} onClick={() => openPath(state.actionPath)}>
                        <ExternalLink size={16} />
                        {state.actionLabel || 'Открыть'}
                      </Button>
                    ) : null}
                  </article>
                ))}
              </section>
            ) : null}

            <EventTable
              diagnostics={diagnostics}
              filters={filters}
              onFilterChange={updateFilters}
              onSelectEvent={setSelectedEvent}
            />

            <section className={styles.chartsGrid}>
              <ChartPanel chart={diagnostics.charts.eventSources} />
              <ChartPanel chart={diagnostics.charts.latencyDistribution} />
              <ChartPanel chart={diagnostics.charts.tokenUsage} />
              <ChartPanel chart={diagnostics.charts.qualityTrend} />
            </section>
          </div>

          <RightRail
            diagnostics={diagnostics}
            onAction={onAction}
            onApplyFilter={applyEventFilter}
            onOpenPath={openPath}
            actionPending={rerunMutation.isPending}
          />
        </section>

        <Checkbox
          className={styles.autoRefreshToggle}
          checked={autoRefresh}
          onChange={(event) => setAutoRefresh(event.target.checked)}
        >
          <span>Автообновление <Activity size={15} aria-hidden="true" /></span>
        </Checkbox>
      </div>
      <DetailsDrawer event={selectedEvent} onClose={() => setSelectedEvent(null)} onOpenPath={openPath} />
    </div>
  );
};
