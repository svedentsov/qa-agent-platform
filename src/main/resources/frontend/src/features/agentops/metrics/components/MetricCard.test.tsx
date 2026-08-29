import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MetricCard } from './MetricCard';

describe('MetricCard', () => {
  afterEach(cleanup);

  it('distinguishes zero, no data, not calculated, stale and error states', () => {
    render(
      <div>
        <MetricCard title="Нулевое значение" value={0} state="zero" />
        <MetricCard title="Нет выборки" state="no-data" />
        <MetricCard title="Ожидает расчёта" state="not-calculated" />
        <MetricCard title="Устаревший срез" value="42" state="stale" />
        <MetricCard title="Ошибка источника" state="error" />
      </div>
    );

    const zeroCard = screen.getByText('Нулевое значение').closest('article');
    const noDataCard = screen.getByText('Нет выборки').closest('article');
    expect(zeroCard).not.toBeNull();
    expect(noDataCard).not.toBeNull();
    expect(within(zeroCard as HTMLElement).getByText('0')).toBeTruthy();
    expect(within(zeroCard as HTMLElement).queryByText('Нет данных')).toBeNull();
    expect(within(noDataCard as HTMLElement).getAllByText('Нет данных').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Не рассчитано').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Устарело').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Ошибка данных').length).toBeGreaterThan(0);
  });

  it('renders an interactive metric as a native pressed button', () => {
    const onClick = vi.fn();
    render(<MetricCard title="Выбранная метрика" value="97%" active onClick={onClick} />);

    const card = screen.getByRole('button', { name: 'Выбранная метрика' });
    expect(card.getAttribute('aria-pressed')).toBe('true');
    fireEvent.click(card);
    expect(onClick).toHaveBeenCalledOnce();
  });
});
