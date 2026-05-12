import { describe, expect, it } from 'vitest';

import {
  formatDomainLabel,
  formatEnvironmentLabel,
  formatMetricLabel,
  formatMetricText,
  formatRiskLabel,
  formatSourceLabel,
  formatSourceTypeLabel,
} from './sourceHealthLabels';

describe('sourceHealthLabels', () => {
  it('uses explicit empty-state labels for absent values', () => {
    expect(formatEnvironmentLabel(null)).toBe('Нет данных');
    expect(formatRiskLabel(undefined)).toBe('Нет данных');
    expect(formatDomainLabel(null)).toBe('Нет данных');
    expect(formatSourceTypeLabel(undefined)).toBe('Нет данных');
    expect(formatSourceLabel(null, null)).toBe('Нет данных');
    expect(formatMetricText(null)).toBe('Нет данных');
    expect(formatMetricLabel(null, null)).toBe('Нет данных');
  });

  it('keeps unknown codes visible instead of replacing them with generic entities', () => {
    expect(formatSourceLabel('custom_runtime_source', null)).toBe('custom_runtime_source');
    expect(formatMetricLabel('custom_metric', null)).toBe('custom_metric');
  });

  it('localizes known source health codes', () => {
    expect(formatSourceLabel('llm_telemetry', null)).toBe('Телеметрия языковой модели');
    expect(formatMetricLabel('source_coverage', null)).toBe('Покрытие источников');
    expect(formatDomainLabel('security')).toBe('Безопасность');
  });
});
