import React, { useState } from 'react';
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
  EfficiencyRecommendationDto,
  RunsDrillDownFilter,
} from '../types';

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

  const handleRetryWidgets = () => {
    void refetch();
  };

  const handleAnomalyDrillDown = (anomaly: CostAnomalyDto) => {
    if (!data) {
      return;
    }
    const sourceText = `${anomaly.title} ${anomaly.metricName}`;
    const filter = buildDrillDownFilter(sourceText, data, 'anomaly');
    filter.label = anomaly.title;
    setRunsFilter(filter);
    scrollToRunsTable();
    toast.success(`Применён фильтр запусков: ${filter.label}`);
  };

  const handleRecommendationDrillDown = (recommendation: EfficiencyRecommendationDto) => {
    if (!data) {
      return;
    }
    const sourceText = `${recommendation.title} ${recommendation.type} ${recommendation.description}`;
    const filter = buildDrillDownFilter(sourceText, data, 'recommendation');
    filter.label = recommendation.title;
    setRunsFilter(filter);
    scrollToRunsTable();
    toast.success(`Применён фильтр запусков: ${filter.label}`);
  };

  const widgetErrorMessage = isError ? (error instanceof Error ? error.message : 'Неизвестная ошибка') : null;
  const widgetsLoading = isLoading && !data;

  return (
    <ObservabilityDashboardTemplate
      dashboard={data}
      periodLabel={formatPeriod(query.start, query.end, state.compareMode, state.periodPreset)}
      freshnessLabel={`Автообновление: ${data?.headerMeta.dataFreshness ?? (isLoading ? 'загрузка данных' : 'данные не получены')}`}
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
