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
  it('shows the exact configurable evaluator plan frozen with the run', async () => {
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

    const plan = await screen.findByRole('region', {
      name: 'Зафиксированный конфигурируемый план проверки',
    });
    expect(within(plan).getByRole('heading', {
      name: 'Конфигурируемый план',
    })).toBeTruthy();
    expect(within(plan).getByTitle('b'.repeat(64))).toBeTruthy();
    const evaluatorButton = within(plan).getByRole('link', {
      name: 'Длина заголовка TOV_TITLE_LENGTH · v1',
    });
    fireEvent.click(evaluatorButton);
    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH',
    ));
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(completed.projectId);
  });

  it('renders key metrics with the shared table presentation', async () => {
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
        metricKey: 'batch_quality_score',
        valueType: 'SCALAR',
        grain: 'RUN',
        unit: 'SCORE',
        status: 'AVAILABLE',
        evaluatedPopulation: 1,
        value: 90.5757,
      }],
    });

    renderPage(completed.runId, 1_000 * 60 * 5, true);

    const table = await screen.findByRole('table', {
      name: 'Ключевые показатели аудита push-контента',
    });
    expect(within(table).getByRole('columnheader', {
      name: 'Показатель',
    })).toBeTruthy();
    expect(within(table).getByRole('columnheader', {
      name: 'Статус',
    })).toBeTruthy();
    expect(within(table).getByRole('columnheader', {
      name: 'Значение',
    })).toBeTruthy();
    expect(within(table).getByRole('columnheader', {
      name: 'Оценено / допустимо / всего',
    })).toBeTruthy();
    expect(within(table).getByRole('row', {
      name: /Итоговая оценка качества Доступно 90,58 1\/1\/1/,
    })).toBeTruthy();
    const availableStatus = within(table).getByText('Доступно').closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(availableStatus.getAttribute('data-tone')).toBe('success');
  });

  it('renders run trends with the shared table-section presentation', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    const dashboard = await vi.mocked(pushApi.getPushDashboard)(
      completed.runId,
      {},
    );
    vi.mocked(pushApi.getPushMetricTrends).mockResolvedValue({
      projectId: completed.projectId,
      metricKey: 'batch_quality_score',
      from: '2026-07-24T00:00:00Z',
      to: '2026-07-28T00:00:00Z',
      points: [
        {
          runId: 'older-run-id',
          occurredAt: '2026-07-27T00:00:00Z',
          comparabilityKey: 'comparable-v1',
          configFingerprint: 'a'.repeat(64),
          populationFingerprint: 'b'.repeat(64),
          segment: 'segment-v1',
          metric: {
            ...dashboard.metrics[0],
            metricKey: 'batch_quality_score',
            valueType: 'SCALAR',
            grain: 'RUN',
            unit: 'SCORE',
            status: 'AVAILABLE',
            value: 98.4,
          },
        },
        {
          runId: completed.runId,
          occurredAt: '2026-07-28T00:00:00Z',
          comparabilityKey: 'comparable-v1',
          configFingerprint: 'a'.repeat(64),
          populationFingerprint: 'b'.repeat(64),
          segment: 'segment-v1',
          metric: {
            ...dashboard.metrics[0],
            metricKey: 'batch_quality_score',
            valueType: 'SCALAR',
            grain: 'RUN',
            unit: 'SCORE',
            status: 'AVAILABLE',
            value: 99.1,
          },
        },
      ],
    });

    renderPage(completed.runId, 1_000 * 60 * 5, true);

    const heading = await screen.findByRole('heading', {
      name: 'Динамика по запускам',
    });
    const section = heading.closest('section');
    expect(section).toBeTruthy();
    expect(section?.getAttribute('data-table-section')).toBe('true');
    expect(section?.querySelector(
      '[data-table-section-heading="true"]',
    )).toBeTruthy();
    expect(await within(section as HTMLElement).findByRole('combobox', {
      name: 'Метрика тренда',
    })).toBeTruthy();
    const trendsTable = await within(section as HTMLElement).findByRole('table', {
      name: 'Совместимые точки динамики по завершённым запускам',
    });
    expect(within(trendsTable).getByRole('columnheader', { name: 'Время' })
      .getAttribute('aria-sort')).toBe('descending');
    expect(within(section as HTMLElement).getByRole('group', {
      name: 'Сортировка таблицы: Время, по убыванию',
    })).toBeTruthy();
    expect(within(trendsTable).getAllByRole('row')[1]?.textContent)
      .toContain(completed.runId);
    await waitFor(() => expect(section?.querySelector(
      '[data-table-pagination-placement="header"]',
    )).toBeTruthy());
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

  it('renders every distribution metric as one compact table row', async () => {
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

    const table = await screen.findByRole('table', {
      name: 'Распределения и состав показателей аудита',
    });
    expect(within(table).getAllByRole('row')).toHaveLength(2);
    expect(within(table).getByRole('button', {
      name: 'Показать строки: REVIEW',
    })).toBeTruthy();
    expect(within(table).getByRole('button', {
      name: 'Показать строки: READY',
    })).toBeTruthy();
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

    expect(await screen.findByRole('table', {
      name: 'Распределения и состав показателей аудита',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Обновить снимок',
    }));
    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenCalledTimes(2));
    expect(screen.queryByText('Табличное представление')).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Показать строки: REVIEW',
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
      10,
      'filtered-token',
      false,
    ));
    expect(vi.mocked(pushApi.getPushEvaluationRows).mock.calls.filter(
      ([, filters]) => filters.effectiveVerdict === 'REVIEW',
    )).toHaveLength(1);
    expect(window.location.hash).toBe('#push-quality-section-sourceRows');
    expect(new URLSearchParams(window.location.search).get('effectiveVerdict'))
      .toBe('REVIEW');
    fireEvent.click(await screen.findByRole('button', {
      name: 'Фильтры строк: 1',
    }));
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

  it('loads paginated findings and applies server-side filters', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      runId: draft.runId,
      page: 0,
      size: 200,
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
        inputTokens: 1_200,
        outputTokens: 300,
        processingDurationMillis: 65_000,
        completedChecks: 51,
        totalChecks: 51,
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
    const findingsSearch = screen.getByRole('searchbox', {
      name: 'Поиск по замечаниям на текущей странице',
    });
    expect(findingsSearch).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Настройка колонок: 7 из 14',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Обновить замечания',
    })).toBeTruthy();

    fireEvent.change(findingsSearch, {
      target: { value: 'несуществующее замечание' },
    });
    expect(screen.queryByText('#7')).toBeNull();
    expect(screen.getByText(
      'На текущей странице замечания не найдены',
    )).toBeTruthy();
    fireEvent.change(findingsSearch, { target: { value: '' } });
    expect(screen.getByText('#7')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Фильтры строк' }));

    fireEvent.change(screen.getByRole('combobox', {
      name: 'Итоговый вердикт',
    }), {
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
      200,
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
    fireEvent.click(await screen.findByRole('button', {
      name: 'Фильтры строк: 1',
    }));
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
    expect(screen.queryByLabelText('Платформа')).toBeNull();
    expect(screen.queryByLabelText('Провайдер')).toBeNull();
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
      },
      0,
      200,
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
