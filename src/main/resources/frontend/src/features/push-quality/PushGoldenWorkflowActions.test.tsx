import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as goldenApi from './pushGoldenProgramApi';
import type {
  PushQualityGoldenPreflightV1,
  PushQualityGoldenReleaseStatusV1,
} from './pushEvaluatorQualityApiContract.generated';
import { PushGoldenWorkflowActions } from './PushGoldenWorkflowActions';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushGoldenProgramApi', () => ({
  approvePushGoldenRiskDecisions: vi.fn(),
  assessPushGoldenReadiness: vi.fn(),
  assignPushGoldenParticipants: vi.fn(),
  attestPushGoldenCorpus: vi.fn(),
  expandPushGoldenLabeling: vi.fn(),
  freezePushGoldenCorpus: vi.fn(),
  freezePushGoldenRegistry: vi.fn(),
  listPushGoldenEligibleParticipants: vi.fn(),
  startPushGoldenLabeling: vi.fn(),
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

const preflight = {
  samplePolicy: {
    initialTargetPerEvaluator: 120,
    targetIncrement: 60,
    maximumTargetPerEvaluator: 600,
  },
  evaluators: [],
} as unknown as PushQualityGoldenPreflightV1;

const draft = {
  programId,
  projectId,
  status: 'DRAFT',
  aggregateRevision: 2,
  evaluatorCount: 56,
  participantCount: 0,
  riskDecisionCount: 0,
  sourceItemCount: 0,
  pendingNearDuplicateCount: 0,
  overlapStatus: 'PENDING',
  contaminationStatus: 'UNKNOWN',
  contaminationAttestationId: null,
  contaminationAttestationStatus: null,
  selectedItemCount: 0,
  systemRecommendation: null,
} as PushQualityGoldenReleaseStatusV1;

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('PushGoldenWorkflowActions', () => {
  it('keeps the workflow visibly read-only while server commands are disabled', () => {
    renderPushQualityTest(<PushGoldenWorkflowActions
      projectId={projectId}
      preflight={preflight}
      data={draft}
      capabilities={{
        commandsEnabled: false,
        canCurateGolden: true,
        canDecide: true,
      }}
      onCommitted={vi.fn()}
    />);

    expect(screen.getByText('Операционные команды Golden выключены')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
    expect(goldenApi.listPushGoldenEligibleParticipants).not.toHaveBeenCalled();
  });

  it('assigns four distinct eligible humans with auditable reasons', async () => {
    const onCommitted = vi.fn();
    const roles = [
      ['REVIEWER_A', 'Разметчик A', true, false, false],
      ['REVIEWER_B', 'Разметчик B', true, false, false],
      ['ADJUDICATOR', 'Арбитр', false, true, false],
      ['QA_LEAD', 'QA-лид', false, false, true],
    ] as const;
    const candidates = roles.map(([, label, canAnnotate, canAdjudicate, canApprove], index) => ({
      membershipId: `75740000-0000-4000-8000-00000000001${index}`,
      userId: `75740000-0000-4000-8000-00000000002${index}`,
      username: `human-${index}`,
      displayName: label,
      canAnnotate,
      canAdjudicate,
      canApprove,
    }));
    vi.mocked(goldenApi.listPushGoldenEligibleParticipants)
      .mockResolvedValue(candidates);
    vi.mocked(goldenApi.assignPushGoldenParticipants)
      .mockResolvedValue({ participantCount: 4 } as never);

    renderPushQualityTest(<PushGoldenWorkflowActions
      projectId={projectId}
      preflight={preflight}
      data={draft}
      capabilities={{
        commandsEnabled: true,
        canCurateGolden: true,
        canDecide: false,
      }}
      onCommitted={onCommitted}
    />);

    expect(await screen.findAllByText('Разметчик A · @human-0')).toHaveLength(2);
    roles.forEach(([, label], index) => {
      fireEvent.change(screen.getByRole('combobox', {
        name: new RegExp(label),
      }), {
        target: { value: candidates[index].membershipId },
      });
    });
    screen.getAllByRole('textbox').forEach((input, index) => {
      fireEvent.change(input, {
        target: { value: `Независимая роль подтверждена ${index}` },
      });
    });
    fireEvent.click(screen.getByRole('checkbox'));
    fireEvent.click(screen.getByRole('button', {
      name: 'Зафиксировать четыре роли',
    }));

    await waitFor(() => {
      expect(goldenApi.assignPushGoldenParticipants).toHaveBeenCalledTimes(1);
    });
    const command = vi.mocked(goldenApi.assignPushGoldenParticipants)
      .mock.calls[0][3];
    expect(command.participants.map(value => value.role)).toEqual(
      roles.map(([role]) => role),
    );
    expect(new Set(command.participants.map(value => value.userId)).size).toBe(4);
    expect(goldenApi.assignPushGoldenParticipants).toHaveBeenCalledWith(
      projectId,
      programId,
      2,
      command,
      'golden-workflow-test-key-0001',
    );
    expect(complete).toHaveBeenCalledTimes(1);
    expect(onCommitted).toHaveBeenCalledTimes(1);
  });
});
