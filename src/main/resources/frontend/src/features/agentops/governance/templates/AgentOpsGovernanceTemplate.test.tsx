import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { AgentOpsGovernanceTemplate } from './AgentOpsGovernanceTemplate';

describe('AgentOpsGovernanceTemplate', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders page shell without governance tabs', () => {
    render(
      <AgentOpsGovernanceTemplate title="Metrics Hub" subtitle="Scorecard overview">
        <div>Dashboard content</div>
      </AgentOpsGovernanceTemplate>
    );

    expect(screen.getByRole('heading', { name: 'Metrics Hub' })).toBeTruthy();
    expect(screen.getByText('Dashboard content')).toBeTruthy();
    expect(screen.queryByRole('navigation', { name: /AgentOps/ })).toBeNull();
  });
});
