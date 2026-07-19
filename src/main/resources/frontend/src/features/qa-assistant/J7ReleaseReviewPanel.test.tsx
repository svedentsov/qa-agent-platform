import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J7ReleaseReviewPanel } from './J7ReleaseReviewPanel';
import { J7_JOURNEY_SOURCES } from './J7ReleaseContextForm';
import type {
  J7ReleaseContextCaptureView,
  J7ReleaseOutcome,
  J7ReviewView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j7',
  projectId: '42700000-0000-4000-8000-000000000001',
  sessionId: '42700000-0000-4000-8000-000000000002',
  workspaceId: '42700000-0000-4000-8000-000000000003',
};
const assistantRunId = '42700000-0000-4000-8000-000000000004';

const releaseContext: J7ReleaseContextCaptureView = {
  captureId: '42700000-0000-4000-8000-000000000005',
  workspaceId: scope.workspaceId,
  releaseId: 'release-27',
  releaseVersion: '2.7.0',
  candidateId: 'candidate-4',
  environment: 'staging',
  sourceRevision: 'a'.repeat(40),
  asOf: '2026-07-13T10:00:00Z',
  sourceRuns: J7_JOURNEY_SOURCES.map((source, index) => ({
    source,
    runId: `42700000-0000-4000-8000-00000000001${index}`,
    completedAt: `2026-07-13T0${index}:30:00Z`,
  })),
  sourceReceiptSetHash: 'b'.repeat(64),
  requestedBy: 'release-author',
  contextClaims: [{
    kind: 'RELEASE_CANDIDATE',
    artifactRef: '42700000-0000-4000-8000-000000000020',
    evidenceReceiptRef: '42700000-0000-4000-8000-000000000021',
    schemaVersion: 1,
  }, {
    kind: 'QUALITY_EVIDENCE',
    artifactRef: '42700000-0000-4000-8000-000000000022',
    evidenceReceiptRef: '42700000-0000-4000-8000-000000000023',
    schemaVersion: 1,
  }],
  createdAt: '2026-07-13T10:00:00Z',
  completedAt: '2026-07-13T10:00:01Z',
};

const pendingReview = (
  outcome: J7ReleaseOutcome = 'GO',
  overrides: Partial<J7ReviewView> = {},
): J7ReviewView => ({
  request: {
    requestId: '42700000-0000-4000-8000-000000000030',
    reviewId: '42700000-0000-4000-8000-000000000031',
    decisionId: '42700000-0000-4000-8000-000000000032',
    snapshotId: '42700000-0000-4000-8000-000000000033',
    workspaceId: scope.workspaceId,
    releaseRunId: '42700000-0000-4000-8000-000000000034',
    decisionStepId: '42700000-0000-4000-8000-000000000035',
    publicationStepId: '42700000-0000-4000-8000-000000000036',
    publicationTaskId: '42700000-0000-4000-8000-000000000037',
    decisionHash: 'c'.repeat(64),
    snapshotHash: 'd'.repeat(64),
    reviewedOutcome: outcome,
    requestedBy: 'release-author',
    requestedAt: '2026-07-13T10:01:00Z',
    expiresAt: '2026-07-13T11:01:00Z',
    requestHash: 'e'.repeat(64),
  },
  state: 'PENDING',
  authorityDecisionId: null,
  reviewerSubject: null,
  reviewedAt: null,
  serverReceiptId: null,
  serverReceiptHash: null,
  tenantId: scope.tenantId,
  projectId: scope.projectId,
  sessionId: scope.sessionId,
  databaseNow: '2026-07-13T10:02:00Z',
  ...overrides,
});

const acknowledged = (source: J7ReviewView): J7ReviewView => {
  const authorityDecisionId = '42700000-0000-4000-8000-000000000040';
  return {
    ...source,
    state: 'ACKNOWLEDGED',
    authorityDecisionId,
    reviewerSubject: 'independent-qa-lead',
    reviewedAt: '2026-07-13T10:03:00Z',
    serverReceiptId: `j7-review-authority:${authorityDecisionId}`,
    serverReceiptHash: 'f'.repeat(64),
    databaseNow: '2026-07-13T10:03:01Z',
  };
};

const rejected = (source: J7ReviewView): J7ReviewView => ({
  ...acknowledged(source),
  state: 'REJECTED',
});

const client = (review = pendingReview(), overrides: Partial<QaAssistantClient> = {}) => ({
  findJ7ReleaseContextByAssistantRun: vi.fn().mockResolvedValue(releaseContext),
  findJ7ReviewByAssistantRun: vi.fn().mockResolvedValue(review),
  acknowledgeJ7Review: vi.fn().mockResolvedValue(acknowledged(review)),
  rejectJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J7ReleaseReviewPanel', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows the exact GO snapshot and lets another QA lead acknowledge it', async () => {
    const review = pendingReview();
    const api = client(review);
    const onReviewResolved = vi.fn();
    render(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={api}
        onReviewResolved={onReviewResolved}
      />,
    );

    expect(await screen.findByText('Можно выпускать')).toBeTruthy();
    expect(screen.getByText(/Выпуск release-27/)).toBeTruthy();
    expect(screen.getByText(review.request.snapshotId)).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Причина решения независимого QA-лида'), {
      target: { value: 'Снимок и итог сверены с доказательствами' },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Подтвердить ознакомление с решением',
    }));

    await waitFor(() => expect(api.acknowledgeJ7Review).toHaveBeenCalledWith(
      scope,
      review.request.requestId,
      'Снимок и итог сверены с доказательствами',
      expect.stringMatching(/^j7-review-acknowledge-/),
    ));
    await waitFor(() => expect(onReviewResolved).toHaveBeenCalledWith(acknowledged(review)));
    expect(await screen.findByText(/подтвердил ознакомление/)).toBeTruthy();
  });

  it('shows NOT_EVALUATED as an unavailable decision instead of success', async () => {
    render(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={client(pendingReview('NOT_EVALUATED'))}
      />,
    );

    expect(await screen.findByText('Решение не получено')).toBeTruthy();
    expect(screen.queryByText('Можно выпускать')).toBeNull();
  });

  it('keeps a QA-lead rejection visible and bound to the same decision snapshot', async () => {
    const review = pendingReview('NO_GO');
    const api = client(review, {
      rejectJ7Review: vi.fn().mockResolvedValue(rejected(review)),
    });
    render(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={api}
      />,
    );

    await screen.findByText('Выпуск заблокирован');
    fireEvent.change(screen.getByLabelText('Причина решения независимого QA-лида'), {
      target: { value: 'Снимок требует повторного формирования' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить решение' }));

    await waitFor(() => expect(api.rejectJ7Review).toHaveBeenCalledWith(
      scope,
      review.request.requestId,
      'Снимок требует повторного формирования',
      expect.stringMatching(/^j7-review-reject-/),
    ));
    expect(await screen.findByText(/QA-лид отклонил решение/)).toBeTruthy();
  });

  it('does not offer a decision after the database-backed deadline', async () => {
    const expired = pendingReview('NO_GO', {
      state: 'EXPIRED',
      databaseNow: '2026-07-13T11:01:01Z',
    });
    render(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={client(expired)}
      />,
    );

    expect(await screen.findByText('Выпуск заблокирован')).toBeTruthy();
    expect(screen.getByText(/Срок проверки истёк/)).toBeTruthy();
    expect(screen.queryByLabelText('Причина решения независимого QA-лида')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Подтвердить ознакомление с решением' })).toBeNull();
  });

  it('ignores an older pending response that arrives after a terminal decision', async () => {
    const pending = pendingReview();
    const terminal = acknowledged(pending);
    let resolveOld!: (value: J7ReviewView) => void;
    const oldResponse = new Promise<J7ReviewView>((resolve) => { resolveOld = resolve; });
    const oldClient = client(pending, {
      findJ7ReviewByAssistantRun: vi.fn().mockReturnValue(oldResponse),
    });
    const newClient = client(terminal);
    const view = render(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={oldClient}
      />,
    );
    await waitFor(() => expect(oldClient.findJ7ReviewByAssistantRun).toHaveBeenCalledTimes(1));

    view.rerender(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={newClient}
      />,
    );
    expect(await screen.findByText(/подтвердил ознакомление/)).toBeTruthy();
    await act(async () => {
      resolveOld(pending);
      await Promise.resolve();
    });

    expect(screen.getByText(/подтвердил ознакомление/)).toBeTruthy();
    expect(screen.queryByLabelText('Причина решения независимого QA-лида')).toBeNull();
  });

  it('does not regress a terminal review when refresh returns stale PENDING data', async () => {
    const pending = pendingReview();
    const terminal = acknowledged(pending);
    const api = client(terminal, {
      findJ7ReviewByAssistantRun: vi.fn()
        .mockResolvedValueOnce(terminal)
        .mockResolvedValueOnce(pending),
    });
    render(
      <J7ReleaseReviewPanel
        scope={scope}
        assistantRunId={assistantRunId}
        client={api}
      />,
    );
    expect(await screen.findByText(/подтвердил ознакомление/)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Обновить решение J7' }));
    await waitFor(() => expect(api.findJ7ReviewByAssistantRun).toHaveBeenCalledTimes(2));

    expect(screen.getByText(/подтвердил ознакомление/)).toBeTruthy();
    expect((await screen.findByRole('alert')).textContent).toMatch(/более старый ответ сервера/i);
    expect(screen.queryByLabelText('Причина решения независимого QA-лида')).toBeNull();
  });
});
