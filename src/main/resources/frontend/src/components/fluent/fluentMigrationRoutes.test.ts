import { describe, expect, it } from 'vitest';
import { isFluentMigrationPath } from './fluentMigrationRoutes';

describe('Fluent migration route scope', () => {
  it.each([
    '/schedule',
    '/schedule/failures',
    '/design-system',
    '/agentops/metrics-hub',
    '/agents/example/testbench',
    '/ai-agent-testing/scenarios',
    '/agent-runtime/task-workspaces',
    '/agentops/runs/run-1/monitoring',
    '/users',
    '/users/example',
    '/access',
    '/audit',
  ])('includes target route %s', (pathname) => {
    expect(isFluentMigrationPath(pathname)).toBe(true);
  });

  it.each([
    '/',
    '/chat',
    '/knowledge',
    '/tms',
    '/issues',
    '/models',
    '/integrations',
    '/pipelines',
    '/prompts',
    '/agents',
    '/skills',
    '/skills/example',
    '/agent-history',
    '/agentops/governance',
  ])('keeps non-target route %s outside the Fluent boundary', (pathname) => {
    expect(isFluentMigrationPath(pathname)).toBe(false);
  });
});
