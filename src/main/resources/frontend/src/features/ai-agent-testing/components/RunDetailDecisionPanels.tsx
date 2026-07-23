import React from 'react';
import { Button } from '@fluentui/react-components';
import {
  Activity,
  ClipboardCheck,
  ExternalLink,
  GitCompare,
  History,
  Play,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
} from 'lucide-react';
import {
  getFailureDiagnosticsPath,
  getRunDiagnosticsPath,
  getRunEvidencePath,
  getRunInspectorPath,
  getRunLineagePath,
  getRunMonitoringPath,
  getScenarioDetailPath,
} from '../testingNavigation';
import type { AIAgentTestingRunDetail } from '../types';
import styles from '../AIAgentTestingRunAnalysis.module.css';
import { isFailedVerdict, statusLabel, statusTone } from './runDetailFormatters';
import type { DecisionRecommendation } from './runDetailDecision';

export const ResultDecisionPanel: React.FC<{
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
          <Button
            type="button"
            className={styles.primaryButton}
            onClick={onApproveBaseline}
            disabled={baselinePending || Boolean(baselineBlocker)}
            title={baselineBlocker || 'Принять этот прогон как первый эталон'}
          >
            <ShieldCheck size={16} />
            Принять как первый эталон
          </Button>
        ) : (
          <Button type="button" className={styles.primaryButton} disabled={!comparePath} onClick={() => comparePath && onNavigate(comparePath)}>
            <GitCompare size={16} />
            Сравнить с эталоном
          </Button>
        )}
        <Button type="button" className={styles.actionButton} onClick={onRerun} disabled={rerunPending}>
          <RotateCcw size={16} />
          Повторить
        </Button>
        <Button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunDiagnosticsPath(detail.run.id))}>
          <Activity size={16} />
          Диагностика
        </Button>
        {failed ? (
          <Button type="button" className={styles.actionButton} onClick={() => onNavigate(getFailureDiagnosticsPath(detail.run.id))}>
            <ShieldAlert size={16} />
            Причина падения
          </Button>
        ) : null}
        <Button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunInspectorPath(detail.run.id))}>
          <ExternalLink size={16} />
          Инспектор
        </Button>
        <Button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunEvidencePath(detail.run.id))}>
          <ClipboardCheck size={16} />
          Доказательства
        </Button>
        <Button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunLineagePath(detail.run.id))}>
          <History size={16} />
          Связи запусков
        </Button>
        <Button type="button" className={styles.actionButton} onClick={() => onNavigate(getRunMonitoringPath(detail.run.id))}>
          <Play size={16} />
          Мониторинг
        </Button>
        {scenarioPath ? (
          <Button type="button" className={styles.actionButton} onClick={() => onNavigate(scenarioPath)}>
            <ClipboardCheck size={16} />
            Вернуться к сценарию
          </Button>
        ) : null}
      </div>
    </section>
  );
};

export const DecisionRecommendationsPanel: React.FC<{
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
                <Button
                  key={`${recommendation.code}-${action.label}`}
                  type="button"
                  className={action.primary ? styles.primaryButton : styles.actionButton}
                  onClick={handleClick}
                  disabled={disabled || (!action.path && action.intent === 'navigate')}
                >
                  {action.label}
                </Button>
              );
            })}
          </div>
        </article>
      ))}
    </div>
  </section>
);
