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
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage history actions and settings', () => {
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
      expect(cell?.getAttribute('data-table-cell-tooltip-disabled')).toBe('true');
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
      title: 'Повторить весь аудит?',
      message: 'Будет создан новый запуск аудита со снимком конфигурации исходного запуска. '
        + 'Исходный запуск и его результаты останутся без изменений. Чтобы применить текущий '
        + 'конфигурируемый план, загрузите CSV как новый аудит.',
      confirmLabel: 'Повторить аудит',
      tone: 'warning',
    });
    await waitFor(() => expect(pushApi.rescorePushEvaluation)
      .toHaveBeenCalledWith(historyItem.runId, expect.any(String)));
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
    expect(screen.getByText('20000000…0098')).toBeTruthy();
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
    expect(screen.getByText('1 из 2 строк выбрано')).toBeTruthy();

    fireEvent.click(selectAllCheckbox);

    expect(selectAllCheckbox.checked).toBe(true);
    expect(firstRowCheckbox.checked).toBe(true);
    expect(secondRowCheckbox.checked).toBe(true);
    expect(screen.getByText('2 из 2 строк выбрано')).toBeTruthy();

    fireEvent.click(selectAllCheckbox);

    expect(selectAllCheckbox.checked).toBe(false);
    expect(firstRowCheckbox.checked).toBe(false);
    expect(secondRowCheckbox.checked).toBe(false);
  });

  it('requests the contract maximum number of history rows', async () => {
    renderPage();

    const rangeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 1–1 из 1 строк показано',
    });
    fireEvent.click(rangeButton);
    expect(screen.queryByRole('menuitem', { name: '20 строк' })).toBeNull();
    fireEvent.click(screen.getByRole('menuitem', { name: '200 строк' }));

    await waitFor(() => expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenLastCalledWith(project.id, 0, 200));
  });

  it('keeps retry and smaller page-size controls after a history error', async () => {
    vi.mocked(pushApi.listPushEvaluationHistory).mockImplementation(
      async (_projectId, page, size) => {
        if (size === 200) {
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
      name: 'Изменить количество отображаемых строк: 0 из 0 строк показано',
    });
    fireEvent.click(recoveryRange);
    fireEvent.click(screen.getByRole('menuitem', { name: '100 строк' }));

    await waitFor(() => expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenLastCalledWith(project.id, 0, 100));
    expect(await screen.findByRole('table', {
      name: 'История проверок push-контента',
    })).toBeTruthy();
  });

  it('requests the selected number of finding rows', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    renderPage(completed.runId);
    await openRunTab('Строки файла');

    const rangeButton = await screen.findByRole('button', {
      name: /0 из 0/,
    });
    fireEvent.click(rangeButton);
    expect(screen.getByRole('menuitem', { name: '20 строк' }).className)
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
      name: 'Настройка колонок: 18 из 20',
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
      name: 'Настройка колонок: 19 из 20',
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
        }>;
      };
      expect(stored.columns?.find(column => column.key === 'sourceFileType'))
        .toMatchObject({ visible: true, order: 2 });
    });
  });

  it('offers the current project column while keeping it hidden by default', async () => {
    renderPage();

    const columnSettingsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 18 из 20',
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
      name: 'Настройка колонок: 19 из 20',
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
      name: 'Настройка колонок: 18 из 20',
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
      name: 'Настройка колонок: 17 из 20',
    })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByText('91,5')).toBeNull();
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
      name: 'Настройка колонок: 17 из 20',
    });
    expect(screen.queryByText('91,5')).toBeNull();
    fireEvent.click(persistedColumnsButton);

    const settingsDialog = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    const fileDragHandle = within(settingsDialog).getByRole('button', {
      name: 'Изменить порядок колонки «Файл»',
    });
    expect(fileDragHandle.getAttribute('title'))
      .toBe('Перетащить для изменения порядка');

    fireEvent.click(within(settingsDialog).getByRole('button', {
      name: 'Восстановить по умолчанию',
    }));

    expect(await screen.findByRole('button', {
      name: 'Настройка колонок: 18 из 20',
    })).toBeTruthy();
    expect(await screen.findByText('91,5')).toBeTruthy();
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
        }),
        expect.objectContaining({
          key: 'projectName',
          visible: false,
          order: 1,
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
          key: 'llmCallCount',
          visible: true,
          order: 9,
        }),
        expect.objectContaining({
          key: 'durationMillis',
          visible: true,
          order: 8,
        }),
        expect.objectContaining({
          key: 'inputTokens',
          visible: true,
          order: 12,
          width: '104px',
        }),
        expect.objectContaining({
          key: 'outputTokens',
          visible: true,
          order: 13,
          width: '104px',
        }),
        expect.objectContaining({
          key: 'inputCostUsd',
          visible: true,
          order: 15,
          width: '96px',
        }),
        expect.objectContaining({
          key: 'outputCostUsd',
          visible: true,
          order: 16,
          width: '96px',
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
    const view = renderPage();

    await screen.findByRole('button', {
      name: 'Настройка колонок: 18 из 20',
    });
    const scrollArea = view.container.querySelector(
      '[data-storybook-scroll-area="true"]',
    );
    expect(scrollArea?.getAttribute('data-scrollbar-orientation')).toBe('both');
    expect(scrollArea?.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    )).toBeTruthy();
  });

});
