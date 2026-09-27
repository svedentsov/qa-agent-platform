import React from 'react';
import { Button, DetailsDrawer as PlatformDetailsDrawer, Field, SearchInput, Select } from '../../../components';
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
} from 'lucide-react';
import { cspClassName } from '../../../security/cspDynamicStyles';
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
  <Field className={styles.filterSelect} label={label}>
    <Select
      value={value}
      options={[
        { value: 'all', label: 'Все' },
        ...options.map((option) => ({ value: option.value, label: `${option.label} (${option.count})` })),
      ]}
      onChange={(event) => onChange(event.target.value)}
    />
  </Field>
);

export const KpiCard: React.FC<{
  card: RuntimeDiagnosticsKpiCard;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
}> = ({ card, onApplyFilter }) => (
  <Button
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
  </Button>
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
    <Button
      type="button"
      className={cspClassName({ left: `${left}%` }, styles.timelineStep)}
      disabled={!clickable}
      onClick={() => (hasEventFilter(step.eventFilter) ? onApplyFilter(step.eventFilter) : onOpenPath(step.inspectorPath))}
      title={clickable ? 'Показать события шага' : step.title}
    >
      <span className={styles.stepTitle} title={step.title}>{step.order}. {step.title}</span>
      <span className={styles.planMarker} title={`План: ${step.plannedLabel || '-'}`} />
      <span className={`${styles.factMarker} ${toneClass(step.severity)}`} title={`Факт: ${step.actualLabel || '-'}`} />
      <span className={`${styles.deviation} ${toneClass(step.severity)}`}>{step.deviationText || '-'}</span>
    </Button>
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
      <Button className={styles.iconButton} type="button" aria-label="Развернуть таймлайн" title="Развернуть таймлайн">
        <SlidersHorizontal size={16} />
      </Button>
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
          <Button className={styles.secondaryButton} type="button" onClick={() => onFilterChange({ page: 0 })}>
            <RefreshCw size={15} />
            Обновить
          </Button>
          <Button className={styles.iconButton} type="button" aria-label="Настроить колонки" title="Настроить колонки">
            <Columns3 size={16} />
          </Button>
        </div>
      </div>
      <div className={styles.filtersRow}>
        <SearchInput
          wrapperClassName={styles.searchBox}
          value={filters.search}
          onChange={(value) => onFilterChange({ search: value, page: 0 })}
          placeholder="Поиск по событиям..."
          aria-label="Поиск по событиям"
        />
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
                  <Button className={styles.iconButton} type="button" aria-label="Открыть детали события" onClick={() => onSelectEvent(event)}>
                    <MoreVertical size={15} />
                  </Button>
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
          <Button className={styles.iconButton} type="button" disabled={events.pagination.first} onClick={() => onFilterChange({ page: Math.max(0, filters.page - 1) })} aria-label="Предыдущая страница">
            <ChevronLeft size={16} />
          </Button>
          <Button className={styles.iconButton} type="button" disabled={events.pagination.last} onClick={() => onFilterChange({ page: filters.page + 1 })} aria-label="Следующая страница">
            <ChevronRight size={16} />
          </Button>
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
              <i><b className={cspClassName({ width: `${Math.max(4, (numberValue(point.value) / max) * 100)}%` }, toneClass(point.tone))} /></i>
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
  const lastEventRef = React.useRef<RuntimeDiagnosticsEventRow | null>(event);
  if (event) {
    lastEventRef.current = event;
  }
  const displayedEvent = event ?? lastEventRef.current;

  return (
    <PlatformDetailsDrawer
      open={Boolean(event)}
      modalType="modal"
      width="560px"
      title={displayedEvent?.eventType ?? 'Детали события'}
      ariaLabel="Детали события"
      onOpenChange={(open) => { if (!open) onClose(); }}
    >
      {displayedEvent ? (
        <>
        <p>{displayedEvent.source} · {displayedEvent.timeText || '-'}</p>
        <dl className={styles.metaList}>
          <div><dt>ID трассы</dt><dd>{compact(displayedEvent.traceId)}</dd></div>
          <div><dt>ID спана</dt><dd>{compact(displayedEvent.spanId)}</dd></div>
          <div><dt>Родительский спан</dt><dd>{compact(displayedEvent.parentSpanId)}</dd></div>
          <div><dt>Статус</dt><dd>{displayedEvent.payloadStatusLabel}</dd></div>
        </dl>
        {displayedEvent.maskedPayload ? (
          <div className={styles.maskedNotice}>
            <ShieldCheck size={16} />
            <span>Чувствительные поля скрыты: {(displayedEvent.redactedFields || []).join(', ') || 'payload'}</span>
          </div>
        ) : null}
        {displayedEvent.inspectorPath ? (
          <Button type="button" className={styles.secondaryButton} onClick={() => onOpenPath(displayedEvent.inspectorPath)}>
            <ExternalLink size={16} />
            Открыть событие в инспекторе
          </Button>
        ) : null}
        <pre className={styles.payloadBlock}>{jsonPreview(displayedEvent.payload)}</pre>
        </>
      ) : null}
    </PlatformDetailsDrawer>
  );
};

export const LoadingState = () => (
  <div className={styles.page}>
    <div className={styles.content}>
      <div className={styles.loadingGrid}>
        {Array.from({ length: 12 }).map((_, index) => <span key={index} />)}
      </div>
    </div>
  </div>
);
