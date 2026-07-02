import React from 'react';
import {
  Activity,
  ChevronLeft,
  ChevronRight,
  Columns3,
  ExternalLink,
  MoreVertical,
  RefreshCw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  X,
} from 'lucide-react';
import type {
  RuntimeDiagnosticsChart,
  RuntimeDiagnosticsEventFilter,
  RuntimeDiagnosticsEventRow,
  RuntimeDiagnosticsFilterOption,
  RuntimeDiagnosticsKpiCard,
  RuntimeDiagnosticsResponse,
  RuntimeDiagnosticsTimelineStep,
} from '../types';
import styles from '../AIAgentTestingRuntimeDiagnosticsPage.module.css';
import {
  compact,
  formatDate,
  jsonPreview,
  maxChartValue,
  numberValue,
  statusIcon,
  toneClass,
} from './runtimeDiagnosticsUi';
import {
  hasEventFilter,
  type EventFilters,
} from './runtimeDiagnosticsState';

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

export const KpiCard: React.FC<{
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

export const PlanFactTimeline: React.FC<{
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

export const EventTable: React.FC<{
  diagnostics: RuntimeDiagnosticsResponse;
  filters: EventFilters;
  onFilterChange: (patch: Partial<EventFilters>) => void;
  onSelectEvent: (event: RuntimeDiagnosticsEventRow) => void;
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

export const ChartPanel: React.FC<{ chart: RuntimeDiagnosticsChart }> = ({ chart }) => {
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

export const DetailsDrawer: React.FC<{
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

export const LoadingState = () => (
  <main className={styles.page}>
    <div className={styles.content}>
      <div className={styles.loadingGrid}>
        {Array.from({ length: 12 }).map((_, index) => <span key={index} />)}
      </div>
    </div>
  </main>
);
