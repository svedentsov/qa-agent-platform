import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { AppHeaderLayoutProvider } from '../../../../components/containers/AppHeader';
import { AgentOpsGovernanceTemplate } from './AgentOpsGovernanceTemplate';

describe('AgentOpsGovernanceTemplate header toolbar placement', () => {
  afterEach(cleanup);

  it('can place compact page actions directly in the global header', () => {
    render(
      <AppHeaderLayoutProvider compact sticky>
        <AgentOpsGovernanceTemplate
          title="Качество поддержки"
          subtitle="Доменные оценки"
          toolbarInHeader
          toolbar={(
            <>
              <button type="button">Обновить</button>
              <button type="button">Запустить оценку</button>
            </>
          )}
        >
          <div>Содержимое</div>
        </AgentOpsGovernanceTemplate>
      </AppHeaderLayoutProvider>,
    );

    const header = screen.getByRole('heading', { name: 'Качество поддержки' })
      .closest('[data-app-page-header="true"]');
    const actions = header?.querySelector('[data-app-page-header-actions="true"]');

    expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header?.getAttribute('data-page-header-sticky')).toBe('true');
    expect(actions?.contains(screen.getByRole('button', { name: 'Обновить' }))).toBe(true);
    expect(actions?.contains(screen.getByRole('button', { name: 'Запустить оценку' }))).toBe(true);
    expect(document.querySelector('[data-metrics-page-toolbar="true"]')).toBeNull();
  });
});
