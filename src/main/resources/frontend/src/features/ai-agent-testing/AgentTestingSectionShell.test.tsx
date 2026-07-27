import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppPageHeader } from '../../components/fluent/AppPageHeader';
import { AgentTestingSectionShell, isAgentTestingSectionPath } from './AgentTestingSectionShell';

describe('AgentTestingSectionShell', () => {
  it('claims sidebar destinations and contextual testing routes', () => {
    [
      '/ai-agent-testing',
      '/ai-agent-testing/scenarios/new',
      '/ai-agent-testing/runs/run-1/diagnostics',
      '/agent-runtime/task-workspaces',
      '/agentops/support-quality',
      '/agentops/run-inspector',
      '/agentops/evidence-trace',
      '/agentops/run-lineage',
      '/agentops/runs/run-1/review',
      '/agentops/runs/run-1/monitoring',
      '/agentops/runs/run-1/failure-diagnostics',
    ].forEach((path) => expect(isAgentTestingSectionPath(path)).toBe(true));

    expect(isAgentTestingSectionPath('/agents')).toBe(false);
    expect(isAgentTestingSectionPath('/agentops/metrics-hub')).toBe(false);
  });

  it('makes a regular page header compact and sticky by default', () => {
    render(
      <AgentTestingSectionShell>
        <AppPageHeader title="Тестирование агентов" description="Сценарии и прогоны" />
      </AgentTestingSectionShell>,
    );

    const header = screen.getByRole('banner');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.getAttribute('data-page-header-sticky')).toBe('true');
  });
});
