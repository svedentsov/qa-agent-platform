import React from 'react';
import { Info } from 'lucide-react';
import {
  CostAnomalyDto,
  CostPerformanceDashboardResponse,
  EfficiencyRecommendationDto,
  ObservabilityGranularity,
  RunsDrillDownFilter,
} from '../types';
import { CompareMode, PeriodPreset } from '../hooks/useObservabilityFilters';
import { DashboardToolbar } from '../components/molecules/DashboardToolbar';
import { ObservabilityFiltersBar } from '../components/molecules/ObservabilityFiltersBar';
import { KpiSection } from '../components/organisms/KpiSection';
import { TrendsSection } from '../components/organisms/TrendsSection';
import { AgentGroupsAndModelsSection } from '../components/organisms/AgentGroupsAndModelsSection';
import { RunsTableSection } from '../components/organisms/RunsTableSection';
import { SidebarInsights } from '../components/organisms/SidebarInsights';
import styles from '../styles/ObservabilityDashboard.module.css';

interface ObservabilityDashboardTemplateProps {
  dashboard?: CostPerformanceDashboardResponse | null;
  periodLabel: string;
  freshnessLabel: string;
  periodPreset: PeriodPreset;
  customStartDate: string;
  customEndDate: string;
  compareMode: CompareMode;
  granularity: ObservabilityGranularity;
  projectId: string;
  agentGroup: string;
  model: string;
  isRefreshing: boolean;
  widgetsLoading?: boolean;
  widgetsErrorMessage?: string | null;
  runsFilter?: RunsDrillDownFilter | null;
  onRefresh: () => void;
  onRetryWidgets?: () => void;
  onPeriodPresetChange: (value: PeriodPreset) => void;
  onCustomStartDateChange: (value: string) => void;
  onCustomEndDateChange: (value: string) => void;
  onCompareModeChange: (value: CompareMode) => void;
  onGranularityChange: (value: ObservabilityGranularity) => void;
  onProjectIdChange: (value: string) => void;
  onAgentGroupChange: (value: string) => void;
  onModelChange: (value: string) => void;
  onClearRunsFilter?: () => void;
  onAnomalyDrillDown?: (anomaly: CostAnomalyDto) => void;
  onRecommendationDrillDown?: (recommendation: EfficiencyRecommendationDto) => void;
}

export const ObservabilityDashboardTemplate: React.FC<ObservabilityDashboardTemplateProps> = ({
  dashboard,
  periodLabel,
  freshnessLabel,
  periodPreset,
  customStartDate,
  customEndDate,
  compareMode,
  granularity,
  projectId,
  agentGroup,
  model,
  isRefreshing,
  widgetsLoading = false,
  widgetsErrorMessage,
  runsFilter,
  onRefresh,
  onRetryWidgets,
  onPeriodPresetChange,
  onCustomStartDateChange,
  onCustomEndDateChange,
  onCompareModeChange,
  onGranularityChange,
  onProjectIdChange,
  onAgentGroupChange,
  onModelChange,
  onClearRunsFilter,
  onAnomalyDrillDown,
  onRecommendationDrillDown,
}) => {
  const kpis = dashboard?.kpis ?? [];
  const costTrend = dashboard?.costTrend ?? [];
  const latencyTrend = dashboard?.latencyTrend ?? [];
  const agentGroupCost = dashboard?.agentGroupCost ?? [];
  const agentGroupCostTrend = dashboard?.agentGroupCostTrend ?? [];
  const modelComparison = dashboard?.modelComparison ?? [];
  const runs = dashboard?.runs ?? [];
  const anomalies = dashboard?.costAnomalies ?? [];
  const recommendations = dashboard?.efficiencyRecommendations ?? [];
  const kpiDeltaContextLabel =
    compareMode === 'none'
      ? null
      : periodPreset === 'last7d'
        ? 'к пред. 7 дням'
        : periodPreset === 'last30d'
          ? 'к пред. 30 дням'
          : periodPreset === 'monthToDate'
            ? 'к пред. месяцу'
            : 'к пред. периоду';

  return (
    <div className={styles.page}>
      <header className={styles.pageHeader}>
        <h1 className={styles.pageTitle}>
          Стоимость и производительность
          <span className={styles.titleHint} title="Сводка стоимости, производительности и надежности агентной платформы">
            <Info size={16} />
          </span>
        </h1>
        <DashboardToolbar
          freshnessLabel={freshnessLabel}
          onRefresh={onRefresh}
          isRefreshing={isRefreshing}
        />
      </header>

      <ObservabilityFiltersBar
        periodPreset={periodPreset}
        customStartDate={customStartDate}
        customEndDate={customEndDate}
        compareMode={compareMode}
        granularity={granularity}
        periodLabel={periodLabel}
        projectId={projectId}
        agentGroup={agentGroup}
        model={model}
        onPeriodPresetChange={onPeriodPresetChange}
        onCustomStartDateChange={onCustomStartDateChange}
        onCustomEndDateChange={onCustomEndDateChange}
        onCompareModeChange={onCompareModeChange}
        onGranularityChange={onGranularityChange}
        onProjectIdChange={onProjectIdChange}
        onAgentGroupChange={onAgentGroupChange}
        onModelChange={onModelChange}
      />

      <div className={styles.layout}>
        <div className={styles.mainColumn}>
          <KpiSection
            kpis={kpis}
            deltaContextLabel={kpiDeltaContextLabel}
            isLoading={widgetsLoading}
            errorMessage={widgetsErrorMessage}
            onRetry={onRetryWidgets}
          />
          <TrendsSection
            costTrend={costTrend}
            latencyTrend={latencyTrend}
            granularity={granularity}
            onGranularityChange={onGranularityChange}
            isLoading={widgetsLoading}
            errorMessage={widgetsErrorMessage}
            onRetry={onRetryWidgets}
          />
          <AgentGroupsAndModelsSection
            agentGroupCost={agentGroupCost}
            agentGroupCostTrend={agentGroupCostTrend}
            modelComparison={modelComparison}
            granularity={granularity}
            onGranularityChange={onGranularityChange}
            isLoading={widgetsLoading}
            errorMessage={widgetsErrorMessage}
            onRetry={onRetryWidgets}
          />
          <RunsTableSection
            runs={runs}
            isLoading={widgetsLoading}
            errorMessage={widgetsErrorMessage}
            filter={runsFilter}
            onClearFilter={onClearRunsFilter}
            onRetry={onRetryWidgets}
          />
        </div>

        <SidebarInsights
          budget={dashboard?.budget}
          tokenCompliance={dashboard?.tokenCompliance}
          anomalies={anomalies}
          recommendations={recommendations}
          efficiencyIndex={dashboard?.efficiencyIndex}
          isLoading={widgetsLoading}
          errorMessage={widgetsErrorMessage}
          onRetry={onRetryWidgets}
          onAnomalyDrillDown={onAnomalyDrillDown}
          onRecommendationDrillDown={onRecommendationDrillDown}
        />
      </div>
    </div>
  );
};
