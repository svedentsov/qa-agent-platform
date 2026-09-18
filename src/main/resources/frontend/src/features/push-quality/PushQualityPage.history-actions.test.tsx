import {
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { PushEvaluationHistoryItem } from './types';
import {
  completed,
  confirmActionMock,
  getPushApi,
  historyItem,
  openRunTab,
  project,
  renderPage,
  started,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage history actions and settings', () => {
  it('shows file-wide check progress and concise status labels', async () => {
    const notStartedItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000091',
      sourceFilename: 'not-started.csv',
      status: 'UPLOADED',
      progress: 0,
      totalRows: 1234,
      processedRows: 0,
      completedChecks: 0,
      totalChecks: 62_934,
      startedAt: null,
      completedAt: null,
    };
    const runningItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000092',
      sourceFilename: 'running.csv',
      status: 'EVALUATING',
      progress: 10 / 80,
      totalRows: 80,
      processedRows: 10,
      completedChecks: 1081,
      totalChecks: 4080,
      completedAt: null,
    };
    const completedItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000093',
      sourceFilename: 'completed.csv',
      status: 'COMPLETED',
      progress: 1,
      totalRows: 1234,
      processedRows: 1234,
      completedChecks: 62_934,
      totalChecks: 62_934,
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 3,
      totalPages: 1,
      items: [notStartedItem, runningItem, completedItem],
    });

    renderPage();

    const fileLink = await screen.findByRole('link', {
      name: 'not-started.csv',
    });
    expect(fileLink.className).toContain('historyFileLink');
    const row = (runId: string) => document.querySelector<HTMLElement>(
      `[data-table-row="true"][data-row-id="${runId}"]`,
    );
    const checks = (runId: string) => row(runId)
      ?.querySelector<HTMLElement>('[data-column-key="completedChecks"]')
      ?.textContent?.replace(/\s/g, '');
    const rows = (runId: string) => row(runId)
      ?.querySelector<HTMLElement>('[data-column-key="totalRows"]')
      ?.textContent?.replace(/\s/g, '');
    const status = (runId: string) => row(runId)
      ?.querySelector<HTMLElement>('[data-column-key="status"]')
      ?.textContent?.trim();

    expect(checks(notStartedItem.runId)).toBe('0');
    expect(checks(runningItem.runId)).toBe('1081');
    expect(checks(completedItem.runId)).toBe('62934');
    expect(rows(notStartedItem.runId)).toBe('1234');
    expect(rows(runningItem.runId)).toBe('80');
    expect(rows(completedItem.runId)).toBe('1234');
    expect(status(notStartedItem.runId)).toBe('Ожидает');
    expect(status(runningItem.runId)).toBe('26%');
    const runningProgress = row(runningItem.runId)
      ?.querySelector<HTMLElement>('[data-column-key="status"]')
      ?.querySelector<HTMLElement>('[role="progressbar"]');
    expect(runningProgress).toBeTruthy();
    expect(runningProgress?.getAttribute('aria-label')).toBe('Проверка: 26%');
    expect(runningProgress?.getAttribute('aria-valuenow')).toBe('26');
    expect(runningProgress?.className).toMatch(/miniProgress/);
    expect(runningProgress?.querySelector('[class*="miniProgressBar"]'))
      .toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Проверок' })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Время' })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Токены' })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Цена' })).toBeTruthy();
    expect(row(runningItem.runId)
      ?.querySelector('[data-column-key="llmCallCount"]')).toBeNull();
  });

  it('renders an evaluating audit with the shared test-case progress bar', async () => {
    const runningItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000094',
      sourceFilename: 'evaluating.xlsx',
      status: 'EVALUATING',
      progress: 0.25,
      totalRows: 80,
      processedRows: 20,
      completedChecks: 1020,
      totalChecks: 4080,
      totalScore: 73.4,
      durationMillis: 80_000,
      startedAt: '2026-07-27T12:00:00Z',
      updatedAt: '2026-07-27T12:01:00Z',
      completedAt: null,
    };
    const stalledItem: PushEvaluationHistoryItem = {
      ...runningItem,
      runId: '20000000-0000-0000-0000-000000000095',
      sourceFilename: 'stalled.xlsx',
      durationMillis: 300_000,
    };
    const baselineItemOne: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000096',
      sourceFilename: 'baseline-one.xlsx',
      completedChecks: 2040,
      totalChecks: 2040,
      durationMillis: 120_000,
      createdAt: '2026-07-27T11:54:00Z',
      startedAt: '2026-07-27T11:55:00Z',
      updatedAt: '2026-07-27T11:57:00Z',
      completedAt: '2026-07-27T11:57:00Z',
    };
    const baselineItemTwo: PushEvaluationHistoryItem = {
      ...baselineItemOne,
      runId: '20000000-0000-0000-0000-000000000097',
      sourceFilename: 'baseline-two.xlsx',
      createdAt: '2026-07-27T11:51:00Z',
      startedAt: '2026-07-27T11:52:00Z',
      updatedAt: '2026-07-27T11:54:00Z',
      completedAt: '2026-07-27T11:54:00Z',
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 4,
      totalPages: 1,
      items: [runningItem, stalledItem, baselineItemOne, baselineItemTwo],
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockImplementation(async runId => ({
      ...started,
      runId,
      status: 'EVALUATING',
      progress: 0.25,
      totalRows: 80,
      processedRows: 20,
      job: {
        status: runId === stalledItem.runId ? 'PAUSED' : 'CLAIMED',
        checkpointRowNumber: 20,
        attemptCount: 1,
        nextAttemptAt: null,
        pauseRequestedAt: runId === stalledItem.runId
          ? '2026-07-27T12:01:00Z'
          : null,
        failureCode: null,
      },
    }));

    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    await screen.findByText('evaluating.xlsx');
    const historyRow = document.querySelector<HTMLElement>(
      `[data-table-row="true"][data-row-id="${runningItem.runId}"]`,
    );
    const statusCell = historyRow?.querySelector<HTMLElement>(
      '[data-column-key="status"]',
    );
    expect(statusCell).toBeTruthy();
    expect(within(statusCell as HTMLElement).getByText('25%')).toBeTruthy();

    const progress = within(statusCell as HTMLElement).getByRole(
      'progressbar',
      { name: 'Проверка: 25%' },
    );
    expect(progress.getAttribute('aria-valuenow')).toBe('25');
    expect(progress.className).toMatch(/miniProgress/);
    expect(progress.className).toMatch(/historyStatusProgress/);
    expect(progress.querySelector('[class*="miniProgressBar"]')).toBeTruthy();
    expect(progress.querySelector('[style]')).toBeNull();

    fireEvent.mouseEnter(progress);
    const progressTooltip = tooltipRoot.querySelector<HTMLElement>(
      '[class*="progressTooltipPortal"][role="tooltip"]',
    );
    expect(progressTooltip).toBeTruthy();
    const progressTooltipText = progressTooltip?.textContent
      ?.replace(/\s+/g, ' ');
    expect(progressTooltipText).toContain('Строки: 20 из 80');
    expect(progressTooltipText).toContain('Проверки: 1 020 из 4 080');

    fireEvent.mouseLeave(progress);
    const durationCell = historyRow?.querySelector<HTMLElement>(
      '[data-column-key="durationMillis"]',
    );
    expect(durationCell).toBeTruthy();
    const durationTrigger = within(durationCell as HTMLElement)
      .getByText('00:01:20')
      .parentElement;
    expect(durationTrigger).toBeTruthy();
    fireEvent.mouseEnter(durationTrigger as HTMLElement);
    const durationTooltip = tooltipRoot.querySelector<HTMLElement>(
      '[class*="tooltipContent"][role="tooltip"][aria-hidden="false"]',
    );
    expect(durationTooltip).toBeTruthy();
    const durationTooltipText = durationTooltip?.textContent
      ?.replace(/\s+/g, ' ');
    expect(durationTooltipText).toContain(
      'Прогноз по средней скорости предыдущих завершённых аудитов.',
    );
    expect(durationTooltipText).toContain('Выборка:2 ауд. · 4 080 проверок');
    expect(durationTooltipText).toContain('Средняя скорость:17,0 проверок/с');
    expect(durationTooltipText).toContain('Ожидаемая длительность:≈ 00:04:00');
    expect(durationTooltipText).toContain('Расчётное завершение:≈');
    expect(durationTooltipText).toContain('До завершения:≈ 00:02:40');

    fireEvent.mouseLeave(durationTrigger as HTMLElement);
    const stalledRow = document.querySelector<HTMLElement>(
      `[data-table-row="true"][data-row-id="${stalledItem.runId}"]`,
    );
    const stalledStatusCell = stalledRow?.querySelector<HTMLElement>(
      '[data-column-key="status"]',
    );
    expect(stalledStatusCell).toBeTruthy();
    await waitFor(() => {
      expect(within(stalledStatusCell as HTMLElement).getByText('На паузе'))
        .toBeTruthy();
    });
    const pausedProgress = within(stalledStatusCell as HTMLElement).getByRole(
      'progressbar',
      { name: 'На паузе: 25%' },
    );
    expect(within(stalledStatusCell as HTMLElement).getByText('25%'))
      .toBeTruthy();
    expect(pausedProgress.querySelector('[class*="progressPaused"]'))
      .toBeTruthy();

    fireEvent.mouseEnter(pausedProgress);
    const pausedTooltip = Array.from(tooltipRoot.querySelectorAll<HTMLElement>(
      '[class*="progressTooltipPortal"][role="tooltip"]',
    )).find(element => element.textContent?.includes('Состояние: На паузе'));
    expect(pausedTooltip).toBeTruthy();
    expect(pausedTooltip?.className).toMatch(/visible/);
    fireEvent.mouseLeave(pausedProgress);

    const stalledDurationCell = stalledRow?.querySelector<HTMLElement>(
      '[data-column-key="durationMillis"]',
    );
    expect(stalledDurationCell).toBeTruthy();
    const stalledDurationTrigger = within(stalledDurationCell as HTMLElement)
      .getByText('00:05:00')
      .parentElement;
    expect(stalledDurationTrigger).toBeTruthy();
    fireEvent.mouseEnter(stalledDurationTrigger as HTMLElement);
    const stalledTooltip = tooltipRoot.querySelector<HTMLElement>(
      '[class*="tooltipContent"][role="tooltip"][aria-hidden="false"]',
    );
    const stalledTooltipText = stalledTooltip?.textContent
      ?.replace(/\s+/g, ' ');
    expect(stalledTooltipText).toContain('Ожидаемая длительность:≈ 00:04:00');
    expect(stalledTooltipText).toContain('Прогноз превышен:00:01:00');
    expect(stalledTooltipText).toContain('Без прогресса:00:04:00');
    expect(stalledTooltipText).not.toContain('До завершения:');

    const scoreCell = historyRow?.querySelector<HTMLElement>(
      '[data-column-key="totalScore"]',
    );
    expect(scoreCell).toBeTruthy();
    expect(within(scoreCell as HTMLElement).getByText('73.40')).toBeTruthy();
  });

  it('keeps created and updated columns free of tooltips', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );

    const historyRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();

    for (const key of ['createdAt', 'updatedAt']) {
      const cell = historyRow?.querySelector<HTMLElement>(
        `[data-column-key="${key}"]`,
      );
      expect(cell).toBeTruthy();
      fireEvent.mouseEnter(cell as HTMLElement);
      expect(cell?.getAttribute('title')).toBeNull();
    }

    expect(tooltipRoot.textContent).not.toContain('Дата и время создания аудита.');
    expect(tooltipRoot.textContent).not.toContain(
      'Дата и время последнего обновления аудита.',
    );
  });

  it('shows history filters inline between the toolbar and table', async () => {
    renderPage();

    await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );
    const filterButton = screen.getByRole('button', {
      name: 'Фильтры текущей страницы',
    });
    const historyToolbar = filterButton.closest('[data-table-toolbar="true"]');
    expect(historyToolbar?.getAttribute('data-table-toolbar-layout')).toBe(
      'table',
    );
    const primaryControls = historyToolbar?.querySelector(
      '[data-table-toolbar-primary-controls="true"]',
    );
    const trailingActions = historyToolbar?.querySelector(
      '[data-table-toolbar-actions="true"]',
    );
    const sortButton = within(historyToolbar as HTMLElement).getByRole('button', {
      name: 'Столбец сортировки: Создано. Открыть список столбцов',
    });
    expect(primaryControls?.contains(filterButton)).toBe(true);
    expect(primaryControls?.contains(sortButton)).toBe(false);
    expect(trailingActions?.contains(sortButton)).toBe(true);
    expect(filterButton.getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByRole('region', {
      name: 'Фильтры истории аудитов',
    })).toBeNull();

    fireEvent.click(filterButton);

    const filterPanel = screen.getByRole('region', {
      name: 'Фильтры истории аудитов',
    });
    expect(filterButton.getAttribute('aria-expanded')).toBe('true');
    expect(filterPanel.compareDocumentPosition(
      screen.getByRole('table', {
        name: 'История проверок push-контента',
      }),
    ) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(filterPanel).getByRole('combobox', {
      name: 'Статус аудита',
    })).toBeTruthy();
    expect(within(filterPanel).getByRole('combobox', {
      name: 'Итог аудита',
    })).toBeTruthy();

    fireEvent.change(within(filterPanel).getByRole('combobox', {
      name: 'Статус аудита',
    }), { target: { value: 'FAILED' } });
    expect(await screen.findByText(
      'На текущей странице по заданным параметрам ничего не найдено.',
    )).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтры текущей страницы: 1',
    }));
    expect(screen.queryByRole('region', {
      name: 'Фильтры истории аудитов',
    })).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    expect(await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    )).toBeTruthy();
  });

  it('starts a full repeat audit from the history row menu', async () => {
    confirmActionMock.mockResolvedValue(true);
    renderPage();

    await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );
    const historyRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();
    fireEvent.contextMenu(historyRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Повторный аудит',
    }));

    expect(confirmActionMock).toHaveBeenCalledWith({
      title: 'Пересчитать аудит без повторного обращения к LLM?',
      message: 'Будет создан новый запуск аудита со снимком конфигурации исходного запуска. '
        + 'Сохранённые результаты LLM будут переиспользованы без новых обращений к модели. '
        + 'Исходный запуск и его результаты останутся без изменений.',
      confirmLabel: 'Пересчитать аудит',
      tone: 'warning',
    });
    await waitFor(() => expect(pushApi.rescorePushEvaluation)
      .toHaveBeenCalledWith(
        historyItem.runId,
        {
          evaluationProfileId: '30000000-0000-0000-0000-000000000001',
          evaluationProfileVersion: 1,
        },
        expect.any(String),
      ));
    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/'
      + '20000000-0000-0000-0000-000000000002',
    ));
  });

  it('downloads the source CSV from a prior project check', async () => {
    const originalCreateObjectUrl = URL.createObjectURL;
    const originalRevokeObjectUrl = URL.revokeObjectURL;
    const createObjectUrl = vi.fn(() => 'blob:push-source');
    const revokeObjectUrl = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', {
      configurable: true,
      value: createObjectUrl,
    });
    Object.defineProperty(URL, 'revokeObjectURL', {
      configurable: true,
      value: revokeObjectUrl,
    });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(() => undefined);

    try {
      renderPage();

      await screen.findByText(
        'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
      );
      const historyRow = document.querySelector(
        `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
      );
      expect(historyRow).toBeTruthy();
      fireEvent.contextMenu(historyRow as HTMLElement, {
        clientX: 240,
        clientY: 180,
      });
      fireEvent.click(screen.getByRole('menuitem', {
        name: 'Скачать исходный CSV',
      }));

      await waitFor(() => expect(pushApi.downloadPushSourceCsv)
        .toHaveBeenCalledWith(historyItem.runId));
      expect(createObjectUrl).toHaveBeenCalledTimes(1);
      expect(click).toHaveBeenCalledTimes(1);
      expect(revokeObjectUrl).toHaveBeenCalledWith('blob:push-source');
    } finally {
      click.mockRestore();
      if (originalCreateObjectUrl) {
        Object.defineProperty(URL, 'createObjectURL', {
          configurable: true,
          value: originalCreateObjectUrl,
        });
      } else {
        Reflect.deleteProperty(URL, 'createObjectURL');
      }
      if (originalRevokeObjectUrl) {
        Object.defineProperty(URL, 'revokeObjectURL', {
          configurable: true,
          value: originalRevokeObjectUrl,
        });
      } else {
        Reflect.deleteProperty(URL, 'revokeObjectURL');
      }
    }
  });

  it('deletes a prior project check from its row menu', async () => {
    confirmActionMock.mockResolvedValue(true);
    vi.mocked(pushApi.listPushEvaluationHistory)
      .mockResolvedValueOnce({
        projectId: project.id,
        page: 0,
        size: 50,
        totalItems: 1,
        totalPages: 1,
        items: [historyItem],
      })
      .mockResolvedValue({
        projectId: project.id,
        page: 0,
        size: 50,
        totalItems: 0,
        totalPages: 0,
        items: [],
      });

    renderPage();

    await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );
    const historyRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();
    fireEvent.contextMenu(historyRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Удалить' }));

    expect(confirmActionMock).toHaveBeenCalledWith(expect.objectContaining({
      title: 'Удалить загруженный файл?',
      confirmLabel: 'Удалить',
      tone: 'danger',
    }));
    await waitFor(() => expect(pushApi.deletePushEvaluation)
      .toHaveBeenCalledWith(historyItem.runId));
    expect(await screen.findByText('Проверок пока нет')).toBeTruthy();
  });

  it('opens the selected duplicate-source audit from its context menu', async () => {
    const rescoreItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000098',
      runType: 'FULL_RESCORE',
      resultUrl: '/ai-agent-testing/push-quality/'
        + '20000000-0000-0000-0000-000000000098',
      statusUrl: '/api/v1/push-evaluations/'
        + '20000000-0000-0000-0000-000000000098',
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 2,
      totalPages: 1,
      items: [historyItem, rescoreItem],
    });

    renderPage();

    expect(await screen.findByText('Пересчёт')).toBeTruthy();
    const rescoreRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${rescoreItem.runId}"]`,
    );
    expect(rescoreRow).toBeTruthy();
    fireEvent.contextMenu(rescoreRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Аудит' }));

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/${rescoreItem.runId}`,
    ));
  });

  it('selects individual and all history rows with checkboxes', async () => {
    const rescoreItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000098',
      runType: 'FULL_RESCORE',
      resultUrl: '/ai-agent-testing/push-quality/'
        + '20000000-0000-0000-0000-000000000098',
      statusUrl: '/api/v1/push-evaluations/'
        + '20000000-0000-0000-0000-000000000098',
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 2,
      totalPages: 1,
      items: [historyItem, rescoreItem],
    });

    renderPage();

    const historyTable = await screen.findByRole('table', {
      name: 'История проверок push-контента',
    });
    const checkboxes = within(historyTable)
      .getAllByRole<HTMLInputElement>('checkbox');
    expect(checkboxes).toHaveLength(3);
    const [selectAllCheckbox, firstRowCheckbox, secondRowCheckbox] = checkboxes;

    fireEvent.click(firstRowCheckbox);

    expect(firstRowCheckbox.checked).toBe(true);
    expect(secondRowCheckbox.checked).toBe(false);
    expect(selectAllCheckbox.indeterminate).toBe(true);
    const selectionButton = screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 1 из 2',
    });
    expect(selectionButton).toBeTruthy();
    expect(screen.queryByText('Показано 1-2 из 2')).toBeNull();

    fireEvent.click(selectionButton);
    expect(screen.getByRole('menuitem', {
      name: 'Выбрать все на текущей странице (2)',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Выбрать все строки (2)',
    }));

    expect(selectAllCheckbox.checked).toBe(true);
    expect(firstRowCheckbox.checked).toBe(true);
    expect(secondRowCheckbox.checked).toBe(true);
    const allSelectedButton = screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 2 из 2',
    });
    expect(allSelectedButton).toBeTruthy();

    fireEvent.click(allSelectedButton);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Снять выбор' }));

    expect(selectAllCheckbox.checked).toBe(false);
    expect(firstRowCheckbox.checked).toBe(false);
    expect(secondRowCheckbox.checked).toBe(false);
    expect(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-2 из 2',
    })).toBeTruthy();
  });

  it('deletes all selected history rows from one bulk action', async () => {
    confirmActionMock.mockResolvedValue(true);
    const rescoreItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000098',
      runType: 'FULL_RESCORE',
      resultUrl: '/ai-agent-testing/push-quality/'
        + '20000000-0000-0000-0000-000000000098',
      statusUrl: '/api/v1/push-evaluations/'
        + '20000000-0000-0000-0000-000000000098',
    };
    vi.mocked(pushApi.listPushEvaluationHistory)
      .mockResolvedValueOnce({
        projectId: project.id,
        page: 0,
        size: 50,
        totalItems: 2,
        totalPages: 1,
        items: [historyItem, rescoreItem],
      })
      .mockResolvedValue({
        projectId: project.id,
        page: 0,
        size: 50,
        totalItems: 0,
        totalPages: 0,
        items: [],
      });

    renderPage();

    const historyTable = await screen.findByRole('table', {
      name: 'История проверок push-контента',
    });
    const [, firstRowCheckbox, secondRowCheckbox] = within(historyTable)
      .getAllByRole<HTMLInputElement>('checkbox');
    fireEvent.click(firstRowCheckbox);
    fireEvent.click(secondRowCheckbox);

    const bulkDeleteButton = screen.getByRole('button', {
      name: 'Удалить выбранные записи: 2',
    });
    fireEvent.click(bulkDeleteButton);

    expect(confirmActionMock).toHaveBeenCalledWith(expect.objectContaining({
      title: 'Удалить 2 записи?',
      confirmLabel: 'Удалить 2',
      tone: 'danger',
    }));
    await waitFor(() => {
      expect(pushApi.deletePushEvaluation).toHaveBeenCalledTimes(2);
    });
    expect(pushApi.deletePushEvaluation).toHaveBeenCalledWith(historyItem.runId);
    expect(pushApi.deletePushEvaluation).toHaveBeenCalledWith(rescoreItem.runId);
    expect(await screen.findByText('Проверок пока нет')).toBeTruthy();
  });

  it('deletes all selected history rows from the selected row context menu', async () => {
    confirmActionMock.mockResolvedValue(true);
    const rescoreItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000098',
      runType: 'FULL_RESCORE',
      resultUrl: '/ai-agent-testing/push-quality/'
        + '20000000-0000-0000-0000-000000000098',
      statusUrl: '/api/v1/push-evaluations/'
        + '20000000-0000-0000-0000-000000000098',
    };
    vi.mocked(pushApi.listPushEvaluationHistory)
      .mockResolvedValueOnce({
        projectId: project.id,
        page: 0,
        size: 50,
        totalItems: 2,
        totalPages: 1,
        items: [historyItem, rescoreItem],
      })
      .mockResolvedValue({
        projectId: project.id,
        page: 0,
        size: 50,
        totalItems: 0,
        totalPages: 0,
        items: [],
      });

    renderPage();

    const historyTable = await screen.findByRole('table', {
      name: 'История проверок push-контента',
    });
    const [, firstRowCheckbox, secondRowCheckbox] = within(historyTable)
      .getAllByRole<HTMLInputElement>('checkbox');
    fireEvent.click(firstRowCheckbox);
    fireEvent.click(secondRowCheckbox);

    const firstRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(firstRow).toBeTruthy();
    fireEvent.contextMenu(firstRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Удалить (2)' }));

    expect(confirmActionMock).toHaveBeenCalledWith(expect.objectContaining({
      title: 'Удалить 2 записи?',
      confirmLabel: 'Удалить 2',
      tone: 'danger',
    }));
    await waitFor(() => {
      expect(pushApi.deletePushEvaluation).toHaveBeenCalledTimes(2);
    });
    expect(pushApi.deletePushEvaluation).toHaveBeenCalledWith(historyItem.runId);
    expect(pushApi.deletePushEvaluation).toHaveBeenCalledWith(rescoreItem.runId);
    expect(await screen.findByText('Проверок пока нет')).toBeTruthy();
  });

  it('requests the contract maximum number of history rows', async () => {
    renderPage();

    const rangeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-1 из 1',
    });
    fireEvent.click(rangeButton);
    expect(screen.queryByRole('menuitem', { name: '20 строк' })).toBeNull();
    fireEvent.click(screen.getByRole('menuitem', { name: '200 строк' }));

    await waitFor(() => expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenLastCalledWith(project.id, 0, 200));
  });

  it('can load all history rows beyond the server page limit', async () => {
    vi.mocked(pushApi.listPushEvaluationHistory).mockImplementation(
      async (_projectId, page, size) => ({
        projectId: project.id,
        page,
        size,
        totalItems: 450,
        totalPages: Math.ceil(450 / size),
        items: [historyItem],
      }),
    );
    renderPage();

    const rangeButton = await screen.findByRole('button', {
      name: /Изменить количество отображаемых строк: Показано .* из 450/,
    });
    fireEvent.click(rangeButton);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Все строки' }));

    await waitFor(() => expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenLastCalledWith(project.id, 0, 450));
  });

  it('keeps retry and smaller page-size controls after a history error', async () => {
    vi.mocked(pushApi.listPushEvaluationHistory).mockImplementation(
      async (_projectId, page, size) => {
        if (size === 50) {
          throw new Error('page size rejected');
        }
        return {
          projectId: project.id,
          page,
          size,
          totalItems: 1,
          totalPages: 1,
          items: [historyItem],
        };
      },
    );
    renderPage();

    expect(await screen.findByText(
      'Не удалось загрузить историю проверок.',
    )).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку',
    })).toBeTruthy();

    const recoveryRange = screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 0 из 0',
    });
    fireEvent.click(recoveryRange);
    fireEvent.click(screen.getByRole('menuitem', { name: '100 строк' }));

    await waitFor(() => expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenLastCalledWith(project.id, 0, 100));
    expect(await screen.findByRole('table', {
      name: 'История проверок push-контента',
    })).toBeTruthy();
  });

  it('requests the selected number of source rows', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    renderPage(completed.runId);
    await openRunTab('Строки файла');

    const rangeButton = await screen.findByRole('button', {
      name: /0 из 0/,
    });
    fireEvent.click(rangeButton);
    expect(screen.getByRole('menuitem', { name: '10 строк' }).className)
      .toContain('rangeMenuItemSelected');
    fireEvent.click(screen.getByRole('menuitem', { name: '100 строк' }));

    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        completed.runId,
        {},
        0,
        100,
        'opaque-token',
        false,
      ));
  });

  it('keeps the uploaded file type hidden by default and can show it', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    const columnSettingsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 17 из 20',
    });
    const refreshButton = screen.getByRole('button', {
      name: 'Обновить',
    });
    expect(refreshButton.compareDocumentPosition(columnSettingsButton)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(screen.queryByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toBeNull();

    fireEvent.click(columnSettingsButton);
    const settingsDialog = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    const typeCheckbox = within(settingsDialog).getByRole('checkbox', {
      name: 'Тип',
    }) as HTMLInputElement;
    expect(typeCheckbox.checked).toBe(false);
    fireEvent.click(typeCheckbox);

    expect(await screen.findByRole('button', {
      name: 'Настройка колонок: 18 из 20',
    })).toBeTruthy();
    const typeHeader = screen.getByRole('columnheader', {
      name: 'Тип',
      exact: true,
    });
    fireEvent.mouseEnter(
      within(typeHeader).getByText('Тип').parentElement as HTMLElement,
    );
    expect(await screen.findByRole('tooltip', {
      name: /Формат загруженного исходного файла/,
    })).toBeTruthy();
    const historyRow = document.querySelector(
      `[data-row-id="${historyItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();
    const typeValue = within(historyRow as HTMLElement).getByText('csv');
    fireEvent.mouseEnter(typeValue.parentElement as HTMLElement);
    const typeValueTooltip = await screen.findByRole('tooltip', {
      name: /Формат: CSV/,
    });
    expect(typeValueTooltip.textContent).toContain('Тип');
    await waitFor(() => {
      const stored = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history') ?? '{}',
      ) as {
        columns?: Array<{
          key: string;
          visible: boolean;
          order: number;
          width?: string;
          stretch?: boolean;
          autoFitWidth?: number;
        }>;
      };
      expect(stored.columns?.find(column => column.key === 'sourceFileType'))
        .toMatchObject({ visible: true, order: 2 });
    });
  });

  it('offers the current project column while keeping it hidden by default', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
    );
    renderPage();

    const columnSettingsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 17 из 20',
    });
    expect(screen.queryByRole('columnheader', { name: 'Проект' })).toBeNull();

    fireEvent.click(columnSettingsButton);
    const settingsDialog = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    const projectCheckbox = within(settingsDialog).getByRole('checkbox', {
      name: 'Проект',
    }) as HTMLInputElement;
    expect(projectCheckbox.checked).toBe(false);
    fireEvent.click(projectCheckbox);

    expect(await screen.findByRole('button', {
      name: 'Настройка колонок: 18 из 20',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Проект' })).toBeTruthy();
    const historyRow = document.querySelector(
      `[data-row-id="${historyItem.runId}"]`,
    );
    expect(within(historyRow as HTMLElement).getByText(project.name)).toBeTruthy();
    await waitFor(() => {
      const stored = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history') ?? '{}',
      ) as {
        columns?: Array<{ key: string; visible: boolean; order: number }>;
      };
      expect(stored.columns?.find(column => column.key === 'projectName'))
        .toMatchObject({ visible: true, order: 1 });
    });
  });

  it('configures, persists, and resets history columns', async () => {
    const firstView = renderPage();

    const allColumnsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 17 из 20',
    });
    fireEvent.click(allColumnsButton);

    const initialSettingsDialog = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    const scoreCheckbox = within(initialSettingsDialog).getByRole('checkbox', {
      name: 'Оценка',
    }) as HTMLInputElement;
    expect(scoreCheckbox.checked).toBe(true);
    fireEvent.click(scoreCheckbox);

    expect(await screen.findByRole('button', {
      name: 'Настройка колонок: 16 из 20',
    })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByText('91.50')).toBeNull();
    });
    await waitFor(() => {
      const stored = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history') ?? '{}',
      ) as {
        columns?: Array<{ key: string; visible: boolean; order: number }>;
      };
      expect(stored.columns?.find(column => column.key === 'totalScore'))
        .toMatchObject({ visible: false, order: 6 });
    });

    firstView.unmount();
    renderPage();

    const persistedColumnsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 16 из 20',
    });
    expect(screen.queryByText('91.50')).toBeNull();
    fireEvent.click(persistedColumnsButton);

    const settingsDialog = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    const fileDragHandle = within(settingsDialog).getByRole('button', {
      name: 'Изменить порядок колонки «Файл»',
    });
    expect(fileDragHandle.getAttribute('title'))
      .toBe('Перетащите или используйте стрелки вверх и вниз');

    fireEvent.click(within(settingsDialog).getByRole('button', {
      name: 'Восстановить по умолчанию',
    }));

    expect(await screen.findByRole('button', {
      name: 'Настройка колонок: 17 из 20',
    })).toBeTruthy();
    expect(await screen.findByText('91.50')).toBeTruthy();
    await waitFor(() => {
      const stored = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history') ?? '{}',
      ) as {
        columns?: Array<{
          key: string;
          visible: boolean;
          order: number;
          width?: string;
        }>;
      };
      expect(stored.columns).toEqual(expect.arrayContaining([
        expect.objectContaining({
          key: 'sourceSha256',
          visible: true,
          order: 0,
          width: 'minmax(230px, 1fr)',
        }),
        expect.objectContaining({
          key: 'projectName',
          visible: false,
          order: 1,
        }),
        expect.objectContaining({
          key: 'status',
          visible: true,
          order: 4,
          width: '82px',
          stretch: false,
          autoFitWidth: 82,
        }),
        expect.objectContaining({
          key: 'runId',
          visible: false,
          order: 19,
          width: '80px',
        }),
        expect.objectContaining({
          key: 'sourceFileType',
          visible: false,
          order: 2,
        }),
        expect.objectContaining({
          key: 'runType',
          visible: true,
          order: 3,
        }),
        expect.objectContaining({
          key: 'createdAt',
          visible: true,
          order: 17,
        }),
        expect.objectContaining({
          key: 'updatedAt',
          visible: true,
          order: 18,
        }),
        expect.objectContaining({
          key: 'totalRows',
          visible: true,
          order: 7,
        }),
        expect.objectContaining({
          key: 'completedChecks',
          visible: true,
          order: 8,
          width: '80px',
        }),
        expect.objectContaining({
          key: 'durationMillis',
          visible: true,
          order: 9,
        }),
        expect.objectContaining({
          key: 'totalTokens',
          visible: true,
          order: 11,
          width: '72px',
        }),
        expect.objectContaining({
          key: 'inputTokens',
          visible: true,
          order: 12,
          width: '72px',
        }),
        expect.objectContaining({
          key: 'outputTokens',
          visible: true,
          order: 13,
          width: '72px',
        }),
        expect.objectContaining({
          key: 'totalCostUsd',
          visible: true,
          order: 14,
          width: '64px',
        }),
        expect.objectContaining({
          key: 'inputCostUsd',
          visible: true,
          order: 15,
          width: '64px',
        }),
        expect.objectContaining({
          key: 'outputCostUsd',
          visible: true,
          order: 16,
          width: '64px',
        }),
        expect.objectContaining({
          key: 'totalScore',
          visible: true,
          order: 6,
        }),
      ]));
    });
  });

  it('uses the shared TMS overflow contract for extreme table widths', async () => {
    renderPage();

    await screen.findByRole('button', {
      name: 'Настройка колонок: 17 из 20',
    });
    const scrollArea = screen.getByRole('table', {
      name: 'История проверок push-контента',
    }).closest('[data-storybook-scroll-area="true"]');
    expect(scrollArea?.getAttribute('data-scrollbar-orientation')).toBe('both');
    expect(scrollArea?.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    )).toBeTruthy();
  });

});
