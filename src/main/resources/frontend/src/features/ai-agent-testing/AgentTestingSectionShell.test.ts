import { describe, expect, it } from 'vitest';
import { isAgentTestingSectionPath } from './AgentTestingSectionShell';

describe('isAgentTestingSectionPath', () => {
  it.each([
    '/ai-agent-testing',
    '/ai-agent-testing/scenarios/new',
    '/ai-agent-testing/runs/run-1/diagnostics',
    '/agent-runtime/task-workspaces',
    '/agentops/support-quality',
    '/agentops/run-inspector',
    '/agentops/runs/run-1/review',
    '/agentops/runs/run-1/monitoring',
    '/agentops/runs/run-1/failure-diagnostics',
  ])('includes %s', (pathname) => {
    expect(isAgentTestingSectionPath(pathname)).toBe(true);
  });

  it.each(['/users', '/agents', '/agentops/metrics-hub'])('excludes %s', (pathname) => {
    expect(isAgentTestingSectionPath(pathname)).toBe(false);
  });
});
