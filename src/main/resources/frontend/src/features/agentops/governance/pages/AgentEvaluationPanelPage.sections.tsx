import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useMemo, useState } from 'react';
import {
  AlertTriangle,
  Bot,
  BookOpen,
  CheckCircle2,
  Database,
  FileText,
  Network,
  Play,
  PlusCircle,
  ShieldAlert,
  SlidersHorizontal,
  Workflow,
  XCircle,
} from 'lucide-react';
import styles from '../styles/AgentOpsGovernance.module.css';
import {
  buildSearch,
  compactDate,
  compactDuration,
  compactNumber,
  displayMetricValue,
  displayValue,
  AgentCatalogItem,
  FailedAssertion,
  kpiDisplayValue,
  kpiStatusText,
  kpiStatusValue,
  matchesAssertion,
  metricLabel,
  numericKpiValue,
  overallScoreValue,
  panelStatusValue,
  PanelData,
  preview,
  resolvedAgentLevel,
  resolvedProjectId,
  statusLabel,
  tabLabels,
  toneClass,
} from './AgentEvaluationPanelPage.utils';
import { Button, Input, Label, SearchBox } from '../components/GovernanceControls';

const secondaryMetricValue = (value?: string | null, unit?: string | null) => {
  if (!value) {
    return '—';
  }
  const secondMatch = value.match(/^(-?\d+(?:[.,]\d+)?)s$/i);
  if (secondMatch) {
    return `${compactNumber(Number(secondMatch[1].replace(',', '.')), 2)}с`;
  }
  const millisecondMatch = value.match(/^(-?\d+(?:[.,]\d+)?)ms$/i);
  if (millisecondMatch) {
    return `${compactNumber(Number(millisecondMatch[1].replace(',', '.')), 0)}мс`;
  }
  const localized = displayMetricValue(value, undefined, 2);
  if (localized !== value) {
    return localized;
  }
  if (!unit) {
    return value;
  }
  const lowerValue = String(value).toLowerCase();
  const lowerUnit = unit.toLowerCase();
  if (
    lowerValue.includes(lowerUnit)
    || (lowerUnit === 's' && (lowerValue.includes('сек') || lowerValue.includes('sec')))
    || (lowerUnit === 'ms' && lowerValue.includes('мс'))
    || (lowerUnit === 'usd' && lowerValue.includes('$'))
  ) {
    return value;
  }
  return `${value} ${unit}`;
};

const MiniLine: React.FC<{ points: Array<{ value?: number | null }>; tone?: string | null }> = ({ points, tone }) => {
  const values = points.map((point) => point.value).filter((value): value is number => typeof value === 'number');
  if (values.length < 2) {
    return <div className={styles.evaluationChartEmpty}>—</div>;
  }
  const min = Math.min(...values);
  const max = Math.max(...values);
  const range = max - min || 1;
  const d = values
    .map((value, index) => {
      const x = (index / Math.max(values.length - 1, 1)) * 100;
      const y = 42 - ((value - min) / range) * 34;
      return `${index === 0 ? 'M' : 'L'} ${x.toFixed(2)} ${y.toFixed(2)}`;
    })
    .join(' ');
  return (
    <svg className={`${styles.evaluationMiniLine} ${toneClass(tone)}`} viewBox="0 0 100 48" role="img" aria-label="trend">
      <path d={d} />
    </svg>
  );
};

const pointsLabel = (count: number) => {
  const mod10 = count % 10;
  const mod100 = count % 100;
  if (mod10 === 1 && mod100 !== 11) {
    return `${count} точка`;
  }
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return `${count} точки`;
  }
  return `${count} точек`;
};

export const StatusPill: React.FC<{ value?: string | null; compact?: boolean }> = ({ value, compact = false }) => (
  <span className={`${styles.evaluationStatusPill} ${toneClass(value)} ${compact ? styles.evaluationStatusCompact : ''}`}>
    {statusLabel(value)}
  </span>
);

const PanelCard: React.FC<{ title: string; subtitle?: string; className?: string; children: React.ReactNode }> = ({
  title,
  subtitle,
  className,
  children,
}) => (
  <section className={`${styles.evaluationPanelCard} ${className ?? ''}`}>
    <div className={styles.evaluationPanelCardHeader}>
      <div>
        <h2>{title}</h2>
        {subtitle ? <p>{subtitle}</p> : null}
      </div>
    </div>
    {children}
  </section>
);

export const KpiStrip: React.FC<{ data: PanelData }> = ({ data }) => {
  if (!data.kpis.length) {
    return <div className={styles.evaluationEmptyPanel}><strong>KPI не рассчитаны</strong><span>Оценка загрузилась, но scorecard не вернул агрегированные показатели.</span></div>;
  }

  return (
    <section className={styles.evaluationKpiStrip}>
      {data.kpis.map((kpi) => (
        <article key={kpi.key} className={`${styles.evaluationKpiCard} ${toneClass(kpiStatusValue(kpi))}`}>
          <div className={styles.evaluationKpiTitle}>{metricLabel(kpi.key, kpi.title)}</div>
          <div className={styles.evaluationKpiValue}>{kpiDisplayValue(kpi)}</div>
          <div className={styles.evaluationKpiMeta}>
            <span>{kpiStatusText(kpi)}</span>
            {typeof kpi.delta === 'number' ? (
              <strong className={toneClass(kpi.deltaDirection)}>
                {kpi.deltaDirection === 'degraded' ? '↓' : kpi.deltaDirection === 'improved' ? '↑' : '→'} {compactNumber(Math.abs(kpi.delta))}
              </strong>
            ) : null}
          </div>
        </article>
      ))}
    </section>
  );
};

export const SecondaryStrip: React.FC<{ data: PanelData }> = ({ data }) => {
  if (!data.secondaryMetrics.length) {
    return null;
  }

  return (
    <section className={styles.evaluationSecondaryStrip}>
      {data.secondaryMetrics.slice(0, 14).map((metric) => (
        <div key={metric.key} className={styles.evaluationSecondaryMetric}>
          <span>{metric.label}</span>
          <strong>{secondaryMetricValue(metric.value, metric.unit)}</strong>
        </div>
      ))}
    </section>
  );
};

export const AgentRail: React.FC<{ data: PanelData; onSelectAgent: (agent: AgentCatalogItem) => void }> = ({ data, onSelectAgent }) => {
  const [searchTerm, setSearchTerm] = useState('');
  const agentLevel = resolvedAgentLevel(data);
  const projectId = resolvedProjectId(data);
  const finalStatus = panelStatusValue(data);
  const hasBlockingSignal = data.qualityChecks.some((check) => check.blocking)
    || data.failedAssertions.length > 0
    || !data.verdictRail.canApproveBaseline;
  const filters = [
    ['Тип агента', displayValue(agentLevel)],
    ['Проект', displayValue(projectId)],
    ['Окружение', displayValue(data.header.environment)],
    ['Модель', displayValue(data.header.modelName)],
    ['Период', compactDate(data.context.periodEnd)],
    ['SLA', hasBlockingSignal ? 'Нарушен' : 'OK'],
  ];
  const catalog = data.agentCatalog ?? [];
  const normalizedSearch = searchTerm.trim().toLowerCase();
  const visibleCatalog = catalog
    .map((group) => {
      const matchedAgents = group.agents.filter((agent) => {
        if (!normalizedSearch) {
          return true;
        }
        return [agent.name, agent.description, agent.categoryLabel, agent.level, ...(agent.tags ?? [])]
          .filter(Boolean)
          .join(' ')
          .toLowerCase()
          .includes(normalizedSearch);
      });
      const orderedAgents = [...matchedAgents].sort((left, right) => Number(right.selected) - Number(left.selected));
      const agents = orderedAgents.slice(0, normalizedSearch ? 12 : 6);
      return {
        ...group,
        agents,
        matchedCount: matchedAgents.length,
        hiddenCount: Math.max(0, matchedAgents.length - agents.length),
      };
    })
    .filter((group) => group.agents.length || group.matchedCount);

  return (
    <aside className={styles.evaluationLeftRail}>
      <div className={styles.evaluationRailBlock}>
        <div className={styles.evaluationAgentSummary}>
          <Workflow size={22} />
          <div>
            <strong>{displayValue(data.header.agentName, 'Агент не указан')}</strong>
            <span>{displayValue(agentLevel, 'уровень не указан')} · {statusLabel(finalStatus)}</span>
          </div>
        </div>
        <dl className={styles.evaluationFilterList}>
          {filters.map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
        <a className={styles.evaluationPrimaryAction} href={`/agentops/support-quality${buildSearch({ agentName: data.header.agentName ?? undefined })}`}>
          <Play size={15} />
          <span>Запустить прогон</span>
        </a>
      </div>

      <div className={styles.evaluationRailBlock}>
        <div className={styles.evaluationRailHeader}>
          <strong>Каталог агентов</strong>
          <SlidersHorizontal size={15} />
        </div>
        <SearchBox
          className={styles.evaluationSearch}
          size="medium"
          value={searchTerm}
          onChange={(event) => setSearchTerm(event.target.value)}
          placeholder={displayValue(data.header.agentName, 'Найти агента')}
          aria-label="Поиск агента"
        />
        <div className={styles.evaluationAgentTree}>
          {visibleCatalog.length ? visibleCatalog.map((group) => (
            <div key={group.level} className={styles.evaluationTreeGroup}>
              <span>{group.level} {group.title} ({group.total})</span>
              {group.agents.map((agent) => (
                <Button
                  type="button"
                  key={`${group.level}-${agent.name}`}
                  className={agent.selected ? styles.evaluationTreeItemActive : styles.evaluationTreeItem}
                  title={agent.lastRunId
                    ? agent.description ?? agent.categoryLabel ?? agent.name
                    : 'Нет реального прогона: откроем панель с фильтром по агенту'}
                  onClick={() => onSelectAgent(agent)}
                >
                  <Bot size={13} />
                  <span>{agent.name}</span>
                  {agent.selected ? <CheckCircle2 size={13} /> : null}
                </Button>
              ))}
              {group.hiddenCount ? (
                <small className={styles.evaluationTreeMore}>Еще {group.hiddenCount}: уточните поиск</small>
              ) : null}
            </div>
          )) : (
            <div className={styles.evaluationEmptyInline}>Агенты не найдены</div>
          )}
        </div>
      </div>
    </aside>
  );
};

export const BaselineTable: React.FC<{ data: PanelData }> = ({ data }) => {
  const rows = data.baselineComparison.slice(0, 9);

  return (
    <PanelCard title="Сравнение прогнозов" subtitle={data.context.baselineFound ? 'Текущий прогон против базового' : 'Базовый прогон не найден'}>
      {rows.length ? (
        <div className={styles.evaluationTableWrap}>
          <table className={styles.evaluationDenseTable}>
            <thead>
              <tr>
                <th>Метрика</th>
                <th>Базовый</th>
                <th>Текущий</th>
                <th>Δ</th>
                <th>%</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={`${row.metricKey}-${row.source}`}>
                  <th>{metricLabel(row.metricKey, row.label)}</th>
                  <td>{compactNumber(row.baselineValue)}</td>
                  <td>{compactNumber(row.currentValue)}</td>
                  <td className={toneClass(row.deltaDirection)}>{typeof row.absoluteDelta === 'number' ? compactNumber(row.absoluteDelta) : '—'}</td>
                  <td className={toneClass(row.severity)}>{typeof row.percentDelta === 'number' ? `${compactNumber(row.percentDelta)}%` : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div className={styles.evaluationEmptyPanel}>
          <strong>{data.context.baselineFound ? 'Нет сопоставимых метрик' : 'Базовый прогон еще не выбран'}</strong>
          <span>{data.context.baselineFound ? 'В этом прогоне не нашлось метрик для сравнения с baseline.' : 'После утверждения baseline здесь появятся дельты и процентные отклонения.'}</span>
        </div>
      )}
    </PanelCard>
  );
};

export const MetricProfile: React.FC<{ data: PanelData }> = ({ data }) => {
  const isProfileKpi = (key?: string | null) => {
    const normalized = key?.toLowerCase() ?? '';
    if (['total_cost_usd', 'p95_latency_sec', 'total_tokens', 'hard_gate_violations', 'drift_risk'].includes(normalized)) {
      return false;
    }
    return normalized.includes('score')
      || normalized.includes('rate')
      || normalized.includes('reliability')
      || normalized.includes('safety')
      || normalized.includes('security')
      || normalized.includes('quality')
      || normalized.includes('coverage')
      || normalized.includes('compliance')
      || normalized.includes('performance')
      || normalized.includes('reproducibility');
  };
  const axes = data.metricProfile.axes.length
    ? data.metricProfile.axes
    : data.kpis
      .filter((kpi) => isProfileKpi(kpi.key) && numericKpiValue(kpi) !== null)
      .slice(0, 8)
      .map((kpi) => ({
        key: kpi.key,
        label: kpi.title,
        value: numericKpiValue(kpi),
        severity: kpiStatusValue(kpi),
      }));

  return (
    <PanelCard title="Профиль метрик" subtitle="Группы оценки">
      {axes.length ? <div className={styles.evaluationProfileList}>
        {axes.slice(0, 8).map((axis) => (
        <div key={axis.key} className={styles.evaluationProfileRow}>
          <span>{metricLabel(axis.key, axis.label)}</span>
          <div className={styles.evaluationProfileTrack}>
            <i className={cspClassName({ width: `${Math.max(4, Math.min(axis.value ?? 0, 100))}%` }, toneClass(axis.severity))}  />
          </div>
          <strong>{compactNumber(axis.value)}</strong>
        </div>
        ))}
      </div> : (
        <div className={styles.evaluationEmptyPanel}>
          <strong>Профиль не рассчитан</strong>
          <span>Нужны нормализованные группы метрик или KPI с числовыми значениями.</span>
        </div>
      )}
    </PanelCard>
  );
};

export const TrendPanel: React.FC<{ data: PanelData }> = ({ data }) => {
  const series = data.trends.series.length
    ? data.trends.series
    : [
        {
          key: 'score',
          label: 'Оценка',
          severity: data.header.verdict ?? data.header.status,
          points: data.runHistory
            .slice(0, 10)
            .reverse()
            .filter((run) => typeof run.totalScore === 'number')
            .map((run) => ({ timestamp: run.startedAt, value: run.totalScore })),
        },
        {
          key: 'duration',
          label: 'Длительность',
          severity: data.trace.summary.status,
          points: data.runHistory
            .slice(0, 10)
            .reverse()
            .filter((run) => typeof run.durationMs === 'number')
            .map((run) => ({ timestamp: run.startedAt, value: run.durationMs })),
        },
      ].filter((item) => item.points.length);

  const trendValue = (series: typeof data.trends.series[number]) => {
    const value = series.points[series.points.length - 1]?.value;
    const unit = series.unit?.toLowerCase();
    if (unit === 'ms') {
      return compactDuration(value);
    }
    if (unit === 's' || unit === 'sec' || unit === 'сек') {
      return value === undefined || value === null ? '—' : `${compactNumber(value, 2)}с`;
    }
    if (unit === '%' || unit === 'percent') {
      return `${compactNumber(value)}%`;
    }
    return compactNumber(value);
  };

  return (
    <PanelCard title="Тренд" subtitle="Последние точки по прогону">
      {series.length ? <div className={styles.evaluationTrendStack}>
        {series.slice(0, 4).map((series) => (
        <div key={series.key} className={styles.evaluationTrendRow}>
          <div>
            <strong>{series.label}</strong>
            <span>{series.points.length ? pointsLabel(series.points.length) : 'Нет данных'}</span>
          </div>
          <MiniLine points={series.points} tone={series.severity} />
          <b>{trendValue(series)}</b>
        </div>
        ))}
      </div> : (
        <div className={styles.evaluationEmptyPanel}>
          <strong>Недостаточно истории</strong>
          <span>Тренд появится после нескольких прогонов этого агента.</span>
        </div>
      )}
    </PanelCard>
  );
};

export const QualityChecks: React.FC<{ data: PanelData; selectedAssertion?: FailedAssertion }> = ({ data, selectedAssertion }) => (
  <PanelCard title="Проверки качества" subtitle={`${data.qualityChecks.length} проверок`}>
    <div className={styles.evaluationCheckList}>
      {data.qualityChecks.slice(0, 12).map((check) => {
        const highlighted = matchesAssertion(selectedAssertion, [
          check.code,
          check.metricCode,
          check.signalCode,
          check.source,
          check.description,
        ]);
        return (
          <div
            key={check.code}
            className={`${styles.evaluationCheckRow} ${highlighted ? styles.evaluationLinkedHighlight : ''}`}
            data-check-code={check.code}
          >
            {check.blocking ? <AlertTriangle size={15} /> : <CheckCircle2 size={15} />}
            <div>
              <strong>{check.name ?? check.code}</strong>
              <span>{check.description ?? check.metricCode ?? check.signalCode ?? check.source}</span>
            </div>
            <StatusPill value={check.status ?? check.severity} compact />
          </div>
        );
      })}
      {!data.qualityChecks.length ? <div className={styles.evaluationEmptyInline}>Нет проверок</div> : null}
    </div>
  </PanelCard>
);

export const TracePanel: React.FC<{ data: PanelData; selectedAssertion?: FailedAssertion }> = ({ data, selectedAssertion }) => (
  <PanelCard title="Трассировка выполнения" subtitle={`${data.trace.summary.eventCount} событий · ${data.trace.summary.toolCallCount} вызовов инструментов`}>
    <div className={styles.evaluationTraceList}>
      {data.trace.timeline.slice(0, 9).map((event, index) => {
        const highlighted = matchesAssertion(selectedAssertion, [
          event.id,
          event.parentId,
          event.type,
          event.name,
          event.status,
          preview(event.payload),
        ]);
        return (
          <div
            key={event.id ?? `${event.name}-${index}`}
            className={`${styles.evaluationTraceRow} ${highlighted ? styles.evaluationLinkedHighlight : ''}`}
            data-trace-event-id={event.id ?? undefined}
          >
            <span>{String(index + 1).padStart(2, '0')}</span>
            <i className={toneClass(event.status)} />
            <div>
              <strong>{event.name ?? event.type ?? 'событие'}</strong>
              <small>{event.type ?? 'выполнение'} · {compactDuration(event.durationMs)}</small>
            </div>
            <StatusPill value={event.status} compact />
          </div>
        );
      })}
      {!data.trace.timeline.length ? <div className={styles.evaluationEmptyInline}>Нет событий трассировки</div> : null}
    </div>
  </PanelCard>
);

export const DataTabs: React.FC<{
  data: PanelData;
  selectedSignalCode?: string;
  selectedMetricCode?: string;
  onSelectSignal: (signalCode: string) => void;
  onSelectMetric: (metricCode: string) => void;
}> = ({ data, selectedSignalCode, selectedMetricCode, onSelectSignal, onSelectMetric }) => {
  const [tab, setTab] = useState<'input' | 'output' | 'signals' | 'metrics' | 'trace' | 'artifacts'>('input');
  const signalRows = useMemo(() => {
    if (data.dataTabs.extractedSignals.length) {
      return data.dataTabs.extractedSignals.map((signal) => ({
        code: signal.signalCode,
        label: signal.displayName ?? signal.signalCode,
        value: signal.rawValuePreview ?? preview(signal.rawValue),
        status: signal.qualityStatus,
        metrics: signal.usedMetricCodes ?? [],
      }));
    }
    return [...data.dataTabs.rawSignals, ...data.dataTabs.derivedSignals].map((signal) => ({
      code: signal.code,
      label: signal.displayName ?? signal.code,
      value: preview(signal.value),
      status: signal.qualityStatus,
      metrics: signal.usedMetricCodes ?? [],
    }));
  }, [data.dataTabs.derivedSignals, data.dataTabs.extractedSignals, data.dataTabs.rawSignals]);
  const payload = useMemo(() => {
    if (tab === 'input') return data.dataTabs.input;
    if (tab === 'output') return data.dataTabs.output;
    if (tab === 'trace') return data.trace.timeline.slice(0, 8);
    if (tab === 'metrics') return data.dataTabs.metricsImpact.length ? data.dataTabs.metricsImpact : data.kpis;
    if (tab === 'signals') return signalRows;
    return data.artifacts;
  }, [data, signalRows, tab]);
  const hasPayload = Array.isArray(payload)
    ? payload.length > 0
    : Boolean(payload && typeof payload === 'object' && Object.keys(payload).length);
  return (
    <PanelCard title="Вкладки данных" subtitle="Вход, выход, сигналы, метрики, трасса, артефакты">
      <div className={styles.evaluationTabs}>
        {(['input', 'output', 'signals', 'metrics', 'trace', 'artifacts'] as const).map((item) => (
          <Button key={item} type="button" className={tab === item ? styles.evaluationTabActive : styles.evaluationTab} onClick={() => setTab(item)}>
            {tabLabels[item]}
          </Button>
        ))}
      </div>
      {tab === 'signals' ? (
        <div className={styles.evaluationSelectorList}>
          {signalRows.slice(0, 10).map((signal) => (
            <Button
              key={signal.code}
              type="button"
              className={`${styles.evaluationSelectorRow} ${selectedSignalCode === signal.code ? styles.evaluationSelectorActive : ''}`}
              onClick={() => onSelectSignal(signal.code)}
            >
              <span>
                <strong>{signal.label}</strong>
                <small>{signal.metrics.length ? signal.metrics.join(', ') : 'метрики не связаны'}</small>
              </span>
              <em>{signal.value}</em>
              <StatusPill value={signal.status} compact />
            </Button>
          ))}
          {!signalRows.length ? <div className={styles.evaluationEmptyInline}>Нет сигналов</div> : null}
        </div>
      ) : tab === 'metrics' ? (
        <div className={styles.evaluationSelectorList}>
          {data.dataTabs.metricsImpact.slice(0, 10).map((metric) => (
            <Button
              key={metric.metricCode}
              type="button"
              className={`${styles.evaluationSelectorRow} ${selectedMetricCode === metric.metricCode ? styles.evaluationSelectorActive : ''}`}
              onClick={() => onSelectMetric(metric.metricCode)}
            >
              <span>
                <strong>{metric.metricName ?? metricLabel(metric.metricCode)}</strong>
                <small>{metric.signalCodes?.length ? metric.signalCodes.join(', ') : metric.groupName ?? metric.groupCode ?? 'вклад в оценку'}</small>
              </span>
              <em>{compactNumber(metric.normalizedScore ?? metric.rawValue)}</em>
              <StatusPill value={metric.status} compact />
            </Button>
          ))}
          {!data.dataTabs.metricsImpact.length && hasPayload ? <pre className={styles.evaluationJsonPreview}>{JSON.stringify(payload, null, 2)}</pre> : null}
          {!data.dataTabs.metricsImpact.length && !hasPayload ? <div className={styles.evaluationEmptyPanel}><strong>Метрики не рассчитаны</strong><span>Для этого прогона нет вкладов метрик.</span></div> : null}
        </div>
      ) : hasPayload ? (
        <pre className={styles.evaluationJsonPreview}>{JSON.stringify(payload, null, 2)}</pre>
      ) : (
        <div className={styles.evaluationEmptyPanel}>
          <strong>Нет данных во вкладке</strong>
          <span>Источник не передал содержимое для выбранного раздела.</span>
        </div>
      )}
    </PanelCard>
  );
};

export const ArtifactsPanel: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="Артефакты прогона" subtitle={`${data.artifacts.length} объектов`}>
    <div className={styles.evaluationArtifactList}>
      {data.artifacts.slice(0, 7).map((artifact) => (
        <div key={artifact.id ?? artifact.uri ?? artifact.name} className={styles.evaluationArtifactRow}>
          <FileText size={15} />
          <div>
            <strong>{artifact.name ?? artifact.artifactType ?? 'artifact'}</strong>
            <span>{artifact.uri ?? artifact.contentHash ?? '—'}</span>
          </div>
        </div>
      ))}
      {!data.artifacts.length ? <div className={styles.evaluationEmptyInline}>Нет артефактов</div> : null}
    </div>
  </PanelCard>
);

export const RunHistoryPanel: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="История прогонов" subtitle="Последние 10">
    {data.runHistory.length ? (
      <div className={styles.evaluationTableWrap}>
        <table className={styles.evaluationDenseTable}>
          <thead>
            <tr>
              <th>Время</th>
              <th>ID прогона</th>
              <th>Вердикт</th>
              <th>Токены</th>
              <th>Длит.</th>
              <th>Стоимость</th>
            </tr>
          </thead>
          <tbody>
            {data.runHistory.map((run) => (
              <tr key={run.runId}>
                <td>{compactDate(run.startedAt)}</td>
                <td>{run.runId.slice(0, 8)}</td>
                <td><StatusPill value={run.verdict ?? run.status} compact /></td>
                <td>{compactNumber(run.totalTokens, 0)}</td>
                <td>{compactDuration(run.durationMs)}</td>
                <td>{typeof run.costUsd === 'number' ? `$${compactNumber(run.costUsd, 3)}` : '—'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : (
      <div className={styles.evaluationEmptyPanel}>
        <strong>Истории пока нет</strong>
        <span>После повторных прогонов здесь будут видны динамика, стоимость и вердикты.</span>
      </div>
    )}
  </PanelCard>
);

export const FailedAssertionsPanel: React.FC<{
  data: PanelData;
  selectedAssertionCode?: string;
  creatingRecommendation: boolean;
  onSelectAssertion: (code: string) => void;
  onCreateRecommendation: () => void;
}> = ({ data, selectedAssertionCode, creatingRecommendation, onSelectAssertion, onCreateRecommendation }) => (
  <PanelCard title="Провалившиеся ассерты" subtitle={`${data.failedAssertions.length} найдено`}>
    <div className={styles.evaluationAssertionList}>
      {data.failedAssertions.slice(0, 8).map((assertion) => (
        <Button
          key={assertion.code}
          type="button"
          className={`${styles.evaluationAssertionRow} ${selectedAssertionCode === assertion.code ? styles.evaluationSelectorActive : ''}`}
          onClick={() => onSelectAssertion(assertion.code)}
        >
          <ShieldAlert size={15} />
          <div>
            <strong>{assertion.title}</strong>
            <span>{assertion.metricCode ?? assertion.signalCode ?? assertion.scenarioCode ?? assertion.source}</span>
          </div>
          <small>{preview(assertion.actualValue)}</small>
        </Button>
      ))}
      {data.failedAssertions.length ? (
        <Button
          type="button"
          className={styles.evaluationPanelAction}
          onClick={onCreateRecommendation}
          disabled={!selectedAssertionCode || creatingRecommendation}
        >
          <PlusCircle size={14} />
          <span>{creatingRecommendation ? 'Создаем...' : 'Создать рекомендацию'}</span>
        </Button>
      ) : null}
      {!data.failedAssertions.length ? <div className={styles.evaluationEmptyInline}>Нет проваленных ассертов</div> : null}
    </div>
  </PanelCard>
);

export const ScenarioCoveragePanel: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="Покрытие сценариев" subtitle={`${data.scenarioCoverage.passed}/${data.scenarioCoverage.total} успешно`}>
    {data.scenarioCoverage.rows.length ? (
      <div className={styles.evaluationHeatmap}>
        <div className={styles.evaluationHeatmapHeader}>
          <span>Сценарий</span>
          {data.scenarioCoverage.metricColumns.slice(0, 6).map((column) => <span key={column}>{metricLabel(column)}</span>)}
        </div>
        {data.scenarioCoverage.rows.slice(0, 6).map((row) => (
          <div key={row.scenarioId ?? row.scenarioCode} className={styles.evaluationHeatmapRow}>
            <strong>{row.scenarioCode ?? row.title}</strong>
            {row.cells.slice(0, 6).map((cell) => (
              <span key={cell.metricKey} className={`${styles.evaluationHeatCell} ${toneClass(cell.status)}`}>
                {compactNumber(cell.value, 0)}
              </span>
            ))}
          </div>
        ))}
      </div>
    ) : (
      <div className={styles.evaluationCoverageSummary}>
        <div className={styles.evaluationCoverageStat}>
          <span>Всего</span>
          <strong>{data.scenarioCoverage.total}</strong>
        </div>
        <div className={styles.evaluationCoverageStat}>
          <span>Успешно</span>
          <strong>{data.scenarioCoverage.passed}</strong>
        </div>
        <div className={styles.evaluationCoverageStat}>
          <span>С предупреждениями</span>
          <strong>{data.scenarioCoverage.warning}</strong>
        </div>
        <div className={styles.evaluationCoverageStat}>
          <span>Провалено</span>
          <strong>{data.scenarioCoverage.failed}</strong>
        </div>
      </div>
    )}
  </PanelCard>
);

export const RelatedEntitiesPanel: React.FC<{ data: PanelData }> = ({ data }) => {
  const groups = [
    ['Требования', data.relatedEntities.requirements, <BookOpen size={15} />],
    ['Тест-кейсы', data.relatedEntities.testCases, <CheckCircle2 size={15} />],
    ['Документы', data.relatedEntities.documents, <FileText size={15} />],
    ['Инструменты', data.relatedEntities.tools, <Database size={15} />],
    ['Дочерние агенты', data.relatedEntities.childAgents, <Network size={15} />],
  ] as const;
  const hasAnyEntity = groups.some(([, items]) => items.length);

  return (
    <PanelCard title="Связанные сущности" subtitle="Контекст прогона">
      {hasAnyEntity ? <div className={styles.evaluationRelatedGrid}>
        {groups.map(([title, items, icon]) => (
          <div key={title} className={styles.evaluationRelatedGroup}>
            <strong>{icon}{title}</strong>
            {items.slice(0, 3).map((item) => (
              <span key={`${title}-${item.id}`}>{item.label}</span>
            ))}
            {!items.length ? <small>—</small> : null}
          </div>
        ))}
      </div> : (
        <div className={styles.evaluationEmptyPanel}>
          <strong>Связи не прикреплены</strong>
          <span>Для этого run пока нет требований, тестов, документов или дочерних агентов.</span>
        </div>
      )}
    </PanelCard>
  );
};

export const VerdictRail: React.FC<{ data: PanelData }> = ({ data }) => (
  <aside className={styles.evaluationVerdictRail}>
    <div className={`${styles.evaluationVerdictHero} ${toneClass(data.verdictRail.verdict ?? data.verdictRail.status)}`}>
      <span>{data.verdictRail.title}</span>
      <strong>{compactNumber(overallScoreValue(data))} <small>/100</small></strong>
      <p>{data.verdictRail.message}</p>
    </div>
    {typeof data.verdictRail.regressionRisk.value === 'number' ? <div className={styles.evaluationRiskBox}>
      <div>
        <span>Риск регрессии</span>
        <strong>{compactNumber(data.verdictRail.regressionRisk.value)}%</strong>
      </div>
      <StatusPill value={data.verdictRail.regressionRisk.status} />
    </div> : null}
    <div className={styles.evaluationWeightedList}>
      {data.verdictRail.weightedScores.slice(0, 7).map((score) => (
        <div key={score.key} className={styles.evaluationWeightedRow}>
          <span>{metricLabel(score.key, score.label)}</span>
          <i><b className={cspClassName({ width: `${Math.max(3, Math.min(score.value ?? 0, 100))}%` }, toneClass(score.severity))}  /></i>
          <strong>{compactNumber(score.value)}</strong>
        </div>
      ))}
    </div>
    <div className={styles.evaluationBlockers}>
      <strong>{data.verdictRail.canApproveBaseline ? 'Базовый прогон можно утвердить' : 'Блокеры базового прогона'}</strong>
      {data.verdictRail.blockers.length ? data.verdictRail.blockers.map((blocker) => (
        <span key={blocker}><XCircle size={13} />{blocker}</span>
      )) : <span><CheckCircle2 size={13} />Блокеров нет</span>}
    </div>
  </aside>
);
