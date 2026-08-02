import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as pushApi from './api';
import { PushOperationalDashboardPage } from './PushOperationalDashboardPage';
import { renderPushQualityTest } from './pushQualityTestHarness';
import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
} from './types';

vi.mock('./api', () => ({
  getPushOperationalDashboard: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
}));

const projectId = '10000000-0000-0000-0000-000000000001';

const groups = (): PushOperationalGroup[] => {
  const populated: PushOperationalGroup = {
    groupKey: 'THROUGHPUT',
    label: 'Throughput',
    status: 'PARTIAL',
    observations: [{
      groupKey: 'THROUGHPUT',
      metricKey: 'runs_per_day',
      label: 'Runs per day',
      kind: 'TIME_SERIES',
      status: 'NOT_AVAILABLE',
      unit: 'runs',
      value: null,
      numerator: null,
      denominator: null,
      bucketStart: '2026-07-30T12:00:00Z',
      category: null,
      reasonCode: 'NO_SAMPLES',
    }],
  };
  return [
    populated,
    ...Array.from({ length: 10 }, (_, index): PushOperationalGroup => ({
      groupKey: `group-${index + 2}`,
      label: `Group ${index + 2}`,
      status: 'EMPTY',
      observations: [],
    })),
  ];
};

const dashboardResponse = (
  overrides: Partial<PushOperationalDashboardResponse> = {},
): PushOperationalDashboardResponse => ({
  schemaVersion: 'push-project-operational-dashboard-v2',
  operationalCatalogVersion: 'push-ops-metrics-v1',
  rollupVersion: 'push-project-operational-rollup-v2',
  readModelVersion: 'push-project-operational-snapshot-v2',
  projectId,
  from: '2026-07-23T12:00:00Z',
  to: '2026-07-30T12:00:00Z',
  asOf: '2026-07-30T12:00:01Z',
  generatedAt: '2026-07-30T12:00:01Z',
  registeredGroupCount: 11,
  presentedGroupCount: 11,
  groups: groups(),
  ...overrides,
});

const renderPage = () => renderPushQualityTest(
  <PushOperationalDashboardPage />,
);

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date('2026-07-30T12:00:00.000Z'));
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/operations?projectId=${
      encodeURIComponent(projectId)
    }&windowDays=7`,
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([{
    id: projectId,
    name: 'Push project',
    status: 'ACTIVE',
    createdBy: 'test',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    totalTestCases: 0,
    activeTestCases: 0,
    draftTestCases: 0,
  }]);
  vi.mocked(pushApi.getPushOperationalDashboard)
    .mockResolvedValue(dashboardResponse());
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.clearAllMocks();
});

describe('PushOperationalDashboardPage', () => {
  it('renders complete group coverage and explicit N/A table fallback', async () => {
    renderPage();

    expect(screen.queryByRole('combobox', { name: 'Проект' })).toBeNull();
    expect(await screen.findByText('11/11')).toBeTruthy();
    fireEvent.click(screen.getByText('Подробные данные · 1'));
    expect(screen.getByRole('table', {
      name: 'Пропускная способность: временной ряд runs_per_day',
    })).toBeTruthy();
    expect(screen.getByText('За выбранный период нет наблюдений')).toBeTruthy();
    expect(screen.queryByText('NO_SAMPLES')).toBeNull();
    expect(screen.getAllByText(
      'В выбранном периоде нет сохранённых наблюдений.',
    )).toHaveLength(10);
  });

  it('binds a validated window to the URL and advances time on refresh', async () => {
    renderPage();

    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenCalledWith(
      projectId,
      '2026-07-23T12:00:00.000Z',
      '2026-07-30T12:00:00.000Z',
    ));

    vi.setSystemTime(new Date('2026-07-30T13:00:00.000Z'));
    fireEvent.click(screen.getByRole('button', {
      name: 'Обновить сводку',
    }));

    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenLastCalledWith(
      projectId,
      '2026-07-23T13:00:00.000Z',
      '2026-07-30T13:00:00.000Z',
    ));

    fireEvent.change(screen.getByRole('combobox', { name: 'Окно' }), {
      target: { value: '90' },
    });

    await waitFor(() => expect(window.location.search).toContain(
      'windowDays=90',
    ));
    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenLastCalledWith(
      projectId,
      '2026-05-01T13:00:00.000Z',
      '2026-07-30T13:00:00.000Z',
    ));
  });

  it('keeps exact-window data when an in-place refresh loses connection', async () => {
    renderPage();

    expect(await screen.findByText('11/11')).toBeTruthy();
    expect(screen.getByText('За выбранный период нет наблюдений')).toBeTruthy();

    vi.mocked(pushApi.getPushOperationalDashboard).mockRejectedValueOnce(
      new TypeError('Failed to fetch'),
    );
    fireEvent.click(screen.getByRole('button', {
      name: 'Обновить сводку',
    }));

    expect(await screen.findByText(
      /Связь с сервером прервана/,
    )).toBeTruthy();
    expect(screen.getByText('11/11')).toBeTruthy();
    expect(screen.getByText('За выбранный период нет наблюдений')).toBeTruthy();
  });

  it('does not present a 7-day dashboard under a pending 90-day window', async () => {
    let resolveNinety!: (value: PushOperationalDashboardResponse) => void;
    const ninety = new Promise<PushOperationalDashboardResponse>((resolve) => {
      resolveNinety = resolve;
    });
    vi.mocked(pushApi.getPushOperationalDashboard)
      .mockResolvedValueOnce(dashboardResponse())
      .mockReturnValueOnce(ninety);

    renderPage();
    expect(await screen.findByText('11/11')).toBeTruthy();

    fireEvent.change(screen.getByRole('combobox', { name: 'Окно' }), {
      target: { value: '90' },
    });

    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenLastCalledWith(
      projectId,
      '2026-05-01T12:00:00.000Z',
      '2026-07-30T12:00:00.000Z',
    ));
    expect(screen.queryByText('11/11')).toBeNull();
    expect(screen.getByText('Загрузка операционной сводки')).toBeTruthy();

    resolveNinety(dashboardResponse({
      from: '2026-05-01T12:00:00Z',
    }));
    expect(await screen.findByText('11/11')).toBeTruthy();
  });

  it('shows a retryable error without old data for a failed new window', async () => {
    vi.mocked(pushApi.getPushOperationalDashboard)
      .mockResolvedValueOnce(dashboardResponse())
      .mockRejectedValueOnce(new TypeError('Failed to fetch'));

    renderPage();
    expect(await screen.findByText('11/11')).toBeTruthy();

    fireEvent.change(screen.getByRole('combobox', { name: 'Окно' }), {
      target: { value: '90' },
    });

    expect(await screen.findByText(/Запрошенный период:/)).toBeTruthy();
    expect(screen.queryByText('11/11')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку',
    })).toBeTruthy();
  });
});
