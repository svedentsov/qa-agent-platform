import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AgentRunsTable } from './AgentRunsTable';

afterEach(() => {
  cleanup();
});

describe('AgentRunsTable', () => {
  it('toggles sort direction for selected column', async () => {
    const user = userEvent.setup();

    render(
      <AgentRunsTable
        rows={[
          {
            runId: 'r1',
            startedAt: '2026-04-23T10:00:00.000Z',
            agentName: 'Alpha Agent',
            agentLevel: 'L4',
            modelName: 'gpt-4o',
            status: 'SUCCESS',
            inputTokens: 100,
            outputTokens: 80,
            durationMs: 1500,
            retryCount: 0,
            verdict: 'ACCEPT',
            totalTokens: 180,
            costUsd: 0.1,
            baselineCostDeltaPercent: -5.3,
          },
          {
            runId: 'r2',
            startedAt: '2026-04-23T11:00:00.000Z',
            agentName: 'Beta Agent',
            agentLevel: 'L5',
            modelName: 'gpt-4.1',
            status: 'SUCCESS',
            inputTokens: 120,
            outputTokens: 90,
            durationMs: 1400,
            retryCount: 1,
            verdict: 'ACCEPT',
            totalTokens: 210,
            costUsd: 0.2,
            baselineCostDeltaPercent: 3.2,
          },
        ]}
      />
    );

    const rowsInitially = screen.getAllByRole('row');
    expect(rowsInitially[1].textContent ?? '').toContain('Beta Agent');

    const sortableHeaders = screen.getAllByRole('button');
    await user.click(sortableHeaders[1]);
    await user.click(sortableHeaders[1]);

    const rowsAfterSortAsc = screen.getAllByRole('row');
    expect(rowsAfterSortAsc[1].textContent ?? '').toContain('Alpha Agent');
  });

  it('applies drill-down filter and allows resetting it', async () => {
    const user = userEvent.setup();
    const onClearFilter = vi.fn();

    render(
      <AgentRunsTable
        rows={[
          {
            runId: 'r1',
            startedAt: '2026-04-23T10:00:00.000Z',
            agentName: 'Alpha Agent',
            agentLevel: 'L4',
            modelName: 'gpt-4o',
            status: 'SUCCESS',
            durationMs: 1200,
          },
          {
            runId: 'r2',
            startedAt: '2026-04-23T11:00:00.000Z',
            agentName: 'Beta Agent',
            agentLevel: 'L5',
            modelName: 'gpt-4.1',
            status: 'FAILED',
            durationMs: 1800,
          },
        ]}
        filter={{ label: 'Only L4', agentLevel: 'L4' }}
        onClearFilter={onClearFilter}
      />
    );

    const rows = screen.getAllByRole('row');
    expect(rows).toHaveLength(2);
    expect(rows[1].textContent ?? '').toContain('Alpha Agent');

    const resetButton = document.querySelector('button[class*="secondaryButton"]') as HTMLButtonElement | null;
    expect(resetButton).not.toBeNull();
    await user.click(resetButton!);
    expect(onClearFilter).toHaveBeenCalledTimes(1);
  });

  it('exposes aria-sort state for active sorted column', async () => {
    const user = userEvent.setup();

    render(
      <AgentRunsTable
        rows={[
          {
            runId: 'r1',
            startedAt: '2026-04-23T10:00:00.000Z',
            agentName: 'Alpha Agent',
            agentLevel: 'L4',
            modelName: 'gpt-4o',
            status: 'SUCCESS',
          },
          {
            runId: 'r2',
            startedAt: '2026-04-23T11:00:00.000Z',
            agentName: 'Beta Agent',
            agentLevel: 'L5',
            modelName: 'gpt-4.1',
            status: 'FAILED',
          },
        ]}
      />
    );

    const modelHeaderButton = screen.getAllByRole('button')[3];
    await user.click(modelHeaderButton);

    const modelHeader = screen.getAllByRole('columnheader')[3];
    expect(modelHeader.getAttribute('aria-sort')).toBe('descending');
  });

  it('shows placeholders for missing group and model values', () => {
    render(
      <AgentRunsTable
        rows={[
          {
            runId: 'r1',
            startedAt: '2026-04-23T10:00:00.000Z',
            agentName: 'Alpha Agent',
            agentLevel: '',
            modelName: '   ',
            status: 'SUCCESS',
          },
        ]}
      />
    );

    const cells = screen.getAllByRole('row')[1].querySelectorAll('td');
    expect(cells[2].textContent).toBe('-');
    expect(cells[3].textContent).toBe('-');
  });
});
