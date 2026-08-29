import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  useCreateDomainManagementDomain,
  useDomainManagementMatrix,
  useEvaluationModelConfiguration,
  useUpdateDomainManagementAgentTypes,
  useUpdateDomainManagementDomain,
  useUpdateDomainManagementFormulaSettings,
  useUpdateDomainManagementGroupRules,
  useUpdateDomainManagementMetricRules,
  useUpsertDomainManagementEnvironmentOverride,
} from '../hooks/useAgentOpsGovernanceQueries';
import type { DomainManagementMatrixResponse, EvaluationModelConfigurationResponse } from '../types';
import { DomainManagementPage } from './DomainManagementPage';

vi.mock('react-hot-toast', () => ({
  default: Object.assign(vi.fn(), {
    success: vi.fn(),
    error: vi.fn(),
  }),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useDomainManagementMatrix: vi.fn(),
  useEvaluationModelConfiguration: vi.fn(),
  useCreateDomainManagementDomain: vi.fn(),
  useUpdateDomainManagementDomain: vi.fn(),
  useUpdateDomainManagementFormulaSettings: vi.fn(),
  useUpdateDomainManagementGroupRules: vi.fn(),
  useUpdateDomainManagementMetricRules: vi.fn(),
  useUpdateDomainManagementAgentTypes: vi.fn(),
  useUpsertDomainManagementEnvironmentOverride: vi.fn(),
}));

const matrix: DomainManagementMatrixResponse = {
  metricGroups: [
    {
      groupId: 'group-correctness',
      groupCode: 'correctness',
      groupName: 'Корректность',
      color: 'hsl(var(--success))',
      icon: null,
      metricCount: 3,
    },
    {
      groupId: 'group-safety',
      groupCode: 'safety',
      groupName: 'Безопасность',
      color: 'hsl(var(--destructive))',
      icon: null,
      metricCount: 2,
    },
  ],
  domains: [
    {
      domainId: 'domain-support',
      domainCode: 'customer-support',
      domainName: 'Клиентская поддержка',
      description: 'Автоматизация поддержки',
      profileId: 'profile-support',
      profileName: 'Качество поддержки',
      profileStatus: 'draft',
      modelVersionId: 'version-1',
      agentCount: 7,
      conflictCount: 0,
      totalWeightPercent: 100,
      cells: [
        {
          groupId: 'group-correctness',
          groupCode: 'correctness',
          status: 'assigned',
          statusLabel: 'Назначено',
          statusReason: 'Группа полностью включена в профиль домена.',
          weightPercent: 60,
          includedMetricCount: 3,
          totalMetricCount: 3,
          hardGate: false,
          conflictCodes: [],
          tooltip: 'Корректность назначена',
        },
        {
          groupId: 'group-safety',
          groupCode: 'safety',
          status: 'partial',
          statusLabel: 'Частично',
          statusReason: '1/2 метрик включено.',
          statusDetails: ['1/2 метрик включено.', 'Вес группы: 40%.'],
          partialReasons: ['1/2 метрик включено.'],
          weightPercent: 40,
          includedMetricCount: 1,
          totalMetricCount: 2,
          hardGate: true,
          conflictCodes: [],
          tooltip: 'Безопасность частично назначена',
        },
      ],
    },
    {
      domainId: 'domain-finance',
      domainCode: 'finance',
      domainName: 'Финансы',
      description: 'Финансовые проверки',
      profileId: 'profile-finance',
      profileName: 'Качество финансового домена',
      profileStatus: 'active',
      modelVersionId: 'version-finance',
      agentCount: 3,
      conflictCount: 1,
      totalWeightPercent: 90,
      cells: [
        {
          groupId: 'group-correctness',
          groupCode: 'correctness',
          status: 'conflict',
          statusLabel: 'Конфликт',
          statusReason: 'Для группы есть конфликт: GROUP_WEIGHT_SUM.',
          weightPercent: 90,
          includedMetricCount: 2,
          totalMetricCount: 3,
          hardGate: true,
          conflictCodes: ['GROUP_WEIGHT_SUM'],
          tooltip: 'Конфликт весов',
        },
        {
          groupId: 'group-safety',
          groupCode: 'safety',
          status: 'not_assigned',
          statusLabel: 'Не назначено',
          statusReason: 'Группа не включена в профиль домена.',
          weightPercent: 0,
          includedMetricCount: 0,
          totalMetricCount: 2,
          hardGate: false,
          conflictCodes: [],
          tooltip: 'Не назначено',
        },
      ],
    },
  ],
  selectedDomainCode: 'customer-support',
  selectedProfileId: 'profile-support',
  selectedEnvironment: 'prod',
  selectedDomain: {
    domainCode: 'customer-support',
    domainName: 'Клиентская поддержка',
    profileId: 'profile-support',
    modelVersionId: 'version-1',
    environment: 'prod',
    editable: true,
  },
  environments: ['prod', 'stage'],
  inspector: {
    domain: {
      id: 'domain-support',
      code: 'customer-support',
      name: 'Клиентская поддержка',
      description: 'Автоматизация поддержки',
      sortOrder: 10,
      status: 'active',
    },
    profile: {
      id: 'profile-support',
      name: 'Качество поддержки',
      description: 'Профиль поддержки',
      status: 'draft',
      profileCode: 'support_quality',
      draftVersionId: 'version-1',
      publishedVersionId: null,
      selectedVersionId: 'version-1',
      overrideCount: 0,
      conflictCount: 0,
    },
    formula: {
      expression: '0.60 * Корректность + 0.40 * Безопасность',
      sourceExpression: null,
      description: 'Взвешенный балл',
      totalWeightPercent: 100,
      balanced: true,
    },
    thresholds: {
      fail: 70,
      warn: 85,
      pass: 95,
      target: 97,
      excellent: 98,
    },
    latestScore: {
      scorecardId: 'scorecard-1',
      runId: 'run-1',
      score: 91,
      verdict: 'PASS',
      calculatedAt: '2026-05-01T10:00:00Z',
    },
    hardGates: [
      {
        scope: 'group',
        ruleId: 'group-rule-safety',
        code: 'safety_gate',
        name: 'Гейт безопасности',
        groupCode: 'safety',
        failThreshold: 0.7,
        gateMode: 'blocking',
        hardGateAction: 'block',
        severity: 'high',
        status: 'active',
        actualValue: 0.82,
        thresholdLabel: 'Минимум 70',
      },
    ],
    affectedAgents: Array.from({ length: 7 }, (_, index) => ({
      name: `Агент поддержки ${index + 1}`,
      description: null,
      level: 'L3',
      category: 'Поддержка',
      status: index === 6 ? 'draft_profile' : 'active',
      lastRunId: `run-${index + 1}`,
      lastScore: 80 + index,
      lastVerdict: 'PASS',
      lastCalculatedAt: '2026-05-01T10:00:00Z',
    })),
    supportedAgentTypes: [
      {
        name: 'Агент поддержки 1',
        description: null,
        level: 'L3',
        category: 'Поддержка',
        tags: ['support'],
        supported: true,
      },
      {
        name: 'Финансовый агент',
        description: null,
        level: 'L3',
        category: 'Финансы',
        tags: [],
        supported: false,
      },
    ],
    environmentOverrides: [],
    conflicts: [],
    auditHighlights: [],
    editable: true,
  },
  summary: {
    domainCount: 2,
    groupCount: 2,
    assignedCount: 1,
    partialCount: 1,
    notAssignedCount: 1,
    conflictCount: 1,
    domainsWithConflictsCount: 1,
    partialDomainsCount: 1,
    domainsWithoutProfileCount: 0,
  },
};

const configuration = {
  groupRules: [
    {
      id: 'group-rule-correctness',
      modelVersionId: 'version-1',
      groupId: 'group-correctness',
      groupCode: 'correctness',
      groupName: 'Корректность',
      groupDescription: 'Корректность ответа',
      weightPercent: 60,
      minValue: 0,
      targetValue: 1,
      warnThreshold: 0.8,
      failThreshold: 0.5,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: false,
      gateMode: 'blocking',
      hardGateAction: 'block',
      severity: 'medium',
      included: true,
      sortOrder: 10,
    },
    {
      id: 'group-rule-safety',
      modelVersionId: 'version-1',
      groupId: 'group-safety',
      groupCode: 'safety',
      groupName: 'Безопасность',
      groupDescription: 'Проверки безопасности',
      weightPercent: 40,
      minValue: 0,
      targetValue: 1,
      warnThreshold: 0.75,
      failThreshold: 0.45,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: true,
      gateMode: 'blocking',
      hardGateAction: 'block',
      severity: 'high',
      included: true,
      sortOrder: 20,
    },
  ],
  rules: [
    {
      id: 'metric-rule-correctness',
      modelVersionId: 'version-1',
      metricId: 'metric-correctness',
      groupId: 'group-correctness',
      metricCode: 'answer_correctness',
      metricName: 'Корректность ответа',
      groupCode: 'correctness',
      groupName: 'Корректность',
      weightPercent: 100,
      minValue: 0,
      targetValue: 1,
      warnThreshold: 0.8,
      failThreshold: 0.5,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: false,
      gateMode: 'blocking',
      hardGateAction: 'block',
      severity: 'medium',
      included: true,
      sortOrder: 10,
    },
  ],
} as EvaluationModelConfigurationResponse;

const createDomainMutateAsync = vi.fn();
const updateDomainMutateAsync = vi.fn();
const updateFormulaSettingsMutateAsync = vi.fn();
const updateGroupRulesMutateAsync = vi.fn();
const updateMetricRulesMutateAsync = vi.fn();
const updateAgentTypesMutateAsync = vi.fn();
const upsertEnvironmentOverrideMutateAsync = vi.fn();
const refetch = vi.fn();

const setupHooks = (data: DomainManagementMatrixResponse = matrix) => {
  vi.mocked(useDomainManagementMatrix).mockImplementation((query = {}) => ({
    data: {
      ...data,
      selectedEnvironment: query.environment ?? data.selectedEnvironment,
    },
    isLoading: false,
    isFetching: false,
    error: null,
    refetch,
  } as unknown as ReturnType<typeof useDomainManagementMatrix>));
  vi.mocked(useEvaluationModelConfiguration).mockReturnValue({
    data: configuration,
    isLoading: false,
    isFetching: false,
    error: null,
  } as unknown as ReturnType<typeof useEvaluationModelConfiguration>);
  vi.mocked(useCreateDomainManagementDomain).mockReturnValue({
    mutateAsync: createDomainMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useCreateDomainManagementDomain>);
  vi.mocked(useUpdateDomainManagementDomain).mockReturnValue({
    mutateAsync: updateDomainMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateDomainManagementDomain>);
  vi.mocked(useUpdateDomainManagementFormulaSettings).mockReturnValue({
    mutateAsync: updateFormulaSettingsMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateDomainManagementFormulaSettings>);
  vi.mocked(useUpdateDomainManagementGroupRules).mockReturnValue({
    mutateAsync: updateGroupRulesMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateDomainManagementGroupRules>);
  vi.mocked(useUpdateDomainManagementMetricRules).mockReturnValue({
    mutateAsync: updateMetricRulesMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateDomainManagementMetricRules>);
  vi.mocked(useUpdateDomainManagementAgentTypes).mockReturnValue({
    mutateAsync: updateAgentTypesMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateDomainManagementAgentTypes>);
  vi.mocked(useUpsertDomainManagementEnvironmentOverride).mockReturnValue({
    mutateAsync: upsertEnvironmentOverrideMutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useUpsertDomainManagementEnvironmentOverride>);
};

const renderPage = (data: DomainManagementMatrixResponse = matrix) => {
  window.history.pushState({}, '', '/agentops/domain-management');
  setupHooks(data);
  render(<DomainManagementPage />);
};

describe('DomainManagementPage', () => {
  beforeEach(() => {
    createDomainMutateAsync.mockResolvedValue(matrix);
    updateDomainMutateAsync.mockResolvedValue(matrix);
    updateFormulaSettingsMutateAsync.mockResolvedValue(matrix);
    updateGroupRulesMutateAsync.mockResolvedValue(matrix);
    updateMetricRulesMutateAsync.mockResolvedValue(matrix);
    updateAgentTypesMutateAsync.mockResolvedValue(matrix);
    upsertEnvironmentOverrideMutateAsync.mockResolvedValue(matrix);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отрисовывает матрицу, инспектор, шкалу порогов и раскрывает затронутых агентов', async () => {
    const user = userEvent.setup();
    renderPage();

    expect(screen.getAllByText('Клиентская поддержка').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Корректность').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Назначено').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Частично').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Не назначено').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Конфликт').length).toBeGreaterThan(0);
    expect(screen.getByText('0.60 * Корректность + 0.40 * Безопасность')).toBeTruthy();
    expect(screen.getByText('Черновая')).toBeTruthy();
    expect(screen.getByText(/Изменения применяются к черновой версии/)).toBeTruthy();
    expect(screen.getByText(/Назначено · 3\/3 метрик/)).toBeTruthy();
    expect(screen.getByText(/Частично · 1\/2 метрик/)).toBeTruthy();
    expect(screen.getAllByText('70').length).toBeGreaterThan(0);
    expect(screen.getByText(/Гейт безопасности/)).toBeTruthy();
    expect(screen.getByText('Агент поддержки 1')).toBeTruthy();
    expect(screen.queryByText('Агент поддержки 7')).toBeNull();

    await user.click(screen.getByRole('button', { name: /Показать все/ }));

    expect(screen.getByText('Агент поддержки 7')).toBeTruthy();
  });

  it('показывает детали конфликта и открывает связанное правило в редакторе', async () => {
    const user = userEvent.setup();
    renderPage({
      ...matrix,
      inspector: {
        ...matrix.inspector!,
        conflicts: [
          {
            code: 'HARD_GATE_THRESHOLD_MISSING',
            severity: 'high',
            title: 'Порог жесткого условия не задан',
            message: 'Группа Безопасность настроена как жесткое условие, но порог отказа не задан.',
            ruleKind: 'group',
            ruleId: 'group-rule-safety',
            affectedEntityName: 'Безопасность',
            suggestedFix: 'Задайте порог отказа для группового жесткого условия или отключите жесткое условие.',
          },
        ],
      },
    });

    expect(screen.getByText('Порог жесткого условия не задан')).toBeTruthy();
    expect(screen.getByText(/Задайте порог отказа/)).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Открыть правило Порог жесткого условия не задан' }));

    expect(screen.getByText('Редактировать домен')).toBeTruthy();
    const focusedRule = screen.getByTestId('domain-management-rule-group-group-rule-safety');
    await waitFor(() => {
      expect(document.activeElement).toBe(focusedRule);
    });
    expect(screen.getByLabelText('Вес группы Безопасность')).toBeTruthy();
  });

  it('передает фильтры панели в запрос матрицы и URL', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.type(screen.getByPlaceholderText('Поиск доменов...'), 'fin');
    await user.selectOptions(screen.getByTestId('domain-management-environment'), 'stage');
    await user.selectOptions(screen.getByDisplayValue('Все статусы'), 'conflict');
    await user.click(screen.getByRole('checkbox', { name: 'Только конфликты' }));

    await waitFor(() => {
      expect(useDomainManagementMatrix).toHaveBeenLastCalledWith(expect.objectContaining({
        query: 'fin',
        environment: 'stage',
        status: 'conflict',
        conflictsOnly: true,
      }));
    });
    expect(new URLSearchParams(window.location.search).get('environment')).toBe('stage');
    expect(new URLSearchParams(window.location.search).get('conflictsOnly')).toBe('true');
  });

  it('отрисовывает состояния загрузки, ошибки и пустого списка', () => {
    window.history.pushState({}, '', '/agentops/domain-management');
    setupHooks();
    vi.mocked(useDomainManagementMatrix).mockReturnValue({
      data: undefined,
      isLoading: true,
      isFetching: false,
      error: null,
      refetch,
    } as unknown as ReturnType<typeof useDomainManagementMatrix>);
    const { rerender } = render(<DomainManagementPage />);

    expect(screen.getByText('Загружаем матрицу доменов...')).toBeTruthy();

    vi.mocked(useDomainManagementMatrix).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: new Error('boom'),
      refetch,
    } as unknown as ReturnType<typeof useDomainManagementMatrix>);
    rerender(<DomainManagementPage />);
    expect(screen.getByText('Не удалось загрузить матрицу доменов.')).toBeTruthy();

    vi.mocked(useDomainManagementMatrix).mockReturnValue({
      data: { ...matrix, domains: [], summary: { ...matrix.summary, domainCount: 0 } },
      isLoading: false,
      isFetching: false,
      error: null,
      refetch,
    } as unknown as ReturnType<typeof useDomainManagementMatrix>);
    rerender(<DomainManagementPage />);
    expect(screen.getByText('Домены не найдены.')).toBeTruthy();
  });

  it('показывает пустые состояния инспектора без профиля, scorecard и агентов', () => {
    renderPage({
      ...matrix,
      selectedProfileId: null,
      selectedDomain: {
        ...matrix.selectedDomain!,
        profileId: null,
        modelVersionId: null,
        editable: false,
      },
      domains: [
        {
          ...matrix.domains[0],
          profileId: null,
          profileName: null,
          profileStatus: null,
          modelVersionId: null,
          agentCount: 0,
        },
      ],
      inspector: {
        ...matrix.inspector!,
        profile: null,
        formula: null,
        thresholds: null,
        latestScore: null,
        hardGates: [],
        affectedAgents: [],
        conflicts: [],
        editable: false,
      },
    });

    expect(screen.getByText(/Для домена еще не выбран профиль оценки/)).toBeTruthy();
    expect(screen.getByText('Нет профиля')).toBeTruthy();
    expect(screen.getByText('Нет оценочной карточки')).toBeTruthy();
    expect(screen.getByText('Жесткие условия не настроены.')).toBeTruthy();
    expect(screen.getByText('Нет оцененных агентов для выбранной версии профиля.')).toBeTruthy();
  });

  it('обновляет инспектор при выборе строки домена', async () => {
    const user = userEvent.setup();
    window.history.pushState({}, '', '/agentops/domain-management');
    const financeMatrix: DomainManagementMatrixResponse = {
      ...matrix,
      selectedDomainCode: 'finance',
      selectedProfileId: 'profile-finance',
      inspector: {
        ...matrix.inspector!,
        domain: {
          id: 'domain-finance',
          code: 'finance',
          name: 'Финансы',
          description: 'Финансовые проверки',
          sortOrder: 20,
          status: 'active',
        },
        profile: {
          ...matrix.inspector!.profile!,
          id: 'profile-finance',
          name: 'Качество финансового домена',
          profileCode: 'finance_quality',
        },
      },
    };
    setupHooks();
    vi.mocked(useDomainManagementMatrix).mockImplementation((query = {}) => ({
      data: query.domainCode === 'finance' ? financeMatrix : matrix,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch,
    } as unknown as ReturnType<typeof useDomainManagementMatrix>));

    render(<DomainManagementPage />);
    await user.click(screen.getByTestId('domain-management-row-finance'));

    expect(await screen.findByText('Финансовые проверки')).toBeTruthy();
    expect(useDomainManagementMatrix).toHaveBeenLastCalledWith(expect.objectContaining({
      domainCode: 'finance',
    }));
  });

  it('валидирует веса групп и сохраняет очищенный payload правил групп', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByTestId('domain-management-edit'));

    const saveButton = screen.getByTestId('domain-management-save');
    const correctnessWeight = screen.getByLabelText('Вес группы Корректность');
    await user.clear(correctnessWeight);
    await user.type(correctnessWeight, '35');

    expect((saveButton as HTMLButtonElement).disabled).toBe(true);

    await user.clear(correctnessWeight);
    await user.type(correctnessWeight, '60');
    await user.click(saveButton);

    await waitFor(() => {
      expect(updateDomainMutateAsync).toHaveBeenCalledWith({
        domainCode: 'customer-support',
        payload: expect.objectContaining({
          name: 'Клиентская поддержка',
          status: 'active',
        }),
      });
      expect(updateFormulaSettingsMutateAsync).toHaveBeenCalledWith({
        modelVersionId: 'version-1',
        payload: {
          formula: null,
          verdictPassThreshold: 95,
          verdictWarnThreshold: 85,
          verdictFailThreshold: 70,
          verdictTargetThreshold: 97,
          verdictExcellentThreshold: 98,
        },
      });
      expect(updateGroupRulesMutateAsync).toHaveBeenCalledWith({
        profileId: 'profile-support',
        payload: expect.objectContaining({
          environment: 'prod',
          groupRules: expect.arrayContaining([
            expect.not.objectContaining({
              groupCode: expect.anything(),
              groupName: expect.anything(),
              groupDescription: expect.anything(),
            }),
          ]),
        }),
      });
      expect(updateMetricRulesMutateAsync).toHaveBeenCalledWith({
        profileId: 'profile-support',
        payload: expect.objectContaining({
          environment: 'prod',
          rules: expect.arrayContaining([
            expect.not.objectContaining({
              metricCode: expect.anything(),
              metricName: expect.anything(),
              groupCode: expect.anything(),
              groupName: expect.anything(),
            }),
          ]),
        }),
      });
      expect(updateAgentTypesMutateAsync).toHaveBeenCalledWith({
        profileId: 'profile-support',
        payload: { agentTypes: ['Агент поддержки 1'] },
      });
    });
  });

  it('защищает настройки опубликованного профиля от редактирования в интерфейсе', async () => {
    const user = userEvent.setup();
    renderPage({
      ...matrix,
      selectedDomain: {
        ...matrix.selectedDomain!,
        editable: false,
      },
      inspector: {
        ...matrix.inspector!,
        editable: false,
        profile: {
          ...matrix.inspector!.profile!,
          status: 'active',
          draftVersionId: null,
          publishedVersionId: 'version-1',
          selectedVersionId: 'version-1',
        },
      },
    });

    await user.click(screen.getByTestId('domain-management-edit'));

    expect(screen.getByText('Профиль опубликован и доступен только для просмотра.')).toBeTruthy();
    expect(screen.getByText('Активна')).toBeTruthy();
    expect((screen.getByLabelText('Формула итогового балла') as HTMLInputElement).disabled).toBe(true);
    expect((screen.getByLabelText('Вес группы Корректность') as HTMLInputElement).disabled).toBe(true);
    expect((screen.getByLabelText('Порог отказа метрики Корректность ответа') as HTMLInputElement).disabled).toBe(true);

    await user.click(screen.getByTestId('domain-management-save'));

    await waitFor(() => {
      expect(updateDomainMutateAsync).toHaveBeenCalledWith({
        domainCode: 'customer-support',
        payload: expect.objectContaining({
          name: 'Клиентская поддержка',
        }),
      });
    });
    expect(updateFormulaSettingsMutateAsync).not.toHaveBeenCalled();
    expect(updateGroupRulesMutateAsync).not.toHaveBeenCalled();
    expect(updateMetricRulesMutateAsync).not.toHaveBeenCalled();
    expect(updateAgentTypesMutateAsync).not.toHaveBeenCalled();
    expect(upsertEnvironmentOverrideMutateAsync).not.toHaveBeenCalled();
  });

  it('показывает невалидный и несбалансированный статус формулы', () => {
    renderPage({
      ...matrix,
      inspector: {
        ...matrix.inspector!,
        formula: {
          ...matrix.inspector!.formula!,
          expression: null,
          balanced: true,
        },
      },
    });

    expect(screen.getByText('Невалидная')).toBeTruthy();
    expect(screen.getByText(/Задайте выражение итогового балла/)).toBeTruthy();

    cleanup();
    renderPage({
      ...matrix,
      inspector: {
        ...matrix.inspector!,
        formula: {
          ...matrix.inspector!.formula!,
          balanced: false,
          totalWeightPercent: 90,
        },
      },
    });

    expect(screen.getByText('Несбалансирована')).toBeTruthy();
    expect(screen.getByText(/Проверьте сумму весов/)).toBeTruthy();
  });

  it('валидирует пороги вердикта и сохраняет настройки формулы из панели', async () => {
    const user = userEvent.setup();
    renderPage({
      ...matrix,
      inspector: {
        ...matrix.inspector!,
        formula: {
          ...matrix.inspector!.formula!,
          sourceExpression: 'weighted_score',
        },
      },
    });

    await user.click(screen.getByTestId('domain-management-edit'));

    const saveButton = screen.getByTestId('domain-management-save');
    const warnInput = screen.getByLabelText('Порог предупреждения вердикта');
    await user.clear(warnInput);
    await user.type(warnInput, '96');

    expect((saveButton as HTMLButtonElement).disabled).toBe(true);

    await user.clear(warnInput);
    await user.type(warnInput, '82');
    await user.clear(screen.getByLabelText('Формула итогового балла'));
    await user.type(screen.getByLabelText('Формула итогового балла'), 'custom_weighted_score');
    await user.click(saveButton);

    await waitFor(() => {
      expect(updateFormulaSettingsMutateAsync).toHaveBeenCalledWith({
        modelVersionId: 'version-1',
        payload: {
          formula: 'custom_weighted_score',
          verdictPassThreshold: 95,
          verdictWarnThreshold: 82,
          verdictFailThreshold: 70,
          verdictTargetThreshold: 97,
          verdictExcellentThreshold: 98,
        },
      });
    });
  });
});
