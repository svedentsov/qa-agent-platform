import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  Activity,
  ArrowLeft,
  BarChart3,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Circle,
  CircleCheck,
  CircleX,
  Columns3,
  ExternalLink,
  GitCompare,
  Info,
  MoreVertical,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Timer,
  TriangleAlert,
  X,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { getRuntimeDiagnostics, rerunAIAgentTestingRun } from './api';
import {
  RuntimeDiagnosticsAction,
  RuntimeDiagnosticsActionableRecommendation,
  RuntimeDiagnosticsChart,
  RuntimeDiagnosticsDiagnosticInsight,
  RuntimeDiagnosticsEventRow,
  RuntimeDiagnosticsEventFilter,
  RuntimeDiagnosticsFilterOption,
  RuntimeDiagnosticsKpiCard,
  RuntimeDiagnosticsQuery,
  RuntimeDiagnosticsResponse,
  RuntimeDiagnosticsTimelineStep,
  RuntimeDiagnosticsTriggeredRule,
} from './types';
import styles from './AIAgentTestingRuntimeDiagnosticsPage.module.css';

interface Props {
  runId: string;
}

type EventFilters = {
  eventSource: string;
  eventType: string;
  eventStatus: string;
  search: string;
  page: number;
  size: number;
  sort: string;
};

const toneClass = (tone?: string | null): string => {
  const normalized = (tone || '').toLowerCase();
  if (['success', 'pass', 'ok'].includes(normalized)) return styles.toneSuccess;
  if (['warning', 'warn'].includes(normalized)) return styles.toneWarning;
  if (['danger', 'error', 'fail'].includes(normalized)) return styles.toneDanger;
  if (['info', 'running'].includes(normalized)) return styles.toneInfo;
  return styles.toneNeutral;
};

const statusIcon = (tone?: string | null) => {
  const normalized = (tone || '').toLowerCase();
  if (normalized === 'success') return <CircleCheck size={18} />;
  if (normalized === 'warning') return <TriangleAlert size={18} />;
  if (normalized === 'danger') return <CircleX size={18} />;
  if (normalized === 'info') return <Info size={18} />;
  return <Circle size={18} />;
};

const formatDate = (value?: string | null): string => {
  if (!value) return 'н/д';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'н/д';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
};

const compact = (value?: string | null): string => {
  if (!value) return 'н/д';
  return value.length > 18 ? `${value.slice(0, 8)}...${value.slice(-4)}` : value;
};

const numberValue = (value?: number | null): number => (
  typeof value === 'number' && Number.isFinite(value) ? value : 0
);

const maxChartValue = (chart: RuntimeDiagnosticsChart): number => (
  Math.max(1, ...chart.points.map((point) => numberValue(point.value)))
);

const jsonPreview = (value: unknown): string => {
  if (!value || typeof value !== 'object' || Object.keys(value as Record<string, unknown>).length === 0) {
    return 'Данные события не включены в текущий ответ. Включите расширенные детали в запросе, если нужен сырой контекст.';
  }
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return String(value);
  }
};

const hasEventFilter = (filter?: RuntimeDiagnosticsEventFilter | null): boolean => Boolean(
  filter && (filter.eventSource || filter.eventType || filter.eventStatus || filter.search)
);

const filterPatch = (filter?: RuntimeDiagnosticsEventFilter | null): Partial<EventFilters> => ({
  eventSource: filter?.eventSource || 'all',
  eventType: filter?.eventType || 'all',
  eventStatus: filter?.eventStatus || 'all',
  search: filter?.search || '',
  page: 0,
});

const initialFilters: EventFilters = {
  eventSource: 'all',
  eventType: 'all',
  eventStatus: 'all',
  search: '',
  page: 0,
  size: 50,
  sort: 'occurredAt,asc',
};

const runtimeDiagnosticsQueryKey = (runId: string, query: RuntimeDiagnosticsQuery) => (
  ['ai-agent-testing', 'runtime-diagnostics', runId, query] as const
);

const runtimeLabel = (label: string): string => {
  if (label === 'Тестирование AI-агентов') return 'Тестирование ИИ-агентов';
  return label;
};

const useRuntimeDiagnostics = (
  runId: string,
  query: RuntimeDiagnosticsQuery,
  autoRefresh: boolean
) => useQuery<RuntimeDiagnosticsResponse>({
  queryKey: runtimeDiagnosticsQueryKey(runId, query),
  queryFn: () => getRuntimeDiagnostics(runId, query),
  enabled: Boolean(runId),
  refetchInterval: (queryState) => (
    autoRefresh && queryState.state.data?.pageState.streamRecommended
      ? queryState.state.data?.pageState.refreshIntervalMs || 2000
      : false
  ),
});

const SelectFilter: React.FC<{
  label: string;
  value: string;
  options: RuntimeDiagnosticsFilterOption[];
  onChange: (value: string) => void;
}> = ({ label, value, options, onChange }) => (
  <label className={styles.filterSelect}>
    <span>{label}</span>
    <select value={value} onChange={(event) => onChange(event.target.value)}>
      <option value="all">Все</option>
      {options.map((option) => (
        <option key={option.value} value={option.value}>
          {option.label} ({option.count})
        </option>
      ))}
    </select>
  </label>
);

const KpiCard: React.FC<{
  card: RuntimeDiagnosticsKpiCard;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
}> = ({ card, onApplyFilter }) => (
  <button
    type="button"
    className={`${styles.kpiCard} ${toneClass(card.severity)}`}
    onClick={() => onApplyFilter(card.eventFilter)}
    disabled={!hasEventFilter(card.eventFilter)}
    title={hasEventFilter(card.eventFilter) ? 'Показать связанные события' : card.title}
  >
    <div className={styles.kpiTop}>
      <span>{card.title}</span>
      {statusIcon(card.severity)}
    </div>
    <strong>{card.value}{card.unit ? <small>{card.unit}</small> : null}</strong>
    <p>{card.subtitle || card.expectedText || 'Порог не задан'}</p>
    {card.baselineDelta ? <em className={toneClass(card.baselineDelta.tone)}>{card.baselineDelta.deltaText}</em> : null}
  </button>
);

const TimelineStep: React.FC<{
  step: RuntimeDiagnosticsTimelineStep;
  index: number;
  count: number;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
  onOpenPath: (path?: string | null) => void;
}> = ({
  step,
  index,
  count,
  onApplyFilter,
  onOpenPath,
}) => {
  const left = count <= 1 ? 50 : 8 + (index / (count - 1)) * 84;
  const clickable = hasEventFilter(step.eventFilter) || Boolean(step.inspectorPath);
  return (
    <button
      type="button"
      className={styles.timelineStep}
      style={{ left: `${left}%` }}
      disabled={!clickable}
      onClick={() => (hasEventFilter(step.eventFilter) ? onApplyFilter(step.eventFilter) : onOpenPath(step.inspectorPath))}
      title={clickable ? 'Показать события шага' : step.title}
    >
      <span className={styles.stepTitle} title={step.title}>{step.order}. {step.title}</span>
      <span className={styles.planMarker} title={`План: ${step.plannedLabel || '-'}`} />
      <span className={`${styles.factMarker} ${toneClass(step.severity)}`} title={`Факт: ${step.actualLabel || '-'}`} />
      <span className={`${styles.deviation} ${toneClass(step.severity)}`}>{step.deviationText || '-'}</span>
    </button>
  );
};

const PlanFactTimeline: React.FC<{
  steps: RuntimeDiagnosticsTimelineStep[];
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
  onOpenPath: (path?: string | null) => void;
}> = ({ steps, onApplyFilter, onOpenPath }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <div>
        <h2>План и факт: выполнение сценария</h2>
        <p>Плановая линия сравнивается с фактическими событиями трассы выполнения.</p>
      </div>
      <button className={styles.iconButton} type="button" aria-label="Развернуть таймлайн" title="Развернуть таймлайн">
        <SlidersHorizontal size={16} />
      </button>
    </div>
    <div className={styles.timelineScroll}>
      <div className={styles.timelineCanvas}>
        <div className={styles.timelineLabels}>
          <span>План</span>
          <span>Факт</span>
          <span>Δ</span>
        </div>
        <div className={styles.planLine} />
        <div className={styles.factLine} />
        {steps.map((step, index) => (
          <TimelineStep
            key={`${step.stepKey}-${step.order}`}
            step={step}
            index={index}
            count={steps.length}
            onApplyFilter={onApplyFilter}
            onOpenPath={onOpenPath}
          />
        ))}
        {!steps.length ? <div className={styles.emptyInline}>Нет данных plan/fact для этого запуска.</div> : null}
      </div>
    </div>
  </section>
);

const EventTable: React.FC<{
  diagnostics: RuntimeDiagnosticsResponse;
  filters: EventFilters;
  onFilterChange: (patch: Partial<EventFilters>) => void;
  onSelectEvent: (event: RuntimeDiagnosticsEventRow) => void;
  onOpenPath: (path?: string | null) => void;
}> = ({ diagnostics, filters, onFilterChange, onSelectEvent }) => {
  const { events } = diagnostics;
  return (
    <section className={styles.panel} id="events">
      <div className={styles.eventHeader}>
        <div>
          <h2>События выполнения</h2>
          <p>{events.pagination.totalElements} событий после фильтрации</p>
        </div>
        <div className={styles.eventHeaderActions}>
          <button className={styles.secondaryButton} type="button" onClick={() => onFilterChange({ page: 0 })}>
            <RefreshCw size={15} />
            Обновить
          </button>
          <button className={styles.iconButton} type="button" aria-label="Настроить колонки" title="Настроить колонки">
            <Columns3 size={16} />
          </button>
        </div>
      </div>
      <div className={styles.filtersRow}>
        <label className={styles.searchBox}>
          <Search size={16} />
          <input
            value={filters.search}
            onChange={(event) => onFilterChange({ search: event.target.value, page: 0 })}
            placeholder="Поиск по событиям..."
          />
        </label>
        <SelectFilter
          label="Источник"
          value={filters.eventSource}
          options={events.filters.sources}
          onChange={(value) => onFilterChange({ eventSource: value, page: 0 })}
        />
        <SelectFilter
          label="Тип"
          value={filters.eventType}
          options={events.filters.eventTypes}
          onChange={(value) => onFilterChange({ eventType: value, page: 0 })}
        />
        <SelectFilter
          label="Статус данных"
          value={filters.eventStatus}
          options={events.filters.statuses}
          onChange={(value) => onFilterChange({ eventStatus: value, page: 0 })}
        />
      </div>
      <div className={styles.tableWrap}>
        {events.pagination.totalElements > 500 ? (
          <div className={styles.virtualizedNotice}>Большой журнал открыт постранично: отображается {events.rows.length} из {events.pagination.totalElements} событий.</div>
        ) : null}
        <table className={styles.eventsTable} aria-rowcount={events.pagination.totalElements}>
          <thead>
            <tr>
              <th>Время</th>
              <th>Шаг</th>
              <th>Источник</th>
              <th>Тип события</th>
              <th>Данные</th>
              <th>Сводка / данные</th>
              <th>Доказательства</th>
              <th>Теги</th>
              <th aria-label="Действия" />
            </tr>
          </thead>
          <tbody>
            {events.rows.map((event) => (
              <tr key={event.id}>
                <td className={styles.mono}>{event.timeText || '-'}</td>
                <td><span title={event.stepTitle}>{event.stepTitle}</span></td>
                <td>{event.source}</td>
                <td className={styles.mono}>{event.eventType}</td>
                <td>
                  <span className={`${styles.statusPill} ${toneClass(event.severity)}`}>{event.payloadStatusLabel}</span>
                </td>
                <td className={styles.summaryCell}>{event.payloadSummary || '-'}</td>
                <td>
                  <div className={styles.linkStack}>
                    {event.evidenceLinks.slice(0, 2).map((link) => <span key={link.id}>{link.label}</span>)}
                  </div>
                </td>
                <td>
                  <div className={styles.tagStack}>
                    {event.tags.slice(0, 2).map((tag) => <span key={tag}>{tag}</span>)}
                    {event.tags.length > 2 ? <span>+{event.tags.length - 2}</span> : null}
                  </div>
                </td>
                <td>
                  <button className={styles.iconButton} type="button" aria-label="Открыть детали события" onClick={() => onSelectEvent(event)}>
                    <MoreVertical size={15} />
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {!events.rows.length ? <div className={styles.emptyInline}>События выполнения не найдены.</div> : null}
      </div>
      <div className={styles.pagination}>
        <span>{events.pagination.totalElements ? `${events.pagination.page + 1} / ${Math.max(1, events.pagination.totalPages)}` : '0 / 0'}</span>
        <div>
          <button className={styles.iconButton} type="button" disabled={events.pagination.first} onClick={() => onFilterChange({ page: Math.max(0, filters.page - 1) })} aria-label="Предыдущая страница">
            <ChevronLeft size={16} />
          </button>
          <button className={styles.iconButton} type="button" disabled={events.pagination.last} onClick={() => onFilterChange({ page: filters.page + 1 })} aria-label="Следующая страница">
            <ChevronRight size={16} />
          </button>
        </div>
      </div>
    </section>
  );
};

const RulesList: React.FC<{ rules: RuntimeDiagnosticsTriggeredRule[] }> = ({ rules }) => (
  <div className={styles.rulesList}>
    {rules.length ? rules.map((rule) => (
      <div key={`${rule.code}-${rule.name}`} className={styles.ruleRow}>
        <span className={styles.mono}>{rule.code}</span>
        <span title={rule.name}>{rule.name}</span>
        {statusIcon(rule.tone)}
      </div>
    )) : <div className={styles.emptyInline}>Правила не срабатывали.</div>}
  </div>
);

const InsightCard: React.FC<{
  insight: RuntimeDiagnosticsDiagnosticInsight;
  onOpenPath: (path?: string | null) => void;
}> = ({ insight, onOpenPath }) => (
  <article className={`${styles.insightCard} ${toneClass(insight.tone)}`}>
    <div>
      <strong>{insight.title}</strong>
      <p>{insight.summary || 'Описание пока не передано источником диагностики.'}</p>
      <span>{[insight.source, insight.confidence].filter(Boolean).join(' · ')}</span>
    </div>
    {insight.actionPath ? (
      <button type="button" className={styles.iconButton} onClick={() => onOpenPath(insight.actionPath)} aria-label={`Открыть ${insight.title}`}>
        <ExternalLink size={15} />
      </button>
    ) : null}
  </article>
);

const RecommendationRow: React.FC<{
  recommendation: RuntimeDiagnosticsActionableRecommendation;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
  onOpenPath: (path?: string | null) => void;
}> = ({ recommendation, onApplyFilter, onOpenPath }) => (
  <article className={styles.recommendationRow}>
    <div>
      <strong>{recommendation.title}</strong>
      <p>{recommendation.description || 'Рекомендация сформирована по диагностическим сигналам запуска.'}</p>
      <span className={toneClass(recommendation.tone)}>
        {recommendation.priority || 'medium'}{recommendation.expectedImpact ? ` · эффект ${recommendation.expectedImpact}` : ''}
      </span>
    </div>
    <div className={styles.rowActions}>
      {hasEventFilter(recommendation.eventFilter) ? (
        <button type="button" className={styles.iconButton} onClick={() => onApplyFilter(recommendation.eventFilter)} aria-label="Показать связанные события">
          <Search size={15} />
        </button>
      ) : null}
      {recommendation.actionPath ? (
        <button type="button" className={styles.iconButton} onClick={() => onOpenPath(recommendation.actionPath)} aria-label="Открыть контекст рекомендации">
          <ExternalLink size={15} />
        </button>
      ) : null}
    </div>
  </article>
);

const RightRail: React.FC<{
  diagnostics: RuntimeDiagnosticsResponse;
  onAction: (action: RuntimeDiagnosticsAction) => void;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
  onOpenPath: (path?: string | null) => void;
  actionPending: boolean;
}> = ({ diagnostics, onAction, onApplyFilter, onOpenPath, actionPending }) => {
  const rail = diagnostics.rightRail;
  const score = rail.qualityScore;
  const scorePercent = Math.max(0, Math.min(100, numberValue(score.value)));
  const baselineDeltas = rail.baselineDeltas || diagnostics.insights?.baselineDeltas || [];
  const anomalies = rail.anomalies || diagnostics.insights?.anomalies || [];
  const recommendations = rail.recommendations || diagnostics.insights?.recommendations || [];
  return (
    <aside className={styles.rightRail} id="quality">
      <section className={styles.railPanel}>
        <div className={`${styles.verdictIcon} ${toneClass(rail.finalVerdict.tone)}`}>{statusIcon(rail.finalVerdict.tone)}</div>
        <h2 className={toneClass(rail.finalVerdict.tone)}>{rail.finalVerdict.label}</h2>
        <p>{rail.finalVerdict.summary}</p>
        <dl className={styles.metaList}>
          <div><dt>Завершен</dt><dd>{formatDate(diagnostics.header.finishedAt)}</dd></div>
          <div><dt>Длительность</dt><dd>{diagnostics.header.durationText || 'н/д'}</dd></div>
          <div><dt>Среда</dt><dd>{diagnostics.header.environment || 'н/д'}</dd></div>
          <div><dt>Версия агента</dt><dd>{diagnostics.header.agentVersion || 'н/д'}</dd></div>
          <div><dt>Запущен пользователем</dt><dd>{diagnostics.header.triggeredBy || 'unknown'}</dd></div>
        </dl>
      </section>
      <section className={styles.railPanel}>
        <h3>Оценка качества</h3>
        <div className={styles.qualityScore}>
          <strong>{score.label}</strong>
          <div className={styles.scoreTrack}><span className={toneClass(score.tone)} style={{ width: `${scorePercent}%` }} /></div>
          <span>Порог прохождения: {score.threshold}</span>
        </div>
        {baselineDeltas.length ? (
          <div className={styles.deltaList}>
            {baselineDeltas.map((delta) => (
              <div key={delta.key}>
                <span>{delta.label}</span>
                <strong className={toneClass(delta.tone)}>{delta.deltaText}</strong>
              </div>
            ))}
          </div>
        ) : null}
      </section>
      {rail.rootCause ? (
        <section className={styles.railPanel}>
          <h3>Первопричина</h3>
          <InsightCard insight={rail.rootCause} onOpenPath={onOpenPath} />
        </section>
      ) : null}
      {anomalies.length ? (
        <section className={styles.railPanel}>
          <h3>Аномалии</h3>
          <div className={styles.insightStack}>
            {anomalies.slice(0, 3).map((insight) => (
              <InsightCard key={insight.code} insight={insight} onOpenPath={onOpenPath} />
            ))}
          </div>
        </section>
      ) : null}
      {recommendations.length ? (
        <section className={styles.railPanel}>
          <h3>Что сделать дальше</h3>
          <div className={styles.insightStack}>
            {recommendations.slice(0, 4).map((recommendation) => (
              <RecommendationRow
                key={recommendation.code}
                recommendation={recommendation}
                onApplyFilter={onApplyFilter}
                onOpenPath={onOpenPath}
              />
            ))}
          </div>
        </section>
      ) : null}
      <section className={styles.railPanel}>
        <div className={styles.railHeader}>
          <h3>Сработавшие правила ({diagnostics.qualityGate.rulesTotal})</h3>
          <span>{diagnostics.qualityGate.rulesPassed} пройдено</span>
        </div>
        <RulesList rules={rail.triggeredRules} />
      </section>
      <section className={styles.railPanel}>
        <h3>Диагностика</h3>
        <dl className={styles.summaryList}>
          {rail.diagnosticsSummary.items.slice(0, 8).map((item) => (
            <div key={item.key}>
              <dt>{item.label}</dt>
              <dd className={toneClass(item.tone)}>{item.value}</dd>
            </div>
          ))}
        </dl>
      </section>
      <section className={styles.actionStack}>
        {rail.primaryActions.map((action) => (
          <button
            key={action.key}
            type="button"
            className={action.tone === 'primary' ? styles.primaryButton : styles.secondaryButton}
            disabled={!action.enabled || actionPending}
            onClick={() => onAction(action)}
            title={action.disabledReason || action.label}
          >
            {action.key === 'compareBaseline' ? <GitCompare size={16} /> : action.key === 'retryRun' ? <RotateCcw size={16} /> : <ExternalLink size={16} />}
            {action.label}
          </button>
        ))}
      </section>
    </aside>
  );
};

const ChartPanel: React.FC<{ chart: RuntimeDiagnosticsChart }> = ({ chart }) => {
  const max = maxChartValue(chart);
  return (
    <section className={styles.chartPanel}>
      <h3>{chart.title}</h3>
      {chart.emptyReason ? <p className={styles.emptyChart}>{chart.emptyReason}</p> : (
        <div className={chart.type === 'line' ? styles.lineChart : styles.barChart}>
          {chart.points.map((point) => (
            <div key={`${chart.key}-${point.label}`} className={styles.chartRow}>
              <span>{point.label}</span>
              <i><b className={toneClass(point.tone)} style={{ width: `${Math.max(4, (numberValue(point.value) / max) * 100)}%` }} /></i>
              <strong>{point.value}</strong>
            </div>
          ))}
        </div>
      )}
    </section>
  );
};

const DetailsDrawer: React.FC<{
  event: RuntimeDiagnosticsEventRow | null;
  onClose: () => void;
  onOpenPath: (path?: string | null) => void;
}> = ({ event, onClose, onOpenPath }) => {
  if (!event) return null;
  return (
    <div className={styles.drawerBackdrop} role="presentation">
      <aside className={styles.drawer} aria-label="Детали события">
        <div className={styles.drawerHeader}>
          <div>
            <h2>{event.eventType}</h2>
            <p>{event.source} · {event.timeText || '-'}</p>
          </div>
          <button className={styles.iconButton} type="button" onClick={onClose} aria-label="Закрыть детали события">
            <X size={17} />
          </button>
        </div>
        <dl className={styles.metaList}>
          <div><dt>ID трассы</dt><dd>{compact(event.traceId)}</dd></div>
          <div><dt>ID спана</dt><dd>{compact(event.spanId)}</dd></div>
          <div><dt>Родительский спан</dt><dd>{compact(event.parentSpanId)}</dd></div>
          <div><dt>Статус</dt><dd>{event.payloadStatusLabel}</dd></div>
        </dl>
        {event.maskedPayload ? (
          <div className={styles.maskedNotice}>
            <ShieldCheck size={16} />
            <span>Чувствительные поля скрыты: {(event.redactedFields || []).join(', ') || 'payload'}</span>
          </div>
        ) : null}
        {event.inspectorPath ? (
          <button type="button" className={styles.secondaryButton} onClick={() => onOpenPath(event.inspectorPath)}>
            <ExternalLink size={16} />
            Открыть событие в инспекторе
          </button>
        ) : null}
        <pre className={styles.payloadBlock}>{jsonPreview(event.payload)}</pre>
      </aside>
    </div>
  );
};

const LoadingState = () => (
  <main className={styles.page}>
    <div className={styles.content}>
      <div className={styles.loadingGrid}>
        {Array.from({ length: 12 }).map((_, index) => <span key={index} />)}
      </div>
    </div>
  </main>
);

export const AIAgentTestingRuntimeDiagnosticsPage: React.FC<Props> = ({ runId }) => {
  const { search, navigate } = useRouter();
  const queryClient = useQueryClient();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const [filters, setFilters] = useState<EventFilters>(initialFilters);
  const [selectedEvent, setSelectedEvent] = useState<RuntimeDiagnosticsEventRow | null>(null);
  const [autoRefresh, setAutoRefresh] = useState(true);
  const query = useMemo(() => ({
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
    return <LoadingState />;
  }

  if (diagnosticsQuery.isError || !diagnosticsQuery.data) {
    return (
      <main className={styles.page}>
        <div className={styles.content}>
          <section className={styles.errorState}>
            <TriangleAlert size={24} />
            <h1>Диагностика запуска недоступна</h1>
            <p>Повторите запрос или вернитесь к деталям прогона.</p>
            <div className={styles.headerActions}>
              <button className={styles.secondaryButton} type="button" onClick={() => navigate(`/ai-agent-testing/runs/${encodeURIComponent(runId)}`)}>
                <ArrowLeft size={16} />
                Детали прогона
              </button>
              <button className={styles.primaryButton} type="button" onClick={() => diagnosticsQuery.refetch()}>
                <RefreshCw size={16} />
                Повторить
              </button>
            </div>
          </section>
        </div>
      </main>
    );
  }

  const diagnostics = diagnosticsQuery.data;
  const header = diagnostics.header;

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleStack}>
            <nav className={styles.breadcrumbs} aria-label="Навигация">
              {diagnostics.breadcrumbs.map((crumb, index) => (
                <React.Fragment key={`${crumb.label}-${index}`}>
                  {crumb.path && !crumb.current ? (
                    <button type="button" onClick={() => navigate(crumb.path || '/ai-agent-testing')}>{runtimeLabel(crumb.label)}</button>
                  ) : (
                    <span aria-current={crumb.current ? 'page' : undefined}>{runtimeLabel(crumb.label)}</span>
                  )}
                  {index < diagnostics.breadcrumbs.length - 1 ? <ChevronRight size={14} /> : null}
                </React.Fragment>
              ))}
            </nav>
            <div className={styles.titleLine}>
              <h1>Диагностика выполнения</h1>
              <span className={`${styles.statusPill} ${toneClass(header.live ? 'info' : diagnostics.rightRail.finalVerdict.tone)}`}>
                {header.statusLabel}
              </span>
            </div>
            <div className={styles.subtitle}>
              <span>{formatDate(header.startedAt)}</span>
              <span>·</span>
              <span>Длительность: {header.durationText || 'н/д'}</span>
              <span>·</span>
              <span>Среда: {header.environment || 'н/д'}</span>
              <span>·</span>
              <span>Агент: {header.agentName || 'н/д'}</span>
            </div>
          </div>
          <div className={styles.headerActions}>
            <select className={styles.runSelect} value={header.runId} onChange={() => undefined} aria-label="Текущий запуск">
              <option value={header.runId}>{header.runDisplayName}</option>
            </select>
            <button className={styles.iconButton} type="button" aria-label="Предыдущий запуск" disabled><ChevronLeft size={16} /></button>
            <button className={styles.iconButton} type="button" aria-label="Следующий запуск" disabled><ChevronRight size={16} /></button>
            <button className={styles.secondaryButton} type="button" onClick={() => navigate(`/ai-agent-testing/runs/${encodeURIComponent(runId)}`)}>
              <ArrowLeft size={16} />
              Детали
            </button>
          </div>
        </header>

        <nav className={styles.tabs} aria-label="Разделы диагностики">
          {diagnostics.tabs.map((tab) => (
            <button
              key={tab.key}
              type="button"
              className={tab.active ? styles.tabActive : ''}
              disabled={!tab.enabled}
              onClick={() => tab.targetRoute && tab.targetRoute.startsWith('/') ? navigate(tab.targetRoute) : undefined}
            >
              {tab.label}
              {typeof tab.badgeCount === 'number' ? <span>{tab.badgeCount}</span> : null}
            </button>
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
                      <button type="button" className={styles.secondaryButton} onClick={() => openPath(state.actionPath)}>
                        <ExternalLink size={16} />
                        {state.actionLabel || 'Открыть'}
                      </button>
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
              onOpenPath={openPath}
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

        <label className={styles.autoRefreshToggle}>
          <input type="checkbox" checked={autoRefresh} onChange={(event) => setAutoRefresh(event.target.checked)} />
          <span>Автообновление</span>
          <Activity size={15} />
        </label>
      </div>
      <DetailsDrawer event={selectedEvent} onClose={() => setSelectedEvent(null)} onOpenPath={openPath} />
    </main>
  );
};
