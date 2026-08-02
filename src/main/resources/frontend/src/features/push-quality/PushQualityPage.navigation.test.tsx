import {
  act,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  PushEvaluationHistoryItem,
  PushEvaluationResponse,
} from './types';
import {
  cancelled,
  completed,
  confirmActionMock,
  draft,
  getPushApi,
  historyItem,
  mappingRequiredDraft,
  openRunTab,
  project,
  renderPage,
  retryable,
  secondProject,
  sourceRow,
  sourceRowsPage,
  started,
  waitForUploadReady,
} from './PushQualityPage.testHarness';
const pushApi = getPushApi();
describe('PushQualityPage navigation and history', () => {
  it('renders shared ToggleGroup-style section tabs above the table and keeps project context', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality?projectId=${project.id}`,
    );
    const { container } = renderPage();
    const historyHeading = await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    });
    const sectionNav = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    const tabList = within(sectionNav).getByRole('tablist');
    const auditsTab = within(tabList).getByRole('tab', { name: 'Аудиты' });
    const profilesTab = within(tabList).getByRole('tab', {
      name: 'Профили проверки',
    });
    const referencesTab = within(tabList).getByRole('tab', {
      name: 'Источники истины',
    });
    const uploadButton = screen.getByRole('button', {
      name: 'Загрузить файлы',
    });
    const navigationRow = sectionNav.parentElement;

    expect(container.querySelector(
      '[data-push-quality-page][data-history-view="true"]',
    )).toBeTruthy();
    expect(within(tabList).getAllByRole('tab')).toHaveLength(5);
    expect(profilesTab.getAttribute('aria-selected')).toBe('false');
    expect(auditsTab.getAttribute('aria-selected')).toBe('true');
    expect(auditsTab.getAttribute('data-state')).toBe('active');
    expect(document.querySelector('[data-app-page-header]')?.contains(sectionNav))
      .toBe(false);
    expect(
      sectionNav.compareDocumentPosition(historyHeading)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);
    expect(navigationRow?.getAttribute('data-push-quality-navigation-row'))
      .toBe('true');
    expect(navigationRow?.contains(uploadButton)).toBe(true);
    expect(
      sectionNav.compareDocumentPosition(uploadButton)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);

    fireEvent.click(referencesTab);

    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/references',
      );
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });
  });

  it('marks a persisted run workspace for the 16px horizontal gutters', () => {
    const { container } = renderPage(started.runId);

    expect(container.querySelector('[data-run-detail="true"]')).toBeTruthy();
  });

  it('replaces section tabs with tabs for the selected file', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    const { container } = renderPage(completed.runId);

    const runNavigation = await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(screen.queryByRole('navigation', {
      name: 'Разделы аудита push-контента',
    })).toBeNull();
    expect(within(runNavigation).getAllByRole('tab')).toHaveLength(5);
    expect(within(runNavigation).getByRole('tab', {
      name: 'Расчёт оценки',
    })).toBeTruthy();
    expect(within(runNavigation).getByRole('tab', {
      name: 'Строки файла',
    })).toBeTruthy();
    expect(within(runNavigation).getByRole('tab', {
      name: 'Замечания',
    })).toBeTruthy();
    expect(within(runNavigation).getByRole('tab', {
      name: 'Сравнение',
    })).toBeTruthy();
    expect(within(runNavigation).getByRole('tab', {
      name: 'Итоги',
    }).getAttribute('aria-selected')).toBe('true');
    expect((await screen.findByRole('table', {
      name: 'Недоступные, пустые и частичные продуктовые метрики',
    })).parentElement?.classList.contains('data-table-frame')).toBe(true);
    expect(screen.queryByText('Шаг 3')).toBeNull();
    expect(screen.queryByText('Продуктовый дашборд')).toBeNull();
    expect(screen.queryByText('Совместимые запуски')).toBeNull();
    expect(screen.queryByText('Операционный дашборд')).toBeNull();

    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    await openRunTab('Строки файла');
    expect(new URLSearchParams(window.location.search).get('view'))
      .toBe('sourceRows');
    expect(await screen.findByRole('heading', {
      name: 'Строки файла и статусы обработки',
    })).toBeTruthy();
    expect(container.querySelector(
      '[data-push-quality-page][data-source-rows-view="true"]',
    )).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Обновить строки файла',
    })).toBeTruthy();
    expect(screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    })).toBeTruthy();
    expect(screen.getByRole('table', {
      name: 'Строки загруженного файла',
    }).parentElement?.classList.contains('data-table-frame')).toBe(true);
    expect(await screen.findByText('Скидка на выбранный товар')).toBeTruthy();
    expect(screen.getByText(
      'Проверьте условия предложения в приложении',
    )).toBeTruthy();
    expect(screen.getByText('u-***-19af')).toBeTruthy();
    expect(screen.getByText('Статус обработки')).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Ревизия' })).toBeTruthy();
    expect(screen.queryByRole('columnheader', {
      name: 'Системный вердикт',
    })).toBeNull();
    expect(screen.queryByRole('columnheader', { name: 'Детали' })).toBeNull();
    expect(screen.getByRole('link', {
      name: 'Скидка на выбранный товар',
    }).getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${completed.runId}/rows/${sourceRow.rowId}`,
    );
    const sourceTableRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${sourceRow.rowId}"]`,
    );
    expect(sourceTableRow).toBeTruthy();
    fireEvent.contextMenu(sourceTableRow as HTMLElement);
    expect(screen.getByRole('menuitem', {
      name: 'Открыть строку',
    })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(screen.getByRole('button', {
      name: 'Настройка колонок: 9 из 12',
    })).toBeTruthy();
    expect(screen.getByText(
      'Проверьте условия предложения в приложении',
    ).getAttribute('title')).toBe(
      'Проверьте условия предложения в приложении',
    );
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 9 из 12',
    }));
    const sourceRowsSettings = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    const semanticCheckbox = within(sourceRowsSettings).getByRole('checkbox', {
      name: 'Семантика',
    }) as HTMLInputElement;
    expect(semanticCheckbox.checked).toBe(false);
    fireEvent.click(semanticCheckbox);
    expect(screen.getAllByText('Семантика')).toHaveLength(2);
    await waitFor(() => expect(
      JSON.parse(
        localStorage.getItem('table-settings-push-quality-source-rows-v2')
          ?? '{"columns":[]}',
      ).columns.find(
        (column: { key: string }) => column.key === 'semanticState',
      )?.visible,
    ).toBe(true));

    await openRunTab('Замечания');
    expect(new URLSearchParams(window.location.search).get('view'))
      .toBe('findings');
    expect(await screen.findByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeTruthy();
    expect(screen.queryByText('Результаты')).toBeNull();
    expect((await screen.findByRole('table', {
      name: 'Результаты проверки push-сообщений',
    })).parentElement?.classList.contains('data-table-frame')).toBe(true);
    expect(screen.queryByRole('heading', {
      name: 'Качество push-контента',
    })).toBeNull();

    await openRunTab('Сравнение');
    expect(new URLSearchParams(window.location.search).get('view'))
      .toBe('comparison');
    expect(await screen.findByRole('heading', {
      name: 'Сравнение запусков',
    })).toBeTruthy();
    expect(screen.queryByText('Базовый и проверяемый запуск')).toBeNull();
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Идентификатор базового запуска',
    }), {
      target: { value: '20000000-0000-0000-0000-000000000000' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Сравнить' }));
    expect((await screen.findByRole('table', {
      name: 'Сравнение метрик двух запусков проверки',
    })).parentElement?.classList.contains('data-table-frame')).toBe(true);
  });

  it.each([
    ['overview', 'Итоги'],
    ['sourceRows', 'Строки файла'],
    ['findings', 'Замечания'],
    ['score', 'Расчёт оценки'],
    ['comparison', 'Сравнение'],
  ] as const)(
    'restores the %s audit tab from the URL after a reload',
    async (view, label) => {
      window.history.replaceState(
        {},
        '',
        `/ai-agent-testing/push-quality/${completed.runId}`
          + `?projectId=${project.id}&view=${view}`,
      );
      vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
      vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);

      const { container } = renderPage(completed.runId);
      const runNavigation = await screen.findByRole('navigation', {
        name: 'Разделы выбранного файла',
      });

      expect(within(runNavigation).getByRole('tab', {
        name: label,
        selected: true,
      })).toBeTruthy();
      expect(container.querySelector(`[data-run-tab="${view}"]`)).toBeTruthy();
    },
  );

  it('keeps loaded source rows visible after losing the server connection', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const view = renderPage(completed.runId);

    await openRunTab('Строки файла');
    expect(await screen.findByText(
      'Скидка на выбранный товар',
    )).toBeTruthy();

    vi.mocked(pushApi.getPushEvaluationRows).mockRejectedValue(
      new TypeError('Failed to fetch'),
    );
    await act(async () => {
      await view.queryClient.refetchQueries({
        queryKey: ['push-quality-source-rows'],
        type: 'active',
      });
    });

    expect(await screen.findByText(
      /Связь с сервером прервана/,
    )).toBeTruthy();
    expect(screen.getByText('Скидка на выбранный товар')).toBeTruthy();
    expect(screen.getByText(
      'Проверьте условия предложения в приложении',
    )).toBeTruthy();
    expect(screen.getByText('u-***-19af')).toBeTruthy();
    expect(screen.getByRole('table', {
      name: 'Строки загруженного файла',
    })).toBeTruthy();
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();
  });

  it('keeps loaded findings visible after losing the server connection', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const view = renderPage(completed.runId);

    await openRunTab('Замечания');
    expect(await screen.findByText('#7')).toBeTruthy();

    vi.mocked(pushApi.getPushEvaluationRows).mockRejectedValue(
      new TypeError('Failed to fetch'),
    );

    await act(async () => {
      await Promise.allSettled([
        view.queryClient.refetchQueries({
          queryKey: ['push-quality-rows'],
          type: 'active',
        }),
      ]);
    });

    expect(await screen.findByText(
      /Связь с сервером прервана/,
    )).toBeTruthy();
    expect(screen.getByText('#7')).toBeTruthy();
    expect(screen.getAllByText('Заблокировано').length).toBeGreaterThan(0);
    expect(screen.getByRole('table', {
      name: 'Результаты проверки push-сообщений',
    })).toBeTruthy();
  });

  it('shows prior project checks and opens a persisted result', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    })).toBeTruthy();
    expect(await screen.findByText('ffffffffffff…')).toBeTruthy();
    const tokensHeader = screen.getByRole('columnheader', { name: 'Токены' });
    expect(tokensHeader).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Время' })).toBeTruthy();
    const historyRow = document.querySelector(
      `[data-row-id="${historyItem.runId}"]`,
    );
    expect(within(historyRow as HTMLElement).getByText('Можно отправлять'))
      .toBeTruthy();
    const runTypeHeader = screen.getByRole('columnheader', {
      name: 'Тип проверки',
    });
    fireEvent.mouseEnter(
      within(runTypeHeader).getByText('Тип проверки').parentElement as HTMLElement,
    );
    const runTypeHeaderTooltip = await screen.findByRole('tooltip', {
      name: /Сценарий и глубина проверки/,
    });
    expect(runTypeHeaderTooltip.textContent)
      .toContain('применённые к файлу');
    fireEvent.mouseLeave(
      within(runTypeHeader).getByText('Тип проверки').parentElement as HTMLElement,
    );
    const runTypeValue = within(historyRow as HTMLElement)
      .getByText('Первичная проверка');
    fireEvent.mouseEnter(runTypeValue.parentElement as HTMLElement);
    const runTypeValueTooltip = await screen.findByRole('tooltip', {
      name: /INITIAL/,
    });
    expect(runTypeValueTooltip.textContent).toContain('Первичная проверка');
    const totalRows = within(historyRow as HTMLElement).getByText('12');
    expect(historyRow?.textContent).not.toContain('12 / 12');
    fireEvent.mouseEnter(totalRows.parentElement as HTMLElement);
    const rowsTooltip = await screen.findByRole('tooltip', {
      name: /Строки файла/,
    });
    expect(within(rowsTooltip).getByText('Оценено:').nextElementSibling?.textContent)
      .toBe('12');
    expect(within(rowsTooltip).getByText('Всего:').nextElementSibling?.textContent)
      .toBe('12');
    expect(historyRow?.textContent?.replace(/\s/g, '')).toContain('1842');
    expect(historyRow?.textContent).toContain('00:01:20');
    const duration = screen.getByText('00:01:20');
    fireEvent.mouseEnter(duration.parentElement as HTMLElement);
    const durationTooltip = await screen.findByRole('tooltip', {
      name: /Время выполнения/,
    });
    expect(durationTooltip.textContent).toContain('Время выполнения');
    expect(durationTooltip.textContent).toContain('80 000 мс');
    expect(within(historyRow as HTMLElement).getByText('Первичная проверка'))
      .toBeTruthy();
    expect(screen.getByText('20000000…0099')).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Файл' })).toBeTruthy();
    expect(screen.queryByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toBeNull();
    expect(screen.getByRole('columnheader', {
      name: 'Тип проверки',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'ID запуска',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Создано' })).toBeTruthy();
    const historyHeaders = screen.getAllByRole('columnheader')
      .map(header => header.textContent?.trim());
    expect(historyHeaders.indexOf('Обновлено'))
      .toBe(historyHeaders.indexOf('Создано') + 1);
    expect(screen.queryByRole('columnheader', {
      name: 'Проверка',
    })).toBeNull();
    expect(screen.queryByRole('button', {
      name: `Открыть результат Первичная проверка запуска ${
        historyItem.runId
      }`,
    })).toBeNull();
    expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenCalledWith(project.id, 0, 50);

    const contextRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(contextRow).toBeTruthy();
    fireEvent.contextMenu(contextRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });
    expect(screen.getByRole('menuitem', {
      name: 'Скачать исходный CSV',
    })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Аудит' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Повторный аудит' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить' })).toBeTruthy();
    expect(screen.queryByRole('menuitem', { name: 'Редактировать' })).toBeNull();
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Аудит',
    }));

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/'
      + '20000000-0000-0000-0000-000000000099',
    ));
  });

  it('opens a reproducible score explanation from the history score', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality?projectId=${project.id}`,
    );
    renderPage();

    const score = await screen.findByRole('button', {
      name: 'Открыть расчёт оценки 91,5',
    });
    fireEvent.click(score);

    await waitFor(() => {
      expect(window.location.pathname).toBe(
        `/ai-agent-testing/push-quality/${historyItem.runId}`,
      );
      expect(new URLSearchParams(window.location.search).get('view'))
        .toBe('score');
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });
  });

  it('restores the score explanation from a deep link', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}&view=score`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    renderPage(completed.runId);

    expect(await screen.findByRole('heading', {
      name: 'Общая оценка всего аудита',
    })).toBeTruthy();
    expect(screen.queryByText('Прозрачный расчёт')).toBeNull();
    expect(screen.getByText('Оценка отдельной строки')).toBeTruthy();
    expect(screen.getByText('Промпты и ответы LLM')).toBeTruthy();
    expect(screen.getByText('сумма оценок строк')).toBeTruthy();
    expect(screen.getByText('контрольный пересчёт')).toBeTruthy();
    expect(screen.getByText('Ясность')).toBeTruthy();
    expect(within(screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    })).getByRole('tab', {
      name: 'Расчёт оценки',
      selected: true,
    })).toBeTruthy();
    expect(pushApi.getPushScoreExplanation)
      .toHaveBeenCalledWith(completed.runId);
  });

  it('does not present an active audit wall-clock age as final duration', async () => {
    const activeHistoryItem: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '9f7f1a8d-9de0-42ed-be12-457ee5106802',
      status: 'AGGREGATING',
      durationMillis: 46_140_000,
      completedAt: null,
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 1,
      totalPages: 1,
      items: [activeHistoryItem],
    });

    renderPage();

    await screen.findByText('9f7f1a8d…6802');
    const activeRow = document.querySelector(
      `[data-row-id="${activeHistoryItem.runId}"]`,
    );
    expect(activeRow?.textContent).toContain('В процессе');
    expect(activeRow?.textContent).not.toContain('12 ч 49 мин');
  });

  it('shows audit actions in the shared table context menu', async () => {
    renderPage();

    await screen.findByText('ffffffffffff…');
    const historyRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();

    fireEvent.contextMenu(historyRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });

    expect(screen.getByRole('menuitem', { name: 'Аудит' })).toBeTruthy();
    expect(screen.getByRole('menuitem', {
      name: 'Повторный аудит',
    })).toBeTruthy();
    expect(screen.getByRole('menuitem', {
      name: 'Скачать исходный CSV',
    })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить' })).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: `Действия запуска ${historyItem.runId}`,
    })).toBeNull();
  });

  it('hides repeat audit when the uploaded file was never audited', async () => {
    const neverStartedItem: PushEvaluationHistoryItem = {
      ...historyItem,
      status: 'UPLOADED',
      startedAt: null,
      completedAt: null,
      durationMillis: 0,
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 1,
      totalPages: 1,
      items: [neverStartedItem],
    });

    renderPage();

    await screen.findByText('ffffffffffff…');
    const historyRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${neverStartedItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();
    fireEvent.contextMenu(historyRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });

    expect(screen.getByRole('menuitem', { name: 'Аудит' })).toBeTruthy();
    expect(screen.queryByRole('menuitem', {
      name: 'Повторный аудит',
    })).toBeNull();
  });

  it('starts a full repeat audit from the history row menu', async () => {
    confirmActionMock.mockResolvedValue(true);
    renderPage();

    await screen.findByText('ffffffffffff…');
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
      message: 'Будет создан новый запуск аудита. Исходный запуск и его результаты останутся без изменений.',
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

      await screen.findByText('ffffffffffff…');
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

    await screen.findByText('ffffffffffff…');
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

    expect(await screen.findByText('Полный повторный расчёт')).toBeTruthy();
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
      name: 'Изменить количество отображаемых строк: 0-1 из 1 строк показано',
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

    const rangeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 0-1 из 1 строк показано',
    });
    fireEvent.click(rangeButton);
    fireEvent.click(screen.getByRole('menuitem', { name: '200 строк' }));

    expect(await screen.findByText(
      'Не удалось загрузить историю проверок.',
    )).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку',
    })).toBeTruthy();

    const recoveryRange = screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: 0-0 из 0 строк показано',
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
    await openRunTab('Замечания');

    const rangeButton = await screen.findByRole('button', {
      name: /0-0.*0/,
    });
    fireEvent.click(rangeButton);
    expect(screen.queryByRole('menuitem', { name: '20 строк' })).toBeNull();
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
      name: 'Настройка колонок: 11 из 12',
    });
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
      name: 'Настройка колонок: 12 из 12',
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
        localStorage.getItem('table-settings-push-quality-history-v4') ?? '{}',
      ) as {
        columns?: Array<{ key: string; visible: boolean; order: number }>;
      };
      expect(stored.columns?.find(column => column.key === 'sourceFileType'))
        .toMatchObject({ visible: true, order: 1 });
    });
  });

  it('configures, persists, and resets history columns', async () => {
    const firstView = renderPage();

    const allColumnsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 11 из 12',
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
      name: 'Настройка колонок: 10 из 12',
    })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByText('91,5')).toBeNull();
    });
    await waitFor(() => {
      const stored = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history-v4') ?? '{}',
      ) as {
        columns?: Array<{ key: string; visible: boolean; order: number }>;
      };
      expect(stored.columns?.find(column => column.key === 'totalScore'))
        .toMatchObject({ visible: false, order: 11 });
    });

    firstView.unmount();
    renderPage();

    const persistedColumnsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 10 из 12',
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
      name: 'Настройка колонок: 11 из 12',
    })).toBeTruthy();
    expect(await screen.findByText('91,5')).toBeTruthy();
    await waitFor(() => {
      const stored = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history-v4') ?? '{}',
      ) as {
        columns?: Array<{ key: string; visible: boolean; order: number }>;
      };
      expect(stored.columns).toEqual(expect.arrayContaining([
        expect.objectContaining({
          key: 'sourceSha256',
          visible: true,
          order: 0,
        }),
        expect.objectContaining({
          key: 'sourceFileType',
          visible: false,
          order: 1,
        }),
        expect.objectContaining({
          key: 'runType',
          visible: true,
          order: 2,
        }),
        expect.objectContaining({
          key: 'createdAt',
          visible: true,
          order: 4,
        }),
        expect.objectContaining({
          key: 'updatedAt',
          visible: true,
          order: 5,
        }),
        expect.objectContaining({
          key: 'totalScore',
          visible: true,
          order: 11,
        }),
      ]));
    });
  });

  it('uses the shared TMS overflow contract for extreme table widths', async () => {
    const view = renderPage();

    await screen.findByRole('button', {
      name: 'Настройка колонок: 11 из 12',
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
