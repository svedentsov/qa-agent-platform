import React, { CSSProperties, useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  ChevronRight,
  Circle,
  Clock3,
  Copy,
  Database,
  FilePenLine,
  Filter,
  GitBranch,
  Search,
  ShieldAlert,
  SlidersHorizontal,
  Wrench,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import { useRunInspector } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  RunInspectorExtractedSignal,
  RunInspectorMissingSignal,
  RunInspectorRecommendation,
  RunInspectorResponse,
  RunInspectorSignalValue,
  RunInspectorSuspiciousValue,
  RunInspectorTraceEvent,
  RunInspectorTriggeredCheck,
} from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label } from '@fluentui/react-components';

const statusLabels: Record<string, string> = {
  success: 'Успешно',
  successful: 'Успешно',
  completed: 'Успешно',
  pass: 'Пройдено',
  passed: 'Пройдено',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  blocked: 'Заблокировано',
  violations: 'С нарушениями',
  success_with_violations: 'Успешно с нарушениями',
  failed: 'Ошибка',
  failure: 'Ошибка',
  error: 'Ошибка',
  high: 'Высокое',
  medium: 'Среднее',
  low: 'Низкое',
  critical: 'Критично',
  no_data: 'Нет данных',
  unknown: 'Неизвестно',
  good: 'Хорошо',
  attention: 'Требует внимания',
};

const signalLabels: Record<string, string> = {
  prompt: 'Запрос',
  response: 'Ответ',
  tool_calls: 'Вызовы инструментов',
  tool_results: 'Результаты инструментов',
  citations: 'Цитаты',
  requirement_links: 'Связи с требованиями',
  reviewer_flags: 'Флаги ревьюера',
  guardrail_results: 'Результаты защитных правил',
  token_usage: 'Использование токенов',
  latency: 'Задержка',
  latency_ms: 'Задержка',
  response_time: 'Время ответа',
  input_tokens: 'Входные токены',
  prompt_tokens: 'Токены запроса',
  output_tokens: 'Выходные токены',
  completion_tokens: 'Токены ответа',
  total_tokens: 'Всего токенов',
  cost_usd: 'Стоимость',
  total_cost_usd: 'Общая стоимость',
  structured_output: 'Структурированный вывод',
  long_answer: 'Длинный ответ',
  language: 'Язык',
  intent: 'Намерение',
  routing_decision: 'Решение маршрутизации',
  user_sentiment: 'Настроение пользователя',
  session_id: 'ID сессии',
  customer_tier: 'Уровень клиента',
  ab_test_bucket: 'A/B сегмент',
  user_satisfaction: 'Удовлетворённость пользователя',
};

const textLabels: Record<string, string> = {
  'response time': 'Время ответа',
  'input tokens': 'Входные токены',
  'prompt tokens': 'Токены запроса',
  'output tokens': 'Выходные токены',
  'completion tokens': 'Токены ответа',
  'total tokens': 'Всего токенов',
  'structured output': 'Структурированный вывод',
  'structured output flag': 'Флаг структурированного вывода',
  'structured output required': 'Структурированный вывод обязателен',
  'structured output is required.': 'Требуется структурированный вывод.',
  'structured output is required before schema-sensitive quality metrics are trusted.':
    'Структурированный вывод обязателен перед расчётом метрик, зависящих от схемы ответа.',
  'optimize response time': 'Оптимизировать время ответа',
  'check external api latency.': 'Проверьте задержку внешнего API.',
  'responsiveness': 'Оперативность',
  'quality': 'Качество',
  'cost score': 'Оценка стоимости',
  'user satisfaction': 'Удовлетворённость пользователя',
  'survey response is delayed.': 'Ответ на опрос задерживается.',
  'collect post-chat survey.': 'Соберите опрос после диалога.',
  high: 'Высокое',
  violation: 'Нарушение',
  'hard gate': 'Жёсткая проверка',
  'latency is above threshold.': 'Задержка выше порога.',
  'latency is above the configured operational threshold.': 'Задержка выше настроенного операционного порога.',
  'total token usage is above the configured budget for this run pattern.':
    'Общее использование токенов выше бюджета для этого типа запуска.',
  'run cost is above the configured attention threshold.': 'Стоимость запуска выше настроенного порога внимания.',
  'tool call duration is above the operational budget.': 'Длительность вызова инструмента выше операционного бюджета.',
};

const sourceEventLabels: Record<string, string> = {
  runtime: 'Выполнение',
  'agent.observer': 'Наблюдатель агента',
  tool_call: 'Вызов инструмента',
  tool_calls: 'Вызовы инструментов',
  tool_result: 'Результат инструмента',
  tool_results: 'Результаты инструментов',
  llm_usage: 'Использование языковой модели',
  llm_response: 'Ответ языковой модели',
  model_response: 'Ответ модели',
  prompt_logs: 'Логи запроса',
  signal_quality: 'Проверка качества сигналов',
  hard_gate: 'Жёсткая проверка',
  get_order_info: 'Получение данных заказа',
};

const extractionRuleLabels: Record<string, string> = {
  'capture.prompt': 'Сбор запроса',
  'capture.response': 'Сбор ответа',
  'capture.tool_calls': 'Сбор вызовов инструментов',
  'capture.tool_results': 'Сбор результатов инструментов',
  'capture.input_tokens': 'Сбор входных токенов',
  'capture.output_tokens': 'Сбор выходных токенов',
  'capture.total_tokens': 'Сбор общего числа токенов',
  'extract.citations': 'Извлечение цитат',
  'extract.req_links': 'Извлечение связей с требованиями',
  'capture.reviewer_flags': 'Сбор флагов ревьюера',
  'capture.guardrails': 'Сбор защитных правил',
  'capture.usage': 'Сбор использования',
  'calc.latency': 'Расчёт задержки',
  'validate.schema': 'Проверка схемы',
  'derive.long_answer': 'Расчёт длины ответа',
  'detect.language': 'Определение языка',
  'nlp.sentiment': 'Определение настроения',
  'classify.intent': 'Классификация намерения',
  'routing.decision': 'Решение маршрутизации',
  'capture.session_id': 'Сбор ID сессии',
  'derive.signal': 'Расчёт производного сигнала',
};

const unitLabels: Record<string, string> = {
  ms: 'мс',
  мс: 'мс',
  sec: 'с',
  second: 'с',
  seconds: 'с',
  s: 'с',
  tokens: 'токены',
  token: 'токен',
  bool: 'логический',
  boolean: 'логический',
  number: 'число',
  string: 'строка',
  json: 'JSON',
  usd: 'USD',
};

const recommendationTitleLabels: Record<string, string> = {
  optimize_response_time: 'Оптимизировать время ответа',
  fix_check_structured_output_required: 'Включить структурированный вывод',
  review_suspicious_response_time: 'Проверить причины высокой задержки',
  restore_signal_user_satisfaction: 'Восстановить сбор обязательного сигнала',
};

const statusTone = (value?: string | null): string => {
  const normalized = normalize(value);
  if (
    normalized.includes('fail')
    || normalized.includes('error')
    || normalized.includes('critical')
    || normalized.includes('block')
    || normalized.includes('high')
    || normalized.includes('ошиб')
    || normalized.includes('крит')
    || normalized.includes('высок')
  ) {
    return styles.statusDanger;
  }
  if (
    normalized.includes('warn')
    || normalized.includes('medium')
    || normalized.includes('violation')
    || normalized.includes('предуп')
    || normalized.includes('сред')
    || normalized.includes('наруш')
    || normalized.includes('вниман')
  ) {
    return styles.statusWarning;
  }
  if (
    normalized.includes('success')
    || normalized.includes('completed')
    || normalized.includes('pass')
    || normalized.includes('успеш')
    || normalized.includes('пройден')
  ) {
    return styles.statusSuccess;
  }
  return styles.statusNeutral;
};

const normalize = (value?: string | null): string => value?.trim().toLowerCase() ?? '';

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

const display = (value?: string | number | null): string => {
  if (value === undefined || value === null || String(value).trim() === '') {
    return '-';
  }
  return String(value);
};

const translateText = (value?: string | null): string => {
  const raw = display(value);
  if (raw === '-') {
    return raw;
  }
  return textLabels[normalize(raw)] ?? raw;
};

const labelForStatus = (value?: string | null): string => statusLabels[normalize(value)] ?? translateText(value);
const labelForUnit = (value?: string | null): string => unitLabels[normalize(value)] ?? display(value);
const labelForSourceEvent = (value?: string | null): string => sourceEventLabels[normalize(value)] ?? translateText(value);
const labelForExtractionRule = (value?: string | null): string => extractionRuleLabels[normalize(value)] ?? display(value);
const labelForSignal = (code?: string | null, fallback?: string | null): string =>
  signalLabels[normalize(code)] ?? translateText(fallback ?? code);

const labelForRecommendationTitle = (recommendation: RunInspectorRecommendation): string =>
  recommendationTitleLabels[normalize(recommendation.code)] ?? translateText(recommendation.title);

const formatNumber = (value?: number | null, digits = 1): string =>
  value === undefined || value === null || Number.isNaN(value)
    ? '-'
    : new Intl.NumberFormat('ru-RU', {
      maximumFractionDigits: digits,
      minimumFractionDigits: value % 1 === 0 ? 0 : Math.min(digits, 1),
    }).format(value);

const normalizeRatio = (value?: number | null): number | null => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return null;
  }
  return Math.abs(value) <= 1 ? value * 100 : value;
};

const formatPercent = (value?: number | null, digits = 1): string => {
  const percent = normalizeRatio(value);
  return percent === null ? '-' : `${formatNumber(percent, digits)}%`;
};

const formatSignedPercent = (value?: number | null): string => {
  const percent = normalizeRatio(value);
  if (percent === null) {
    return '-';
  }
  return `${percent > 0 ? '+' : ''}${formatNumber(percent, 1)}%`;
};

const hasMeaningfulValue = (value?: string | number | null): boolean => {
  if (value === null || value === undefined) {
    return false;
  }
  const normalizedValue = String(value).trim();
  return normalizedValue.length > 0 && normalizedValue !== '-';
};

const copyText = async (value: string): Promise<void> => {
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(value);
    return;
  }

  const textarea = document.createElement('textarea');
  textarea.value = value;
  textarea.style.position = 'fixed';
  textarea.style.opacity = '0';
  document.body.appendChild(textarea);
  textarea.select();
  document.execCommand('copy');
  textarea.remove();
};

const formatCurrency = (value?: number | null): string =>
  value === undefined || value === null || Number.isNaN(value)
    ? '-'
    : new Intl.NumberFormat('ru-RU', {
      style: 'currency',
      currency: 'USD',
      maximumFractionDigits: 4,
    }).format(value);

const formatDuration = (durationMs?: number | null): string => {
  if (durationMs === undefined || durationMs === null) {
    return '-';
  }
  const totalSeconds = Math.max(0, Math.round(durationMs / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  return [hours, minutes, seconds].map((part) => part.toString().padStart(2, '0')).join(':');
};

const formatOffset = (offsetMs?: number | null): string => {
  if (offsetMs === undefined || offsetMs === null) {
    return '00:00.000';
  }
  const seconds = Math.floor(offsetMs / 1000);
  const millis = Math.max(0, offsetMs % 1000);
  return `00:${seconds.toString().padStart(2, '0')}.${millis.toString().padStart(3, '0')}`;
};

const stringifyValue = (value: unknown, pretty = false): string => {
  if (value === undefined || value === null) {
    return '-';
  }
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  try {
    return JSON.stringify(value, null, pretty ? 2 : 0);
  } catch {
    return String(value);
  }
};

const isSelectedSignal = (row: RunInspectorExtractedSignal, selected?: string | null): boolean =>
  Boolean(selected && row.signalCode.toLowerCase() === selected.toLowerCase());

const toSignalRows = (signals: RunInspectorSignalValue[]): RunInspectorExtractedSignal[] =>
  signals.map((signal) => ({
    id: signal.id,
    signalCode: signal.code,
    displayName: signal.displayName ?? signal.code,
    rawValue: signal.value ?? signal.numericValue,
    rawValuePreview: stringifyValue(signal.value ?? signal.numericValue),
    unit: signal.unit ?? signal.signalType,
    sourceEvent: signal.source ?? 'runtime',
    extractionRule: signal.formula ?? `capture.${signal.code}`,
    quality: signal.qualityStatus === 'high' ? 0.98 : null,
    qualityStatus: signal.qualityStatus,
    usedMetricCodes: signal.usedMetricCodes ?? [],
    usedMetricLabel: signal.usedMetricCodes?.[0],
    contribution: null,
    contributionLabel: undefined,
    payload: {
      value: signal.value ?? signal.numericValue,
      provenance: signal.provenance ?? {},
    },
    provenance: signal.provenance ?? {},
  }));

export const RunInspectorPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const appliedRunId = searchParams.get('runId')?.trim() ?? '';
  const appliedModelVersionId = searchParams.get('modelVersionId')?.trim() ?? '';
  const appliedProjectId = searchParams.get('projectId')?.trim() ?? '';
  const appliedSelectedSignalCode = searchParams.get('selectedSignalCode')?.trim() ?? '';
  const appliedSelectedMetricCode = searchParams.get('selectedMetricCode')?.trim() ?? '';

  const [runIdInput, setRunIdInput] = useState(appliedRunId);
  const [signalSearch, setSignalSearch] = useState('');
  const [qualityFilter, setQualityFilter] = useState<'all' | 'used' | 'issues'>('all');

  useEffect(() => {
    setRunIdInput(appliedRunId);
  }, [appliedRunId]);

  const inspectorQuery = useRunInspector(appliedRunId, {
    modelVersionId: appliedModelVersionId || undefined,
    projectId: appliedProjectId || undefined,
    selectedSignalCode: appliedSelectedSignalCode || undefined,
    selectedMetricCode: appliedSelectedMetricCode || undefined,
    includeTracePayload: false,
  });
  const inspector = inspectorQuery.data;

  const signalRows = useMemo(() => {
    if (!inspector) {
      return [];
    }
    return inspector.extractedSignals?.length
      ? inspector.extractedSignals
      : toSignalRows([...(inspector.rawSignals ?? []), ...(inspector.derivedSignals ?? [])]);
  }, [inspector]);

  const selectedSignalCode = inspector?.selectedContext?.selectedSignalCode ?? appliedSelectedSignalCode;
  const selectedMetricCode = inspector?.selectedContext?.selectedMetricCode ?? appliedSelectedMetricCode;
  const selectedSignal = signalRows.find((row) => isSelectedSignal(row, selectedSignalCode))
    ?? (selectedSignalCode ? null : signalRows[0])
    ?? null;

  const filteredSignals = useMemo(() => {
    const query = signalSearch.trim().toLowerCase();
    return signalRows.filter((row) => {
      const haystack = [
        row.signalCode,
        labelForSignal(row.signalCode, row.displayName),
        row.rawValuePreview,
        labelForUnit(row.unit),
        labelForSourceEvent(row.sourceEvent),
        labelForExtractionRule(row.extractionRule),
        translateText(row.usedMetricLabel ?? row.usedMetricCodes?.[0]),
      ].join(' ').toLowerCase();
      const matchesSearch = !query || haystack.includes(query);
      const matchesFilter = qualityFilter === 'all'
        || (qualityFilter === 'used' && (row.usedMetricCodes?.length ?? 0) > 0)
        || (qualityFilter === 'issues' && (
          normalize(row.qualityStatus).includes('low')
          || normalize(row.qualityStatus).includes('fail')
          || normalize(row.qualityStatus).includes('missing')
        ));
      return matchesSearch && matchesFilter;
    });
  }, [qualityFilter, signalRows, signalSearch]);

  const openRun = () => {
    navigate(`/agentops/run-inspector${buildSearch({
      runId: runIdInput,
      modelVersionId: appliedModelVersionId,
      projectId: appliedProjectId,
      selectedSignalCode: appliedSelectedSignalCode,
      selectedMetricCode: appliedSelectedMetricCode,
    })}`);
  };

  const selectSignal = (row: RunInspectorExtractedSignal) => {
    navigate(`/agentops/run-inspector${buildSearch({
      runId: appliedRunId,
      modelVersionId: appliedModelVersionId,
      projectId: appliedProjectId,
      selectedSignalCode: row.signalCode,
      selectedMetricCode: row.usedMetricCodes?.[0] ?? selectedMetricCode,
    })}`);
  };

  const selectMetric = (metricCode?: string | null, signalCode?: string | null) => {
    navigate(`/agentops/run-inspector${buildSearch({
      runId: appliedRunId,
      modelVersionId: appliedModelVersionId,
      projectId: appliedProjectId,
      selectedSignalCode: signalCode ?? selectedSignalCode,
      selectedMetricCode: metricCode ?? selectedMetricCode,
    })}`);
  };

  const openLineage = () => {
    navigate(`/agentops/run-lineage${buildSearch({
      runId: appliedRunId || runIdInput,
      modelVersionId: appliedModelVersionId,
      projectId: appliedProjectId,
      selectedSignalCode,
      selectedMetricCode,
    })}`);
  };

  const openScenarioDraft = () => {
    const draftUrl = inspector?.runHeader?.scenarioBuilderUrl;
    if (draftUrl) {
      navigate(draftUrl);
    }
  };

  return (
    <AgentOpsGovernanceTemplate title="" subtitle="" hideHeader>
      <div className={styles.inspectorPage}>
        <header className={styles.inspectorTopBar}>
          <div className={styles.inspectorTitleBlock}>
            <div className={styles.inspectorTitleRow}>
              <h1>Инспектор запуска</h1>
              <nav className={styles.inspectorBreadcrumbs} aria-label="Навигационная цепочка">
                <Button
                  type="button"
                  appearance="subtle"
                  className={styles.inspectorBreadcrumbLink}
                  onClick={() => navigate('/ai-agent-testing/trajectories')}
                >
                  Запуски
                </Button>
                <span>/</span>
                <span title={appliedRunId || runIdInput || undefined}>{display(appliedRunId || runIdInput)}</span>
              </nav>
            </div>
          </div>
          <div className={styles.inspectorActions}>
            <Label className={styles.inspectorRunSearch}>
              <Search size={15} />
              <Input
                value={runIdInput}
                onChange={(event) => setRunIdInput(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter') {
                    openRun();
                  }
                }}
                placeholder="ID запуска"
                aria-label="ID запуска"
                title={runIdInput || undefined}
              />
            </Label>
            <Button type="button" className={styles.secondaryButton} onClick={openRun} title="Открыть запуск по указанному ID">
              <Search size={16} />
              Открыть
            </Button>
            <Button
              type="button"
              className={styles.secondaryButton}
              onClick={openLineage}
              disabled={!appliedRunId && !runIdInput.trim()}
              title="Открыть граф происхождения сигналов и метрик"
            >
              <GitBranch size={16} />
              Граф связей
            </Button>
            {inspector?.runHeader?.scenarioBuilderUrl ? (
              <Button
                type="button"
                className={styles.secondaryButton}
                onClick={openScenarioDraft}
                title="Открыть сценарий запуска"
              >
                <FilePenLine size={16} />
                Сценарий
              </Button>
            ) : null}
            <Button
              type="button"
              className={styles.secondaryButton}
              onClick={() => navigate(`/agentops/runs/${encodeURIComponent(appliedRunId || runIdInput)}/review${buildSearch({
                modelVersionId: appliedModelVersionId,
                projectId: appliedProjectId,
                selectedSignalCode,
                selectedMetricCode,
              })}`)}
              disabled={!appliedRunId && !runIdInput.trim()}
              title="Открыть детальный аудит запуска"
            >
              <ShieldAlert size={16} />
              Аудит
            </Button>
          </div>
        </header>

        {!appliedRunId ? (
          <div className={styles.inspectorEmptyState}>
            <Database size={28} />
            <strong>Укажите ID запуска</strong>
            <span>Инспектор откроет трассу, извлечённые сигналы, оценку и диагностические проверки конкретного запуска.</span>
            <Button type="button" className={styles.secondaryButton} onClick={() => navigate('/ai-agent-testing')}>
              Открыть результаты запусков
            </Button>
          </div>
        ) : null}

        {appliedRunId && inspectorQuery.isLoading ? (
          <div className={styles.loadingState}>Загрузка инспектора запуска...</div>
        ) : null}

        {appliedRunId && inspectorQuery.error instanceof Error ? (
          <div className={styles.errorState}>{inspectorQuery.error.message}</div>
        ) : null}

        {inspector ? (
          <>
            <RunMetadataStrip inspector={inspector} />
            <div className={styles.inspectorOverviewGrid}>
              <TraceTimeline events={inspector.traceEvents ?? []} />
              <ScoreSummaryPanel inspector={inspector} />
            </div>
            <div className={styles.inspectorGrid}>
              <section className={styles.inspectorCenterColumn}>
                <ExtractedSignalsPanel
                  rows={filteredSignals}
                  allCount={signalRows.length}
                  selectedSignalCode={selectedSignal?.signalCode}
                  search={signalSearch}
                  qualityFilter={qualityFilter}
                  onSearch={setSignalSearch}
                  onQualityFilter={setQualityFilter}
                  onSelect={selectSignal}
                />
                <SignalPayloadPanel row={selectedSignal} requestedSignalCode={selectedSignalCode} />
              </section>
              <aside className={styles.inspectorRightRail}>
                <MissingSignalsPanel
                  missingSignals={inspector.missingSignals ?? []}
                  completenessEvaluated={(inspector.metricsImpact?.length ?? 0) > 0}
                  onSelect={(signal) => selectMetric(null, signal.signalCode)}
                />
                <SuspiciousValuesPanel values={inspector.suspiciousValues ?? []} onSelect={(value) => selectMetric(null, value.signalCode)} />
                <TriggeredChecksPanel checks={inspector.triggeredChecks ?? []} onSelect={(check) => selectMetric(check.metricCode, check.signalCode)} />
                <RecommendationsPanel recommendations={inspector.recommendations ?? []} onSelect={(item) => selectMetric(item.metricCode, item.signalCode)} />
              </aside>
            </div>
          </>
        ) : null}
      </div>
    </AgentOpsGovernanceTemplate>
  );
};

const StatusChip: React.FC<{ value?: string | null; children?: React.ReactNode }> = ({ value, children }) => (
  <span className={`${styles.statusPill} ${statusTone(value)}`}>{children ?? labelForStatus(value)}</span>
);

const RunMetadataStrip: React.FC<{ inspector: RunInspectorResponse }> = ({ inspector }) => {
  const header = inspector.runHeader;
  return (
    <section className={styles.inspectorMetaStrip}>
      <MetaCell label="ID запуска" value={header.runId} wide />
      <MetaCell label="Агент" value={header.agentName} />
      <MetaCell label="Модель" value={header.modelName} />
      {hasMeaningfulValue(header.scenario) ? <MetaCell label="Сценарий" value={header.scenario} /> : null}
      {hasMeaningfulValue(header.environment) ? <MetaCell label="Окружение" value={header.environment} /> : null}
      <MetaCell label="Длительность" value={formatDuration(header.durationMs)} />
      {header.costUsd !== null && header.costUsd !== undefined
        ? <MetaCell label="Стоимость" value={formatCurrency(header.costUsd)} />
        : null}
      <div className={styles.inspectorMetaCell}>
        <span className={styles.inspectorMetaLabel}>Статус</span>
        <StatusChip value={header.operationalStatus ?? header.status ?? header.verdict} />
      </div>
    </section>
  );
};

const MetaCell: React.FC<{ label: string; value?: string | number | null; wide?: boolean }> = ({ label, value, wide }) => (
  <div className={`${styles.inspectorMetaCell} ${wide ? styles.inspectorMetaCellWide : ''}`}>
    <span className={styles.inspectorMetaLabel}>{label}</span>
    <strong className={styles.inspectorMetaValue} title={display(value)}>{display(value)}</strong>
  </div>
);

const TraceTimeline: React.FC<{ events: RunInspectorTraceEvent[] }> = ({ events }) => (
  <section className={`${styles.inspectorPanel} ${styles.inspectorTimelinePanel}`}>
    <div className={styles.inspectorPanelHeader}>
      <div>
        <h2>Трассировка выполнения</h2>
        <span>{events.length} шагов</span>
      </div>
      <GitBranch size={17} />
    </div>
    <div className={styles.inspectorTimelineList}>
      {events.map((event, index) => (
        <article key={event.id ?? `${event.name}-${index}`} className={styles.inspectorTimelineItem}>
          <time>{formatOffset(event.offsetMs)}</time>
          <span className={`${styles.inspectorTimelineMarker} ${statusTone(event.status)}`}>
            {normalize(event.status).includes('success') ? <CheckCircle2 size={13} /> : <Circle size={12} />}
          </span>
          <div>
            <strong>{labelForSourceEvent(event.name ?? event.eventType)}</strong>
            <small>{labelForSourceEvent(event.eventType)} · {formatDuration(event.durationMs)}</small>
          </div>
        </article>
      ))}
      {events.length === 0 ? <div className={styles.inspectorTimelineEmpty}>События трассировки не найдены.</div> : null}
    </div>
  </section>
);

const ExtractedSignalsPanel: React.FC<{
  rows: RunInspectorExtractedSignal[];
  allCount: number;
  selectedSignalCode?: string | null;
  search: string;
  qualityFilter: 'all' | 'used' | 'issues';
  onSearch: (value: string) => void;
  onQualityFilter: (value: 'all' | 'used' | 'issues') => void;
  onSelect: (row: RunInspectorExtractedSignal) => void;
}> = ({ rows, allCount, selectedSignalCode, search, qualityFilter, onSearch, onQualityFilter, onSelect }) => (
  <section className={styles.inspectorPanel}>
    <div className={styles.inspectorSignalsHeader}>
      <div>
        <h2>Извлечённые сигналы ({allCount})</h2>
        <span>{rows.length} отображается</span>
      </div>
      <Label className={styles.inspectorSignalSearch}>
        <Search size={15} />
        <Input
          value={search}
          onChange={(event) => onSearch(event.target.value)}
          placeholder="Поиск сигнала..."
          aria-label="Поиск сигнала"
        />
      </Label>
      <div className={styles.inspectorSegmentedControl} aria-label="Фильтр сигналов">
        <Button type="button" className={qualityFilter === 'all' ? styles.inspectorSegmentActive : ''} onClick={() => onQualityFilter('all')}>
          <Filter size={14} />
          Все
        </Button>
        <Button type="button" className={qualityFilter === 'used' ? styles.inspectorSegmentActive : ''} onClick={() => onQualityFilter('used')}>
          <SlidersHorizontal size={14} />
          В метриках
        </Button>
        <Button type="button" className={qualityFilter === 'issues' ? styles.inspectorSegmentActive : ''} onClick={() => onQualityFilter('issues')}>
          <AlertTriangle size={14} />
          Риски
        </Button>
      </div>
    </div>
    <div className={styles.inspectorTableWrap}>
      <table className={styles.inspectorSignalTable}>
        <thead>
          <tr>
            <th>Сигнал</th>
            <th>Значение</th>
            <th>Источник и правило</th>
            <th>Качество</th>
            <th>Метрика и вклад</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <tr
              key={[
                row.id ?? row.signalCode,
                row.sourceEvent ?? 'source',
                row.extractionRule ?? 'rule',
                row.usedMetricCodes?.join(',') ?? row.usedMetricLabel ?? 'metric',
                index,
              ].join(':')}
              className={isSelectedSignal(row, selectedSignalCode) ? styles.inspectorSelectedRow : ''}
              onClick={() => onSelect(row)}
            >
              <td data-label="Сигнал">
                <Button
                  type="button"
                  className={styles.inspectorSignalNameButton}
                  title={`${labelForSignal(row.signalCode, row.displayName)} (${row.signalCode})`}
                  onClick={(event) => {
                    event.stopPropagation();
                    onSelect(row);
                  }}
                >
                  <ChevronRight size={14} />
                  <span>
                    <strong>{labelForSignal(row.signalCode, row.displayName)}</strong>
                    <small>{row.signalCode}</small>
                  </span>
                </Button>
              </td>
              <td data-label="Значение" className={styles.inspectorTableStack}>
                <strong
                  className={styles.inspectorMono}
                  title={display(row.rawValuePreview ?? stringifyValue(row.rawValue))}
                >
                  {display(row.rawValuePreview ?? stringifyValue(row.rawValue))}
                </strong>
                <small>{labelForUnit(row.unit)}</small>
              </td>
              <td data-label="Источник и правило" className={styles.inspectorTableStack}>
                <strong title={labelForSourceEvent(row.sourceEvent)}>{labelForSourceEvent(row.sourceEvent)}</strong>
                <small className={styles.inspectorMono} title={labelForExtractionRule(row.extractionRule)}>
                  {labelForExtractionRule(row.extractionRule)}
                </small>
              </td>
              <td data-label="Качество"><QualityBadge value={row.quality} status={row.qualityStatus} /></td>
              <td
                data-label="Метрика и вклад"
                className={styles.inspectorMetricImpact}
              >
                <strong title={translateText(row.usedMetricLabel ?? row.usedMetricCodes?.[0])}>
                  {translateText(row.usedMetricLabel ?? row.usedMetricCodes?.[0])}
                </strong>
                <small className={Number(row.contribution ?? 0) < 0 ? styles.lineageImpactNegative : styles.lineageImpactPositive}>
                  {row.contributionLabel ?? formatSignedPercent(row.contribution)}
                </small>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length === 0 ? <div className={styles.emptyState}>Сигналы не найдены.</div> : null}
    </div>
  </section>
);

const QualityBadge: React.FC<{ value?: number | null; status?: string | null }> = ({ value, status }) => {
  const percent = normalizeRatio(value);
  const normalizedStatus = normalize(status);
  const tone = (
    normalizedStatus.includes('low')
    || normalizedStatus.includes('fail')
    || normalizedStatus.includes('error')
    || normalizedStatus.includes('missing')
  )
    ? styles.statusDanger
    : (
      normalizedStatus.includes('medium')
      || normalizedStatus.includes('warn')
      || normalizedStatus.includes('attention')
    )
      ? styles.statusWarning
      : (
        normalizedStatus.includes('high')
        || normalizedStatus.includes('good')
        || normalizedStatus.includes('active')
        || normalizedStatus.includes('success')
        || normalizedStatus.includes('pass')
      )
        ? styles.statusSuccess
        : percent !== null && percent >= 90
          ? styles.statusSuccess
          : percent !== null && percent >= 75
            ? styles.statusWarning
            : styles.statusDanger;
  return (
    <span className={`${styles.inspectorQualityBadge} ${tone}`}>
      {percent === null ? labelForStatus(status) : `${formatNumber(percent, 0)}%`}
    </span>
  );
};

const SignalPayloadPanel: React.FC<{
  row: RunInspectorExtractedSignal | null;
  requestedSignalCode?: string | null;
}> = ({ row, requestedSignalCode }) => {
  const payloadText = stringifyValue(row?.payload ?? row?.rawValue ?? {}, true);
  const [copyStatus, setCopyStatus] = useState<'idle' | 'copied' | 'error'>('idle');

  useEffect(() => {
    setCopyStatus('idle');
  }, [payloadText]);

  const handleCopy = async () => {
    try {
      await copyText(payloadText);
      setCopyStatus('copied');
    } catch {
      setCopyStatus('error');
    }
  };

  return (
    <section className={`${styles.inspectorPanel} ${styles.inspectorPayloadPanel}`} aria-live="polite">
      <div className={styles.inspectorPanelHeader}>
        <div>
          <h2>Содержимое сигнала: {display(row?.signalCode ?? requestedSignalCode)}</h2>
          <span>{row ? labelForExtractionRule(row.extractionRule) : 'Сигнал не извлечён в этом запуске'}</span>
        </div>
        {row ? (
          <Button type="button" className={styles.secondaryButton} onClick={handleCopy}>
            {copyStatus === 'copied' ? <CheckCircle2 size={15} /> : <Copy size={15} />}
            {copyStatus === 'copied' ? 'Скопировано' : copyStatus === 'error' ? 'Не удалось скопировать' : 'Копировать'}
          </Button>
        ) : null}
      </div>
      {row
        ? <pre className={styles.inspectorCodeBlock}>{payloadText}</pre>
        : <div className={styles.inspectorPayloadEmpty}>Для выбранного сигнала нет сохранённого значения или payload.</div>}
    </section>
  );
};

const ScoreSummaryPanel: React.FC<{ inspector: RunInspectorResponse }> = ({ inspector }) => {
  const summary = inspector.scoreSummary;
  const baseScore = normalizeRatio(summary?.totalScore ?? inspector.runHeader.totalScore);
  const adjustedScore = normalizeRatio(summary?.adjustedScore ?? inspector.runHeader.adjustedScore);
  const score = adjustedScore ?? baseScore;
  const adjustmentApplied = baseScore !== null
    && adjustedScore !== null
    && Math.abs(baseScore - adjustedScore) > 0.0001;
  const scoreForChart = score ?? 0;
  const donutStyle: CSSProperties = {
    background: `conic-gradient(#10b981 ${scoreForChart}%, #e5e7eb 0)`,
  };
  return (
    <section className={styles.inspectorPanel}>
      <div className={styles.inspectorPanelHeader}>
        <div>
          <h2>Итоговая оценка</h2>
          <span>
            {score === null
              ? 'Оценка не рассчитана'
              : `${labelForStatus(summary?.verdict ?? inspector.runHeader.verdict)}${adjustmentApplied ? ' · с учётом жёстких правил' : ''}`}
          </span>
        </div>
      </div>
      <div className={styles.inspectorScoreSummary}>
        <div className={styles.inspectorScoreDonut} style={donutStyle}>
          <div>
            <strong>{score === null ? '—' : formatNumber(score, 1)}</strong>
            <span>{score === null ? 'нет оценки' : '/100'}</span>
          </div>
        </div>
        <div className={styles.inspectorScoreGroups}>
          {adjustmentApplied ? (
            <div>
              <span>Базовая оценка</span>
              <strong>{formatNumber(baseScore, 1)} / 100</strong>
            </div>
          ) : null}
          {(summary?.groups ?? []).slice(0, 5).map((group) => (
            <div key={group.code}>
              <span>{translateText(group.label ?? group.code)}</span>
              <strong>{formatPercent(group.normalizedScore ?? group.value)}</strong>
            </div>
          ))}
          {(summary?.groups ?? []).length === 0 ? (
            <>
              <div><span>Уверенность</span><strong>{formatPercent(inspector.runHeader.confidence)}</strong></div>
              <div><span>Скорректировано</span><strong>{formatPercent(inspector.runHeader.adjustedScore)}</strong></div>
            </>
          ) : null}
        </div>
      </div>
    </section>
  );
};

const MissingSignalsPanel: React.FC<{
  missingSignals: RunInspectorMissingSignal[];
  completenessEvaluated: boolean;
  onSelect: (signal: RunInspectorMissingSignal) => void;
}> = ({ missingSignals, completenessEvaluated, onSelect }) => {
  const [expanded, setExpanded] = useState(false);
  const visibleSignals = expanded ? missingSignals : missingSignals.slice(0, 5);
  return (
    <RailCard
      title={completenessEvaluated ? `Недостающие сигналы (${missingSignals.length})` : 'Полнота сигналов: не оценена'}
      icon={<AlertTriangle size={17} />}
    >
      {visibleSignals.map((signal) => (
        <Button key={signal.signalCode} type="button" className={styles.inspectorRailRow} onClick={() => onSelect(signal)}>
          <span><AlertTriangle size={14} /></span>
          <strong>{labelForSignal(signal.signalCode, signal.displayName)}</strong>
          <em>{signal.delayed ? 'Задержан' : 'Не извлечён'}</em>
        </Button>
      ))}
      {missingSignals.length > 5 ? (
        <Button
          type="button"
          appearance="subtle"
          className={styles.inspectorShowMoreButton}
          aria-expanded={expanded}
          onClick={() => setExpanded((value) => !value)}
        >
          {expanded ? 'Свернуть' : `Ещё сигналов: ${missingSignals.length - 5}`}
        </Button>
      ) : null}
      {missingSignals.length === 0 && completenessEvaluated
        ? <span className={styles.emptyInline}>Все обязательные сигналы активных метрик присутствуют.</span>
        : null}
      {!completenessEvaluated
        ? <span className={styles.emptyInline}>Нет рассчитанных метрик: обязательность сигналов для этого запуска не определена.</span>
        : null}
    </RailCard>
  );
};

const SuspiciousValuesPanel: React.FC<{
  values: RunInspectorSuspiciousValue[];
  onSelect: (value: RunInspectorSuspiciousValue) => void;
}> = ({ values, onSelect }) => {
  const [expanded, setExpanded] = useState(false);
  const visibleValues = expanded ? values : values.slice(0, 5);
  return (
    <RailCard title={`Подозрительные значения (${values.length})`} icon={<ShieldAlert size={17} />}>
      {visibleValues.map((value) => (
        <Button key={value.signalCode} type="button" className={styles.inspectorRailRow} onClick={() => onSelect(value)}>
          <span><Clock3 size={14} /></span>
          <strong>{labelForSignal(value.signalCode, value.displayName)}</strong>
          <em>{stringifyValue(value.value)} {labelForUnit(value.unit)}</em>
          <StatusChip value={value.severity}>{translateText(value.label ?? labelForStatus(value.severity))}</StatusChip>
        </Button>
      ))}
      {values.length > 5 ? (
        <Button
          type="button"
          appearance="subtle"
          className={styles.inspectorShowMoreButton}
          aria-expanded={expanded}
          onClick={() => setExpanded((value) => !value)}
        >
          {expanded ? 'Свернуть' : `Ещё значений: ${values.length - 5}`}
        </Button>
      ) : null}
      {values.length === 0 ? <span className={styles.emptyInline}>Подозрительных значений нет.</span> : null}
    </RailCard>
  );
};

const TriggeredChecksPanel: React.FC<{
  checks: RunInspectorTriggeredCheck[];
  onSelect: (check: RunInspectorTriggeredCheck) => void;
}> = ({ checks, onSelect }) => {
  const [expanded, setExpanded] = useState(false);
  const visibleChecks = expanded ? checks : checks.slice(0, 4);
  return (
    <RailCard title={`Сработавшие проверки (${checks.length})`} icon={<ShieldAlert size={17} />}>
      {visibleChecks.map((check) => (
        <Button key={`${check.source}-${check.code}`} type="button" className={styles.inspectorCheckRow} onClick={() => onSelect(check)}>
          <span><ShieldAlert size={15} /></span>
          <strong>{translateText(check.name ?? check.code)}</strong>
          <small>{translateText(check.description)}</small>
          <StatusChip value={check.severity}>{translateText(check.badgeLabel ?? labelForStatus(check.severity))}</StatusChip>
        </Button>
      ))}
      {checks.length > 4 ? (
        <Button
          type="button"
          appearance="subtle"
          className={styles.inspectorShowMoreButton}
          aria-expanded={expanded}
          onClick={() => setExpanded((value) => !value)}
        >
          {expanded ? 'Свернуть' : `Ещё проверок: ${checks.length - 4}`}
        </Button>
      ) : null}
      {checks.length === 0 ? <span className={styles.emptyInline}>Нарушений жёстких и signal-quality проверок нет.</span> : null}
    </RailCard>
  );
};

const RecommendationsPanel: React.FC<{
  recommendations: RunInspectorRecommendation[];
  onSelect: (recommendation: RunInspectorRecommendation) => void;
}> = ({ recommendations, onSelect }) => {
  const [expanded, setExpanded] = useState(false);
  const visibleRecommendations = expanded ? recommendations : recommendations.slice(0, 6);
  return (
    <RailCard title="Рекомендуемые действия" icon={<Wrench size={17} />}>
      {visibleRecommendations.map((recommendation) => (
        <Button key={recommendation.code} type="button" className={styles.inspectorRecommendationRow} onClick={() => onSelect(recommendation)}>
          <span><Wrench size={15} /></span>
          <strong>{labelForRecommendationTitle(recommendation)}</strong>
          <small>{translateText(recommendation.description)}</small>
          <ChevronRight size={15} />
        </Button>
      ))}
      {recommendations.length > 6 ? (
        <Button
          type="button"
          appearance="subtle"
          className={styles.inspectorShowMoreButton}
          aria-expanded={expanded}
          onClick={() => setExpanded((value) => !value)}
        >
          {expanded ? 'Свернуть' : `Ещё рекомендаций: ${recommendations.length - 6}`}
        </Button>
      ) : null}
      {recommendations.length === 0 ? <span className={styles.emptyInline}>Рекомендаций нет.</span> : null}
    </RailCard>
  );
};

const RailCard: React.FC<{ title: string; icon: React.ReactNode; children: React.ReactNode }> = ({ title, icon, children }) => (
  <section className={styles.inspectorPanel}>
    <div className={styles.inspectorPanelHeader}>
      <h2>{title}</h2>
      {icon}
    </div>
    <div className={styles.inspectorRailList}>{children}</div>
  </section>
);
