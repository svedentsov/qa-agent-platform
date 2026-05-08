import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it } from 'vitest';
import { BudgetCard } from './BudgetCard';

afterEach(() => {
  cleanup();
});

describe('BudgetCard', () => {
  it('renders configured limits and thresholds from backend data', async () => {
    const user = userEvent.setup();

    render(
      <BudgetCard
        budget={{
          monthlyBudgetUsd: 5000,
          usedBudgetUsd: 1250,
          usagePercent: 25,
          monthlyTokenBudget: 1000000,
          usedTokens: 250000,
          tokenUsagePercent: 25,
          warningThresholdPercent: 75,
          criticalThresholdPercent: 90,
          budgetSource: 'configured',
        }}
      />
    );

    expect(screen.getByText('Общий бюджет за месяц')).toBeTruthy();
    expect(screen.getByText('$5,000.00')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Показать настройки бюджетов' }));

    expect(screen.getByText('Источник бюджета: конфигурация')).toBeTruthy();
    expect(screen.getByText('Порог предупреждения: 75%')).toBeTruthy();
    expect(screen.getByText('Порог критичности: 90%')).toBeTruthy();
  });

  it('shows absent limits explicitly instead of drawing fake budgets', () => {
    render(
      <BudgetCard
        budget={{
          monthlyBudgetUsd: 0,
          usedBudgetUsd: 1250,
          usagePercent: 0,
          monthlyTokenBudget: 0,
          usedTokens: 250000,
          tokenUsagePercent: 0,
          warningThresholdPercent: 75,
          criticalThresholdPercent: 90,
          budgetSource: 'not_configured',
        }}
      />
    );

    expect(screen.getAllByText('Не настроен')).toHaveLength(2);
  });
});
