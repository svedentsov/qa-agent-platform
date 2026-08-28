import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import {
  PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
  type PushEvaluatorGroupNavigationDetail,
} from './pushQualityEvaluatorGroupNavigation';
import {
  pointAlongScoreHexagon,
  PushScoreGroupHexagon,
  scoreHexagonSectorPoints,
} from './PushScoreGroupHexagon';
import type { PushEvaluatorResultSummaryItem } from './types';

vi.mock('./api', () => ({
  getPushEvaluatorResultsSummary: vi.fn(),
}));

const RUN_ID = 'run-score-groups';
const SECTION_ID = 'push-quality-section-evaluatorResults';

const item = (
  evaluatorCode: string,
  evaluatorName: string,
  familyCode: string,
  averageScore: number | null,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName,
  evaluatorDescription: null,
  familyCode,
  scoreGroupId: 'OVERALL_QUALITY',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: averageScore === null ? 0 : 10,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: averageScore === null ? 10 : 0,
  coveragePercent: averageScore === null ? 0 : 100,
  averageScore,
  inputTokens: 0,
  outputTokens: 0,
  processingDurationMillis: 0,
  usageAvailable: false,
  status: averageScore === null ? 'NOT_CALCULATED' : 'COMPLETED',
});

const renderHexagon = () => {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <div id={SECTION_ID}>Таблица проверок</div>
      <PushScoreGroupHexagon runId={RUN_ID} targetSectionId={SECTION_ID} />
    </QueryClientProvider>,
  );
};

describe('PushScoreGroupHexagon', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('draws one independently filled sector per evaluator UI group', async () => {
    const items = [
      item('STYLE_1', 'Стиль 1', 'STYLE', 100),
      item('STYLE_2', 'Стиль 2', 'STYLE', 90),
      item('EMOJI_1', 'Эмодзи', 'EMOJI', 72.13),
      item('HEALTH_1', 'Здоровье', 'HEALTH', null),
    ];
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: items.length,
      items,
    });

    const view = renderHexagon();

    expect(await screen.findByRole('heading', { name: 'Качество по группам' }))
      .toBeTruthy();
    expect(screen.getByText('6 групп · 4 проверки')).toBeTruthy();
    expect(view.container.querySelectorAll('[data-score-sector="true"]'))
      .toHaveLength(6);
    expect(view.container.querySelector(
      '[data-score-sector="true"][data-group-code="LANGUAGE_STYLE"]',
    )?.getAttribute('data-tone')).toBe('excellent');
    expect(view.container.querySelector(
      '[data-score-sector="true"][data-group-code="PRESENTATION"]',
    )?.getAttribute('data-tone')).toBe('average');
    expect(view.container.querySelector(
      '[data-score-sector="true"][data-group-code="SAFETY_ETHICS"]',
    )?.getAttribute('data-tone')).toBe('empty');
    expect(screen.getByRole('button', {
      name: /^Язык и стиль: средняя оценка 95,0/,
    }))
      .toBeTruthy();
    expect(Array.from(view.container.querySelectorAll(
      '[data-score-label="true"]',
    )).map(element => element.querySelector(
      '[class*="scoreGroupHexagonLabelText"]',
    )?.textContent)).toEqual([
      'Структура',
      'Язык и стиль',
      'Маркетинг',
      'Контекст',
      'Оформление',
      'Этика и риски',
    ]);
    expect(screen.getAllByText('N/A')).toHaveLength(4);

    expect(view.container.querySelectorAll('[data-score-layer="backdrop-base"]'))
      .toHaveLength(1);
    expect(view.container.querySelectorAll('[data-score-layer="backdrop-grid"]'))
      .toHaveLength(4);
    expect(view.container.querySelectorAll('[data-score-layer="backdrop-axis"]'))
      .toHaveLength(6);
    expect(view.container.querySelectorAll('[data-score-layer^="glow-"]'))
      .toHaveLength(0);
    expect(view.container.querySelectorAll('[data-score-layer="foreground-base"]'))
      .toHaveLength(1);
    expect(view.container.querySelectorAll('[data-score-layer="outline"]'))
      .toHaveLength(1);
    expect(view.container.querySelectorAll('[data-score-layer="foreground-grid"]'))
      .toHaveLength(4);
    expect(view.container.querySelectorAll('[data-score-layer="foreground-axis"]'))
      .toHaveLength(6);
    expect(view.container.querySelectorAll('[data-score-label="true"]'))
      .toHaveLength(6);
  });

  it('highlights a family and synchronizes selection with the table filter', async () => {
    const items = [
      item('STYLE_1', 'Стиль', 'STYLE', 96),
      item('EMOJI_1', 'Эмодзи', 'EMOJI', 83),
    ];
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_ID,
      totalRows: 10,
      totalEvaluators: items.length,
      items,
    });
    const scrollIntoView = vi.fn();
    Object.defineProperty(Element.prototype, 'scrollIntoView', {
      configurable: true,
      value: scrollIntoView,
    });
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation((callback) => {
      callback(0);
      return 1;
    });
    window.history.replaceState({}, '', '/ai-agent-testing/push-quality/test');
    const navigationDetails: PushEvaluatorGroupNavigationDetail[] = [];
    const listener = (event: Event) => navigationDetails.push(
      (event as CustomEvent<PushEvaluatorGroupNavigationDetail>).detail,
    );
    window.addEventListener(PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT, listener);

    const view = renderHexagon();
    const styleButton = await screen.findByRole('button', {
      name: /^Язык и стиль: средняя оценка 96,0/,
    });
    const presentationButton = screen.getByRole('button', {
      name: /^Оформление: средняя оценка 83,0/,
    });

    fireEvent.mouseEnter(styleButton);
    expect(view.container.querySelector(
      '[data-score-sector="true"][data-group-code="PRESENTATION"]',
    )?.getAttribute('data-dimmed')).toBe('true');
    expect(presentationButton.getAttribute('data-dimmed')).toBe('true');
    expect(styleButton.getAttribute('data-revealed')).toBe('true');
    fireEvent.mouseLeave(styleButton);

    const styleSector = view.container.querySelector(
      '[data-score-sector="true"][data-group-code="LANGUAGE_STYLE"]',
    );
    expect(styleSector).toBeTruthy();
    fireEvent.mouseEnter(styleSector!);
    expect(styleButton.getAttribute('data-highlighted')).toBe('true');
    expect(presentationButton.getAttribute('data-dimmed')).toBe('true');
    fireEvent.mouseLeave(styleSector!);
    expect(styleButton.getAttribute('data-highlighted')).toBeNull();
    expect(presentationButton.getAttribute('data-dimmed')).toBeNull();

    fireEvent.click(styleButton);
    await waitFor(() => expect(styleButton.getAttribute('aria-pressed')).toBe('true'));
    expect(navigationDetails.at(-1)).toEqual({
      runId: RUN_ID,
      groupCode: 'LANGUAGE_STYLE',
    });
    expect(window.location.hash).toBe(`#${SECTION_ID}`);
    expect(scrollIntoView).toHaveBeenCalledWith({
      behavior: 'smooth',
      block: 'start',
    });

    fireEvent.click(screen.getByRole('button', { name: 'Все группы' }));
    await waitFor(() => expect(styleButton.getAttribute('aria-pressed')).toBe('false'));
    expect(navigationDetails.at(-1)).toEqual({
      runId: RUN_ID,
      groupCode: null,
    });

    fireEvent.click(styleSector!);
    await waitFor(() => expect(styleSector?.getAttribute('aria-pressed')).toBe('true'));
    expect(styleButton.getAttribute('aria-pressed')).toBe('true');
    expect(navigationDetails.at(-1)).toEqual({
      runId: RUN_ID,
      groupCode: 'LANGUAGE_STYLE',
    });
    fireEvent.keyDown(styleSector!, { key: 'Enter' });
    await waitFor(() => expect(styleSector?.getAttribute('aria-pressed')).toBe('false'));
    expect(navigationDetails.at(-1)).toEqual({
      runId: RUN_ID,
      groupCode: null,
    });
    window.removeEventListener(PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT, listener);
  });

  it('uses a pointy-top regular hexagon perimeter', () => {
    expect(pointAlongScoreHexagon(0)).toEqual({ x: 110, y: 7 });
    expect(pointAlongScoreHexagon(1 / 6).x).toBeCloseTo(199.201, 3);
    expect(pointAlongScoreHexagon(1 / 6).y).toBeCloseTo(58.5, 3);
  });

  it('matches the reference two-column sector order', () => {
    const upperLeft = scoreHexagonSectorPoints(0);
    const upperRight = scoreHexagonSectorPoints(1);
    const lowerLeft = scoreHexagonSectorPoints(4);

    expect(upperLeft[0]).toEqual({ x: 110, y: 110 });
    expect(upperLeft[1].x).toBeCloseTo(20.799, 3);
    expect(upperLeft[1].y).toBeCloseTo(58.5, 3);
    expect(upperLeft[2]).toEqual({ x: 110, y: 7 });
    expect(upperRight[1]).toEqual({ x: 110, y: 7 });
    expect(upperRight[2].x).toBeCloseTo(199.201, 3);
    expect(lowerLeft[1]).toEqual({ x: 110, y: 213 });
    expect(lowerLeft[2].x).toBeCloseTo(20.799, 3);
  });
});
