import {
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { PushEvaluationHistoryItem } from './types';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import {
  getPushApi,
  historyItem,
  project,
  renderPage,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage history table navigation', () => {
  it.each([
    { sourceState: 'EXPIRED', sourceFilename: null, sourceSha256: null, label: 'Аудит 20000000…0099' },
    { sourceState: 'DELETED', sourceFilename: '  ', sourceSha256: null, label: 'Аудит 20000000…0099' },
    { sourceState: 'EXPIRED', sourceFilename: 'audit.csv', sourceSha256: null, label: 'audit.csv' },
    { sourceState: 'AVAILABLE', sourceFilename: null, sourceSha256: 'f'.repeat(64), label: 'ffffffffffff…' },
  ])('renders audit title and searches history with $sourceState source metadata ($label)', async ({ label: _label, ...source }) => {
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
      projectId: project.id,
      page: 0,
      size: 50,
      totalItems: 1,
      totalPages: 1,
      items: [{ ...historyItem, ...source }],
    });
    renderPage();

    const label = historyItem.auditName;
    const link = await screen.findByRole('link', { name: new RegExp(label) });
    expect(link.textContent).toContain(label);
    if (source.sourceFilename?.trim()) {
      expect(link.textContent).toContain(source.sourceFilename.trim());
    }
    expect(link.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${historyItem.runId}?projectId=${project.id}`,
    );
    expect(link.getAttribute('title')).not.toContain('null');
    if (!source.sourceFilename?.trim() && !source.sourceSha256) {
      expect(link.getAttribute('title')).toContain('Исходный файл недоступен');
    }
    const search = screen.getByLabelText('Поиск по аудитам на текущей странице');
    fireEvent.change(search, { target: { value: 'несуществующее имя' } });
    await waitFor(() => expect(screen.queryByRole('link', { name: new RegExp(label) })).toBeNull());
    fireEvent.change(search, { target: { value: label } });
    expect(await screen.findByRole('link', { name: new RegExp(label) })).toBeTruthy();
    fireEvent.change(search, { target: { value: '' } });
    expect(await screen.findByRole('link', { name: new RegExp(label) })).toBeTruthy();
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
    const savedAuditLink = screen.getByRole('link', {
      name: /Проверка push-контента/,
    });
    expect(savedAuditLink.textContent).toContain(
      'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
    );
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
      'Проверок',
      'Время',
      'Время Δ',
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
    const historyStatusLabel = within(historyRow as HTMLElement).getByText('Завершено');
    const historyStatus = historyStatusLabel.closest('[data-table-status-badge="true"]');
    expect(historyStatus).toBeTruthy();
    expect(historyStatus?.getAttribute('data-tone')).toBe('success');
    expect(within(historyRow as HTMLElement).getByText('Готово'))
      .toBeTruthy();
    expect(within(historyRow as HTMLElement).getByRole('link', {
      name: 'Открыть расчёт оценки 91.50',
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
    expect(totalRows?.textContent).toBe('12');
    fireEvent.mouseEnter(totalRows?.parentElement as HTMLElement);
    const rowsTooltip = await screen.findByRole('tooltip', {
      name: /Строки файла/,
    });
    expect(within(rowsTooltip).getByText('Проверено:').nextElementSibling?.textContent)
      .toBe('12');
    expect(within(rowsTooltip).getByText('Всего:').nextElementSibling?.textContent)
      .toBe('12');
    expect(historyRow?.textContent).toContain('1.842K');
    expect(within(historyRow as HTMLElement).getByText('1.200K')).toBeTruthy();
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
    expect(within(historyRow as HTMLElement)
      .getByText('131 мс')).toBeTruthy();
    const speedTrigger = historyRow?.querySelector<HTMLElement>(
      '[data-column-key="llmAverageLatencyMillis"] '
      + '[data-table-cell-tooltip-owner="true"]',
    );
    expect(speedTrigger).toBeTruthy();
    fireEvent.mouseEnter(speedTrigger as HTMLElement);
    const speedTooltip = await screen.findByRole('tooltip', {
      name: /Обработка запроса и ответа/,
    });
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Всреднемнаоднупроверку:131мс');
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Модельужеготова:400мсназапрос·1.000Kток/с');
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Сучётомзапускамодели:450мсназапрос·888,9ток/с');
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Подготовкамоделивсреднем:50мс');
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Самыйдолгийзапускмодели:120мс');
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Созданиеответа:600мс·356,7ток/с');
    expect(speedTooltip.textContent?.replace(/\s/g, ''))
      .toContain('Полныхзамеров:3из3');
    expect(speedTooltip.textContent).not.toContain('Технические данные Ollama');
    expect(speedTooltip.textContent).not.toContain('Prompt eval');
    expect(speedTooltip.textContent).not.toContain('TPS');
    expect(speedTooltip.className).toMatch(/visible/);
    fireEvent.mouseLeave(speedTrigger as HTMLElement);
    expect(within(historyRow as HTMLElement).getByText('$0.001')).toBeTruthy();
    expect(within(historyRow as HTMLElement).getByText('$0.002')).toBeTruthy();
    expect(within(historyRow as HTMLElement).getByText('$0.003')).toBeTruthy();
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
    expect(screen.queryByText('20000000…0099')).toBeNull();
    expect(screen.getByRole('columnheader', { name: 'Файл' })).toBeTruthy();
    expect(screen.queryByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toBeNull();
    expect(screen.getByRole('columnheader', {
      name: 'Проверка',
    })).toBeTruthy();
    expect(screen.queryByRole('columnheader', {
      name: 'ID запуска',
    })).toBeNull();
    const createdAtHeader = screen.getByRole('columnheader', { name: 'Создано' });
    expect(createdAtHeader.getAttribute('aria-sort')).toBe('descending');
    const historyHeaders = screen.getAllByRole('columnheader')
      .map(header => header.textContent?.trim());
    expect(historyHeaders.filter(Boolean)).toEqual([
      'Файл',
      'Проверка',
      'Статус',
      'Итог',
      'Оценка',
      'Строк',
      'Проверок',
      'Время',
      'Время Δ',
      'Токены',
      'Токены · вход',
      'Токены · выход',
      'Цена',
      'Цена · вход',
      'Цена · выход',
      'Создано',
      'Обновлено',
    ]);
    expect(historyHeaders.indexOf('Обновлено'))
      .toBe(historyHeaders.indexOf('Создано') + 1);
    await waitFor(() => {
      const storedSettings = JSON.parse(
        localStorage.getItem('table-settings-push-quality-history') ?? '{}',
      ) as {
        columnOrderRevision?: number;
        columnVisibilityRevision?: number;
      };
      expect(storedSettings.columnOrderRevision).toBe(10);
      expect(storedSettings.columnVisibilityRevision).toBe(1);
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
