import React from 'react';
import { Button } from '@fluentui/react-components';
import { AlertTriangle, ArrowUpRight, Clock3, Database } from 'lucide-react';
import { SectionPanel } from '../molecules/SectionPanel';
import { StatusPill } from '../atoms/StatusPill';
import type { MetricRiskDashboardResponse } from '../../types';
import styles from '../../styles/AgentOpsGovernance.module.css';

type LatestRun = MetricRiskDashboardResponse['latestRuns'][number];

interface MetricRiskNoDataStateProps {
  data: MetricRiskDashboardResponse;
  onOpenInspector: (run: LatestRun) => void;
}

const readText = (value?: string | number | null, fallback = '—'): string => {
  if (value === null || value === undefined) {
    return fallback;
  }
  const text = String(value).trim();
  return text || fallback;
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '—';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const collectionReasonLabel = (reason?: string | null): string => {
  const normalized = reason?.trim().toLowerCase() ?? '';
  if (normalized === 'metric formula operands are missing or the expression is unsupported') {
    return 'Не хватает операндов формулы или выражение пока не поддерживается.';
  }
  if (normalized === 'metric value could not be derived from provided signals') {
    return 'Из сохранённых сигналов не удалось вывести числовое значение.';
  }
  return readText(reason, 'Причина отсутствия значения не указана.');
};

const issueKey = (reason?: string | null, index = 0): string => `${reason ?? 'unknown'}-${index}`;

const attemptNoun = (count: number): string => {
  const lastTwoDigits = Math.abs(count) % 100;
  if (lastTwoDigits >= 11 && lastTwoDigits <= 14) {
    return 'попыток';
  }
  const lastDigit = lastTwoDigits % 10;
  if (lastDigit === 1) {
    return 'попытка';
  }
  if (lastDigit >= 2 && lastDigit <= 4) {
    return 'попытки';
  }
  return 'попыток';
};

export const MetricRiskNoDataState: React.FC<MetricRiskNoDataStateProps> = ({ data, onOpenInspector }) => {
  const currentAttempts = data.dataQuality?.currentAttempts
    ?? data.pageMeta?.totalMetricAttempts
    ?? data.latestRuns.length;
  const currentSamples = data.dataQuality?.currentSamples
    ?? data.pageMeta?.totalMetricResults
    ?? 0;
  const missingValues = data.dataQuality?.missingCurrentValues
    ?? Math.max(0, currentAttempts - currentSamples);
  const sourceSignalCount = data.dataQuality?.sourceSignalCount ?? data.sourceSignals.length;
  const collectionIssues = data.dataQuality?.collectionIssues ?? [];
  const latestAttemptAt = data.dataQuality?.latestAttemptAt
    ?? data.latestRuns[0]?.calculatedAt
    ?? data.latestRuns[0]?.startedAt;

  return (
    <div className={styles.metricRiskNoDataLayout} data-testid="metric-risk-no-data">
      <section className={styles.metricRiskNoDataHero} aria-labelledby="metric-risk-no-data-title">
        <span className={styles.metricRiskNoDataIcon}><AlertTriangle size={22} /></span>
        <div>
          <div className={styles.metricRiskNoDataStatus}>
            <StatusPill value="no_data" />
            <span>Проверено по сохранённым результатам расчёта</span>
          </div>
          <h2 id="metric-risk-no-data-title">Метрика не рассчитана</h2>
          <p>
            За выбранный период найдено {currentAttempts} {attemptNoun(currentAttempts)} расчёта, но подтверждённых числовых
            значений — {currentSamples}. Проценты, тренды и риск не вычисляются, пока нет фактического значения.
          </p>
          <div className={styles.metricRiskNoDataTimestamp}>
            <Clock3 size={15} />
            Последняя попытка: {formatDateTime(latestAttemptAt)}
          </div>
        </div>
      </section>

      <div className={styles.metricRiskEvidenceStats} aria-label="Покрытие данными">
        <article>
          <span>Попытки расчёта</span>
          <strong data-testid="metric-risk-attempt-count">{currentAttempts}</strong>
          <small>сохранённые записи за период</small>
        </article>
        <article>
          <span>Числовые значения</span>
          <strong data-testid="metric-risk-value-count">{currentSamples}</strong>
          <small>доступны для аналитики</small>
        </article>
        <article>
          <span>Без значения</span>
          <strong data-testid="metric-risk-missing-count">{missingValues}</strong>
          <small>не участвуют в процентах</small>
        </article>
        <article>
          <span>Связанные сигналы</span>
          <strong data-testid="metric-risk-signal-count">{sourceSignalCount}</strong>
          <small>явные связи в реестре</small>
        </article>
      </div>

      <div className={styles.metricRiskNoDataGrid}>
        <SectionPanel title="Почему нет значения" subtitle="Причины из сохранённых результатов расчёта">
          {collectionIssues.length ? (
            <div className={styles.metricRiskCollectionIssues}>
              {collectionIssues.map((issue, index) => (
                <article key={issueKey(issue.reason, index)}>
                  <Database size={17} />
                  <div>
                    <strong>{collectionReasonLabel(issue.reason)}</strong>
                    <span>{issue.count ?? 0} {attemptNoun(issue.count ?? 0)}</span>
                    {issue.reason && collectionReasonLabel(issue.reason) !== issue.reason
                      ? <code>{issue.reason}</code>
                      : null}
                  </div>
                </article>
              ))}
            </div>
          ) : (
            <div className={styles.emptyState}>Для выбранного периода причины не зафиксированы.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Конфигурация расчёта" subtitle="Настройки метрики, а не измеренные значения">
          <div className={styles.metricRiskNoDataConfig}>
            <div>
              <span>Формула</span>
              <strong>{readText(data.metricDetails?.formula)}</strong>
            </div>
            <div>
              <span>Источник по каталогу</span>
              <strong>{readText(data.metricDetails?.signalSource)}</strong>
            </div>
            <div>
              <span>Цель / предупреждение / критично</span>
              <strong>
                {readText(data.thresholds?.formattedTarget)} / {readText(data.thresholds?.formattedWarning)} / {readText(data.thresholds?.formattedCritical)}
              </strong>
            </div>
            <div>
              <span>Контрольный порог</span>
              <strong>{data.hardGate?.enabled ? 'Настроен, но не оценён' : 'Отключён'}</strong>
            </div>
          </div>
        </SectionPanel>
      </div>

      <SectionPanel
        title="Последние попытки расчёта"
        subtitle={`${data.latestRuns.length} из ${currentAttempts} записей за выбранный период`}
      >
        {data.latestRuns.length ? (
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Время</th>
                  <th>Агент</th>
                  <th>Модель</th>
                  <th>Статус</th>
                  <th>Причина</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {data.latestRuns.map((run, index) => (
                  <tr key={`${run.runId ?? run.scorecardId ?? index}`}>
                    <td>{formatDateTime(run.calculatedAt ?? run.startedAt)}</td>
                    <td>{readText(run.agentName)}</td>
                    <td>{readText(run.modelName)}</td>
                    <td><StatusPill value={run.status ?? 'no_data'} /></td>
                    <td>{collectionReasonLabel(run.comment)}</td>
                    <td>
                      {run.runId ? (
                        <Button
                          className={styles.iconButton}
                          type="button"
                          onClick={() => onOpenInspector(run)}
                          title="Открыть источник расчёта"
                          aria-label={`Открыть источник расчёта ${readText(run.agentName)}`}
                        >
                          <ArrowUpRight size={16} />
                        </Button>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className={styles.emptyState}>За выбранный период попыток расчёта не было.</div>
        )}
      </SectionPanel>
    </div>
  );
};
