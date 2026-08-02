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

describe('PushQualityPage results and exports', () => {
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

    expect(await screen.findByRole('heading', {
      name: 'Распределение вердиктов',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Обновить снимок',
    }));
    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenCalledTimes(2));
    fireEvent.click(screen.getByText('Табличное представление'));
    fireEvent.click(screen.getByRole('cell', { name: 'REVIEW' }));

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
      50,
      'filtered-token',
      false,
    ));
    expect(vi.mocked(pushApi.getPushEvaluationRows).mock.calls.filter(
      ([, filters]) => filters.effectiveVerdict === 'REVIEW',
    )).toHaveLength(1);
    expect(new URLSearchParams(window.location.search).get('view'))
      .toBe('findings');
    expect(new URLSearchParams(window.location.search).get('effectiveVerdict'))
      .toBe('REVIEW');
    fireEvent.click(screen.getByRole('button', { name: 'Сбросить' }));
    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      'opaque-token',
    ));
    await waitFor(() => expect(document.activeElement).toBe(
      screen.getByRole('heading', {
        name: 'Замечания по строкам',
      }),
    ));
  });

  it('derives a filter-bound snapshot before a quick CSV export', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    const dashboard = await vi.mocked(pushApi.getPushDashboard)(
      completed.runId,
      {},
    );
    vi.mocked(pushApi.getPushDashboard).mockClear();
    vi.mocked(pushApi.getPushDashboard).mockImplementation(
      async (_runId, filters) => ({
        ...dashboard,
        snapshotToken: filters.effectiveVerdict === 'BLOCK'
          ? 'blocked-export-token'
          : 'opaque-token',
      }),
    );
    vi.mocked(pushApi.downloadPushAnnotatedExport).mockImplementation(
      () => new Promise<never>(() => undefined),
    );

    renderPage(completed.runId);
    await openRunTab('Замечания');

    expect(await screen.findByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Только заблокированные',
    }));

    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      { effectiveVerdict: 'BLOCK' },
      'opaque-token',
    ));
    await waitFor(() => expect(
      pushApi.downloadPushAnnotatedExport,
    ).toHaveBeenCalledWith(
      completed.runId,
      { effectiveVerdict: 'BLOCK' },
      'blocked-export-token',
    ));
  });

  it('loads paginated findings and applies server-side filters', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      runId: draft.runId,
      page: 0,
      size: 50,
      totalItems: 1,
      totalPages: 1,
      runDecisionVersion: 3,
      reviewCutoff: '2026-07-28T00:05:00Z',
      dataWatermark: '2026-07-28T00:05:00Z',
      filtersFingerprint: 'filters-block',
      appliedFilters: { effectiveVerdicts: ['BLOCK'] },
      snapshotTokenHashReference: null,
      isCurrent: false,
      items: [{
        rowId: '40000000-0000-0000-0000-000000000001',
        rowNumber: 7,
        systemVerdict: 'REVIEW',
        effectiveVerdict: 'BLOCK',
        qualityScore: 42,
        maxSeverity: 'CRITICAL',
        requiresHumanReview: true,
        clusterId: '30000000-0000-0000-0000-000000000000',
        clusterSize: 3,
        semanticNearDuplicate: true,
        semanticState: 'COMPLETED',
        reviewState: 'PENDING',
        sourceState: 'AVAILABLE',
        contentVisibility: 'FULL',
        rowVersion: 2,
        reviewVersion: 1,
        initialRowEvaluationId:
          '50000000-0000-0000-0000-000000000001',
        latestRowEvaluationId:
          '50000000-0000-0000-0000-000000000002',
        latestRevisionNumber: 2,
        latestRevisionStatus: 'COMPLETED',
        updatedAt: '2026-07-28T00:05:00Z',
        detailUrl: `${draft.rowsUrl}/40000000-0000-0000-0000-000000000001`,
      }],
    });
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File(['a,b,c'], 'pushes.csv', { type: 'text/csv' })],
      },
    });
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', draft.runId],
    )).toEqual(started));
    await view.queryClient.refetchQueries({
      queryKey: ['push-quality-run', draft.runId],
    });

    expect(await screen.findByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeTruthy();
    expect(await screen.findByText('#7')).toBeTruthy();
    expect(screen.queryByText(
      '30000000-0000-0000-0000-000000000000',
    )).toBeNull();
    expect(screen.queryByText('Семантический дубликат')).toBeNull();
    expect(screen.getAllByText('Критическая').length).toBeGreaterThan(0);
    expect(screen.getByRole('cell', { name: 'Ожидает проверки' })).toBeTruthy();
    expect(screen.getByRole('cell', { name: 'Требуется' })).toBeTruthy();
    expect(screen.queryByRole('columnheader', { name: 'Детали' })).toBeNull();
    expect(screen.getByText(/Доступна новая версия результата/)).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Итоговый вердикт'), {
      target: { value: 'BLOCK' },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Применить фильтры',
    }));

    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenLastCalledWith(
      draft.runId,
      { effectiveVerdict: 'BLOCK' },
      0,
      50,
      'opaque-token',
      false,
    ));
    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenLastCalledWith(
      draft.runId,
      { effectiveVerdict: 'BLOCK' },
      'opaque-token',
    ));
    fireEvent.change(screen.getByLabelText('Точный дубликат'), {
      target: { value: 'true' },
    });
    fireEvent.change(screen.getByLabelText(
      'Состояние семантической оценки',
    ), {
      target: { value: 'COMPLETED' },
    });
    fireEvent.change(screen.getByLabelText('Идентификатор кластера'), {
      target: { value: '30000000-0000-0000-0000-000000000000' },
    });
    fireEvent.change(screen.getByLabelText('Код правила'), {
      target: { value: ' requires_fact_check ' },
    });
    fireEvent.change(screen.getByLabelText('Тип утверждения'), {
      target: { value: ' discount ' },
    });
    fireEvent.change(screen.getByLabelText('Язык'), {
      target: { value: ' RU ' },
    });
    fireEvent.change(screen.getByLabelText('Строка-выброс'), {
      target: { value: 'true' },
    });
    fireEvent.change(screen.getByLabelText('Платформа'), {
      target: { value: ' android ' },
    });
    fireEvent.change(screen.getByLabelText('Провайдер'), {
      target: { value: ' fcm ' },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Применить фильтры',
    }));
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenLastCalledWith(
      draft.runId,
      {
        effectiveVerdict: 'BLOCK',
        duplicate: 'true',
        semanticState: 'COMPLETED',
        clusterId: '30000000-0000-0000-0000-000000000000',
        ruleCode: 'REQUIRES_FACT_CHECK',
        claimType: 'DISCOUNT',
        language: 'ru',
        outlier: 'true',
        platform: 'ANDROID',
        provider: 'FCM',
      },
      0,
      50,
      'opaque-token',
      false,
    ));
    expect(screen.getByRole('button', {
      name: 'Скачать текущую выборку',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Требуют проверки фактов',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Сводка JSON',
    })).toBeTruthy();
    expect(await screen.findByRole('heading', {
      name: 'Что не удалось оценить',
    })).toBeTruthy();
    expect(screen.getAllByText('semantic.factual_compliance').length)
      .toBeGreaterThan(0);
    expect(screen.getAllByText(/REFERENCE_SOURCE_UNAVAILABLE/).length)
      .toBeGreaterThan(0);

    fireEvent.change(screen.getByLabelText(
      'Идентификатор базового запуска',
    ), {
      target: {
        value: '20000000-0000-0000-0000-000000000000',
      },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Сравнить' }));
    await waitFor(() => expect(
      pushApi.comparePushEvaluationRuns,
    ).toHaveBeenCalledWith(
      project.id,
      '20000000-0000-0000-0000-000000000000',
      draft.runId,
    ));
    expect((await screen.findAllByText((_, element) => (
      element?.textContent?.replace(/\s+/g, ' ').trim()
        === 'Совместимость выборок: Совместимо'
    ))).length).toBeGreaterThan(0);
    expect(screen.getByText('12')).toBeTruthy();
  });

  it('opens a run by deep link and provides contextual AgentOps navigation', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    renderPage(completed.runId);

    expect(await screen.findByText(completed.runId, {
      selector: 'code',
    })).toBeTruthy();
    expect(pushApi.getPushEvaluationStatus)
      .toHaveBeenCalledWith(completed.runId);
    expect(screen.getByRole('link', {
      name: 'Открыть карточку показателей в AgentOps',
    }).getAttribute('href')).toBe(
      `/agentops/metrics-hub?source=push-quality&projectId=${project.id}`
        + `&pushRunId=${completed.runId}`,
    );
  });

  it('revalidates a cached findings page for snapshot freshness', async () => {
    window.history.replaceState({}, '', '/');
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (_runId, _filters, page) => ({
        runId: completed.runId,
        page,
        size: 50,
        totalItems: 30,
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
    await openRunTab('Замечания');

    const next = await screen.findByRole('button', {
      name: 'Перейти на следующую страницу',
    });
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      0,
      50,
      'opaque-token',
      false,
    ));
    fireEvent.click(next);
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      1,
      50,
      'opaque-token',
      false,
    ));
    fireEvent.click(screen.getByRole('button', {
      name: 'Перейти на предыдущую страницу',
    }));
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledTimes(3));
    expect(pushApi.getPushEvaluationRows).toHaveBeenLastCalledWith(
      completed.runId,
      {},
      0,
      50,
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
    await openRunTab('Замечания');
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      completed.runId,
      {},
      0,
      50,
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
    await openRunTab('Замечания');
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
      50,
      'fresh-after-edit-token',
      false,
    ));
    expect(pushApi.getPushEvaluationRows).not.toHaveBeenCalledWith(
      completed.runId,
      {},
      0,
      50,
      staleDashboard.snapshotToken,
      false,
    );
  });
});
