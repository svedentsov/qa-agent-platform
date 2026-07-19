import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J4FindingReviewPanel } from './J4FindingReviewPanel';
import type {
  J4FindingReviewPauseView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j4',
  projectId: '41800000-0000-4000-8000-000000000001',
  sessionId: '41800000-0000-4000-8000-000000000002',
  workspaceId: '41800000-0000-4000-8000-000000000003',
};

const assistantRunId = '41800000-0000-4000-8000-000000000004';

const pause = (overrides: Partial<J4FindingReviewPauseView> = {}): J4FindingReviewPauseView => ({
  pauseId: '41800000-0000-4000-8000-000000000005',
  reviewId: '41800000-0000-4000-8000-000000000006',
  packageId: '41800000-0000-4000-8000-000000000007',
  workspaceId: scope.workspaceId,
  workspaceRunId: '41800000-0000-4000-8000-000000000008',
  assistantRunId,
  reviewStepId: '41800000-0000-4000-8000-000000000009',
  reviewTaskId: '41800000-0000-4000-8000-000000000010',
  packageHash: 'a'.repeat(64),
  runHash: 'b'.repeat(64),
  requestedBy: 'author',
  requestedAt: '2026-07-13T10:00:00Z',
  pauseHash: 'c'.repeat(64),
  taskStatus: 'WAITING_APPROVAL',
  reviewState: 'PENDING',
  findings: [{
    findingId: '41800000-0000-4000-8000-000000000011',
    severity: 'MEDIUM',
    title: 'Кнопка без доступного имени',
    observed: 'Структурная проверка нашла один элемент.',
    expected: 'У кнопки есть доступное имя.',
    reproductionActionIds: ['41800000-0000-4000-8000-000000000012'],
    materials: [{
      artifactId: '41800000-0000-4000-8000-000000000013',
      kind: 'ACCESSIBILITY',
      safeStorageRef: 'artifact://sanitized/j4/one',
      contentHash: 'd'.repeat(64),
      byteSize: 11,
    }],
    decision: null,
  }],
  databaseNow: '2026-07-13T10:01:00Z',
  ...overrides,
});

const client = (view = pause()) => ({
  decideJ4Finding: vi.fn().mockResolvedValue({
    ...view,
    taskStatus: 'QUEUED',
    reviewState: 'COMPLETED',
    findings: view.findings.map((finding) => ({
      ...finding,
      decision: {
        decisionId: '41800000-0000-4000-8000-000000000014',
        verdict: 'CONFIRMED',
        reproducedByHuman: true,
        reviewerSubject: 'reviewer',
        noteHash: 'e'.repeat(64),
        decidedAt: '2026-07-13T10:02:00Z',
        decisionHash: 'f'.repeat(64),
      },
    })),
  }),
  loadJ4FindingMaterial: vi.fn().mockResolvedValue({
    artifactId: view.findings[0].materials[0].artifactId,
    kind: 'ACCESSIBILITY',
    mediaType: 'application/json',
    contentHash: view.findings[0].materials[0].contentHash,
    byteSize: 11,
    base64Content: btoa('{"ok":true}'),
  }),
} as unknown as QaAssistantClient);

describe('J4FindingReviewPanel', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows the exact finding and requires manual reproduction before confirmation', async () => {
    const api = client();
    const onPauseChange = vi.fn();
    render(
      <J4FindingReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        pause={pause()}
        client={api}
        onPauseChange={onPauseChange}
        onError={vi.fn()}
      />,
    );

    expect(screen.getByText(/Кнопка без доступного имени/)).toBeTruthy();
    const confirm = screen.getByRole('button', { name: /Подтвердить проблему/ });
    expect((confirm as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText('Пояснение по находке Кнопка без доступного имени'), {
      target: { value: 'Воспроизведено с клавиатуры' },
    });
    fireEvent.click(screen.getByRole('checkbox', { name: /вручную воспроизвёл/ }));
    fireEvent.click(confirm);

    await waitFor(() => expect(api.decideJ4Finding).toHaveBeenCalledTimes(1));
    expect(vi.mocked(api.decideJ4Finding).mock.calls[0][0]).toEqual(scope);
    expect(vi.mocked(api.decideJ4Finding).mock.calls[0][1]).toBe(pause().pauseId);
    expect(vi.mocked(api.decideJ4Finding).mock.calls[0][2]).toBe(pause().findings[0].findingId);
    expect(vi.mocked(api.decideJ4Finding).mock.calls[0][4]).toMatchObject({
      verdict: 'CONFIRMED',
      reproducedByHuman: true,
      note: 'Воспроизведено с клавиатуры',
    });
    expect(onPauseChange).toHaveBeenCalledTimes(1);
  });

  it('opens only the sanitized material with the expected content hash', async () => {
    const api = client();
    render(
      <J4FindingReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        pause={pause()}
        client={api}
        onPauseChange={vi.fn()}
        onError={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Открыть материал' }));

    expect(await screen.findByText('{"ok":true}')).toBeTruthy();
    expect(api.loadJ4FindingMaterial).toHaveBeenCalledWith(
      scope, pause().pauseId, pause().findings[0].materials[0].artifactId,
    );
  });

  it('rejects a substituted package returned after a decision', async () => {
    const api = client();
    vi.mocked(api.decideJ4Finding).mockResolvedValue({
      ...pause(), packageHash: '9'.repeat(64),
    });
    const onError = vi.fn();
    render(
      <J4FindingReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        pause={pause()}
        client={api}
        onPauseChange={vi.fn()}
        onError={onError}
      />,
    );
    fireEvent.change(screen.getByLabelText('Пояснение по находке Кнопка без доступного имени'), {
      target: { value: 'Не является дефектом' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить находку' }));

    await waitFor(() => expect(onError).toHaveBeenCalledWith(
      'Сервер вернул решения для другого исследования интерфейса',
    ));
  });
});
