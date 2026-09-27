import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import { PushEvaluatorRerunPicker } from './PushEvaluatorRerunPicker';
import type { PushEvaluatorResultSummaryItem } from './types';

vi.mock('./api', () => ({
  getPushEvaluatorResultsSummary: vi.fn(),
}));

const RUN_ID = '11111111-1111-4111-8111-111111111111';

const evaluator = (
  evaluatorCode: string,
  evaluatorName: string,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName,
  evaluatorDescription: null,
  familyCode: 'STYLE',
  scoreGroupId: 'OVERALL_QUALITY',
  expectedRows: 1,
  observedRows: 1,
  scoredRows: 1,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: 0,
  coveragePercent: 100,
  averageScore: 80,
  inputTokens: 0,
  outputTokens: 0,
  processingDurationMillis: 0,
  usageAvailable: false,
  status: 'COMPLETED',
});

describe('PushEvaluatorRerunPicker', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('requires an explicit type and returns only the selected evaluator', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 1,
      totalEvaluators: 2,
      items: [
        evaluator('CHECK-A', 'Проверка A'),
        evaluator('CHECK-B', 'Проверка B'),
      ],
    });
    const onRun = vi.fn();
    const onClose = vi.fn();
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <QueryClientProvider client={client}>
        <PushEvaluatorRerunPicker
          runId={RUN_ID}
          isOpen
          onClose={onClose}
          onRun={onRun}
        />
      </QueryClientProvider>,
    );

    const dialog = await screen.findByRole('dialog', {
      name: 'Выбрать тип проверки',
    });
    const selector = within(dialog).getByRole('combobox', {
      name: 'Тип проверки',
    }) as HTMLSelectElement;
    expect(selector.value).toBe('');
    expect(within(dialog).getByRole('button', {
      name: 'Запустить по аудиту',
    }).getAttribute('disabled')).not.toBeNull();
    fireEvent.change(selector, { target: { value: 'CHECK-B' } });
    fireEvent.click(within(dialog).getByRole('button', {
      name: 'Запустить по аудиту',
    }));

    expect(onRun).toHaveBeenCalledWith('CHECK-B');
    expect(onRun).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
    client.clear();
  });
});
