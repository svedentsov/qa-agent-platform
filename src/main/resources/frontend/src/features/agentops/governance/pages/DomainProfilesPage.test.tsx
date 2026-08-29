import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  useCreateDomainProfile,
  useDomainProfilesWorkspace,
  useUpdateDomainProfileAgentTypes,
  useUpsertDomainProfileEnvironmentOverride,
} from '../hooks/useAgentOpsGovernanceQueries';
import type { DomainProfilesWorkspaceResponse } from '../types';
import { DomainProfilesPage } from './DomainProfilesPage';

const promptActionMock = vi.hoisted(() => vi.fn());

vi.mock('@/components/confirmation/confirmAction', () => ({
  promptAction: promptActionMock,
}));

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useDomainProfilesWorkspace: vi.fn(),
  useCreateDomainProfile: vi.fn(),
  useUpdateDomainProfileAgentTypes: vi.fn(),
  useUpsertDomainProfileEnvironmentOverride: vi.fn(),
}));

const workspace: DomainProfilesWorkspaceResponse = {
  domains: [
    {
      id: 'domain-rag',
      code: 'rag',
      name: 'RAG',
      description: 'Retrieval augmented generation',
      parentCode: null,
      sortOrder: 10,
      profileCount: 1,
      conflictCount: 0,
    },
  ],
  profiles: [
    {
      id: 'profile-rag',
      name: 'RAG Quality',
      description: 'Quality profile',
      status: 'active',
      profileCode: 'rag_quality',
      domainCode: 'rag',
      inheritsFromModelId: null,
      inheritsFromName: null,
      baseProfile: true,
      starred: true,
      overrideCount: 1,
      conflictCount: 0,
      draftVersionId: 'version-1',
      publishedVersionId: 'version-1',
      selectedVersionId: 'version-1',
      supportedAgentTypes: ['rag-test-data-generator'],
      createdAt: '2026-05-01T10:00:00Z',
      updatedAt: '2026-05-10T10:00:00Z',
    },
  ],
  environments: ['Prod', 'Stage'],
  selectedProfileId: 'profile-rag',
  selectedDomainCode: 'rag',
  selectedEnvironment: 'Prod',
  matrix: {
    modelVersionId: 'version-1',
    version: '1.0',
    status: 'active',
    totals: {
      includedGroupWeight: 60,
      includedMetricWeight: 20,
      groupCount: 1,
      metricCount: 1,
      overriddenCount: 1,
      conflictCount: 0,
    },
    conflicts: [],
    groups: [
      {
        origin: 'inherited',
        overridden: false,
        conflict: false,
        environmentOverride: null,
        rule: {
          id: 'group-rule-quality',
          modelVersionId: 'version-1',
          groupId: 'group-quality',
          groupCode: 'quality',
          groupName: 'Качество ответа',
          groupDescription: null,
          groupColor: 'hsl(var(--info))',
          groupIcon: null,
          weightPercent: 60,
          minValue: 0,
          targetValue: 0.85,
          warnThreshold: 0.7,
          failThreshold: 0.6,
          aggregation: 'weighted_average',
          scenarioTypes: ['RAG'],
          impactMode: 'score',
          impactWeightFactor: 1,
          normalizationEnabled: true,
          normalizationOverride: null,
          hardGate: false,
          gateMode: null,
          hardGateAction: null,
          severity: 'medium',
          included: true,
          sortOrder: 10,
        },
        metrics: [
          {
            origin: 'overridden',
            overridden: true,
            conflict: false,
            domainMismatch: false,
            catalogDomains: [{ code: 'rag', name: 'RAG' }],
            escalationTarget: 'Data Steward',
            escalationPolicy: 'quality',
            escalationSlaMinutes: 120,
            environmentOverride: {
              id: 'override-accuracy-prod',
              environment: 'Prod',
              weightPercent: 20,
              warnThreshold: 0.9,
              failThreshold: 0.65,
              hardGate: true,
              gateMode: 'any_fail',
              hardGateAction: 'block',
              severity: 'high',
              escalationTarget: 'Data Steward',
              escalationPolicy: 'quality',
              escalationSlaMinutes: 60,
              updatedBy: 'alex',
              updatedAt: '2026-05-10T10:00:00Z',
            },
            rule: {
              id: 'rule-accuracy',
              modelVersionId: 'version-1',
              metricId: 'metric-accuracy',
              metricCode: 'accuracy',
              metricName: 'Точность',
              metricDescription: 'Accuracy',
              metricUnit: 'ratio',
              metricDirection: 'higher_is_better',
              groupId: 'group-quality',
              groupCode: 'quality',
              groupName: 'Качество ответа',
              groupColor: 'hsl(var(--info))',
              groupIcon: null,
              weightPercent: 20,
              minValue: 0,
              targetValue: 0.85,
              warnThreshold: 0.8,
              failThreshold: 0.6,
              aggregation: 'average',
              scenarioTypes: ['accuracy'],
              impactMode: 'score',
              impactWeightFactor: 1,
              normalizationEnabled: true,
              normalizationOverride: null,
              hardGate: true,
              gateMode: 'any_fail',
              hardGateAction: 'block',
              severity: 'high',
              included: true,
              sortOrder: 10,
              defaultAggregation: 'average',
              sourceType: 'evaluation',
              normalization: 'min_max',
            },
          },
        ],
      },
    ],
  },
  inspector: {
    profile: null,
    conflicts: [],
    environmentOverrides: [],
    auditHighlights: [],
    supportedAgentTypes: [
      {
        name: 'rag-test-data-generator',
        description: 'RAG data generator',
        level: 'L3',
        category: 'RAG',
        tags: ['rag'],
        supported: true,
      },
      {
        name: 'incident-commander',
        description: 'Incident commander',
        level: 'L4',
        category: 'Ops',
        tags: ['incident'],
        supported: false,
      },
    ],
  },
  preview: {
    profile: 'RAG Quality',
    environment: 'Prod',
    hardGatesLogic: 'ANY_FAIL',
  },
};

const createMutate = vi.fn();
const updateAgentTypesMutate = vi.fn();
const upsertOverrideMutate = vi.fn();
const refetch = vi.fn();

const setupHooks = (data: DomainProfilesWorkspaceResponse = workspace) => {
  vi.mocked(useDomainProfilesWorkspace).mockImplementation((query = {}) => ({
    data: {
      ...data,
      selectedEnvironment: query.environment ?? data.selectedEnvironment,
    },
    isLoading: false,
    isFetching: false,
    error: null,
    refetch,
  } as unknown as ReturnType<typeof useDomainProfilesWorkspace>));
  vi.mocked(useCreateDomainProfile).mockReturnValue({
    mutate: createMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useCreateDomainProfile>);
  vi.mocked(useUpdateDomainProfileAgentTypes).mockReturnValue({
    mutate: updateAgentTypesMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateDomainProfileAgentTypes>);
  vi.mocked(useUpsertDomainProfileEnvironmentOverride).mockReturnValue({
    mutate: upsertOverrideMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useUpsertDomainProfileEnvironmentOverride>);
};

const renderPage = (data: DomainProfilesWorkspaceResponse = workspace) => {
  window.history.pushState({}, '', '/agentops/domains-profiles?domain=rag&profile=profile-rag&environment=Prod');
  setupHooks(data);
  render(<DomainProfilesPage />);
};

describe('DomainProfilesPage', () => {
  afterEach(() => {
    cleanup();
    window.localStorage.removeItem('agentops.domainProfiles.visibleColumns');
    promptActionMock.mockReset();
    vi.clearAllMocks();
    vi.restoreAllMocks();
  });

  it('renders workspace data and updates the selected environment query', async () => {
    const user = userEvent.setup();
    renderPage();

    expect(screen.getByRole('heading', { name: 'Домены и профили' })).toBeTruthy();
    expect(screen.getAllByText('RAG Quality').length).toBeGreaterThan(0);
    expect(screen.getByText('Качество ответа')).toBeTruthy();
    expect(screen.getByText('Точность')).toBeTruthy();
    expect(screen.getByText('rag-test-data-generator')).toBeTruthy();
    expect(screen.getByText(/ANY_FAIL/)).toBeTruthy();

    await user.selectOptions(screen.getByLabelText('Среда'), 'Stage');

    await waitFor(() => {
      expect(useDomainProfilesWorkspace).toHaveBeenLastCalledWith(expect.objectContaining({ environment: 'Stage' }));
    });
    expect(new URLSearchParams(window.location.search).get('environment')).toBe('Stage');
  });

  it('creates a profile inherited from the selected profile', async () => {
    const user = userEvent.setup();
    promptActionMock.mockResolvedValue('RAG Quality Copy');
    renderPage();

    await user.click(screen.getByRole('button', { name: /Создать профиль/ }));

    expect(createMutate).toHaveBeenCalledWith(
      {
        name: 'RAG Quality Copy',
        domainCode: 'rag',
        inheritsFromModelId: 'profile-rag',
        supportedAgentTypes: ['rag-test-data-generator'],
      },
      expect.objectContaining({
        onSuccess: expect.any(Function),
        onError: expect.any(Function),
      })
    );
  });

  it('updates supported agent types and environment metric override', async () => {
    const user = userEvent.setup();
    promptActionMock.mockResolvedValue('0.91');
    renderPage();

    await user.click(screen.getByRole('button', { name: /incident-commander/ }));
    await user.click(screen.getByTitle('Переопределить для среды'));

    expect(updateAgentTypesMutate).toHaveBeenCalledWith(
      {
        modelId: 'profile-rag',
        payload: {
          agentTypes: ['rag-test-data-generator', 'incident-commander'],
        },
      },
      expect.objectContaining({
        onSuccess: expect.any(Function),
        onError: expect.any(Function),
      })
    );
    expect(upsertOverrideMutate).toHaveBeenCalledWith(
      {
        modelVersionId: 'version-1',
        payload: expect.objectContaining({
          ruleId: 'rule-accuracy',
          ruleKind: 'metric',
          environment: 'Prod',
          warnThreshold: 0.91,
          failThreshold: 0.65,
        }),
      },
      expect.objectContaining({
        onSuccess: expect.any(Function),
        onError: expect.any(Function),
      })
    );
  });

  it('toggles matrix columns and restores defaults from settings popover', async () => {
    const user = userEvent.setup();
    renderPage();

    expect(screen.getByRole('columnheader', { name: 'Сценарии' })).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Настроить столбцы' }));
    const scenariosToggle = screen.getByRole('checkbox', { name: 'Сценарии' }) as HTMLInputElement;
    expect(scenariosToggle.checked).toBe(true);

    await user.click(scenariosToggle);

    expect(screen.queryByRole('columnheader', { name: 'Сценарии' })).toBeNull();
    expect(window.localStorage.getItem('agentops.domainProfiles.visibleColumns')).toContain('"scenarios":false');

    await user.click(screen.getByRole('button', { name: 'Сбросить столбцы' }));

    expect(screen.getByRole('columnheader', { name: 'Сценарии' })).toBeTruthy();
  });

  it('renders metric catalog domain mismatch in the matrix and conflict inspector', () => {
    const mismatchWorkspace: DomainProfilesWorkspaceResponse = {
      ...workspace,
      matrix: {
        ...workspace.matrix,
        totals: {
          ...workspace.matrix.totals,
          conflictCount: 1,
        },
        conflicts: [
          {
            code: 'METRIC_DOMAIN_MISMATCH',
            severity: 'medium',
            message: 'Метрика accuracy включена в профиль домена rag, но в каталоге метрик не отмечена для этого домена: домены каталога — Безопасность.',
            ruleKind: 'metric',
            ruleId: 'rule-accuracy',
          },
        ],
        groups: workspace.matrix.groups.map((group) => ({
          ...group,
          metrics: group.metrics.map((metric) => ({
            ...metric,
            conflict: true,
            domainMismatch: true,
            catalogDomains: [{ code: 'security', name: 'Безопасность' }],
          })),
        })),
      },
    };

    renderPage(mismatchWorkspace);

    expect(screen.getByText('Домены каталога: Безопасность')).toBeTruthy();
    expect(screen.getByText('Не отмечена для домена RAG')).toBeTruthy();
    expect(screen.getByText('METRIC_DOMAIN_MISMATCH')).toBeTruthy();
  });
});
