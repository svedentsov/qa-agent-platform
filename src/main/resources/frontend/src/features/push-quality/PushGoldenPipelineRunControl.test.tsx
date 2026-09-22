import { fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import * as goldenApi from './pushGoldenProgramApi';
import { PushGoldenPipelineRunControl } from './PushGoldenPipelineRunControl';
import type { PushQualityGoldenPipelineRunV1 } from './pushEvaluatorQualityApiContract.generated';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushGoldenProgramApi', async importOriginal => ({
  ...(await importOriginal<typeof import('./pushGoldenProgramApi')>()),
  startPushGoldenPipelineRun: vi.fn(),
}));

const prepare = vi.fn();
const complete = vi.fn();

vi.mock('./useIdempotentOperation', () => ({
  useIdempotentOperation: () => ({
    prepare,
    complete,
  }),
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const programId = '10000000-0000-0000-0000-000000000002';
const runId = '10000000-0000-0000-0000-000000000003';

const run = (): PushQualityGoldenPipelineRunV1 => ({
  id: runId,
  projectId,
  programId,
  configurationFingerprint: 'a'.repeat(64),
  stage: 'SOURCE',
  status: 'RUNNING',
  completedCount: 0,
  requiredCount: 1,
  sourceItemCount: 1,
  packetCount: 0,
  currentEvaluatorCode: null,
  failureCode: null,
  workerId: 'worker-metadata',
  fenceGeneration: 1,
  leaseUntil: '2026-09-20T10:00:00Z',
  heartbeatAt: '2026-09-20T09:00:00Z',
  revision: 1,
  startedAt: '2026-09-20T09:00:00Z',
  updatedAt: '2026-09-20T09:00:00Z',
  completedAt: null,
  datasets: [],
});

beforeEach(() => {
  prepare.mockResolvedValue({ idempotencyKey: 'push-op-v1:golden-pipeline-run-start:g1:10000000-0000-0000-0000-000000000004' });
  vi.mocked(goldenApi.startPushGoldenPipelineRun).mockResolvedValue(run());
});

afterEach(() => {
  vi.clearAllMocks();
});

describe('PushGoldenPipelineRunControl', () => {
  it('starts the exact program run and invalidates the existing catalog queries', async () => {
    const { queryClient } = renderPushQualityTest(
      <PushGoldenPipelineRunControl
        projectId={projectId}
        programId={programId}
        canCurateGolden
      />,
    );
    const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries');

    fireEvent.click(screen.getByRole('button', { name: 'Запустить Golden pipeline' }));

    await waitFor(() => expect(goldenApi.startPushGoldenPipelineRun).toHaveBeenCalledWith(
      projectId,
      { programId },
      'push-op-v1:golden-pipeline-run-start:g1:10000000-0000-0000-0000-000000000004',
    ));
    expect(prepare).toHaveBeenCalledWith({ programId }, { programId });
    expect(complete).toHaveBeenCalledOnce();
    expect(invalidateQueries).toHaveBeenCalledTimes(4);
    expect(screen.getByText('Запуск принят сервером; состояние обновляется из БД.')).toBeTruthy();
    expect(screen.getByText(runId)).toBeTruthy();
    expect(screen.getByText('Выполняется')).toBeTruthy();
  });

  it('does not allow a non-curator to start the pipeline', () => {
    renderPushQualityTest(
      <PushGoldenPipelineRunControl
        projectId={projectId}
        programId={programId}
        canCurateGolden={false}
      />,
    );

    const button = screen.getByRole('button', { name: 'Запустить Golden pipeline' });
    expect((button as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText('Для запуска требуется право управления Golden-наборами.')).toBeTruthy();
    expect(goldenApi.startPushGoldenPipelineRun).not.toHaveBeenCalled();
  });

  it('shows only a safe metadata code when the command is rejected', async () => {
    vi.mocked(goldenApi.startPushGoldenPipelineRun).mockRejectedValueOnce(
      new ApiError(409, {
        title: 'Conflict',
        status: 409,
        detail: 'GOLDEN_NATIVE_NO_RUNNABLE_TARGETS',
        message: 'payload must stay hidden',
      }),
    );
    renderPushQualityTest(
      <PushGoldenPipelineRunControl
        projectId={projectId}
        programId={programId}
        canCurateGolden
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Запустить Golden pipeline' }));

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('GOLDEN_NATIVE_NO_RUNNABLE_TARGETS');
    expect(alert.textContent).not.toContain('payload must stay hidden');
  });
});
