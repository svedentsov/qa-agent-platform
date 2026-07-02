import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

describe('API редактора профиля оценки AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает пресеты и создает черновик через endpoints редактора профиля', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: [
        {
          code: 'universal',
          name: 'Универсальный',
        },
      ],
    });
    vi.mocked(api.post).mockResolvedValue({ data: { draft: { modelVersionId: 'v2' } } });

    await expect(agentOpsGovernanceApi.getEvaluationProfilePresets()).resolves.toEqual([
      {
        code: 'universal',
        name: 'Универсальный',
      },
    ]);
    await agentOpsGovernanceApi.createEvaluationProfileDraft({
      name: 'Новый профиль',
      updatedBy: '  qa-admin  ',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/evaluation-profile-editor/presets');
    expect(api.post).toHaveBeenCalledWith('/agentops/evaluation-profile-editor/drafts', {
      name: 'Новый профиль',
      updatedBy: 'qa-admin',
    });
  });

  it('загружает рабочую область через агрегированный endpoint', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        presets: [],
        metrics: [],
        groups: [],
        scenarioPackages: [],
        configurationSummary: {},
        blockers: [],
        warnings: [],
        generatedAt: '2026-05-15T12:00:00Z',
      },
    });

    await agentOpsGovernanceApi.getEvaluationProfileEditorWorkspace({
      modelVersionId: '96000000-0000-0000-0000-000000000010',
      presetCode: 'universal',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/evaluation-profile-editor/workspace', {
      params: {
        modelVersionId: '96000000-0000-0000-0000-000000000010',
        presetCode: 'universal',
      },
    });
  });

  it('сохраняет черновик и публикует профиль без файловых операций', async () => {
    vi.mocked(api.put).mockResolvedValue({ data: { draft: { modelVersionId: 'v1' } } });
    vi.mocked(api.post).mockResolvedValue({ data: { draft: { modelVersionId: 'v1' } } });

    await agentOpsGovernanceApi.saveEvaluationProfileDraft('v1', {
      name: 'Универсальный',
      presetCode: 'universal',
      metricRules: [],
      groupRules: [],
      scenarioPackageIds: [],
      updatedBy: 'qa-admin',
    });
    await agentOpsGovernanceApi.publishEvaluationProfileDraft('v1', 'qa-admin');

    expect(api.put).toHaveBeenCalledWith('/agentops/evaluation-profile-editor/drafts/v1', {
      name: 'Универсальный',
      presetCode: 'universal',
      metricRules: [],
      groupRules: [],
      scenarioPackageIds: [],
      updatedBy: 'qa-admin',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/evaluation-profile-editor/drafts/v1/publish?requestedBy=qa-admin');
    expect(JSON.stringify(vi.mocked(api.put).mock.calls)).not.toMatch(/export|import|download|upload/i);
    expect(JSON.stringify(vi.mocked(api.post).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });

  it('применяет пресет через отдельный endpoint редактора профиля', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { draft: { presetCode: 'security-agent' } } });

    await agentOpsGovernanceApi.applyEvaluationProfilePreset('v1', 'security-agent', 'qa-admin');

    expect(api.post).toHaveBeenCalledWith(
      '/agentops/evaluation-profile-editor/drafts/v1/apply-preset?presetCode=security-agent&requestedBy=qa-admin'
    );
  });
});
