import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  Bell,
  BookOpen,
  Bot,
  CheckCircle2,
  CircleHelp,
  Database,
  FileText,
  GitBranch,
  Network,
  Play,
  PlusCircle,
  Search,
  ShieldAlert,
  SlidersHorizontal,
  Workflow,
  XCircle,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import { useAgentEvaluationPanel, useAgentMetricsDashboard, useCreateAgentOpsRecommendation } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { AgentEvaluationPanelResponse } from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';

const statusLabels: Record<string, string> = {
  pass: 'Пройдено',
  passed: 'Пройдено',
  success: 'Успешно',
  successful: 'Успешно',
  good: 'Хорошо',
  warn: 'Требует внимания',
  warning: 'Требует внимания',
  attention: 'Требует внимания',
  fail: 'Провалено',
  failed: 'Провалено',
  blocked: 'Заблокировано',
  critical: 'Критично',
  no_data: 'Нет данных',
  unknown: 'Неизвестно',
  approvable: 'Можно утвердить',
  requires_attention: 'Требует внимания',
};

const groupLabels: Record<string, string> = {
  overall_score: 'Общий балл',
  functional_quality: 'Функц. качество',
  reliability: 'Надежность',
  security: 'Безопасность',
  compliance: 'Комплаенс',
  performance: 'Производительность',
  cost: 'Стоимость',
  reproducibility: 'Воспроизводимость',
  coverage: 'Покрытие',
  approval_rate: 'Доля одобрения',
  regression_risk: 'Риск регрессии',
};

const tabLabels: Record<'input' | 'output' | 'signals' | 'metrics' | 'trace' | 'artifacts', string> = {
  input: 'Вход',
  output: 'Выход',
  signals: 'Сигналы',
  metrics: 'Метрики',
  trace: 'Трасса',
  artifacts: 'Артефакты',
};

type PanelData = AgentEvaluationPanelResponse;
type FailedAssertion = PanelData['failedAssertions'][number];
type AgentCatalogItem = PanelData['agentCatalog'][number]['agents'][number];

const buildSearch = (params: Record<string, string | number | boolean | null | undefined>) => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, String(value));
    }
  });
  const value = search.toString();
  return value ? `?${value}` : '';
};

const normalize = (value?: string | null) => value?.toLowerCase().trim() ?? '';

const toneClass = (value?: string | null) => {
  const normalized = normalize(value);
  if (normalized.includes('block') || normalized.includes('critical') || normalized.includes('fail') || normalized.includes('error')) {
    return styles.evaluationToneFail;
  }
  if (normalized.includes('warn') || normalized.includes('attention') || normalized.includes('medium') || normalized.includes('degrad')) {
    return styles.evaluationToneWarn;
  }
  if (normalized.includes('pass') || normalized.includes('success') || normalized.includes('good') || normalized.includes('approv')) {
    return styles.evaluationTonePass;
  }
  return styles.evaluationToneNeutral;
};

const statusLabel = (status?: string | null) => statusLabels[normalize(status)] ?? status ?? 'Нет данных';

const displayValue = (value?: string | null, empty = 'Не указано') => {
  const normalized = normalize(value);
  if (!normalized || normalized === 'unknown' || normalized === 'no_data') {
    return empty;
  }
  return value as string;
};

const headerSubtitle = (data: PanelData) =>
  `${displayValue(data.header.agentName, 'Агент не указан')} · ${displayValue(data.header.agentLevel, 'уровень не указан')}`;

const compactNumber = (value?: number | null, fraction = 1) => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '—';
  }
  return Intl.NumberFormat('ru-RU', { maximumFractionDigits: fraction }).format(value);
};

const compactDate = (value?: string | null) => {
  if (!value) {
    return '—';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const compactDuration = (value?: number | null) => {
  if (value === undefined || value === null) {
    return '—';
  }
  if (value >= 1000) {
    return `${compactNumber(value / 1000, 2)}с`;
  }
  return `${Math.round(value)}мс`;
};

const preview = (value: unknown) => {
  if (value === undefined || value === null || value === '') {
    return '—';
  }
  if (typeof value === 'string') {
    return value.length > 80 ? `${value.slice(0, 77)}...` : value;
  }
  try {
    const text = JSON.stringify(value);
    return text.length > 80 ? `${text.slice(0, 77)}...` : text;
  } catch {
    return String(value);
  }
};

const metricLabel = (key?: string | null, fallback?: string | null) =>
  (key && groupLabels[key]) || fallback || key?.replaceAll('_', ' ') || 'Метрика';

const assertionNeedles = (assertion?: FailedAssertion | null) =>
  [assertion?.code, assertion?.metricCode, assertion?.signalCode, assertion?.scenarioCode, assertion?.source]
    .filter((value): value is string => Boolean(value))
    .map((value) => normalize(value));

const matchesAssertion = (assertion: FailedAssertion | undefined, values: Array<string | null | undefined>) => {
  if (!assertion) {
    return false;
  }
  const needles = assertionNeedles(assertion);
  if (!needles.length) {
    return false;
  }
  const haystack = values.map((value) => normalize(value)).join(' ');
  return needles.some((needle) => needle && haystack.includes(needle));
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

const StatusPill: React.FC<{ value?: string | null; compact?: boolean }> = ({ value, compact = false }) => (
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

const KpiStrip: React.FC<{ data: PanelData }> = ({ data }) => (
  <section className={styles.evaluationKpiStrip}>
    {data.kpis.map((kpi) => (
      <article key={kpi.key} className={`${styles.evaluationKpiCard} ${toneClass(kpi.severity)}`}>
        <div className={styles.evaluationKpiTitle}>{metricLabel(kpi.key, kpi.title)}</div>
        <div className={styles.evaluationKpiValue}>{kpi.formattedValue ?? compactNumber(kpi.value)}</div>
        <div className={styles.evaluationKpiMeta}>
          <span>{kpi.statusLabel ?? statusLabel(kpi.severity)}</span>
          {typeof kpi.delta === 'number' ? (
            <strong className={toneClass(kpi.deltaDirection)}>{kpi.deltaDirection === 'degraded' ? '↓' : kpi.deltaDirection === 'improved' ? '↑' : '→'} {compactNumber(Math.abs(kpi.delta))}</strong>
          ) : null}
        </div>
      </article>
    ))}
  </section>
);

const SecondaryStrip: React.FC<{ data: PanelData }> = ({ data }) => (
  <section className={styles.evaluationSecondaryStrip}>
    {data.secondaryMetrics.slice(0, 14).map((metric) => (
      <div key={metric.key} className={styles.evaluationSecondaryMetric}>
        <span>{metric.label}</span>
        <strong>{metric.value}{metric.unit && !String(metric.value).includes(metric.unit) ? ` ${metric.unit}` : ''}</strong>
      </div>
    ))}
  </section>
);

const AgentRail: React.FC<{ data: PanelData; onSelectAgent: (agent: AgentCatalogItem) => void }> = ({ data, onSelectAgent }) => {
  const filters = [
    ['Тип агента', displayValue(data.header.agentLevel)],
    ['Проект', displayValue(data.header.projectId)],
    ['Окружение', displayValue(data.header.environment)],
    ['Модель', displayValue(data.header.modelName)],
    ['Период', compactDate(data.context.periodEnd)],
    ['SLA', data.qualityChecks.some((check) => check.blocking) ? 'Нарушен' : 'OK'],
  ];
  const catalog = data.agentCatalog ?? [];

  return (
    <aside className={styles.evaluationLeftRail}>
      <div className={styles.evaluationRailBlock}>
        <div className={styles.evaluationRailHeader}>
          <strong>Каталог агентов</strong>
          <SlidersHorizontal size={15} />
        </div>
        <label className={styles.evaluationSearch}>
          <Search size={14} />
          <input value={data.header.agentName ?? ''} readOnly aria-label="Поиск агента" />
        </label>
        <div className={styles.evaluationAgentTree}>
          {catalog.length ? catalog.map((group) => (
            <div key={group.level} className={styles.evaluationTreeGroup}>
              <span>{group.level} {group.title} ({group.total})</span>
              {group.agents.map((agent) => (
                <button
                  type="button"
                  key={`${group.level}-${agent.name}`}
                  className={agent.selected ? styles.evaluationTreeItemActive : styles.evaluationTreeItem}
                  title={agent.lastRunId
                    ? agent.description ?? agent.categoryLabel ?? agent.name
                    : 'Открыть фильтр агента и найти последний run'}
                  onClick={() => onSelectAgent(agent)}
                >
                  <Bot size={13} />
                  <span>{agent.name}</span>
                  {agent.selected ? <CheckCircle2 size={13} /> : null}
                </button>
              ))}
            </div>
          )) : (
            <div className={styles.evaluationEmptyInline}>Каталог агентов недоступен для этого прогона</div>
          )}
        </div>
      </div>

      <div className={styles.evaluationRailBlock}>
        <div className={styles.evaluationAgentSummary}>
          <Workflow size={22} />
          <div>
            <strong>{displayValue(data.header.agentName, 'Агент не указан')}</strong>
            <span>{displayValue(data.header.agentLevel, 'уровень не указан')} · {statusLabel(data.header.status)}</span>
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
    </aside>
  );
};

const BaselineTable: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="Сравнение прогнозов" subtitle={data.context.baselineFound ? 'Текущий прогон против базового' : 'Базовый прогон не найден'}>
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
          {data.baselineComparison.slice(0, 9).map((row) => (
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
  </PanelCard>
);

const MetricProfile: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="Профиль метрик" subtitle="Группы оценки">
    <div className={styles.evaluationProfileList}>
      {data.metricProfile.axes.slice(0, 8).map((axis) => (
        <div key={axis.key} className={styles.evaluationProfileRow}>
          <span>{metricLabel(axis.key, axis.label)}</span>
          <div className={styles.evaluationProfileTrack}>
            <i style={{ width: `${Math.max(4, Math.min(axis.value ?? 0, 100))}%` }} className={toneClass(axis.severity)} />
          </div>
          <strong>{compactNumber(axis.value)}</strong>
        </div>
      ))}
    </div>
  </PanelCard>
);

const TrendPanel: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="Тренд" subtitle="Последние точки по прогону">
    <div className={styles.evaluationTrendStack}>
      {data.trends.series.slice(0, 4).map((series) => (
        <div key={series.key} className={styles.evaluationTrendRow}>
          <div>
            <strong>{series.label}</strong>
            <span>{series.points.length ? `${series.points.length} точек` : 'Нет данных'}</span>
          </div>
          <MiniLine points={series.points} tone={series.severity} />
          <b>{compactNumber(series.points[series.points.length - 1]?.value)}</b>
        </div>
      ))}
    </div>
  </PanelCard>
);

const QualityChecks: React.FC<{ data: PanelData; selectedAssertion?: FailedAssertion }> = ({ data, selectedAssertion }) => (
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

const TracePanel: React.FC<{ data: PanelData; selectedAssertion?: FailedAssertion }> = ({ data, selectedAssertion }) => (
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

const DataTabs: React.FC<{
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
  return (
    <PanelCard title="Вкладки данных" subtitle="Вход, выход, сигналы, метрики, трасса, артефакты">
      <div className={styles.evaluationTabs}>
        {(['input', 'output', 'signals', 'metrics', 'trace', 'artifacts'] as const).map((item) => (
          <button key={item} type="button" className={tab === item ? styles.evaluationTabActive : styles.evaluationTab} onClick={() => setTab(item)}>
            {tabLabels[item]}
          </button>
        ))}
      </div>
      {tab === 'signals' ? (
        <div className={styles.evaluationSelectorList}>
          {signalRows.slice(0, 10).map((signal) => (
            <button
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
            </button>
          ))}
          {!signalRows.length ? <div className={styles.evaluationEmptyInline}>Нет сигналов</div> : null}
        </div>
      ) : tab === 'metrics' ? (
        <div className={styles.evaluationSelectorList}>
          {data.dataTabs.metricsImpact.slice(0, 10).map((metric) => (
            <button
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
            </button>
          ))}
          {!data.dataTabs.metricsImpact.length ? <pre className={styles.evaluationJsonPreview}>{JSON.stringify(payload, null, 2)}</pre> : null}
        </div>
      ) : (
        <pre className={styles.evaluationJsonPreview}>{JSON.stringify(payload, null, 2)}</pre>
      )}
    </PanelCard>
  );
};

const ArtifactsPanel: React.FC<{ data: PanelData }> = ({ data }) => (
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

const RunHistoryPanel: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="История прогонов" subtitle="Последние 10">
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
  </PanelCard>
);

const FailedAssertionsPanel: React.FC<{
  data: PanelData;
  selectedAssertionCode?: string;
  creatingRecommendation: boolean;
  onSelectAssertion: (code: string) => void;
  onCreateRecommendation: () => void;
}> = ({ data, selectedAssertionCode, creatingRecommendation, onSelectAssertion, onCreateRecommendation }) => (
  <PanelCard title="Провалившиеся ассерты" subtitle={`${data.failedAssertions.length} найдено`}>
    <div className={styles.evaluationAssertionList}>
      {data.failedAssertions.slice(0, 8).map((assertion) => (
        <button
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
        </button>
      ))}
      {data.failedAssertions.length ? (
        <button
          type="button"
          className={styles.evaluationPanelAction}
          onClick={onCreateRecommendation}
          disabled={!selectedAssertionCode || creatingRecommendation}
        >
          <PlusCircle size={14} />
          <span>{creatingRecommendation ? 'Создаем...' : 'Создать рекомендацию'}</span>
        </button>
      ) : null}
      {!data.failedAssertions.length ? <div className={styles.evaluationEmptyInline}>Нет проваленных ассертов</div> : null}
    </div>
  </PanelCard>
);

const ScenarioCoveragePanel: React.FC<{ data: PanelData }> = ({ data }) => (
  <PanelCard title="Покрытие сценариев" subtitle={`${data.scenarioCoverage.passed}/${data.scenarioCoverage.total} успешно`}>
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
      {!data.scenarioCoverage.rows.length ? <div className={styles.evaluationEmptyInline}>Нет сценариев</div> : null}
    </div>
  </PanelCard>
);

const RelatedEntitiesPanel: React.FC<{ data: PanelData }> = ({ data }) => {
  const groups = [
    ['Требования', data.relatedEntities.requirements, <BookOpen size={15} />],
    ['Тест-кейсы', data.relatedEntities.testCases, <CheckCircle2 size={15} />],
    ['Документы', data.relatedEntities.documents, <FileText size={15} />],
    ['Инструменты', data.relatedEntities.tools, <Database size={15} />],
    ['Дочерние агенты', data.relatedEntities.childAgents, <Network size={15} />],
  ] as const;
  return (
    <PanelCard title="Связанные сущности" subtitle="Контекст прогона">
      <div className={styles.evaluationRelatedGrid}>
        {groups.map(([title, items, icon]) => (
          <div key={title} className={styles.evaluationRelatedGroup}>
            <strong>{icon}{title}</strong>
            {items.slice(0, 3).map((item) => (
              <span key={`${title}-${item.id}`}>{item.label}</span>
            ))}
            {!items.length ? <small>—</small> : null}
          </div>
        ))}
      </div>
    </PanelCard>
  );
};

const VerdictRail: React.FC<{ data: PanelData }> = ({ data }) => (
  <aside className={styles.evaluationVerdictRail}>
    <div className={`${styles.evaluationVerdictHero} ${toneClass(data.verdictRail.verdict ?? data.verdictRail.status)}`}>
      <span>{data.verdictRail.title}</span>
      <strong>{compactNumber(data.verdictRail.score)} <small>/100</small></strong>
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
          <i><b style={{ width: `${Math.max(3, Math.min(score.value ?? 0, 100))}%` }} className={toneClass(score.severity)} /></i>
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

export const AgentEvaluationPanelPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const runId = params.get('runId') ?? undefined;
  const query = useMemo(() => ({
    projectId: params.get('projectId') ?? undefined,
    modelVersionId: params.get('modelVersionId') ?? undefined,
    agentName: params.get('agentName') ?? undefined,
    selectedSignalCode: params.get('selectedSignalCode') ?? undefined,
    selectedMetricCode: params.get('selectedMetricCode') ?? undefined,
    start: params.get('start') ?? undefined,
    end: params.get('end') ?? undefined,
    compareStart: params.get('compareStart') ?? undefined,
    compareEnd: params.get('compareEnd') ?? undefined,
    includeTracePayload: params.get('includeTracePayload') === 'true',
  }), [params]);
  const latestRunQuery = useAgentMetricsDashboard({
    projectId: query.projectId,
    modelVersionId: query.modelVersionId,
    start: query.start,
    end: query.end,
    compareStart: query.compareStart,
    compareEnd: query.compareEnd,
    agentName: query.agentName,
    sortBy: 'lastRunAt',
    sortDirection: 'desc',
    limit: 1,
  });
  const panel = useAgentEvaluationPanel(runId, query);
  const createRecommendation = useCreateAgentOpsRecommendation();
  const [selectedAssertionCode, setSelectedAssertionCode] = useState<string>();
  const latestRun = latestRunQuery.data?.agents.find((agent) => agent.lastRunId);
  const latestRunMatchesRequestedAgent = !query.agentName || normalize(latestRun?.agentName) === normalize(query.agentName);

  useEffect(() => {
    if (runId || !latestRun?.lastRunId || !latestRunMatchesRequestedAgent) {
      return;
    }
    navigate(`/agentops/evaluation-panel${buildSearch({
      ...Object.fromEntries(params.entries()),
      runId: latestRun.lastRunId,
      projectId: latestRun.projectId ?? query.projectId,
    })}`);
  }, [latestRun?.lastRunId, latestRun?.projectId, latestRunMatchesRequestedAgent, navigate, params, query.projectId, runId]);

  if (!runId) {
    if (latestRunQuery.isLoading) {
      return (
        <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle="Ищем последний реальный прогон">
          <div className={styles.loadingState}>Загружаем последний AgentOps run...</div>
        </AgentOpsGovernanceTemplate>
      );
    }

    if (latestRunQuery.isError) {
      return (
        <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle="Не удалось найти прогон">
          <div className={styles.errorState}>Не удалось загрузить список реальных AgentOps прогонов.</div>
        </AgentOpsGovernanceTemplate>
      );
    }

    if (latestRun?.lastRunId && latestRunMatchesRequestedAgent) {
      return (
        <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle="Открываем последний прогон">
          <div className={styles.loadingState}>Открываем run `{latestRun.lastRunId}`...</div>
        </AgentOpsGovernanceTemplate>
      );
    }

    return (
      <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle="Нет реальных прогонов">
        <div className={styles.emptyState}>
          {query.agentName
            ? `Для агента ${query.agentName} реальные AgentOps прогоны пока не найдены. Запустите оценку на странице метрик агентов или выберите агента с доступным run.`
            : 'Реальные AgentOps прогоны пока не найдены. Запустите оценку на странице метрик агентов или откройте панель с конкретным `runId`.'}
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (panel.isLoading) {
    return (
      <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle="Загрузка агрегированных данных">
        <div className={styles.loadingState}>Загрузка панели оценки...</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (panel.isError || !panel.data) {
    return (
      <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle="Не удалось загрузить данные">
        <div className={styles.errorState}>Панель оценки недоступна для runId `{runId}`.</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  const data = panel.data;
  const selectedAssertion = data.failedAssertions.find((assertion) => assertion.code === selectedAssertionCode);
  const updatePanelSelection = (updates: Record<string, string | undefined>) => {
    navigate(`/agentops/evaluation-panel${buildSearch({ ...Object.fromEntries(params.entries()), ...updates })}`);
  };
  const selectAgent = (agent: AgentCatalogItem) => {
    if (agent.selected) {
      return;
    }
    if (!agent.lastRunId) {
      navigate(`/agentops/evaluation-panel${buildSearch({
        ...Object.fromEntries(params.entries()),
        runId: undefined,
        agentName: agent.name,
        projectId: query.projectId,
        modelVersionId: query.modelVersionId,
        selectedSignalCode: undefined,
        selectedMetricCode: undefined,
      })}`);
      return;
    }
    navigate(`/agentops/evaluation-panel${buildSearch({
      ...Object.fromEntries(params.entries()),
      runId: agent.lastRunId,
      agentName: undefined,
      projectId: query.projectId,
      modelVersionId: query.modelVersionId,
      selectedSignalCode: undefined,
      selectedMetricCode: undefined,
    })}`);
  };
  const createRecommendationFromAssertion = () => {
    if (!selectedAssertion) {
      return;
    }
    createRecommendation.mutate({
      projectId: data.header.projectId,
      agentName: data.header.agentName,
      scorecardId: data.header.scorecardId,
      priority: normalize(selectedAssertion.severity).includes('critical') || normalize(selectedAssertion.severity).includes('high') ? 'high' : 'medium',
      title: `Исправить: ${selectedAssertion.title}`,
      description: [
        selectedAssertion.title,
        selectedAssertion.metricCode ? `Метрика: ${selectedAssertion.metricCode}` : null,
        selectedAssertion.signalCode ? `Сигнал: ${selectedAssertion.signalCode}` : null,
        selectedAssertion.scenarioCode ? `Сценарий: ${selectedAssertion.scenarioCode}` : null,
        `Ожидалось: ${preview(selectedAssertion.expectedValue)}`,
        `Фактически: ${preview(selectedAssertion.actualValue)}`,
      ].filter(Boolean).join('\n'),
      expectedImpact: {
        source: 'agent_evaluation_panel',
        assertionCode: selectedAssertion.code,
        metricCode: selectedAssertion.metricCode,
        signalCode: selectedAssertion.signalCode,
        scenarioCode: selectedAssertion.scenarioCode,
        runId: data.header.runId,
      },
      status: 'open',
    });
  };

  return (
    <AgentOpsGovernanceTemplate title="Универсальная панель оценки" subtitle={headerSubtitle(data)} hideHeader>
      <div className={styles.evaluationPanelShell}>
        <header className={styles.evaluationTopbar}>
          <div className={styles.evaluationBrand}>
            <Workflow size={28} />
            <strong>Платформа AI-агентов</strong>
            <span>Оценка агентов / Универсальная панель оценки</span>
          </div>
          <div className={styles.evaluationTopbarActions}>
            <button type="button" title="Уведомления"><Bell size={17} /></button>
            <button type="button" title="Документация"><BookOpen size={17} /></button>
            <button type="button" title="Справка"><CircleHelp size={17} /></button>
            <span>Команда QA</span>
            <b>QA</b>
          </div>
        </header>

        <div className={styles.evaluationPanelLayout}>
          <AgentRail data={data} onSelectAgent={selectAgent} />
          <main className={styles.evaluationMainColumn}>
            <KpiStrip data={data} />
            <SecondaryStrip data={data} />

            <div className={styles.evaluationTopGrid}>
              <BaselineTable data={data} />
              <MetricProfile data={data} />
              <TrendPanel data={data} />
              <QualityChecks data={data} selectedAssertion={selectedAssertion} />
            </div>

            <div className={styles.evaluationExecutionGrid}>
              <TracePanel data={data} selectedAssertion={selectedAssertion} />
              <DataTabs
                data={data}
                selectedSignalCode={query.selectedSignalCode}
                selectedMetricCode={query.selectedMetricCode}
                onSelectSignal={(selectedSignalCode) => updatePanelSelection({ selectedSignalCode })}
                onSelectMetric={(selectedMetricCode) => updatePanelSelection({ selectedMetricCode })}
              />
              <ArtifactsPanel data={data} />
            </div>

            <div className={styles.evaluationBottomGrid}>
              <RunHistoryPanel data={data} />
              <FailedAssertionsPanel
                data={data}
                selectedAssertionCode={selectedAssertionCode}
                creatingRecommendation={createRecommendation.isPending}
                onSelectAssertion={setSelectedAssertionCode}
                onCreateRecommendation={createRecommendationFromAssertion}
              />
              <ScenarioCoveragePanel data={data} />
              <RelatedEntitiesPanel data={data} />
            </div>
          </main>
          <VerdictRail data={data} />
        </div>

        <footer className={styles.evaluationFooterActions}>
          <button type="button" onClick={() => panel.refetch()}>
            <Activity size={15} />
            <span>Обновить панель</span>
          </button>
          <button type="button" onClick={() => navigate(`/agentops/run-inspector${buildSearch({ runId })}`)}>
            <BarChart3 size={15} />
            <span>Инспектор</span>
          </button>
          <button type="button" onClick={() => navigate(`/agentops/run-lineage${buildSearch({ runId })}`)}>
            <GitBranch size={15} />
            <span>Трассировка</span>
          </button>
        </footer>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
