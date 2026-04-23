import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { KpiSection } from './KpiSection';

describe('KpiSection', () => {
  it('renders loading, error and empty states', async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();

    const { rerender } = render(<KpiSection kpis={[]} isLoading />);
    expect(screen.getByText(/KPI/i)).toBeTruthy();

    rerender(<KpiSection kpis={[]} errorMessage="network error" onRetry={onRetry} />);
    await user.click(screen.getByRole('button'));
    expect(onRetry).toHaveBeenCalledTimes(1);

    rerender(<KpiSection kpis={[]} />);
    expect(screen.getByText(/KPI/i)).toBeTruthy();
  });

  it('renders KPI cards in one compact row container', () => {
    const { container } = render(
      <KpiSection
        kpis={[
          {
            key: 'totalCost',
            title: 'Total Cost',
            value: 24678.42,
            formattedValue: '$24,678.42',
            unit: 'USD',
            deltaPercent: 18.6,
            deltaDirection: 'up',
          },
        ]}
      />
    );

    expect(container.querySelector('section')?.className).toBe(styles.kpiGrid);
    expect(screen.getByText('Total Cost')).toBeTruthy();
    expect(screen.getByText('$24,678.42')).toBeTruthy();
  });
});
