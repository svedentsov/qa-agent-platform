import React from 'react';
import { Button } from '../../../components';
import { cspClassName } from '../../../security/cspDynamicStyles';
import {
  CheckCircle2,
  RefreshCcw,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import type {
  AIAgentTestingBaselineComparison,
  BaselineComparisonMetricRow,
  BaselineComparisonRunSide,
} from '../types';
import styles from '../AIAgentTestingComparePage.module.css';
import {
  directionLabel,
  emptyText,
  formatDate,
  runStatusClass,
  severityClass,
  shortId,
} from './comparePageFormatters';
import {
  metricFilterOptions,
  type MetricFilter,
  type MetricView,
} from './comparePageState';

export const StateCard: React.FC<{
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
        <Button type="button" className={styles.secondaryButton} onClick={onAction}>
          {actionLabel}
        </Button>
      )}
    </div>
  </div>
);

export const ContextStrip: React.FC<{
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

export const CompareRunStrip: React.FC<{
  candidate: BaselineComparisonRunSide;
  baseline?: BaselineComparisonRunSide | null;
  noBaseline: boolean;
  details: AIAgentTestingBaselineComparison['details'];
  firstMetric?: BaselineComparisonMetricRow;
}> = ({ candidate, baseline, noBaseline, details, firstMetric }) => (
  <section className={styles.runStrip} aria-label="Сравниваемые запуски">
    <RunBlock run={candidate} label="Текущий запуск (кандидат)" fallback="Кандидат не найден" />
    <div className={styles.vsCircle}>↔</div>
    <RunBlock run={baseline} label="Эталон" fallback={noBaseline ? 'Активный эталон не настроен' : 'Эталон не найден'} />
    <div className={styles.statCell}>
      <span>Метод сравнения</span>
      <strong>{details.method}</strong>
      <small>{details.unitOfAnalysis}</small>
    </div>
    <div className={styles.statCell}>
      <span>95% ДИ</span>
      <strong>{firstMetric?.confidenceInterval || emptyText}</strong>
      <small>для итогового балла</small>
    </div>
    <div className={styles.statCell}>
      <span>Стат. значимость</span>
      <strong>{firstMetric?.significanceLabel || emptyText}</strong>
      <small>{firstMetric?.pValue == null ? emptyText : `p = ${firstMetric.pValue.toFixed(3)}`}</small>
    </div>
  </section>
);

export const MetricTable: React.FC<{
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
            <Button
              key={option.key}
              type="button"
              className={filter === option.key ? styles.segmentActive : ''}
              onClick={() => onFilterChange(option.key)}
            >
              {option.label}
            </Button>
          ))}
        </div>
        <div className={styles.viewSwitch} aria-label="Вид таблицы">
          <Button type="button" className={view === 'table' ? styles.viewSwitchActive : ''} onClick={() => onViewChange('table')}>
            Таблица
          </Button>
          <Button type="button" className={view === 'compact' ? styles.viewSwitchActive : ''} onClick={() => onViewChange('compact')}>
            Компактно
          </Button>
        </div>
      </div>
    </div>
    {view === 'compact' ? (
      <div className={styles.metricCards}>
        {rows.length === 0 && <div className={styles.emptyInline}>По выбранному фильтру метрик нет</div>}
        {rows.map((row) => (
          <Button
            key={row.key}
            type="button"
            className={`${styles.metricCard} ${selectedMetricKey === row.key ? styles.metricCardActive : ''}`}
            onClick={() => onSelectMetric(row.key)}
          >
            <span>{row.label}</span>
            <strong className={severityClass(row.severity)}>{row.absoluteDeltaDisplay || row.percentDeltaDisplay || '—'}</strong>
            <small>{directionLabel(row.direction)} · {row.significanceLabel || emptyText}</small>
          </Button>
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
                  <Button type="button" className={styles.metricNameButton} onClick={() => onSelectMetric(row.key)}>
                    {row.label}
                  </Button>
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

export const RecommendationRail: React.FC<{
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
        <i className={cspClassName({ width: `${Math.max(4, Math.min(100, (confidenceScore || 0) * 100))}%` })} />
        <small>{confidenceScore == null ? emptyText : `${Math.round(confidenceScore * 100)}%`}</small>
      </div>
    </div>
    <div className={styles.railActions}>
      <Button
        type="button"
        className={styles.primaryButton}
        disabled={!primaryEnabled || promotePending}
        onClick={onPromote}
      >
        <CheckCircle2 size={16} />
        {promotePending ? 'Сохраняем' : primaryLabel}
      </Button>
      <Button type="button" className={styles.dangerButton} onClick={onReject}>
        <XCircle size={16} />
        Отклонить
      </Button>
      <Button type="button" className={styles.secondaryButton} onClick={onRerun}>
        <RefreshCcw size={16} />
        Запустить повторно
      </Button>
    </div>
  </section>
);

export const DetailsPanel: React.FC<{
  details: AIAgentTestingBaselineComparison['details'];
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
