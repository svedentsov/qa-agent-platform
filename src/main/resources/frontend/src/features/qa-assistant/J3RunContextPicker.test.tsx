import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J3RunContextPicker } from './J3RunContextPicker';
import type {
  ContextClaim,
  J3OfficialRunOption,
  J3RunContextCaptureView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j3',
  projectId: '41300000-0000-4000-8000-000000000001',
  sessionId: '41300000-0000-4000-8000-000000000002',
  workspaceId: '41300000-0000-4000-8000-000000000003',
};

const run: J3OfficialRunOption = {
  runRef: 'official-run-413',
  title: 'Регрессия оплаты № 42',
  sourceLabel: 'Основной сервер прогонов',
  status: 'FAILED',
  environment: 'Тестовая среда',
  branch: 'feature/payments',
  startedAt: '2026-07-12T10:00:00Z',
  completedAt: '2026-07-12T10:12:00Z',
  totalTests: 27,
  passedTests: 25,
  failedTests: 2,
  canAnalyze: true,
};

const claim: ContextClaim = {
  kind: 'TEST_RUN_RECEIPT',
  artifactRef: '41300000-0000-4000-8000-000000000004',
  evidenceReceiptRef: '41300000-0000-4000-8000-000000000005',
  schemaVersion: 1,
};

const capture = (overrides: Partial<J3RunContextCaptureView> = {}): J3RunContextCaptureView => ({
  captureId: '41300000-0000-4000-8000-000000000006',
  workspaceId: scope.workspaceId,
  status: 'SUCCEEDED',
  run,
  requestedBy: 'qa-user',
  contextClaim: claim,
  failureCode: null,
  createdAt: '2026-07-12T10:13:00Z',
  completedAt: '2026-07-12T10:13:01Z',
  ...overrides,
});

const client = (overrides: Partial<QaAssistantClient> = {}) => ({
  listJ3OfficialRuns: vi.fn().mockResolvedValue([run]),
  createJ3RunContextCapture: vi.fn().mockResolvedValue(capture()),
  findJ3RunContextCapture: vi.fn().mockResolvedValue(capture()),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J3RunContextPicker', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('lets the tester choose an official run and prepares its verified claim without UUID input', async () => {
    const api = client();
    const onContextChange = vi.fn();
    render(<J3RunContextPicker
      scope={scope}
      client={api}
      disabled={false}
      onContextChange={onContextChange}
    />);

    expect(await screen.findByRole('option', { name: /Регрессия оплаты № 42/i })).toBeTruthy();
    expect(screen.queryByLabelText(/UUID|квитанция|контрольная сумма/i)).toBeNull();
    fireEvent.change(screen.getByRole('combobox', { name: 'Официальный прогон для разбора' }), {
      target: { value: run.runRef },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Подготовить выбранный прогон' }));

    await waitFor(() => expect(api.createJ3RunContextCapture).toHaveBeenCalledWith(
      scope,
      expect.objectContaining({
        runRef: run.runRef,
        idempotencyKey: expect.stringMatching(/^j3-run-context-/),
      }),
    ));
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claim));
    expect(screen.getByText(/подготовил проверенную квитанцию/i)).toBeTruthy();
  });

  it('honestly reports that no official run is available', async () => {
    const api = client({ listJ3OfficialRuns: vi.fn().mockResolvedValue([]) });
    render(<J3RunContextPicker
      scope={scope}
      client={api}
      disabled={false}
      onContextChange={vi.fn()}
    />);

    expect(await screen.findByText(/пока нет официальных завершённых прогонов/i)).toBeTruthy();
    expect(screen.queryByRole('combobox')).toBeNull();
  });

  it('rejects a successful capture from another workspace', async () => {
    const api = client({
      createJ3RunContextCapture: vi.fn().mockResolvedValue(capture({
        workspaceId: '41300000-0000-4000-8000-000000000099',
      })),
    });
    const onContextChange = vi.fn();
    render(<J3RunContextPicker
      scope={scope}
      client={api}
      disabled={false}
      onContextChange={onContextChange}
    />);

    await screen.findByRole('option', { name: /Регрессия оплаты № 42/i });
    fireEvent.change(screen.getByRole('combobox'), { target: { value: run.runRef } });
    fireEvent.click(screen.getByRole('button', { name: 'Подготовить выбранный прогон' }));

    expect((await screen.findByRole('alert')).textContent).toMatch(/другого прогона или рабочего окружения/i);
    expect(onContextChange).not.toHaveBeenCalledWith(claim);
  });

  it('retries an uncertain request with the same idempotency key', async () => {
    const create = vi.fn()
      .mockRejectedValueOnce(new Error('Связь прервана после записи запроса'))
      .mockResolvedValueOnce(capture());
    const api = client({ createJ3RunContextCapture: create });
    render(<J3RunContextPicker
      scope={scope}
      client={api}
      disabled={false}
      onContextChange={vi.fn()}
    />);

    await screen.findByRole('option', { name: /Регрессия оплаты № 42/i });
    fireEvent.change(screen.getByRole('combobox'), { target: { value: run.runRef } });
    fireEvent.click(screen.getByRole('button', { name: 'Подготовить выбранный прогон' }));
    expect(await screen.findByText(/Связь прервана/i)).toBeTruthy();
    const first = create.mock.calls[0];

    fireEvent.click(screen.getByRole('button', { name: 'Подготовить выбранный прогон' }));
    await waitFor(() => expect(create).toHaveBeenCalledTimes(2));
    expect(create.mock.calls[1]).toEqual(first);
  });
});
