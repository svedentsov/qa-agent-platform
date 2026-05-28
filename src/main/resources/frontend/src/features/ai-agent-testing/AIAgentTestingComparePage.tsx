import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Activity,
  ArrowLeft,
  CheckCircle2,
  Clock3,
  DollarSign,
  ExternalLink,
  GitCompare,
  Play,
  RefreshCcw,
  ShieldCheck,
  TriangleAlert,
  XCircle,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import {
  getAIAgentTestingBaselineComparison,
  promoteAIAgentTestingCandidateBaseline,
  rerunAIAgentTestingRun,
} from './api';
import { getRunDetailPath, getRunDiagnosticsPath } from './testingNavigation';
import {
  BaselineComparisonAction,
  BaselineComparisonAssertionTransition,
  BaselineComparisonCaseComparison,
  BaselineComparisonFreshness,
  BaselineComparisonMetricDrillDown,
  BaselineComparisonMetricRow,
  BaselineComparisonResponseDiffSegment,
  BaselineComparisonRunSide,
} from './types';
import styles from './AIAgentTestingComparePage.module.css';

const emptyText = 'нет данных';

const shortId = (value?: string | null): string => {
  if (!value) return '';
  return value.length > 8 ? value.slice(0, 8) : value;
};

const formatDate = (value?: string | null): string => {
  if (!value) return emptyText;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return emptyText;
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const formatNumber = (value?: number | null, digits = 2): string => (
  value == null || Number.isNaN(value)
    ? emptyText
    : value.toLocaleString('ru-RU', { maximumFractionDigits: digits })
);

const formatCost = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? emptyText : `$${value.toFixed(4)}`
);

const formatLatency = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? emptyText : `${value.toFixed(2)}с`
);

const verdictLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (['PASS', 'PASSED', 'SUCCESS'].includes(normalized)) return 'Пройден';
  if (['WARN', 'WARNING'].includes(normalized)) return 'Требует внимания';
  if (['FAIL', 'FAILED', 'ERROR'].includes(normalized)) return 'Провален';
  if (normalized === 'COMPLETED') return 'Завершен';
  return value || emptyText;
};

const directionLabel = (value?: string | null): string => {
  if (value === 'improved') return 'улучшение';
  if (value === 'degraded') return 'регрессия';
  return 'без изменений';
};

const severityClass = (value?: string | null): string => {
  if (value === 'success') return styles.toneSuccess;
  if (value === 'warning') return styles.toneWarning;
  if (value === 'danger') return styles.toneDanger;
  return styles.toneNeutral;
};

const actionByCode = (actions: BaselineComparisonAction[], code: string): BaselineComparisonAction | undefined => (
  actions.find((action) => action.code === code)
);

const runStatusClass = (run?: BaselineComparisonRunSide | null): string => {
  const verdict = (run?.verdict || run?.status || '').toUpperCase();
  if (['PASS', 'PASSED', 'SUCCESS', 'COMPLETED'].includes(verdict)) return styles.dotSuccess;
  if (['WARN', 'WARNING'].includes(verdict)) return styles.dotWarning;
  if (['FAIL', 'FAILED', 'ERROR'].includes(verdict)) return styles.dotDanger;
  return styles.dotNeutral;
};

const truncateMiddle = (value?: string | null): string => {
  if (!value) return emptyText;
  return value.length > 18 ? `${value.slice(0, 8)}...${value.slice(-6)}` : value;
};

const useCompareParams = (search: string) => useMemo(() => {
  const params = new URLSearchParams(search);
  const candidateRunId = params.get('rightRunId')
    || params.get('candidateRunId')
    || params.get('right')
    || params.get('runId')
    || '';
  const baselineRunId = params.get('baselineRunId')
    || params.get('leftRunId')
    || params.get('left')
    || undefined;
  return {
    candidateRunId,
    baselineRunId,
    scenarioId: params.get('scenarioId') || undefined,
    packageId: params.get('packageId') || undefined,
    selectedMetric: params.get('selectedMetric') || undefined,
    selectedAssertion: params.get('selectedAssertion') || undefined,
  };
}, [search]);

type MetricFilter = 'all' | 'regressions' | 'improvements' | 'changed';
type MetricView = 'table' | 'compact';

const metricFilterOptions: Array<{ key: MetricFilter; label: string }> = [
  { key: 'all', label: 'Все' },
  { key: 'regressions', label: 'Регрессии' },
  { key: 'improvements', label: 'Улучшения' },
  { key: 'changed', label: 'Изменённые' },
];

const metricMatchesFilter = (row: BaselineComparisonMetricRow, filter: MetricFilter): boolean => {
  if (filter === 'regressions') return row.direction === 'degraded';
  if (filter === 'improvements') return row.direction === 'improved';
  if (filter === 'changed') return row.direction !== 'flat';
  return true;
};

const scoreDisplay = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? '—' : value.toLocaleString('ru-RU', { maximumFractionDigits: 3 })
);

const StateCard: React.FC<{
  icon: React.ReactNode;
  title: string;
  message: string;
  actionLabel?: string;
  onAction?: () => void;
}> = ({ icon, title, message, actionLabel, onAction }) => (
  <div className={styles.stateWrap}>
    <div className={styles.stateCard}>
      <div className={styles.stateIcon}>{icon}</div>
      <h2>{title}</h2>
      <p>{message}</p>
      {actionLabel && onAction && (
        <button type="button" className={styles.secondaryButton} onClick={onAction}>
          {actionLabel}
        </button>
      )}
    </div>
  </div>
);

const ContextStrip: React.FC<{
  items: Array<{ label: string; value?: string | null }>;
}> = ({ items }) => (
  <section className={styles.contextStrip} aria-label="Контекст сравнения">
    {items.map((item) => (
      <div key={item.label} className={styles.contextCell}>
        <span>{item.label}</span>
        <strong title={item.value || emptyText}>{item.value || emptyText}</strong>
      </div>
    ))}
  </section>
);

const RunBlock: React.FC<{
  run?: BaselineComparisonRunSide | null;
  label: string;
  fallback: string;
}> = ({ run, label, fallback }) => (
  <div className={styles.runBlock}>
    <div className={styles.runTitleRow}>
      <span className={`${styles.statusDot} ${runStatusClass(run)}`} />
      <span className={styles.runRole}>{label}</span>
    </div>
    {run ? (
      <>
        <div className={styles.runLink}>Запуск #{shortId(run.runId)}</div>
        <div className={styles.runMeta}>
          <span>{formatDate(run.startedAt)}</span>
          <span className={styles.envPill}>{run.environment || emptyText}</span>
          <span>{run.ownerName || emptyText}</span>
        </div>
      </>
    ) : (
      <div className={styles.runEmpty}>{fallback}</div>
    )}
  </div>
);

const MetricTable: React.FC<{
  rows: BaselineComparisonMetricRow[];
  filter: MetricFilter;
  view: MetricView;
  selectedMetricKey?: string | null;
  onFilterChange: (filter: MetricFilter) => void;
  onViewChange: (view: MetricView) => void;
  onSelectMetric: (metricKey: string) => void;
}> = ({
  rows,
  filter,
  view,
  selectedMetricKey,
  onFilterChange,
  onViewChange,
  onSelectMetric,
}) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Сводка метрик</h2>
      <div className={styles.metricToolbar}>
        <div className={styles.filterGroup} aria-label="Фильтр метрик">
          {metricFilterOptions.map((option) => (
            <button
              key={option.key}
              type="button"
              className={filter === option.key ? styles.segmentActive : ''}
              onClick={() => onFilterChange(option.key)}
            >
              {option.label}
            </button>
          ))}
        </div>
        <div className={styles.viewSwitch} aria-label="Вид таблицы">
          <button type="button" className={view === 'table' ? styles.viewSwitchActive : ''} onClick={() => onViewChange('table')}>
            Таблица
          </button>
          <button type="button" className={view === 'compact' ? styles.viewSwitchActive : ''} onClick={() => onViewChange('compact')}>
            Компактно
          </button>
        </div>
      </div>
    </div>
    {view === 'compact' ? (
      <div className={styles.metricCards}>
        {rows.length === 0 && <div className={styles.emptyInline}>По выбранному фильтру метрик нет</div>}
        {rows.map((row) => (
          <button
            key={row.key}
            type="button"
            className={`${styles.metricCard} ${selectedMetricKey === row.key ? styles.metricCardActive : ''}`}
            onClick={() => onSelectMetric(row.key)}
          >
            <span>{row.label}</span>
            <strong className={severityClass(row.severity)}>{row.absoluteDeltaDisplay || row.percentDeltaDisplay || '—'}</strong>
            <small>{directionLabel(row.direction)} · {row.significanceLabel || emptyText}</small>
          </button>
        ))}
      </div>
    ) : (
      <div className={styles.tableWrap}>
        <table className={styles.metricTable}>
          <thead>
            <tr>
              <th>Метрика</th>
              <th>Кандидат</th>
              <th>Эталон</th>
              <th>Дельта</th>
              <th>Дельта, %</th>
              <th>95% ДИ</th>
              <th>Стат. значимость</th>
              <th>Тренд</th>
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 && (
              <tr>
                <td colSpan={8} className={styles.emptyTableCell}>По выбранному фильтру метрик нет</td>
              </tr>
            )}
            {rows.map((row) => (
              <tr
                key={row.key}
                className={selectedMetricKey === row.key ? styles.metricRowSelected : ''}
                onClick={() => onSelectMetric(row.key)}
              >
                <td>
                  <button type="button" className={styles.metricNameButton} onClick={() => onSelectMetric(row.key)}>
                    {row.label}
                  </button>
                </td>
                <td>{row.candidate.display}</td>
                <td>{row.baseline.display}</td>
                <td className={severityClass(row.severity)}>{row.absoluteDeltaDisplay || '-'}</td>
                <td className={severityClass(row.severity)}>{row.percentDeltaDisplay || '-'}</td>
                <td>{row.confidenceInterval || emptyText}</td>
                <td>{row.pValue == null ? row.significanceLabel || emptyText : `p = ${row.pValue.toFixed(3)}`}</td>
                <td>
                  <span className={`${styles.trendBadge} ${severityClass(row.severity)}`}>
                    {row.trend === 'up' ? '↑' : row.trend === 'down' ? '↓' : '–'}
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    )}
    <div className={styles.legendRow}>
      <span><i className={styles.legendSuccess} />Улучшение</span>
      <span><i className={styles.legendDanger} />Регрессия</span>
      <span><i className={styles.legendWarning} />Погранично</span>
      <span><i className={styles.legendNeutral} />Без изменений</span>
    </div>
  </section>
);

const RecommendationRail: React.FC<{
  tone: string;
  title: string;
  message: string;
  reasons: string[];
  confidenceLevel?: string | null;
  confidenceScore?: number | null;
  primaryLabel: string;
  primaryEnabled: boolean;
  promotePending: boolean;
  onPromote: () => void;
  onReject: () => void;
  onRerun: () => void;
}> = ({
  tone,
  title,
  message,
  reasons,
  confidenceLevel,
  confidenceScore,
  primaryLabel,
  primaryEnabled,
  promotePending,
  onPromote,
  onReject,
  onRerun,
}) => (
  <section className={`${styles.panel} ${styles.recommendationPanel} ${severityClass(tone)}`}>
    <div className={styles.recommendationBox}>
      <div className={styles.recommendationTitle}>
        <ShieldCheck size={18} />
        <h2>{title}</h2>
      </div>
      <p>{message}</p>
      {reasons.length > 0 && (
        <ul className={styles.reasonList}>
          {reasons.slice(0, 3).map((reason) => <li key={reason}>{reason}</li>)}
        </ul>
      )}
      <div className={styles.confidenceBox}>
        <span>Уверенность рекомендации</span>
        <strong>{confidenceLevel || emptyText}</strong>
        <i style={{ width: `${Math.max(4, Math.min(100, (confidenceScore || 0) * 100))}%` }} />
        <small>{confidenceScore == null ? emptyText : `${Math.round(confidenceScore * 100)}%`}</small>
      </div>
    </div>
    <div className={styles.railActions}>
      <button
        type="button"
        className={styles.primaryButton}
        disabled={!primaryEnabled || promotePending}
        onClick={onPromote}
      >
        <CheckCircle2 size={16} />
        {promotePending ? 'Сохраняем' : primaryLabel}
      </button>
      <button type="button" className={styles.dangerButton} onClick={onReject}>
        <XCircle size={16} />
        Отклонить
      </button>
      <button type="button" className={styles.secondaryButton} onClick={onRerun}>
        <RefreshCcw size={16} />
        Запустить повторно
      </button>
    </div>
  </section>
);

const DetailsPanel: React.FC<{
  details: {
    candidateSampleSize: number;
    baselineSampleSize: number;
    matchedCount: number;
    unmatchedCount: number;
    method: string;
    multiplicityCorrection: string;
    unitOfAnalysis: string;
    stratification: string;
  };
}> = ({ details }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Детали сравнения</h2>
    </div>
    <div className={styles.detailList}>
      <div><span>Размер кандидата</span><strong>{details.candidateSampleSize}</strong></div>
      <div><span>Размер эталона</span><strong>{details.baselineSampleSize}</strong></div>
      <div><span>Успешно сопоставлено</span><strong>{details.matchedCount}</strong></div>
      <div><span>Не сопоставлено</span><strong>{details.unmatchedCount}</strong></div>
      <div><span>Метод</span><strong>{details.method}</strong></div>
      <div><span>Поправка</span><strong>{details.multiplicityCorrection}</strong></div>
      <div><span>Единица анализа</span><strong>{details.unitOfAnalysis}</strong></div>
      <div><span>Стратификация</span><strong>{details.stratification}</strong></div>
    </div>
  </section>
);

const ResponsePreview: React.FC<{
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

const AssertionsPanel: React.FC<{ assertions: BaselineComparisonAssertionTransition[] }> = ({ assertions }) => (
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

const FailedMetricsPanel: React.FC<{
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

const DistributionPanel: React.FC<{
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
              <span className={styles.candidateBar} style={{ height: `${Math.max(4, candidateValue * 54)}px` }} />
              <span className={styles.baselineBar} style={{ height: `${Math.max(4, baselineValue * 54)}px` }} />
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

const MetricDrillDownPanel: React.FC<{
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

const CaseComparisonPanel: React.FC<{ cases: BaselineComparisonCaseComparison[] }> = ({ cases }) => (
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

const FreshnessPanel: React.FC<{ freshness: BaselineComparisonFreshness }> = ({ freshness }) => (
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

const AuditTrailPanel: React.FC<{
  events: Array<{ action: string; actor: string; createdAt?: string | null; summary: string }>;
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

export const AIAgentTestingComparePage: React.FC = () => {
  const { navigate, search } = useRouter();
  const params = useCompareParams(search);
  const queryClient = useQueryClient();
  const [localNotice, setLocalNotice] = useState<string | null>(null);
  const [metricFilter, setMetricFilter] = useState<MetricFilter>('all');
  const [metricView, setMetricView] = useState<MetricView>('table');
  const [selectedMetricKey, setSelectedMetricKey] = useState<string | null>(params.selectedMetric || 'overall_score');

  const comparisonQuery = useQuery({
    queryKey: ['ai-agent-testing', 'baseline-comparison', params],
    queryFn: () => getAIAgentTestingBaselineComparison(params.candidateRunId, {
      baselineRunId: params.baselineRunId,
      scenarioId: params.scenarioId,
      packageId: params.packageId,
      selectedMetric: params.selectedMetric,
      selectedAssertion: params.selectedAssertion,
    }),
    enabled: Boolean(params.candidateRunId),
  });

  const promoteMutation = useMutation({
    mutationFn: () => promoteAIAgentTestingCandidateBaseline(params.candidateRunId),
    onSuccess: () => {
      setLocalNotice('Кандидат сохранен как новый эталон.');
      void queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'baseline-comparison'] });
      navigate(getRunDetailPath(params.candidateRunId));
    },
  });

  const rerunMutation = useMutation({
    mutationFn: (runId: string) => rerunAIAgentTestingRun(runId),
    onSuccess: (run) => {
      navigate(getRunDiagnosticsPath(run.runId));
    },
  });

  if (!params.candidateRunId) {
    return (
      <main className={styles.page}>
        <StateCard
          icon={<TriangleAlert size={22} />}
          title="Не выбран запуск-кандидат"
          message="Для сравнения нужен ID запуска-кандидата в параметре rightRunId, candidateRunId, right или runId."
          actionLabel="Открыть обзор"
          onAction={() => navigate('/ai-agent-testing')}
        />
      </main>
    );
  }

  if (comparisonQuery.isLoading) {
    return (
      <main className={styles.page}>
        <StateCard
          icon={<GitCompare size={22} />}
          title="Собираем сравнение"
          message="Загружаем кандидата, эталон, метрики, проверки, историю итогового балла и рекомендацию."
        />
      </main>
    );
  }

  if (comparisonQuery.isError || !comparisonQuery.data) {
    return (
      <main className={styles.page}>
        <StateCard
          icon={<TriangleAlert size={22} />}
          title="Сравнение недоступно"
          message="Проверьте идентификаторы прогонов или повторите запрос."
          actionLabel="Повторить"
          onAction={() => comparisonQuery.refetch()}
        />
      </main>
    );
  }

  const data = comparisonQuery.data;
  const candidate = data.runs.candidate;
  const baseline = data.runs.baseline;
  const promoteAction = actionByCode(data.actions, 'promote');
  const inspectorAction = actionByCode(data.actions, 'open_inspector');
  const diagnosticsAction = actionByCode(data.actions, 'open_diagnostics');
  const noBaseline = !data.pageState.baselineFound;
  const baselinePrimaryEnabled = noBaseline
    ? data.recommendation.primaryActionEnabled
    : Boolean(promoteAction?.enabled && data.recommendation.primaryActionEnabled);
  const metricDrillDown = data.metricDrillDown ?? [];
  const caseComparisons = data.caseComparisons ?? [];
  const baselineFreshness = data.baselineFreshness ?? {
    status: noBaseline ? 'missing' : 'review_required',
    label: noBaseline ? 'Эталон не задан' : 'Требует пересмотра',
    message: noBaseline
      ? 'Для сценария нет активного эталона.'
      : 'Backend не вернул данные о свежести эталона.',
    ageDays: 0,
    promptChanged: false,
    modelChanged: false,
    datasetChanged: false,
    reasons: ['Данные свежести отсутствуют в ответе API'],
  };
  const auditTrail = data.auditTrail ?? [];
  const responseDiffSegments = data.responsePreview.diffSegments ?? [];
  const filteredMetrics = data.metrics.filter((row) => metricMatchesFilter(row, metricFilter));
  const activeMetricKey = selectedMetricKey
    || metricDrillDown[0]?.metricKey
    || data.metrics[0]?.key
    || null;
  const selectedDrillDown = metricDrillDown.find((item) => item.metricKey === activeMetricKey)
    || metricDrillDown[0]
    || null;

  const contextItems = [
    { label: 'Сценарий', value: data.context.scenarioName },
    { label: 'Агент', value: data.context.agentTitle || data.context.agentName },
    { label: 'Модель', value: data.context.modelName },
    { label: 'Версия промпта', value: data.context.promptVersion },
    { label: 'Набор данных', value: data.context.datasetName },
    { label: 'Окружение', value: data.context.environment },
    { label: 'Владелец', value: data.context.ownerName },
    { label: 'Команда', value: data.context.teamName },
  ];

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleStack}>
            <nav className={styles.breadcrumbs} aria-label="Навигация">
              {data.breadcrumbs.map((crumb) => (
                <button
                  key={crumb.label}
                  type="button"
                  disabled={crumb.current || !crumb.path}
                  onClick={() => crumb.path && navigate(crumb.path)}
                >
                  {crumb.label}
                </button>
              ))}
            </nav>
            <div className={styles.titleRow}>
              <button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing')}>
                <ArrowLeft size={17} />
              </button>
              <h1>Сравнение с эталоном</h1>
            </div>
          </div>
          <div className={styles.headerActions}>
            <button
              type="button"
              className={styles.secondaryButton}
              disabled={!inspectorAction?.path}
              onClick={() => inspectorAction?.path && navigate(inspectorAction.path)}
            >
              <ExternalLink size={16} />
              Открыть инспектор
            </button>
            <button
              type="button"
              className={styles.secondaryButton}
              disabled={!diagnosticsAction?.path}
              onClick={() => diagnosticsAction?.path && navigate(diagnosticsAction.path)}
            >
              <Activity size={16} />
              Открыть диагностику
            </button>
            <button
              type="button"
              className={styles.primaryButton}
              disabled={rerunMutation.isPending}
              onClick={() => rerunMutation.mutate(candidate.runId)}
            >
              <Play size={16} />
              {rerunMutation.isPending ? 'Запускаем' : 'Запустить повторно'}
            </button>
          </div>
        </header>

        <div className={styles.tabs} role="tablist" aria-label="Разделы сравнения">
          {data.tabs.map((tab) => (
            <button key={tab.key} type="button" className={tab.active ? styles.tabActive : ''} disabled={!tab.enabled}>
              {tab.label}
            </button>
          ))}
        </div>

        <ContextStrip items={contextItems} />

        <section className={styles.runStrip} aria-label="Сравниваемые запуски">
          <RunBlock run={candidate} label="Текущий запуск (кандидат)" fallback="Кандидат не найден" />
          <div className={styles.vsCircle}>↔</div>
          <RunBlock run={baseline} label="Эталон" fallback={noBaseline ? 'Активный эталон не настроен' : 'Эталон не найден'} />
          <div className={styles.statCell}>
            <span>Метод сравнения</span>
            <strong>{data.details.method}</strong>
            <small>{data.details.unitOfAnalysis}</small>
          </div>
          <div className={styles.statCell}>
            <span>95% ДИ</span>
            <strong>{data.metrics[0]?.confidenceInterval || emptyText}</strong>
            <small>для итогового балла</small>
          </div>
          <div className={styles.statCell}>
            <span>Стат. значимость</span>
            <strong>{data.metrics[0]?.significanceLabel || emptyText}</strong>
            <small>{data.metrics[0]?.pValue == null ? emptyText : `p = ${data.metrics[0].pValue.toFixed(3)}`}</small>
          </div>
        </section>

        {(localNotice || data.pageState.warnings.length > 0) && (
          <div className={localNotice ? styles.successNotice : styles.warningNotice}>
            {localNotice || data.pageState.warnings.join(' · ')}
          </div>
        )}

        {noBaseline && !localNotice ? (
          <div className={`${styles.warningNotice} ${styles.baselineNotice}`}>
            <span>Для этого сценария еще нет эталона. Если кандидат корректен, завершите маршрут принятием первого эталона.</span>
            <button
              type="button"
              className={styles.primaryButton}
              disabled={!baselinePrimaryEnabled || promoteMutation.isPending}
              onClick={() => promoteMutation.mutate()}
            >
              <ShieldCheck size={16} />
              {promoteMutation.isPending ? 'Сохраняем' : 'Принять как первый эталон'}
            </button>
          </div>
        ) : null}

        <section className={styles.mainGrid}>
          <div className={styles.leftColumn}>
            <MetricTable
              rows={filteredMetrics}
              filter={metricFilter}
              view={metricView}
              selectedMetricKey={activeMetricKey}
              onFilterChange={setMetricFilter}
              onViewChange={setMetricView}
              onSelectMetric={setSelectedMetricKey}
            />
            <MetricDrillDownPanel drillDown={selectedDrillDown} />
            <CaseComparisonPanel cases={caseComparisons} />
          </div>
          <aside className={styles.rightRail}>
            <RecommendationRail
              tone={data.recommendation.tone}
              title={data.recommendation.title}
              message={data.recommendation.message}
              reasons={data.recommendation.reasons}
              confidenceLevel={data.recommendation.confidenceLevel}
              confidenceScore={data.recommendation.confidenceScore}
              primaryLabel={data.recommendation.primaryActionLabel}
              primaryEnabled={baselinePrimaryEnabled}
              promotePending={promoteMutation.isPending}
              onPromote={() => promoteMutation.mutate()}
              onReject={() => setLocalNotice('Кандидат отклонен в текущей сессии сравнения.')}
              onRerun={() => rerunMutation.mutate(candidate.runId)}
            />
            <DetailsPanel details={data.details} />
            <FreshnessPanel freshness={baselineFreshness} />
            <AuditTrailPanel events={auditTrail} />
          </aside>
        </section>

        <section className={styles.lowerGrid}>
          <ResponsePreview
            candidateAnswer={data.responsePreview.candidateAnswer}
            baselineAnswer={data.responsePreview.baselineAnswer}
            requestId={data.responsePreview.requestId}
            differenceCount={data.responsePreview.differenceCount}
            diffSegments={responseDiffSegments}
          />
          <AssertionsPanel assertions={data.assertions} />
          <div className={styles.rightLowerStack}>
            <FailedMetricsPanel failedMetrics={data.failedMetrics} />
            <section className={styles.panel}>
              <DistributionPanel candidate={data.scoreDistribution.candidate} baseline={data.scoreDistribution.baseline} />
            </section>
          </div>
        </section>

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
                  className={point.candidate ? styles.sparkCandidate : point.baseline ? styles.sparkBaseline : ''}
                  style={{ height: `${Math.max(6, Math.min(44, point.score || 0) / 2)}px` }}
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

        <div className={styles.mobileSummary} aria-hidden="true">
          <Clock3 size={14} /> {formatLatency(candidate.latencySeconds)}
          <DollarSign size={14} /> {formatCost(candidate.estimatedCostUsd)}
          <ShieldCheck size={14} /> {verdictLabel(candidate.verdict)}
        </div>
      </div>
    </main>
  );
};
