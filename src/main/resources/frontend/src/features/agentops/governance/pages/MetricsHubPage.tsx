import React, { useMemo, useState } from 'react';
import { FilterBar } from '../components/molecules/FilterBar';
import { MetricsHubDashboard } from '../components/organisms/MetricsHubDashboard';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useEvaluationModels, useMetricsHub } from '../hooks/useAgentOpsGovernanceQueries';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const isDateRangeValid = (startDate: string, endDate: string): boolean => !startDate || !endDate || startDate <= endDate;
const previousRange = (startDate: string, endDate: string): { compareStart?: string; compareEnd?: string } => {
  if (!startDate || !endDate || !isDateRangeValid(startDate, endDate)) {
    return {};
  }
  const start = new Date(`${startDate}T00:00:00.000Z`);
  const end = new Date(`${endDate}T23:59:59.999Z`);
  const rangeMs = Math.max(24 * 60 * 60 * 1000, end.getTime() - start.getTime());
  const compareEnd = new Date(start.getTime() - 1);
  const compareStart = new Date(compareEnd.getTime() - rangeMs);
  return { compareStart: compareStart.toISOString(), compareEnd: compareEnd.toISOString() };
};

export const MetricsHubPage: React.FC = () => {
  const { navigate } = useRouter();
  const [agentName, setAgentName] = useState('');
  const [modelVersionId, setModelVersionId] = useState('');
  const [compareMode, setCompareMode] = useState<'period' | 'model' | 'none'>('period');
  const [compareModelVersionId, setCompareModelVersionId] = useState('');
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 7);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));
  const dateRangeValid = isDateRangeValid(startDate, endDate);

  const query = useMemo(
    () => {
      const periodCompare = compareMode === 'period' && dateRangeValid ? previousRange(startDate, endDate) : {};
      return {
        agentName,
        modelVersionId,
        start: dateRangeValid ? startOfDayIso(startDate) : undefined,
        end: dateRangeValid ? endOfDayIso(endDate) : undefined,
        compareStart: periodCompare.compareStart,
        compareEnd: periodCompare.compareEnd,
        compareModelVersionId: compareMode === 'model' ? compareModelVersionId : undefined,
        useCache: true,
      };
    },
    [agentName, compareMode, compareModelVersionId, dateRangeValid, modelVersionId, startDate, endDate]
  );

  const modelsQuery = useEvaluationModels();
  const dashboardQuery = useMetricsHub(query);

  return (
    <AgentOpsGovernanceTemplate
      title="Центр метрик"
      subtitle="Единый центр метрик оценки, жестких правил, вкладов и рекомендаций по ИИ-агентам."
    >
      <FilterBar isRefreshing={dashboardQuery.isFetching} onRefresh={() => void dashboardQuery.refetch()}>
        <label className={styles.filterControl}>
          Модель
          <select className={styles.select} value={modelVersionId} onChange={(event) => setModelVersionId(event.target.value)}>
            <option value="">Авто / опубликованная</option>
            {(modelsQuery.data ?? [])
              .filter((model) => model.publishedVersionId || model.draftVersionId)
              .map((model) => (
                <option key={model.id} value={model.publishedVersionId ?? model.draftVersionId ?? ''}>
                  {model.name}
                </option>
              ))}
          </select>
        </label>
        <label className={styles.filterControl}>
          Агент
          <input
            className={styles.input}
            value={agentName}
            onChange={(event) => setAgentName(event.target.value)}
            placeholder="support-agent"
          />
        </label>
        <label className={styles.filterControl}>
          Начало
          <input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={startDate}
            onChange={(event) => setStartDate(event.target.value)}
            aria-invalid={!dateRangeValid}
          />
        </label>
        <label className={styles.filterControl}>
          Конец
          <input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={endDate}
            onChange={(event) => setEndDate(event.target.value)}
            aria-invalid={!dateRangeValid}
          />
          {!dateRangeValid ? <span className={styles.fieldHintError}>Дата окончания должна быть не раньше даты начала</span> : null}
        </label>
        <label className={styles.filterControl}>
          Сравнение
          <select className={styles.select} value={compareMode} onChange={(event) => setCompareMode(event.target.value as typeof compareMode)}>
            <option value="period">Предыдущий период</option>
            <option value="model">Версия модели</option>
            <option value="none">Без сравнения</option>
          </select>
        </label>
        {compareMode === 'model' ? (
          <label className={styles.filterControl}>
            Бейзлайн
            <select
              className={styles.select}
              value={compareModelVersionId}
              onChange={(event) => setCompareModelVersionId(event.target.value)}
            >
              <option value="">Выберите версию</option>
              {(modelsQuery.data ?? [])
                .filter((model) => model.publishedVersionId || model.draftVersionId)
                .map((model) => (
                  <option key={model.id} value={model.publishedVersionId ?? model.draftVersionId ?? ''}>
                    {model.name}
                  </option>
                ))}
            </select>
          </label>
        ) : null}
      </FilterBar>

      <MetricsHubDashboard
        dashboard={dashboardQuery.data}
        isLoading={dashboardQuery.isLoading}
        errorMessage={!dateRangeValid ? 'Дата окончания должна быть не раньше даты начала' : dashboardQuery.error instanceof Error ? dashboardQuery.error.message : null}
        onOpenMetricRiskDashboard={(metricCode) => navigate(`/agentops/metrics/${encodeURIComponent(metricCode)}/risk-dashboard`)}
      />
    </AgentOpsGovernanceTemplate>
  );
};
