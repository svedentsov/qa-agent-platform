import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  Activity,
  ArrowLeft,
  Bot,
  CheckCircle2,
  ClipboardCheck,
  Code2,
  ExternalLink,
  GitCompare,
  History,
  Play,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  TriangleAlert,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import {
  approveAIAgentTestingBaseline,
  getAIAgentTestingRunDetail,
  rerunAIAgentTestingRun,
} from './api';
import {
  getComparePath,
  getFailureDiagnosticsPath,
  getRunDetailPath,
  getRunDiagnosticsPath,
  getRunEvidencePath,
  getRunInspectorPath,
  getRunLineagePath,
  getRunMonitoringPath,
  getScenarioDetailPath,
} from './testingNavigation';
import {
  AIAgentTestingRunDetail,
  QualityCheckDetailDto,
  RecommendationDto,
  RunRiskDto,
  TraceEventDetailDto,
} from './types';
import styles from './AIAgentTestingRunAnalysis.module.css';

type DetailTab = 'response' | 'parsed' | 'prompt' | 'trace';

interface DecisionAction {
  label: string;
  path?: string;
  intent?: 'navigate' | 'approve' | 'rerun';
  primary?: boolean;
  disabled?: boolean;
}

interface DecisionRecommendation {
  code: string;
  title: string;
  message: string;
  tone: 'success' | 'warning' | 'danger' | 'neutral';
  actions: DecisionAction[];
}

interface Props {
  runId: string;
}

const statusTone = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (['PASS', 'PASSED', 'SUCCESS', 'COMPLETED', 'LOW'].includes(normalized)) {
    return styles.badgeSuccess;
  }
  if (['WARN', 'WARNING', 'MEDIUM', 'RUNNING', 'QUEUED'].includes(normalized)) {
    return styles.badgeWarning;
  }
  if (['FAIL', 'FAILED', 'FAILURE', 'HIGH', 'CANCELLED'].includes(normalized)) {
    return styles.badgeDanger;
  }
  return '';
};

const riskLabel = (level?: string | null): string => {
  const normalized = (level || '').toUpperCase();
  if (normalized === 'LOW') return 'Низкий';
  if (normalized === 'MEDIUM') return 'Средний';
  if (normalized === 'HIGH') return 'Высокий';
  return level || 'Нет данных';
};

const statusLabel = (status?: string | null): string => {
  const normalized = (status || '').toUpperCase();
  if (normalized === 'PASS' || normalized === 'PASSED' || normalized === 'SUCCESS') return 'Пройден';
  if (normalized === 'COMPLETED') return 'Завершен';
  if (normalized === 'FAIL' || normalized === 'FAILED' || normalized === 'FAILURE') return 'Провален';
  if (normalized === 'RUNNING') return 'Выполняется';
  if (normalized === 'QUEUED') return 'В очереди';
  if (normalized === 'WARN' || normalized === 'WARNING') return 'Внимание';
  return status || 'Нет данных';
};

const isSuccessfulVerdict = (value?: string | null): boolean => {
  const normalized = (value || '').toUpperCase();
  return normalized === 'PASS' || normalized === 'PASSED' || normalized === 'SUCCESS';
};

const isFailedVerdict = (value?: string | null): boolean => {
  const normalized = (value || '').toUpperCase();
  return normalized === 'FAIL' || normalized === 'FAILED' || normalized === 'FAILURE';
};

const isCompletedStatus = (value?: string | null): boolean => {
  const normalized = (value || '').toUpperCase();
  return normalized === 'COMPLETED';
};

const baselineApprovalBlocker = (detail: AIAgentTestingRunDetail): string => {
  if ((detail.metrics.blockingFailures ?? 0) > 0) {
    return 'Эталонный прогон нельзя утвердить: есть непройденные блокирующие проверки.';
  }
  if (!isCompletedStatus(detail.run.status)) {
    return 'Эталонный прогон можно утвердить только после завершения прогона.';
  }
  if (!isSuccessfulVerdict(detail.run.verdict || detail.scorecard.verdict)) {
    return 'Эталонный прогон можно утвердить только для успешного прогона.';
  }
  return '';
};

const formatDate = (value?: string | null): string => {
  if (!value) return 'нет даты';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'недавно';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const formatDuration = (ms?: number | null): string => {
  if (ms == null) return 'нет данных';
  if (ms < 1000) return `${ms} мс`;
  return `${(ms / 1000).toFixed(2)}с`;
};

const formatNumber = (value?: number | null): string => {
  if (value == null || Number.isNaN(value)) return 'нет данных';
  return value.toLocaleString('ru-RU', { maximumFractionDigits: 2 });
};

const formatCost = (value?: number | null): string => {
  if (value == null || Number.isNaN(value)) return 'нет данных';
  return `$${value.toFixed(4)}`;
};

const prettyJson = (value: unknown): string => {
  if (value == null) return 'Нет данных';
  if (typeof value === 'string') return value || 'Нет данных';
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return String(value);
  }
};

const hasData = (value?: Record<string, unknown> | null): boolean => Boolean(value && Object.keys(value).length > 0);

const buildDecisionRecommendations = (
  detail: AIAgentTestingRunDetail,
  comparePath: string,
  baselineBlocker: string,
): DecisionRecommendation[] => {
  const recommendations: DecisionRecommendation[] = [];
  const failed = isFailedVerdict(detail.run.verdict || detail.scorecard.verdict) || (detail.metrics.blockingFailures ?? 0) > 0;
  const hasBaseline = Boolean(detail.baseline?.runId);
  const highRisk = detail.risk.level?.toUpperCase() === 'HIGH' || detail.risk.majorIssues > 0;
  const failedChecks = detail.qualityChecks.filter((check) => {
    const status = check.status?.toUpperCase();
    return status === 'FAIL' || status === 'FAILED' || status === 'WARNING' || status === 'WARN';
  });

  if (failed) {
    recommendations.push({
      code: 'failure-diagnostics',
      title: 'Разобрать причину падения',
      message: 'Есть проваленный вердикт или блокирующие проверки. Начните с диагностики, затем повторите прогон.',
      tone: 'danger',
      actions: [
        { label: 'Причина падения', path: getFailureDiagnosticsPath(detail.run.id), primary: true },
        { label: 'Повторить прогон', intent: 'rerun' },
      ],
    });
  }

  if (!hasBaseline && !baselineBlocker) {
    recommendations.push({
      code: 'first-baseline',
      title: 'Зафиксировать первый эталон',
      message: 'У сценария пока нет эталона. Утверждение текущего успешного прогона сделает следующие проверки сравнимыми.',
      tone: 'success',
      actions: [
        { label: 'Утвердить эталон', intent: 'approve', primary: true },
      ],
    });
  }

  if (hasBaseline && comparePath) {
    recommendations.push({
      code: 'baseline-compare',
      title: 'Сравнить с эталоном',
      message: 'Откройте сравнение, чтобы увидеть деградации по метрикам, критериям и доказательствам.',
      tone: 'neutral',
      actions: [
        { label: 'Открыть сравнение', path: comparePath, primary: true },
      ],
    });
  }

  if (highRisk) {
    recommendations.push({
      code: 'risk-review',
      title: 'Проверить риски перед релизом',
      message: 'Риск прогона повышен. Стоит открыть инспектор и evidence, чтобы понять, какие факторы дали вклад.',
      tone: 'warning',
      actions: [
        { label: 'Инспектор', path: getRunInspectorPath(detail.run.id), primary: true },
        { label: 'Доказательства', path: getRunEvidencePath(detail.run.id) },
      ],
    });
  }

  if ((detail.metrics.traceEvents ?? 0) === 0 || detail.trace.length === 0) {
    recommendations.push({
      code: 'trace-gap',
      title: 'Восстановить трассировку',
      message: 'В прогоне нет трассы выполнения. Без нее сложнее объяснять ошибки и подтверждать итоговое решение.',
      tone: 'warning',
      actions: [
        { label: 'Диагностика', path: getRunDiagnosticsPath(detail.run.id), primary: true },
      ],
    });
  }

  if (failedChecks.length > 0 && !failed) {
    recommendations.push({
      code: 'quality-checks',
      title: 'Разобрать спорные проверки',
      message: 'Есть проверки со статусом внимания. Откройте диагностику и уточните критерии, если результат спорный.',
      tone: 'warning',
      actions: [
        { label: 'Диагностика', path: getRunDiagnosticsPath(detail.run.id), primary: true },
      ],
    });
  }

  if (recommendations.length === 0) {
    recommendations.push({
      code: 'ready',
      title: 'Результат готов к использованию',
      message: 'Критичных проблем не найдено. Можно перейти к мониторингу, связям запусков или повторить прогон для контроля стабильности.',
      tone: 'success',
      actions: [
        { label: 'Мониторинг', path: getRunMonitoringPath(detail.run.id), primary: true },
        { label: 'Связи запусков', path: getRunLineagePath(detail.run.id) },
      ],
    });
  }

  return recommendations.slice(0, 4);
};

const Panel: React.FC<{
  title: string;
  icon?: React.ReactNode;
  action?: React.ReactNode;
  className?: string;
  children: React.ReactNode;
}> = ({ title, icon, action, className, children }) => (
  <section className={`${styles.panel} ${className || ''}`}>
    <div className={styles.panelHeader}>
      <span className={styles.panelTitle}>
        {icon}
        {title}
      </span>
      {action}
    </div>
    <div className={styles.panelBody}>{children}</div>
  </section>
);

const JsonBlock: React.FC<{ value: unknown; maxHeight?: number }> = ({ value, maxHeight }) => (
  <pre className={styles.codeBlock} style={maxHeight ? { maxHeight } : undefined}>
    {prettyJson(value)}
  </pre>
);

const MetricBar: React.FC<{ label: string; value: string; percent: number; tone?: string }> = ({
  label,
  value,
  percent,
  tone,
}) => (
  <div className={styles.barRow}>
    <span>{label}</span>
    <span className={styles.barTrack}>
      <span style={{ width: `${Math.max(0, Math.min(100, percent))}%`, background: tone }} />
    </span>
    <span className={styles.barValue}>{value}</span>
  </div>
);

const SummaryBand: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => {
  const tokenPercent = Math.min(100, ((detail.metrics.totalTokens ?? 0) / 8000) * 100);
  const latencyPercent = Math.min(100, ((detail.metrics.durationMs ?? 0) / 5000) * 100);
  return (
    <section className={styles.summaryBand} aria-label="Сводка оценки прогона">
      <div className={styles.summaryCell}>
        <span className={styles.cellLabel}>Общая оценка</span>
        <span className={styles.cellHint}>Резервная оценка по проверкам качества и телеметрии</span>
        <div className={styles.scoreValue}>
          {formatNumber(detail.scorecard.totalScore)}
          <span> / 100</span>
        </div>
        <span className={`${styles.badge} ${statusTone(detail.scorecard.verdict)}`}>{detail.scorecard.verdictLabel}</span>
      </div>
      <div className={styles.summaryCell}>
        <span className={styles.cellLabel}>Критерии</span>
        <span className={styles.cellHint}>Чем выше, тем лучше</span>
        <div className={styles.barRows}>
          {detail.scorecard.criteria.slice(0, 3).map((criterion) => (
            <MetricBar
              key={criterion.code}
              label={criterion.label}
              value={formatNumber(criterion.score)}
              percent={criterion.score}
            />
          ))}
        </div>
      </div>
      <div className={styles.summaryCell}>
        <span className={styles.cellLabel}>Задержка</span>
        <span className={styles.cellHint}>Ниже лучше</span>
        <div className={styles.barRows}>
          <MetricBar label="Прогон" value={formatDuration(detail.metrics.durationMs)} percent={latencyPercent} tone="hsl(217 91% 60%)" />
          <MetricBar label="Трасса" value={formatNumber(detail.metrics.traceEvents)} percent={Math.min(100, detail.metrics.traceEvents * 18)} tone="hsl(156 72% 34%)" />
        </div>
      </div>
      <div className={styles.summaryCell}>
        <span className={styles.cellLabel}>Токены и стоимость</span>
        <span className={styles.cellHint}>Ниже лучше</span>
        <div className={styles.barRows}>
          <MetricBar label="Всего" value={formatNumber(detail.metrics.totalTokens)} percent={tokenPercent} tone="hsl(38 92% 48%)" />
          <MetricBar label="Стоимость" value={formatCost(detail.metrics.estimatedCostUsd)} percent={detail.metrics.estimatedCostUsd ? Math.min(100, detail.metrics.estimatedCostUsd * 800) : 0} tone="hsl(189 75% 38%)" />
        </div>
      </div>
      <div className={styles.summaryCell}>
        <span className={styles.cellLabel}>Риск дефекта</span>
        <span className={styles.cellHint}>Факторы риска и проблемы</span>
        <div className={styles.scoreValue}>
          {riskLabel(detail.risk.level)}
        </div>
        <div className={styles.riskList}>
          {detail.risk.distribution.map((item) => (
            <div key={item.level} className={styles.riskItem}>
              <span className={`${styles.riskDot} ${item.level === 'HIGH' ? styles.riskHigh : item.level === 'MEDIUM' ? styles.riskMedium : styles.riskLow}`} />
              <span>{item.label}</span>
              <strong>{item.percent}%</strong>
            </div>
          ))}
        </div>
      </div>
    </section>
  );
};

const InputPayloadPanel: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => (
  <Panel title="Входные данные" icon={<Code2 size={16} />}>
    <div className={styles.inputPanel}>
      <div>
        <h3 className={styles.sectionTitle}>Входные данные</h3>
        <JsonBlock value={detail.input.payload} />
      </div>
      <div>
        <h3 className={styles.sectionTitle}>Ожидаемое поведение</h3>
        <JsonBlock value={hasData(detail.input.expectedBehavior) ? detail.input.expectedBehavior : 'Оракул не задан'} maxHeight={160} />
      </div>
      <div>
        <h3 className={styles.sectionTitle}>Ограничения политики</h3>
        <JsonBlock value={hasData(detail.input.policyConstraints) ? detail.input.policyConstraints : 'Ограничения политики не заданы'} maxHeight={160} />
      </div>
      <div>
        <h3 className={styles.sectionTitle}>Конфигурация модели</h3>
        <JsonBlock value={hasData(detail.input.modelConfig) ? detail.input.modelConfig : 'Конфигурация модели не задана'} maxHeight={160} />
      </div>
    </div>
  </Panel>
);

const ResponsePanel: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => {
  const [activeTab, setActiveTab] = useState<DetailTab>('response');
  const tabs: Array<{ id: DetailTab; label: string }> = [
    { id: 'response', label: 'Ответ' },
    { id: 'parsed', label: 'Структура' },
    { id: 'prompt', label: 'Промпт' },
    { id: 'trace', label: 'Трасса' },
  ];
  return (
    <Panel
      title="Ответ агента"
      icon={<Bot size={16} />}
      action={(
        <div className={styles.tabs} role="tablist" aria-label="Разделы ответа">
          {tabs.map((tab) => (
            <button
              key={tab.id}
              type="button"
              className={`${styles.tabButton} ${activeTab === tab.id ? styles.tabActive : ''}`}
              onClick={() => setActiveTab(tab.id)}
            >
              {tab.label}
            </button>
          ))}
        </div>
      )}
    >
      {activeTab === 'response' && (
        detail.output.rawModelOutput ? (
          <p className={styles.responseText}>{detail.output.rawModelOutput}</p>
        ) : (
          <JsonBlock value={detail.output.empty ? 'Ответ пока отсутствует' : detail.output.parsedOutput} maxHeight={420} />
        )
      )}
      {activeTab === 'parsed' && <JsonBlock value={detail.output.parsedOutput} maxHeight={480} />}
      {activeTab === 'prompt' && <JsonBlock value={detail.prompt?.renderedPrompt || 'Снимок промпта отсутствует'} maxHeight={480} />}
      {activeTab === 'trace' && <TraceList trace={detail.trace} />}
    </Panel>
  );
};

const TraceList: React.FC<{ trace: TraceEventDetailDto[] }> = ({ trace }) => {
  if (!trace.length) {
    return <div className={styles.emptyState}>Трасса выполнения отсутствует.</div>;
  }
  return (
    <div className={styles.traceList}>
      {trace.map((event, index) => (
        <div key={`${event.stage}-${index}`} className={styles.traceRow}>
          <div className={styles.traceTop}>
            <span className={styles.traceName}>{event.stage}</span>
            <span className={`${styles.badge} ${statusTone(event.status)}`}>{event.progress ?? 0}%</span>
          </div>
          <div className={styles.traceMessage}>{event.message || event.status} · {formatDate(event.timestamp)}</div>
        </div>
      ))}
    </div>
  );
};

const ScorecardPanel: React.FC<{
  detail: AIAgentTestingRunDetail;
  showWeights: boolean;
  onToggleWeights: () => void;
}> = ({ detail, showWeights, onToggleWeights }) => (
  <Panel
    title="Детализация критериев"
    icon={<ClipboardCheck size={16} />}
    action={(
      <button type="button" className={styles.inlineButton} onClick={onToggleWeights}>
        {showWeights ? 'Скрыть веса' : 'Показать веса'}
      </button>
    )}
  >
    <div className={styles.criterionList}>
      {detail.scorecard.criteria.map((criterion) => (
        <div key={criterion.code} className={styles.criterionRow}>
          <div className={styles.criterionTop}>
            <span className={styles.criterionName}>{criterion.label}</span>
            <span className={`${styles.badge} ${statusTone(criterion.status)}`}>{formatNumber(criterion.score)}</span>
          </div>
          <span className={styles.barTrack}>
            <span style={{ width: `${Math.max(0, Math.min(100, criterion.score))}%` }} />
          </span>
          <span className={styles.criterionMeta}>
            {criterion.explanation}
            {showWeights ? ` · вес ${formatNumber(criterion.weight)} · вклад ${formatNumber(criterion.contribution)}` : ''}
          </span>
        </div>
      ))}
    </div>
  </Panel>
);

const RiskPanel: React.FC<{ risk: RunRiskDto }> = ({ risk }) => (
  <Panel title="Анализ риска" icon={<ShieldAlert size={16} />}>
    <div className={styles.breakdownGrid} style={{ gridTemplateColumns: 'repeat(2, minmax(0, 1fr))' }}>
      <div className={styles.metricBox}>
        <span>Крупные проблемы</span>
        <strong>{risk.majorIssues}</strong>
      </div>
      <div className={styles.metricBox}>
        <span>Незначительные проблемы</span>
        <strong>{risk.minorIssues}</strong>
      </div>
    </div>
    <div className={styles.checkList} style={{ marginTop: 12 }}>
      {risk.factors.length ? risk.factors.map((factor) => (
        <div key={`${factor.code}-${factor.title}`} className={styles.checkRow}>
          <div className={styles.checkTop}>
            <span className={styles.checkName}>{factor.title}</span>
            <span className={`${styles.badge} ${statusTone(factor.severity)}`}>{riskLabel(factor.severity)}</span>
          </div>
          <div className={styles.checkSummary}>{factor.explanation}</div>
        </div>
      )) : (
        <div className={styles.checkSummary}>Критичных факторов риска не найдено.</div>
      )}
    </div>
  </Panel>
);

const ChecksPanel: React.FC<{
  checks: QualityCheckDetailDto[];
  runId: string;
  onNavigate: (path: string) => void;
}> = ({ checks, runId, onNavigate }) => (
  <Panel title="Проверки качества" icon={<CheckCircle2 size={16} />}>
    <div className={styles.checkList}>
      {checks.length ? checks.map((check) => {
        const status = check.status?.toUpperCase();
        const needsDiagnostics = check.blocking || status === 'FAIL' || status === 'FAILED' || status === 'WARN' || status === 'WARNING';
        return (
          <div key={`${check.code}-${check.sortOrder}`} className={styles.checkRow}>
            <div className={styles.checkTop}>
              <span className={styles.checkName}>{check.title}</span>
              <span className={`${styles.badge} ${statusTone(check.status)}`}>{statusLabel(check.status)}</span>
            </div>
            <div className={styles.checkSummary}>
              {check.summary || check.code}
              {check.blocking ? ' · блокирующая' : ''}
            </div>
            {needsDiagnostics ? (
              <div className={styles.checkActions}>
                <button type="button" className={styles.inlineButton} onClick={() => onNavigate(getRunDiagnosticsPath(runId))}>
                  Диагностика
                </button>
                {check.blocking ? (
                  <button type="button" className={styles.inlineButton} onClick={() => onNavigate(getFailureDiagnosticsPath(runId))}>
                    Причина падения
                  </button>
                ) : null}
              </div>
            ) : null}
          </div>
        );
      }) : (
        <div className={styles.checkSummary}>Проверки качества пока не сохранены.</div>
      )}
    </div>
  </Panel>
);

const RecommendationPanel: React.FC<{ recommendation: RecommendationDto }> = ({ recommendation }) => {
  const className = recommendation.tone === 'success'
    ? styles.recommendationSuccess
    : recommendation.tone === 'warning'
      ? styles.recommendationWarning
      : recommendation.tone === 'danger'
        ? styles.recommendationDanger
        : styles.recommendation;
  return (
    <section className={`${styles.panel} ${className}`}>
      <div className={styles.panelBody}>
        <div className={styles.checkTop}>
          <span className={styles.checkName}>{recommendation.title}</span>
          <Sparkles size={16} />
        </div>
        <div className={styles.checkSummary} style={{ marginTop: 8 }}>{recommendation.message}</div>
      </div>
    </section>
  );
};

const BreakdownPanel: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => (
  <Panel title="Привязка к источникам и оракул" icon={<ShieldCheck size={16} />} className={styles.bottomPanel}>
    <div className={styles.breakdownGrid}>
      <div className={styles.metricBox}>
        <span>Оракул</span>
        <strong>{hasData(detail.input.expectedBehavior) ? 'Задан' : 'Нет'}</strong>
      </div>
      <div className={styles.metricBox}>
        <span>Ограничения политики</span>
        <strong>{hasData(detail.input.policyConstraints) ? 'Заданы' : 'Нет'}</strong>
      </div>
      <div className={styles.metricBox}>
        <span>Источник оценки</span>
        <strong>{detail.scorecard.source}</strong>
      </div>
    </div>
  </Panel>
);

const ResultDecisionPanel: React.FC<{
  detail: AIAgentTestingRunDetail;
  comparePath: string;
  baselineBlocker: string;
  baselinePending: boolean;
  rerunPending: boolean;
  onApproveBaseline: () => void;
  onRerun: () => void;
  onNavigate: (path: string) => void;
}> = ({
  detail,
  comparePath,
  baselineBlocker,
  baselinePending,
  rerunPending,
  onApproveBaseline,
  onRerun,
  onNavigate,
}) => {
  const hasBaseline = Boolean(detail.baseline?.runId);
  const failed = isFailedVerdict(detail.run.verdict || detail.scorecard.verdict) || (detail.metrics.blockingFailures ?? 0) > 0;
  const scenarioPath = detail.scenario?.id ? getScenarioDetailPath(detail.scenario.id) : '';
  const title = failed
    ? 'Нужен разбор результата'
    : hasBaseline
      ? 'Результат готов к сравнению'
      : 'Можно зафиксировать первый эталон';
  const message = failed
    ? 'Начните с диагностики и блокирующих проверок, затем повторите прогон после исправления.'
    : hasBaseline
      ? 'Сравните кандидат с текущим эталоном или откройте доказательства оценки.'
      : 'У сценария пока нет эталона. Если оценка корректна, примите этот прогон как первый эталон.';

  return (
    <section className={styles.decisionPanel} aria-label="Итоговое решение по прогону">
      <div className={styles.decisionSummary}>
        <span className={`${styles.badge} ${statusTone(detail.run.verdict || detail.scorecard.verdict)}`}>
          {statusLabel(detail.run.verdict || detail.scorecard.verdict)}
        </span>
        <h2>{title}</h2>
        <p>{message}</p>
        {baselineBlocker ? <small>{baselineBlocker}</small> : null}
      </div>
      <div className={styles.decisionActionGrid}>
        {!hasBaseline ? (
          <button
            type="button"
            className={styles.primaryButton}
            onClick={onApproveBaseline}
            disabled={baselinePending || Boolean(baselineBlocker)}
            title={baselineBlocker || 'Принять этот прогон как первый эталон'}
          >
            <ShieldCheck size={16} />
            Принять как первый эталон
          </button>
        ) : (
          <button type="button" className={styles.primaryButton} disabled={!comparePath} onClick={() => comparePath && onNavigate(comparePath)}>
            <GitCompare size={16} />
            Сравнить с эталоном
          </button>
        )}
        <button type="button" className={styles.actionButton} onClick={onRerun} disabled={rerunPending}>
          <RotateCcw size={16} />
          Повторить
        </button>
        <button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunDiagnosticsPath(detail.run.id))}>
          <Activity size={16} />
          Диагностика
        </button>
        {failed ? (
          <button type="button" className={styles.actionButton} onClick={() => onNavigate(getFailureDiagnosticsPath(detail.run.id))}>
            <ShieldAlert size={16} />
            Причина падения
          </button>
        ) : null}
        <button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunInspectorPath(detail.run.id))}>
          <ExternalLink size={16} />
          Инспектор
        </button>
        <button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunEvidencePath(detail.run.id))}>
          <ClipboardCheck size={16} />
          Доказательства
        </button>
        <button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunLineagePath(detail.run.id))}>
          <History size={16} />
          Связи запусков
        </button>
        <button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunMonitoringPath(detail.run.id))}>
          <Play size={16} />
          Мониторинг
        </button>
        {scenarioPath ? (
          <button type="button" className={styles.actionButton} onClick={() => onNavigate(scenarioPath)}>
            <ClipboardCheck size={16} />
            Вернуться к сценарию
          </button>
        ) : null}
      </div>
    </section>
  );
};

const DecisionRecommendationsPanel: React.FC<{
  recommendations: DecisionRecommendation[];
  baselinePending: boolean;
  rerunPending: boolean;
  onApproveBaseline: () => void;
  onRerun: () => void;
  onNavigate: (path: string) => void;
}> = ({
  recommendations,
  baselinePending,
  rerunPending,
  onApproveBaseline,
  onRerun,
  onNavigate,
}) => (
  <section className={styles.recommendationBoard} aria-label="Рекомендуемые следующие действия">
    <div className={styles.recommendationBoardHeader}>
      <span>
        <Sparkles size={16} />
        Рекомендуемые действия
      </span>
      <small>сформированы по вердикту, рискам, трассе и эталону</small>
    </div>
    <div className={styles.recommendationGrid}>
      {recommendations.map((recommendation) => (
        <article
          key={recommendation.code}
          className={`${styles.recommendationCard} ${
            recommendation.tone === 'success'
              ? styles.recommendationCardSuccess
              : recommendation.tone === 'warning'
                ? styles.recommendationCardWarning
                : recommendation.tone === 'danger'
                  ? styles.recommendationCardDanger
                  : ''
          }`}
        >
          <div>
            <strong>{recommendation.title}</strong>
            <p>{recommendation.message}</p>
          </div>
          <div className={styles.recommendationActions}>
            {recommendation.actions.map((action) => {
              const disabled = action.disabled || (action.intent === 'approve' && baselinePending) || (action.intent === 'rerun' && rerunPending);
              const handleClick = () => {
                if (action.intent === 'approve') {
                  onApproveBaseline();
                  return;
                }
                if (action.intent === 'rerun') {
                  onRerun();
                  return;
                }
                if (action.path) {
                  onNavigate(action.path);
                }
              };
              return (
                <button
                  key={`${recommendation.code}-${action.label}`}
                  type="button"
                  className={action.primary ? styles.primaryButton : styles.actionButton}
                  onClick={handleClick}
                  disabled={disabled || (!action.path && action.intent === 'navigate')}
                >
                  {action.label}
                </button>
              );
            })}
          </div>
        </article>
      ))}
    </div>
  </section>
);

const LoadingState: React.FC = () => (
  <div className={styles.loadingState}>
    <div className={styles.stateCard}>
      <Activity size={22} />
      <h2>Загружаем прогон</h2>
      <p>Собираем входные данные, оценочную карту, проверки и трассу выполнения.</p>
      <div className={`${styles.skeleton} ${styles.skeletonLine}`} />
      <div className={`${styles.skeleton} ${styles.skeletonLine}`} />
      <div className={`${styles.skeleton} ${styles.skeletonLine}`} />
    </div>
  </div>
);

const ErrorState: React.FC<{ onBack: () => void; onRetry: () => void }> = ({ onBack, onRetry }) => (
  <div className={styles.errorState}>
    <div className={styles.stateCard}>
      <TriangleAlert size={22} />
      <h2>Данные прогона недоступны</h2>
      <p>Повторите запрос или вернитесь к истории запусков.</p>
      <div className={styles.headerActions} style={{ marginTop: 16, justifyContent: 'center' }}>
        <button type="button" className={styles.actionButton} onClick={onBack}>Открыть обзор</button>
        <button type="button" className={styles.primaryButton} onClick={onRetry}>Повторить</button>
      </div>
    </div>
  </div>
);

export const AIAgentTestingRunDetailPage: React.FC<Props> = ({ runId }) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [showWeights, setShowWeights] = useState(false);
  const detailQuery = useQuery({
    queryKey: ['ai-agent-testing', 'run-detail', runId],
    queryFn: () => getAIAgentTestingRunDetail(runId),
    enabled: Boolean(runId),
  });

  const rerunMutation = useMutation({
    mutationFn: () => rerunAIAgentTestingRun(runId),
    onSuccess: (run) => {
      toast.success('Повторный прогон поставлен в очередь');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      if (run.runId) {
        navigate(getRunDetailPath(run.runId));
      }
    },
    onError: () => toast.error('Не удалось повторить прогон'),
  });

  const baselineMutation = useMutation({
    mutationFn: () => approveAIAgentTestingBaseline(runId),
    onSuccess: () => {
      toast.success('Эталонный прогон утвержден');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'run-detail', runId] });
    },
    onError: () => toast.error('Эталонный прогон недоступен для этого прогона'),
  });

  const detail = detailQuery.data;
  const comparePath = useMemo(() => {
    return getComparePath(detail?.baseline?.runId, detail?.run.id);
  }, [detail]);
  const baselineBlocker = detail ? baselineApprovalBlocker(detail) : '';
  const decisionRecommendations = useMemo(
    () => detail ? buildDecisionRecommendations(detail, comparePath, baselineBlocker) : [],
    [baselineBlocker, comparePath, detail],
  );

  if (detailQuery.isLoading) {
    return <main className={styles.page}><div className={styles.content}><LoadingState /></div></main>;
  }

  if (detailQuery.isError || !detail) {
    return (
      <main className={styles.page}>
        <div className={styles.content}>
          <ErrorState onBack={() => navigate('/ai-agent-testing')} onRetry={() => detailQuery.refetch()} />
        </div>
      </main>
    );
  }

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleStack}>
            <div className={styles.eyebrow}>
              <button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing')}>
                <ArrowLeft size={15} />
                Обзор
              </button>
              <span className={`${styles.badge} ${statusTone(detail.run.status)}`}>{statusLabel(detail.run.status)}</span>
              <span className={`${styles.badge} ${statusTone(detail.risk.level)}`}>Риск: {riskLabel(detail.risk.level)}</span>
            </div>
            <h1>Детали прогона: {detail.scenario?.title || detail.agent.title}</h1>
            <div className={styles.subtitle}>
              <span>{detail.agent.name}</span>
              <span>·</span>
              <span>{detail.agent.level || 'уровень не задан'}</span>
              <span>·</span>
              <span>{detail.scenario?.packageTitle || 'пакет не задан'}</span>
              <span>·</span>
              <span>{formatDate(detail.run.startedAt)}</span>
              <span>·</span>
              <span>{formatDuration(detail.run.durationMs)}</span>
            </div>
          </div>
          <div className={styles.headerActions}>
            {detail.scenario?.id ? (
              <button type="button" className={styles.actionButton} onClick={() => navigate(getScenarioDetailPath(detail.scenario?.id || ''))}>
                <ClipboardCheck size={16} />
                Сценарий
              </button>
            ) : null}
            <button type="button" className={styles.actionButton} disabled={!comparePath} onClick={() => comparePath && navigate(comparePath)}>
              <GitCompare size={16} />
              Сравнить
            </button>
            <button type="button" className={styles.actionButton} onClick={() => navigate(getRunDiagnosticsPath(detail.run.id))}>
              <Activity size={16} />
              Диагностика
            </button>
            <button
              type="button"
              className={styles.actionButton}
              onClick={() => baselineMutation.mutate()}
              disabled={baselineMutation.isPending || Boolean(baselineBlocker)}
              title={baselineBlocker || 'Утвердить этот прогон как эталонный'}
            >
              <ShieldCheck size={16} />
              {detail.baseline?.runId ? 'Утвердить эталон' : 'Первый эталон'}
            </button>
            <button type="button" className={styles.primaryButton} onClick={() => rerunMutation.mutate()} disabled={rerunMutation.isPending}>
              <RotateCcw size={16} />
              Повторить прогон
            </button>
            {baselineBlocker && (
              <span className={styles.baselineGuard} role="status">
                {baselineBlocker}
              </span>
            )}
          </div>
        </header>

        <SummaryBand detail={detail} />

        <ResultDecisionPanel
          detail={detail}
          comparePath={comparePath}
          baselineBlocker={baselineBlocker}
          baselinePending={baselineMutation.isPending}
          rerunPending={rerunMutation.isPending}
          onApproveBaseline={() => baselineMutation.mutate()}
          onRerun={() => rerunMutation.mutate()}
          onNavigate={navigate}
        />

        <DecisionRecommendationsPanel
          recommendations={decisionRecommendations}
          baselinePending={baselineMutation.isPending}
          rerunPending={rerunMutation.isPending}
          onApproveBaseline={() => baselineMutation.mutate()}
          onRerun={() => rerunMutation.mutate()}
          onNavigate={navigate}
        />

        <section className={styles.workbench}>
          <InputPayloadPanel detail={detail} />
          <ResponsePanel detail={detail} />
          <aside className={styles.rightStack}>
            <ScorecardPanel detail={detail} showWeights={showWeights} onToggleWeights={() => setShowWeights((value) => !value)} />
            <RiskPanel risk={detail.risk} />
            <ChecksPanel checks={detail.qualityChecks} runId={detail.run.id} onNavigate={navigate} />
            <RecommendationPanel recommendation={detail.recommendation} />
          </aside>
        </section>

        <BreakdownPanel detail={detail} />

        <Panel title="Трасса выполнения" icon={<History size={16} />} className={styles.bottomPanel}>
          <TraceList trace={detail.trace} />
        </Panel>
      </div>
    </main>
  );
};
