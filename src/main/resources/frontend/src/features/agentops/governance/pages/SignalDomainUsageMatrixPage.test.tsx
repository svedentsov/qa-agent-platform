import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../../../state/useUserStore';
import { useSignalDomainUsageMatrix, useUpdateSignalDomainUsageCell } from '../hooks/useAgentOpsGovernanceQueries';
import { SignalDomainUsageMatrixResponse } from '../types';
import { SignalDomainUsageMatrixPage } from './SignalDomainUsageMatrixPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useSignalDomainUsageMatrix: vi.fn(),
  useUpdateSignalDomainUsageCell: vi.fn(),
}));

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

const matrixResponse: SignalDomainUsageMatrixResponse = {
  summary: {
    totalSignals: 2,
    totalDomains: 2,
    requiredCells: 1,
    optionalCells: 1,
    hardGateCells: 1,
    inheritedCells: 1,
    overriddenCells: 1,
    notUsedCells: 0,
    inconsistencyCount: 1,
    updatedAt: '2026-05-09T10:00:00Z',
  },
  filters: {
    signalTypes: ['raw', 'derived'],
    statuses: ['REQUIRED', 'OPTIONAL', 'HARD_GATE_SOURCE', 'OVERRIDDEN'],
    sources: ['judge', 'event'],
    domains: ['security', 'quality'],
  },
  domains: [
    {
      code: 'security',
      name: 'Безопасность',
      description: 'Проверки безопасности',
      parentDomainCode: null,
      sortOrder: 10,
      active: true,
    },
    {
      code: 'quality',
      name: 'Качество',
      description: 'Проверки качества',
      parentDomainCode: 'security',
      sortOrder: 20,
      active: true,
    },
  ],
  rows: [
    {
      signalId: 'signal-policy',
      signalCode: 'policy_violation_flag',
      displayName: 'Флаг нарушения политики',
      category: 'safety',
      signalType: 'raw',
      source: 'judge',
      required: true,
      metricCodes: ['policy_risk'],
      cells: [
        {
          signalCode: 'policy_violation_flag',
          domainCode: 'security',
          usageStatus: 'HARD_GATE_SOURCE',
          computedStatus: 'HARD_GATE_SOURCE',
          explicitStatus: null,
          inherited: false,
          overridden: false,
          hardGate: true,
          editable: true,
          overrideReason: null,
          changedBy: null,
          updatedAt: null,
          metricCodes: ['policy_risk'],
          inconsistencyCodes: ['missing_override_reason'],
        },
        {
          signalCode: 'policy_violation_flag',
          domainCode: 'quality',
          usageStatus: 'INHERITED',
          computedStatus: 'REQUIRED',
          explicitStatus: null,
          inherited: true,
          overridden: false,
          hardGate: false,
          editable: true,
          overrideReason: null,
          changedBy: null,
          updatedAt: null,
          metricCodes: ['policy_risk'],
          inconsistencyCodes: [],
        },
      ],
    },
    {
      signalId: 'signal-groundedness',
      signalCode: 'answer_groundedness_score',
      displayName: 'Обоснованность ответа',
      category: 'quality',
      signalType: 'derived',
      source: 'event',
      required: false,
      metricCodes: ['groundedness'],
      cells: [
        {
          signalCode: 'answer_groundedness_score',
          domainCode: 'security',
          usageStatus: 'OVERRIDDEN',
          computedStatus: 'OPTIONAL',
          explicitStatus: 'OVERRIDDEN',
          inherited: false,
          overridden: true,
          hardGate: false,
          editable: true,
          overrideReason: 'Временное исключение домена',
          changedBy: 'qa-lead',
          updatedAt: '2026-05-09T09:00:00Z',
          metricCodes: ['groundedness'],
          inconsistencyCodes: [],
        },
        {
          signalCode: 'answer_groundedness_score',
          domainCode: 'quality',
          usageStatus: 'OPTIONAL',
          computedStatus: 'OPTIONAL',
          explicitStatus: null,
          inherited: false,
          overridden: false,
          hardGate: false,
          editable: true,
          overrideReason: null,
          changedBy: null,
          updatedAt: null,
          metricCodes: ['groundedness'],
          inconsistencyCodes: [],
        },
      ],
    },
  ],
  selectedDomain: {
    domain: {
      code: 'security',
      name: 'Безопасность',
      description: 'Проверки безопасности',
      parentDomainCode: null,
      sortOrder: 10,
      active: true,
    },
    evaluationModel: 'Продуктовый шлюз качества',
    hardGateSignals: 1,
    parentDomainCode: null,
    overrideCount: 1,
    criticalSignals: [
      {
        signalCode: 'policy_violation_flag',
        displayName: 'Флаг нарушения политики',
        usageStatus: 'HARD_GATE_SOURCE',
        metricCodes: ['policy_risk'],
      },
    ],
    inconsistencies: [
      {
        code: 'missing_override_reason',
        severity: 'critical',
        domainCode: 'security',
        signalCode: 'policy_violation_flag',
        title: 'Не указана причина переопределения',
        recommendation: 'Укажите управленческую причину',
      },
    ],
  },
};

const mockMatrixPage = (
  data: SignalDomainUsageMatrixResponse | undefined = matrixResponse,
  overrides: Partial<ReturnType<typeof useSignalDomainUsageMatrix>> = {},
  mutate = vi.fn()
) => {
  vi.mocked(useSignalDomainUsageMatrix).mockReturnValue({
    data,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
    ...overrides,
  } as unknown as ReturnType<typeof useSignalDomainUsageMatrix>);
  vi.mocked(useUpdateSignalDomainUsageCell).mockReturnValue({
    mutate,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateSignalDomainUsageCell>);
  return { mutate };
};

describe('Страница матрицы использования сигналов по доменам', () => {
  beforeEach(() => useUserStore.setState({
    user: DEFAULT_USER_PROFILE,
    status: 'authenticated',
    isAuthenticated: true,
  }));

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает матрицу, KPI, панель домена, критические сигналы и несоответствия', () => {
    mockMatrixPage();

    render(<SignalDomainUsageMatrixPage />);

    expect(screen.getByRole('heading', { name: 'Использование сигналов по доменам' })).toBeTruthy();
    expect(screen.getAllByText('Флаг нарушения политики').length).toBeGreaterThan(0);
    expect(screen.getByText('Обоснованность ответа')).toBeTruthy();
    expect(screen.getByText('Продуктовый шлюз качества')).toBeTruthy();
    expect(screen.getByText('Не указана причина переопределения')).toBeTruthy();
    expect(screen.getAllByText('Источник жесткого шлюза').length).toBeGreaterThan(0);
    expect(screen.getByText('Унаследован')).toBeTruthy();
    expect(screen.getAllByText('Переопределен').length).toBeGreaterThan(0);
  });

  it('обновляет запрос матрицы при изменении фильтров', async () => {
    const user = userEvent.setup();
    mockMatrixPage();

    render(<SignalDomainUsageMatrixPage />);

    await user.type(screen.getByPlaceholderText('policy_violation_flag'), 'policy');
    await user.selectOptions(screen.getByLabelText('Тип сигнала'), 'raw');
    await user.selectOptions(screen.getByLabelText('Статус'), 'HARD_GATE_SOURCE');
    await user.selectOptions(screen.getByLabelText('Источник'), 'judge');
    await user.selectOptions(screen.getByLabelText('Домен'), 'quality');
    await user.click(screen.getByLabelText('Только различия'));

    await waitFor(() => {
      expect(vi.mocked(useSignalDomainUsageMatrix).mock.calls.at(-1)?.[0]).toEqual({
        query: 'policy',
        signalType: 'raw',
        status: 'HARD_GATE_SOURCE',
        source: 'judge',
        domain: 'quality',
        differencesOnly: true,
      });
    });
  });

  it('открывает редактор ячейки и отправляет переопределение', async () => {
    const user = userEvent.setup();
    const mutate = vi.fn();
    mockMatrixPage(matrixResponse, {}, mutate);

    render(<SignalDomainUsageMatrixPage />);

    await user.click(screen.getByRole('button', { name: /Обоснованность ответа, Безопасность: Переопределен, переопределение/ }));
    await user.selectOptions(screen.getAllByLabelText('Статус').at(-1) as HTMLElement, 'REQUIRED');
    await user.clear(screen.getByLabelText('Причина переопределения'));
    await user.type(screen.getByLabelText('Причина переопределения'), 'Повышено до релизного шлюза');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    expect(mutate).toHaveBeenCalledWith(
      {
        signalCode: 'answer_groundedness_score',
        domainCode: 'security',
        usageStatus: 'REQUIRED',
        changedBy: expect.any(String),
        overrideReason: 'Повышено до релизного шлюза',
      },
      expect.objectContaining({
        onSuccess: expect.any(Function),
        onError: expect.any(Function),
      })
    );
  });

  it('отображает явные состояния загрузки, пустого результата и ошибки', () => {
    mockMatrixPage(undefined, { isLoading: true });
    const { rerender } = render(<SignalDomainUsageMatrixPage />);
    expect(screen.getByText('Загрузка матрицы...')).toBeTruthy();

    mockMatrixPage({ ...matrixResponse, rows: [], selectedDomain: null });
    rerender(<SignalDomainUsageMatrixPage />);
    expect(screen.getByText('По выбранным фильтрам данных нет')).toBeTruthy();

    mockMatrixPage(undefined, { error: new Error('Сеть недоступна') });
    rerender(<SignalDomainUsageMatrixPage />);
    expect(screen.getByText('Не удалось загрузить матрицу: Сеть недоступна')).toBeTruthy();
  });
});
