import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useRouter } from '../../../../hooks/useRouter';
import { observabilityApi } from '../api/observabilityApi';
import { useObservabilityDashboard } from '../hooks/useObservabilityDashboard';
import {
  parseCompareMode,
  parseGranularity,
  parsePeriodPreset,
  useObservabilityFilters,
} from '../hooks/useObservabilityFilters';
import { ObservabilityDashboardTemplate } from '../templates/ObservabilityDashboardTemplate';
import { buildDrillDownFilter } from '../utils/drillDown';
import {
  DEFAULT_LAYOUT_CONFIG,
  moveLayoutWidget,
  normalizeLayoutConfig,
  toggleLayoutWidgetVisibility,
} from '../utils/layout';
import {
  CostAnomalyDto,
  CostPerformanceDashboardResponse,
  DashboardLayoutConfig,
  DashboardWidgetKey,
  EfficiencyRecommendationDto,
  ObservabilityExportFormat,
  ObservabilityPresetDto,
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
  const [exportFormat, setExportFormat] = useState<ObservabilityExportFormat>('csv');
  const [presets, setPresets] = useState<ObservabilityPresetDto[]>([]);
  const [activePresetId, setActivePresetId] = useState<string | null>(null);
  const [layoutConfig, setLayoutConfig] = useState<DashboardLayoutConfig>(DEFAULT_LAYOUT_CONFIG);
  const [isLayoutEditorOpen, setIsLayoutEditorOpen] = useState(false);

  const dashboard = useMemo(() => data ?? EMPTY_DASHBOARD, [data]);

  useEffect(() => {
    const loadPresets = async () => {
      try {
        const result = await observabilityApi.getPresets();
        setPresets(result);
      } catch (loadError) {
        const message = loadError instanceof Error ? loadError.message : 'Неизвестная ошибка';
        toast.error(`Не удалось загрузить пресеты: ${message}`);
      }
    };
    void loadPresets();
  }, []);

  const handleExport = async () => {
    try {
      await observabilityApi.exportCostPerformance(query, exportFormat);
    } catch (exportError) {
      const message = exportError instanceof Error ? exportError.message : 'Неизвестная ошибка';
      toast.error(`Ошибка экспорта: ${message}`);
    }
  };

  const handleSavePreset = async () => {
    const currentPreset = activePresetId ? presets.find((preset) => preset.id === activePresetId) : null;
    const suggestedName = currentPreset?.name ?? `Preset ${new Date().toLocaleDateString('ru-RU')}`;
    const presetName = window.prompt('Название пресета', suggestedName);
    if (!presetName || !presetName.trim()) {
      return;
    }
    const payload = {
      name: presetName.trim(),
      filterConfig: {
        periodPreset: state.periodPreset,
        customStartDate: state.customStartDate,
        customEndDate: state.customEndDate,
        compareMode: state.compareMode,
        granularity: state.granularity,
        projectId: state.projectId,
        agentGroup: state.agentGroup,
        model: state.model,
      },
      layoutConfig,
      isDefault: false,
    };
    try {
      const saved = activePresetId
        ? await observabilityApi.updatePreset(activePresetId, payload)
        : await observabilityApi.createPreset(payload);
      const refreshed = await observabilityApi.getPresets();
      setPresets(refreshed);
      setActivePresetId(saved.id);
      toast.success('Пресет сохранён');
    } catch (saveError) {
      const message = saveError instanceof Error ? saveError.message : 'Неизвестная ошибка';
      toast.error(`Не удалось сохранить пресет: ${message}`);
    }
  };

  const handleDeletePreset = async () => {
    if (!activePresetId) {
      return;
    }
    try {
      await observabilityApi.deletePreset(activePresetId);
      const refreshed = await observabilityApi.getPresets();
      setPresets(refreshed);
      setActivePresetId(null);
      toast.success('Пресет удалён');
    } catch (deleteError) {
      const message = deleteError instanceof Error ? deleteError.message : 'Неизвестная ошибка';
      toast.error(`Не удалось удалить пресет: ${message}`);
    }
  };

  const handleApplyPreset = (presetId: string) => {
    if (!presetId) {
      setActivePresetId(null);
      return;
    }
    const preset = presets.find((item) => item.id === presetId);
    if (!preset) {
      return;
    }
    const filterConfig = preset.filterConfig ?? {};
    setPeriodPreset(parsePeriodPreset(String(filterConfig.periodPreset ?? 'last7d')));
    setCustomStartDate(String(filterConfig.customStartDate ?? ''));
    setCustomEndDate(String(filterConfig.customEndDate ?? ''));
    setCompareMode(parseCompareMode(String(filterConfig.compareMode ?? 'prevPeriod')));
    setGranularity(parseGranularity(String(filterConfig.granularity ?? 'day')));
    setProjectId(String(filterConfig.projectId ?? ''));
    setAgentGroup(String(filterConfig.agentGroup ?? ''));
    setModel(String(filterConfig.model ?? ''));
    setLayoutConfig(normalizeLayoutConfig(preset.layoutConfig));
    setActivePresetId(presetId);
    toast.success(`Пресет применён: ${preset.name}`);
  };

  const handleMoveLayoutWidget = (widgetKey: DashboardWidgetKey, direction: 'up' | 'down') => {
    setLayoutConfig((current) => moveLayoutWidget(current, widgetKey, direction));
  };

  const handleToggleLayoutWidget = (widgetKey: DashboardWidgetKey) => {
    setLayoutConfig((current) => toggleLayoutWidgetVisibility(current, widgetKey));
  };

  const handleToggleSidebar = () => {
    setLayoutConfig((current) => ({ ...current, showSidebar: !current.showSidebar }));
  };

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

  const widgetErrorMessage = isError ? (error instanceof Error ? error.message : 'Unknown error') : null;
  const widgetsLoading = isLoading && !data;

  return (
    <ObservabilityDashboardTemplate
      dashboard={dashboard}
      periodLabel={formatPeriod(query.start, query.end, state.compareMode, state.periodPreset)}
      freshnessLabel={`Автообновление: ${dashboard.headerMeta.dataFreshness}`}
      exportFormat={exportFormat}
      presets={presets}
      activePresetId={activePresetId}
      layoutConfig={layoutConfig}
      isLayoutEditorOpen={isLayoutEditorOpen}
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
      onExport={() => void handleExport()}
      onSavePreset={() => void handleSavePreset()}
      onDeletePreset={() => void handleDeletePreset()}
      onExportFormatChange={setExportFormat}
      onPresetChange={handleApplyPreset}
      onOpenLayoutEditor={() => setIsLayoutEditorOpen(true)}
      onCloseLayoutEditor={() => setIsLayoutEditorOpen(false)}
      onMoveLayoutWidget={handleMoveLayoutWidget}
      onToggleLayoutWidget={handleToggleLayoutWidget}
      onToggleSidebar={handleToggleSidebar}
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
