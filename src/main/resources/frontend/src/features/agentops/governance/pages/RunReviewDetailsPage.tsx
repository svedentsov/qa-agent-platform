import React, { useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  CheckCircle2,
  ChevronRight,
  FileText,
  GitBranch,
  MessageSquareText,
  RefreshCw,
  Save,
  ShieldCheck,
  Wrench,
} from 'lucide-react';
import toast from 'react-hot-toast';
import { useRouter } from '../../../../hooks/useRouter';
import { useRecordReviewerInput, useRunReviewDetails } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { RunReviewDetailsResponse } from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, Select, Textarea } from '../components/GovernanceControls';

type TabCode = 'metrics' | 'trace' | 'tool_calls' | 'output' | 'evidence' | 'reviewer_notes';

const tabLabels: Record<TabCode, string> = {
  metrics: 'Метрики',
  trace: 'Трасса',
  tool_calls: 'Вызовы инструментов',
  output: 'Ответ',
  evidence: 'Доказательства',
  reviewer_notes: 'Ревьюер',
};

const valueLabels: Record<string, string> = {
  accepted: 'Принято',
  accept: 'Принято',
  pass: 'Пройдено',
  passed: 'Пройдено',
  success: 'Успешно',
  completed: 'Завершено',
  rejected: 'Отклонено',
  reject: 'Отклонено',
  fail: 'Провалено',
  failed: 'Провалено',
  error: 'Ошибка',
  warning: 'Предупреждение',
  warn: 'Предупреждение',
  needs_changes: 'Нужны правки',
  needs_review: 'Требует проверки',
  overridden: 'Переопределено',
  high: 'Высокое качество',
  user_input: 'Входные данные',
  agent_start: 'Старт агента',
  tool_call: 'Вызов инструмента',
  tool_result: 'Результат инструмента',
  agent_reasoning: 'Рассуждение агента',
  agent_output: 'Ответ агента',
  scorecard_calculated: 'Оценочная карта рассчитана',
  trace_event: 'Событие трассировки',
};

const statusTone = (value?: string | null): string => {
  const normalized = value?.toLowerCase() ?? '';
  if (normalized.includes('fail') || normalized.includes('error') || normalized.includes('block') || normalized.includes('critical')) {
    return styles.statusDanger;
  }
  if (normalized.includes('warn') || normalized.includes('violation') || normalized.includes('needs')) {
    return styles.statusWarning;
  }
  if (normalized.includes('pass') || normalized.includes('success') || normalized.includes('accepted') || normalized.includes('completed')) {
    return styles.statusSuccess;
  }
  return styles.statusNeutral;
};

const buildSearch = (params: Record<string, string | boolean | undefined | null>): string => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    const normalized = typeof value === 'boolean' ? String(value) : value;
    if (normalized?.trim()) {
      search.set(key, normalized.trim());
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

const labelForValue = (value?: string | null): string => {
  const raw = display(value);
  if (raw === '-') {
    return raw;
  }
  return valueLabels[raw.trim().toLowerCase()] ?? raw;
};

const ratioToPercent = (value?: number | null): number | null => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return null;
  }
  return Math.abs(value) <= 1 ? value * 100 : value;
};

const formatNumber = (value?: number | null, digits = 1): string =>
  value === undefined || value === null || Number.isNaN(value)
    ? '-'
    : new Intl.NumberFormat('ru-RU', {
      maximumFractionDigits: digits,
      minimumFractionDigits: value % 1 === 0 ? 0 : Math.min(digits, 1),
    }).format(value);

const formatPercent = (value?: number | null, digits = 1): string => {
  const percent = ratioToPercent(value);
  return percent === null ? '-' : `${formatNumber(percent, digits)}%`;
};

const formatCurrency = (value?: number | null): string =>
  value === undefined || value === null
    ? '-'
    : new Intl.NumberFormat('ru-RU', { style: 'currency', currency: 'USD', maximumFractionDigits: 4 }).format(value);

const formatDuration = (durationMs?: number | null): string => {
  if (durationMs === undefined || durationMs === null) {
    return '-';
  }
  const seconds = Math.max(0, Math.round(durationMs / 1000));
  const minutes = Math.floor(seconds / 60);
  return `${minutes}:${String(seconds % 60).padStart(2, '0')}`;
};

const stringify = (value: unknown): string => {
  if (value === undefined || value === null) {
    return '-';
  }
  if (typeof value === 'string') {
    return value;
  }
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return String(value);
  }
};

const toReviewDecision = (decision?: string | null): 'accepted' | 'rejected' | 'needs_changes' | 'overridden' => {
  const normalized = decision?.toLowerCase() ?? '';
  if (normalized.includes('reject') || normalized.includes('fail')) {
    return 'rejected';
  }
  if (normalized.includes('needs') || normalized.includes('warn')) {
    return 'needs_changes';
  }
  if (normalized.includes('override')) {
    return 'overridden';
  }
  return 'accepted';
};

const resolveRunIdFromPath = (pathname: string): string | undefined => {
  const match = pathname.match(/^\/agentops\/runs\/([^/]+)\/review/);
  return match?.[1] ? decodeURIComponent(match[1]) : undefined;
};

export const RunReviewDetailsPage: React.FC = () => {
  const { pathname, search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const runId = resolveRunIdFromPath(pathname) ?? searchParams.get('runId') ?? undefined;
  const [activeTab, setActiveTab] = useState<TabCode>((searchParams.get('tab') as TabCode) || 'metrics');
  const query = useMemo(() => ({
    modelVersionId: searchParams.get('modelVersionId') ?? undefined,
    projectId: searchParams.get('projectId') ?? undefined,
    selectedMetricCode: searchParams.get('selectedMetricCode') ?? undefined,
    selectedSignalCode: searchParams.get('selectedSignalCode') ?? undefined,
    includeTracePayload: searchParams.get('includeTracePayload') === 'true',
  }), [searchParams]);
  const details = useRunReviewDetails(runId, query);
  const reviewerMutation = useRecordReviewerInput();
  const data = details.data;
  const [reviewDecision, setReviewDecision] = useState<'accepted' | 'rejected' | 'needs_changes' | 'overridden'>('accepted');
  const [reviewerId, setReviewerId] = useState('');
  const [reviewScore, setReviewScore] = useState('');
  const [reviewComment, setReviewComment] = useState('');

  React.useEffect(() => {
    if (!data?.reviewerNotes) {
      return;
    }
    setReviewDecision(toReviewDecision(data.reviewerNotes.decision));
    setReviewerId(data.reviewerNotes.reviewerId ?? '');
    setReviewScore(data.reviewerNotes.score === undefined || data.reviewerNotes.score === null ? '' : String(data.reviewerNotes.score));
    setReviewComment(data.reviewerNotes.comment ?? '');
  }, [data?.reviewerNotes]);

  const openTab = (tab: TabCode) => {
    setActiveTab(tab);
    if (runId) {
      navigate(`/agentops/runs/${encodeURIComponent(runId)}/review${buildSearch({ ...query, tab })}`);
    }
  };

  const openLinked = (path?: string | null) => {
    if (path) {
      navigate(path);
    }
  };

  const submitReview = async () => {
    if (!runId || !data) {
      return;
    }
    await reviewerMutation.mutateAsync({
      runId,
      payload: {
        projectId: data.header.projectId ?? undefined,
        decision: reviewDecision,
        comment: reviewComment.trim() || undefined,
        score: reviewScore.trim() ? Number(reviewScore) : undefined,
        reviewerId: reviewerId.trim() || undefined,
        reviewedAt: new Date().toISOString(),
        qualityStatus: reviewDecision === 'accepted' ? 'high' : 'needs_review',
        usedMetricCodes: data.metrics.map((metric) => metric.metricCode).filter(Boolean) as string[],
        provenance: { source: 'run_review_details' },
      },
    });
    toast.success('Решение ревьюера сохранено');
  };

  if (!runId) {
    return (
      <AgentOpsGovernanceTemplate title="Детали прогона" subtitle="Укажите runId для детального аудита">
        <div className={styles.emptyState}>Откройте страницу с параметром `runId` или маршрутом `/agentops/runs/:runId/review`.</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (details.isLoading) {
    return (
      <AgentOpsGovernanceTemplate title="Детали прогона" subtitle="Загрузка аудита">
        <div className={styles.loadingState}>Загружаем детали аудита для прогона `{runId}`...</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (details.isError || !data) {
    return (
      <AgentOpsGovernanceTemplate title="Детали прогона" subtitle="Данные недоступны">
        <div className={styles.errorState}>Не удалось загрузить детальный аудит для run `{runId}`.</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  return (
    <AgentOpsGovernanceTemplate
      title={display(data.header.agentName)}
      subtitle={`${display(data.header.scenario)} · ${display(data.header.modelName)}`}
      meta={(
        <>
          <span className={`${styles.statusPill} ${statusTone(data.header.verdict ?? data.header.status)}`}>{labelForValue(data.header.verdict ?? data.header.status)}</span>
          <strong>{formatPercent(data.header.score)}</strong>
        </>
      )}
      toolbar={(
        <Button type="button" onClick={() => void details.refetch()} disabled={details.isFetching}>
          <RefreshCw size={15} />
          {details.isFetching ? 'Обновляем' : 'Обновить'}
        </Button>
      )}
    >
      <div className={styles.runReviewShell}>
        <section className={styles.runReviewSummaryGrid}>
          <SummaryCell label="ID прогона" value={data.header.displayRunId ?? data.header.runId} />
          <SummaryCell label="Агент" value={data.header.agentName} />
          <SummaryCell label="Уровень" value={data.header.agentLevel} />
          <SummaryCell label="Сценарий" value={data.header.scenario} />
          <SummaryCell label="Модель" value={data.header.modelName} />
          <SummaryCell label="Среда" value={data.header.environment} />
          <SummaryCell label="Длительность" value={formatDuration(data.header.durationMs)} />
          <SummaryCell label="Стоимость" value={formatCurrency(data.header.costUsd)} />
          <SummaryCell label="Токены" value={data.header.totalTokens} />
        </section>

        <div className={styles.runReviewLayout}>
          <div className={styles.runReviewMain}>
            <nav className={styles.runReviewTabs} aria-label="Вкладки аудита прогона">
              {(Object.keys(tabLabels) as TabCode[]).map((tab) => (
                <Button key={tab} type="button" className={activeTab === tab ? styles.runReviewTabActive : ''} onClick={() => openTab(tab)}>
                  {tabLabels[tab]}
                  <span>{tabCount(tab, data)}</span>
                </Button>
              ))}
            </nav>

            {activeTab === 'metrics' ? <MetricsTab data={data} onSelectMetric={(selectedMetricCode) => navigate(`/agentops/runs/${runId}/review${buildSearch({ ...query, selectedMetricCode })}`)} /> : null}
            {activeTab === 'trace' ? <TraceTab data={data} /> : null}
            {activeTab === 'tool_calls' ? <ToolCallsTab data={data} /> : null}
            {activeTab === 'output' ? <OutputTab data={data} /> : null}
            {activeTab === 'evidence' ? <EvidenceTab data={data} /> : null}
            {activeTab === 'reviewer_notes' ? (
              <ReviewerTab
                data={data}
                decision={reviewDecision}
                reviewerId={reviewerId}
                score={reviewScore}
                comment={reviewComment}
                saving={reviewerMutation.isPending}
                onDecision={setReviewDecision}
                onReviewerId={setReviewerId}
                onScore={setReviewScore}
                onComment={setReviewComment}
                onSubmit={submitReview}
              />
            ) : null}
          </div>

          <aside className={styles.runReviewRail}>
            <ScorePanel data={data} />
            <section className={styles.runReviewPanel}>
              <h2>Связанный контекст</h2>
              <Button type="button" onClick={() => openLinked(data.linkedContext.inspectorPath)}>
                <BarChart3 size={15} />
                Инспектор
              </Button>
              <Button type="button" onClick={() => openLinked(data.linkedContext.lineagePath)}>
                <GitBranch size={15} />
                Трассировка
              </Button>
              <Button type="button" onClick={() => openLinked(`/agentops/evidence-trace${buildSearch({ ...query, runId })}`)}>
                <FileText size={15} />
                Доказательства
              </Button>
              <Button type="button" onClick={() => openLinked(data.linkedContext.evaluationPanelPath)}>
                <Activity size={15} />
                Панель оценки
              </Button>
            </section>
          </aside>
        </div>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};

const tabCount = (tab: TabCode, data: RunReviewDetailsResponse): number => {
  if (tab === 'metrics') return data.metrics.length;
  if (tab === 'trace') return data.trace.length;
  if (tab === 'tool_calls') return data.toolCalls.length;
  if (tab === 'evidence') return data.evidence.length;
  if (tab === 'reviewer_notes') return data.pageMeta.reviewerInputAvailable ? 1 : 0;
  return data.output.finalAnswer ? 1 : 0;
};

const RunReviewHeader: React.FC<{ data: RunReviewDetailsResponse; refreshing: boolean; onRefresh: () => void }> = ({ data, refreshing, onRefresh }) => (
  <header className={styles.runReviewHeader}>
    <div>
      <span className={styles.runReviewEyebrow}>Аудит прогона AgentOps</span>
      <h1>{display(data.header.agentName)}</h1>
      <p>{display(data.header.scenario)} · {display(data.header.modelName)}</p>
    </div>
    <div className={styles.runReviewHeaderActions}>
      <span className={`${styles.statusPill} ${statusTone(data.header.verdict ?? data.header.status)}`}>{labelForValue(data.header.verdict ?? data.header.status)}</span>
      <strong>{formatPercent(data.header.score)}</strong>
      <Button type="button" onClick={onRefresh} disabled={refreshing}>
        <RefreshCw size={15} />
        {refreshing ? 'Обновляем' : 'Обновить'}
      </Button>
    </div>
  </header>
);

const SummaryCell: React.FC<{ label: string; value?: string | number | null }> = ({ label, value }) => (
  <div className={styles.runReviewSummaryCell}>
    <span>{label}</span>
    <strong>{display(value)}</strong>
  </div>
);

const ScorePanel: React.FC<{ data: RunReviewDetailsResponse }> = ({ data }) => (
  <section className={styles.runReviewScorePanel}>
    <div className={styles.runReviewScoreCircle}>
      <strong>{formatPercent(data.scorePanel.scorePercent ?? data.scorePanel.score)}</strong>
      <span>{labelForValue(data.scorePanel.verdict)}</span>
    </div>
    <dl>
      <div><dt>Порог прохождения</dt><dd>{formatPercent(data.scorePanel.passThreshold)}</dd></div>
      <div><dt>Уверенность</dt><dd>{formatPercent(data.scorePanel.confidence)}</dd></div>
      <div><dt>Жесткие условия</dt><dd>{data.scorePanel.hardGatesPassed}/{data.scorePanel.hardGatesTotal}</dd></div>
      <div><dt>Нарушения</dt><dd>{data.scorePanel.hardGateViolations}</dd></div>
      <div><dt>Ревьюер</dt><dd>{labelForValue(data.scorePanel.reviewerDecision)}</dd></div>
    </dl>
    {data.scorePanel.hardGateViolationDetails.length ? (
      <div className={styles.runReviewViolations}>
        {data.scorePanel.hardGateViolationDetails.map((violation) => (
          <article key={`${violation.metricCode}-${violation.thresholdLabel}`}>
            <AlertTriangle size={15} />
            <span>{display(violation.metricName ?? violation.metricCode)} · {display(violation.thresholdLabel)}</span>
          </article>
        ))}
      </div>
    ) : (
      <p className={styles.runReviewPassNote}><ShieldCheck size={15} /> Нарушения жестких условий не найдены.</p>
    )}
  </section>
);

const MetricsTab: React.FC<{ data: RunReviewDetailsResponse; onSelectMetric: (metricCode?: string | null) => void }> = ({ data, onSelectMetric }) => (
  <section className={styles.runReviewPanel}>
    <header><h2>Метрики</h2><span>{data.metrics.length} строк</span></header>
    <div className={styles.runReviewTableWrap}>
      <table className={styles.runReviewTable}>
        <thead>
          <tr>
            <th>Метрика</th>
            <th>Значение</th>
            <th>Балл</th>
            <th>Вес</th>
            <th>Вклад</th>
            <th>Порог</th>
            <th>Условие</th>
            <th>Док-ва</th>
          </tr>
        </thead>
        <tbody>
          {data.metrics.map((metric) => (
            <tr key={metric.metricResultId ?? metric.metricCode} onClick={() => onSelectMetric(metric.metricCode)}>
              <td>
                <Button type="button" className={styles.runReviewMetricButton}>
                  <ChevronRight size={14} />
                  <span><strong>{display(metric.metricName)}</strong><small>{display(metric.metricCode)}</small></span>
                </Button>
              </td>
              <td>{formatNumber(metric.rawValue, 3)}</td>
              <td>{formatPercent(metric.normalizedScorePercent ?? metric.normalizedScore)}</td>
              <td>{formatPercent(metric.weightPercent)}</td>
              <td>{metric.contributionLabel ?? formatPercent(metric.contribution)}</td>
              <td><span className={`${styles.statusPill} ${statusTone(metric.thresholdPassed ? 'pass' : 'warn')}`}>{display(metric.thresholdLabel)}</span></td>
              <td>{metric.hardGate ? (metric.hardGatePassed === false ? 'Не пройдено' : 'Пройдено') : '-'}</td>
              <td title="Количество доказательств, связанных с метрикой">{metric.evidenceCount}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  </section>
);

const TraceTab: React.FC<{ data: RunReviewDetailsResponse }> = ({ data }) => (
  <section className={styles.runReviewPanel}>
    <header><h2>Трасса выполнения</h2><span>{data.trace.length} событий</span></header>
    <div className={styles.runReviewTimeline}>
      {data.trace.map((event, index) => (
        <article key={event.id ?? `${event.name}-${index}`}>
          <time>{formatDuration(event.offsetMs)}</time>
          <span className={`${styles.runReviewMarker} ${statusTone(event.status)}`} />
          <div>
            <strong>{display(event.name ?? event.eventType)}</strong>
            <small>{labelForValue(event.eventType)} · {formatDuration(event.durationMs)}</small>
            {event.payloadPreview ? <pre>{event.payloadPreview}</pre> : null}
          </div>
        </article>
      ))}
      {data.trace.length === 0 ? <div className={styles.emptyState}>События трассировки не найдены.</div> : null}
    </div>
  </section>
);

const ToolCallsTab: React.FC<{ data: RunReviewDetailsResponse }> = ({ data }) => (
  <section className={styles.runReviewPanel}>
    <header><h2>Вызовы инструментов</h2><span>{data.toolCalls.length} вызовов</span></header>
    <div className={styles.runReviewList}>
      {data.toolCalls.map((tool, index) => (
        <article key={tool.id ?? `${tool.name}-${index}`}>
          <Wrench size={16} />
          <div>
            <strong>{display(tool.name)}</strong>
            <span>{labelForValue(tool.status)} · {formatDuration(tool.durationMs)}</span>
            <p>{display(tool.inputSummary)} → {display(tool.outputSummary ?? tool.errorMessage)}</p>
          </div>
        </article>
      ))}
      {data.toolCalls.length === 0 ? <div className={styles.emptyState}>Вызовы инструментов не найдены.</div> : null}
    </div>
  </section>
);

const OutputTab: React.FC<{ data: RunReviewDetailsResponse }> = ({ data }) => (
  <section className={styles.runReviewPanel}>
    <header><h2>Ответ</h2><span>Финальный ответ и данные выполнения</span></header>
    <div className={styles.runReviewOutputGrid}>
      <article><h3>Входные данные</h3><pre>{display(data.output.inputPreview)}</pre></article>
      <article><h3>Финальный ответ</h3><pre>{display(data.output.finalAnswer)}</pre></article>
      <details><summary>Сырые входные данные</summary><pre>{stringify(data.output.rawInput)}</pre></details>
      <details><summary>Сырой результат</summary><pre>{stringify(data.output.rawOutput)}</pre></details>
    </div>
  </section>
);

const EvidenceTab: React.FC<{ data: RunReviewDetailsResponse }> = ({ data }) => (
  <section className={styles.runReviewPanel}>
    <header><h2>Доказательства</h2><span>{data.evidence.length} записей</span></header>
    <div className={styles.runReviewList}>
      {data.evidence.map((item) => (
        <article key={item.id}>
          <FileText size={16} />
          <div>
            <strong>{display(item.name ?? item.artifactType)}</strong>
            <span>{display(item.artifactType)} · {display(item.contentHash)}</span>
            <p>Метрики: {item.metricCodes.join(', ') || '-'}</p>
          </div>
        </article>
      ))}
      {data.evidence.length === 0 ? <div className={styles.emptyState}>Доказательства не найдены.</div> : null}
    </div>
  </section>
);

const ReviewerTab: React.FC<{
  data: RunReviewDetailsResponse;
  decision: 'accepted' | 'rejected' | 'needs_changes' | 'overridden';
  reviewerId: string;
  score: string;
  comment: string;
  saving: boolean;
  onDecision: (value: 'accepted' | 'rejected' | 'needs_changes' | 'overridden') => void;
  onReviewerId: (value: string) => void;
  onScore: (value: string) => void;
  onComment: (value: string) => void;
  onSubmit: () => void;
}> = ({ data, decision, reviewerId, score, comment, saving, onDecision, onReviewerId, onScore, onComment, onSubmit }) => (
  <section className={styles.runReviewPanel}>
    <header><h2>Заметки ревьюера</h2><span>{display(data.reviewerNotes.reviewedAt)}</span></header>
    <div className={styles.runReviewReviewerGrid}>
      <article>
        <MessageSquareText size={16} />
        <div>
          <strong>{labelForValue(data.reviewerNotes.decision)}</strong>
          <span>{display(data.reviewerNotes.reviewerId)} · {formatPercent(data.reviewerNotes.score)}</span>
          <p>{display(data.reviewerNotes.comment)}</p>
        </div>
      </article>
      <form onSubmit={(event) => { event.preventDefault(); void onSubmit(); }}>
        <Label>Решение
          <Select value={decision} onChange={(event) => onDecision(event.target.value as typeof decision)}>
            <option value="accepted">Принято</option>
            <option value="rejected">Отклонено</option>
            <option value="needs_changes">Нужны правки</option>
            <option value="overridden">Переопределено</option>
          </Select>
        </Label>
        <Label>Ревьюер
          <Input value={reviewerId} onChange={(event) => onReviewerId(event.target.value)} placeholder="qa-user" />
        </Label>
        <Label>Оценка
          <Input value={score} onChange={(event) => onScore(event.target.value)} inputMode="decimal" placeholder="0.93" />
        </Label>
        <Label>Комментарий
          <Textarea value={comment} onChange={(event) => onComment(event.target.value)} rows={4} />
        </Label>
        <Button type="submit" disabled={saving}>
          <Save size={15} />
          {saving ? 'Сохраняем' : 'Сохранить решение'}
        </Button>
      </form>
    </div>
  </section>
);
