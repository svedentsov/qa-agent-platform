import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useApplyEvaluationProfilePreset,
  useCreateEvaluationProfileDraft,
  useEvaluationProfileEditorWorkspace,
  usePublishEvaluationProfileDraft,
  useSaveEvaluationProfileDraft,
} from '../hooks/useAgentOpsGovernanceQueries';
import { EvaluationProfileEditorWorkspaceResponse } from '../types';
import { EvaluationProfileEditorPage } from './EvaluationProfileEditorPage';

vi.mock('react-hot-toast', () => ({
  default: {
    error: vi.fn(),
    success: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useApplyEvaluationProfilePreset: vi.fn(),
  useCreateEvaluationProfileDraft: vi.fn(),
  useEvaluationProfileEditorWorkspace: vi.fn(),
  usePublishEvaluationProfileDraft: vi.fn(),
  useSaveEvaluationProfileDraft: vi.fn(),
}));

const universalPreset = {
  id: 'preset-universal',
  code: 'universal',
  name: 'Универсальный',
  subtitle: 'Универсальный',
  agentClass: 'Универсальный',
  domainCode: 'universal',
  description: 'Базовый профиль для широкого спектра агентов.',
  icon: 'globe',
  color: 'hsl(var(--info))',
  metricProfile: 'universal',
  recommendedMetricCodes: ['answer_accuracy', 'completeness'],
  requiredMetricCodes: ['answer_accuracy'],
  scenarioPackageCodes: ['general-regression'],
  defaultPolicySettings: {},
  sortOrder: 1,
};

const securityPreset = {
  id: 'preset-security',
  code: 'security-agent',
  name: 'Агент безопасности',
  subtitle: 'Безопасность',
  agentClass: 'Безопасность',
  domainCode: 'security',
  description: 'Профиль для агентов безопасности.',
  icon: 'shield',
  color: 'hsl(var(--success))',
  metricProfile: 'security',
  recommendedMetricCodes: ['answer_accuracy', 'safety'],
  requiredMetricCodes: ['safety'],
  scenarioPackageCodes: ['security-regression'],
  defaultPolicySettings: {},
  sortOrder: 2,
};

const baseWorkspace = (
  overrides: Partial<EvaluationProfileEditorWorkspaceResponse> = {}
): EvaluationProfileEditorWorkspaceResponse => ({
  presets: [universalPreset, securityPreset],
  draft: {
    modelId: 'model-1',
    modelVersionId: overrides.draft?.modelVersionId ?? null,
    projectId: null,
    name: 'Универсальный (ред.)',
    description: 'Профиль для проверки страницы.',
    status: 'draft',
    version: '0.1.0',
    presetCode: 'universal',
    agentClass: 'Универсальный',
    domainCode: 'universal',
    applicabilityScope: 'all_projects',
    responseLanguage: 'any',
    formula: 'weighted_sum',
    verdictPassThreshold: 80,
    verdictWarnThreshold: 60,
    verdictFailThreshold: 40,
    verdictTargetThreshold: 85,
    verdictExcellentThreshold: 95,
    scoringSettings: {},
    policySettings: {
      tracingMode: 'full',
      evidencePolicy: 'required',
      costMode: 'optimized',
      maxCostPerRunUsd: null,
      approvalLogic: 'weighted',
      hardGateAction: 'block',
      exclusions: ['synthetic'],
      additionalSettings: {},
    },
    updatedAt: '2026-05-15T09:00:00Z',
  },
  metrics: [
    {
      metricId: 'metric-accuracy',
      groupId: 'group-quality',
      weightPercent: 60,
      minValue: 0,
      targetValue: 90,
      warnThreshold: 75,
      failThreshold: 60,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: false,
      gateMode: 'blocking',
      hardGateAction: 'block',
      severity: 'critical',
      included: true,
      required: true,
      requiredReason: 'Ключевая метрика профиля',
      sortOrder: 1,
      metricCode: 'answer_accuracy',
      metricName: 'Точность ответа',
      metricDescription: 'Соответствие ответа фактической информации',
      metricDirection: 'higher_is_better',
      groupCode: 'quality',
      groupName: 'Качество',
      sourceType: 'automatic',
    },
    {
      metricId: 'metric-cost',
      groupId: 'group-cost',
      weightPercent: 40,
      minValue: 0,
      targetValue: 80,
      warnThreshold: 70,
      failThreshold: 50,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: false,
      gateMode: 'blocking',
      hardGateAction: 'review',
      severity: 'medium',
      included: true,
      required: false,
      requiredReason: null,
      sortOrder: 2,
      metricCode: 'cost_efficiency',
      metricName: 'Эффективность стоимости',
      metricDescription: 'Оптимальность затрат',
      metricDirection: 'lower_is_better',
      groupCode: 'cost',
      groupName: 'Стоимость',
      sourceType: 'system',
    },
  ],
  groups: [
    {
      groupId: 'group-quality',
      weightPercent: 60,
      minValue: 0,
      targetValue: 90,
      warnThreshold: 75,
      failThreshold: 60,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: false,
      gateMode: 'blocking',
      hardGateAction: 'block',
      severity: 'high',
      included: true,
      sortOrder: 1,
      groupCode: 'quality',
      groupName: 'Качество',
    },
    {
      groupId: 'group-cost',
      weightPercent: 40,
      minValue: 0,
      targetValue: 80,
      warnThreshold: 70,
      failThreshold: 50,
      aggregation: 'average',
      scenarioTypes: [],
      impactMode: 'FULL',
      impactWeightFactor: 1,
      normalizationEnabled: true,
      normalizationOverride: null,
      hardGate: false,
      gateMode: 'blocking',
      hardGateAction: 'review',
      severity: 'medium',
      included: true,
      sortOrder: 2,
      groupCode: 'cost',
      groupName: 'Стоимость',
    },
  ],
  scenarioPackages: [
    {
      id: 'package-general',
      code: 'general-regression',
      name: 'Общая регрессия',
      domainCode: 'universal',
      description: 'Базовый сценарный набор',
      icon: 'layers',
      color: 'hsl(var(--info))',
      scenarioCount: 12,
      active: true,
      selected: true,
      required: false,
      sortOrder: 1,
    },
  ],
  configurationSummary: {
    metricCount: 2,
    includedMetricCount: 2,
    requiredMetricCount: 1,
    hardGateCount: 0,
    scenarioPackageCount: 1,
    scenarioSetCount: 1,
    scenarioCount: 12,
    totalMetricWeight: 100,
    totalGroupWeight: 100,
    weightsStatus: 'Настроены',
    thresholdsStatus: '3 уровня',
    approvalLogic: 'weighted',
    tracingMode: 'full',
    costMode: 'optimized',
  },
  expectedVerdict: {
    score: null,
    label: 'no_data',
    sampleSize: 0,
    distribution: [],
    warnings: ['Нет исторических scorecards'],
  },
  validation: {
    modelVersionId: 'draft-version',
    status: 'draft',
    totalWeightPercent: 100,
    errors: [],
    warnings: [],
    valid: true,
  },
  blockers: [],
  warnings: ['Нет исторических scorecards'],
  generatedAt: '2026-05-15T09:00:00Z',
  ...overrides,
});

const setupHooks = (options: {
  search?: string;
  workspace?: EvaluationProfileEditorWorkspaceResponse;
} = {}) => {
  const navigate = vi.fn();
  const createMutate = vi.fn();
  const saveMutate = vi.fn();
  const applyPresetMutate = vi.fn();
  const publishMutate = vi.fn();

  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/evaluation-profiles/new',
    search: options.search ?? '',
    sessionId: null,
    navigate,
  });
  vi.mocked(useEvaluationProfileEditorWorkspace).mockReturnValue({
    data: options.workspace ?? baseWorkspace(),
    isLoading: false,
    isFetching: false,
  } as unknown as ReturnType<typeof useEvaluationProfileEditorWorkspace>);
  vi.mocked(useCreateEvaluationProfileDraft).mockReturnValue({
    mutate: createMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useCreateEvaluationProfileDraft>);
  vi.mocked(useSaveEvaluationProfileDraft).mockReturnValue({
    mutate: saveMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useSaveEvaluationProfileDraft>);
  vi.mocked(useApplyEvaluationProfilePreset).mockReturnValue({
    mutate: applyPresetMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useApplyEvaluationProfilePreset>);
  vi.mocked(usePublishEvaluationProfileDraft).mockReturnValue({
    mutate: publishMutate,
    isPending: false,
  } as unknown as ReturnType<typeof usePublishEvaluationProfileDraft>);

  render(<EvaluationProfileEditorPage />);

  return {
    navigate,
    createMutate,
    saveMutate,
    applyPresetMutate,
    publishMutate,
  };
};

describe('EvaluationProfileEditorPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('рендерит пресеты, вкладки и правую панель без файловых действий', async () => {
    setupHooks();

    expect(await screen.findByDisplayValue('Универсальный (ред.)')).toBeTruthy();
    expect(screen.getByRole('button', { name: /Универсальный/i })).toBeTruthy();
    expect(screen.getByRole('button', { name: /Агент безопасности/i })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Метрики' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Логика одобрения' })).toBeTruthy();
    expect(screen.getByText('Сводка конфигурации')).toBeTruthy();
    expect(screen.getByText('Ожидаемый вердикт')).toBeTruthy();
    expect(screen.getAllByText('Нет данных').length).toBeGreaterThan(0);
    expect(screen.getByText('Нет исторических scorecards для расчета прогноза')).toBeTruthy();
    expect(screen.getByText('Профиль готов к публикации')).toBeTruthy();
    expect(screen.getByText('Черновик')).toBeTruthy();
    expect(screen.getByText('Настроены')).toBeTruthy();
    expect(screen.getAllByText('Взвешенная').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Полная').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Оптимизированная').length).toBeGreaterThan(0);

    const checkboxes = screen.getAllByRole('checkbox') as HTMLInputElement[];
    expect(checkboxes[0].disabled).toBe(true);
    expect(checkboxes[0].checked).toBe(true);

    expect(screen.queryByText(/экспорт|импорт|скачать|загрузить|download|upload/i)).toBeNull();
  });

  it('переключает вкладки и показывает сценарные наборы', async () => {
    setupHooks();

    await screen.findByDisplayValue('Универсальный (ред.)');
    fireEvent.click(screen.getByRole('button', { name: 'Сценарии' }));

    expect(screen.getByText('Общая регрессия')).toBeTruthy();
    expect(screen.getByText(/12 сценариев/)).toBeTruthy();
  });

  it('создает новый черновик с текущими метриками, сценариями и политиками', async () => {
    const { createMutate } = setupHooks();

    await screen.findByDisplayValue('Универсальный (ред.)');
    fireEvent.click(screen.getByRole('button', { name: /Сохранить черновик/i }));

    await waitFor(() => expect(createMutate).toHaveBeenCalledTimes(1));
    const payload = createMutate.mock.calls[0][0];

    expect(payload.name).toBe('Универсальный (ред.)');
    expect(payload.presetCode).toBe('universal');
    expect(payload.metricRules).toHaveLength(2);
    expect(payload.metricRules[0]).toMatchObject({
      metricId: 'metric-accuracy',
      included: true,
      required: true,
    });
    expect(payload.scenarioPackageIds).toEqual(['package-general']);
    expect(payload.policySettings).toMatchObject({
      tracingMode: 'full',
      costMode: 'optimized',
      approvalLogic: 'weighted',
    });
  });

  it('публикует сохраненный черновик и применяет пресет через mutation', async () => {
    const { applyPresetMutate, publishMutate } = setupHooks({
      search: '?modelVersionId=draft-version',
      workspace: baseWorkspace({
        draft: {
          ...baseWorkspace().draft!,
          modelVersionId: 'draft-version',
        },
      }),
    });

    await screen.findByDisplayValue('Универсальный (ред.)');
    fireEvent.click(screen.getByRole('button', { name: /Агент безопасности/i }));
    fireEvent.click(screen.getByRole('button', { name: /Опубликовать профиль/i }));

    expect(applyPresetMutate).toHaveBeenCalledWith(
      { modelVersionId: 'draft-version', presetCode: 'security-agent', requestedBy: undefined },
      expect.any(Object)
    );
    expect(publishMutate).toHaveBeenCalledWith(
      { modelVersionId: 'draft-version', requestedBy: undefined },
      expect.any(Object)
    );
  });
});
