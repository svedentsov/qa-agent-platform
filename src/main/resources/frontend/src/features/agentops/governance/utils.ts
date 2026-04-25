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
    return {
      metricId: metric.id,
      groupId: metric.groupId,
      weightPercent: defaultWeight,
      minValue: lowerIsBetter ? 0 : 50,
      targetValue: lowerIsBetter ? 0 : 90,
      warnThreshold: lowerIsBetter ? 70 : 70,
      failThreshold: lowerIsBetter ? 90 : 50,
      aggregation: metric.defaultAggregation ?? 'AVG',
      hardGate: metric.groupCode === 'safety' || metric.groupCode === 'compliance',
      included: true,
      sortOrder: index + 1,
    };
  });
};

export const buildSampleMetricValues = (metrics: MetricDefinitionResponse[]): Record<string, number> =>
  Object.fromEntries(
    metrics
      .filter((metric) => metric.active)
      .map((metric) => {
        const lowerIsBetter = metric.direction?.toLowerCase() === 'lower_is_better';
        if (metric.unit === 'percent') {
          return [metric.code, lowerIsBetter ? 2 : 88];
        }
        if (metric.unit === 'seconds' || metric.unit === 'sec') {
          return [metric.code, lowerIsBetter ? 2.4 : 88];
        }
        if (metric.unit === 'USD' || metric.unit === 'usd') {
          return [metric.code, lowerIsBetter ? 0.42 : 88];
        }
        return [metric.code, lowerIsBetter ? 4 : 88];
      })
  );
