import { MetricDefinitionResponse, MetricRuleRequest } from './types';

export const formatScore = (value?: number | null, digits = 1): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return value.toFixed(digits);
};

export const formatPercent = (value?: number | null, digits = 1): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return `${value.toFixed(digits)}%`;
};

export const formatCompactNumber = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', { notation: 'compact', maximumFractionDigits: 1 }).format(value);
};

export const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

export const formatSeconds = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  if (value < 60) {
    return `${value.toFixed(1)} сек`;
  }
  return `${(value / 60).toFixed(1)} мин`;
};

export const buildDefaultRules = (metrics: MetricDefinitionResponse[]): MetricRuleRequest[] => {
  const activeMetrics = metrics.filter((metric) => metric.active);
  const defaultWeight = activeMetrics.length ? Number((100 / activeMetrics.length).toFixed(2)) : 0;

  return activeMetrics.map((metric, index) => {
    const lowerIsBetter = metric.direction?.toLowerCase() === 'lower_is_better';
    const passThreshold = Number(metric.passThreshold ?? (lowerIsBetter ? 0 : 1));
    const warnThreshold = Number(metric.warnThreshold ?? passThreshold);
    const failThreshold = Number(metric.failThreshold ?? (lowerIsBetter ? warnThreshold : 0));
    return {
      metricId: metric.id,
      groupId: metric.groupId,
      weightPercent: defaultWeight,
      minValue: lowerIsBetter ? passThreshold : failThreshold,
      targetValue: passThreshold,
      warnThreshold,
      failThreshold,
      aggregation: metric.defaultAggregation ?? 'AVG',
      scenarioTypes: metric.profiles?.slice(0, 2) ?? [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: metric.groupCode === 'safety' || metric.groupCode === 'compliance',
      included: true,
      sortOrder: index + 1,
    };
  });
};
