import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { MetricsSectionShell } from '../../navigation/MetricsSectionShell';
import { AgentOpsGovernanceTemplate } from './AgentOpsGovernanceTemplate';

describe('AgentOpsGovernanceTemplate', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders page shell without governance tabs', () => {
    render(
      <AgentOpsGovernanceTemplate title="Центр метрик" subtitle="Обзор скоркард">
        <div>Dashboard content</div>
      </AgentOpsGovernanceTemplate>
    );

    expect(screen.getByRole('heading', { name: 'Центр метрик' })).toBeTruthy();
    expect(screen.getByText('Dashboard content')).toBeTruthy();
    expect(screen.queryByRole('navigation', { name: /AgentOps/ })).toBeNull();
  });

  it('uses the global compact sticky header inside the Metrics section', () => {
    render(
      <MetricsSectionShell>
        <AgentOpsGovernanceTemplate
          title="Центр метрик"
          subtitle="Обзор скоркард"
          meta={<span>Период: 7 дней</span>}
          toolbar={<button type="button">Обновить</button>}
        >
          <div>Dashboard content</div>
        </AgentOpsGovernanceTemplate>
      </MetricsSectionShell>
    );

    const title = screen.getByRole('heading', { name: 'Центр метрик' });
    const header = title.closest('[data-app-page-header="true"]');
    const actions = header?.querySelector('[data-app-page-header-actions="true"]');

    expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header?.getAttribute('data-page-header-sticky')).toBe('true');
    expect(actions?.contains(screen.getByText('Период: 7 дней'))).toBe(true);
    expect(actions?.contains(screen.getByRole('button', { name: 'Обновить' }))).toBe(false);
    expect(
      document.querySelector('[data-metrics-page-toolbar="true"]')
        ?.contains(screen.getByRole('button', { name: 'Обновить' }))
    ).toBe(true);
  });

  it('keeps the stacked non-sticky layout outside the Metrics section', () => {
    render(
      <AgentOpsGovernanceTemplate title="Другая страница" subtitle="Описание">
        <div>Content</div>
      </AgentOpsGovernanceTemplate>
    );

    const header = screen.getByRole('heading', { name: 'Другая страница' })
      .closest('[data-app-page-header="true"]');

    expect(header?.getAttribute('data-page-header-layout')).toBe('stacked');
    expect(header?.getAttribute('data-page-header-sticky')).toBeNull();
  });
});
