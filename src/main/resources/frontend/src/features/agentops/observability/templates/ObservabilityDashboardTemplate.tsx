import React from 'react';
import { Info } from 'lucide-react';
import {
  CostAnomalyDto,
  CostPerformanceDashboardResponse,
  DashboardLayoutConfig,
  DashboardWidgetKey,
  EfficiencyRecommendationDto,
  ObservabilityExportFormat,
  ObservabilityGranularity,
  ObservabilityPresetDto,
  RunsDrillDownFilter,
} from '../types';
import { CompareMode, PeriodPreset } from '../hooks/useObservabilityFilters';
import { DashboardToolbar } from '../components/molecules/DashboardToolbar';
import { LayoutEditor } from '../components/molecules/LayoutEditor';
import { ObservabilityFiltersBar } from '../components/molecules/ObservabilityFiltersBar';
import { KpiSection } from '../components/organisms/KpiSection';
import { TrendsSection } from '../components/organisms/TrendsSection';
import { AgentGroupsAndModelsSection } from '../components/organisms/AgentGroupsAndModelsSection';
import { RunsTableSection } from '../components/organisms/RunsTableSection';
import { SidebarInsights } from '../components/organisms/SidebarInsights';
import styles from '../styles/ObservabilityDashboard.module.css';

interface ObservabilityDashboardTemplateProps {
  dashboard: CostPerformanceDashboardResponse;
  periodLabel: string;
  freshnessLabel: string;
  exportFormat: ObservabilityExportFormat;
  presets: ObservabilityPresetDto[];
  activePresetId?: string | null;
  layoutConfig: DashboardLayoutConfig;
  isLayoutEditorOpen: boolean;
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
  onExport: () => void;
  onSavePreset: () => void;
  onDeletePreset: () => void;
  onExportFormatChange: (format: ObservabilityExportFormat) => void;
  onPresetChange: (presetId: string) => void;
  onOpenLayoutEditor: () => void;
  onCloseLayoutEditor: () => void;
  onMoveLayoutWidget: (widgetKey: DashboardWidgetKey, direction: 'up' | 'down') => void;
  onToggleLayoutWidget: (widgetKey: DashboardWidgetKey) => void;
  onToggleSidebar: () => void;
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
  exportFormat,
  presets,
  activePresetId,
  layoutConfig,
  isLayoutEditorOpen,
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
  onExport,
  onSavePreset,
  onDeletePreset,
  onExportFormatChange,
  onPresetChange,
  onOpenLayoutEditor,
  onCloseLayoutEditor,
  onMoveLayoutWidget,
  onToggleLayoutWidget,
  onToggleSidebar,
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
  const hiddenSections = new Set(layoutConfig.hiddenSections);
  const kpiDeltaContextLabel =
    compareMode === 'none'
      ? null
      : periodPreset === 'last7d'
        ? 'vs пред. 7 дней'
        : periodPreset === 'last30d'
          ? 'vs пред. 30 дней'
          : periodPreset === 'monthToDate'
            ? 'vs пред. месяц'
            : 'vs пред. период';

  const renderedSections: Record<DashboardWidgetKey, React.ReactNode> = {
    kpi: (
      <KpiSection
        kpis={dashboard.kpis}
        deltaContextLabel={kpiDeltaContextLabel}
        isLoading={widgetsLoading}
        errorMessage={widgetsErrorMessage}
        onRetry={onRetryWidgets}
      />
    ),
    trends: (
      <TrendsSection
        costTrend={dashboard.costTrend}
        latencyTrend={dashboard.latencyTrend}
        granularity={granularity}
        onGranularityChange={onGranularityChange}
        isLoading={widgetsLoading}
        errorMessage={widgetsErrorMessage}
        onRetry={onRetryWidgets}
      />
    ),
    groupsModels: (
      <AgentGroupsAndModelsSection
        agentGroupCost={dashboard.agentGroupCost}
        agentGroupCostTrend={dashboard.agentGroupCostTrend ?? []}
        modelComparison={dashboard.modelComparison}
        granularity={granularity}
        onGranularityChange={onGranularityChange}
        isLoading={widgetsLoading}
        errorMessage={widgetsErrorMessage}
        onRetry={onRetryWidgets}
      />
    ),
    runs: (
      <RunsTableSection
        runs={dashboard.runs}
        isLoading={widgetsLoading}
        errorMessage={widgetsErrorMessage}
        filter={runsFilter}
        onClearFilter={onClearRunsFilter}
        onRetry={onRetryWidgets}
      />
    ),
  };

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
          periodLabel={periodLabel}
          freshnessLabel={freshnessLabel}
          exportFormat={exportFormat}
          presets={presets}
          activePresetId={activePresetId}
          onRefresh={onRefresh}
          onExport={onExport}
          onSavePreset={onSavePreset}
          onDeletePreset={onDeletePreset}
          onExportFormatChange={onExportFormatChange}
          onPresetChange={onPresetChange}
          onOpenLayoutEditor={onOpenLayoutEditor}
          isRefreshing={isRefreshing}
        />
      </header>

      {isLayoutEditorOpen ? (
        <LayoutEditor
          layout={layoutConfig}
          onMove={onMoveLayoutWidget}
          onToggleVisibility={onToggleLayoutWidget}
          onToggleSidebar={onToggleSidebar}
          onClose={onCloseLayoutEditor}
        />
      ) : null}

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

      <div className={`${styles.layout} ${layoutConfig.showSidebar ? '' : styles.layoutSingleColumn}`.trim()}>
        <div className={styles.mainColumn}>
          {layoutConfig.mainSectionOrder.map((sectionKey) =>
            hiddenSections.has(sectionKey) ? null : <React.Fragment key={sectionKey}>{renderedSections[sectionKey]}</React.Fragment>
          )}
        </div>

        {layoutConfig.showSidebar ? (
          <SidebarInsights
            budget={dashboard.budget}
            tokenCompliance={dashboard.tokenCompliance}
            anomalies={dashboard.costAnomalies}
            recommendations={dashboard.efficiencyRecommendations}
            efficiencyIndex={dashboard.efficiencyIndex}
            isLoading={widgetsLoading}
            errorMessage={widgetsErrorMessage}
            onRetry={onRetryWidgets}
            onAnomalyDrillDown={onAnomalyDrillDown}
            onRecommendationDrillDown={onRecommendationDrillDown}
          />
        ) : null}
      </div>
    </div>
  );
};
