import React, { useEffect, useMemo, useState } from 'react';
import {
  Field,
  Input,
  Link,
  MessageBar,
  MessageBarBody,
  SearchBox,
  Select,
} from '../components/GovernanceControls';
import { MetricsFilterBar } from '../../metrics/components';
import { MetricsHubDashboard } from '../components/organisms/MetricsHubDashboard';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  useEvaluationModels,
  useMetricsHub,
  usePushQualityMetricsHub,
} from '../hooks/useAgentOpsGovernanceQueries';
import { useRouter } from '../../../../hooks/useRouter';

type CompareMode = 'period' | 'model' | 'none';

interface MetricsHubFilters {
  agentName: string;
  modelVersionId: string;
  compareMode: CompareMode;
  compareModelVersionId: string;
  startDate: string;
  endDate: string;
}

interface PushQualityContext {
  projectId: string;
  runId: string;
}

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const isDateRangeValid = (startDate: string, endDate: string): boolean => !startDate || !endDate || startDate <= endDate;
const previousRange = (startDate: string, endDate: string): { compareStart?: string; compareEnd?: string } => {
  if (!startDate || !endDate || !isDateRangeValid(startDate, endDate)) return {};
  const start = new Date(`${startDate}T00:00:00.000Z`);
  const end = new Date(`${endDate}T23:59:59.999Z`);
  const rangeMs = Math.max(24 * 60 * 60 * 1000, end.getTime() - start.getTime());
  const compareEnd = new Date(start.getTime() - 1);
  const compareStart = new Date(compareEnd.getTime() - rangeMs);
  return { compareStart: compareStart.toISOString(), compareEnd: compareEnd.toISOString() };
};

const defaultFilters = (): MetricsHubFilters => {
  const start = new Date();
  start.setDate(start.getDate() - 7);
  return {
    agentName: '',
    modelVersionId: '',
    compareMode: 'period',
    compareModelVersionId: '',
    startDate: toDateInput(start),
    endDate: toDateInput(new Date()),
  };
};

const parseFilters = (search: string): MetricsHubFilters => {
  const fallback = defaultFilters();
  const params = new URLSearchParams(search);
  const compare = params.get('compare');
  return {
    agentName: params.get('agent') ?? fallback.agentName,
    modelVersionId: params.get('model') ?? fallback.modelVersionId,
    compareMode: compare === 'model' || compare === 'none' || compare === 'period' ? compare : fallback.compareMode,
    compareModelVersionId: params.get('baseline') ?? fallback.compareModelVersionId,
    startDate: params.get('start') ?? fallback.startDate,
    endDate: params.get('end') ?? fallback.endDate,
  };
};

const parsePushQualityContext = (
  search: string,
): PushQualityContext | null => {
  const params = new URLSearchParams(search);
  const projectId = params.get('projectId')?.trim();
  const runId = params.get('pushRunId')?.trim();
  if (params.get('source') !== 'push-quality' || !projectId || !runId) {
    return null;
  }
  return { projectId, runId };
};

const filtersToSearch = (
  filters: MetricsHubFilters,
  pushQualityContext?: PushQualityContext | null,
): string => {
  const params = new URLSearchParams();
  if (pushQualityContext) {
    params.set('source', 'push-quality');
    params.set('projectId', pushQualityContext.projectId);
    params.set('pushRunId', pushQualityContext.runId);
  }
  if (filters.agentName) params.set('agent', filters.agentName);
  if (filters.modelVersionId) params.set('model', filters.modelVersionId);
  if (filters.startDate) params.set('start', filters.startDate);
  if (filters.endDate) params.set('end', filters.endDate);
  if (filters.compareMode !== 'period') params.set('compare', filters.compareMode);
  if (filters.compareMode === 'model' && filters.compareModelVersionId) params.set('baseline', filters.compareModelVersionId);
  const query = params.toString();
  return query ? `?${query}` : '';
};

export const MetricsHubPage: React.FC = () => {
  const { pathname, search, navigate } = useRouter();
  const pushQualityContext = useMemo(
    () => parsePushQualityContext(search),
    [search],
  );
  const [draftFilters, setDraftFilters] = useState<MetricsHubFilters>(() => parseFilters(search));
  const [appliedFilters, setAppliedFilters] = useState<MetricsHubFilters>(() => parseFilters(search));

  useEffect(() => {
    const filters = parseFilters(search);
    setDraftFilters(filters);
    setAppliedFilters(filters);
  }, [search]);

  const draftDateRangeValid = isDateRangeValid(draftFilters.startDate, draftFilters.endDate);
  const query = useMemo(() => {
    const periodCompare = appliedFilters.compareMode === 'period'
      ? previousRange(appliedFilters.startDate, appliedFilters.endDate)
      : {};
    return {
      agentName: appliedFilters.agentName,
      modelVersionId: appliedFilters.modelVersionId,
      start: startOfDayIso(appliedFilters.startDate),
      end: endOfDayIso(appliedFilters.endDate),
      compareStart: periodCompare.compareStart,
      compareEnd: periodCompare.compareEnd,
      compareModelVersionId: appliedFilters.compareMode === 'model' ? appliedFilters.compareModelVersionId : undefined,
      useCache: true,
    };
  }, [appliedFilters]);

  const genericDashboardEnabled = !pushQualityContext;
  const modelsQuery = useEvaluationModels(undefined, genericDashboardEnabled);
  const genericDashboardQuery = useMetricsHub(query, genericDashboardEnabled);
  const pushDashboardQuery = usePushQualityMetricsHub(
    pushQualityContext?.projectId,
    pushQualityContext?.runId,
  );
  const dashboardQuery = pushQualityContext
    ? pushDashboardQuery
    : genericDashboardQuery;
  const modelOptions = useMemo(
    () => (modelsQuery.data ?? [])
      .filter((model) => model.publishedVersionId || model.draftVersionId)
      .map((model) => ({
        value: model.publishedVersionId ?? model.draftVersionId ?? '',
        label: model.name,
      })),
    [modelsQuery.data],
  );
  const applyFilters = () => {
    if (!draftDateRangeValid) return;
    setAppliedFilters(draftFilters);
    navigate(`${pathname}${filtersToSearch(
      draftFilters,
      pushQualityContext,
    )}`);
  };
  const resetFilters = () => {
    const reset = defaultFilters();
    setDraftFilters(reset);
    setAppliedFilters(reset);
    navigate(`${pathname}${filtersToSearch(reset, pushQualityContext)}`);
  };

  const dateValidationMessage = draftDateRangeValid
    ? undefined
    : 'Дата окончания должна быть не раньше даты начала';

  return (
    <AgentOpsGovernanceTemplate
      title="Центр метрик"
      subtitle="Оценка качества агентов: KPI, жесткие правила, вклады и рекомендации в одном рабочем пространстве."
    >
      {pushQualityContext && (
        <MessageBar intent="info">
          <MessageBarBody>
            Контекст push-аудита: project{' '}
            <code>{pushQualityContext.projectId}</code>, run{' '}
            <code>{pushQualityContext.runId}</code>.{' '}
            <Link
              href={`/ai-agent-testing/push-quality/${
                encodeURIComponent(pushQualityContext.runId)
              }`}
            >
              Вернуться к evaluation run
            </Link>
          </MessageBarBody>
        </MessageBar>
      )}
      {!pushQualityContext && (
        <MetricsFilterBar
        isRefreshing={dashboardQuery.isFetching}
        applyDisabled={!draftDateRangeValid}
        onApply={applyFilters}
        onReset={resetFilters}
        onRefresh={() => void dashboardQuery.refetch()}
        advancedFilters={draftFilters.compareMode === 'model' ? (
          <Field label="Базовая версия модели">
            <Select
              value={draftFilters.compareModelVersionId}
              onChange={(event) => setDraftFilters((current) => ({
                ...current,
                compareModelVersionId: event.target.value,
              }))}
            >
              <option value="">Выберите версию</option>
              {modelOptions.map((model) => <option key={model.value} value={model.value}>{model.label}</option>)}
            </Select>
          </Field>
        ) : undefined}
      >
        <Field label="Модель">
          <Select
            value={draftFilters.modelVersionId}
            onChange={(event) => setDraftFilters((current) => ({
              ...current,
              modelVersionId: event.target.value,
            }))}
          >
            <option value="">Авто / опубликованная</option>
            {modelOptions.map((model) => <option key={model.value} value={model.value}>{model.label}</option>)}
          </Select>
        </Field>
        <Field label="Агент">
          <SearchBox
            value={draftFilters.agentName}
            placeholder="Например, support-agent"
            aria-label="Агент"
            onChange={(_, data) => setDraftFilters((current) => ({ ...current, agentName: data.value }))}
          />
        </Field>
        <Field
          label="Начало периода"
          validationState={draftDateRangeValid ? 'none' : 'error'}
        >
          <Input
            type="date"
            value={draftFilters.startDate}
            aria-invalid={!draftDateRangeValid}
            onChange={(_, data) => setDraftFilters((current) => ({ ...current, startDate: data.value }))}
          />
        </Field>
        <Field
          label="Конец периода"
          validationState={draftDateRangeValid ? 'none' : 'error'}
          validationMessage={dateValidationMessage}
        >
          <Input
            type="date"
            value={draftFilters.endDate}
            aria-invalid={!draftDateRangeValid}
            onChange={(_, data) => setDraftFilters((current) => ({ ...current, endDate: data.value }))}
          />
        </Field>
        <Field label="Сравнение">
          <Select
            value={draftFilters.compareMode}
            onChange={(event) => setDraftFilters((current) => ({
              ...current,
              compareMode: event.target.value as CompareMode,
              compareModelVersionId: event.target.value === 'model' ? current.compareModelVersionId : '',
            }))}
          >
            <option value="period">Предыдущий период</option>
            <option value="model">Версия модели</option>
            <option value="none">Без сравнения</option>
          </Select>
        </Field>
        </MetricsFilterBar>
      )}

      <MetricsHubDashboard
        dashboard={dashboardQuery.data}
        isLoading={dashboardQuery.isLoading}
        errorMessage={dashboardQuery.error instanceof Error ? dashboardQuery.error.message : null}
        onRetry={() => void dashboardQuery.refetch()}
        onOpenMetricRiskDashboard={pushQualityContext
          ? undefined
          : (metricCode) => navigate(`/agentops/metrics/${encodeURIComponent(metricCode)}/risk-dashboard`)}
      />
    </AgentOpsGovernanceTemplate>
  );
};
