import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as goldenApi from './pushGoldenProgramApi';
import type { PushQualityGoldenDatasetV1 } from './pushEvaluatorQualityApiContract.generated';
import { PushGoldenAiDatasetRegistryAction } from './PushGoldenAiDatasetRegistryAction';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushGoldenProgramApi', () => ({
  configureAiOperatedPushGoldenDataset: vi.fn(),
}));

const prepare = vi.fn().mockResolvedValue({
  idempotencyKey: 'golden-ai-authority-test-key-0001',
});
const complete = vi.fn();

vi.mock('./useIdempotentOperation', () => ({
  useIdempotentOperation: () => ({ prepare, complete }),
}));

const projectId = '77140000-0000-4000-8000-000000000001';
const dataset = {
  id: '77140000-0000-4000-8000-000000000002',
  programId: '77140000-0000-4000-8000-000000000003',
  evaluatorPlanId: '77140000-0000-4000-8000-000000000004',
  projectId,
  evaluatorCode: 'TOV_MESSAGE_SPECIFICITY',
  anchorEvaluatorVersionId: '77140000-0000-4000-8000-000000000005',
  anchorEvaluatorVersionNumber: 5,
  oracleContractHash: '1'.repeat(64),
  compatibilityPolicyHash: '2'.repeat(64),
  authorityModel: 'HUMAN_INDEPENDENT',
  authorityManifestHash: null,
  status: 'DRAFT',
  sourceCutoffAt: null,
  participantCount: 0,
  sourceItemCount: 0,
  currentWaveNumber: 0,
  requiredTarget: 120,
  maximumTarget: 600,
  labeledCount: 0,
  overlapStatus: 'PENDING',
  pendingOverlapCount: 0,
  readinessHash: null,
  contaminationStatus: 'UNKNOWN',
  publishedDatasetId: null,
  publishedRevisionId: null,
  publishedReleaseHash: null,
  aggregateRevision: 1,
  updatedAt: '2026-09-06T00:10:00Z',
} as PushQualityGoldenDatasetV1;

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('PushGoldenAiDatasetRegistryAction', () => {
  it('sends five exact role instructions without hash-only compatibility', async () => {
    const onCommitted = vi.fn();
    vi.mocked(goldenApi.configureAiOperatedPushGoldenDataset)
      .mockResolvedValue({ status: 'REGISTRY_FROZEN' } as never);

    renderPushQualityTest(<PushGoldenAiDatasetRegistryAction
      projectId={projectId}
      dataset={dataset}
      canCurate
      onCommitted={onCommitted}
    />);

    fireEvent.change(screen.getByRole('textbox', {
      name: 'Провайдер AI runtime',
    }), { target: { value: 'LOCAL_AI_RUNTIME' } });
    fireEvent.change(screen.getByRole('textbox', { name: 'Модель' }), {
      target: { value: 'quality-model-v1' },
    });
    screen.getAllByRole('textbox', {
      name: 'SHA-256 профиля агента',
    }).forEach((input, index) => {
      fireEvent.change(input, {
        target: { value: String(index + 1).repeat(64) },
      });
    });
    screen.getAllByRole('textbox', {
      name: 'Инструкция роли',
    }).forEach((input, index) => {
      fireEvent.change(input, {
        target: { value: `  Technical ROLE ${index}\nIndependent instruction  ` },
      });
    });
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Основание машинной разметки',
    }), { target: { value: 'Пять независимых AI-ролей для этого dataset.' } });
    fireEvent.click(screen.getByRole('checkbox'));
    fireEvent.click(screen.getByRole('button', {
      name: 'Зафиксировать AI-роли',
    }));

    await waitFor(() => {
      expect(goldenApi.configureAiOperatedPushGoldenDataset)
        .toHaveBeenCalledTimes(1);
    });
    const command = vi.mocked(
      goldenApi.configureAiOperatedPushGoldenDataset,
    ).mock.calls[0][3];
    expect(command.machineReviewConfirmed).toBe(true);
    expect(command.principals.map(value => value.role)).toEqual([
      'CURATOR', 'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR', 'QA_LEAD',
    ]);
    expect(new Set(command.principals.map(value => value.agentProfileHash)).size)
      .toBe(5);
    expect(command.principals.every((value, index) =>
      value.instructionText === `  Technical ROLE ${index}\nIndependent instruction  `)).toBe(true);
    expect(command.principals.some(value => 'instructionHash' in value)).toBe(false);
    expect(complete).toHaveBeenCalledTimes(1);
    expect(onCommitted).toHaveBeenCalledTimes(1);
  });

  it('states that human review is absent and independent control is required', () => {
    renderPushQualityTest(<PushGoldenAiDatasetRegistryAction
      projectId={projectId}
      dataset={dataset}
      canCurate
      onCommitted={vi.fn()}
    />);

    expect(screen.getByText(/без человеческого review/i)).toBeTruthy();
    expect(screen.getByText(/независимый AI-контроль/i)).toBeTruthy();
  });
});
