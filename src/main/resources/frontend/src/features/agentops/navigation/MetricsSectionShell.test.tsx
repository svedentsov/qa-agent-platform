import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { FluentProvider, webLightTheme } from '@fluentui/react-components';
import { describe, expect, it } from 'vitest';
import { RouterProvider } from '../../../hooks/useRouter';
import { isMetricsSectionPath, MetricsSectionShell } from './MetricsSectionShell';

const renderShell = () => render(
  <FluentProvider theme={webLightTheme}>
    <RouterProvider>
      <MetricsSectionShell>
        <div>Содержимое страницы</div>
      </MetricsSectionShell>
    </RouterProvider>
  </FluentProvider>,
);

describe('MetricsSectionShell', () => {
  it('groups metric routes without claiming agent-testing routes', () => {
    expect(isMetricsSectionPath('/agentops/signal-contracts')).toBe(true);
    expect(isMetricsSectionPath('/agentops/security-compliance')).toBe(true);
    expect(isMetricsSectionPath('/agentops/support-quality')).toBe(false);
  });

  it('marks the current direction and navigates from the local route picker', async () => {
    window.history.replaceState({}, '', '/agentops/raw-signals');
    const user = userEvent.setup();
    renderShell();

    expect(screen.getByRole('link', { name: 'Сигналы и контракты' }).getAttribute('aria-current')).toBe('page');
    const destinationSelect = screen.getByRole('combobox', { name: 'Страница направления метрик' });
    expect(destinationSelect.tagName).toBe('SELECT');
    expect((destinationSelect as HTMLSelectElement).value).toBe('/agentops/raw-signals');

    await user.selectOptions(destinationSelect, '/agentops/signal-contracts');

    expect(window.location.pathname).toBe('/agentops/signal-contracts');
  });
});
