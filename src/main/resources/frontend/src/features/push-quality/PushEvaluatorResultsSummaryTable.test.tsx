import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import { PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT } from './pushQualityEvaluatorGroupNavigation';
import { PushEvaluatorResultsSummaryTable } from './PushEvaluatorResultsSummaryTable';
import type {
  PushQualityChecksFilterState,
  PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';
import type { PushEvaluatorResultSummaryItem } from './types';

vi.mock('./api', () => ({
  createPushEvaluatorRerun: vi.fn(),
  getPushEvaluatorResultsSummary: vi.fn(),
  getPushEvaluatorRerun: vi.fn(),
  getTokenCosts: vi.fn(),
}));

const RUN_ID = '8c998166-390b-41da-85f5-0f84c523dadf';

const evaluatorSummaryItem = (
  evaluatorCode: string,
  evaluatorName: string,
  familyCode: string,
  averageScore: number | null,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName,
  evaluatorDescription: `${evaluatorName}: описание`,
  familyCode,
  scoreGroupId: 'OVERALL_QUALITY',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: 10,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: 0,
  coveragePercent: 100,
  averageScore,
  inputTokens: 100,
  outputTokens: 20,
  processingDurationMillis: 1_000,
  usageAvailable: true,
  status: 'COMPLETED',
});

type SummaryTableProps = React.ComponentProps<
  typeof PushEvaluatorResultsSummaryTable
>;

type ControlledSummaryTableProps = Omit<
  SummaryTableProps,
  'filterState' | 'onFilterStateChange'
> & {
  initialFilterState?: PushQualityChecksFilterState;
  onFilterStateChange?: (next: PushQualityChecksFilterState) => void;
};

const ControlledSummaryTable: React.FC<ControlledSummaryTableProps> = ({
  initialFilterState = { status: null, group: null, evaluatorCode: null },
  onFilterStateChange: externalOnFilterStateChange,
  ...props
}) => {
  const [filterState, setFilterState] = React.useState(
    initialFilterState,
  );
  const handleFilterStateChange = (next: PushQualityChecksFilterState) => {
    setFilterState(next);
    externalOnFilterStateChange?.(next);
  };
  return (
    <PushEvaluatorResultsSummaryTable
      {...props}
      filterState={filterState}
      onFilterStateChange={handleFilterStateChange}
    />
  );
};

describe('PushEvaluatorResultsSummaryTable', () => {
  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
    localStorage.clear();
    vi.clearAllMocks();
  });

  it('shows one aggregate row per evaluator and filters by Russian name', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.002,
      outputCostPer1k: 0.004,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 78,
      totalEvaluators: 2,
      items: [
        {
          evaluatorCode: 'TOV_FRIENDLY_TONE',
          evaluatorName: 'Дружелюбный тон',
          evaluatorDescription: 'Оценивает тон сообщения.',
          familyCode: 'STYLE',
          scoreGroupId: 'OVERALL_QUALITY',
          expectedRows: 78,
          observedRows: 78,
          scoredRows: 78,
          notApplicableRows: 0,
          failedRows: 0,
          missingRows: 0,
          coveragePercent: 100,
          averageScore: 82.5,
          inputTokens: 12_000,
          outputTokens: 800,
          processingDurationMillis: 45_000,
          usageAvailable: true,
          status: 'COMPLETED',
        },
        {
          evaluatorCode: 'TOV_WORD_REPETITION',
          evaluatorName: 'Повтор слов',
          evaluatorDescription: 'Ищет повторы между полями.',
          familyCode: 'STYLE',
          scoreGroupId: 'OVERALL_QUALITY',
          executionMechanism: 'DETERMINISTIC',
          expectedRows: 78,
          observedRows: 78,
          scoredRows: 77,
          notApplicableRows: 0,
          failedRows: 1,
          missingRows: 0,
          coveragePercent: 98.72,
          averageScore: 74,
          inputTokens: 0,
          outputTokens: 0,
          processingDurationMillis: 65_000,
          usageAvailable: false,
          status: 'PARTIAL',
        },
      ],
    });
    localStorage.setItem('push-quality-evaluator-summary-grouping', 'true');

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable
          runId={RUN_ID}
          live={false}
          analysisRowHref={
            `/ai-agent-testing/push-quality/${RUN_ID}/rows/row-1/next`
            + '?projectId=project-1'
          }
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByText('Дружелюбный тон')).toBeTruthy();
    expect(screen.getByRole('link', {
      name: 'Анализ сообщений по проверке «Дружелюбный тон»',
    }).getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${RUN_ID}/rows/row-1/next`
      + '?projectId=project-1&evaluatorCode=TOV_FRIENDLY_TONE'
      + '#push-row-next-evidence',
    );
    expect(screen.getByText('82.50')).toBeTruthy();
    const partialStatus = screen.getByText('Частично').closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(partialStatus.getAttribute('data-tone')).toBe('warning');
    expect(screen.getAllByText('Язык и стиль')).toHaveLength(2);
    expect(screen.queryByRole('rowheader')).toBeNull();
    expect(screen.queryByText(/Средний балл группы:/)).toBeNull();
    expect(screen.getAllByRole('columnheader').map(header => header.textContent))
      .toEqual([
        '',
        'Название проверки',
        'Описание проверки',
        'Статус',
        'Оценка',
        'Охват',
        'Группа',
        'Токены',
        'Время',
      ]);
    for (const label of [
      'Название проверки',
      'Описание проверки',
      'Статус',
      'Оценка',
      'Охват',
      'Группа',
      'Токены',
      'Время',
    ]) {
      expect(screen.getByRole('columnheader', {
        name: label,
      }).querySelector('[class*="tooltipContainer"]')).toBeTruthy();
    }
    expect(getComputedStyle(screen.getAllByRole('row')[0]).gridTemplateColumns)
      .toBe(
        '32px minmax(240px, max-content) minmax(240px, 1fr) '
        + '82px 56px '
        + '80px minmax(160px, max-content) '
        + '72px 72px',
      );
    const evaluatorLink = screen.getByRole('link', {
      name: 'Анализ сообщений по проверке «Дружелюбный тон»',
    });
    expect(evaluatorLink.className).toContain('sourceCellText');
    expect(evaluatorLink.getAttribute('title')).toBe(
      'Анализ сообщений по проверке «Дружелюбный тон»',
    );
    expect(screen.getByText('Оценивает тон сообщения.')).toBeTruthy();
    expect(screen.getByTitle(/Входные: 12/).textContent)
      .toBe('12.80K');
    const deterministicRow = screen.getByText('Повтор слов')
      .closest('[role="row"]');
    expect(deterministicRow).not.toBeNull();
    expect(within(deterministicRow!).getByRole('img', {
      name: 'Проверка выполнена без LLM',
    })).not.toBeNull();
    const llmRow = screen.getByText('Дружелюбный тон')
      .closest('[role="row"]');
    expect(llmRow).not.toBeNull();
    expect(within(llmRow!).queryByRole('img', {
      name: 'Проверка выполнена без LLM',
    })).toBeNull();
    expect(screen.getByText('00:00:45')).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтры проверок',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по статусу проверок: Все статусы',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по группе проверок: Все группы',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по проверке: Все проверки',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтры проверок',
    }));
    const visibleFiltersDialog = screen.getByRole('dialog', {
      name: 'Отображаемые фильтры проверок',
    });
    for (const label of ['Статус', 'Группа', 'Проверка']) {
      expect(within(visibleFiltersDialog).getByRole('switch', {
        name: label,
      }).getAttribute('aria-checked')).toBe('true');
    }
    fireEvent.click(within(visibleFiltersDialog).getByRole('switch', {
      name: 'Группа',
    }));
    expect(screen.queryByRole('group', {
      name: 'Фильтр по группе проверок: Все группы',
    })).toBeNull();
    fireEvent.click(within(visibleFiltersDialog).getByRole('switch', {
      name: 'Группа',
    }));
    expect(screen.getByRole('group', {
      name: 'Фильтр по группе проверок: Все группы',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтры проверок',
    }));

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу проверок: Все статусы',
    }));
    fireEvent.click(screen.getByRole('radio', {
      name: 'Частично',
    }));
    const filteredTable = screen.getByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    });
    expect(within(filteredTable).queryByText('Дружелюбный тон')).toBeNull();
    expect(within(filteredTable).getByText('Повтор слов')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтр по статусу проверок',
    }));
    expect(screen.getByText('Дружелюбный тон')).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Обновить результаты проверок',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Настройка колонок: 8 из 13',
    })).toBeTruthy();
    const pagination = screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    });
    const evaluatorTable = screen.getByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    });
    expect(within(evaluatorTable).getByRole('columnheader', {
      name: 'Выбор строк',
    })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('checkbox', {
      name: 'Выбрать все строки',
    })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('checkbox', {
      name: 'Выбрать строку TOV_FRIENDLY_TONE',
    })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('checkbox', {
      name: 'Выбрать строку TOV_WORD_REPETITION',
    })).toBeTruthy();
    expect(pagination.compareDocumentPosition(evaluatorTable)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Страница 1' })
      .getAttribute('aria-current')).toBe('page');
    expect(screen.queryByRole('button', {
      name: /Группировка:/,
    })).toBeNull();
    const sortGroup = screen.getByRole('group', {
      name: 'Сортировка таблицы: Оценка, по возрастанию',
    });
    expect(sortGroup.parentElement).not.toBe(screen.getByRole('searchbox', {
      name: 'Поиск по проверкам',
    }).parentElement);

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 8 из 13',
    }));
    fireEvent.click(screen.getByLabelText('Цена'));
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));
    expect(screen.getByText('$0.027')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 9 из 13',
    }));
    for (const label of ['Описание проверки', 'Группа', 'Токены', 'Время', 'Цена']) {
      fireEvent.click(screen.getByRole('checkbox', { name: label }));
    }
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));
    expect(screen.getAllByRole('columnheader').map(header => header.textContent))
      .toEqual(['', 'Название проверки', 'Статус', 'Оценка', 'Охват']);
    expect(getComputedStyle(screen.getAllByRole('row')[0]).gridTemplateColumns)
      .toBe(
        '32px minmax(240px, max-content) 82px '
        + '56px 80px',
      );

    fireEvent(window, new CustomEvent(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      { detail: { runId: RUN_ID, groupCode: 'SAFETY_ETHICS' } },
    ));
    expect(screen.getByText('Проверки по заданным условиям не найдены'))
      .toBeTruthy();
    fireEvent(window, new CustomEvent(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      { detail: { runId: RUN_ID, groupCode: null } },
    ));
    expect(within(screen.getByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    })).getByText('Дружелюбный тон')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по проверкам',
    }), { target: { value: 'повтор' } });

    expect(screen.queryByText('Дружелюбный тон')).toBeNull();
    expect(screen.getByText('Повтор слов')).toBeTruthy();

  });

  it('launches only the clicked evaluator across the audit from its context menu', async () => {
    const clickedEvaluator = evaluatorSummaryItem(
      'TOV_FRIENDLY_TONE',
      'Дружелюбный тон',
      'STYLE',
      82.5,
    );
    const otherEvaluator = evaluatorSummaryItem(
      'TOV_WORD_REPETITION',
      'Повтор слов',
      'STYLE',
      74,
    );
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 78,
      totalEvaluators: 2,
      blockedRowsCompleteness: 'COMPLETE',
      items: [clickedEvaluator, otherEvaluator],
    });
    const operation = {
      operationId: 'rerun-operation-1',
      sourceRunId: RUN_ID,
      evaluatorCode: clickedEvaluator.evaluatorCode,
      target: { kind: 'AUDIT' },
      status: 'QUEUED',
      targetCount: 78,
      completedCount: 0,
      failedCount: 0,
      completedAt: null,
      pinnedEvaluatorVersionId: 'version-1',
      statusUrl: `/api/v1/push-evaluations/${RUN_ID}/evaluator-reruns/rerun-operation-1`,
    };
    vi.mocked(pushApi.createPushEvaluatorRerun).mockResolvedValue(
      operation as never,
    );
    vi.mocked(pushApi.getPushEvaluatorRerun).mockResolvedValue({
      ...operation,
      status: 'COMPLETED',
      completedCount: 78,
      completedAt: '2026-09-27T10:00:00Z',
    } as never);
    vi.spyOn(globalThis.crypto, 'randomUUID')
      .mockReturnValue('rerun-idempotency-key');

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable
          runId={RUN_ID}
          live={false}
          analysisRowHref={`/ai-agent-testing/push-quality/${RUN_ID}`}
        />
      </QueryClientProvider>,
    );

    fireEvent.click(await screen.findByRole('checkbox', {
      name: 'Выбрать строку TOV_WORD_REPETITION',
    }));
    const clickedRow = screen.getByText('Дружелюбный тон')
      .closest('[data-table-row]');
    fireEvent.contextMenu(clickedRow as HTMLElement, {
      clientX: 160,
      clientY: 120,
    });
    expect(screen.getAllByRole('menuitem').filter(
      menuItem => menuItem.textContent === 'Запуск проверки',
    )).toHaveLength(1);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Запуск проверки' }));

    await waitFor(() => expect(pushApi.createPushEvaluatorRerun)
      .toHaveBeenCalledWith(
        RUN_ID,
        {
          evaluatorCode: 'TOV_FRIENDLY_TONE',
          target: { kind: 'AUDIT' },
        },
        'rerun-idempotency-key',
      ));
    expect(screen.getByText('82.50')).toBeTruthy();
    expect(within(clickedRow as HTMLElement).getByText('Рассчитано'))
      .toBeTruthy();
    client.clear();
  });

  it('explains when the current audit has no evaluator checks', async () => {
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.001,
      outputCostPer1k: 0.003,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 0,
      totalEvaluators: 0,
      items: [],
    });

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable runId={RUN_ID} live={false} />
      </QueryClientProvider>,
    );

    expect(await screen.findByText(
      'Проверки для текущего аудита отсутствуют',
    )).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтры проверок',
    })).toBeTruthy();
  });

  it('keeps filters and reset available when active filters produce no rows', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.001,
      outputCostPer1k: 0.003,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: 1,
      items: [evaluatorSummaryItem(
        'TOV_FRIENDLY_TONE',
        'Дружелюбный тон',
        'STYLE',
        82,
      )],
    });

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable
          runId={RUN_ID}
          live={false}
          initialFilterState={{
            status: 'PARTIAL',
            group: null,
            evaluatorCode: null,
          }}
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByText(
      'Проверки по заданным условиям не найдены',
    )).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по статусу проверок: Частично',
    })).toBeTruthy();
    const filterControl = screen.getByRole('button', {
      name: 'Фильтр по статусу проверок: Частично',
    });
    expect(filterControl).toBeTruthy();
    fireEvent.click(filterControl);
    const statusFilterDialog = screen.getByRole('dialog', {
      name: 'Выбор статуса проверок',
    });
    expect(within(statusFilterDialog).getByRole('radiogroup', {
      name: 'Выбор статуса проверок',
    })).toBeTruthy();
    const resetButton = screen.getByRole('button', {
      name: 'Сбросить фильтр по статусу проверок',
    });
    expect(resetButton.hasAttribute('disabled')).toBe(false);
  });

  it('hides broad results for invalid URL filters and keeps a scoped reset available', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.001,
      outputCostPer1k: 0.003,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: 1,
      items: [evaluatorSummaryItem(
        'TOV_FRIENDLY_TONE',
        'Дружелюбный тон',
        'STYLE',
        82,
      )],
    });
    const onFilterStateChange = vi.fn();
    const invalidFilter: PushQualityTableFilterError = {
      scope: 'checks',
      key: 'checksStatus',
      code: 'INVALID_ENUM',
      value: 'INVALID_FROM_URL',
      message: 'Некорректное значение фильтра.',
    };
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable
          runId={RUN_ID}
          live={false}
          filterErrors={[invalidFilter]}
          onFilterStateChange={onFilterStateChange}
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByText(
      'Некорректные параметры фильтров таблицы «Проверки». Сбросьте фильтры и попробуйте снова.',
    )).toBeTruthy();
    expect(screen.queryByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    })).toBeNull();
    expect(screen.queryByText('INVALID_FROM_URL')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Фильтры проверок: 1',
    })).toBeTruthy();
    const resetButton = screen.getByRole('button', {
      name: 'Сбросить фильтры',
    });
    expect(resetButton.hasAttribute('disabled')).toBe(false);
    fireEvent.click(resetButton);
    expect(onFilterStateChange).toHaveBeenLastCalledWith({
      status: null,
      group: null,
      evaluatorCode: null,
    });
  });

  it('sorts evaluator rows globally without forced grouping', async () => {
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.001,
      outputCostPer1k: 0.003,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: 4,
      items: [
        evaluatorSummaryItem('STYLE_HIGH', 'Стиль: высокая', 'STYLE', 60),
        evaluatorSummaryItem('ETHICS_HIGH', 'Этика: высокая', 'ETHICS', 20),
        evaluatorSummaryItem('STYLE_LOW', 'Стиль: низкая', 'STYLE', 40),
        evaluatorSummaryItem('ETHICS_LOW', 'Этика: низкая', 'ETHICS', 10),
      ],
    });

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable runId={RUN_ID} live={false} />
      </QueryClientProvider>,
    );

    const table = await screen.findByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    });
    expect(screen.queryByRole('button', {
      name: /Группировка:/,
    })).toBeNull();
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Оценка, по возрастанию',
    })).toBeTruthy();

    const rows = within(table).getAllByRole('row')
      .map(row => row.textContent ?? '');
    expect(rows.slice(1)).toEqual([
      expect.stringContaining('Этика: низкая'),
      expect.stringContaining('Этика: высокая'),
      expect.stringContaining('Стиль: низкая'),
      expect.stringContaining('Стиль: высокая'),
    ]);
    expect(rows[1]).toContain('10.00');
    expect(rows[2]).toContain('20.00');
    expect(rows[3]).toContain('40.00');
    expect(rows[4]).toContain('60.00');
    expect(within(table).queryAllByRole('rowheader')).toHaveLength(0);
    expect(table.querySelector('[data-group-key]')).toBeNull();

    fireEvent.click(within(table).getByRole('button', { name: 'Оценка' }));
    const descendingRows = within(table).getAllByRole('row')
      .map(row => row.textContent ?? '');
    expect(descendingRows.slice(1)).toEqual([
      expect.stringContaining('Стиль: высокая'),
      expect.stringContaining('Стиль: низкая'),
      expect.stringContaining('Этика: высокая'),
      expect.stringContaining('Этика: низкая'),
    ]);
    expect(descendingRows[1]).toContain('60.00');
    expect(descendingRows[2]).toContain('40.00');
    expect(descendingRows[3]).toContain('20.00');
    expect(descendingRows[4]).toContain('10.00');
  });

  it('keeps N/A after numeric scores for both score sort directions', async () => {
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.001,
      outputCostPer1k: 0.003,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: 12,
      items: [
        evaluatorSummaryItem('MISSING', 'Без оценки', 'STYLE', null),
        ...Array.from({ length: 11 }, (_, index) => evaluatorSummaryItem(
          `SCORE_${index + 1}`,
          `Оценка ${index + 1}`,
          'STYLE',
          index + 1,
        )),
      ],
    });
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable runId={RUN_ID} live={false} />
      </QueryClientProvider>,
    );
    const table = await screen.findByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    });
    const names = () => within(table).getAllByRole('row')
      .slice(1).map(row => row.textContent ?? '');
    expect(names()).toHaveLength(10);
    expect(names()[0]).toContain('Оценка 1');
    expect(names()[9]).toContain('Оценка 10');
    expect(names().every(name => !name.includes('Без оценки'))).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Страница 2' }));
    expect(names()[0]).toContain('Оценка 11');
    expect(names()[1]).toContain('Без оценки');

    fireEvent.click(screen.getByRole('button', { name: 'Страница 1' }));
    fireEvent.click(within(table).getByRole('button', { name: 'Оценка' }));
    expect(names()).toHaveLength(10);
    expect(names()[0]).toContain('Оценка 11');
    expect(names()[9]).toContain('Оценка 2');
    expect(names().every(name => !name.includes('Без оценки'))).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Страница 2' }));
    expect(names()[0]).toContain('Оценка 1');
    expect(names()[1]).toContain('Без оценки');
  });

  it('shows separate status, group and evaluator controls for controlled filters', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
      inputCostPer1k: 0.001,
      outputCostPer1k: 0.003,
    });
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: 3,
      items: [
        evaluatorSummaryItem(
          'TOV_FRIENDLY_TONE',
          'Дружелюбный тон',
          'STYLE',
          82,
        ),
        evaluatorSummaryItem(
          'TOV_WORD_REPETITION',
          'Повтор слов',
          'STYLE',
          74,
        ),
        {
          ...evaluatorSummaryItem(
            'TOV_RISK',
            'Риск формулировки',
            'SAFETY',
            68,
          ),
          status: 'PARTIAL',
        },
      ],
    });

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    const onFilterStateChange = vi.fn();
    render(
      <QueryClientProvider client={client}>
        <ControlledSummaryTable
          runId={RUN_ID}
          live={false}
          onFilterStateChange={onFilterStateChange}
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByText('Дружелюбный тон')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу проверок: Все статусы',
    }));
    const statusDialog = screen.getByRole('dialog', {
      name: 'Выбор статуса проверок',
    });
    const completedOption = within(statusDialog).getByRole('radio', {
      name: 'Рассчитано',
    });
    expect(within(statusDialog).getByRole('radiogroup', {
      name: 'Выбор статуса проверок',
    })).toBeTruthy();
    expect(within(statusDialog).getAllByRole('radio')).toHaveLength(3);
    expect(within(completedOption).getByTitle(/Всего записей:/)
      .textContent?.replace(/\s/g, '')).toBe('2');
    fireEvent.click(completedOption);
    const activeStatusFilter = screen.getByRole('group', {
      name: 'Фильтр по статусу проверок: Рассчитано',
    });
    expect(within(activeStatusFilter).getByRole('button', {
      name: 'Сбросить фильтр по статусу проверок',
    }).textContent?.replace(/\s/g, '')).toBe('2');

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по группе проверок: Все группы',
    }));
    const groupDialog = screen.getByRole('dialog', {
      name: 'Выбор группы проверок',
    });
    const languageGroupOption = within(groupDialog).getByRole('radio', {
      name: 'Язык и стиль',
    });
    expect(within(languageGroupOption).getByTitle(/Всего записей:/)
      .textContent?.replace(/\s/g, '')).toBe('2');
    fireEvent.click(languageGroupOption);
    const activeGroupFilter = screen.getByRole('group', {
      name: 'Фильтр по группе проверок: Язык и стиль',
    });
    expect(within(activeGroupFilter).getByRole('button', {
      name: 'Сбросить фильтр по группе проверок',
    }).textContent?.replace(/\s/g, '')).toBe('2');

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по проверке: Все проверки',
    }));
    const evaluatorDialog = screen.getByRole('dialog', {
      name: 'Выбор проверки',
    });
    fireEvent.click(within(evaluatorDialog).getByRole('radio', {
      name: 'Дружелюбный тон',
    }));
    expect(screen.getByRole('group', {
      name: 'Фильтр по проверке: Дружелюбный тон',
    })).toBeTruthy();
    expect(onFilterStateChange).toHaveBeenLastCalledWith({
      status: 'COMPLETED',
      group: 'LANGUAGE_STYLE',
      evaluatorCode: 'TOV_FRIENDLY_TONE',
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    expect(onFilterStateChange).toHaveBeenLastCalledWith({
      status: null,
      group: null,
      evaluatorCode: null,
    });
    const table = screen.getByRole('table', {
      name: 'Результаты проверок по всем строкам файла',
    });
    expect(within(table).getAllByRole('row')).toHaveLength(4);
    expect(screen.getByRole('group', {
      name: 'Фильтр по группе проверок: Все группы',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтры проверок',
    })).toBeTruthy();
  });
});
