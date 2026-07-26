import { render, screen } from '@testing-library/react';
import { FluentProvider, webLightTheme } from '@fluentui/react-components';
import { describe, expect, it } from 'vitest';
import { isMetricsSectionPath, metricsDirections, MetricsSectionShell } from './MetricsSectionShell';

const renderShell = () => render(
  <FluentProvider theme={webLightTheme}>
    <MetricsSectionShell>
      <div>Содержимое страницы</div>
    </MetricsSectionShell>
  </FluentProvider>,
);

describe('MetricsSectionShell', () => {
  it('groups metric routes without claiming agent-testing routes', () => {
    const legacyRoutes = [
      '/agentops/metrics-hub',
      '/agentops/agents/evaluation',
      '/agentops/metrics',
      '/agentops/observability',
      '/agentops/domains-profiles',
      '/agentops/evaluation-models',
      '/agentops/evaluation-profiles/new',
      '/agentops/formula-lab',
      '/agentops/normalization',
      '/agentops/profile-comparison',
      '/agentops/ab-experiments',
      '/agentops/metric-domains',
      '/agentops/domain-management',
      '/agentops/metric-catalog',
      '/agentops/metric-library',
      '/agentops/metric-relations',
      '/agentops/raw-signals',
      '/agentops/signal-contracts',
      '/agentops/signal-coverage-matrix',
      '/agentops/signal-domain-usage-matrix',
      '/agentops/signal-metric-mappings',
      '/agentops/evaluation-alerts',
      '/agentops/alerts-escalations',
      '/agentops/trends-drift',
      '/agentops/signal-anomalies',
      '/agentops/signal-quality-rules',
      '/agentops/source-health',
      '/agentops/security-compliance',
    ];

    legacyRoutes.forEach((route) => expect(isMetricsSectionPath(route)).toBe(true));
    expect(isMetricsSectionPath('/agentops/metrics/answer-specificity/risk-dashboard')).toBe(true);
    expect(isMetricsSectionPath('/agentops/ab-experiments/experiment-1')).toBe(true);
    expect(isMetricsSectionPath('/agentops/support-quality')).toBe(false);
    expect(metricsDirections.flatMap((direction) => direction.workspaces)).toHaveLength(13);
    expect(metricsDirections.flatMap((direction) => direction.workspaces).map((workspace) => workspace.label))
      .toContain('Стоимость и скорость');
  });

  it('does not render the removed section navigation header', () => {
    window.history.replaceState({}, '', '/agentops/raw-signals');
    renderShell();

    expect(screen.queryByRole('navigation', { name: 'Метрики' })).toBeNull();
    expect(screen.queryByRole('combobox', { name: 'Рабочее пространство метрик' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Сигналы и контракты' })).toBeNull();
    expect(screen.getByText('Содержимое страницы')).toBeTruthy();
  });

  it('keeps nested metrics content inside the layout shell without restoring navigation', () => {
    window.history.replaceState({}, '', '/agentops/metrics/hallucination-risk/risk-dashboard');
    renderShell();

    expect(screen.getByText('Содержимое страницы')).toBeTruthy();
    expect(screen.queryByText('Обзор и оценивание')).toBeNull();
    expect(screen.queryByText('Рабочее пространство')).toBeNull();
  });
});
