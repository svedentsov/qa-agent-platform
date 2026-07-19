import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J4ExplorationContextForm } from './J4ExplorationContextForm';
import type {
  ContextClaim,
  J4ExplorationContextCaptureView,
  J4ExplorationPolicyView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j4',
  projectId: '41400000-0000-4000-8000-000000000001',
  sessionId: '41400000-0000-4000-8000-000000000002',
  workspaceId: '41400000-0000-4000-8000-000000000003',
};

const claims: ContextClaim[] = [{
  kind: 'EXPLORATION_CHARTER',
  artifactRef: '41400000-0000-4000-8000-000000000004',
  evidenceReceiptRef: '41400000-0000-4000-8000-000000000005',
  schemaVersion: 1,
}, {
  kind: 'ALLOWED_ENVIRONMENT',
  artifactRef: '41400000-0000-4000-8000-000000000006',
  evidenceReceiptRef: '41400000-0000-4000-8000-000000000007',
  schemaVersion: 1,
}];

const policy: J4ExplorationPolicyView = {
  workspaceId: scope.workspaceId,
  available: true,
  environmentLabel: 'Локальный изолированный браузер',
  defaultStartUrl: 'http://127.0.0.1:8080/',
  minimumTimeboxMinutes: 1,
  maximumTimeboxMinutes: 60,
  readOnlyActions: ['чтение страницы', 'снимок экрана', 'проверка доступности'],
  unavailableReason: null,
};

const capture = (
  overrides: Partial<J4ExplorationContextCaptureView> = {},
): J4ExplorationContextCaptureView => ({
  captureId: '41400000-0000-4000-8000-000000000008',
  workspaceId: scope.workspaceId,
  status: 'SUCCEEDED',
  startUrl: 'http://127.0.0.1:8080/',
  environmentLabel: policy.environmentLabel,
  allowedOrigin: 'http://127.0.0.1:8080',
  timeboxMinutes: 15,
  requestedBy: 'qa-user',
  contextClaims: claims,
  failureCode: null,
  createdAt: '2026-07-12T11:00:00Z',
  completedAt: '2026-07-12T11:00:01Z',
  ...overrides,
});

const client = (overrides: Partial<QaAssistantClient> = {}) => ({
  findJ4ExplorationPolicy: vi.fn().mockResolvedValue(policy),
  createJ4ExplorationContextCapture: vi.fn().mockResolvedValue(capture()),
  findJ4ExplorationContextCapture: vi.fn().mockResolvedValue(capture()),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J4ExplorationContextForm', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('builds a server-checked charter without asking for artifact UUIDs or hashes', async () => {
    const api = client();
    const onContextChange = vi.fn();
    render(<J4ExplorationContextForm
      scope={scope}
      client={api}
      objective="Проверить вход и навигацию"
      disabled={false}
      onContextChange={onContextChange}
    />);

    expect(await screen.findByText('Изолированная среда доступна')).toBeTruthy();
    expect(screen.queryByLabelText(/UUID|квитанция|контрольная сумма/i)).toBeNull();
    onContextChange.mockClear();
    fireEvent.click(screen.getByRole('button', { name: 'Проверить границы и сохранить хартию' }));

    await waitFor(() => expect(api.createJ4ExplorationContextCapture).toHaveBeenCalledWith(
      scope,
      expect.objectContaining({
        objective: 'Проверить вход и навигацию',
        startUrl: 'http://127.0.0.1:8080/',
        expectedChecks: [
          'Страница открывается без внутренней ошибки',
          'Основные элементы доступны с клавиатуры',
        ],
        stopConditions: [
          'Остановиться при переходе на другой адрес',
          'Остановиться при попытке изменить данные или скачать файл',
        ],
        timeboxMinutes: 15,
        idempotencyKey: expect.stringMatching(/^j4-exploration-context-/),
      }),
    ));
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claims));
    expect(screen.getByText(/будут добавлены в план автоматически/i)).toBeTruthy();
  });

  it('does not send malformed or credential-bearing URLs to the server', async () => {
    const api = client();
    render(<J4ExplorationContextForm
      scope={scope}
      client={api}
      objective="Проверить страницу"
      disabled={false}
      onContextChange={vi.fn()}
    />);

    await screen.findByText('Изолированная среда доступна');
    fireEvent.change(screen.getByLabelText('Начальная страница исследования'), {
      target: { value: 'http://user:secret@127.0.0.1:8080/#private' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить границы и сохранить хартию' }));

    expect((await screen.findByRole('alert')).textContent).toMatch(/полный адрес HTTP или HTTPS/i);
    expect(api.createJ4ExplorationContextCapture).not.toHaveBeenCalled();
  });

  it('rejects context claims for the wrong kind even after a successful server status', async () => {
    const api = client({
      createJ4ExplorationContextCapture: vi.fn().mockResolvedValue(capture({
        contextClaims: [claims[0], { ...claims[1], kind: 'PRIVACY_POLICY' }],
      })),
    });
    const onContextChange = vi.fn();
    render(<J4ExplorationContextForm
      scope={scope}
      client={api}
      objective="Проверить страницу"
      disabled={false}
      onContextChange={onContextChange}
    />);

    await screen.findByText('Изолированная среда доступна');
    onContextChange.mockClear();
    fireEvent.click(screen.getByRole('button', { name: 'Проверить границы и сохранить хартию' }));

    expect((await screen.findByRole('alert')).textContent).toMatch(/не подтвердил полную хартию/i);
    expect(onContextChange).not.toHaveBeenCalledWith(claims);
  });

  it('shows an unavailable environment honestly and keeps preparation disabled', async () => {
    const unavailable = {
      ...policy,
      available: false,
      defaultStartUrl: '',
      unavailableReason: 'Браузерный сервер не прошёл самопроверку',
    };
    const api = client({ findJ4ExplorationPolicy: vi.fn().mockResolvedValue(unavailable) });
    render(<J4ExplorationContextForm
      scope={scope}
      client={api}
      objective="Проверить страницу"
      disabled={false}
      onContextChange={vi.fn()}
    />);

    expect(await screen.findByText('Браузерный сервер не прошёл самопроверку')).toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Проверить границы и сохранить хартию',
    }) as HTMLButtonElement).disabled).toBe(true);
  });
});
