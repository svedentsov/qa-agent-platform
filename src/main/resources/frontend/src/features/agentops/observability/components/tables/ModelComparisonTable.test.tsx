import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { ModelComparisonTable } from './ModelComparisonTable';

describe('ModelComparisonTable', () => {
  it('sorts rows when clicking on column headers', async () => {
    const user = userEvent.setup();

    render(
      <ModelComparisonTable
        rows={[
          {
            modelName: 'beta-model',
            executions: 100,
            successRate: 98.1,
            totalCostUsd: 200,
            costPerExecutionUsd: 2,
            inputTokens: 1000,
            outputTokens: 800,
            avgLatencySec: 1.4,
            totalTokens: 1800,
          },
          {
            modelName: 'alpha-model',
            executions: 95,
            successRate: 99.5,
            totalCostUsd: 300,
            costPerExecutionUsd: 3,
            inputTokens: 900,
            outputTokens: 700,
            avgLatencySec: 1.1,
            totalTokens: 1600,
          },
        ]}
      />
    );

    const rowsInitially = screen.getAllByRole('row');
    expect(rowsInitially[1].textContent ?? '').toContain('alpha-model');

    await user.click(screen.getByRole('button', { name: /модель/i }));

    const rowsAfterSort = screen.getAllByRole('row');
    expect(rowsAfterSort[1].textContent ?? '').toContain('beta-model');
  });
});
