import React, { useMemo, useState } from 'react';
import { FilterBar } from '../components/molecules/FilterBar';
import { AgentEvaluationWorkspace } from '../components/organisms/AgentEvaluationWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useAgentMetricsDashboard, useEvaluationModels } from '../hooks/useAgentOpsGovernanceQueries';
import styles from '../styles/AgentOpsGovernance.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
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

const optionalUuid = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed && UUID_PATTERN.test(trimmed) ? trimmed : undefined;
};

export const AgentEvaluationPage: React.FC = () => {
  const [projectId, setProjectId] = useState('');
  const [modelVersionId, setModelVersionId] = useState('');
  const [agentName, setAgentName] = useState('');
  const [verdict, setVerdict] = useState('');
  const [agentLevel, setAgentLevel] = useState('');
  const [offset, setOffset] = useState(0);
  const [limit, setLimit] = useState(50);
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 7);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));
  const effectiveProjectId = optionalUuid(projectId);
  const isProjectIdValid = !projectId.trim() || Boolean(effectiveProjectId);
  const dateRangeValid = isDateRangeValid(startDate, endDate);
  const modelsQuery = useEvaluationModels(effectiveProjectId);

  const dashboardParams = useMemo(
    () => {
      const periodCompare = dateRangeValid ? previousRange(startDate, endDate) : {};
      return {
        projectId: effectiveProjectId,
        modelVersionId,
        start: dateRangeValid ? startOfDayIso(startDate) : undefined,
        end: dateRangeValid ? endOfDayIso(endDate) : undefined,
        compareStart: periodCompare.compareStart,
        compareEnd: periodCompare.compareEnd,
        verdict,
        agentLevel,
        agentName,
        offset,
        limit,
      };
    },
    [agentLevel, agentName, dateRangeValid, effectiveProjectId, endDate, limit, modelVersionId, offset, startDate, verdict]
  );
  const dashboardQuery = useAgentMetricsDashboard(dashboardParams);

  return (
    <AgentOpsGovernanceTemplate
      title="Метрики агентов"
      subtitle="Сводка производительности, качества, рисков и действий по AI-агентам."
    >
      <FilterBar isRefreshing={dashboardQuery.isFetching} onRefresh={() => void dashboardQuery.refetch()}>
        <label className={styles.filterControl}>
          UUID проекта
          <input
            className={`${styles.input} ${isProjectIdValid ? '' : styles.inputInvalid}`}
            value={projectId}
            onChange={(event) => {
              setProjectId(event.target.value);
              setOffset(0);
            }}
            placeholder="опционально"
          />
          {!isProjectIdValid ? <span className={styles.fieldHintError}>Введите корректный UUID проекта</span> : null}
        </label>
        <label className={styles.filterControl}>
          Модель
          <select
            className={styles.select}
            value={modelVersionId}
            onChange={(event) => {
              setModelVersionId(event.target.value);
              setOffset(0);
            }}
          >
            <option value="">Все модели</option>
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
            onChange={(event) => {
              setAgentName(event.target.value);
              setOffset(0);
            }}
            placeholder="agent-name"
          />
        </label>
        <label className={styles.filterControl}>
          Начало
          <input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={startDate}
            onChange={(event) => {
              setStartDate(event.target.value);
              setOffset(0);
            }}
            aria-invalid={!dateRangeValid}
          />
        </label>
        <label className={styles.filterControl}>
          Конец
          <input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={endDate}
            onChange={(event) => {
              setEndDate(event.target.value);
              setOffset(0);
            }}
            aria-invalid={!dateRangeValid}
          />
          {!dateRangeValid ? <span className={styles.fieldHintError}>Дата окончания должна быть не раньше даты начала</span> : null}
        </label>
        <label className={styles.filterControl}>
          Вердикт
          <select className={styles.select} value={verdict} onChange={(event) => { setVerdict(event.target.value); setOffset(0); }}>
            <option value="">Все</option>
            <option value="pass">Пройдено</option>
            <option value="warn">Предупреждение</option>
            <option value="fail">Провалено</option>
            <option value="blocked">Заблокировано</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Уровень
          <select className={styles.select} value={agentLevel} onChange={(event) => { setAgentLevel(event.target.value); setOffset(0); }}>
            <option value="">Все</option>
            <option value="L6">L6</option>
            <option value="L5">L5</option>
            <option value="L4">L4</option>
            <option value="L3">L3</option>
            <option value="L2">L2</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Лимит
          <input
            className={styles.input}
            type="number"
            min={1}
            max={200}
            value={limit}
            onChange={(event) => {
              const nextLimit = Number(event.target.value);
              setLimit(Number.isFinite(nextLimit) ? Math.min(200, Math.max(1, nextLimit)) : 50);
              setOffset(0);
            }}
          />
        </label>
      </FilterBar>

      <AgentEvaluationWorkspace
        dashboard={dashboardQuery.data}
        isLoading={dashboardQuery.isLoading}
        errorMessage={!dateRangeValid ? 'Дата окончания должна быть не раньше даты начала' : dashboardQuery.error instanceof Error ? dashboardQuery.error.message : null}
        onPageChange={setOffset}
      />
    </AgentOpsGovernanceTemplate>
  );
};
