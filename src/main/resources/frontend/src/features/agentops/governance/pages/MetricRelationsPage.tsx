import React, { useMemo, useState } from 'react';
import { FilterBar } from '../components/molecules/FilterBar';
import { MetricRelationsDashboard } from '../components/organisms/MetricRelationsDashboard';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useEvaluationModels, useMetricRelations } from '../hooks/useAgentOpsGovernanceQueries';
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

export const MetricRelationsPage: React.FC = () => {
  const [agentName, setAgentName] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [modelVersionId, setModelVersionId] = useState('');
  const [domain, setDomain] = useState('all');
  const [relationType, setRelationType] = useState('all');
  const [influenceType, setInfluenceType] = useState('all');
  const [criticalOnly, setCriticalOnly] = useState(false);
  const [selectedSourceMetricCode, setSelectedSourceMetricCode] = useState('');
  const [selectedTargetMetricCode, setSelectedTargetMetricCode] = useState('');
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 7);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));
  const dateRangeValid = isDateRangeValid(startDate, endDate);

  const query = useMemo(
    () => {
      const periodCompare = dateRangeValid ? previousRange(startDate, endDate) : {};
      return {
        agentName,
        agentLevel: agentLevel === 'all' ? undefined : agentLevel,
        modelVersionId,
        domain,
        relationType,
        influenceType,
        criticalOnly,
        start: dateRangeValid ? startOfDayIso(startDate) : undefined,
        end: dateRangeValid ? endOfDayIso(endDate) : undefined,
        compareStart: periodCompare.compareStart,
        compareEnd: periodCompare.compareEnd,
        selectedSourceMetricCode,
        selectedTargetMetricCode,
      };
    },
    [
      agentName,
      agentLevel,
      criticalOnly,
      dateRangeValid,
      domain,
      endDate,
      influenceType,
      modelVersionId,
      relationType,
      selectedSourceMetricCode,
      selectedTargetMetricCode,
      startDate,
    ]
  );

  const modelsQuery = useEvaluationModels();
  const dashboardQuery = useMetricRelations(query);
  const dateRangeError = 'Дата окончания не может быть раньше даты начала';

  return (
    <AgentOpsGovernanceTemplate
      title="Связи метрик"
      subtitle="Граф зависимостей метрик, матрица связей, сигналы конфликтов и рекомендации по правилам."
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
          Уровень
          <select className={styles.select} value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
            <option value="all">Все</option>
            <option value="L2">L2 Инструменты</option>
            <option value="L3">L3 Специалисты</option>
            <option value="L4">L4 Оркестраторы</option>
            <option value="L5">L5 Губернаторы</option>
            <option value="L6">L6 Ядро</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Домен
          <select className={styles.select} value={domain} onChange={(event) => setDomain(event.target.value)}>
            <option value="all">Все</option>
            <option value="answer_quality">Качество ответа</option>
            <option value="rag-quality">Качество RAG</option>
            <option value="safety">Безопасность</option>
            <option value="compliance">Комплаенс</option>
            <option value="reliability">Надежность</option>
            <option value="performance">Производительность</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Тип связи
          <select className={styles.select} value={relationType} onChange={(event) => setRelationType(event.target.value)}>
            <option value="all">Все</option>
            <option value="positive">Положительная</option>
            <option value="negative">Отрицательная</option>
            <option value="neutral">Нейтральная</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Влияние
          <select className={styles.select} value={influenceType} onChange={(event) => setInfluenceType(event.target.value)}>
            <option value="all">Все</option>
            <option value="direct">Прямое</option>
            <option value="indirect">Косвенное</option>
          </select>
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
          Окончание
          <input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={endDate}
            onChange={(event) => setEndDate(event.target.value)}
            aria-invalid={!dateRangeValid}
          />
          {!dateRangeValid ? <span className={styles.fieldHintError}>{dateRangeError}</span> : null}
        </label>
        <label className={`${styles.switchLabel} ${styles.metricRelationsToggle}`}>
          <input
            type="checkbox"
            checked={criticalOnly}
            onChange={(event) => setCriticalOnly(event.target.checked)}
          />
          Только критичные
        </label>
      </FilterBar>

      <MetricRelationsDashboard
        dashboard={dashboardQuery.data}
        isLoading={dashboardQuery.isLoading}
        errorMessage={!dateRangeValid ? dateRangeError : dashboardQuery.error instanceof Error ? dashboardQuery.error.message : null}
        onSelectRelation={(sourceMetricCode, targetMetricCode) => {
          setSelectedSourceMetricCode(sourceMetricCode);
          setSelectedTargetMetricCode(targetMetricCode);
        }}
      />
    </AgentOpsGovernanceTemplate>
  );
};
