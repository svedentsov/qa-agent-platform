import React, { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  BarChart3,
  CheckCircle2,
  Circle,
  FileText,
  GitBranch,
  Search,
  Wrench,
} from 'lucide-react';
import { ScoreBadge } from '../components/atoms/ScoreBadge';
import { StatusPill } from '../components/atoms/StatusPill';
import { FilterBar } from '../components/molecules/FilterBar';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { useRunInspector } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  RunInspectorAnomaly,
  RunInspectorEvidence,
  RunInspectorMetricImpact,
  RunInspectorMissingSignal,
  RunInspectorRecommendation,
  RunInspectorResponse,
  RunInspectorSignalValue,
  RunInspectorToolCall,
  RunInspectorTraceEvent,
} from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';

type InspectorTab = 'raw_signals' | 'derived_signals' | 'trace_events' | 'tool_calls' | 'evidence' | 'metrics_impact';

const tabLabels: Record<InspectorTab, string> = {
  raw_signals: 'Сырые сигналы',
  derived_signals: 'Производные сигналы',
  trace_events: 'События трассировки',
  tool_calls: 'Вызовы инструментов',
  evidence: 'Доказательства',
  metrics_impact: 'Влияние метрик',
};

const severityLabels: Record<string, string> = {
  high: 'Высокая',
  medium: 'Средняя',
  low: 'Низкая',
  critical: 'Критичная',
};

const priorityLabels: Record<string, string> = {
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
};

const signalTypeLabels: Record<string, string> = {
  raw: 'сырой',
  derived: 'производный',
};

const traceEventTypeLabels: Record<string, string> = {
  run: 'Запуск',
  llm_request: 'Запрос к языковой модели',
  retriever: 'Извлечение знаний',
  tool_call: 'Вызов инструмента',
  llm_response: 'Ответ языковой модели',
  self_eval: 'Самооценка',
  metric_result: 'Результат метрики',
};

const artifactTypeLabels: Record<string, string> = {
  trace: 'Трасса',
  traceability: 'Трассируемость',
  json: 'JSON-артефакт',
  requirement: 'Требование',
  metric_result: 'Результат метрики',
  audit_event: 'Аудит-событие',
};

const textLabels: Record<string, string> = {
  'Raw Signals': 'Сырые сигналы',
  'Derived Signals': 'Производные сигналы',
  'Trace Events': 'События трассировки',
  'Tool Calls': 'Вызовы инструментов',
  Evidence: 'Доказательства',
  'Metrics Impact': 'Влияние метрик',
  'Run lifecycle': 'Жизненный цикл запуска',
  'High response time': 'Высокое время ответа',
  'Response time is above threshold': 'Время ответа выше порога',
  'Response time is above threshold.': 'Время ответа выше порога.',
  'Response time exceeded the configured operational threshold.': 'Время ответа превысило настроенный операционный порог.',
  'Cost score is below threshold': 'Оценка стоимости ниже порога',
  'Cost efficiency is below the expected score band.': 'Эффективность стоимости ниже ожидаемого диапазона.',
  'Confidence score is below threshold': 'Уверенность ниже порога',
  'Self-evaluation confidence is below the expected confidence band.': 'Самооценка уверенности ниже ожидаемого диапазона.',
  'Tool efficiency is below threshold': 'Эффективность инструментов ниже порога',
  'Tool usage looks less efficient than expected for this run.': 'Использование инструментов менее эффективно, чем ожидалось.',
  'Tool call is slow': 'Вызов инструмента выполнялся медленно',
  'A tool call took longer than the operational budget.': 'Вызов инструмента занял больше времени, чем допускает операционный бюджет.',
  'Metric status requires attention': 'Статус метрики требует внимания',
  'Optimize response time': 'Оптимизировать время ответа',
  'Optimize run response time': 'Оптимизировать время ответа запуска',
  'Check external API latency.': 'Проверьте задержки внешних API.',
  'Check slow LLM, retriever and tool spans linked to this run.': 'Проверьте медленные обращения к языковой модели, извлекателю знаний и инструментам, связанные с этим запуском.',
  'Reduce token and model cost': 'Снизить стоимость токенов и модели',
  'Review prompt context size, retrieval payload and model selection for this run pattern.': 'Проверьте размер контекста промпта, объем данных извлечения и выбор модели для такого типа запусков.',
  'Improve confidence inputs': 'Улучшить входные данные уверенности',
  'Inspect grounding evidence and self-evaluation criteria for confidence loss.': 'Проверьте доказательства привязки к источникам и критерии самооценки.',
  'Improve tool efficiency': 'Повысить эффективность инструментов',
  'Reduce unnecessary tool calls and cache deterministic tool results where possible.': 'Сократите лишние вызовы инструментов и кешируйте детерминированные результаты там, где это возможно.',
  'Review metric impact': 'Проверить влияние метрики',
  'Configure delayed signal collection': 'Настроить сбор задержанного сигнала',
  'Restore required signal collection': 'Восстановить сбор обязательного сигнала',
  'Base score': 'Базовый балл',
  'Anomaly penalty': 'Штраф за аномалии',
  'Missing signal penalty': 'Штраф за отсутствующие сигналы',
  'Adjusted score': 'Скорректированный балл',
  'adjusted = base + penalties': 'скорректированный балл = базовый балл + штрафы',
  'adjustedScore = baseScore - anomalyPenalty - missingSignalPenalty': 'скорректированный балл = базовый балл - штраф за аномалии - штраф за отсутствующие сигналы',
  'finalConfidence = baseConfidence - anomalyPenalty - missingSignalPenalty': 'итоговая уверенность = базовая уверенность - штраф за аномалии - штраф за отсутствующие сигналы',
  'Trace evidence': 'Доказательство трассировки',
  'Trace Links': 'Связи трассировки',
  'Trace Coverage': 'Покрытие трассировки',
  Traceability: 'Трассируемость',
  Quality: 'Качество',
};

const display = (value?: string | null): string => (value && value.trim() ? value : '-');

const normalizeKey = (value?: string | null): string => value?.trim().toLowerCase() ?? '';

const localized = (dictionary: Record<string, string>, value?: string | null): string =>
  dictionary[normalizeKey(value)] ?? display(value);

const translateText = (value?: string | null): string => {
  const text = display(value);
  if (text === '-') {
    return text;
  }
  const exact = textLabels[text.trim()];
  if (exact) {
    return exact;
  }
  const restoreMetric = text.match(/^Restore (.+) collection for metric (.+)\.$/);
  if (restoreMetric) {
    return `Восстановите сбор ${restoreMetric[1]} для метрики ${restoreMetric[2]}.`;
  }
  const restoreSignal = text.match(/^Restore (.+) collection\.$/);
  if (restoreSignal) {
    return `Восстановите сбор ${restoreSignal[1]}.`;
  }
  const postRun = text.match(/^Check post-run collection for (.+)\.$/);
  if (postRun) {
    return `Проверьте сбор послезапускового сигнала ${postRun[1]}.`;
  }
  const metricStatus = text.match(/^Metric status is (.+) for this run\.$/);
  if (metricStatus) {
    return `Статус метрики для этого запуска: ${metricStatus[1]}.`;
  }
  return text;
};

const formatNumber = (value?: number | null, digits = 2): string =>
  value === undefined || value === null || Number.isNaN(value)
    ? '-'
    : new Intl.NumberFormat('ru-RU', {
      maximumFractionDigits: digits,
      minimumFractionDigits: value % 1 === 0 ? 0 : Math.min(2, digits),
    }).format(value);

const formatPercent = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  const normalized = Math.abs(value) <= 1 ? value * 100 : value;
  return `${formatNumber(normalized, 1)}%`;
};

const formatSigned = (value?: number | null, digits = 2): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return `${value > 0 ? '+' : ''}${formatNumber(value, digits)}`;
};

const formatCurrency = (value?: number | null): string =>
  value === undefined || value === null || Number.isNaN(value)
    ? '-'
    : new Intl.NumberFormat('ru-RU', {
      style: 'currency',
      currency: 'USD',
      maximumFractionDigits: 4,
    }).format(value);

const formatDateTime = (value?: string | null): string =>
  value ? new Intl.DateTimeFormat('ru-RU', { dateStyle: 'short', timeStyle: 'medium' }).format(new Date(value)) : '-';

const formatDuration = (durationMs?: number | null): string => {
  if (durationMs === undefined || durationMs === null) {
    return '-';
  }
  if (durationMs < 1000) {
    return `${Math.round(durationMs)} мс`;
  }
  const totalSeconds = Math.round(durationMs / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return minutes > 0 ? `${minutes} мин ${seconds} с` : `${seconds} с`;
};

const stringifyValue = (value: unknown): string => {
  if (value === undefined || value === null) {
    return '-';
  }
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  try {
    return JSON.stringify(value);
  } catch {
    return String(value);
  }
};

const buildSearch = (params: Record<string, string | undefined>): string => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value?.trim()) {
      search.set(key, value.trim());
    }
  });
  const query = search.toString();
  return query ? `?${query}` : '';
};

const impactClass = (value?: number | null): string => {
  if ((value ?? 0) < 0) {
    return styles.lineageImpactNegative;
  }
  if ((value ?? 0) > 0) {
    return styles.lineageImpactPositive;
  }
  return styles.lineageImpactNeutral;
};

const clampPercent = (value?: number | null): number => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return 0;
  }
  const normalized = Math.abs(value) <= 1 ? value * 100 : value;
  return Math.max(0, Math.min(100, normalized));
};

const statusIcon = (status?: string | null) => {
  const normalized = normalizeKey(status);
  if (normalized.includes('success') || normalized.includes('pass') || normalized.includes('resolved') || normalized.includes('completed')) {
    return <CheckCircle2 size={16} />;
  }
  if (normalized.includes('warn') || normalized.includes('missing') || normalized.includes('medium')) {
    return <AlertTriangle size={16} />;
  }
  return <Circle size={16} />;
};

const selectedSignalMatches = (signal: RunInspectorSignalValue, selected?: string | null): boolean =>
  Boolean(selected && signal.code.toLowerCase() === selected.toLowerCase());

const selectedMetricMatches = (metric: RunInspectorMetricImpact, selected?: string | null): boolean =>
  Boolean(selected && metric.metricCode.toLowerCase() === selected.toLowerCase());

export const RunInspectorPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const appliedRunId = searchParams.get('runId')?.trim() ?? '';
  const appliedModelVersionId = searchParams.get('modelVersionId')?.trim() ?? '';
  const appliedProjectId = searchParams.get('projectId')?.trim() ?? '';
  const appliedSelectedSignalCode = searchParams.get('selectedSignalCode')?.trim() ?? '';
  const appliedSelectedMetricCode = searchParams.get('selectedMetricCode')?.trim() ?? '';

  const [runIdInput, setRunIdInput] = useState(appliedRunId);
  const [modelVersionIdInput, setModelVersionIdInput] = useState(appliedModelVersionId);
  const [projectIdInput, setProjectIdInput] = useState(appliedProjectId);
  const [selectedSignalInput, setSelectedSignalInput] = useState(appliedSelectedSignalCode);
  const [selectedMetricInput, setSelectedMetricInput] = useState(appliedSelectedMetricCode);
  const [activeTab, setActiveTab] = useState<InspectorTab>('raw_signals');

  useEffect(() => {
    setRunIdInput(appliedRunId);
    setModelVersionIdInput(appliedModelVersionId);
    setProjectIdInput(appliedProjectId);
    setSelectedSignalInput(appliedSelectedSignalCode);
    setSelectedMetricInput(appliedSelectedMetricCode);
  }, [appliedRunId, appliedModelVersionId, appliedProjectId, appliedSelectedSignalCode, appliedSelectedMetricCode]);

  const query = useMemo(
    () => ({
      modelVersionId: appliedModelVersionId || undefined,
      projectId: appliedProjectId || undefined,
      selectedSignalCode: appliedSelectedSignalCode || undefined,
      selectedMetricCode: appliedSelectedMetricCode || undefined,
      includeTracePayload: false,
    }),
    [appliedModelVersionId, appliedProjectId, appliedSelectedSignalCode, appliedSelectedMetricCode]
  );

  const inspectorQuery = useRunInspector(appliedRunId, query);
  const inspector = inspectorQuery.data;

  const applySearch = () => {
    navigate(`/agentops/run-inspector${buildSearch({
      runId: runIdInput,
      modelVersionId: modelVersionIdInput,
      projectId: projectIdInput,
      selectedSignalCode: selectedSignalInput,
      selectedMetricCode: selectedMetricInput,
    })}`);
  };

  const openLineage = () => {
    navigate(`/agentops/run-lineage${buildSearch({
      runId: appliedRunId || runIdInput,
      modelVersionId: appliedModelVersionId || modelVersionIdInput,
      projectId: appliedProjectId || projectIdInput,
      selectedSignalCode: appliedSelectedSignalCode || selectedSignalInput,
      selectedMetricCode: appliedSelectedMetricCode || selectedMetricInput,
    })}`);
  };

  const selectContext = (params: { signalCode?: string | null; metricCode?: string | null; tab?: InspectorTab }) => {
    if (params.tab) {
      setActiveTab(params.tab);
    }
    navigate(`/agentops/run-inspector${buildSearch({
      runId: appliedRunId,
      modelVersionId: appliedModelVersionId,
      projectId: appliedProjectId,
      selectedSignalCode: params.signalCode ?? appliedSelectedSignalCode,
      selectedMetricCode: params.metricCode ?? appliedSelectedMetricCode,
    })}`);
  };

  const selectedSignalCode = inspector?.selectedContext.selectedSignalCode ?? appliedSelectedSignalCode;
  const selectedMetricCode = inspector?.selectedContext.selectedMetricCode ?? appliedSelectedMetricCode;

  return (
    <AgentOpsGovernanceTemplate
      title="Инспектор запуска"
      subtitle="Операционная диагностика сигналов времени выполнения, событий трассировки, доказательств и влияния на балл конкретного запуска."
    >
      <FilterBar isRefreshing={inspectorQuery.isFetching} onRefresh={() => void inspectorQuery.refetch()}>
        <label className={styles.filterControl}>
          Идентификатор запуска
          <span className={styles.inputWithIcon}>
            <Search size={16} />
            <input
              className={styles.input}
              value={runIdInput}
              onChange={(event) => setRunIdInput(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  applySearch();
                }
              }}
              placeholder="UUID запуска"
            />
          </span>
        </label>
        <label className={styles.filterControl}>
          Версия модели
          <input
            className={styles.input}
            value={modelVersionIdInput}
            onChange={(event) => setModelVersionIdInput(event.target.value)}
            placeholder="опционально"
          />
        </label>
        <label className={styles.filterControl}>
          Проект
          <input
            className={styles.input}
            value={projectIdInput}
            onChange={(event) => setProjectIdInput(event.target.value)}
            placeholder="опционально"
          />
        </label>
        <label className={styles.filterControl}>
          Сигнал
          <input
            className={styles.input}
            value={selectedSignalInput}
            onChange={(event) => setSelectedSignalInput(event.target.value)}
            placeholder="response_time"
          />
        </label>
        <label className={styles.filterControl}>
          Метрика
          <input
            className={styles.input}
            value={selectedMetricInput}
            onChange={(event) => setSelectedMetricInput(event.target.value)}
            placeholder="responsiveness"
          />
        </label>
        <button type="button" className={styles.primaryButton} onClick={applySearch}>
          <Search size={16} />
          Открыть
        </button>
        <button type="button" className={styles.secondaryButton} onClick={openLineage} disabled={!appliedRunId && !runIdInput.trim()}>
          <GitBranch size={16} />
          Линейка
        </button>
      </FilterBar>

      {!appliedRunId ? (
        <div className={styles.emptyState}>Укажите идентификатор запуска, чтобы открыть инспектор сигналов и влияния на итоговый балл.</div>
      ) : null}

      {appliedRunId && inspectorQuery.isLoading ? <div className={styles.loadingState}>Загрузка инспектора запуска...</div> : null}
      {appliedRunId && inspectorQuery.error instanceof Error ? (
        <div className={styles.errorState}>{inspectorQuery.error.message}</div>
      ) : null}

      {inspector ? (
        <>
          <RunHeaderStrip inspector={inspector} />

          <div className={styles.tabs} role="tablist" aria-label="Разделы инспектора запуска">
            {inspector.tabs.map((tab) => {
              const tabCode = tab.code as InspectorTab;
              return (
                <button
                  key={tab.code}
                  type="button"
                  role="tab"
                  aria-selected={activeTab === tabCode}
                  className={`${styles.tabButton} ${activeTab === tabCode ? styles.tabButtonActive : ''}`}
                  onClick={() => setActiveTab(tabCode)}
                >
                  {tabLabels[tabCode] ?? translateText(tab.label)}
                  <span className={styles.groupPill}>{tab.count}</span>
                </button>
              );
            })}
          </div>

          <div className={styles.layout}>
            <div className={styles.mainColumn}>
              {activeTab === 'raw_signals' ? (
                <SignalsPanel
                  title="Сырые сигналы"
                  signals={inspector.rawSignals}
                  selectedSignalCode={selectedSignalCode}
                  onSelect={(signal) => selectContext({ signalCode: signal.code, metricCode: signal.usedMetricCodes[0], tab: 'raw_signals' })}
                />
              ) : null}

              {activeTab === 'derived_signals' ? (
                <SignalsPanel
                  title="Производные сигналы"
                  signals={inspector.derivedSignals}
                  selectedSignalCode={selectedSignalCode}
                  onSelect={(signal) => selectContext({ signalCode: signal.code, metricCode: signal.usedMetricCodes[0], tab: 'derived_signals' })}
                />
              ) : null}

              {activeTab === 'trace_events' ? <TraceEventsPanel events={inspector.traceEvents} /> : null}

              {activeTab === 'tool_calls' ? <ToolCallsPanel toolCalls={inspector.toolCalls} /> : null}

              {activeTab === 'evidence' ? <EvidencePanel evidence={inspector.evidence} /> : null}

              {activeTab === 'metrics_impact' ? (
                <MetricsImpactPanel
                  metrics={inspector.metricsImpact}
                  selectedMetricCode={selectedMetricCode}
                  onSelect={(metric) => selectContext({ metricCode: metric.metricCode, signalCode: metric.signalCodes[0], tab: 'raw_signals' })}
                />
              ) : null}
            </div>

            <aside className={styles.sideColumn}>
              <SignalQualityPanel check={inspector.signalQualityCheck} />
              <AnomaliesPanel
                anomalies={inspector.anomalies}
                onSelect={(anomaly) => selectContext({
                  signalCode: anomaly.signalCode,
                  metricCode: anomaly.metricCode,
                  tab: anomaly.metricCode ? 'metrics_impact' : 'raw_signals',
                })}
              />
              <MissingSignalsPanel
                missingSignals={inspector.missingSignals}
                onSelect={(missingSignal) => selectContext({ signalCode: missingSignal.signalCode, tab: 'raw_signals' })}
              />
              <ScoreImpactPanel scoreImpact={inspector.scoreImpact} />
              <ConfidenceImpactPanel confidenceImpact={inspector.confidenceImpact} />
              <SelectedContextPanel context={inspector.selectedContext} />
              <RecommendationsPanel
                recommendations={inspector.recommendations}
                onSelect={(recommendation) => selectContext({
                  signalCode: recommendation.signalCode,
                  metricCode: recommendation.metricCode,
                  tab: recommendation.metricCode ? 'metrics_impact' : 'raw_signals',
                })}
              />
            </aside>
          </div>
        </>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

const RunHeaderStrip: React.FC<{ inspector: RunInspectorResponse }> = ({ inspector }) => (
  <section className={styles.lineageHeaderStrip}>
    <div>
      <span className={styles.kpiTitle}>ID запуска</span>
      <strong>{inspector.runHeader.runId}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Агент</span>
      <strong>{display(inspector.runHeader.agentName)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Уровень</span>
      <strong>{display(inspector.runHeader.agentLevel)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Сценарий</span>
      <strong>{display(inspector.runHeader.scenario)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Модель</span>
      <strong>{display(inspector.runHeader.modelName)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Окружение</span>
      <strong>{display(inspector.runHeader.environment)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Старт</span>
      <strong>{formatDateTime(inspector.runHeader.startedAt ?? inspector.runHeader.calculatedAt)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Длительность</span>
      <strong>{formatDuration(inspector.runHeader.durationMs)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Стоимость</span>
      <strong>{formatCurrency(inspector.runHeader.costUsd)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Токены</span>
      <strong>{formatNumber(inspector.runHeader.totalTokens, 0)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Уверенность</span>
      <strong>{formatPercent(inspector.runHeader.confidence)}</strong>
    </div>
    <div>
      <span className={styles.kpiTitle}>Вердикт</span>
      <ScoreBadge value={inspector.runHeader.verdict ?? 'no_data'} />
    </div>
  </section>
);

const SignalsPanel: React.FC<{
  title: string;
  signals: RunInspectorSignalValue[];
  selectedSignalCode?: string | null;
  onSelect: (signal: RunInspectorSignalValue) => void;
}> = ({ title, signals, selectedSignalCode, onSelect }) => (
  <SectionPanel title={title} subtitle={`${signals.length} значений`}>
    <div className={styles.tableWrap}>
      <table className={styles.dataTable}>
        <thead>
          <tr>
            <th>Сигнал</th>
            <th>Значение</th>
            <th>Ед. изм.</th>
            <th>Источник</th>
            <th>Время</th>
            <th>Качество</th>
            <th>Метрики</th>
          </tr>
        </thead>
        <tbody>
          {signals.map((signal) => (
            <tr
              key={`${signal.signalType}-${signal.code}-${signal.id ?? signal.observedAt ?? ''}`}
              className={selectedSignalMatches(signal, selectedSignalCode) ? styles.selectedTableRow : undefined}
              onClick={() => onSelect(signal)}
            >
              <td>
                <div className={styles.metricNameCell}>
                  <strong className={styles.metricName}>{translateText(signal.displayName ?? signal.code)}</strong>
                  <span className={styles.metricCode}>{signal.code}</span>
                </div>
              </td>
              <td>{stringifyValue(signal.value ?? signal.numericValue)}</td>
              <td>{display(signal.unit)}</td>
              <td>{display(signal.source)}</td>
              <td>{formatDateTime(signal.observedAt)}</td>
              <td><StatusPill value={signal.qualityStatus ?? 'unknown'} /></td>
              <td>{signal.usedMetricCodes.length > 0 ? signal.usedMetricCodes.join(', ') : '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    {signals.length === 0 ? <span className={styles.emptyInline}>Нет сигналов для выбранного запуска.</span> : null}
  </SectionPanel>
);

const TraceEventsPanel: React.FC<{ events: RunInspectorTraceEvent[] }> = ({ events }) => (
  <SectionPanel title="События трассировки" subtitle={`${events.length} событий`}>
    <div className={styles.tableWrap}>
      <table className={styles.dataTable}>
        <thead>
          <tr>
            <th>Событие</th>
            <th>Тип</th>
            <th>Статус</th>
            <th>Смещение</th>
            <th>Длительность</th>
            <th>Начало</th>
          </tr>
        </thead>
        <tbody>
          {events.map((event, index) => (
            <tr key={event.id ?? `${event.eventType}-${index}`}>
              <td>
                <div className={styles.lineageEventCell}>
                  <span className={styles.lineageStatusIcon}>{statusIcon(event.status)}</span>
                  <span>
                    <strong>{translateText(event.name)}</strong>
                    <small>{event.id ?? '-'}</small>
                  </span>
                </div>
              </td>
              <td>{localized(traceEventTypeLabels, event.eventType)}</td>
              <td><StatusPill value={event.status ?? 'unknown'} /></td>
              <td>{formatDuration(event.offsetMs)}</td>
              <td>{formatDuration(event.durationMs)}</td>
              <td>{formatDateTime(event.startedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    {events.length === 0 ? <span className={styles.emptyInline}>События трассировки пока не записаны; экран остается доступным без детальной трассировки.</span> : null}
  </SectionPanel>
);

const ToolCallsPanel: React.FC<{ toolCalls: RunInspectorToolCall[] }> = ({ toolCalls }) => (
  <SectionPanel title="Вызовы инструментов" subtitle={`${toolCalls.length} вызовов`}>
    <div className={styles.tableWrap}>
      <table className={styles.dataTable}>
        <thead>
          <tr>
            <th>Инструмент</th>
            <th>Статус</th>
            <th>Смещение</th>
            <th>Длительность</th>
            <th>Вход</th>
            <th>Выход</th>
            <th>Ошибка</th>
          </tr>
        </thead>
        <tbody>
          {toolCalls.map((toolCall, index) => (
            <tr key={toolCall.id ?? `${toolCall.name}-${index}`}>
              <td>{display(toolCall.name)}</td>
              <td><StatusPill value={toolCall.status ?? 'unknown'} /></td>
              <td>{formatDuration(toolCall.offsetMs)}</td>
              <td>{formatDuration(toolCall.durationMs)}</td>
              <td>{display(toolCall.inputSummary)}</td>
              <td>{display(toolCall.outputSummary)}</td>
              <td>{display(toolCall.errorMessage)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    {toolCalls.length === 0 ? <span className={styles.emptyInline}>В этом запуске нет отдельных событий вызова инструментов.</span> : null}
  </SectionPanel>
);

const EvidencePanel: React.FC<{ evidence: RunInspectorEvidence[] }> = ({ evidence }) => (
  <SectionPanel title="Доказательства" subtitle={`${evidence.length} артефактов`}>
    <div className={styles.tableWrap}>
      <table className={styles.dataTable}>
        <thead>
          <tr>
            <th>Артефакт</th>
            <th>Тип</th>
            <th>URI</th>
            <th>Хеш</th>
            <th>Создан</th>
          </tr>
        </thead>
        <tbody>
          {evidence.map((artifact, index) => (
            <tr key={artifact.id ?? `${artifact.name}-${index}`}>
              <td>{translateText(artifact.name)}</td>
              <td>{localized(artifactTypeLabels, artifact.artifactType)}</td>
              <td>{display(artifact.uri)}</td>
              <td>{display(artifact.contentHash)}</td>
              <td>{formatDateTime(artifact.createdAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    {evidence.length === 0 ? <span className={styles.emptyInline}>Связанные доказательства не найдены.</span> : null}
  </SectionPanel>
);

const MetricsImpactPanel: React.FC<{
  metrics: RunInspectorMetricImpact[];
  selectedMetricCode?: string | null;
  onSelect: (metric: RunInspectorMetricImpact) => void;
}> = ({ metrics, selectedMetricCode, onSelect }) => (
  <SectionPanel title="Влияние метрик" subtitle={`${metrics.length} метрик`}>
    <div className={styles.tableWrap}>
      <table className={styles.dataTable}>
        <thead>
          <tr>
            <th>Метрика</th>
            <th>Группа</th>
            <th>Исходное значение</th>
            <th>Балл</th>
            <th>Вес</th>
            <th>Вклад</th>
            <th>Статус</th>
            <th>Сигналы</th>
          </tr>
        </thead>
        <tbody>
          {metrics.map((metric) => (
            <tr
              key={metric.metricResultId ?? metric.metricCode}
              className={selectedMetricMatches(metric, selectedMetricCode) ? styles.selectedTableRow : undefined}
              onClick={() => onSelect(metric)}
            >
              <td>
                <div className={styles.metricNameCell}>
                  <strong className={styles.metricName}>{translateText(metric.metricName ?? metric.metricCode)}</strong>
                  <span className={styles.metricCode}>{metric.metricCode}</span>
                </div>
              </td>
              <td>{translateText(metric.groupName ?? metric.groupCode)}</td>
              <td>{formatNumber(metric.rawValue, 4)}</td>
              <td>
                <RatioBar value={metric.normalizedScore} />
                <span className={styles.emptyInline}>{formatPercent(metric.normalizedScore)}</span>
              </td>
              <td>{formatPercent(metric.weightPercent)}</td>
              <td className={impactClass(metric.contribution)}>{formatSigned(metric.contribution, 3)}</td>
              <td><StatusPill value={metric.status ?? 'unknown'} /></td>
              <td>{metric.signalCodes.length > 0 ? metric.signalCodes.join(', ') : '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    {metrics.length === 0 ? <span className={styles.emptyInline}>Для запуска еще нет рассчитанных результатов метрик.</span> : null}
  </SectionPanel>
);

const AnomaliesPanel: React.FC<{
  anomalies: RunInspectorAnomaly[];
  onSelect: (anomaly: RunInspectorAnomaly) => void;
}> = ({ anomalies, onSelect }) => (
  <SectionPanel title={`Аномалии (${anomalies.length})`}>
    <div className={styles.eventList}>
      {anomalies.map((anomaly) => (
        <button key={anomaly.code} type="button" className={styles.eventCard} onClick={() => onSelect(anomaly)}>
          <span className={styles.eventHeader}>
            <strong>{translateText(anomaly.title)}</strong>
            <span className={styles.priorityPill}>{localized(severityLabels, anomaly.severity)}</span>
          </span>
          <span className={styles.emptyInline}>
            {display(anomaly.signalCode ?? anomaly.metricCode)} · факт {formatNumber(anomaly.actualValue, 3)} · порог {formatNumber(anomaly.thresholdValue, 3)}
          </span>
          <span className={impactClass(anomaly.scoreImpact)}>{formatSigned(anomaly.scoreImpact, 3)} балла</span>
          <span className={styles.emptyInline}>{translateText(anomaly.explanation)}</span>
        </button>
      ))}
      {anomalies.length === 0 ? <span className={styles.emptyInline}>Аномалии для запуска не обнаружены.</span> : null}
    </div>
  </SectionPanel>
);

const MissingSignalsPanel: React.FC<{
  missingSignals: RunInspectorMissingSignal[];
  onSelect: (signal: RunInspectorMissingSignal) => void;
}> = ({ missingSignals, onSelect }) => (
  <SectionPanel title={`Отсутствующие сигналы (${missingSignals.length})`}>
    <div className={styles.eventList}>
      {missingSignals.map((signal) => (
        <button key={signal.signalCode} type="button" className={styles.eventCard} onClick={() => onSelect(signal)}>
          <span className={styles.eventHeader}>
            <strong>{translateText(signal.displayName ?? signal.signalCode)}</strong>
            <span className={styles.priorityPill}>{signal.delayed ? 'Задержан' : 'Нет данных'}</span>
          </span>
          <span className={styles.emptyInline}>
            {signal.signalCode} · {display(signal.source)} · {display(signal.expectedFrequency)}
          </span>
          <span className={impactClass(signal.scoreImpact)}>{formatSigned(signal.scoreImpact, 3)} балла</span>
          <span className={styles.emptyInline}>{translateText(signal.recommendation ?? signal.reason)}</span>
        </button>
      ))}
      {missingSignals.length === 0 ? <span className={styles.emptyInline}>Обязательные сигналы присутствуют или не участвуют в активных метриках.</span> : null}
    </div>
  </SectionPanel>
);

const SignalQualityPanel: React.FC<{ check?: RunInspectorResponse['signalQualityCheck'] }> = ({ check }) => (
  <SectionPanel title="Качество сигналов">
    {!check ? (
      <div className={styles.emptyState}>Проверка качества сигналов для запуска еще не выполнялась</div>
    ) : (
      <div className={styles.stack}>
        <div className={styles.scoreHero}>
          {check.metricCalculationStatus === 'blocked' ? (
            <AlertTriangle size={30} color="#dc2626" />
          ) : (
            <CheckCircle2 size={30} color="#16a34a" />
          )}
          <div>
            <StatusPill value={check.metricCalculationStatus} />
            <p className={styles.panelSubtitle}>{formatDateTime(check.completedAt)}</p>
          </div>
        </div>
        <div className={styles.drawerThresholdGrid}>
          <div>
            <span>Critical</span>
            <strong>{check.severityCounts.critical}</strong>
          </div>
          <div>
            <span>Medium</span>
            <strong>{check.severityCounts.medium}</strong>
          </div>
          <div>
            <span>Low</span>
            <strong>{check.severityCounts.low}</strong>
          </div>
        </div>
        <div className={styles.eventList}>
          {check.violations.slice(0, 3).map((violation) => (
            <article key={violation.id} className={styles.eventCard}>
              <div className={styles.eventHeader}>
                <StatusPill value={violation.severity} />
                <span className={styles.smallText}>{violation.signalCode}</span>
              </div>
              <div className={styles.metricNameCell}>
                <strong className={styles.metricName}>{violation.ruleName}</strong>
                <span className={styles.metricCode}>{violation.ruleCode}</span>
              </div>
              <p className={styles.insightDescription}>{violation.message}</p>
              <div className={styles.detailRow}>
                <span>Факт</span>
                <strong>{stringifyValue(violation.actualValue)}</strong>
              </div>
              <div className={styles.detailRow}>
                <span>Ожидание</span>
                <strong>{stringifyValue(violation.expectedValue)}</strong>
              </div>
            </article>
          ))}
          {check.violations.length === 0 ? <div className={styles.emptyState}>Нарушений нет</div> : null}
        </div>
      </div>
    )}
  </SectionPanel>
);

const ScoreImpactPanel: React.FC<{ scoreImpact?: RunInspectorResponse['scoreImpact'] }> = ({ scoreImpact }) => (
  <SectionPanel title="Влияние на итоговый балл">
    <div className={styles.drawerThresholdGrid}>
      <div>
        <span>Базовый балл</span>
        <strong>{formatPercent(scoreImpact?.baseScore)}</strong>
      </div>
      <div>
        <span>Штраф аномалий</span>
        <strong className={impactClass(scoreImpact?.anomalyPenalty)}>{formatSigned(scoreImpact?.anomalyPenalty, 3)}</strong>
      </div>
      <div>
        <span>Штраф отсутствий</span>
        <strong className={impactClass(scoreImpact?.missingSignalPenalty)}>{formatSigned(scoreImpact?.missingSignalPenalty, 3)}</strong>
      </div>
      <div>
        <span>Скорректированный</span>
        <strong>{formatPercent(scoreImpact?.adjustedScore)}</strong>
      </div>
    </div>
    <p className={styles.lineageExplanation}>{translateText(scoreImpact?.formula)}</p>
    <div className={styles.lineageContributorBlock}>
      {(scoreImpact?.items ?? []).map((item) => (
        <div key={item.code} className={styles.lineageContributorRow}>
          <span>
            <strong>{translateText(item.label)}</strong>
            <small>{item.code}</small>
          </span>
          <em className={impactClass(item.value)}>{formatSigned(item.value, 3)}</em>
        </div>
      ))}
    </div>
  </SectionPanel>
);

const ConfidenceImpactPanel: React.FC<{ confidenceImpact?: RunInspectorResponse['confidenceImpact'] }> = ({ confidenceImpact }) => (
  <SectionPanel title="Влияние на уверенность">
    <div className={styles.drawerThresholdGrid}>
      <div>
        <span>Базовая</span>
        <strong>{formatPercent(confidenceImpact?.baseConfidence)}</strong>
      </div>
      <div>
        <span>Аномалии</span>
        <strong className={impactClass(confidenceImpact?.anomalyPenalty)}>{formatSigned(confidenceImpact?.anomalyPenalty, 3)}</strong>
      </div>
      <div>
        <span>Отсутствия</span>
        <strong className={impactClass(confidenceImpact?.missingSignalPenalty)}>{formatSigned(confidenceImpact?.missingSignalPenalty, 3)}</strong>
      </div>
      <div>
        <span>Итоговая</span>
        <strong>{formatPercent(confidenceImpact?.finalConfidence)}</strong>
      </div>
    </div>
    <p className={styles.lineageExplanation}>{translateText(confidenceImpact?.formula)}</p>
  </SectionPanel>
);

const SelectedContextPanel: React.FC<{ context: RunInspectorResponse['selectedContext'] }> = ({ context }) => (
  <SectionPanel title="Выбранный контекст">
    <div className={styles.lineageSelectedSummary}>
      <strong>{display(context.selectedSignalCode ?? context.selectedMetricCode)}</strong>
      <StatusPill value={context.signal?.qualityStatus ?? context.metric?.status ?? 'no_data'} />
      <span>{context.signal ? stringifyValue(context.signal.value ?? context.signal.numericValue) : formatPercent(context.metric?.normalizedScore)}</span>
      <span className={impactClass(context.metric?.contribution)}>{formatSigned(context.metric?.contribution, 3)}</span>
    </div>
    <div className={styles.lineageChain}>
      {context.signal ? (
        <div className={styles.lineageChainStep}>
          <span><Circle size={14} /></span>
          <div>
            <strong>{translateText(context.signal.displayName ?? context.signal.code)}</strong>
            <small>{context.signal.code} · {localized(signalTypeLabels, context.signal.signalType)}</small>
          </div>
          <em>{display(context.signal.unit)}</em>
        </div>
      ) : null}
      {context.metric ? (
        <div className={styles.lineageChainStep}>
          <span><BarChart3 size={14} /></span>
          <div>
            <strong>{translateText(context.metric.metricName ?? context.metric.metricCode)}</strong>
            <small>{context.metric.metricCode} · {translateText(context.metric.groupName)}</small>
          </div>
          <em>{formatPercent(context.metric.normalizedScore)}</em>
        </div>
      ) : null}
      {context.traceEvents.slice(0, 3).map((event) => (
        <div key={event.id ?? event.name} className={styles.lineageChainStep}>
          <span><GitBranch size={14} /></span>
          <div>
            <strong>{translateText(event.name)}</strong>
            <small>{localized(traceEventTypeLabels, event.eventType)} · {formatDuration(event.durationMs)}</small>
          </div>
        </div>
      ))}
      {context.evidence.slice(0, 3).map((artifact) => (
        <div key={artifact.id ?? artifact.uri} className={styles.lineageChainStep}>
          <span><FileText size={14} /></span>
          <div>
            <strong>{translateText(artifact.name)}</strong>
            <small>{localized(artifactTypeLabels, artifact.artifactType)} · {display(artifact.uri)}</small>
          </div>
        </div>
      ))}
    </div>
    {context.notes.length > 0 ? <span className={styles.emptyInline}>{context.notes.join(' ')}</span> : null}
  </SectionPanel>
);

const RecommendationsPanel: React.FC<{
  recommendations: RunInspectorRecommendation[];
  onSelect: (recommendation: RunInspectorRecommendation) => void;
}> = ({ recommendations, onSelect }) => (
  <SectionPanel title="Рекомендации">
    <div className={styles.ruleSignalList}>
      {recommendations.map((recommendation) => (
        <button key={recommendation.code} type="button" className={styles.recommendationCard} onClick={() => onSelect(recommendation)}>
          <span className={styles.ruleSignalIcon}>
            <Wrench size={16} />
          </span>
          <span>
            <span className={styles.ruleSignalHeader}>
              <strong>{translateText(recommendation.title)}</strong>
              <span className={styles.priorityPill}>{localized(priorityLabels, recommendation.priority)}</span>
            </span>
            <span className={styles.emptyInline}>{translateText(recommendation.description)}</span>
            <span className={styles.emptyInline}>
              {display(recommendation.signalCode ?? recommendation.metricCode)} · ожидаемый эффект {formatSigned(recommendation.expectedImpact, 3)}
            </span>
          </span>
        </button>
      ))}
      {recommendations.length === 0 ? <span className={styles.emptyInline}>Нет рекомендаций без фактических сигналов риска.</span> : null}
    </div>
  </SectionPanel>
);

const RatioBar: React.FC<{ value?: number | null }> = ({ value }) => (
  <div className={styles.progressTrack} aria-hidden="true">
    <div className={styles.progressFill} style={{ width: `${clampPercent(value)}%` }} />
  </div>
);
