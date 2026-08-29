import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MetricsFilterBar } from './MetricsFilterBar';

afterEach(cleanup);

describe('MetricsFilterBar', () => {
  it('keeps primary filters visible and applies advanced filters from a focus-managed drawer', async () => {
    const user = userEvent.setup();
    const onApply = vi.fn();
    const { container } = render(
      <MetricsFilterBar
        resultCount={12}
        onApply={onApply}
        advancedFilters={<label>Источник <input aria-label="Источник метрик" /></label>}
      >
        <label>Поиск <input aria-label="Поиск метрик" /></label>
      </MetricsFilterBar>,
    );

    expect(screen.getByLabelText('Поиск метрик')).toBeTruthy();
    expect(screen.getByText('12 метрик')).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Дополнительные фильтры' }));
    const dialog = screen.getByRole('dialog', { name: 'Дополнительные фильтры' });
    expect(dialog).toBeTruthy();
    expect(screen.getByLabelText('Источник метрик')).toBeTruthy();
    await user.click(within(dialog).getByRole('button', { name: 'Применить' }));

    expect(onApply).toHaveBeenCalledOnce();
    expect(screen.queryByRole('dialog', { name: 'Дополнительные фильтры' })).toBeNull();
    expect(container.querySelector('[style]')).toBeNull();
  });
});
