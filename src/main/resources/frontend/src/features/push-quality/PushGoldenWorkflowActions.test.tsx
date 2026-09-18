import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as goldenApi from './pushGoldenProgramApi';
import type {
  PushQualityGoldenDatasetV1,
  PushQualityGoldenPreflightV1,
} from './pushEvaluatorQualityApiContract.generated';
import {
  PushGoldenDatasetRegistryAction,
} from './PushGoldenWorkflowActions';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushGoldenProgramApi', () => ({
  freezePushGoldenDatasetRegistry: vi.fn(),
  listPushGoldenEligibleParticipants: vi.fn(),
}));

const prepare = vi.fn().mockResolvedValue({
  idempotencyKey: 'golden-workflow-test-key-0001',
});
const complete = vi.fn();

vi.mock('./useIdempotentOperation', () => ({
  useIdempotentOperation: () => ({ prepare, complete }),
}));

const projectId = '75740000-0000-4000-8000-000000000001';
const programId = '75740000-0000-4000-8000-000000000002';



const dataset = {
  id: '76940000-0000-4000-8000-000000000001',
  programId,
  evaluatorPlanId: '76940000-0000-4000-8000-000000000002',
  projectId,
  evaluatorCode: 'TOV_MESSAGE_SPECIFICITY',
  anchorEvaluatorVersionId: '76940000-0000-4000-8000-000000000003',
  anchorEvaluatorVersionNumber: 5,
  oracleContractHash: '1'.repeat(64),
  compatibilityPolicyHash: '2'.repeat(64),
  status: 'DRAFT',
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

describe('PushGoldenWorkflowActions', () => {



  it('freezes a five-person registry only for the selected evaluator dataset', async () => {
    const onCommitted = vi.fn();
    const roles = [
      ['REVIEWER_A', 'Разметчик A', true, false, false],
      ['REVIEWER_B', 'Разметчик B', true, false, false],
      ['ADJUDICATOR', 'Арбитр', false, true, false],
      ['QA_LEAD', 'QA-лид', false, false, true],
    ] as const;
    const candidates = roles.map(([, label, canAnnotate, canAdjudicate, canApprove], index) => ({
      membershipId: `76940000-0000-4000-8000-00000000001${index}`,
      userId: `76940000-0000-4000-8000-00000000002${index}`,
      username: `dataset-human-${index}`,
      displayName: label,
      canAnnotate,
      canAdjudicate,
      canApprove,
    }));
    vi.mocked(goldenApi.listPushGoldenEligibleParticipants)
      .mockResolvedValue(candidates);
    vi.mocked(goldenApi.freezePushGoldenDatasetRegistry)
      .mockResolvedValue({
        goldenDatasetId: dataset.id,
        status: 'REGISTRY_FROZEN',
        participantCount: 5,
        registryHash: '3'.repeat(64),
        aggregateRevision: 2,
        idempotentReplay: false,
      });

    renderPushQualityTest(<PushGoldenDatasetRegistryAction
      projectId={projectId}
      dataset={dataset}
      canCurate
      onCommitted={onCommitted}
    />);

    expect(await screen.findAllByText('Разметчик A · @dataset-human-0'))
      .toHaveLength(2);
    roles.forEach(([, label], index) => {
      fireEvent.change(screen.getByRole('combobox', {
        name: new RegExp(label),
      }), {
        target: { value: candidates[index].membershipId },
      });
    });
    screen.getAllByRole('textbox').forEach((input, index) => {
      fireEvent.change(input, {
        target: { value: `Роль dataset подтверждена ${index}` },
      });
    });
    fireEvent.click(screen.getByRole('checkbox'));
    fireEvent.click(screen.getByRole('button', {
      name: 'Зафиксировать роли этого dataset',
    }));

    await waitFor(() => {
      expect(goldenApi.freezePushGoldenDatasetRegistry).toHaveBeenCalledTimes(1);
    });
    const command = vi.mocked(goldenApi.freezePushGoldenDatasetRegistry)
      .mock.calls[0][3];
    expect(command.participants.map(value => value.role)).toEqual(
      roles.map(([role]) => role),
    );
    expect(new Set(command.participants.map(value => value.userId)).size).toBe(4);
    expect(goldenApi.freezePushGoldenDatasetRegistry).toHaveBeenCalledWith(
      projectId,
      dataset.id,
      1,
      command,
      'golden-workflow-test-key-0001',
    );
    expect(prepare).toHaveBeenCalledWith(command, expect.objectContaining({
      goldenDatasetId: dataset.id,
      aggregateRevision: 1,
    }));
    expect(complete).toHaveBeenCalledTimes(1);
    expect(onCommitted).toHaveBeenCalledTimes(1);
  });
});
