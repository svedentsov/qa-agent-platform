import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import { PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT } from './pushQualityEvaluatorGroupNavigation';
import { PushEvaluatorResultsSummaryTable } from './PushEvaluatorResultsSummaryTable';
import type { PushEvaluatorResultSummaryItem } from './types';

vi.mock('./api', () => ({
  getPushEvaluatorResultsSummary: vi.fn(),
  getTokenCosts: vi.fn(),
}));

const RUN_ID = '8c998166-390b-41da-85f5-0f84c523dadf';

const evaluatorSummaryItem = (
  evaluatorCode: string,
  evaluatorName: string,
  familyCode: string,
  averageScore: number,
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

describe('PushEvaluatorResultsSummaryTable', () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.clearAllMocks();
  });

  it('shows one aggregate row per evaluator and filters by Russian name', async () => {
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
        <PushEvaluatorResultsSummaryTable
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
        'Название проверки',
        'Описание проверки',
        'Статус',
        'Оценка',
        'Охват',
        'Группа',
        'Токены',
        'Время',
      ]);
    expect(getComputedStyle(screen.getAllByRole('row')[0]).gridTemplateColumns)
      .toBe(
        'minmax(168px, 1fr) minmax(192px, 1fr) '
        + '82px 56px '
        + 'minmax(80px, 1fr) minmax(136px, 1fr) '
        + 'minmax(72px, 1fr) minmax(72px, 1fr)',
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
      .toEqual(['Название проверки', 'Статус', 'Оценка', 'Охват']);
    expect(getComputedStyle(screen.getAllByRole('row')[0]).gridTemplateColumns)
      .toBe(
        'minmax(168px, 1fr) 82px '
        + '56px minmax(80px, 1fr)',
      );

    fireEvent(window, new CustomEvent(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      { detail: { runId: RUN_ID, groupCode: 'SAFETY_ETHICS' } },
    ));
    expect(screen.getByText('Проверки для текущего аудита не найдены'))
      .toBeTruthy();
    fireEvent(window, new CustomEvent(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      { detail: { runId: RUN_ID, groupCode: null } },
    ));
    expect(screen.getByText('Дружелюбный тон')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по проверкам',
    }), { target: { value: 'повтор' } });

    expect(screen.queryByText('Дружелюбный тон')).toBeNull();
    expect(screen.getByText('Повтор слов')).toBeTruthy();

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
        <PushEvaluatorResultsSummaryTable runId={RUN_ID} live={false} />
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
});
