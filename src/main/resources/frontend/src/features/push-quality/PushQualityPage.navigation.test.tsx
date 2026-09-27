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
      '32px minmax(230px, 1fr) minmax(128px, 1fr) minmax(80px, 1fr) '
      + '82px minmax(80px, 1fr) 56px 44px '
      + 'minmax(80px, 1fr) minmax(72px, 1fr) minmax(72px, 1fr) '
      + 'minmax(72px, 1fr) minmax(72px, 1fr) minmax(72px, 1fr) '
      + 'minmax(64px, 1fr) minmax(64px, 1fr) minmax(64px, 1fr) '
      + 'minmax(136px, 1fr) minmax(136px, 1fr)',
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
      name: 'Новый аудит',
    }) as HTMLButtonElement;
    expect(uploadButton.disabled).toBe(true);
    const navigationRow = uploadButton.closest(
      '[data-push-quality-navigation-row="true"]',
    );
    expect(navigationRow?.lastElementChild?.childElementCount).toBe(1);
  });

  it('marks the shared 8px gutter contract and a persisted run workspace', () => {
    const { container } = renderPage(started.runId);

    expect(container.querySelector('[data-push-quality-section-shell="true"]')
      ?.getAttribute('data-push-quality-content-gutter')).toBe('8px');
    expect(container.querySelector('[data-run-detail="true"]')).toBeTruthy();
  });

  it('opens an audit from the file link and preserves native new-tab gestures', async () => {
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

    const fileLink = within(historyRow!).getByRole('link', {
      name: new RegExp(historyItem.auditName),
    });
    expect(fileLink.textContent).toContain(historyItem.sourceFilename);
    expect(fileLink.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${historyItem.runId}`
      + `?projectId=${project.id}`,
    );

    fireEvent.click(fileLink, { ctrlKey: true });
    fireEvent.click(fileLink, { shiftKey: true });
    fireEvent(fileLink, new MouseEvent('auxclick', {
      bubbles: true,
      button: 1,
      cancelable: true,
    }));
    expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/audits');

    fireEvent.click(fileLink);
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
      name: 'Строки загруженного файла',
    });
    const pendingLayout = previewTable.closest(
      '[data-pending-audit-layout="stacked"]',
    );
    const setupRail = screen.getByRole('complementary', {
      name: 'Настройка аудита',
    });
    expect(pendingLayout).toBeTruthy();
    expect(pendingLayout?.contains(setupRail)).toBe(true);
    expect(pendingLayout?.firstElementChild).toBe(setupRail);
    expect(await within(previewTable).findByText('customer-42')).toBeTruthy();
    expect(within(previewTable).getByText('Скидка на кофе')).toBeTruthy();
    expect(within(previewTable).getByText('Только сегодня')).toBeTruthy();
    expect(screen.queryByText(
      'В файле нет строк для предпросмотра',
    )).toBeNull();
    expect((screen.getByLabelText(
      'Колонка для id',
    ) as HTMLSelectElement).value).toBe('id');
    expect(pushApi.getPushEvaluationDraftPreview)
      .toHaveBeenCalledWith(draft.runId);
  });

  it('shows the provisional setup navigation with empty disabled mappings', async () => {
    const view = renderPage();
    await waitForUploadReady();

    const contextNavigation = screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(contextNavigation).getAllByRole('link').map(link => (
      link.textContent?.trim()
    ))).toEqual(['Обзор']);
    expect(within(contextNavigation).getByRole('link', {
      name: 'Обзор',
    }).getAttribute('aria-current')).toBe('location');

    const rail = screen.getByRole('complementary', {
      name: 'Сводка аудита',
    });
    const setupTab = within(rail).getByRole('tab', { name: 'Настройка' });
    expect(setupTab.getAttribute('aria-selected')).toBe('true');
    const setupPanel = within(rail).getByRole('tabpanel', {
      name: 'Настройка',
    });
    for (const header of [
      'push_title', 'push_text', 'id', 'insight_title', 'insight_description',
    ]) {
      const mapping = within(setupPanel).getByRole('combobox', {
        name: `Колонка для ${header}`,
      }) as HTMLSelectElement;
      expect(mapping.disabled).toBe(true);
      expect(mapping.options).toHaveLength(1);
    }
    expect(within(setupPanel).getByLabelText(
      'Контекст кампании (необязательно)',
    )).toBeTruthy();
    expect(screen.getByRole('heading', {
      name: 'Предпросмотр строк файла',
    })).toBeTruthy();
    const emptyPreview = await screen.findByRole('table', {
      name: 'Пустой предпросмотр строк файла',
    });
    expect(within(emptyPreview).getByRole('columnheader', {
      name: 'Строка',
    })).toBeTruthy();
    expect(within(emptyPreview).getByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();
    expect(emptyPreview.querySelectorAll('[data-row-id]')).toHaveLength(0);
    expect(within(emptyPreview).getByText(
      'Выберите CSV или XLSX, чтобы увидеть строки файла.',
    )).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Экспорт строк файла' }))
      .toBeNull();
    expect(screen.queryByRole('button', { name: 'Обновить строки файла' }))
      .toBeNull();
    expect(screen.queryByText('customer-42')).toBeNull();
    expect((screen.getByRole('button', {
      name: 'Запустить аудит',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(view.container.querySelector('[data-provisional-summary-rail="true"]'))
      .toBeTruthy();
    expect(pushApi.getPushEvaluationStatus).not.toHaveBeenCalled();
    expect(pushApi.getPushEvaluationDraftPreview).not.toHaveBeenCalled();
    expect(pushApi.downloadPushSourceCsv).not.toHaveBeenCalled();
    expect(pushApi.uploadPushEvaluationCsv).not.toHaveBeenCalled();
  });

  it('uses the shared right rail for an uploaded draft without showing an audit score', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${draft.runId}`
        + `?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(draft);

    const { container } = renderPage(draft.runId);
    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    const tabs = within(rail).getByRole('tablist', {
      name: 'Навигация правой области аудита',
    });
    const summaryTab = within(tabs).getByRole('tab', { name: 'Сводка' });
    const setupTab = within(tabs).getByRole('tab', { name: 'Настройка' });
    const evidenceTab = within(tabs).getByRole('tab', {
      name: 'Доказательства',
    });

    expect(container.querySelector('[data-run-summary="true"]')).toBeTruthy();
    expect(screen.getByRole('separator', {
      name: 'Изменить ширину сводки аудита',
    })).toBeTruthy();
    expect(within(tabs).getAllByRole('tab').map(tab => tab.textContent))
      .toEqual(['Сводка', 'Настройка', 'Доказательства']);
    expect(setupTab.getAttribute('aria-selected')).toBe('true');
    const setupPanel = within(rail).getByRole('tabpanel', {
      name: 'Настройка',
    });
    expect(within(setupPanel).getAllByRole('combobox').map(field => (
      field.getAttribute('aria-label')
    ))).toEqual([
      'Колонка для push_title',
      'Колонка для push_text',
      'Колонка для id',
      'Колонка для insight_title',
      'Колонка для insight_description',
    ]);
    const mappingFields = within(setupPanel).getAllByRole('combobox');
    const campaignContext = within(setupPanel).getByLabelText(
      'Контекст кампании (необязательно)',
    );
    expect(mappingFields[4].compareDocumentPosition(campaignContext)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(setupPanel).queryByText(/Не участвуют в проверке:/))
      .toBeNull();
    expect(within(setupPanel).queryByRole('heading')).toBeNull();
    expect(within(screen.getByRole('complementary', {
      name: 'Настройка аудита',
    })).queryByRole('combobox', { name: 'Колонка для push_title' }))
      .toBeNull();
    expect(screen.queryByRole('heading', {
      name: 'Правила проверки',
    })).toBeNull();
    expect(screen.queryByText(
      'AI-проверки используются как подсказки и не могут самостоятельно ужесточить итог.',
    )).toBeNull();
    expect(screen.queryByLabelText('Источник истины')).toBeNull();
    const centralArea = container.querySelector(
      '[data-pending-audit-main="true"]',
    );
    const setupRegion = screen.getByRole('complementary', {
      name: 'Настройка аудита',
    });
    const setupFeedback = setupRegion.querySelector(
      '[data-run-setup-feedback="true"]',
    );
    const setupHeading = within(setupRegion).getByRole('heading', {
      name: 'Настройте аудит',
    });
    expect(setupHeading.parentElement?.parentElement?.nextElementSibling)
      .toBe(setupFeedback);
    const overviewTarget = container.querySelector(
      '#push-quality-section-overview',
    );
    expect(setupFeedback?.contains(overviewTarget)).toBe(true);
    expect(centralArea?.contains(overviewTarget)).toBe(false);
    expect(centralArea).toBeTruthy();
    ['Строк', 'Кодировка', 'Разделитель', 'SHA-256'].forEach((label) => {
      expect(within(centralArea as HTMLElement).queryByText(label, {
        exact: true,
      })).toBeNull();
    });
    fireEvent.click(summaryTab);
    expect(summaryTab.getAttribute('aria-selected')).toBe('true');
    const summaryPanel = within(rail).getByRole('tabpanel', {
      name: 'Сводка',
    });
    expect(within(summaryPanel).queryByText('из 100')).toBeNull();
    expect(within(summaryPanel).getByRole('heading', {
      name: 'Метаданные файла',
    })).toBeTruthy();
    for (const label of [
      'Файл', 'Загружен', 'Строк', 'Кодировка', 'Разделитель', 'SHA-256', 'Источник',
    ]) {
      expect(within(summaryPanel).getAllByText(label, { exact: true })).toHaveLength(1);
    }
    expect(within(summaryPanel).getByText('Колонки push')).toBeTruthy();
    expect(within(summaryPanel).getByText('Сопоставлены')).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'Настройте аудит' })).toBeTruthy();

    fireEvent.click(setupTab);
    fireEvent.change(within(setupPanel).getByRole('combobox', {
      name: 'Колонка для push_title',
    }), { target: { value: '' } });
    expect((screen.getByRole('button', {
      name: 'Запустить аудит',
    }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(summaryTab);
    expect(within(summaryPanel).getByText('Требуют настройки')).toBeTruthy();

    fireEvent.click(evidenceTab);
    expect(evidenceTab.getAttribute('aria-selected')).toBe('true');
    const evidencePanel = within(rail).getByRole('tabpanel', {
      name: 'Доказательства',
    });
    expect(within(evidencePanel).getByText(
      'Доказательства появятся после запуска аудита.',
    )).toBeTruthy();
    expect(within(evidencePanel).queryByRole('heading', {
      name: 'Метаданные файла',
    })).toBeNull();
    for (const label of [
      'Файл', 'Загружен', 'Строк', 'Кодировка', 'Разделитель', 'SHA-256', 'Источник',
    ]) {
      expect(within(evidencePanel).queryByText(label, { exact: true })).toBeNull();
    }
    expect(within(evidencePanel).queryByText('Информация о запуске')).toBeNull();
    fireEvent.click(summaryTab);
    expect(summaryTab.getAttribute('aria-selected')).toBe('true');
  });

  it('renders one report and uses the navigation row as section anchors', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const { container } = renderPage(completed.runId);

    const runNavigation = await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(runNavigation).getAllByRole('link')).toHaveLength(4);
    const overviewLink = within(runNavigation).getByRole('link', {
      name: 'Обзор',
    });
    await waitFor(() => {
      expect(overviewLink.getAttribute('aria-current')).toBe('location');
    });
    expect(overviewLink.getAttribute('href'))
      .toBe('#push-quality-section-overview');

    const sourceRowsHeading = await screen.findByRole('heading', {
      name: 'Строки файла',
    });
    const metricsHeading = await screen.findByRole('heading', {
      name: 'Качество push-контента',
    });
    expect(metricsHeading.compareDocumentPosition(sourceRowsHeading)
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
    expect(screen.queryByRole('heading', {
      name: 'Сравнение запусков',
    })).toBeNull();
    expect(container.querySelector('#push-quality-section-overview'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-sourceRows'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-evaluatorResults'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-allEvaluatorResults'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-score'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-section-comparison'))
      .toBeNull();

    expect(within(runNavigation).getByRole('link', {
      name: 'Все проверки',
    }).getAttribute('href')).toBe(
      '#push-quality-section-allEvaluatorResults',
    );
    expect(within(runNavigation).queryByRole('link', {
      name: 'Расчёт оценки',
    })).toBeNull();
    const centralReport = container.querySelector(
      '[data-run-report-content="true"]',
    );
    within(runNavigation).getAllByRole('link').forEach((link) => {
      const target = document.getElementById(
        link.getAttribute('aria-controls') ?? '',
      );
      expect(target).toBeTruthy();
      expect(centralReport?.contains(target)).toBe(true);
      expect(target?.closest('[data-summary-rail="true"]')).toBeNull();
    });
    expect(screen.getByRole('heading', {
      name: 'Строки файла',
    })).toBeTruthy();
    expect(within(runNavigation).queryByRole('link', {
      name: 'Сравнение',
    })).toBeNull();
  });

  it('keeps the first section active while a hashless report layout settles', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const sectionTops: Record<string, number> = {
      'push-quality-section-sourceRows': 240,
      'push-quality-section-evaluatorResults': 360,
      'push-quality-section-allEvaluatorResults': 480,
      'push-quality-section-overview': 0,
    };
    const geometry = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
      .mockImplementation(function mockReportGeometry(this: HTMLElement) {
        return new DOMRect(0, sectionTops[this.id] ?? 0, 100, 100);
      });

    try {
      renderPage(completed.runId);
      const runNavigation = await screen.findByRole('navigation', {
        name: 'Разделы выбранного файла',
      });
      const overviewLink = within(runNavigation).getByRole('link', {
        name: 'Обзор',
      });

      await act(async () => {
        await new Promise<void>((resolve) => window.setTimeout(resolve, 80));
      });

      expect(overviewLink.getAttribute('aria-current')).toBe('location');
      expect(within(runNavigation).getByRole('link', {
        name: 'Строки файла',
      }).getAttribute('aria-current')).toBeNull();
      expect(window.location.hash).toBe('');
    } finally {
      geometry.mockRestore();
    }
  });

  it('tracks active report navigation in the same order as a completed report', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${retryable.runId}`
        + `?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(retryable);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const sectionOffsets: Record<string, { height: number; top: number }> = {
      'push-quality-section-overview': { height: 400, top: 0 },
      'push-quality-section-sourceRows': { height: 460, top: 400 },
      'push-quality-section-evaluatorResults': { height: 460, top: 860 },
      'push-quality-section-allEvaluatorResults': { height: 460, top: 1_320 },
    };
    const geometry = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
      .mockImplementation(function mockScrollableReportGeometry(this: HTMLElement) {
        const root = document.querySelector<HTMLElement>('[data-push-quality-page]');
        if (this === root) return new DOMRect(0, 96, 1_200, 816);
        const section = sectionOffsets[this.id];
        if (!section) return new DOMRect(0, 0, 100, 100);
        return new DOMRect(
          0,
          96 + section.top - (root?.scrollTop ?? 0),
          1_000,
          section.height,
        );
      });
    const nativeGetComputedStyle = window.getComputedStyle.bind(window);
    const computedStyle = vi.spyOn(window, 'getComputedStyle')
      .mockImplementation((element, pseudoElement) => {
        const style = nativeGetComputedStyle(element, pseudoElement);
        if (!(element as HTMLElement).hasAttribute('data-push-quality-page')) {
          return style;
        }
        return new Proxy(style, {
          get(target, property) {
            if (property === 'overflowY') return 'auto';
            const value = Reflect.get(target, property, target);
            return typeof value === 'function' ? value.bind(target) : value;
          },
        });
      });

    try {
      const { container } = renderPage(retryable.runId);
      const runNavigation = await screen.findByRole('navigation', {
        name: 'Разделы выбранного файла',
      });
      const scrollRoot = container.querySelector<HTMLElement>(
        '[data-push-quality-page]',
      );
      expect(scrollRoot).toBeTruthy();
      Object.defineProperties(scrollRoot!, {
        clientHeight: { configurable: true, value: 816 },
        scrollHeight: { configurable: true, value: 1_780 },
        scrollTop: { configurable: true, value: 0, writable: true },
      });
      expect(window.getComputedStyle(scrollRoot!).overflowY).toBe('auto');

      expect(within(runNavigation).getAllByRole('link').map(link => link.textContent))
        .toEqual(['Обзор', 'Строки файла', 'Проверки', 'Все проверки']);

      await act(async () => {
        await new Promise<void>((resolve) => window.setTimeout(resolve, 80));
      });

      scrollRoot!.scrollTop = 900;
      fireEvent.scroll(scrollRoot!);
      await waitFor(() => expect(within(runNavigation).getByRole('link', {
        name: 'Проверки',
      }).getAttribute('aria-current')).toBe('location'));
      expect(window.location.hash).toBe(
        '#push-quality-section-evaluatorResults',
      );

      scrollRoot!.scrollTop = 0;
      fireEvent.scroll(scrollRoot!);
      await waitFor(() => expect(within(runNavigation).getByRole('link', {
        name: 'Обзор',
      }).getAttribute('aria-current')).toBe('location'));
      expect(within(runNavigation).getByRole('link', {
        name: 'Строки файла',
      }).getAttribute('aria-current')).toBeNull();
      expect(window.location.hash).toBe('#push-quality-section-overview');

      scrollRoot!.scrollTop = 964;
      fireEvent.scroll(scrollRoot!);
      await waitFor(() => expect(within(runNavigation).getByRole('link', {
        name: 'Все проверки',
      }).getAttribute('aria-current')).toBe('location'));
      expect(window.location.hash).toBe('#push-quality-section-allEvaluatorResults');
    } finally {
      computedStyle.mockRestore();
      geometry.mockRestore();
    }
  });

  it('returns section selection to scroll tracking after opening overview', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${completed.runId}`
        + `?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const sectionOffsets: Record<string, { height: number; top: number }> = {
      'push-quality-section-overview': { height: 1_200, top: 0 },
      'push-quality-section-sourceRows': { height: 460, top: 1_200 },
      'push-quality-section-evaluatorResults': { height: 460, top: 1_660 },
      'push-quality-section-allEvaluatorResults': { height: 460, top: 2_120 },
    };
    const geometry = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
      .mockImplementation(function mockScrollableReportGeometry(this: HTMLElement) {
        const root = document.querySelector<HTMLElement>('[data-push-quality-page]');
        if (this === root) return new DOMRect(0, 96, 1_200, 816);
        const section = sectionOffsets[this.id];
        if (!section) return new DOMRect(0, 0, 100, 100);
        return new DOMRect(
          0,
          96 + section.top - (root?.scrollTop ?? 0),
          1_000,
          section.height,
        );
      });
    const nativeGetComputedStyle = window.getComputedStyle.bind(window);
    const computedStyle = vi.spyOn(window, 'getComputedStyle')
      .mockImplementation((element, pseudoElement) => {
        const style = nativeGetComputedStyle(element, pseudoElement);
        if (!(element as HTMLElement).hasAttribute('data-push-quality-page')) {
          return style;
        }
        return new Proxy(style, {
          get(target, property) {
            if (property === 'overflowY') return 'auto';
            const value = Reflect.get(target, property, target);
            return typeof value === 'function' ? value.bind(target) : value;
          },
        });
      });

    try {
      const { container } = renderPage(completed.runId);
      const runNavigation = await screen.findByRole('navigation', {
        name: 'Разделы выбранного файла',
      });
      const scrollRoot = container.querySelector<HTMLElement>(
        '[data-push-quality-page]',
      );
      expect(scrollRoot).toBeTruthy();
      Object.defineProperties(scrollRoot!, {
        clientHeight: { configurable: true, value: 816 },
        scrollHeight: { configurable: true, value: 3_200 },
        scrollTop: { configurable: true, value: 0, writable: true },
      });

      await act(async () => {
        await new Promise<void>((resolve) => window.setTimeout(resolve, 80));
      });

      fireEvent.click(within(runNavigation).getByRole('link', {
        name: 'Обзор',
      }));
      await waitFor(() => expect(within(runNavigation).getByRole('link', {
        name: 'Обзор',
      }).getAttribute('aria-current')).toBe('location'));

      await act(async () => {
        window.dispatchEvent(new HashChangeEvent('hashchange'));
      });
      fireEvent(scrollRoot!, new Event('scrollend'));
      fireEvent.wheel(scrollRoot!, { deltaY: -900 });
      scrollRoot!.scrollTop = 1_700;
      fireEvent.scroll(scrollRoot!);

      await waitFor(() => expect(within(runNavigation).getByRole('link', {
        name: 'Проверки',
      }).getAttribute('aria-current')).toBe('location'));
      expect(window.location.hash).toBe(
        '#push-quality-section-evaluatorResults',
      );
    } finally {
      computedStyle.mockRestore();
      geometry.mockRestore();
    }
  });

  it.each([
    ['overview', 'Обзор'],
    ['sourceRows', 'Строки файла'],
    ['evaluatorResults', 'Проверки'],
    ['allEvaluatorResults', 'Все проверки'],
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
      name: 'Обзор',
    }).getAttribute('aria-current')).toBe('location');

    await act(async () => {
      window.history.pushState(
        {},
        '',
        `${window.location.pathname}${window.location.search}`
          + '#push-quality-section-allEvaluatorResults',
      );
      window.dispatchEvent(new HashChangeEvent('hashchange'));
    });

    expect(within(runNavigation).getByRole('link', {
      name: 'Все проверки',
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
      name: 'Обзор',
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
    expect(screen.queryByText('user-19af')).toBeNull();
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
    const sourceRowsTable = await screen.findByRole('table', {
      name: 'Строки загруженного файла',
    });
    expect(within(sourceRowsTable).queryByRole('cell', { name: '7' })).toBeNull();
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

    expect((await screen.findByRole('link', {
      name: 'Открыть расчёт оценки 58.00',
    })).textContent).toBe('58.00');
    expect(screen.getByRole('link', {
      name: 'Открыть расчёт оценки 100.0',
    }).textContent).toBe('100.0');
  });

  it('opens a reproducible score explanation from the history score', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
    );
    renderPage();

    const score = await screen.findByRole('link', {
      name: 'Открыть расчёт оценки 91.50',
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
      name: 'Обзор',
    }).getAttribute('aria-current')).toBe('location');
    expect(pushApi.getPushScoreExplanation)
      .toHaveBeenCalledWith(completed.runId);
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

    const activeAuditLink = await screen.findByRole('link', {
      name: /Проверка push-контента/,
    });
    expect(activeAuditLink.textContent).toContain(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );
    const activeRow = document.querySelector(
      `[data-row-id="${activeHistoryItem.runId}"]`,
    );
    expect(activeRow?.querySelector('[data-column-key="durationMillis"]')
      ?.textContent).toBe('12:49:00');
    expect(activeRow?.textContent).not.toContain('В процессе');
  });

});
