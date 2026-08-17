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
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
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
  it('shows files from every accessible project in the global scope', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/audits?scope=all',
    );

    renderPage();

    expect(await screen.findByText('Все проекты')).toBeTruthy();
    const table = await screen.findByRole('table', {
      name: 'История проверок push-контента по всем проектам',
    });
    expect(within(table).getByRole('columnheader', { name: /Проект/ }))
      .toBeTruthy();
    expect(within(table).getByText(project.name)).toBeTruthy();
    expect(getComputedStyle(within(table).getAllByRole('row')[0])
      .gridTemplateColumns).toBe(
      '32px minmax(144px, 1fr) minmax(128px, 0.75fr) 80px '
      + '96px 80px 56px 48px 72px 80px 64px 72px 72px 72px '
      + '64px 64px 64px 136px 136px 80px',
    );
    expect(new URLSearchParams(window.location.search).get('scope')).toBe('all');
    expect(new URLSearchParams(window.location.search).has('projectId')).toBe(false);
    expect(pushApi.listPushEvaluationHistoryAcrossProjects)
      .toHaveBeenCalledWith(
        [project],
        0,
        PUSH_QUALITY_PAGE_LIMITS.history.uiDefault,
      );
    expect(pushApi.listPushEvaluationHistory).not.toHaveBeenCalled();
    const uploadButton = screen.getByRole('button', {
      name: 'Загрузить файлы',
    }) as HTMLButtonElement;
    expect(uploadButton.disabled).toBe(true);
    const navigationRow = uploadButton.closest(
      '[data-push-quality-navigation-row="true"]',
    );
    expect(navigationRow?.lastElementChild?.childElementCount).toBe(1);
  });

  it('marks the shared 16px gutter contract and a persisted run workspace', () => {
    const { container } = renderPage(started.runId);

    expect(container.querySelector('[data-push-quality-section-shell="true"]')
      ?.getAttribute('data-push-quality-content-gutter')).toBe('16px');
    expect(container.querySelector('[data-run-detail="true"]')).toBeTruthy();
  });

  it('opens an audit only from the file name, not from another row cell', async () => {
    renderPage();

    await screen.findByRole('table', {
      name: 'История проверок push-контента',
    });
    const historyRow = document.querySelector<HTMLElement>(
      `[data-table-row="true"][data-row-id="${historyItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();

    fireEvent.click(historyRow!.querySelector<HTMLElement>(
      '[data-column-key="status"]',
    )!);
    expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/audits');

    fireEvent.click(within(historyRow!).getByRole('button', {
      name: historyItem.sourceFilename!,
    }));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/${historyItem.runId}`,
    ));
  });

  it('restores an uploaded draft preview when the workspace is opened again', async () => {
    const persistedDraft = {
      ...draft,
      preflight: {
        ...draft.preflight,
        previewRows: [],
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(
      persistedDraft,
    );
    vi.mocked(pushApi.getPushEvaluationDraftPreview).mockResolvedValue(
      draft.preflight,
    );

    renderPage(draft.runId);

    const previewTable = await screen.findByRole('table', {
      name: 'Предпросмотр первых строк загруженного файла',
    });
    expect(await within(previewTable).findByText('recipient-1')).toBeTruthy();
    expect(within(previewTable).getByText('Скидка')).toBeTruthy();
    expect(within(previewTable).getByText('Только сегодня')).toBeTruthy();
    expect(screen.queryByText(
      'В файле нет строк для предпросмотра',
    )).toBeNull();
    expect((screen.getByLabelText(
      'Идентификатор получателя',
    ) as HTMLSelectElement).value).toBe('user_id');
    expect(pushApi.getPushEvaluationDraftPreview)
      .toHaveBeenCalledWith(draft.runId);
  });

  it('renders one report and uses the navigation row as section anchors', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const { container } = renderPage(completed.runId);

    const runNavigation = await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(runNavigation).getAllByRole('link')).toHaveLength(3);
    const overviewLink = within(runNavigation).getByRole('link', {
      name: 'Итоги',
    });
    expect(overviewLink.getAttribute('aria-current')).toBe('location');
    expect(overviewLink.getAttribute('href'))
      .toBe('#push-quality-section-overview');

    const sourceRowsHeading = await screen.findByRole('heading', {
      name: 'Строки файла и статусы обработки',
    });
    const metricsHeading = await screen.findByRole('heading', {
      name: 'Качество push-контента',
    });
    expect(sourceRowsHeading.compareDocumentPosition(metricsHeading)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
    expect(await screen.findByRole('heading', {
      name: 'Расчёт оценки',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Общая оценка всего аудита',
    })).toBeNull();
    expect(await screen.findByRole('heading', {
      name: 'Сравнение запусков',
    })).toBeTruthy();
    expect(container.querySelector('#push-quality-section-overview'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-sourceRows'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-score'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-comparison'))
      .toBeTruthy();

    expect(within(runNavigation).queryByRole('link', {
      name: 'Расчёт оценки',
    })).toBeNull();
    expect(screen.getByRole('heading', {
      name: 'Строки файла и статусы обработки',
    })).toBeTruthy();
    expect(screen.getByRole('heading', {
      name: 'Сравнение запусков',
    })).toBeTruthy();
  });

  it.each([
    ['overview', 'Итоги'],
    ['sourceRows', 'Строки файла'],
    ['comparison', 'Сравнение'],
  ] as const)(
    'restores the %s report section from the hash after a reload',
    async (view, label) => {
      window.history.replaceState(
        {},
        '',
        `/ai-agent-testing/push-quality/${completed.runId}`
          + `?projectId=${project.id}#push-quality-section-${view}`,
      );
      vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
      vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);

      const { container } = renderPage(completed.runId);
      const runNavigation = await screen.findByRole('navigation', {
        name: 'Разделы выбранного файла',
      });

      expect(within(runNavigation).getByRole('link', {
        name: label,
      }).getAttribute('aria-current')).toBe('location');
      expect(container.querySelector(`[data-run-tab="${view}"]`)).toBeTruthy();
    },
  );

  it('keeps the selected section in sync with browser hash history', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}#push-quality-section-overview`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    renderPage(completed.runId);
    const runNavigation = await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(runNavigation).getByRole('link', {
      name: 'Итоги',
    }).getAttribute('aria-current')).toBe('location');

    await act(async () => {
      window.history.pushState(
        {},
        '',
        `${window.location.pathname}${window.location.search}`
          + '#push-quality-section-score',
      );
      window.dispatchEvent(new HashChangeEvent('hashchange'));
    });

    expect(within(runNavigation).queryByRole('link', {
      name: 'Расчёт оценки',
    })).toBeNull();
    expect(within(runNavigation).getByRole('link', {
      name: 'Итоги',
    }).getAttribute('aria-current')).toBe('location');
  });

  it('keeps the unified report navigation free of unrelated actions', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}#push-quality-section-score`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    renderPage(completed.runId);

    const runNavigation = await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(runNavigation).queryByRole('link', {
      name: 'Расчёт оценки',
    })).toBeNull();
    expect(within(runNavigation).getByRole('link', {
      name: 'Итоги',
    }).getAttribute('aria-current')).toBe('location');
    expect(screen.queryByRole('link', {
      name: 'Открыть карточку показателей в AgentOps',
    })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Новый файл' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Версия 2' })).toBeNull();
  });

  it('shows the audit start action in draft navigation instead of a new file action', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${draft.runId}`
        + `?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(draft);

    renderPage(draft.runId);

    await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(await screen.findAllByRole('button', {
      name: 'Запустить аудит',
    })).toHaveLength(1);
    expect(screen.queryByRole('button', {
      name: 'Новый файл',
    })).toBeNull();
  });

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

  it('renders source rows without a duplicate findings table', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    renderPage(completed.runId);

    await openRunTab('Строки файла');
    expect(await screen.findByRole('cell', { name: '7' })).toBeTruthy();
    expect(screen.queryByRole('table', {
      name: 'Результаты проверки push-сообщений',
    })).toBeNull();
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
  });

  it('keeps available rows visible when v3 history is degraded and retries it', async () => {
    const completeHistory = {
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 1,
      totalPages: 1,
      items: [historyItem],
    };
    vi.mocked(pushApi.listPushEvaluationHistory)
      .mockResolvedValueOnce({
        ...completeHistory,
        degradedSources: [{
          apiVersion: 'v1',
          reasonCode: 'SERVICE_UNAVAILABLE',
          retryable: true,
        }],
      })
      .mockResolvedValue(completeHistory);

    renderPage();

    expect(await screen.findByText(/История загружена не полностью/))
      .toBeTruthy();
    expect(document.querySelector(
      `[data-row-id="${historyItem.runId}"]`,
    )).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Повторить загрузку',
    }));

    await waitFor(() => expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenCalledTimes(2));
    await waitFor(() => expect(screen.queryByText(
      /История загружена не полностью/,
    )).toBeNull());
  });

  it('shows prior project checks and opens a persisted result', async () => {
    localStorage.setItem('table-settings-push-quality-history', JSON.stringify({
      columns: [
        ['sourceSha256', true, 0],
        ['sourceFileType', false, 1],
        ['runType', true, 2],
        ['runId', true, 3],
        ['createdAt', true, 4],
        ['updatedAt', true, 5],
        ['status', true, 6],
        ['verdict', true, 7],
        ['totalRows', true, 8],
        ['totalTokens', true, 9],
        ['durationMillis', true, 10],
        ['totalScore', true, 11],
      ].map(([key, visible, order]) => ({ key, visible, order })),
    }));
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    })).toBeTruthy();
    expect(await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    )).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    })).toBeTruthy();
    const tokensHeader = screen.getByRole('columnheader', {
      name: 'Токены',
    });
    expect(tokensHeader).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'Токены · вход',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'Токены · выход',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'Цена · вход',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'Цена · выход',
    })).toBeTruthy();
    const historyHeader = document.querySelector('[data-table-header="true"]');
    expect(historyHeader?.querySelectorAll('[data-llm-direction="input"]'))
      .toHaveLength(2);
    expect(historyHeader?.querySelectorAll('[data-llm-direction="output"]'))
      .toHaveLength(2);
    expect(Array.from(
      historyHeader?.querySelectorAll('[data-llm-direction]') ?? [],
    ).every(icon => (
      icon.getAttribute('aria-hidden') === 'true'
      && icon.getAttribute('data-table-header-icon') === 'true'
    ))).toBe(true);
    ['inputTokens', 'outputTokens', 'inputCostUsd', 'outputCostUsd']
      .forEach((columnKey) => {
      const flowHeader = historyHeader?.querySelector(
        `[data-column-key="${columnKey}"]`,
      );
      const directionIcon = flowHeader?.querySelector(
        '[data-llm-direction]',
      ) as HTMLElement | null;
      expect(directionIcon).toBeTruthy();
      expect(directionIcon!.parentElement?.getAttribute(
        'data-flow-header-density',
      )).toBe('compact');
    });
    expect(screen.getByRole('columnheader', { name: 'Время' })).toBeTruthy();
    [
      'Оценка',
      'Строк',
      'Время',
      'Проверок',
      'Скорость',
      'Токены',
      'Токены · вход',
      'Токены · выход',
      'Цена',
      'Цена · вход',
      'Цена · выход',
      'Создано',
      'Обновлено',
    ].forEach((label) => {
      expect(within(screen.getByRole('columnheader', { name: label }))
        .getByRole('button', { name: label })).toBeTruthy();
    });
    const historyRow = document.querySelector(
      `[data-row-id="${historyItem.runId}"]`,
    );
    const historyStatus = within(historyRow as HTMLElement).getByText('Завершено');
    expect(historyStatus.getAttribute('data-app-status-badge')).toBe('true');
    expect(historyStatus.getAttribute('data-tone')).toBe('success');
    expect(within(historyRow as HTMLElement).getByText('Готово'))
      .toBeTruthy();
    expect(within(historyRow as HTMLElement).getByRole('button', {
      name: 'Открыть расчёт оценки 91,5',
    })).toBeTruthy();
    [
      'totalScore',
      'totalRows',
      'completedChecks',
      'durationMillis',
      'llmAverageLatencyMillis',
      'totalTokens',
      'inputTokens',
      'outputTokens',
      'totalCostUsd',
      'inputCostUsd',
      'outputCostUsd',
    ].forEach((columnKey) => {
      const cell = historyRow?.querySelector<HTMLElement>(
        `[data-column-key="${columnKey}"]`,
      );
      expect(cell).toBeTruthy();
      expect(cell?.className).not.toMatch(/(?:Right|Center)/);
    });
    const runTypeHeader = screen.getByRole('columnheader', {
      name: 'Проверка',
    });
    fireEvent.mouseEnter(
      within(runTypeHeader).getByText('Проверка').parentElement as HTMLElement,
    );
    const runTypeHeaderTooltip = await screen.findByRole('tooltip', {
      name: /Сценарий и глубина проверки/,
    });
    expect(runTypeHeaderTooltip.textContent)
      .toContain('применённые к файлу');
    fireEvent.mouseLeave(
      within(runTypeHeader).getByText('Проверка').parentElement as HTMLElement,
    );
    const runTypeValue = within(historyRow as HTMLElement)
      .getByText('Первичная');
    fireEvent.mouseEnter(runTypeValue.parentElement as HTMLElement);
    const runTypeValueTooltip = await screen.findByRole('tooltip', {
      name: /INITIAL/,
    });
    expect(runTypeValueTooltip.textContent).toContain('Первичная проверка');
    const totalRows = historyRow?.querySelector<HTMLElement>(
      '[data-column-key="totalRows"] span',
    );
    expect(totalRows?.textContent).toBe('12/12');
    fireEvent.mouseEnter(totalRows?.parentElement as HTMLElement);
    const rowsTooltip = await screen.findByRole('tooltip', {
      name: /Строки файла/,
    });
    expect(within(rowsTooltip).getByText('Проверено:').nextElementSibling?.textContent)
      .toBe('12');
    expect(within(rowsTooltip).getByText('Всего:').nextElementSibling?.textContent)
      .toBe('12');
    expect(historyRow?.textContent?.replace(/\s/g, '')).toContain('1842');
    expect(within(historyRow as HTMLElement).getByText('1 200')).toBeTruthy();
    expect(within(historyRow as HTMLElement).getByText('642')).toBeTruthy();
    const totalTokensCell = historyRow?.querySelector<HTMLElement>(
      '[data-column-key="totalTokens"]',
    );
    const tokensCellWrapper = totalTokensCell?.querySelector<HTMLElement>(
      '[data-table-cell-tooltip-owner="true"]',
    );
    expect(tokensCellWrapper).toBeTruthy();
    expect(getComputedStyle(tokensCellWrapper as HTMLElement).paddingLeft)
      .toBe(getComputedStyle(totalTokensCell as HTMLElement).paddingLeft);
    expect(historyRow?.querySelector('[data-column-key="completedChecks"]')
      ?.textContent).toBe('612');
    expect(within(historyRow as HTMLElement).getByText('800 мс')).toBeTruthy();
    expect(within(historyRow as HTMLElement).getByText('$0.0012')).toBeTruthy();
    expect(within(historyRow as HTMLElement).getByText('$0.0019')).toBeTruthy();
    expect(within(historyRow as HTMLElement).getByText('$0.0031')).toBeTruthy();
    expect(historyRow?.textContent).toContain('00:01:20');
    const duration = screen.getByText('00:01:20');
    fireEvent.mouseEnter(duration.parentElement as HTMLElement);
    const durationTooltip = await screen.findByRole('tooltip', {
      name: /Время выполнения/,
    });
    expect(durationTooltip.textContent).toContain('Время выполнения');
    expect(durationTooltip.textContent).toContain('80 000 мс');
    expect(within(historyRow as HTMLElement).getByText('Первичная'))
      .toBeTruthy();
    expect(screen.getByText('20000000…0099')).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Файл' })).toBeTruthy();
    expect(screen.queryByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toBeNull();
    expect(screen.getByRole('columnheader', {
      name: 'Проверка',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'ID запуска',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Создано' })).toBeTruthy();
    const historyHeaders = screen.getAllByRole('columnheader')
      .map(header => header.textContent?.trim());
    expect(historyHeaders.filter(Boolean)).toEqual([
      'Файл',
      'Проверка',
      'Статус',
      'Итог',
      'Оценка',
      'Строк',
      'Время',
      'Проверок',
      'Скорость',
      'Токены',
      'Токены · вход',
      'Токены · выход',
      'Цена',
      'Цена · вход',
      'Цена · выход',
      'Создано',
      'Обновлено',
      'ID запуска',
    ]);
    expect(historyHeaders.indexOf('Обновлено'))
      .toBe(historyHeaders.indexOf('Создано') + 1);
    await waitFor(() => {
      const storedSettings = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history') ?? '{}',
      ) as { columnOrderRevision?: number };
      expect(storedSettings.columnOrderRevision).toBe(8);
    });
    expect(screen.queryByRole('columnheader', {
      name: 'Тип проверки',
    })).toBeNull();
    expect(screen.queryByRole('button', {
      name: `Открыть результат Первичная проверка запуска ${
        historyItem.runId
      }`,
    })).toBeNull();
    expect(pushApi.listPushEvaluationHistory)
      .toHaveBeenCalledWith(
        project.id,
        0,
        PUSH_QUALITY_PAGE_LIMITS.history.uiDefault,
      );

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

  it('keeps one decimal for integer scores except the perfect score', async () => {
    const score58: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000058',
      sourceFilename: 'score-58.csv',
      totalScore: 58,
    };
    const score100: PushEvaluationHistoryItem = {
      ...historyItem,
      runId: '20000000-0000-0000-0000-000000000100',
      sourceFilename: 'score-100.csv',
      totalScore: 100,
    };
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 2,
      totalPages: 1,
      items: [score58, score100],
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
    );

    renderPage();

    expect((await screen.findByRole('button', {
      name: 'Открыть расчёт оценки 58,0',
    })).textContent).toBe('58,0');
    expect(screen.getByRole('button', {
      name: 'Открыть расчёт оценки 100',
    }).textContent).toBe('100');
  });

  it('opens a reproducible score explanation from the history score', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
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
      expect(window.location.hash).toBe('#push-quality-section-score');
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });
  });

  it('restores the score explanation from a deep link', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}#push-quality-section-score`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    renderPage(completed.runId);

    expect(await screen.findByRole('heading', {
      name: 'Расчёт оценки',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Общая оценка всего аудита',
    })).toBeNull();
    expect(screen.queryByText('Прозрачный расчёт')).toBeNull();
    expect(screen.queryByText('Результат всего аудита показан в формуле ниже.'))
      .toBeNull();
    expect(screen.queryByText('Оценка отдельной строки')).toBeNull();
    expect(screen.queryByText('Промпты и ответы LLM')).toBeNull();
    expect(screen.getByText('Строк с оценкой')).toBeTruthy();
    expect(screen.getByText('Состояние расчёта')).toBeTruthy();
    expect(screen.queryByRole('meter', {
      name: 'Общая оценка аудита',
    })).toBeNull();
    expect(screen.getByText('Ясность')).toBeTruthy();
    expect(screen.getByText('Строки по вердиктам')).toBeTruthy();
    expect(screen.getByText('Использование LLM')).toBeTruthy();
    expect(screen.getByText('Входные токены')).toBeTruthy();
    expect(screen.getByText('Выходные токены')).toBeTruthy();
    expect(screen.queryByText('Tone of Voice')).toBeNull();
    const runNavigation = screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(runNavigation).queryByRole('link', {
      name: 'Расчёт оценки',
    })).toBeNull();
    expect(within(runNavigation).getByRole('link', {
      name: 'Итоги',
    }).getAttribute('aria-current')).toBe('location');
    expect(pushApi.getPushScoreExplanation)
      .toHaveBeenCalledWith(completed.runId);
  });

  it('shows numeric group contributions and incomplete coverage without substituting zero', async () => {
    vi.mocked(pushApi.getPushScoreExplanation).mockResolvedValue({
      contractVersion: 'push-score-explanation-v2',
      runId: completed.runId,
      projectId: project.id,
      runStatus: 'COMPLETED',
      totalScore: 68.5,
      recomputedTotalScore: 68.5,
      totalsMatch: true,
      verdict: 'REVIEW',
      formulaCode: 'push-weighted-group-score-v1',
      roundingScale: 3,
      roundingMode: 'HALF_UP',
      scoreSum: 68.5,
      includedRowCount: 1,
      excludedRowCount: 0,
      totalRowCount: 2,
      partialFailureCount: 1,
      minimumRowScore: 68.5,
      maximumRowScore: 68.5,
      verdicts: [{ verdict: 'REVIEW', rowCount: 2 }],
      dimensions: [],
      scoreDefinitionVersion: 'push-profile-score-formula-v2',
      thresholdVersion: 'profile-display-bands-v2',
      hardGatePolicyVersion: 'push-hard-gate-policy-v1',
      versionsConsistent: true,
      semanticUsage: {
        attemptCount: 2,
        completedAttemptCount: 1,
        inputTokens: 80,
        outputTokens: 20,
        latencyMillis: 300,
      },
      llmTraceAccess: true,
      numericScore: {
        breakdownVersion: 'push-numeric-score-breakdown-v1',
        formulaSchemaVersion: 'push-profile-score-formula-v2',
        formulaSnapshotVersion: 'push-profile-score-formula-snapshot-v1',
        engineVersion: 'push-weighted-group-score-v1',
        formulaDigest: 'd'.repeat(64),
        scoreState: 'INCOMPLETE',
        score: 0.685,
        displayScore: 68.5,
        coverage: 0.75,
        expectedWeight: 2,
        applicableWeight: 2,
        completedWeight: 1.5,
        failedWeight: 0.5,
        notApplicableWeight: 0,
        bandCode: null,
        missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
        minimumCoverage: 0.9,
        totalRowCount: 2,
        scoredRowCount: 1,
        incompleteRowCount: 1,
        unavailableRowCount: 0,
        groups: [{
          groupId: 'CONTENT',
          label: 'Качество содержания',
          configuredWeightPercent: 100,
          effectiveWeight: 1,
          score: 0.685,
          displayScore: 68.5,
          weightedContribution: 0.685,
          coverage: 0.75,
          applicableWeight: 2,
          completedWeight: 1.5,
          failedWeight: 0.5,
          notApplicableWeight: 0,
          scoredRowCount: 1,
        }],
      },
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    renderPage(completed.runId);

    expect(await screen.findByText('75%')).toBeTruthy();
    expect(screen.getByText('Строк с оценкой').nextElementSibling?.textContent)
      .toBe('1');
    expect(screen.getByText('Качество содержания')).toBeTruthy();
    expect(screen.getByText('68,5 / 100')).toBeTruthy();
    expect(screen.getByText(/не подменяются оценкой 0/i)).toBeTruthy();
    expect(screen.getByText('push-weighted-group-score-v1')).toBeTruthy();
    expect(screen.getByText('EXCLUDE_WITH_COVERAGE')).toBeTruthy();
  });

  it('shows elapsed wall-clock time for an active audit', async () => {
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
    expect(activeRow?.querySelector('[data-column-key="durationMillis"]')
      ?.textContent).toBe('12:49:00');
    expect(activeRow?.textContent).not.toContain('В процессе');
  });

  it('shows audit actions in the shared table context menu', async () => {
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

    await screen.findByText(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );
    const historyRow = document.querySelector(
      `[data-table-row="true"][data-row-id="${neverStartedItem.runId}"]`,
    );
    expect(historyRow).toBeTruthy();
    expect(historyRow?.querySelector('[data-column-key="durationMillis"]')
      ?.textContent).toBe('—');
    fireEvent.contextMenu(historyRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });

    expect(screen.getByRole('menuitem', { name: 'Аудит' })).toBeTruthy();
    expect(screen.queryByRole('menuitem', {
      name: 'Повторный аудит',
    })).toBeNull();
  });

});
