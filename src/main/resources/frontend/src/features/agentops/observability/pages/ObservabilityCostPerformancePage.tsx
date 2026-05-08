import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useRouter } from '../../../../hooks/useRouter';
import { useObservabilityDashboard } from '../hooks/useObservabilityDashboard';
import {
  useObservabilityFilters,
} from '../hooks/useObservabilityFilters';
import { ObservabilityDashboardTemplate } from '../templates/ObservabilityDashboardTemplate';
import { buildDrillDownFilter } from '../utils/drillDown';
import {
  CostAnomalyDto,
  CostPerformanceDashboardResponse,
  EfficiencyRecommendationDto,
  RunsDrillDownFilter,
} from '../types';

const EMPTY_DASHBOARD: CostPerformanceDashboardResponse = {
  headerMeta: {
    generatedAt: new Date(0).toISOString(),
    autoRefreshSeconds: 60,
    dataFreshness: 'ожидание данных',
  },
  kpis: [],
  costTrend: [],
  latencyTrend: [],
  agentGroupCost: [],
  agentGroupCostTrend: [],
  modelComparison: [],
  runs: [],
  budget: {
    monthlyBudgetUsd: 0,
    usedBudgetUsd: 0,
    usagePercent: 0,
    monthlyTokenBudget: 0,
    usedTokens: 0,
    tokenUsagePercent: 0,
    warningThresholdPercent: 0,
    criticalThresholdPercent: 0,
    budgetSource: 'not_configured',
  },
  tokenCompliance: {
    inLimitPercent: 0,
    inLimitTokens: 0,
    overLimitTokens: 0,
  },
  costAnomalies: [],
  efficiencyRecommendations: [],
  efficiencyIndex: {
    totalScore: 0,
    costScore: 0,
    performanceScore: 0,
    reliabilityScore: 0,
    verdict: 'Нет данных',
  },
};

const formatPeriod = (
  startIso: string,
  endIso: string,
  compareMode: 'prevPeriod' | 'none',
  periodPreset: 'last7d' | 'last30d' | 'monthToDate' | 'custom'
): string => {
  const start = new Date(startIso);
  const end = new Date(endIso);
  const startLabel = start.toLocaleDateString('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' });
  const endLabel = end.toLocaleDateString('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' });
  const baseLabel = `${startLabel} - ${endLabel}`;

  if (compareMode === 'none') {
    return baseLabel;
  }
  let compareLabel = 'Пред. период';
  if (periodPreset === 'last30d') {
    compareLabel = 'Пред. 30 дней';
  } else if (periodPreset === 'monthToDate') {
    compareLabel = 'Пред. месяц';
  } else if (periodPreset === 'last7d') {
    compareLabel = 'Пред. 7 дней';
  }
  return `${baseLabel} (${compareLabel})`;
};

const scrollToRunsTable = (): void => {
  document.getElementById('runs-table')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
};

export const ObservabilityCostPerformancePage: React.FC = () => {
  const { pathname, search, navigate } = useRouter();
  const {
    state,
    query,
    setPeriodPreset,
    setCustomStartDate,
    setCustomEndDate,
    setCompareMode,
    setGranularity,
    setProjectId,
    setAgentGroup,
    setModel,
  } = useObservabilityFilters({ pathname, search, navigate });
  const { data, isLoading, isError, error, refetch, isFetching } = useObservabilityDashboard(query);
  const [runsFilter, setRunsFilter] = useState<RunsDrillDownFilter | null>(null);

  const dashboard = useMemo(() => data ?? EMPTY_DASHBOARD, [data]);

  const handleRetryWidgets = () => {
    void refetch();
  };

  const handleAnomalyDrillDown = (anomaly: CostAnomalyDto) => {
    const sourceText = `${anomaly.title} ${anomaly.metricName}`;
    const filter = buildDrillDownFilter(sourceText, dashboard, 'anomaly');
    filter.label = anomaly.title;
    setRunsFilter(filter);
    scrollToRunsTable();
    toast.success(`Применён фильтр запусков: ${filter.label}`);
  };

  const handleRecommendationDrillDown = (recommendation: EfficiencyRecommendationDto) => {
    const sourceText = `${recommendation.title} ${recommendation.type} ${recommendation.description}`;
    const filter = buildDrillDownFilter(sourceText, dashboard, 'recommendation');
    filter.label = recommendation.title;
    setRunsFilter(filter);
    scrollToRunsTable();
    toast.success(`Применён фильтр запусков: ${filter.label}`);
  };

  const widgetErrorMessage = isError ? (error instanceof Error ? error.message : 'Неизвестная ошибка') : null;
  const widgetsLoading = isLoading && !data;

  return (
    <ObservabilityDashboardTemplate
      dashboard={dashboard}
      periodLabel={formatPeriod(query.start, query.end, state.compareMode, state.periodPreset)}
      freshnessLabel={`Автообновление: ${dashboard.headerMeta.dataFreshness}`}
      periodPreset={state.periodPreset}
      customStartDate={state.customStartDate}
      customEndDate={state.customEndDate}
      compareMode={state.compareMode}
      granularity={state.granularity}
      projectId={state.projectId}
      agentGroup={state.agentGroup}
      model={state.model}
      isRefreshing={isFetching}
      widgetsLoading={widgetsLoading}
      widgetsErrorMessage={widgetErrorMessage}
      runsFilter={runsFilter}
      onRefresh={() => void refetch()}
      onRetryWidgets={handleRetryWidgets}
      onPeriodPresetChange={setPeriodPreset}
      onCustomStartDateChange={setCustomStartDate}
      onCustomEndDateChange={setCustomEndDate}
      onCompareModeChange={setCompareMode}
      onGranularityChange={setGranularity}
      onProjectIdChange={setProjectId}
      onAgentGroupChange={setAgentGroup}
      onModelChange={setModel}
      onClearRunsFilter={() => setRunsFilter(null)}
      onAnomalyDrillDown={handleAnomalyDrillDown}
      onRecommendationDrillDown={handleRecommendationDrillDown}
    />
  );
};

export default ObservabilityCostPerformancePage;
