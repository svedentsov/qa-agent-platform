import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J6TestDataContextForm } from './J6TestDataContextForm';
import type {
  ContextClaim,
  J6TestDataContextCaptureView,
  J6TestDataPolicyView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j6',
  projectId: '41600000-0000-4000-8000-000000000001',
  sessionId: '41600000-0000-4000-8000-000000000002',
  workspaceId: '41600000-0000-4000-8000-000000000003',
};

const claims: ContextClaim[] = [{
  kind: 'DATA_SCHEMA',
  artifactRef: '41600000-0000-4000-8000-000000000004',
  evidenceReceiptRef: '41600000-0000-4000-8000-000000000005',
  schemaVersion: 1,
}, {
  kind: 'PRIVACY_POLICY',
  artifactRef: '41600000-0000-4000-8000-000000000006',
  evidenceReceiptRef: '41600000-0000-4000-8000-000000000007',
  schemaVersion: 1,
}, {
  kind: 'ALLOWED_ENVIRONMENT',
  artifactRef: '41600000-0000-4000-8000-000000000008',
  evidenceReceiptRef: '41600000-0000-4000-8000-000000000009',
  schemaVersion: 1,
}];

const policy: J6TestDataPolicyView = {
  workspaceId: scope.workspaceId,
  available: true,
  environmentId: 'j6-local-isolated',
  environmentLabel: 'Локальное изолированное хранилище синтетических данных',
  environmentClass: 'LOCAL_SYNTHETIC_ISOLATED',
  maximumRows: 10_000,
  maximumRetentionSeconds: 604_800,
  fieldTypes: ['STRING', 'INTEGER', 'DECIMAL', 'BOOLEAN', 'DATE', 'TIMESTAMP', 'UUID'],
  strategies: [{
    strategy: 'SYNTHETIC', label: 'Синтетические данные', available: true,
  }, {
    strategy: 'MASKED', label: 'Маскированные данные', available: false,
    unavailableReason: 'Проверенный источник и маскирование не подключены',
  }, {
    strategy: 'SUBSET', label: 'Подмножество данных', available: false,
    unavailableReason: 'Проверенный источник не подключён',
  }],
  storageDescription: 'Данные шифруются внешним ключом и удаляются с проверкой остатков.',
};

const capture = (): J6TestDataContextCaptureView => ({
  captureId: '41600000-0000-4000-8000-000000000010',
  workspaceId: scope.workspaceId,
  status: 'SUCCEEDED',
  purpose: 'Подготовить данные для проверки выбранного сценария',
  strategy: 'SYNTHETIC',
  requestedRows: 10,
  retentionSeconds: 86_400,
  testId: 'qa-test',
  environmentLabel: policy.environmentLabel,
  requestedBy: 'qa-user',
  contextClaims: claims,
  createdAt: '2026-07-13T10:00:00Z',
  completedAt: '2026-07-13T10:00:01Z',
});

const client = (overrides: Partial<QaAssistantClient> = {}) => ({
  findJ6TestDataPolicy: vi.fn().mockResolvedValue(policy),
  createJ6TestDataContextCapture: vi.fn().mockResolvedValue(capture()),
  findJ6TestDataContextCapture: vi.fn().mockResolvedValue(capture()),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J6TestDataContextForm', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('sends metadata only and returns the three server-created context claims', async () => {
    const api = client();
    const onContextChange = vi.fn();
    render(<J6TestDataContextForm
      scope={scope}
      client={api}
      disabled={false}
      onContextChange={onContextChange}
    />);

    expect(await screen.findByText('Безопасный синтетический контур доступен')).toBeTruthy();
    expect(screen.queryByLabelText(/SQL|пароль|URL|готовые строки|UUID артефакта/i)).toBeNull();
    onContextChange.mockClear();
    fireEvent.click(screen.getByRole('button', {
      name: 'Проверить и сохранить настройки данных',
    }));

    await waitFor(() => expect(api.createJ6TestDataContextCapture).toHaveBeenCalledWith(
      scope,
      {
        purpose: 'Подготовить данные для проверки выбранного сценария',
        strategy: 'SYNTHETIC',
        requestedRows: 10,
        retentionHours: 24,
        fields: [{
          name: 'record_id', type: 'STRING', required: true, sensitive: false,
        }, {
          name: 'display_name', type: 'STRING', required: true, sensitive: true,
        }],
        testId: 'qa-test',
        idempotencyKey: expect.stringMatching(/^j6-test-data-context-/),
      },
    ));
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claims));
    expect(screen.getByText(/удалит набор и проверит отсутствие остатков/i)).toBeTruthy();
  });

  it('shows masked and subset paths as unavailable instead of promising them', async () => {
    render(<J6TestDataContextForm
      scope={scope}
      client={client()}
      disabled={false}
      onContextChange={vi.fn()}
    />);

    await screen.findByText('Безопасный синтетический контур доступен');
    expect(screen.getByText(/Маскированные данные: Проверенный источник/i)).toBeTruthy();
    expect(screen.getByText(/Подмножество данных: Проверенный источник/i)).toBeTruthy();
    const options = screen.getAllByRole('option') as HTMLOptionElement[];
    expect(options.find((item) => item.value === 'MASKED')?.disabled).toBe(true);
    expect(options.find((item) => item.value === 'SUBSET')?.disabled).toBe(true);
  });

  it('keeps preparation disabled when the local secret-backed environment is unavailable', async () => {
    const unavailable = {
      ...policy,
      available: false,
      environmentId: '',
      environmentClass: '',
      strategies: policy.strategies.map((item) => ({
        ...item,
        available: false,
        unavailableReason: item.unavailableReason || 'Безопасный генератор недоступен',
      })),
      unavailableReason: 'Внешний ключ J6 не зарегистрирован',
    };
    render(<J6TestDataContextForm
      scope={scope}
      client={client({ findJ6TestDataPolicy: vi.fn().mockResolvedValue(unavailable) })}
      disabled={false}
      onContextChange={vi.fn()}
    />);

    expect(await screen.findByText('Внешний ключ J6 не зарегистрирован')).toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Проверить и сохранить настройки данных',
    }) as HTMLButtonElement).disabled).toBe(true);
  });
});
