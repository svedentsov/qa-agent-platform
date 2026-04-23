import { DashboardLayoutConfig, DashboardWidgetKey } from '../types';

export const DEFAULT_LAYOUT_CONFIG: DashboardLayoutConfig = {
  mainSectionOrder: ['kpi', 'trends', 'groupsModels', 'runs'],
  hiddenSections: [],
  showSidebar: true,
};

export const isWidgetKey = (key: unknown): key is DashboardWidgetKey =>
  key === 'kpi' || key === 'trends' || key === 'groupsModels' || key === 'runs';

export const normalizeLayoutConfig = (value: Record<string, unknown> | null | undefined): DashboardLayoutConfig => {
  if (!value) {
    return DEFAULT_LAYOUT_CONFIG;
  }
  const mainSectionOrder = Array.isArray(value.mainSectionOrder)
    ? (value.mainSectionOrder.filter((key): key is DashboardWidgetKey => isWidgetKey(key)) as DashboardWidgetKey[])
    : DEFAULT_LAYOUT_CONFIG.mainSectionOrder;
  const hiddenSections = Array.isArray(value.hiddenSections)
    ? (value.hiddenSections.filter((key): key is DashboardWidgetKey => isWidgetKey(key)) as DashboardWidgetKey[])
    : [];
  const showSidebar = typeof value.showSidebar === 'boolean' ? value.showSidebar : true;
  const safeOrder = mainSectionOrder.length === 4 ? mainSectionOrder : DEFAULT_LAYOUT_CONFIG.mainSectionOrder;
  return { mainSectionOrder: safeOrder, hiddenSections, showSidebar };
};

export const moveLayoutWidget = (
  layout: DashboardLayoutConfig,
  widgetKey: DashboardWidgetKey,
  direction: 'up' | 'down'
): DashboardLayoutConfig => {
  const index = layout.mainSectionOrder.indexOf(widgetKey);
  const targetIndex = direction === 'up' ? index - 1 : index + 1;
  if (index < 0 || targetIndex < 0 || targetIndex >= layout.mainSectionOrder.length) {
    return layout;
  }
  const nextOrder = [...layout.mainSectionOrder];
  [nextOrder[index], nextOrder[targetIndex]] = [nextOrder[targetIndex], nextOrder[index]];
  return { ...layout, mainSectionOrder: nextOrder };
};

export const toggleLayoutWidgetVisibility = (
  layout: DashboardLayoutConfig,
  widgetKey: DashboardWidgetKey
): DashboardLayoutConfig => {
  const hidden = new Set(layout.hiddenSections);
  if (hidden.has(widgetKey)) {
    hidden.delete(widgetKey);
  } else {
    hidden.add(widgetKey);
  }
  return { ...layout, hiddenSections: Array.from(hidden) };
};
