import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import React, { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import { PushAllEvaluatorResultsTable } from './PushAllEvaluatorResultsTable';
import type {
  PushAllEvaluatorRow,
  PushAllEvaluatorRowsPage,
} from './types';
import type { PushQualityResultsFilterState } from './pushQualityTableFilterUrl';

vi.mock('./api', () => ({
  createPushEvaluatorRerun: vi.fn(),
  getPushAllEvaluatorRows: vi.fn(),
  getPushAllEvaluatorRowsFilterCount: vi.fn(),
  getPushEvaluatorResultsSummary: vi.fn(),
  getPushEvaluatorRerun: vi.fn(),
}));

const RUN_ID = '8c998166-390b-41da-85f5-0f84c523dadf';
const ROW_ID = '8c998166-390b-41da-85f5-0f84c523dad0';
const STATUS_COUNTS: PushAllEvaluatorRowsPage['statusCounts'] = [
  { status: 'COMPLETED', count: 26_800 },
  { status: 'ABSTAINED', count: 20 },
  { status: 'SKIPPED', count: 12 },
  { status: 'UNAVAILABLE', count: 8 },
  { status: 'FAILED', count: 5 },
  { status: 'NOT_CALCULATED', count: 5 },
];

const evaluatorScoreSortOrders = (descending: boolean) => [
  { field: 'EVALUATOR_GROUP_SCORE', descending },
  { field: 'EVALUATOR_CODE', descending: false },
  { field: 'SCORE', descending },
];

const rowScoreSortOrders = (descending: boolean) => [
  { field: 'ROW_SCORE', descending },
  { field: 'ROW_NUMBER', descending: false },
  { field: 'SCORE', descending },
];

const AllResultsTableHarness = () => {
  const [filterState, setFilterState] = useState<PushQualityResultsFilterState>({
    statuses: [],
    evaluatorCodes: [],
    evaluatorMode: 'include',
    minimumScore: null,
    maximumScore: null,
  });
  return (
    <PushAllEvaluatorResultsTable
      runId={RUN_ID}
      live={false}
      filterState={filterState}
      onFilterStateChange={setFilterState}
    />
  );
};

describe('PushAllEvaluatorResultsTable', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    vi.mocked(pushApi.getPushAllEvaluatorRowsFilterCount)
      .mockResolvedValue(12_345);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
    localStorage.clear();
    vi.clearAllMocks();
  });

  it('keeps reset available for an invalid URL without loading an unfiltered page', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 0,
      totalEvaluators: 0,
      items: [],
    });
    const onFilterStateChange = vi.fn();
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <PushAllEvaluatorResultsTable
          runId={RUN_ID}
          live={false}
          filterState={{
            statuses: [],
            evaluatorCodes: [],
            evaluatorMode: 'include',
            minimumScore: null,
            maximumScore: null,
          }}
          onFilterStateChange={onFilterStateChange}
          filterErrors={[{
            scope: 'results',
            key: 'resultsStatus',
            code: 'INVALID_ENUM',
            value: 'UNKNOWN',
            message: 'Некорректный статус',
          }]}
        />
      </QueryClientProvider>,
    );
    expect(screen.getByText(
      'Некорректные фильтры URL. Сбросьте фильтры этой таблицы.',
    )).toBeTruthy();
    expect(pushApi.getPushAllEvaluatorRows).not.toHaveBeenCalled();
    expect(screen.queryByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтры всех результатов',
    }));
    fireEvent.click(screen.getByRole('button', { name: 'Сбросить фильтры' }));
    expect(onFilterStateChange).toHaveBeenCalledWith({
      statuses: [],
      evaluatorCodes: [],
      evaluatorMode: 'include',
      minimumScore: null,
      maximumScore: null,
    });
  });

  it('shows source fields and every row-level evaluator result with server paging', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${RUN_ID}?projectId=project-1`,
    );
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 358,
      totalEvaluators: 75,
      items: [{
        evaluatorCode: 'TOV_TITLE_LENGTH',
        evaluatorName: 'Длина заголовка',
        evaluatorDescription: 'Проверяет длину заголовка.',
        familyCode: 'STYLE',
        scoreGroupId: 'OVERALL_QUALITY',
        expectedRows: 358,
        observedRows: 358,
        scoredRows: 358,
        notApplicableRows: 0,
        failedRows: 0,
        missingRows: 0,
        coveragePercent: 100,
        averageScore: 88,
        inputTokens: 0,
        outputTokens: 0,
        processingDurationMillis: 0,
        usageAvailable: false,
        status: 'COMPLETED',
      }],
    });
    vi.mocked(pushApi.getPushAllEvaluatorRows).mockImplementation(async (
      runId,
      _filters,
      page,
      size,
      _sort,
      _descending,
    ) => ({
      runId,
      page,
      size,
      totalItems: 26_850,
      totalPages: Math.ceil(26_850 / size),
      statusCounts: STATUS_COUNTS,
      items: [{
        rowId: ROW_ID,
        rowEvaluationId: null,
        rowNumber: (page * size) + 1,
        id: 'user-42',
        content: {
          title: 'Кешбэк уже рядом',
          description: 'Откройте предложение сегодня',
          insightTitle: 'Любит выгоду',
          insightDescription: 'Часто выбирает акции',
        },
        evaluatorCode: 'TOV_TITLE_LENGTH',
        evaluatorName: 'Длина заголовка',
        evaluatorDescription: 'Проверяет длину заголовка.',
        familyCode: 'STYLE',
        status: 'COMPLETED',
        score: 88,
        reason: 'Заголовок соответствует лимиту',
        evaluatorGroupCount: 358,
        evaluatorGroupAverageScore: 88,
        rowGroupCount: 75,
        rowScore: 92.4,
        detailUrl: `/api/v1/push-evaluations/${runId}/rows/${ROW_ID}`,
      }],
    }));

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <AllResultsTableHarness />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('heading', {
      name: 'Все проверки по строкам',
    })).toBeTruthy();
    expect(await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).toBeTruthy();
    const allResultsTable = screen.getByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    const defaultGridTemplate = getComputedStyle(
      within(allResultsTable).getAllByRole('row')[0],
    ).gridTemplateColumns;
    expect(defaultGridTemplate).toContain('minmax(240px, max-content)');
    expect(defaultGridTemplate).toContain('minmax(240px, 1fr)');
    expect(within(allResultsTable).queryByRole('columnheader', {
      name: 'Строка',
    })).toBeNull();
    expect(within(allResultsTable).queryByRole('columnheader', {
      name: 'Пользователь',
    })).toBeNull();
    expect(within(allResultsTable).queryByRole('columnheader', {
      name: 'Группа',
    })).toBeNull();
    expect(screen.getAllByRole('columnheader').map(header => header.textContent))
      .toEqual([
        '',
        'Заголовок пуша',
        'Текст пуша',
        'Название проверки',
        'Описание проверки',
        'Статус',
        'Оценка',
        'Обоснование оценки',
      ]);
    for (const label of [
      'Заголовок пуша',
      'Текст пуша',
      'Название проверки',
      'Описание проверки',
      'Статус',
      'Оценка',
      'Обоснование оценки',
    ]) {
      expect(within(allResultsTable).getByRole('columnheader', {
        name: label,
      }).querySelector('[class*="tooltipContainer"]')).toBeTruthy();
    }
    expect(screen.queryByRole('columnheader', {
      name: 'Название инсайта',
    })).toBeNull();
    expect(screen.queryByRole('columnheader', {
      name: 'Описание инсайта',
    })).toBeNull();
    expect(screen.queryByText('Любит выгоду')).toBeNull();
    expect(screen.queryByText('Часто выбирает акции')).toBeNull();
    expect(screen.getByText('Кешбэк уже рядом')).toBeTruthy();
    expect(screen.getByText('Длина заголовка')).toBeTruthy();
    expect(screen.getByText('Проверяет длину заголовка.')).toBeTruthy();
    const completedStatus = screen.getByText('Рассчитано').closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(completedStatus.getAttribute('data-status')).toBe('COMPLETED');
    expect(completedStatus.getAttribute('data-tone')).toBe('success');
    expect(screen.getByText('88.00')).toBeTruthy();
    expect(screen.getByText('Заголовок соответствует лимиту')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 7 из 13',
    }));
    const rowNumberToggle = screen.getByRole('checkbox', {
      name: 'Номер строки',
    }) as HTMLInputElement;
    const recipientToggle = screen.getByRole('checkbox', {
      name: 'Пользователь',
    }) as HTMLInputElement;
    const groupToggle = screen.getByRole('checkbox', {
      name: 'Группа',
    }) as HTMLInputElement;
    const insightTitleToggle = screen.getByRole('checkbox', {
      name: 'Название инсайта',
    }) as HTMLInputElement;
    const insightDescriptionToggle = screen.getByRole('checkbox', {
      name: 'Описание инсайта',
    }) as HTMLInputElement;
    expect(insightTitleToggle.checked).toBe(false);
    expect(insightDescriptionToggle.checked).toBe(false);
    expect(rowNumberToggle.checked).toBe(false);
    expect(recipientToggle.checked).toBe(false);
    expect(groupToggle.checked).toBe(false);
    expect(rowNumberToggle.disabled).toBe(false);
    expect(recipientToggle.disabled).toBe(false);
    expect(groupToggle.disabled).toBe(false);
    fireEvent.click(insightTitleToggle);
    fireEvent.click(insightDescriptionToggle);
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));

    expect(screen.getByRole('columnheader', {
      name: 'Название инсайта',
    })).toBeTruthy();
    expect(screen.getByRole('columnheader', {
      name: 'Описание инсайта',
    })).toBeTruthy();
    expect(within(allResultsTable).getAllByRole('columnheader')
      .map(header => header.textContent)).toEqual([
        '',
        'Название инсайта',
        'Описание инсайта',
        'Заголовок пуша',
        'Текст пуша',
        'Название проверки',
        'Описание проверки',
        'Статус',
        'Оценка',
        'Обоснование оценки',
      ]);
    expect(getComputedStyle(
      within(allResultsTable).getAllByRole('row')[0],
    ).gridTemplateColumns).toContain(
      'minmax(240px, max-content) minmax(240px, 1fr) '
      + 'minmax(240px, max-content) minmax(240px, 1fr)',
    );
    expect(screen.getByText('Любит выгоду')).toBeTruthy();
    expect(screen.getByText('Часто выбирает акции')).toBeTruthy();
    expect(screen.getByRole('link', {
      name: 'Кешбэк уже рядом',
    }).getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${RUN_ID}/rows/${ROW_ID}/next`
      + '?projectId=project-1&evaluatorCode=TOV_TITLE_LENGTH'
      + '#push-row-next-evidence',
    );
    expect(screen.getByRole('link', {
      name: 'Откройте предложение сегодня',
    }).getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${RUN_ID}/rows/${ROW_ID}/next`
      + '?projectId=project-1&evaluatorCode=TOV_TITLE_LENGTH'
      + '#push-row-next-evidence',
    );
    expect(screen.getByRole('link', {
      name: 'Длина заголовка',
    }).getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${RUN_ID}/rows/${ROW_ID}/next`
      + '?projectId=project-1&evaluatorCode=TOV_TITLE_LENGTH'
      + '#push-row-next-evidence',
    );
    expect(screen.queryByRole('link', {
      name: 'Открыть строку 1, проверка Длина заголовка',
    })).toBeNull();
    const sortGroup = screen.getByRole('group', {
      name: 'Сортировка таблицы: Номер строки, по возрастанию',
    });
    const refreshButton = screen.getByRole('button', {
      name: 'Обновить все результаты проверок',
    });
    const evaluatorGroupingButton = screen.getByRole('button', {
      name: 'Группировка по проверке: выключена',
    });
    const rowGroupingButton = screen.getByRole('button', {
      name: 'Группировка по строкам: выключена',
    });
    const filtersButton = screen.getByRole('button', {
      name: 'Фильтры всех результатов',
    });
    const statusFilterGroup = screen.getByRole('group', {
      name: 'Фильтр по статусу: Все статусы',
    });
    const scoreFilterGroup = screen.getByRole('group', {
      name: 'Фильтр по оценке: Все оценки',
    });
    const evaluatorFilterGroup = screen.getByRole('group', {
      name: 'Фильтр по проверке: Все проверки',
    });
    expect(evaluatorGroupingButton.getAttribute('aria-pressed')).toBe('false');
    expect(rowGroupingButton.getAttribute('aria-pressed')).toBe('false');
    const tableToolbar = sortGroup.closest(
      '[data-table-toolbar="true"]',
    ) as HTMLElement;
    const primaryControls = tableToolbar.querySelector(
      '[data-table-toolbar-primary-controls="true"]',
    );
    const trailingActions = tableToolbar.querySelector(
      '[data-table-toolbar-actions="true"]',
    );
    expect(trailingActions?.contains(sortGroup)).toBe(true);
    expect(trailingActions?.contains(refreshButton)).toBe(true);
    expect(trailingActions?.contains(evaluatorGroupingButton)).toBe(true);
    expect(trailingActions?.contains(rowGroupingButton)).toBe(true);
    expect(primaryControls?.contains(filtersButton)).toBe(true);
    expect(primaryControls?.contains(statusFilterGroup)).toBe(true);
    expect(primaryControls?.contains(scoreFilterGroup)).toBe(true);
    expect(primaryControls?.contains(evaluatorFilterGroup)).toBe(true);
    expect(scoreFilterGroup.compareDocumentPosition(sortGroup)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(primaryControls?.contains(screen.getByRole('searchbox', {
      name: 'Поиск по всем результатам проверок',
    }))).toBe(true);

    fireEvent.click(within(scoreFilterGroup).getByRole('button', {
      name: 'Фильтр по оценке: Все оценки',
    }));
    const scoreRangeSlider = screen.getByRole('group', {
      name: 'Ползунок интервала оценки',
    });
    expect(document.querySelectorAll(
      '[data-table-number-range-slider="true"]',
    )).toHaveLength(1);
    const minimumScoreSlider = screen.getByRole('slider', {
      name: 'Нижняя граница оценки',
    }) as HTMLInputElement;
    const maximumScoreSlider = screen.getByRole('slider', {
      name: 'Верхняя граница оценки',
    }) as HTMLInputElement;
    expect(scoreRangeSlider.contains(minimumScoreSlider)).toBe(true);
    expect(scoreRangeSlider.contains(maximumScoreSlider)).toBe(true);
    expect(minimumScoreSlider.value).toBe('0');
    expect(maximumScoreSlider.value).toBe('100');
    expect(minimumScoreSlider.step).toBe('0.1');
    expect(maximumScoreSlider.step).toBe('0.1');
    const minimumScoreInput = screen.getByRole('spinbutton', {
      name: 'Оценка от',
    }) as HTMLInputElement;
    const maximumScoreInput = screen.getByRole('spinbutton', {
      name: 'Оценка до',
    }) as HTMLInputElement;
    expect(minimumScoreInput.value).toBe('');
    expect(maximumScoreInput.value).toBe('');
    fireEvent.change(minimumScoreInput, { target: { value: '80' } });
    fireEvent.change(maximumScoreInput, { target: { value: '90' } });
    expect(minimumScoreSlider.value).toBe('80');
    expect(maximumScoreSlider.value).toBe('90');
    const activeTrack = scoreRangeSlider.querySelector<SVGRectElement>(
      '[data-table-number-range-active-track="true"]',
    );
    expect(activeTrack?.getAttribute('x')).toBe('80');
    expect(activeTrack?.getAttribute('width')).toBe('10');
    fireEvent.click(screen.getByRole('button', { name: 'Применить' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { minimumScore: '80', maximumScore: '90' },
        0,
        200,
        [{ field: 'ROW_NUMBER', descending: false }],
      ));
    const activeScoreFilterButton = await screen.findByRole('button', {
      name: 'Фильтр по оценке: 80–90',
    });
    expect(activeScoreFilterButton.getAttribute('aria-pressed')).toBe('true');
    expect((await screen.findByRole('button', {
      name: 'Сбросить фильтр по оценке',
    })).textContent?.replace(/\s/g, '')).toBe('12345');

    fireEvent.click(activeScoreFilterButton);
    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Оценка от',
    }), { target: { value: '95' } });
    expect(screen.getByRole('alert').textContent).toBe(
      'Значение «От» не может быть больше значения «До»',
    );
    expect(screen.getByRole('button', { name: 'Применить' })
      .hasAttribute('disabled')).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Сбросить' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'ROW_NUMBER', descending: false }],
      ));

    fireEvent.change(screen.getByRole('slider', {
      name: 'Нижняя граница оценки',
    }), { target: { value: '65' } });
    expect((screen.getByRole('spinbutton', {
      name: 'Оценка от',
    }) as HTMLInputElement).value).toBe('65');
    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Оценка от',
    }), { target: { value: '70' } });
    fireEvent.click(screen.getByRole('button', { name: 'Применить' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { minimumScore: '70' },
        0,
        200,
        [{ field: 'ROW_NUMBER', descending: false }],
      ));
    const scoreClearBadge = await screen.findByRole('button', {
      name: 'Сбросить фильтр по оценке',
    });
    expect(scoreClearBadge.getAttribute('data-table-filter-clear-badge'))
      .toBe('true');
    fireEvent.click(scoreClearBadge);
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'ROW_NUMBER', descending: false }],
      ));
    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по проверке: выключена',
    }));
    expect((await screen.findByRole('button', {
      name: 'Группировка по проверке: включена',
    })).getAttribute('aria-pressed')).toBe('true');
    expect(localStorage.getItem(
      'push-quality-all-evaluator-results-grouping',
    )).toBe('evaluator');
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        evaluatorScoreSortOrders(false),
      ));
    expect(screen.getByRole('rowheader', {
      name: 'Длина заголовка Строк: 358 Средний балл группы: 88,0',
    })).toBeTruthy();
    const firstEvaluatorGroupedTable = screen.getByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    expect(within(firstEvaluatorGroupedTable).queryByRole('columnheader', {
      name: 'Строка',
    })).toBeNull();
    expect(within(firstEvaluatorGroupedTable).queryByRole('columnheader', {
      name: 'Название проверки',
    })).toBeNull();
    expect(within(firstEvaluatorGroupedTable).queryByRole('columnheader', {
      name: 'Описание проверки',
    })).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: /Настройка колонок:/,
    }));
    const evaluatorGroupingSettings = screen.getByRole('dialog', {
      name: 'Видимость колонок',
    });
    ['Номер строки', 'Название проверки', 'Описание проверки']
      .forEach((label) => {
        expect((within(evaluatorGroupingSettings).getByRole('checkbox', {
          name: label,
        }) as HTMLInputElement).checked).toBe(false);
      });
    fireEvent.click(within(evaluatorGroupingSettings).getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по проверке: включена',
    }));
    expect(screen.queryByRole('rowheader', {
      name: 'Длина заголовка Строк: 358 Средний балл группы: 88,0',
    })).toBeNull();

    fireEvent.click(await screen.findByRole('button', {
      name: 'Группировка по строкам: выключена',
    }));
    expect((await screen.findByRole('button', {
      name: 'Группировка по строкам: включена',
    })).getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByRole('button', {
      name: 'Группировка по проверке: выключена',
    }).getAttribute('aria-pressed')).toBe('false');
    expect(localStorage.getItem(
      'push-quality-all-evaluator-results-grouping',
    )).toBe('row');
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        rowScoreSortOrders(false),
      ));
    expect(screen.getByRole('rowheader', {
      name: 'Строка 1 · Кешбэк уже рядом · Откройте предложение сегодня '
        + 'Проверок: 75 '
        + 'Оценка строки: 92,4',
    })).toBeTruthy();
    const rowGroupedTable = screen.getByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    const rowGroupedGrid = getComputedStyle(
      within(rowGroupedTable).getAllByRole('row')[0],
    ).gridTemplateColumns;
    expect(rowGroupedGrid).toContain('minmax(240px, 1fr)');
    expect(rowGroupedGrid).not.toContain('292px');
    expect(within(rowGroupedTable).queryByRole('columnheader', {
      name: 'Строка',
    })).toBeNull();
    expect(within(rowGroupedTable).queryByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeNull();
    expect(within(rowGroupedTable).queryByRole('columnheader', {
      name: 'Текст пуша',
    })).toBeNull();

    fireEvent.click(within(await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).getByRole('button', {
      name: 'Оценка',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        rowScoreSortOrders(true),
      ));

    fireEvent.click(within(await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).getByRole('button', {
      name: 'Оценка',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        rowScoreSortOrders(false),
      ));

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по проверке: выключена',
    }));
    expect((await screen.findByRole('button', {
      name: 'Группировка по проверке: включена',
    })).getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByRole('button', {
      name: 'Группировка по строкам: выключена',
    }).getAttribute('aria-pressed')).toBe('false');
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        evaluatorScoreSortOrders(false),
      ));
    expect(screen.queryByRole('rowheader', {
      name: 'Строка 1 · Кешбэк уже рядом · Откройте предложение сегодня '
        + 'Проверок: 75 '
        + 'Оценка строки: 92,4',
    })).toBeNull();
    const evaluatorGroupedTable = await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    expect(within(evaluatorGroupedTable).queryByRole('columnheader', {
      name: 'Строка',
    })).toBeNull();
    expect(within(evaluatorGroupedTable).queryByRole('columnheader', {
      name: 'Название проверки',
    })).toBeNull();
    expect(within(evaluatorGroupedTable).queryByRole('columnheader', {
      name: 'Описание проверки',
    })).toBeNull();
    expect(within(evaluatorGroupedTable).getByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();
    expect(within(evaluatorGroupedTable).getByRole('columnheader', {
      name: 'Текст пуша',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по проверке: включена',
    }));

    fireEvent.click(screen.getByRole('button', { name: 'Страница 2' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        1,
        10,
        [{ field: 'SCORE', descending: false }],
      ));
    expect(screen.queryByRole('link', {
      name: 'Открыть строку 11, проверка Длина заголовка',
    })).toBeNull();

    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        1,
        10,
        [{ field: 'SCORE', descending: true }],
      ));

    await screen.findByRole('group', {
      name: 'Сортировка таблицы: Оценка, по убыванию',
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Заголовок пуша',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        1,
        10,
        [{ field: 'TITLE', descending: false }],
      ));
    await screen.findByRole('group', {
      name: 'Сортировка таблицы: Заголовок пуша, по возрастанию',
    });

    const sortableDisplayedColumns = [
      'Заголовок пуша',
      'Текст пуша',
      'Статус',
      'Оценка',
      'Название инсайта',
      'Описание инсайта',
      'Название проверки',
      'Описание проверки',
      'Обоснование оценки',
    ];
    sortableDisplayedColumns.forEach(label => expect(screen.getByRole(
      'button',
      { name: label },
    )).toBeTruthy());
  });

  it('keeps sorting and filtering available for hidden columns', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 1,
      totalEvaluators: 2,
      items: [{
        evaluatorCode: 'TOV_TITLE_LENGTH',
        evaluatorName: 'Длина заголовка',
        evaluatorDescription: 'Проверяет длину заголовка.',
        familyCode: 'STYLE',
        scoreGroupId: 'OVERALL_QUALITY',
        expectedRows: 1,
        observedRows: 1,
        scoredRows: 1,
        notApplicableRows: 0,
        failedRows: 0,
        missingRows: 0,
        coveragePercent: 100,
        averageScore: 88,
        inputTokens: 0,
        outputTokens: 0,
        processingDurationMillis: 0,
        usageAvailable: false,
        status: 'COMPLETED',
      }, {
        evaluatorCode: 'TOV_BODY_LENGTH',
        evaluatorName: 'Длина текста',
        evaluatorDescription: 'Проверяет длину текста.',
        familyCode: 'STYLE',
        scoreGroupId: 'OVERALL_QUALITY',
        expectedRows: 2,
        observedRows: 2,
        scoredRows: 2,
        notApplicableRows: 0,
        failedRows: 0,
        missingRows: 0,
        coveragePercent: 100,
        averageScore: 90,
        inputTokens: 0,
        outputTokens: 0,
        processingDurationMillis: 0,
        usageAvailable: false,
        status: 'COMPLETED',
      }],
    });
    vi.mocked(pushApi.getPushAllEvaluatorRows).mockImplementation(async (
      runId,
      _filters,
      page,
      size,
    ) => ({
      runId,
      page,
      size,
      totalItems: 1,
      totalPages: 1,
      statusCounts: STATUS_COUNTS,
      items: [{
        rowId: ROW_ID,
        rowEvaluationId: null,
        rowNumber: 1,
        id: 'user-42',
        content: {
          title: 'Кешбэк уже рядом',
          description: 'Откройте предложение сегодня',
          insightTitle: null,
          insightDescription: null,
        },
        evaluatorCode: 'TOV_TITLE_LENGTH',
        evaluatorName: 'Длина заголовка',
        evaluatorDescription: 'Проверяет длину заголовка.',
        familyCode: 'STYLE',
        status: 'COMPLETED',
        score: 88,
        reason: 'Заголовок соответствует лимиту',
        evaluatorGroupCount: 1,
        evaluatorGroupAverageScore: 88,
        rowGroupCount: 1,
        rowScore: 88,
        detailUrl: `/api/v1/push-evaluations/${runId}/rows/${ROW_ID}`,
      }],
    }));

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <AllResultsTableHarness />
      </QueryClientProvider>,
    );

    const table = await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 7 из 13',
    }));
    fireEvent.click(screen.getByRole('checkbox', {
      name: 'Название проверки',
    }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Статус' }));
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));

    expect(within(table).queryByRole('columnheader', {
      name: 'Название проверки',
    })).toBeNull();
    expect(within(table).queryByRole('columnheader', {
      name: 'Статус',
    })).toBeNull();

    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Номер строки. Открыть список столбцов',
    }));
    const sortMenu = screen.getByRole('menu', {
      name: 'Выбор столбца сортировки',
    });
    expect(screen.queryByRole('dialog', {
      name: 'Настройка множественной сортировки',
    })).toBeNull();
    expect(within(sortMenu).getByRole('menuitemradio', {
      name: 'Название проверки',
    })).toBeTruthy();
    expect(within(sortMenu).getByRole('menuitemradio', {
      name: 'Статус',
    })).toBeTruthy();
    fireEvent.click(within(sortMenu).getByRole('menuitemradio', {
      name: 'Название проверки',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));
    await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Название проверки. Открыть список столбцов',
    }));
    fireEvent.click(screen.getByRole('menuitemradio', {
      name: 'Статус',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'STATUS', descending: false }],
      ));
    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'STATUS', descending: true }],
      ));
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Статус. Открыть список столбцов',
    }));
    fireEvent.click(screen.getByRole('menuitemradio', {
      name: 'Название проверки',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));

    const filtersButton = screen.getByRole('button', {
      name: 'Фильтры всех результатов',
    });
    fireEvent.click(filtersButton);
    const visibleFiltersDialog = screen.getByRole('dialog', {
      name: 'Отображаемые фильтры',
    });
    ['Статус', 'Оценка', 'Проверка'].forEach((label) => {
      expect(within(visibleFiltersDialog).getByRole('switch', {
        name: label,
      }).getAttribute('aria-checked')).toBe('true');
    });
    fireEvent.click(filtersButton);

    const evaluatorFilter = screen.getByRole('group', {
      name: 'Фильтр по проверке: Все проверки',
    });
    fireEvent.click(within(evaluatorFilter).getByRole('button', {
      name: 'Фильтр по проверке: Все проверки',
    }));
    const evaluatorExclusionSwitch = screen.getByRole('switch', {
      name: 'Исключать выбранные проверки',
    });
    expect(evaluatorExclusionSwitch.getAttribute('aria-checked')).toBe('false');
    fireEvent.click(screen.getByRole('checkbox', {
      name: 'Длина заголовка',
    }));
    fireEvent.click(screen.getByRole('checkbox', {
      name: 'Длина текста',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { evaluatorCodes: ['TOV_TITLE_LENGTH', 'TOV_BODY_LENGTH'] },
        0,
        200,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));
    expect(await screen.findByRole('group', {
      name: 'Фильтр по проверке: Выбрано: 2',
    })).toBeTruthy();
    fireEvent.click(evaluatorExclusionSwitch);
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {
          excludedEvaluatorCodes: [
            'TOV_TITLE_LENGTH',
            'TOV_BODY_LENGTH',
          ],
        },
        0,
        200,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));
    expect(evaluatorExclusionSwitch.getAttribute('aria-checked')).toBe('true');
    fireEvent.click(evaluatorExclusionSwitch);
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { evaluatorCodes: ['TOV_TITLE_LENGTH', 'TOV_BODY_LENGTH'] },
        0,
        200,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтры всех результатов: 1',
    }));
    const activeVisibleFiltersDialog = screen.getByRole('dialog', {
      name: 'Отображаемые фильтры',
    });
    fireEvent.click(within(activeVisibleFiltersDialog).getByRole('switch', {
      name: 'Проверка',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));
    expect(screen.queryByRole('group', {
      name: /Фильтр по проверке:/,
    })).toBeNull();
    const disabledEvaluatorSwitch = within(activeVisibleFiltersDialog)
      .getByRole('switch', { name: 'Проверка' });
    expect(disabledEvaluatorSwitch.getAttribute('aria-checked')).toBe('false');
    fireEvent.click(disabledEvaluatorSwitch);
    expect(screen.getByRole('group', {
      name: 'Фильтр по проверке: Все проверки',
    })).toBeTruthy();
    fireEvent.click(filtersButton);

    const statusFilter = screen.getByRole('group', {
      name: 'Фильтр по статусу: Все статусы',
    });
    fireEvent.click(within(statusFilter).getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    }));
    const statusOptions = screen.getByRole('group', {
      name: 'Выбор статуса',
    });
    expect(statusOptions.querySelectorAll('[data-tone]')).toHaveLength(6);
    const completedCount = within(screen.getByRole('checkbox', {
      name: 'Рассчитано',
    })).getByTitle(/Всего записей:/);
    expect(completedCount.textContent?.replace(/\s/g, '')).toBe('26800');
    expect(completedCount.getAttribute('data-tone')).toBe('success');
    fireEvent.click(screen.getByRole('checkbox', { name: 'Рассчитано' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Ошибка' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { statuses: ['COMPLETED', 'FAILED'] },
        0,
        200,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Название проверки. Открыть список столбцов',
    }));
    const reopenedSortMenu = screen.getByRole('menu', {
      name: 'Выбор столбца сортировки',
    });
    expect(within(reopenedSortMenu).getByRole('menuitemradio', {
      name: 'Статус',
    })).toBeTruthy();
    expect(screen.queryByRole('dialog', {
      name: 'Настройка множественной сортировки',
    })).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Название проверки. Открыть список столбцов',
    }));

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по проверке: выключена',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { statuses: ['COMPLETED', 'FAILED'] },
        0,
        200,
        [
          { field: 'EVALUATOR_NAME', descending: false },
          { field: 'EVALUATOR_CODE', descending: false },
        ],
      ));
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Название проверки, по возрастанию',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по строкам: выключена',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { statuses: ['COMPLETED', 'FAILED'] },
        0,
        200,
        [
          { field: 'ROW_NUMBER', descending: false },
          { field: 'EVALUATOR_NAME', descending: false },
        ],
      ));
    expect(screen.getByRole('button', {
      name: 'Группировка по строкам: включена',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по строкам: включена',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        { statuses: ['COMPLETED', 'FAILED'] },
        0,
        200,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу: Выбрано: 2',
    }));
    fireEvent.click(screen.getByRole('button', { name: 'Все статусы' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [{ field: 'EVALUATOR_NAME', descending: false }],
      ));
    expect(within(await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).queryByRole('columnheader', {
      name: 'Статус',
    })).toBeNull();
  });

  it('sorts evaluator groups before rows inside them when score is reversed', async () => {
    localStorage.setItem(
      'push-quality-all-evaluator-results-grouping',
      'evaluator',
    );
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 4,
      totalEvaluators: 2,
      items: [],
    });
    const evaluatorRow = (
      rowId: string,
      rowNumber: number,
      evaluatorCode: string,
      evaluatorName: string,
      score: number,
      groupAverageScore: number,
    ): PushAllEvaluatorRow => ({
      rowId,
      rowEvaluationId: null,
      rowNumber,
      id: `user-${rowNumber}`,
      content: {
        title: `Заголовок ${rowNumber}`,
        description: `Текст ${rowNumber}`,
        insightTitle: null,
        insightDescription: null,
      },
      evaluatorCode,
      evaluatorName,
      evaluatorDescription: `Описание ${evaluatorName}`,
      familyCode: 'STYLE',
      status: 'COMPLETED',
      score,
      reason: `Оценка ${score}`,
      evaluatorGroupCount: 2,
      evaluatorGroupAverageScore: groupAverageScore,
      rowGroupCount: 1,
      rowScore: score,
      detailUrl: `/api/v1/push-evaluations/${RUN_ID}/rows/${rowId}`,
    });
    const items: PushAllEvaluatorRow[] = [
      evaluatorRow('row-a-high', 1, 'A', 'Проверка A', 100, 55),
      evaluatorRow('row-b-high', 2, 'B', 'Проверка B', 80, 70),
      evaluatorRow('row-a-low', 3, 'A', 'Проверка A', 10, 55),
      evaluatorRow('row-b-low', 4, 'B', 'Проверка B', 60, 70),
    ];
    vi.mocked(pushApi.getPushAllEvaluatorRows).mockImplementation(async (
      runId,
      _filters,
      page,
      size,
    ) => ({
      runId,
      page,
      size,
      totalItems: items.length,
      totalPages: 1,
      statusCounts: STATUS_COUNTS,
      items,
    }));

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <AllResultsTableHarness />
      </QueryClientProvider>,
    );

    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        evaluatorScoreSortOrders(false),
      ));
    const table = await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    const ascendingGroupA = within(table).getByRole('rowheader', {
      name: 'Проверка A Строк: 2 Средний балл группы: 55,0',
    });
    const ascendingGroupB = within(table).getByRole('rowheader', {
      name: 'Проверка B Строк: 2 Средний балл группы: 70,0',
    });
    expect(ascendingGroupA.compareDocumentPosition(ascendingGroupB)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

    fireEvent.click(within(table).getByRole('button', { name: 'Оценка' }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        evaluatorScoreSortOrders(true),
      ));

    const descendingTable = await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    const descendingGroupA = within(descendingTable).getByRole('rowheader', {
      name: 'Проверка A Строк: 2 Средний балл группы: 55,0',
    });
    const descendingGroupB = within(descendingTable).getByRole('rowheader', {
      name: 'Проверка B Строк: 2 Средний балл группы: 70,0',
    });
    expect(descendingGroupB.compareDocumentPosition(descendingGroupA)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect([
      ...descendingTable.querySelectorAll<HTMLElement>(
        '[data-table-row="true"]',
      ),
    ].map(row => row.dataset.rowId)).toEqual([
      'row-b-high:B',
      'row-b-low:B',
      'row-a-high:A',
      'row-a-low:A',
    ]);
  });

  it('keeps row groups intact when evaluator sorting is reversed', async () => {
    localStorage.setItem(
      'push-quality-all-evaluator-results-grouping',
      'row',
    );
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 1,
      totalEvaluators: 2,
      items: [],
    });
    const baseRow: PushAllEvaluatorRow = {
      rowId: ROW_ID,
      rowEvaluationId: null,
      rowNumber: 1,
      id: 'user-42',
      content: {
        title: 'Кешбэк уже рядом',
        description: 'Откройте предложение сегодня',
        insightTitle: 'Любит выгоду',
        insightDescription: 'Часто выбирает акции',
      },
      evaluatorCode: 'CLARITY',
      evaluatorName: 'Ясность',
      evaluatorDescription: 'Проверяет ясность.',
      familyCode: 'STYLE',
      status: 'COMPLETED',
      score: 90,
      reason: 'Текст понятен',
      evaluatorGroupCount: 1,
      evaluatorGroupAverageScore: 90,
      rowGroupCount: 2,
      rowScore: 92.4,
      detailUrl: `/api/v1/push-evaluations/${RUN_ID}/rows/${ROW_ID}`,
    };
    const items: PushAllEvaluatorRow[] = [
      baseRow,
      {
        ...baseRow,
        evaluatorCode: 'RELEVANCE',
        evaluatorName: 'Актуальность',
        evaluatorDescription: 'Проверяет актуальность.',
        score: 80,
        reason: 'Текст актуален',
      },
    ];
    vi.mocked(pushApi.getPushAllEvaluatorRows).mockImplementation(async (
      runId,
      _filters,
      page,
      size,
    ) => ({
      runId,
      page,
      size,
      totalItems: items.length,
      totalPages: 1,
      statusCounts: STATUS_COUNTS,
      items,
    }));

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <AllResultsTableHarness />
      </QueryClientProvider>,
    );

    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        rowScoreSortOrders(false),
      ));
    const groupName = 'Строка 1 · Кешбэк уже рядом · '
      + 'Откройте предложение сегодня Проверок: 2 '
      + 'Оценка строки: 92,4';
    expect(await screen.findByRole('rowheader', {
      name: groupName,
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 5 из 13',
    }));
    const rowNumberVisibility = screen.getByRole('checkbox', {
      name: 'Номер строки',
    }) as HTMLInputElement;
    const titleVisibility = screen.getByRole('checkbox', {
      name: 'Заголовок пуша',
    }) as HTMLInputElement;
    const descriptionVisibility = screen.getByRole('checkbox', {
      name: 'Текст пуша',
    }) as HTMLInputElement;
    expect(rowNumberVisibility.checked).toBe(false);
    expect(titleVisibility.checked).toBe(false);
    expect(descriptionVisibility.checked).toBe(false);
    expect(rowNumberVisibility.disabled).toBe(false);
    expect(titleVisibility.disabled).toBe(false);
    expect(descriptionVisibility.disabled).toBe(false);

    fireEvent.click(titleVisibility);
    expect(titleVisibility.checked).toBe(true);
    expect(within(screen.getByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).getByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();
    fireEvent.click(titleVisibility);
    expect(titleVisibility.checked).toBe(false);
    expect(within(screen.getByRole('table', {
      name: 'Все проверки по всем строкам файла',
    })).queryByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));

    const currentAllResultsTable = () => screen.getByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    const visibleEvaluatorNames = () => within(currentAllResultsTable())
      .getAllByRole('link')
      .map(link => link.textContent)
      .filter(name => name === 'Актуальность' || name === 'Ясность');

    fireEvent.click(within(currentAllResultsTable()).getByRole('button', {
      name: 'Название проверки',
    }));
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [
          { field: 'ROW_NUMBER', descending: false },
          { field: 'EVALUATOR_NAME', descending: false },
        ],
      ));
    await screen.findByRole('group', {
      name: 'Сортировка таблицы: Название проверки, по возрастанию',
    });
    expect(screen.getByRole('rowheader', { name: groupName })).toBeTruthy();
    expect(visibleEvaluatorNames()).toEqual(['Актуальность', 'Ясность']);

    const requestCountBeforeReverse = vi.mocked(
      pushApi.getPushAllEvaluatorRows,
    ).mock.calls.length;
    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));

    expect(screen.getByRole('button', {
      name: 'Группировка по строкам: включена',
    })).toBeTruthy();
    await screen.findByRole('group', {
      name: 'Сортировка таблицы: Название проверки, по убыванию',
    });
    expect(screen.getByRole('rowheader', { name: groupName })).toBeTruthy();
    expect(visibleEvaluatorNames()).toEqual(['Ясность', 'Актуальность']);
    await waitFor(() => expect(pushApi.getPushAllEvaluatorRows)
      .toHaveBeenCalledTimes(
        requestCountBeforeReverse + 1,
      ));
    expect(pushApi.getPushAllEvaluatorRows).toHaveBeenLastCalledWith(
        RUN_ID,
        {},
        0,
        10,
        [
        { field: 'ROW_NUMBER', descending: false },
        { field: 'EVALUATOR_NAME', descending: true },
      ],
      );

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по строкам: включена',
    }));
    const ungroupedTable = await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    expect(within(ungroupedTable).queryByRole('columnheader', {
      name: 'Строка',
    })).toBeNull();
    expect(within(ungroupedTable).getByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();
    expect(within(ungroupedTable).getByRole('columnheader', {
      name: 'Текст пуша',
    })).toBeTruthy();
  });

  it('shows rerun output separately and launches the clicked evaluator across the audit', async () => {
    const firstRow = {
      rowId: ROW_ID,
      rowEvaluationId: null,
      rowNumber: 1,
      id: 'user-a',
      content: {
        title: 'Заголовок A',
        description: 'Текст A',
        insightTitle: null,
        insightDescription: null,
      },
      evaluatorCode: 'CHECK_A',
      evaluatorName: 'Проверка A',
      evaluatorDescription: 'Описание проверки A',
      familyCode: 'STYLE',
      status: 'COMPLETED' as const,
      score: 82,
      reason: 'Исходное обоснование пакетного результата',
      evaluatorGroupCount: 1,
      evaluatorGroupAverageScore: 82,
      rowGroupCount: 2,
      rowScore: 91,
      latestRerun: {
        operationId: 'rerun-operation-row',
        status: 'COMPLETED' as const,
        targetCount: 1,
        completedCount: 1,
        failedCount: 0,
        completedAt: '2026-09-27T10:00:00Z',
        result: {
          evaluatorCode: 'CHECK_A',
          status: 'COMPLETED',
          outcomeCode: 'VIOLATION',
          score: 42,
          reason: 'Отдельное обоснование повторного результата',
        },
      },
      detailUrl: `/api/v1/push-evaluations/${RUN_ID}/rows/${ROW_ID}`,
    };
    const secondRow = {
      ...firstRow,
      rowId: '8c998166-390b-41da-85f5-0f84c523dad1',
      rowNumber: 2,
      evaluatorCode: 'CHECK_B',
      evaluatorName: 'Проверка B',
      latestRerun: null,
    };
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 2,
      totalEvaluators: 2,
      items: [],
    });
    vi.mocked(pushApi.getPushAllEvaluatorRows).mockResolvedValue({
      runId: RUN_ID,
      page: 0,
      size: 10,
      totalItems: 2,
      totalPages: 1,
      statusCounts: STATUS_COUNTS,
      items: [firstRow, secondRow],
    });
    const accepted = {
      operationId: 'rerun-operation-row',
      sourceRunId: RUN_ID,
      evaluatorCode: 'CHECK_A',
        target: { kind: 'AUDIT' },
      status: 'QUEUED',
      targetCount: 1,
      completedCount: 0,
      failedCount: 0,
      completedAt: null,
      pinnedEvaluatorVersionId: 'version-row',
      statusUrl: `/api/v1/push-evaluations/${RUN_ID}/evaluator-reruns/rerun-operation-row`,
    };
    vi.mocked(pushApi.createPushEvaluatorRerun).mockResolvedValue(
      accepted as never,
    );
    vi.mocked(pushApi.getPushEvaluatorRerun).mockResolvedValue({
      ...accepted,
      status: 'COMPLETED',
      completedCount: 1,
      completedAt: '2026-09-27T10:00:00Z',
    } as never);
    vi.spyOn(globalThis.crypto, 'randomUUID')
      .mockReturnValue('rerun-row-key');

    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={client}>
        <AllResultsTableHarness />
      </QueryClientProvider>,
    );
    const table = await screen.findByRole('table', {
      name: 'Все проверки по всем строкам файла',
    });
    const firstDisplayedRow = within(table).getByText('Проверка A')
      .closest('[data-table-row]') as HTMLElement;
    expect(within(firstDisplayedRow).getByText('Результат повтора: оценка 42,0 · исход: Нарушение · Отдельное обоснование повторного результата')).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Оценка' }))
      .toBeTruthy();
    expect(within(firstDisplayedRow).getByText('82.00')).toBeTruthy();
    expect(within(firstDisplayedRow).getByText('Исходное обоснование пакетного результата')).toBeTruthy();

    fireEvent.click(screen.getByRole('checkbox', {
      name: `Выбрать строку ${secondRow.rowId}:CHECK_B`,
    }));
    const clickedRow = within(table).getByText('Проверка A')
      .closest('[data-table-row]');
    fireEvent.contextMenu(clickedRow as HTMLElement, {
      clientX: 160,
      clientY: 120,
    });
    expect(screen.getAllByRole('menuitem').filter(
      menuItem => menuItem.textContent === 'Запуск проверки',
    )).toHaveLength(1);
    expect(screen.queryByRole('menuitem', { name: /Перезапустить проверки/ }))
      .toBeNull();
    fireEvent.click(screen.getByRole('menuitem', { name: 'Запуск проверки' }));

    await waitFor(() => expect(pushApi.createPushEvaluatorRerun)
      .toHaveBeenCalledWith(
        RUN_ID,
        {
          evaluatorCode: 'CHECK_A',
          target: { kind: 'AUDIT' },
        },
        'rerun-row-key',
      ));
    expect(pushApi.createPushEvaluatorRerun).toHaveBeenCalledTimes(1);
    client.clear();
  });
});
