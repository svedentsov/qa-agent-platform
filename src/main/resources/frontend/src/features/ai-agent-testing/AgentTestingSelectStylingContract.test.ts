import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

const testingRouteSources = [
  './AIAgentTestingPage.tsx',
  './AIAgentTestingScenariosPage.tsx',
  '../agentops/scenario-builder/pages/ScenarioBuilderPage.tsx',
  './AgentRuntimeTrajectoriesPage.tsx',
  './components/TrajectoryWorkspace.tsx',
  './AgentPostRunReviewsPage.tsx',
  './AgentRuntimeTaskBoardPage.tsx',
  './components/TaskBoardLayoutPanels.tsx',
  './AgentTaskWorkspacesPage.tsx',
  '../agentops/scenario-library/pages/ScenarioLibraryPage.tsx',
  '../agentops/scenario-coverage-matrix/pages/ScenarioCoverageMatrixPage.tsx',
  '../agentops/governance/pages/SupportQualityPage.tsx',
  './AIAgentTestingScenarioDetailPage.tsx',
  './AIAgentTestingRunDetailPage.tsx',
  './components/RunDetailPanels.tsx',
  './AIAgentTestingRuntimeDiagnosticsPage.tsx',
  './components/RuntimeDiagnosticsMainPanels.tsx',
  './AIAgentTestingComparePage.tsx',
  '../agentops/scenario-release-approval/pages/ScenarioReleaseApprovalPage.tsx',
  '../agentops/governance/pages/RunInspectorPage.tsx',
  '../agentops/governance/pages/EvidenceTracePage.tsx',
  '../agentops/governance/pages/RunLineagePage.tsx',
  '../agentops/governance/pages/FailureDiagnosticsPage.tsx',
  '../agentops/governance/pages/RunMonitoringPage.tsx',
  '../agentops/governance/pages/RunReviewDetailsPage.tsx',
] as const;

const testingRouteCss = [
  './AgentPostRunReviewsPage.module.css',
  './AgentRuntimeTaskBoardPage.module.css',
  './AgentTaskWorkspacesPage.module.css',
  './AIAgentTestingRuntimeDiagnosticsPage.module.css',
  '../agentops/scenario-builder/styles/ScenarioBuilderPage.module.css',
  '../agentops/scenario-library/styles/ScenarioLibraryPage.module.css',
  '../agentops/scenario-coverage-matrix/styles/ScenarioCoverageMatrixPage.module.css',
] as const;

const governanceCssPath = '../agentops/governance/styles/AgentOpsGovernance.module.css';
const forbiddenChromeProperty = /(?:^|;)\s*(?:border(?:-[\w-]+)?|padding(?:-[\w-]+)?|background(?:-[\w-]+)?|height|min-height)\s*:/m;
const readSource = (relativePath: string) => readFileSync(new URL(relativePath, import.meta.url), 'utf8');

describe('Agent testing Fluent Select styling contract', () => {
  it('uses Fluent Select for every dropdown in the testing route tree', () => {
    const violations = testingRouteSources.flatMap((relativePath) => {
      const source = readSource(relativePath);
      return /<select\b|<Dropdown\b|<Combobox\b/.test(source) ? [relativePath] : [];
    });

    expect(violations).toEqual([]);
  });

  it('does not attach legacy field chrome to Fluent Select roots', () => {
    const violations: string[] = [];

    for (const relativePath of testingRouteSources) {
      const source = readSource(relativePath);
      [...source.matchAll(/<Select\b([\s\S]*?)(?=<option|<\/Select>)/g)].forEach((match, index) => {
        const openingRegion = match[1];
        const className = openingRegion.match(/className=\{styles\.([\w]+)\}/)?.[1];

        if (className && !/^fluent[\w]*Select$/.test(className)) {
          violations.push(`${relativePath} Select #${index + 1}: ${className}`);
        }
      });
    }

    expect(violations).toEqual([]);
  });

  it('keeps descendant CSS away from the native select inside Fluent Select', () => {
    const violations = testingRouteCss.flatMap((relativePath) => {
      const css = readSource(relativePath);
      return [...css.matchAll(/\.[\w-]+\s+select\b/g)].map((match) => `${relativePath}: ${match[0]}`);
    });
    const governanceCss = readSource(governanceCssPath);

    expect(violations).toEqual([]);
    expect(governanceCss).not.toMatch(/\.evidenceTrace(?:GraphControls|TableControls|Pagination)\s+select\b/);
    expect(governanceCss).not.toMatch(/\.runReviewReviewerGrid\s+select\b/);
  });

  it('limits Fluent Select helper rules to layout properties', () => {
    const violations: string[] = [];

    for (const relativePath of [...testingRouteCss, governanceCssPath]) {
      const css = readSource(relativePath);
      for (const match of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
        const selector = match[1].trim();
        const declarations = match[2];

        if ((selector.includes(':global(.fui-Select)') || /\.fluent[\w-]*Select\b/.test(selector)) && forbiddenChromeProperty.test(declarations)) {
          violations.push(`${relativePath}: ${selector}`);
        }
      }
    }

    expect(violations).toEqual([]);
  });
});
