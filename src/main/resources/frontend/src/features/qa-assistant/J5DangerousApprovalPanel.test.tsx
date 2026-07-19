import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J5DangerousApprovalPanel } from './J5DangerousApprovalPanel';
import type {
  J5DangerousApprovalView,
  J5SecurityScope,
  J5SecurityUiClient,
} from './J5SecurityContextForm';

const scope: J5SecurityScope = {
  tenantId: 'tenant-j5',
  projectId: '52000000-0000-4000-8000-000000000001',
  sessionId: '52000000-0000-4000-8000-000000000002',
  workspaceId: '52000000-0000-4000-8000-000000000003',
};
const assistantRunId = '52000000-0000-4000-8000-000000000004';

const pending = (overrides: Partial<J5DangerousApprovalView> = {}): J5DangerousApprovalView => ({
  pauseId: '52000000-0000-4000-8000-000000000010',
  approvalId: '52000000-0000-4000-8000-000000000011',
  workspaceId: scope.workspaceId,
  workspaceRunId: '52000000-0000-4000-8000-000000000012',
  assistantRunId,
  stepId: '52000000-0000-4000-8000-000000000013',
  taskId: '52000000-0000-4000-8000-000000000014',
  journeyId: '52000000-0000-4000-8000-000000000015',
  snapshotHash: 'a'.repeat(64),
  scopeHash: 'b'.repeat(64),
  planHash: 'c'.repeat(64),
  environmentHash: 'd'.repeat(64),
  dangerousScenarioSetHash: 'e'.repeat(64),
  targetHash: 'f'.repeat(64),
  requestedBy: 'security-run-author',
  requestedAt: '2026-07-13T10:00:00Z',
  expiresAt: '2026-07-13T11:00:00Z',
  taskStatus: 'WAITING_APPROVAL',
  approvalState: 'PENDING',
  decision: null,
  decidedBy: null,
  decidedAt: null,
  decisionHash: null,
  ...overrides,
});

const terminal = (
  source: J5DangerousApprovalView,
  state: 'APPROVED' | 'REJECTED',
): J5DangerousApprovalView => ({
  ...source,
  taskStatus: 'QUEUED',
  approvalState: state,
  decision: state,
  decidedBy: 'independent-security-reviewer',
  decidedAt: '2026-07-13T10:10:00Z',
  decisionHash: state === 'APPROVED' ? '1'.repeat(64) : '2'.repeat(64),
});

const api = (
  view: J5DangerousApprovalView = pending(),
  overrides: Partial<J5SecurityUiClient> = {},
) => ({
  findJ5SecurityProfiles: vi.fn(),
  findJ5SecuritySources: vi.fn(),
  createJ5SecurityContext: vi.fn(),
  findJ5SecurityContext: vi.fn(),
  findJ5DangerousApprovalByAssistantRun: vi.fn().mockResolvedValue(view),
  approveJ5DangerousApproval: vi.fn().mockResolvedValue(terminal(view, 'APPROVED')),
  rejectJ5DangerousApproval: vi.fn().mockResolvedValue(terminal(view, 'REJECTED')),
  ...overrides,
} as J5SecurityUiClient);

describe('J5DangerousApprovalPanel', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows the exact target and lets a different user approve with the server request shape', async () => {
    const view = pending();
    const client = api(view);
    const onResolved = vi.fn();
    render(
      <J5DangerousApprovalPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={client}
        onResolved={onResolved}
      />,
    );

    expect(await screen.findByText('Ожидается решение другого пользователя')).toBeTruthy();
    expect(screen.getByText(view.targetHash)).toBeTruthy();
    expect(screen.getByText(/Автор запуска не может подтвердить собственную проверку/)).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Причина решения независимого пользователя J5'), {
      target: { value: 'Область, план, среда и опасные сценарии сверены' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Одобрить опасную проверку' }));

    await waitFor(() => expect(client.approveJ5DangerousApproval).toHaveBeenCalledWith(
      view.pauseId,
      view.approvalId,
      {
        workspaceId: scope.workspaceId,
        tenantId: scope.tenantId,
        projectId: scope.projectId,
        sessionId: scope.sessionId,
        reason: 'Область, план, среда и опасные сценарии сверены',
        idempotencyKey: expect.stringMatching(/^j5-dangerous-approve-/),
      },
    ));
    expect(await screen.findByText('Опасная проверка одобрена')).toBeTruthy();
    expect(onResolved).toHaveBeenCalledWith(terminal(view, 'APPROVED'));
  });

  it('reuses a stable rejection key when the first response is lost', async () => {
    const view = pending();
    const reject = vi.fn()
      .mockRejectedValueOnce(new Error('Ответ сервера потерян'))
      .mockResolvedValueOnce(terminal(view, 'REJECTED'));
    const client = api(view, { rejectJ5DangerousApproval: reject });
    render(<J5DangerousApprovalPanel scope={scope} assistantRunId={assistantRunId} client={client} />);

    await screen.findByText('Ожидается решение другого пользователя');
    fireEvent.change(screen.getByLabelText('Причина решения независимого пользователя J5'), {
      target: { value: 'Нельзя запускать сценарии с текущими границами' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить опасную проверку' }));
    expect(await screen.findByText('Ответ сервера потерян')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить опасную проверку' }));

    await waitFor(() => expect(reject).toHaveBeenCalledTimes(2));
    expect(reject.mock.calls[0][2].idempotencyKey).toBe(reject.mock.calls[1][2].idempotencyKey);
    expect(await screen.findByText('Опасная проверка отклонена')).toBeTruthy();
  });

  it.each([
    ['чужой области', { workspaceId: '52000000-0000-4000-8000-000000000099' }],
    ['чужого запуска', { assistantRunId: '52000000-0000-4000-8000-000000000099' }],
    ['повреждённой остановки', { pauseId: 'not-a-uuid' }],
    ['повреждённого подтверждения', { approvalId: 'not-a-uuid' }],
    ['повреждённой цели', { targetHash: 'short' }],
  ])('rejects a response for %s', async (_label, overrides) => {
    render(
      <J5DangerousApprovalPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={api(pending(overrides as Partial<J5DangerousApprovalView>))}
      />,
    );

    expect((await screen.findByRole('alert')).textContent)
      .toMatch(/другой области, запуска или цели/i);
    expect(screen.queryByLabelText('Причина решения независимого пользователя J5')).toBeNull();
  });

  it('rejects a decision response that swaps the approval or target hashes', async () => {
    const view = pending();
    const client = api(view, {
      approveJ5DangerousApproval: vi.fn().mockResolvedValue(terminal({
        ...view,
        approvalId: '52000000-0000-4000-8000-000000000099',
        targetHash: '9'.repeat(64),
      }, 'APPROVED')),
    });
    render(<J5DangerousApprovalPanel scope={scope} assistantRunId={assistantRunId} client={client} />);
    await screen.findByText('Ожидается решение другого пользователя');
    fireEvent.change(screen.getByLabelText('Причина решения независимого пользователя J5'), {
      target: { value: 'Сверено' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Одобрить опасную проверку' }));

    expect((await screen.findByRole('alert')).textContent)
      .toMatch(/заменил остановку, подтверждение или целевые хеши/i);
    expect(screen.getByText('Ожидается решение другого пользователя')).toBeTruthy();
  });

  it('does not offer a decision after the server deadline', async () => {
    render(
      <J5DangerousApprovalPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={api(pending({ approvalState: 'EXPIRED' }))}
      />,
    );

    expect(await screen.findByText('Срок подтверждения истёк')).toBeTruthy();
    expect(screen.getByText(/Для проверки нужен новый запуск/)).toBeTruthy();
    expect(screen.queryByLabelText('Причина решения независимого пользователя J5')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Одобрить опасную проверку' })).toBeNull();
  });

  it('ignores an older response after the scope or assistant run changes', async () => {
    let resolveOld!: (value: J5DangerousApprovalView) => void;
    const oldResponse = new Promise<J5DangerousApprovalView>((resolve) => { resolveOld = resolve; });
    const oldClient = api(pending(), {
      findJ5DangerousApprovalByAssistantRun: vi.fn().mockReturnValue(oldResponse),
    });
    const nextRunId = '52000000-0000-4000-8000-000000000090';
    const nextPending = pending({ assistantRunId: nextRunId });
    const nextTerminal = terminal(nextPending, 'APPROVED');
    const nextClient = api(nextTerminal);
    const rendered = render(
      <J5DangerousApprovalPanel scope={scope} assistantRunId={assistantRunId} client={oldClient} />,
    );
    await waitFor(() => expect(oldClient.findJ5DangerousApprovalByAssistantRun).toHaveBeenCalledTimes(1));
    rendered.rerender(
      <J5DangerousApprovalPanel scope={scope} assistantRunId={nextRunId} client={nextClient} />,
    );
    expect(await screen.findByText('Опасная проверка одобрена')).toBeTruthy();

    await act(async () => {
      resolveOld(pending());
      await Promise.resolve();
    });
    expect(screen.getByText('Опасная проверка одобрена')).toBeTruthy();
    expect(screen.queryByLabelText('Причина решения независимого пользователя J5')).toBeNull();
  });

  it('keeps a terminal decision when refresh returns stale pending data', async () => {
    const source = pending();
    const approved = terminal(source, 'APPROVED');
    const client = api(approved, {
      findJ5DangerousApprovalByAssistantRun: vi.fn()
        .mockResolvedValueOnce(approved)
        .mockResolvedValueOnce(source),
    });
    render(<J5DangerousApprovalPanel scope={scope} assistantRunId={assistantRunId} client={client} />);
    expect(await screen.findByText('Опасная проверка одобрена')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Обновить подтверждение J5' }));
    await waitFor(() => expect(client.findJ5DangerousApprovalByAssistantRun).toHaveBeenCalledTimes(2));

    expect(screen.getByText('Опасная проверка одобрена')).toBeTruthy();
    expect((await screen.findByRole('alert')).textContent)
      .toMatch(/более старое ожидающее состояние/i);
    expect(screen.queryByLabelText('Причина решения независимого пользователя J5')).toBeNull();
  });
});
