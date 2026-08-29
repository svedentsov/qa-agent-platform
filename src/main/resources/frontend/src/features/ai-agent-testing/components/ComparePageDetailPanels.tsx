import React from 'react';
import { Clock3, DollarSign, ShieldCheck, TriangleAlert } from 'lucide-react';
import { cspClassName } from '../../../security/cspDynamicStyles';
import type {
  AIAgentTestingBaselineComparison,
  BaselineComparisonAssertionTransition,
  BaselineComparisonCaseComparison,
  BaselineComparisonFreshness,
  BaselineComparisonMetricDrillDown,
  BaselineComparisonResponseDiffSegment,
  BaselineComparisonRunSide,
} from '../types';
import styles from '../AIAgentTestingComparePage.module.css';
import {
  emptyText,
  formatCost,
  formatDate,
  formatLatency,
  formatNumber,
  scoreDisplay,
  severityClass,
  truncateMiddle,
  verdictLabel,
} from './comparePageFormatters';

export const ResponsePreview: React.FC<{
  candidateAnswer?: string | null;
  baselineAnswer?: string | null;
  requestId: string;
  differenceCount: number;
  diffSegments: BaselineComparisonResponseDiffSegment[];
}> = ({ candidateAnswer, baselineAnswer, requestId, differenceCount, diffSegments }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Предпросмотр ответов</h2>
      <span className={styles.mutedText}>{requestId} · различий: {differenceCount}</span>
    </div>
    <div className={styles.responseGrid}>
      <div>
        <div className={styles.responseLabel}><span className={`${styles.statusDot} ${styles.dotSuccess}`} />Кандидат</div>
        <pre>{candidateAnswer || emptyText}</pre>
      </div>
      <div>
        <div className={styles.responseLabel}><span className={`${styles.statusDot} ${styles.dotNeutral}`} />Эталон</div>
        <pre>{baselineAnswer || emptyText}</pre>
      </div>
    </div>
    <div className={styles.diffList}>
      {(diffSegments || []).slice(0, 8).map((segment, index) => (
        <div key={`${segment.type}-${index}`} className={`${styles.diffRow} ${styles[`diff_${segment.type}`] || ''}`}>
          <span>{segment.type === 'added' ? '+' : segment.type === 'removed' ? '-' : segment.type === 'changed' ? '±' : '='}</span>
          <div>
            <b>{segment.candidateText || '—'}</b>
            <small>{segment.baselineText || '—'}</small>
          </div>
        </div>
      ))}
    </div>
  </section>
);

export const AssertionsPanel: React.FC<{ assertions: BaselineComparisonAssertionTransition[] }> = ({ assertions }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Измененные проверки ({assertions.filter((item) => item.changed).length})</h2>
    </div>
    <div className={styles.assertionList}>
      {assertions.length === 0 && <div className={styles.emptyInline}>Проверки не найдены</div>}
      {assertions.map((assertion) => (
        <div key={assertion.code} className={styles.assertionRow}>
          <span className={severityClass(assertion.tone)}>
            {assertion.tone === 'danger' ? '✕' : assertion.tone === 'success' ? '✓' : '–'}
          </span>
          <div>
            <strong>{assertion.title}</strong>
            <small>{assertion.summary || assertion.code}</small>
          </div>
          <b className={`${styles.transitionBadge} ${severityClass(assertion.tone)}`}>{assertion.transition}</b>
        </div>
      ))}
    </div>
  </section>
);

export const FailedMetricsPanel: React.FC<{
  failedMetrics: Array<{ key: string; label: string; candidateValue: string; delta: string; severity: string }>;
}> = ({ failedMetrics }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Проблемные метрики ({failedMetrics.length})</h2>
    </div>
    <div className={styles.failedMetricList}>
      {failedMetrics.length === 0 && <div className={styles.emptyInline}>Критичных регрессий нет</div>}
      {failedMetrics.map((metric) => (
        <div key={metric.key} className={styles.failedMetricRow}>
          <span className={severityClass(metric.severity)}><TriangleAlert size={15} /></span>
          <strong>{metric.label}</strong>
          <span>{metric.candidateValue}</span>
          <b className={severityClass(metric.severity)}>{metric.delta}</b>
        </div>
      ))}
    </div>
  </section>
);

export const DistributionPanel: React.FC<{
  candidate: Array<{ label: string; value?: number | null }>;
  baseline: Array<{ label: string; value?: number | null }>;
}> = ({ candidate, baseline }) => {
  const buckets = candidate.length > 0 ? candidate : baseline;
  if (buckets.length === 0) {
    return (
      <div className={styles.distributionBlock}>
        <h3>Распределение итогового балла</h3>
        <div className={styles.emptyInline}>Недоступно: в истории нет сохраненных итоговых баллов</div>
      </div>
    );
  }
  return (
    <div className={styles.distributionBlock}>
      <h3>Распределение итогового балла</h3>
      <div className={styles.distributionChart}>
        {buckets.map((bucket, index) => {
          const candidateValue = candidate[index]?.value || 0;
          const baselineValue = baseline[index]?.value || 0;
          return (
            <div key={bucket.label} className={styles.bucket}>
              <span className={cspClassName({ height: `${Math.max(4, candidateValue * 54)}px` }, styles.candidateBar)} />
              <span className={cspClassName({ height: `${Math.max(4, baselineValue * 54)}px` }, styles.baselineBar)} />
            </div>
          );
        })}
      </div>
      <div className={styles.chartLegend}>
        <span><i className={styles.legendCandidate} />Кандидат</span>
        <span><i className={styles.legendBaseline} />Эталон</span>
      </div>
    </div>
  );
};

export const MetricDrillDownPanel: React.FC<{
  drillDown?: BaselineComparisonMetricDrillDown | null;
}> = ({ drillDown }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Разбор выбранной метрики</h2>
      {drillDown && <span className={`${styles.badge} ${severityClass(drillDown.severity)}`}>{drillDown.title}</span>}
    </div>
    {!drillDown ? (
      <div className={styles.emptyInline}>Выберите метрику в таблице, чтобы увидеть причины отклонения</div>
    ) : (
      <div className={styles.drillDownGrid}>
        <div className={styles.reasonBlock}>
          {drillDown.reasons.map((reason) => <p key={reason}>{reason}</p>)}
        </div>
        <div className={styles.evidenceList}>
          {drillDown.cases.length === 0 && <div className={styles.emptyInline}>Связанные кейсы не найдены</div>}
          {drillDown.cases.map((item) => (
            <div key={item.caseKey} className={styles.evidenceRow}>
              <span className={severityClass(item.severity)}>{item.caseKey}</span>
              <strong>{item.title}</strong>
              <small>{item.baselineStatus} → {item.candidateStatus} · {item.deltaDisplay || '—'}</small>
            </div>
          ))}
        </div>
        {(drillDown.relatedAssertions.length > 0 || drillDown.artifactRefs.length > 0) && (
          <div className={styles.relatedBlock}>
            {drillDown.relatedAssertions.map((assertion) => <span key={assertion}>{assertion}</span>)}
            {drillDown.artifactRefs.map((artifact) => <span key={artifact}>{artifact}</span>)}
          </div>
        )}
      </div>
    )}
  </section>
);

export const CaseComparisonPanel: React.FC<{ cases: BaselineComparisonCaseComparison[] }> = ({ cases }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Сравнение кейсов ({cases.length})</h2>
    </div>
    <div className={styles.caseList}>
      {cases.length === 0 && <div className={styles.emptyInline}>Сохраненные результаты по кейсам пока недоступны</div>}
      {cases.slice(0, 8).map((item) => (
        <div key={item.caseKey} className={styles.caseRow}>
          <span className={`${styles.caseKey} ${severityClass(item.severity)}`}>{item.caseKey}</span>
          <strong>{item.title}</strong>
          <small>{item.baselineStatus} → {item.candidateStatus}</small>
          <b className={severityClass(item.severity)}>{item.deltaDisplay || '—'}</b>
          <em>{scoreDisplay(item.baselineScore)} / {scoreDisplay(item.candidateScore)}</em>
        </div>
      ))}
    </div>
  </section>
);

export const FreshnessPanel: React.FC<{ freshness: BaselineComparisonFreshness }> = ({ freshness }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Свежесть эталона</h2>
      <span className={`${styles.badge} ${freshness.status === 'fresh' ? styles.toneSuccess : freshness.status === 'aging' ? styles.toneWarning : styles.toneDanger}`}>
        {freshness.label}
      </span>
    </div>
    <p className={styles.panelText}>{freshness.message}</p>
    <div className={styles.freshnessFlags}>
      <span>Возраст: <b>{freshness.ageDays} дн.</b></span>
      <span className={freshness.promptChanged ? styles.toneWarning : styles.toneNeutral}>Промпт</span>
      <span className={freshness.modelChanged ? styles.toneWarning : styles.toneNeutral}>Модель</span>
      <span className={freshness.datasetChanged ? styles.toneWarning : styles.toneNeutral}>Датасет</span>
    </div>
    <div className={styles.reasonListFlat}>
      {freshness.reasons.map((reason) => <span key={reason}>{reason}</span>)}
    </div>
  </section>
);

export const AuditTrailPanel: React.FC<{
  events: AIAgentTestingBaselineComparison['auditTrail'];
}> = ({ events }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>История эталона</h2>
    </div>
    <div className={styles.auditList}>
      {events.length === 0 && <div className={styles.emptyInline}>События аудита не найдены</div>}
      {events.slice(0, 5).map((event, index) => (
        <div key={`${event.action}-${event.createdAt || index}`} className={styles.auditRow}>
          <span>{formatDate(event.createdAt)}</span>
          <strong>{event.summary}</strong>
          <small>{event.actor}</small>
        </div>
      ))}
    </div>
  </section>
);

export const CompareFooter: React.FC<{ data: AIAgentTestingBaselineComparison }> = ({ data }) => (
  <footer className={styles.footerGrid}>
    <div className={styles.footerCell}>
      <span>Теги</span>
      <div className={styles.tagRow}>
        <b>{data.context.agentName}</b>
        <b>{data.context.environment || emptyText}</b>
        <b>{data.context.scenarioCode || 'scenario'}</b>
      </div>
    </div>
    <div className={styles.footerCell}>
      <span>Тренд итогового балла</span>
      <div className={styles.historySpark}>
        {data.scoreHistory.map((point) => (
          <i
            key={point.runId}
            className={cspClassName(
              { height: `${Math.max(6, Math.min(44, point.score || 0) / 2)}px` },
              point.candidate ? styles.sparkCandidate : point.baseline ? styles.sparkBaseline : '',
            )}
            title={`${truncateMiddle(point.runId)} · ${formatNumber(point.score, 1)}`}
          />
        ))}
      </div>
    </div>
    <div className={styles.footerCell}>
      <span>История сравнений</span>
      <strong>{Math.max(0, data.scoreHistory.length - 1)} предыдущих запусков</strong>
    </div>
    <div className={styles.footerCell}>
      <span>Уведомления</span>
      <strong>{data.pageState.warnings.length > 0 ? data.pageState.warnings.length : 'нет'}</strong>
    </div>
    <div className={styles.footerCell}>
      <span>Артефакты</span>
      <strong>ответы, метрики, проверки</strong>
    </div>
  </footer>
);

export const MobileSummary: React.FC<{ candidate: BaselineComparisonRunSide }> = ({ candidate }) => (
  <div className={styles.mobileSummary} aria-hidden="true">
    <Clock3 size={14} /> {formatLatency(candidate.latencySeconds)}
    <DollarSign size={14} /> {formatCost(candidate.estimatedCostUsd)}
    <ShieldCheck size={14} /> {verdictLabel(candidate.verdict)}
  </div>
);
