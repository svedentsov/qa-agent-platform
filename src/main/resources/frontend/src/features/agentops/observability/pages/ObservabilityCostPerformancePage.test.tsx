import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ObservabilityPresetDto } from '../types';
import { ObservabilityCostPerformancePage } from './ObservabilityCostPerformancePage';

const {
  getPresetsMock,
  createPresetMock,
  updatePresetMock,
  deletePresetMock,
  exportMock,
  setPeriodPresetMock,
  setCustomStartDateMock,
  setCustomEndDateMock,
  setCompareModeMock,
  setGranularityMock,
  setProjectIdMock,
  setAgentGroupMock,
  setModelMock,
  refetchMock,
  toastSuccessMock,
  toastErrorMock,
} = vi.hoisted(() => ({
  getPresetsMock: vi.fn(),
  createPresetMock: vi.fn(),
  updatePresetMock: vi.fn(),
  deletePresetMock: vi.fn(),
  exportMock: vi.fn(),
  setPeriodPresetMock: vi.fn(),
  setCustomStartDateMock: vi.fn(),
  setCustomEndDateMock: vi.fn(),
  setCompareModeMock: vi.fn(),
  setGranularityMock: vi.fn(),
  setProjectIdMock: vi.fn(),
  setAgentGroupMock: vi.fn(),
  setModelMock: vi.fn(),
  refetchMock: vi.fn(),
  toastSuccessMock: vi.fn(),
  toastErrorMock: vi.fn(),
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/agentops/observability',
    search: '',
    navigate: vi.fn(),
  }),
}));

vi.mock('../hooks/useObservabilityDashboard', () => ({
  useObservabilityDashboard: () => ({
    data: null,
    isLoading: false,
    isError: false,
    error: null,
    refetch: refetchMock,
    isFetching: false,
  }),
}));

vi.mock('../hooks/useObservabilityFilters', async () => {
  const actual = await vi.importActual<typeof import('../hooks/useObservabilityFilters')>(
    '../hooks/useObservabilityFilters'
  );
  return {
    ...actual,
    useObservabilityFilters: () => ({
      state: {
        periodPreset: 'last7d',
        customStartDate: '',
        customEndDate: '',
        compareMode: 'prevPeriod',
        granularity: 'day',
        projectId: '',
        agentGroup: '',
        model: '',
      },
      query: {
        start: '2026-04-16T00:00:00.000Z',
        end: '2026-04-23T00:00:00.000Z',
        compareStart: '2026-04-09T00:00:00.000Z',
        compareEnd: '2026-04-16T00:00:00.000Z',
        granularity: 'day',
      },
      setPeriodPreset: setPeriodPresetMock,
      setCustomStartDate: setCustomStartDateMock,
      setCustomEndDate: setCustomEndDateMock,
      setCompareMode: setCompareModeMock,
      setGranularity: setGranularityMock,
      setProjectId: setProjectIdMock,
      setAgentGroup: setAgentGroupMock,
      setModel: setModelMock,
    }),
  };
});

vi.mock('../api/observabilityApi', () => ({
  observabilityApi: {
    getCostPerformanceDashboard: vi.fn(),
    exportCostPerformance: exportMock,
    getPresets: getPresetsMock,
    createPreset: createPresetMock,
    updatePreset: updatePresetMock,
    deletePreset: deletePresetMock,
  },
}));

vi.mock('../templates/ObservabilityDashboardTemplate', () => ({
  ObservabilityDashboardTemplate: (props: {
    presets: ObservabilityPresetDto[];
    onSavePreset: () => void;
    onPresetChange: (presetId: string) => void;
    onDeletePreset: () => void;
    onMoveLayoutWidget: (widgetKey: 'kpi' | 'trends' | 'groupsModels' | 'runs', direction: 'up' | 'down') => void;
    onToggleLayoutWidget: (widgetKey: 'kpi' | 'trends' | 'groupsModels' | 'runs') => void;
    onToggleSidebar: () => void;
  }) => (
    <div>
      <div data-testid="preset-count">{props.presets.length}</div>
      <button type="button" onClick={props.onSavePreset}>
        save-preset
      </button>
      <button type="button" onClick={() => props.onPresetChange('p1')}>
        apply-preset
      </button>
      <button type="button" onClick={props.onDeletePreset}>
        delete-preset
      </button>
      <button type="button" onClick={() => props.onMoveLayoutWidget('kpi', 'down')}>
        move-kpi-down
      </button>
      <button type="button" onClick={() => props.onToggleLayoutWidget('runs')}>
        toggle-runs
      </button>
      <button type="button" onClick={props.onToggleSidebar}>
        toggle-sidebar
      </button>
    </div>
  ),
}));

vi.mock('react-hot-toast', () => ({
  default: {
    success: toastSuccessMock,
    error: toastErrorMock,
  },
}));

describe('ObservabilityCostPerformancePage presets flow', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  afterEach(() => {
    cleanup();
  });

  it('supports save -> apply -> delete preset flow', async () => {
    const user = userEvent.setup();
    const preset: ObservabilityPresetDto = {
      id: 'p1',
      name: 'Team preset',
        filterConfig: {
          periodPreset: 'last30d',
          customStartDate: '2026-04-01',
          customEndDate: '2026-04-23',
          compareMode: 'none',
          granularity: 'week',
      },
      layoutConfig: {
        mainSectionOrder: ['kpi', 'trends', 'groupsModels', 'runs'],
        hiddenSections: [],
        showSidebar: true,
      },
      isDefault: false,
      createdAt: '2026-04-23T00:00:00.000Z',
      updatedAt: '2026-04-23T00:00:00.000Z',
    };

    getPresetsMock
      .mockResolvedValueOnce([preset])
      .mockResolvedValueOnce([preset])
      .mockResolvedValueOnce([]);
    createPresetMock.mockResolvedValue(preset);
    deletePresetMock.mockResolvedValue(undefined);
    vi.spyOn(window, 'prompt').mockReturnValue('Team preset');

    render(<ObservabilityCostPerformancePage />);

    await waitFor(() => expect(getPresetsMock).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(screen.getByTestId('preset-count').textContent).toBe('1'));

    await user.click(screen.getByRole('button', { name: 'save-preset' }));
    await waitFor(() => expect(createPresetMock).toHaveBeenCalledTimes(1));
    expect(createPresetMock).toHaveBeenCalledWith(
      expect.objectContaining({
        name: 'Team preset',
        filterConfig: {
          periodPreset: 'last7d',
          customStartDate: '',
          customEndDate: '',
          compareMode: 'prevPeriod',
          granularity: 'day',
          projectId: '',
          agentGroup: '',
          model: '',
        },
      })
    );

    await user.click(screen.getByRole('button', { name: 'apply-preset' }));
    expect(setPeriodPresetMock).toHaveBeenCalledWith('last30d');
    expect(setCustomStartDateMock).toHaveBeenCalledWith('2026-04-01');
    expect(setCustomEndDateMock).toHaveBeenCalledWith('2026-04-23');
    expect(setCompareModeMock).toHaveBeenCalledWith('none');
    expect(setGranularityMock).toHaveBeenCalledWith('week');
    expect(setProjectIdMock).toHaveBeenCalledWith('');
    expect(setAgentGroupMock).toHaveBeenCalledWith('');
    expect(setModelMock).toHaveBeenCalledWith('');

    await user.click(screen.getByRole('button', { name: 'delete-preset' }));
    await waitFor(() => expect(deletePresetMock).toHaveBeenCalledWith('p1'));
  });

  it('persists layout constructor changes in saved preset payload', async () => {
    const user = userEvent.setup();
    const savedPreset: ObservabilityPresetDto = {
      id: 'p2',
      name: 'Layout preset',
        filterConfig: {
          periodPreset: 'last7d',
          customStartDate: '',
          customEndDate: '',
          compareMode: 'prevPeriod',
          granularity: 'day',
      },
      layoutConfig: {
        mainSectionOrder: ['trends', 'kpi', 'groupsModels', 'runs'],
        hiddenSections: ['runs'],
        showSidebar: false,
      },
      isDefault: false,
      createdAt: '2026-04-23T00:00:00.000Z',
      updatedAt: '2026-04-23T00:00:00.000Z',
    };

    getPresetsMock.mockResolvedValueOnce([]).mockResolvedValueOnce([savedPreset]);
    createPresetMock.mockResolvedValue(savedPreset);
    vi.spyOn(window, 'prompt').mockReturnValue('Layout preset');

    render(<ObservabilityCostPerformancePage />);
    await waitFor(() => expect(getPresetsMock).toHaveBeenCalledTimes(1));

    await user.click(screen.getByRole('button', { name: 'move-kpi-down' }));
    await user.click(screen.getByRole('button', { name: 'toggle-runs' }));
    await user.click(screen.getByRole('button', { name: 'toggle-sidebar' }));
    await user.click(screen.getByRole('button', { name: 'save-preset' }));

    await waitFor(() => expect(createPresetMock).toHaveBeenCalledTimes(1));
    expect(createPresetMock).toHaveBeenCalledWith(
      expect.objectContaining({
        name: 'Layout preset',
        layoutConfig: {
          mainSectionOrder: ['trends', 'kpi', 'groupsModels', 'runs'],
          hiddenSections: ['runs'],
          showSidebar: false,
        },
      })
    );
  });
});
