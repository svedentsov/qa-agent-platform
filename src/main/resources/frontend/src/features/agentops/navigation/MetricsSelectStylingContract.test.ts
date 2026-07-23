import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

const metricsSelectSources = [
  './MetricsSectionShell.tsx',
  '../governance/pages/MetricsHubPage.tsx',
  '../governance/pages/AgentEvaluationPage.tsx',
  '../governance/pages/MetricRiskDashboardPage.tsx',
  '../governance/pages/DomainProfilesPage.tsx',
  '../governance/pages/EvaluationModelsPage.tsx',
  '../governance/pages/EvaluationProfileEditorPage.tsx',
  '../governance/pages/FormulaLabPage.tsx',
  '../governance/pages/NormalizationWorkbenchPage.tsx',
  '../governance/pages/ProfileComparisonPage.tsx',
  '../governance/pages/MetricDomainsPage.tsx',
  '../governance/pages/DomainManagementPage.tsx',
  '../governance/pages/MetricCatalogPage.tsx',
  '../governance/pages/MetricLibraryPage.tsx',
  '../governance/pages/MetricRelationsPage.tsx',
  '../governance/pages/RawSignalRegistryPage.tsx',
  '../governance/pages/SignalContractsPage.tsx',
  '../governance/pages/SignalCoverageMatrixPage.tsx',
  '../governance/pages/SignalDomainUsageMatrixPage.tsx',
  '../governance/pages/SignalMetricMappingPage.tsx',
  '../governance/pages/EvaluationAlertsDashboardPage.tsx',
  '../governance/pages/AlertsEscalationsPage.tsx',
  '../governance/pages/TrendsDriftPage.tsx',
  '../governance/pages/SignalAnomalyCenterPage.tsx',
  '../governance/pages/SignalQualityRulesPage.tsx',
  '../governance/pages/SourceHealthPage.tsx',
  '../governance/pages/SecurityCompliancePage.tsx',
  '../governance/components/organisms/EvaluationModelsWorkspace.tsx',
  '../governance/components/organisms/FormulaLabWorkspace.tsx',
  '../governance/components/organisms/NormalizationWorkbench.tsx',
  '../observability/components/molecules/ObservabilityFiltersBar.tsx',
  '../observability/components/organisms/AgentGroupsAndModelsSection.tsx',
  '../observability/components/organisms/TrendsSection.tsx',
  '../ab-experiments/pages/AbExperimentsPage.tsx',
] as const;

const legacySelectRootClass = /className=\{styles\.(?:select|input|tableSelect|trendsCompactSelect|signalContractSelect)\}/;

const readSource = (relativePath: string) => readFileSync(new URL(relativePath, import.meta.url), 'utf8');

describe('Metrics Fluent Select styling contract', () => {
  it('does not attach legacy field chrome to Fluent Select roots', () => {
    const violations: string[] = [];

    for (const relativePath of metricsSelectSources) {
      const source = readSource(relativePath);
      source.split('<Select').slice(1).forEach((fragment, index) => {
        const boundaries = [fragment.indexOf('<option'), fragment.indexOf('</Select>')].filter((position) => position >= 0);
        const openingRegion = fragment.slice(0, boundaries.length ? Math.min(...boundaries) : 400);

        if (legacySelectRootClass.test(openingRegion)) {
          violations.push(`${relativePath} Select #${index + 1}`);
        }
      });
    }

    expect(violations).toEqual([]);
  });

  it('keeps descendant CSS away from the native select inside Fluent Select', () => {
    const css = readSource('../governance/styles/AgentOpsGovernance.module.css');

    expect(css).not.toMatch(/\.compactSelect\s+select/);
    expect(css).not.toMatch(/\.profileEditor(?:TitleRow|FieldRow)\s+select/);
    expect(css).not.toMatch(/\.metricFormGrid\s+select/);
  });

  it('limits Fluent Select helper classes to layout properties', () => {
    const css = readSource('../governance/styles/AgentOpsGovernance.module.css');

    for (const className of ['fluentTableSelect', 'fluentCompactSelect', 'fluentSignalContractSelect']) {
      const block = css.match(new RegExp(`\\.${className}\\s*\\{([^}]*)\\}`))?.[1] ?? '';

      expect(block, `${className} must exist`).not.toBe('');
      expect(block, `${className} must not redraw Fluent chrome`).not.toMatch(
        /(?:^|;)\s*(?:border(?:-[\w-]+)?|padding(?:-[\w-]+)?|background|height|min-height)\s*:/m
      );
    }
  });
});
