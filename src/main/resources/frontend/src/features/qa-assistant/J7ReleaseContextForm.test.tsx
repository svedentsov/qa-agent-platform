import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J7ReleaseContextForm, J7_JOURNEY_SOURCES } from './J7ReleaseContextForm';
import type {
  ContextClaim,
  J7ReleaseContextCaptureView,
  J7SourceRunOption,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j7',
  projectId: '41700000-0000-4000-8000-000000000001',
  sessionId: '41700000-0000-4000-8000-000000000002',
  workspaceId: '41700000-0000-4000-8000-000000000003',
};

const labels = [
  'J1 — требования и тесты',
  'J2 — влияние изменений и регрессия',
  'J3 — разбор дефекта и повторная проверка',
  'J4 — исследовательская проверка интерфейса',
  'J5 — проверка безопасности',
  'J6 — безопасные тестовые данные',
];

const options: J7SourceRunOption[] = J7_JOURNEY_SOURCES.map((source, index) => ({
  source,
  sourceLabel: labels[index],
  runId: `41700000-0000-4000-8000-00000000001${index}`,
  startedAt: `2026-07-13T0${index}:00:00Z`,
  completedAt: `2026-07-13T0${index}:30:00Z`,
}));

const claims: ContextClaim[] = [{
  kind: 'RELEASE_CANDIDATE',
  artifactRef: '41700000-0000-4000-8000-000000000020',
  evidenceReceiptRef: '41700000-0000-4000-8000-000000000021',
  schemaVersion: 1,
}, {
  kind: 'QUALITY_EVIDENCE',
  artifactRef: '41700000-0000-4000-8000-000000000022',
  evidenceReceiptRef: '41700000-0000-4000-8000-000000000023',
  schemaVersion: 1,
}];

const capture = (overrides: Partial<J7ReleaseContextCaptureView> = {}): J7ReleaseContextCaptureView => ({
  captureId: '41700000-0000-4000-8000-000000000024',
  workspaceId: scope.workspaceId,
  releaseId: 'release-1',
  releaseVersion: '1.0.0',
  candidateId: 'candidate-1',
  environment: 'staging',
  sourceRevision: 'a'.repeat(40),
  asOf: '2026-07-13T10:00:00Z',
  sourceRuns: options.map((option) => ({
    source: option.source,
    runId: option.runId,
    completedAt: option.completedAt,
  })),
  sourceReceiptSetHash: 'b'.repeat(64),
  requestedBy: 'release-author',
  contextClaims: claims,
  createdAt: '2026-07-13T10:00:00Z',
  completedAt: '2026-07-13T10:00:01Z',
  ...overrides,
});

const client = (overrides: Partial<QaAssistantClient> = {}) => ({
  listJ7EligibleRuns: vi.fn().mockResolvedValue(options),
  createJ7ReleaseContextCapture: vi.fn().mockResolvedValue(capture()),
  findJ7ReleaseContextCapture: vi.fn().mockResolvedValue(capture()),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J7ReleaseContextForm', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('selects exactly one server-approved J1–J6 run and receives both server-created claims', async () => {
    const api = client();
    const onContextChange = vi.fn();
    render(
      <J7ReleaseContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );

    const prepareButton = screen.getByRole('button', { name: 'Проверить и сохранить выпуск' });
    await waitFor(() => expect((prepareButton as HTMLButtonElement).disabled).toBe(false));
    onContextChange.mockClear();
    fireEvent.click(prepareButton);

    await waitFor(() => expect(api.createJ7ReleaseContextCapture).toHaveBeenCalledWith(
      scope,
      {
        releaseId: 'release-1',
        releaseVersion: '1.0.0',
        candidateId: 'candidate-1',
        environment: 'staging',
        sourceRuns: Object.fromEntries(options.map((option) => [option.source, option.runId])),
        idempotencyKey: expect.stringMatching(/^j7-release-context-/),
      },
    ));
    const sent = vi.mocked(api.createJ7ReleaseContextCapture).mock.calls[0][1] as unknown as Record<string, unknown>;
    expect(sent).not.toHaveProperty('sourceRevision');
    expect(sent).not.toHaveProperty('candidateArtifactId');
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claims));
    expect(screen.getByText('Снимок выпуска и доказательств сохранён')).toBeTruthy();
  });

  it('keeps J7 unavailable when one of J1–J6 has no eligible completed run', async () => {
    const api = client({
      listJ7EligibleRuns: vi.fn().mockResolvedValue(options.slice(0, 5)),
    });
    render(
      <J7ReleaseContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={vi.fn()}
      />,
    );

    await waitFor(() => expect(api.listJ7EligibleRuns).toHaveBeenCalledTimes(1));
    expect(screen.getByText(/Для оценки нужны шесть разных завершённых запусков/)).toBeTruthy();
    expect((screen.getByLabelText('Завершённый запуск J6') as HTMLSelectElement).disabled).toBe(true);
    expect((screen.getByRole('button', {
      name: 'Проверить и сохранить выпуск',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(api.createJ7ReleaseContextCapture).not.toHaveBeenCalled();
  });

  it('does not accept substituted quality evidence from the server', async () => {
    const api = client({
      createJ7ReleaseContextCapture: vi.fn().mockResolvedValue(capture({
        contextClaims: claims.slice(0, 1),
      })),
    });
    const onContextChange = vi.fn();
    render(
      <J7ReleaseContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );
    const prepareButton = screen.getByRole('button', { name: 'Проверить и сохранить выпуск' });
    await waitFor(() => expect((prepareButton as HTMLButtonElement).disabled).toBe(false));
    onContextChange.mockClear();
    fireEvent.click(prepareButton);

    expect((await screen.findByRole('alert')).textContent).toContain(
      'Сервер не подтвердил точный снимок кандидата и доказательств J7',
    );
    expect(onContextChange).not.toHaveBeenCalledWith(claims);
  });

  it('ignores a late eligible-run response from the previous workspace', async () => {
    const nextScope: QaAssistantScope = {
      tenantId: 'tenant-j7-next',
      projectId: '43700000-0000-4000-8000-000000000001',
      sessionId: '43700000-0000-4000-8000-000000000002',
      workspaceId: '43700000-0000-4000-8000-000000000003',
    };
    const nextOptions: J7SourceRunOption[] = options.map((option, index) => ({
      ...option,
      runId: `43700000-0000-4000-8000-00000000001${index}`,
    }));
    let resolveOld!: (value: J7SourceRunOption[]) => void;
    let resolveNew!: (value: J7SourceRunOption[]) => void;
    const oldResponse = new Promise<J7SourceRunOption[]>((resolve) => { resolveOld = resolve; });
    const newResponse = new Promise<J7SourceRunOption[]>((resolve) => { resolveNew = resolve; });
    const api = client({
      listJ7EligibleRuns: vi.fn().mockImplementation((exactScope: QaAssistantScope) => (
        exactScope.workspaceId === scope.workspaceId ? oldResponse : newResponse
      )),
    });
    const view = render(
      <J7ReleaseContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={vi.fn()}
      />,
    );
    await waitFor(() => expect(api.listJ7EligibleRuns).toHaveBeenCalledTimes(1));

    view.rerender(
      <J7ReleaseContextForm
        scope={nextScope}
        client={api}
        disabled={false}
        onContextChange={vi.fn()}
      />,
    );
    await waitFor(() => expect(api.listJ7EligibleRuns).toHaveBeenCalledTimes(2));
    await act(async () => {
      resolveNew(nextOptions);
      await Promise.resolve();
    });
    await waitFor(() => expect(
      (screen.getByLabelText('Завершённый запуск J1') as HTMLSelectElement).value,
    ).toBe(nextOptions[0].runId));

    await act(async () => {
      resolveOld(options);
      await Promise.resolve();
    });
    expect((screen.getByLabelText('Завершённый запуск J1') as HTMLSelectElement).value)
      .toBe(nextOptions[0].runId);
  });
});
