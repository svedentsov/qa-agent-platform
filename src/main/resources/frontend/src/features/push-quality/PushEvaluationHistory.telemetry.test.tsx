import { fireEvent, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import {
  getPushApi,
  historyItem,
  project,
  renderPage,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushEvaluationHistory input telemetry', () => {
  it('shows total file rows and actually completed checks', async () => {
    pushApi.listPushEvaluationHistory.mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: PUSH_QUALITY_PAGE_LIMITS.history.uiDefault,
      totalItems: 1,
      totalPages: 1,
      items: [{
        ...historyItem,
        totalRows: 258,
        processedRows: 17,
        totalChecks: 19_350,
        completedChecks: 321,
      }],
    });
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    renderPage();

    await screen.findByRole('table', { name: 'История проверок push-контента' });
    const row = document.querySelector<HTMLElement>(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    const rowsCell = row?.querySelector<HTMLElement>(
      '[data-column-key="totalRows"]',
    );
    const checksCell = row?.querySelector<HTMLElement>(
      '[data-column-key="completedChecks"]',
    );
    expect(rowsCell?.textContent).toBe('258');
    expect(checksCell?.textContent).toBe('321');

    fireEvent.mouseEnter(rowsCell?.firstElementChild as HTMLElement);
    const rowsTooltip = await screen.findByRole('tooltip', {
      name: /Строки файла/,
    });
    expect(within(rowsTooltip).getByText('Проверено:')
      .nextElementSibling?.textContent).toBe('17');
    expect(within(rowsTooltip).getByText('Всего:')
      .nextElementSibling?.textContent).toBe('258');
    fireEvent.mouseLeave(rowsCell?.firstElementChild as HTMLElement);

    fireEvent.mouseEnter(checksCell?.firstElementChild as HTMLElement);
    const checksTooltip = await screen.findByRole('tooltip', {
      name: /^Проверки/,
    });
    expect(within(checksTooltip).getByText('Выполнено:')
      .nextElementSibling?.textContent).toBe('321');
    expect(within(checksTooltip).getByText('Всего:')
      .nextElementSibling?.textContent).toBe('19 350');
  });

  it('shows average check time without exposing legacy prompt-eval rate', async () => {
    pushApi.listPushEvaluationHistory.mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: PUSH_QUALITY_PAGE_LIMITS.history.uiDefault,
      totalItems: 1,
      totalPages: 1,
      items: [{
        ...historyItem,
        llmLifecycleTimingCallCount: 0,
        llmAverageProviderTotalMillis: null,
        llmAverageProviderLoadMillis: null,
        llmMaximumProviderLoadMillis: null,
        llmAverageEffectiveInputMillis: null,
        llmAverageWarmInputMillis: null,
        llmEffectiveInputTokensPerSecond: null,
        llmWarmInputTokensPerSecond: null,
      }],
    });
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    renderPage();

    await screen.findByRole('table', { name: 'История проверок push-контента' });
    const row = document.querySelector<HTMLElement>(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    const speedCell = row?.querySelector<HTMLElement>(
      '[data-column-key="llmAverageLatencyMillis"]',
    );
    expect(speedCell?.textContent).toBe('131 мс');
    const speedTrigger = speedCell?.querySelector<HTMLElement>(
      '[data-table-cell-tooltip-owner="true"]',
    );
    expect(speedTrigger).toBeTruthy();
    fireEvent.mouseEnter(speedTrigger as HTMLElement);
    const tooltip = await screen.findByRole('tooltip', {
      name: /Обработка запроса и ответа/,
    });
    expect(tooltip.textContent?.replace(/\s/g, ''))
      .toContain('Всреднемнаоднупроверку:131мс');
    expect(tooltip.textContent).toContain(
      'В этом старом запуске время обработки входящих запросов не измерялось.',
    );
    expect(tooltip.textContent).not.toContain('Prompt eval');
    expect(tooltip.textContent).not.toContain('TPS');
    expect(tooltip.textContent?.replace(/\s/g, ''))
      .toContain('Созданиеответа:600мс·356,7ток/с');
  });
});
