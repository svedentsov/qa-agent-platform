import {
  act,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { createQueryClient } from '../../queryClient';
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

describe('PushQualityPage results and exports', () => {
  it('shows frozen plan metadata without listing its checks', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      ...completed,
      evaluatorPlan: {
        profileId: '20000000-0000-0000-0000-000000000001',
        profileFamilyId: '10000000-0000-0000-0000-000000000001',
        profileVersion: 1,
        publicationVersion: 'push-evaluator-profile-v1-publication-v1',
        executionPlanDigest: 'b'.repeat(64),
        bindings: [{
          evaluatorCode: 'TOV_TITLE_LENGTH',
          evaluatorVersionId: '30000000-0000-0000-0000-000000000001',
          evaluatorVersion: 1,
          familyCode: 'TONE_OF_VOICE',
          taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
        }],
      },
    });

    renderPage(completed.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    fireEvent.click(within(rail).getByRole('tab', { name: 'Доказательства' }));
    const plan = await screen.findByRole('region', {
      name: 'Зафиксированный конфигурируемый план проверки',
    });
    expect(within(plan).getByRole('heading', {
      name: 'Конфигурируемый план',
    })).toBeTruthy();
    expect(within(plan).getByTitle('b'.repeat(64))).toBeTruthy();
    expect(within(plan).getByRole('link', {
      name: 'Версия 1',
    })).toBeTruthy();
    expect(within(plan).queryByRole('table', {
      name: 'Зафиксированный план проверок',
    })).toBeNull();
  });

  it('omits the removed metric blocks from the report', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    renderPage(completed.runId, 1_000 * 60 * 5, true);
    expect(await screen.findByRole('heading', {
      name: 'Качество push-контента',
    })).toBeTruthy();
    for (const name of [
      'Ключевые показатели',
      'Точные таблицы',
      'Что не удалось оценить',
    ]) {
      expect(screen.queryByRole('heading', {name})).toBeNull();
    }
    expect(screen.queryByRole('table', {
      name: 'Распределения и состав показателей аудита',
    })).toBeNull();
  });

  it('omits run trends from the completed audit page', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);

    renderPage(completed.runId, 1_000 * 60 * 5, true);

    expect(await screen.findByRole('heading', {
      name: 'Качество push-контента',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Динамика по запускам',
    })).toBeNull();
    expect(pushApi.getPushMetricTrends).not.toHaveBeenCalled();
  });

  it('explains a low file-quality verdict from server metrics', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    const dashboard = await vi.mocked(pushApi.getPushDashboard)(
      completed.runId,
      {},
    );
    const scalar = (metricKey: string, value: number) => ({
      ...dashboard.metrics[0],
      metricKey,
      valueType: 'SCALAR' as const,
      grain: 'RUN' as const,
      unit: 'COUNT',
      status: 'AVAILABLE' as const,
      totalPopulation: 76,
      eligiblePopulation: 76,
      evaluatedPopulation: 76,
      value,
    });
    vi.mocked(pushApi.getPushDashboard).mockResolvedValue({
      ...dashboard,
      runId: completed.runId,
      registeredMetricCount: 6,
      systemBatchVerdict: 'REVIEW',
      effectiveBatchVerdict: 'REVIEW',
      totalPopulation: 76,
      filteredPopulation: 76,
      metrics: [
        scalar('batch_quality_score', 38.4),
        scalar('review_rows', 2),
        scalar('blocked_rows', 4),
        { ...scalar('exact_duplicate_rate', 0.08), valueType: 'RATE' },
        { ...scalar('near_duplicate_rate', 0.64), valueType: 'RATE' },
        scalar('effective_variant_count', 17.5),
      ],
    });

    renderPage(completed.runId, 1_000 * 60 * 5, true);

    const title = await screen.findByText(
      'Система видит низкое качество файла — нужна доработка.',
    );
    const summary = title.closest('[data-push-file-quality-summary]');
    expect(summary).toBeTruthy();
    expect(summary?.textContent).toContain('средняя оценка 38,4 из 100');
    expect(summary?.textContent).toContain(
      'редакторская проверка нужна для 2 из 76 строк',
    );
    expect(summary?.textContent).toContain('заблокировано 4 строк');
    expect(summary?.textContent).toContain('точные повторы: 8%');
    expect(summary?.textContent).toContain(
      'близкие по смыслу повторы: 64%',
    );
    expect(summary?.textContent).toContain(
      'эффективно различных вариантов: 17,5',
    );
    const reviewRowsAction = within(summary as HTMLElement).getByRole(
      'button',
      { name: 'Показать 2 строки, требующие проверки' },
    );

    fireEvent.click(reviewRowsAction);

    await waitFor(() => expect(pushApi.getPushDashboard).toHaveBeenLastCalledWith(
      completed.runId,
      { effectiveVerdict: 'REVIEW' },
      'opaque-token',
    ));
    expect(window.location.hash).toBe('#push-quality-section-sourceRows');
    expect(new URLSearchParams(window.location.search).get('effectiveVerdict'))
      .toBe('REVIEW');
  });

  it('separates technical partial execution from the file-quality verdict', async () => {
    const partialRun = {
      ...completed,
      totalRows: 22,
      processedRows: 22,
      partialFailure: true,
      partialFailureCount: 22,
    };
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(partialRun);
    const dashboard = await vi.mocked(pushApi.getPushDashboard)(
      partialRun.runId,
      {},
    );
    vi.mocked(pushApi.getPushDashboard).mockResolvedValue({
      ...dashboard,
      runId: partialRun.runId,
      registeredMetricCount: 1,
      systemBatchVerdict: 'REVIEW',
      effectiveBatchVerdict: 'REVIEW',
      totalPopulation: 22,
      filteredPopulation: 22,
      metrics: [{
        ...dashboard.metrics[0],
        metricKey: 'batch_quality_score',
        valueType: 'SCALAR',
        grain: 'RUN',
        unit: 'SCORE',
        status: 'AVAILABLE',
        totalPopulation: 22,
        eligiblePopulation: 22,
        evaluatedPopulation: 22,
        value: 38.4,
      }],
    });

    renderPage(partialRun.runId, 1_000 * 60 * 5, true);

    const title = await screen.findByText(
      'Аудит завершён частично: результат качества нельзя считать полным.',
    );
    const summary = title.closest('[data-push-file-quality-summary]');
    expect(summary).toBeTruthy();
    expect(summary?.textContent).toContain(
      'Строк с неполным результатом: 22',
    );
    expect(summary?.textContent).toContain(
      'Доступные показатели относятся к завершённой части проверок',
    );
    expect(screen.queryByText(
      'Система видит низкое качество файла — нужна доработка.',
    )).toBeNull();
    expect(screen.getByText(/Представление метрик:/)).toBeTruthy();
    expect(screen.getByText(/Исполнение проверок:/)).toBeTruthy();
    expect(screen.getByText('Строк с ошибками')).toBeTruthy();
  });

  it('renders distribution metrics as charts in the summary rail', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    const dashboard = await vi.mocked(pushApi.getPushDashboard)(
      completed.runId,
      {},
    );
    vi.mocked(pushApi.getPushDashboard).mockResolvedValue({
      ...dashboard,
      runId: completed.runId,
      registeredMetricCount: 1,
      metrics: [{
        ...dashboard.metrics[0],
        metricKey: 'row_verdict_distribution',
        valueType: 'CATEGORY_SERIES',
        grain: 'RUN',
        unit: 'COUNT',
        status: 'AVAILABLE',
        totalPopulation: 2,
        eligiblePopulation: 2,
        evaluatedPopulation: 2,
        buckets: [{
          key: 'REVIEW',
          count: 1,
          rate: 0.5,
        }, {
          key: 'READY',
          count: 1,
          rate: 0.5,
        }],
      }],
    });

    renderPage(completed.runId, 1_000 * 60 * 5, true);

    const chart = await screen.findByRole('region', {
      name: 'Распределение вердиктов: распределение',
    });
    expect(within(chart).getByRole('button', {
      name: /Показать строки: Требует проверки/,
    })).toBeTruthy();
    expect(within(chart).getByRole('button', {
      name: /Показать строки: Готово/,
    })).toBeTruthy();
    expect(screen.queryByRole('table', {
      name: 'Распределения и состав показателей аудита',
    })).toBeNull();
  });

  it('drills down from a chart with the anchored snapshot', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    vi.mocked(pushApi.getPushDashboard).mockImplementation(
      async (_runId, filters) => ({
      snapshotToken: filters.effectiveVerdict
        ? 'filtered-token'
        : 'opaque-token',
      runId: completed.runId,
      runDecisionVersion: 3,
      reviewCutoff: '2026-07-28T00:05:00Z',
      dataWatermark: '2026-07-28T00:05:00Z',
      configFingerprint: 'a'.repeat(64),
      filterSchemaVersion: 'push-filter-v1',
      filtersFingerprint: 'b'.repeat(64),
      appliedFilters: {},
      metricCatalogVersion: 'push-metrics-v1',
      registeredMetricCount: 1,
      systemBatchVerdict: 'REVIEW',
      effectiveBatchVerdict: 'REVIEW',
      totalPopulation: 1,
      filteredPopulation: 1,
      generatedAt: '2026-07-28T00:05:00Z',
      expiresAt: '2026-07-28T00:20:00Z',
      isCurrent: true,
      metrics: [{
        schemaVersion: 'push-metric-v1',
        metricKey: 'row_verdict_distribution',
        definitionVersion: 'metric-v1',
        valueType: 'CATEGORY_SERIES',
        grain: 'RUN',
        unit: 'COUNT',
        status: 'AVAILABLE',
        totalPopulation: 1,
        eligiblePopulation: 1,
        evaluatedPopulation: 1,
        denominatorCode: 'FILTERED_ROWS',
        roundingMode: 'HALF_UP',
        precision: 4,
        reasonCounts: {},
        reasonCode: null,
        configFingerprint: 'a'.repeat(64),
        populationFingerprint: 'c'.repeat(64),
        taxonomyVersion: 'push-row-verdict-v1',
        denominator: 1,
        buckets: [{
          key: 'REVIEW',
          count: 1,
          rate: 1,
        }],
      }],
    }));

    renderPage(completed.runId, 1_000 * 60 * 5, true);

    expect(await screen.findByRole('region', {
      name: 'Распределение вердиктов: распределение',
    })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Обновить снимок' })).toBeNull();
    expect(screen.queryByText('Табличное представление')).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: /Показать строки: Требует проверки/,
    }));

    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      { effectiveVerdict: 'REVIEW' },
      'opaque-token',
    ));
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      completed.runId,
      { effectiveVerdict: 'REVIEW' },
      0,
      200,
      'filtered-token',
      false,
    ));
    expect(vi.mocked(pushApi.getPushEvaluationRows).mock.calls.filter(
      ([, filters]) => filters.effectiveVerdict === 'REVIEW',
    )).toHaveLength(1);
    expect(window.location.hash).toBe('#push-quality-section-sourceRows');
    expect(new URLSearchParams(window.location.search).get('effectiveVerdict'))
      .toBe('REVIEW');
    const sourceRowFilters = await screen.findByRole('group', {
      name: 'Фильтры строк: 1',
    });
    fireEvent.click(within(sourceRowFilters).getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      'opaque-token',
    ));
    await waitFor(() => expect(document.activeElement).toBe(
      screen.getByRole('heading', {
        name: 'Строки файла',
      }),
    ));
  });

  it('does not render duplicate findings controls', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);

    renderPage(completed.runId);
    await openRunTab('Строки файла');

    expect(await screen.findByRole('heading', {
      name: 'Строки файла',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Только заблокированные',
    })).toBeNull();
  });

  it('loads paginated source rows and applies server-side filters in run details', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    const view = renderPage();

    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      ['user_id,title,description\nrecipient-1,Скидка,Только сегодня'],
      'pushes.csv',
      { type: 'text/csv' },
    );
    fireEvent.change(input, { target: { files: [file] } });

    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);
    await waitFor(() => expect(pushApi.startPushEvaluation)
      .toHaveBeenCalledTimes(1));
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', draft.runId],
    )).toEqual(started));
    await view.queryClient.refetchQueries({
      queryKey: ['push-quality-run', draft.runId],
    });

    await openRunTab('Строки файла');
    const sourceRowsTable = await screen.findByRole('table', {
      name: 'Строки загруженного файла',
    });
    expect(within(sourceRowsTable).getByText(sourceRow.content.title))
      .toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
    const previousRequests = pushApi.getPushEvaluationRows.mock.calls.length;
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по итогу: Все итоги',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Заблокировано' }));
    await waitFor(() => {
      expect(pushApi.getPushEvaluationRows.mock.calls.length)
        .toBeGreaterThan(previousRequests);
      const filteredRequest = pushApi.getPushEvaluationRows.mock.calls
        .slice(-1)[0];
      expect(filteredRequest[0]).toBe(draft.runId);
      expect(filteredRequest[1]).toEqual(expect.objectContaining({
        effectiveVerdict: 'BLOCK',
      }));
    });
  });
  it('opens a run by deep link without unrelated navigation-row actions', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    renderPage(completed.runId);

    await waitFor(() => expect(pushApi.getPushEvaluationStatus)
      .toHaveBeenCalledWith(completed.runId));
    expect(screen.queryByRole('link', {
      name: 'Открыть карточку показателей в AgentOps',
    })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Новый файл' })).toBeNull();
  });

  it('revalidates a cached source rows page for snapshot freshness', async () => {
    window.history.replaceState({}, '', '/');
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (_runId, _filters, page) => ({
        runId: completed.runId,
        page,
        size: 10,
        totalItems: 250,
        totalPages: 2,
        runDecisionVersion: 3,
        reviewCutoff: '2026-07-28T00:05:00Z',
        dataWatermark: '2026-07-28T00:05:00Z',
        filtersFingerprint: `filters-page-${page}`,
        appliedFilters: {},
        snapshotTokenHashReference: 'snapshot-hash',
        isCurrent: page === 0,
        items: [],
      }),
    );

    renderPage(completed.runId, 1_000 * 60 * 5);
    await openRunTab('Строки файла');

    const next = (await screen.findAllByRole('button', {
      name: 'Перейти на следующую страницу',
    })).find((button) => !(button as HTMLButtonElement).disabled);
    expect(next).toBeTruthy();
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      0,
      10,
      'opaque-token',
      false,
    ));
    fireEvent.click(next!);
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      1,
      10,
      'opaque-token',
      false,
    ));
    const previous = screen.getAllByRole('button', {
      name: 'Перейти на предыдущую страницу',
    }).find((button) => !(button as HTMLButtonElement).disabled);
    expect(previous).toBeTruthy();
    fireEvent.click(previous!);
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledTimes(3));
    expect(pushApi.getPushEvaluationRows).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      0,
      10,
      'opaque-token',
      false,
    );
  });

  it('does not reuse a previous-mount snapshot for rows or exports', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    const staleDashboard = await vi.mocked(pushApi.getPushDashboard)(
      completed.runId,
      {},
    );
    vi.mocked(pushApi.getPushDashboard).mockReset();
    vi.mocked(pushApi.getPushEvaluationRows).mockClear();

    let releaseFreshDashboard: (() => void) | null = null;
    const freshDashboardReady = new Promise<void>((resolve) => {
      releaseFreshDashboard = resolve;
    });
    vi.mocked(pushApi.getPushDashboard)
      .mockResolvedValueOnce(staleDashboard)
      .mockImplementationOnce(async () => {
        await freshDashboardReady;
        return {
          ...staleDashboard,
          snapshotToken: 'fresh-after-edit-token',
          runDecisionVersion: staleDashboard.runDecisionVersion + 1,
        };
      });

    const client = createQueryClient({
      defaultOptions: {
        queries: {
          retry: false,
          staleTime: 1_000 * 60 * 5,
        },
        mutations: { retry: false },
      },
    });
    const first = renderPage(
      completed.runId,
      1_000 * 60 * 5,
      false,
      client,
    );
    await openRunTab('Строки файла');
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      completed.runId,
      {},
      0,
      10,
      staleDashboard.snapshotToken,
      false,
    ));
    first.unmount();
    vi.mocked(pushApi.getPushEvaluationRows).mockClear();

    renderPage(
      completed.runId,
      1_000 * 60 * 5,
      false,
      client,
    );
    await openRunTab('Строки файла');
    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenCalledTimes(2));
    expect(pushApi.getPushEvaluationRows).not.toHaveBeenCalled();

    releaseFreshDashboard?.();
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      completed.runId,
      {},
      0,
      10,
      'fresh-after-edit-token',
      false,
    ));
    expect(pushApi.getPushEvaluationRows).not.toHaveBeenCalledWith(
      completed.runId,
      {},
      0,
      10,
      staleDashboard.snapshotToken,
      false,
    );
  });
});
