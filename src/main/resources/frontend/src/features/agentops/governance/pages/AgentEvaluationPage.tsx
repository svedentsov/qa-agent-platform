import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { Play, RefreshCw } from 'lucide-react';
import { FilterBar } from '../components/molecules/FilterBar';
import { AgentEvaluationWorkspace } from '../components/organisms/AgentEvaluationWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  useAgentMetricsDashboard,
  useEvaluationModels,
  useSupportQuality,
  useStartAgentMetricsEvaluationRuns,
} from '../hooks/useAgentOpsGovernanceQueries';
import { withCreatedBy } from '../utils/currentActor';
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
  const [evaluationModelName, setEvaluationModelName] = useState('');
  const [packageCode, setPackageCode] = useState('');
  const [environment, setEnvironment] = useState('');
  const [verdict, setVerdict] = useState('');
  const [agentLevel, setAgentLevel] = useState('');
  const [sortBy, setSortBy] = useState('lastRunAt');
  const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('desc');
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
  const startRunMutation = useStartAgentMetricsEvaluationRuns();
  const supportQualityQuery = useSupportQuality({
    projectId: effectiveProjectId,
    modelVersionId: modelVersionId || undefined,
    packageCode: packageCode || undefined,
    environment: environment || undefined,
    start: dateRangeValid ? startOfDayIso(startDate) : undefined,
    end: dateRangeValid ? endOfDayIso(endDate) : undefined,
  });
  const scenarioPackages = supportQualityQuery.data?.scenarioPackages ?? [];
  const resolvedPackageCode =
    packageCode ||
    supportQualityQuery.data?.activePackageCode ||
    scenarioPackages.find((scenarioPackage) => scenarioPackage.active)?.code ||
    scenarioPackages[0]?.code ||
    '';
  const resolvedEnvironment = environment || supportQualityQuery.data?.headerMeta.environment || undefined;

  const dashboardParams = useMemo(() => {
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
      sortBy,
      sortDirection,
      offset,
      limit,
    };
  }, [
    agentLevel,
    agentName,
    dateRangeValid,
    effectiveProjectId,
    endDate,
    limit,
    modelVersionId,
    offset,
    sortBy,
    sortDirection,
    startDate,
    verdict,
  ]);

  const dashboardQuery = useAgentMetricsDashboard(dashboardParams);

  const handleStartEvaluation = async () => {
    if (!dateRangeValid || !isProjectIdValid || !resolvedPackageCode) {
      toast.error('Проверьте период, идентификатор проекта и пакет сценариев перед запуском оценки.');
      return;
    }
    try {
      const resolvedAgentName = agentName.trim();
      const resolvedModelName = evaluationModelName.trim();
      const result = await startRunMutation.mutateAsync(withCreatedBy({
        packageCode: resolvedPackageCode,
        environment: resolvedEnvironment,
        projectId: effectiveProjectId ?? null,
        modelVersionId: modelVersionId || null,
        ...(resolvedAgentName ? { agentName: resolvedAgentName } : {}),
        ...(resolvedModelName ? { modelName: resolvedModelName } : {}),
        ...(agentLevel ? { agentLevel } : {}),
        ...(verdict ? { verdict } : {}),
        start: startOfDayIso(startDate),
        end: endOfDayIso(endDate),
        sortBy,
        sortDirection,
        limit,
      }));
      toast.success(`Оценка запущена: ${result.createdRuns}; пропущено: ${result.skippedAgents}; ошибок: ${result.failedAgents}`);
      void dashboardQuery.refetch();
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось запустить оценку.');
    }
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Метрики агентов"
      subtitle="Сводка производительности, качества, рисков и действий по ИИ-агентам."
    >
      <FilterBar isRefreshing={dashboardQuery.isFetching} onRefresh={() => void dashboardQuery.refetch()}>
        <label className={styles.filterControl}>
          Идентификатор проекта
          <input
            className={`${styles.input} ${isProjectIdValid ? '' : styles.inputInvalid}`}
            value={projectId}
            onChange={(event) => {
              setProjectId(event.target.value);
              setOffset(0);
            }}
            placeholder="опционально"
          />
          {!isProjectIdValid ? <span className={styles.fieldHintError}>Введите корректный идентификатор проекта</span> : null}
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
            placeholder="имя-агента"
          />
        </label>

        <label className={styles.filterControl}>
          Модель агента
          <input
            className={styles.input}
            value={evaluationModelName}
            onChange={(event) => setEvaluationModelName(event.target.value)}
            placeholder="например, gpt-4.1"
          />
        </label>

        <label className={styles.filterControl}>
          Пакет сценариев
          <select
            className={styles.select}
            value={resolvedPackageCode}
            onChange={(event) => {
              setPackageCode(event.target.value);
              setOffset(0);
            }}
            disabled={supportQualityQuery.isLoading || scenarioPackages.length === 0}
          >
            {scenarioPackages.length === 0 ? <option value="">Пакеты не найдены</option> : null}
            {scenarioPackages.map((scenarioPackage) => (
              <option key={scenarioPackage.code} value={scenarioPackage.code}>
                {scenarioPackage.name}
              </option>
            ))}
          </select>
        </label>

        <label className={styles.filterControl}>
          Окружение
          <input
            className={styles.input}
            value={environment}
            onChange={(event) => {
              setEnvironment(event.target.value);
              setOffset(0);
            }}
            placeholder={supportQualityQuery.data?.headerMeta.environment ?? 'любое'}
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
          {!dateRangeValid ? <span className={styles.fieldHintError}>Дата окончания не может быть раньше начала</span> : null}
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
          Сортировка
          <select className={styles.select} value={sortBy} onChange={(event) => { setSortBy(event.target.value); setOffset(0); }}>
            <option value="lastRunAt">Последний запуск</option>
            <option value="score">Итоговый балл</option>
            <option value="verdict">Вердикт</option>
            <option value="costUsd">Стоимость</option>
            <option value="p95LatencySec">95-й перцентиль задержки</option>
            <option value="failures">Сбои</option>
            <option value="agentName">Агент</option>
          </select>
        </label>

        <label className={styles.filterControl}>
          Направление
          <select className={styles.select} value={sortDirection} onChange={(event) => { setSortDirection(event.target.value as 'asc' | 'desc'); setOffset(0); }}>
            <option value="desc">По убыванию</option>
            <option value="asc">По возрастанию</option>
          </select>
        </label>

        <label className={styles.filterControl}>
          На странице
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

        <button
          type="button"
          className={styles.primaryButton}
          onClick={handleStartEvaluation}
          disabled={startRunMutation.isPending || !dateRangeValid || !isProjectIdValid || !resolvedPackageCode}
        >
          {startRunMutation.isPending ? <RefreshCw size={16} /> : <Play size={16} />}
          Запустить оценку
        </button>
      </FilterBar>

      <AgentEvaluationWorkspace
        dashboard={dashboardQuery.data}
        isLoading={dashboardQuery.isLoading}
        errorMessage={!dateRangeValid ? 'Дата окончания не может быть раньше даты начала' : dashboardQuery.error instanceof Error ? dashboardQuery.error.message : null}
        onPageChange={setOffset}
      />
    </AgentOpsGovernanceTemplate>
  );
};
