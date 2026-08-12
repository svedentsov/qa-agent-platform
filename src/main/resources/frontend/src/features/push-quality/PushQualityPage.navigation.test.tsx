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
    expect(new URLSearchParams(window.location.search).get('scope')).toBe('all');
    expect(new URLSearchParams(window.location.search).has('projectId')).toBe(false);
    expect(pushApi.listPushEvaluationHistoryAcrossProjects)
      .toHaveBeenCalledWith(
        [project],
        0,
        PUSH_QUALITY_PAGE_LIMITS.history.max,
      );
    expect(pushApi.listPushEvaluationHistory).not.toHaveBeenCalled();
    expect((screen.getByRole('button', {
      name: 'Загрузить файлы',
    }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('renders shared ToggleGroup-style section tabs above the table and keeps project context', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
    );
    const { container } = renderPage();
    const historyHeading = await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    });
    const sectionNav = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    const tabList = within(sectionNav).getByRole('tablist');
    const overviewTab = within(tabList).getByRole('tab', { name: 'Обзор' });
    const auditsTab = within(tabList).getByRole('tab', { name: 'Аудиты' });
    const profilesTab = within(tabList).getByRole('tab', {
      name: 'Профили проверки',
    });
    const evaluatorsTab = within(tabList).getByRole('tab', {
      name: 'Проверки',
    });
    const referencesTab = within(tabList).getByRole('tab', {
      name: 'Источники истины',
    });
    const dictionariesTab = within(tabList).getByRole('tab', {
      name: 'Справочники',
    });
    const uploadButton = screen.getByRole('button', {
      name: 'Загрузить файлы',
    });
    const navigationRow = sectionNav.parentElement;
    const pageHeader = document.querySelector(
      '[data-app-page-header="true"]',
    ) as HTMLElement;
    const sidebarToggle = screen.getByRole('button', {
      name: /список проектов/,
    });
    const breadcrumbs = within(pageHeader).getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const rootBreadcrumb = within(breadcrumbs).getByRole('button', {
      name: 'Аудит push-контента',
    });
    const auditsBreadcrumb = within(breadcrumbs).getByRole('button', {
      name: 'Аудиты',
      current: 'page',
    });

    expect(container.querySelector(
      '[data-push-quality-page][data-history-view="true"]',
    )).toBeTruthy();
    expect(within(tabList).getAllByRole('tab')).toHaveLength(7);
    expect(within(tabList).queryByRole('tab', {
      name: 'Шаблоны проверок',
    })).toBeNull();
    expect(overviewTab.compareDocumentPosition(auditsTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(referencesTab.compareDocumentPosition(dictionariesTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(profilesTab.getAttribute('aria-selected')).toBe('false');
    expect(evaluatorsTab.getAttribute('aria-selected')).toBe('false');
    expect(auditsTab.getAttribute('aria-selected')).toBe('true');
    expect(auditsTab.getAttribute('data-state')).toBe('active');
    expect(document.querySelector('[data-app-page-header]')?.contains(sectionNav))
      .toBe(false);
    expect(within(pageHeader).getAllByRole('button')).toEqual([
      sidebarToggle,
      rootBreadcrumb,
      auditsBreadcrumb,
    ]);
    expect(rootBreadcrumb.getAttribute('aria-current')).toBeNull();
    expect(rootBreadcrumb.compareDocumentPosition(auditsBreadcrumb)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(pageHeader).queryAllByRole('link')).toHaveLength(0);
    expect(
      sectionNav.compareDocumentPosition(historyHeading)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);
    expect(navigationRow?.getAttribute('data-push-quality-navigation-row'))
      .toBe('true');
    expect(navigationRow?.contains(sidebarToggle)).toBe(false);
    expect(navigationRow?.contains(uploadButton)).toBe(true);
    expect(uploadButton.querySelector('svg.lucide-upload')).toBeTruthy();
    expect(
      sectionNav.compareDocumentPosition(uploadButton)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);

    fireEvent.click(overviewTab);

    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality',
      );
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });

    fireEvent.click(referencesTab);

    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/references',
      );
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });
  });

  it('marks the shared 16px gutter contract and a persisted run workspace', () => {
    const { container } = renderPage(started.runId);

    expect(container.querySelector('[data-push-quality-section-shell="true"]')
      ?.getAttribute('data-push-quality-content-gutter')).toBe('16px');
    expect(container.querySelector('[data-run-detail="true"]')).toBeTruthy();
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
    expect(within(runNavigation).getAllByRole('link')).toHaveLength(4);
    const overviewLink = within(runNavigation).getByRole('link', {
      name: 'Итоги',
    });
    expect(overviewLink.getAttribute('aria-current')).toBe('location');
    expect(overviewLink.getAttribute('href'))
      .toBe('#push-quality-section-overview');

    expect(await screen.findByRole('heading', {
      name: 'Строки файла и статусы обработки',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
    expect(await screen.findByRole('heading', {
      name: 'Общая оценка всего аудита',
    })).toBeTruthy();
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

    await openRunTab('Расчёт оценки');
    expect(window.location.hash).toBe('#push-quality-section-score');
    expect(new URLSearchParams(window.location.search).has('view')).toBe(false);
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
    ['score', 'Расчёт оценки'],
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

    expect(within(runNavigation).getByRole('link', {
      name: 'Расчёт оценки',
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

    expect((await screen.findByRole('link', {
      name: 'Расчёт оценки',
    })).getAttribute('aria-current')).toBe('location');
    expect(screen.queryByRole('link', {
      name: 'Открыть карточку показателей в AgentOps',
    })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Новый файл' })).toBeNull();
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
    expect(historyHeaders.filter(Boolean)).toEqual([
      'Файл',
      'Тип проверки',
      'Статус',
      'Итог',
      'Оценка',
      'Токены',
      'Время',
      'Строки',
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
      expect(storedSettings.columnOrderRevision).toBe(1);
    });
    expect(screen.queryByRole('columnheader', {
      name: 'Проверка',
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
        PUSH_QUALITY_PAGE_LIMITS.history.max,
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
      name: 'Общая оценка всего аудита',
    })).toBeTruthy();
    expect(screen.queryByText('Прозрачный расчёт')).toBeNull();
    expect(screen.queryByText('Результат всего аудита показан в формуле ниже.'))
      .toBeNull();
    expect(screen.queryByText('Оценка отдельной строки')).toBeNull();
    expect(screen.queryByText('Промпты и ответы LLM')).toBeNull();
    expect(screen.getByText('сумма оценок строк')).toBeTruthy();
    expect(screen.getByText('контрольный пересчёт')).toBeTruthy();
    expect(screen.getByRole('meter', {
      name: 'Общая оценка аудита',
    }).getAttribute('aria-valuenow')).toBe('72');
    expect(screen.getByText('Ясность')).toBeTruthy();
    expect(screen.getByText('Строки по вердиктам')).toBeTruthy();
    expect(screen.getByText('Использование LLM')).toBeTruthy();
    expect(screen.getByText('Входные токены')).toBeTruthy();
    expect(screen.getByText('Выходные токены')).toBeTruthy();
    expect(screen.queryByText('Tone of Voice')).toBeNull();
    expect(within(screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    })).getByRole('link', {
      name: 'Расчёт оценки',
    }).getAttribute('aria-current')).toBe('location');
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
