import React, { useState } from 'react';
import { Button } from '../../../components';
import { cspClassName } from '../../../security/cspDynamicStyles';
import {
  Activity,
  Bot,
  CheckCircle2,
  ClipboardCheck,
  Code2,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  TriangleAlert,
} from 'lucide-react';
import {
  getFailureDiagnosticsPath,
  getRunDiagnosticsPath,
} from '../testingNavigation';
import type {
  AIAgentTestingRunDetail,
  QualityCheckDetailDto,
  RecommendationDto,
  RunRiskDto,
  TraceEventDetailDto,
} from '../types';
import styles from '../AIAgentTestingRunAnalysis.module.css';
import {
  formatCost,
  formatDate,
  formatDuration,
  formatNumber,
  hasData,
  prettyJson,
  riskLabel,
  statusLabel,
  statusTone,
  type DetailTab,
} from './runDetailFormatters';

export const Panel: React.FC<{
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

export const JsonBlock: React.FC<{ value: unknown; maxHeight?: number }> = ({ value, maxHeight }) => (
  <pre className={cspClassName(maxHeight ? { maxHeight } : undefined, styles.codeBlock)}>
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
      <span className={cspClassName({
        width: `${Math.max(0, Math.min(100, percent))}%`,
        background: tone,
      })} />
    </span>
    <span className={styles.barValue}>{value}</span>
  </div>
);

export const SummaryBand: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => {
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

export const InputPayloadPanel: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => (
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

export const ResponsePanel: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => {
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
            <Button
              key={tab.id}
              type="button"
              className={`${styles.tabButton} ${activeTab === tab.id ? styles.tabActive : ''}`}
              onClick={() => setActiveTab(tab.id)}
            >
              {tab.label}
            </Button>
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

export const TraceList: React.FC<{ trace: TraceEventDetailDto[] }> = ({ trace }) => {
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

export const ScorecardPanel: React.FC<{
  detail: AIAgentTestingRunDetail;
  showWeights: boolean;
  onToggleWeights: () => void;
}> = ({ detail, showWeights, onToggleWeights }) => (
  <Panel
    title="Детализация критериев"
    icon={<ClipboardCheck size={16} />}
    action={(
      <Button type="button" className={styles.inlineButton} onClick={onToggleWeights}>
        {showWeights ? 'Скрыть веса' : 'Показать веса'}
      </Button>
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
            <span className={cspClassName({ width: `${Math.max(0, Math.min(100, criterion.score))}%` })} />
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

export const RiskPanel: React.FC<{ risk: RunRiskDto }> = ({ risk }) => (
  <Panel title="Анализ риска" icon={<ShieldAlert size={16} />}>
    <div className={`${styles.breakdownGrid} ${styles.breakdownGridTwoColumns}`}>
      <div className={styles.metricBox}>
        <span>Крупные проблемы</span>
        <strong>{risk.majorIssues}</strong>
      </div>
      <div className={styles.metricBox}>
        <span>Незначительные проблемы</span>
        <strong>{risk.minorIssues}</strong>
      </div>
    </div>
    <div className={`${styles.checkList} ${styles.checkListSpaced}`}>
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

export const ChecksPanel: React.FC<{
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
                <Button type="button" className={styles.inlineButton} onClick={() => onNavigate(getRunDiagnosticsPath(runId))}>
                  Диагностика
                </Button>
                {check.blocking ? (
                  <Button type="button" className={styles.inlineButton} onClick={() => onNavigate(getFailureDiagnosticsPath(runId))}>
                    Причина падения
                  </Button>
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

export const RecommendationPanel: React.FC<{ recommendation: RecommendationDto }> = ({ recommendation }) => {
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
        <div className={`${styles.checkSummary} ${styles.checkSummarySpaced}`}>{recommendation.message}</div>
      </div>
    </section>
  );
};

export const BreakdownPanel: React.FC<{ detail: AIAgentTestingRunDetail }> = ({ detail }) => (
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

export const LoadingState: React.FC = () => (
  <div className={styles.loadingState}>
    <div className={styles.stateCard}>
      <Activity size={22} />
      <h1>Загружаем прогон</h1>
      <p>Собираем входные данные, оценочную карту, проверки и трассу выполнения.</p>
      <div className={`${styles.skeleton} ${styles.skeletonLine}`} />
      <div className={`${styles.skeleton} ${styles.skeletonLine}`} />
      <div className={`${styles.skeleton} ${styles.skeletonLine}`} />
    </div>
  </div>
);

export const ErrorState: React.FC<{ onBack: () => void; onRetry: () => void }> = ({ onBack, onRetry }) => (
  <div className={styles.errorState}>
    <div className={styles.stateCard}>
      <TriangleAlert size={22} />
      <h1>Данные прогона недоступны</h1>
      <p>Повторите запрос или вернитесь к истории запусков.</p>
      <div className={`${styles.headerActions} ${styles.centeredHeaderActions}`}>
        <Button type="button" className={styles.actionButton} onClick={onBack}>Открыть обзор</Button>
        <Button type="button" className={styles.primaryButton} onClick={onRetry}>Повторить</Button>
      </div>
    </div>
  </div>
);
