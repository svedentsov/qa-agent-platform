import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppPageHeader } from '../../components/fluent/AppPageHeader';
import { AgentsSectionShell, isAgentsSectionPath } from './AgentsSectionShell';

describe('AgentsSectionShell', () => {
  it('claims all destinations in the Agents sidebar group', () => {
    [
      '/agents',
      '/agents/builder',
      '/skills',
      '/skills/example-skill',
      '/agent-skill-curator',
      '/agent-doctor-health',
      '/agent-experience-memory',
      '/agent-learning',
      '/agent-learning/journey',
    ].forEach((path) => expect(isAgentsSectionPath(path)).toBe(true));

    expect(isAgentsSectionPath('/ai-agent-testing')).toBe(false);
    expect(isAgentsSectionPath('/agent-history')).toBe(false);
  });

  it('makes a regular page header compact and sticky by default', () => {
    render(
      <AgentsSectionShell>
        <AppPageHeader title="Агенты" description="Каталог агентов" />
      </AgentsSectionShell>,
    );

    const header = screen.getByRole('banner');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.getAttribute('data-page-header-sticky')).toBe('true');
  });
});
