import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  J5SecurityContextForm,
  type J5SecurityContextCapture,
  type J5SecurityProfile,
  type J5SecurityScope,
  type J5SecurityStoredSource,
  type J5SecurityUiClient,
} from './J5SecurityContextForm';

const scope: J5SecurityScope = {
  tenantId: 'tenant-j5',
  projectId: '51000000-0000-4000-8000-000000000001',
  sessionId: '51000000-0000-4000-8000-000000000002',
  workspaceId: '51000000-0000-4000-8000-000000000003',
};

const storedProfile: J5SecurityProfile = {
  profileId: 'local-security-sandbox',
  label: 'Локальная изолированная среда',
  inlineInputAllowed: false,
};

const inlineProfile: J5SecurityProfile = {
  profileId: 'local-security-inline',
  label: 'Локальная среда с ручным вводом',
  inlineInputAllowed: true,
};

const storedSource: J5SecurityStoredSource = {
  sourceId: '51000000-0000-4000-8000-000000000010',
  label: 'Снимок сервиса пользователей',
  observedAt: '2026-07-13T09:00:00Z',
};

const claims = [
  ['OPENAPI_SNAPSHOT', '020', '021'],
  ['CODE_SNAPSHOT', '022', '023'],
  ['ACCESS_POLICY', '024', '025'],
  ['ALLOWED_ENVIRONMENT', '026', '027'],
].map(([kind, artifact, receipt]) => ({
  kind: kind as 'OPENAPI_SNAPSHOT' | 'CODE_SNAPSHOT' | 'ACCESS_POLICY' | 'ALLOWED_ENVIRONMENT',
  artifactRef: `51000000-0000-4000-8000-000000000${artifact}`,
  evidenceReceiptRef: `51000000-0000-4000-8000-000000000${receipt}`,
  schemaVersion: 1,
}));

const capture = (
  profile: J5SecurityProfile = storedProfile,
  sourceId: string | null = storedSource.sourceId,
  sourceLabel = storedSource.label,
  overrides: Partial<J5SecurityContextCapture> = {},
): J5SecurityContextCapture => ({
  captureId: '51000000-0000-4000-8000-000000000030',
  workspaceId: scope.workspaceId,
  status: 'SUCCEEDED',
  profile,
  inputMode: sourceId ? 'STORED_SOURCE' : 'INLINE',
  sourceId,
  sourceLabel,
  requestedBy: 'qa-author',
  contextClaims: claims,
  createdAt: '2026-07-13T10:00:00Z',
  completedAt: '2026-07-13T10:00:01Z',
  ...overrides,
});

const api = (overrides: Partial<J5SecurityUiClient> = {}) => ({
  findJ5SecurityProfiles: vi.fn().mockResolvedValue([storedProfile, inlineProfile]),
  findJ5SecuritySources: vi.fn().mockResolvedValue([storedSource]),
  createJ5SecurityContext: vi.fn().mockResolvedValue(capture()),
  findJ5SecurityContext: vi.fn().mockResolvedValue(capture()),
  findJ5DangerousApprovalByAssistantRun: vi.fn(),
  approveJ5DangerousApproval: vi.fn(),
  rejectJ5DangerousApproval: vi.fn(),
  ...overrides,
} as J5SecurityUiClient);

const openApi = {
  specificationId: 'users-api',
  specificationVersion: '1.0',
  endpoints: [{
    operationId: 'getUser',
    pathTemplate: '/users/{userId}',
    method: 'GET',
    sensitivity: 'SENSITIVE',
    requestSchemaHash: '',
    responseSchemaHash: 'a'.repeat(64),
    pathParameters: ['userId'],
    resourceIdentifierParameters: ['userId'],
  }],
};

const code = {
  repositoryId: 'workspace-repository',
  commitHash: 'b'.repeat(40),
  files: [{ path: 'src/main/java/UsersController.java', contentHash: 'c'.repeat(64) }],
};

const policy = {
  rules: [{
    ruleId: 'user-own-read',
    operationId: 'getUser',
    effect: 'ALLOW',
    principal: 'AUTHENTICATED_USER',
    resourceBoundary: 'OWN_RESOURCE',
    certainty: 'CONFIRMED',
    criticality: 'HIGH',
    evidenceKind: 'CODE_RULE',
  }],
  unknownOperationIds: [],
};

describe('J5SecurityContextForm', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('uses an exact stored source and publishes exactly four server claims', async () => {
    const client = api();
    const onContextChange = vi.fn();
    render(<J5SecurityContextForm scope={scope} client={client} onContextChange={onContextChange} />);

    await screen.findByRole('option', { name: /Снимок сервиса пользователей/ });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));

    await waitFor(() => expect(client.createJ5SecurityContext).toHaveBeenCalledWith(
      scope,
      {
        profileId: storedProfile.profileId,
        mode: 'STORED_SOURCE',
        sourceId: storedSource.sourceId,
        idempotencyKey: expect.stringMatching(/^j5-security-context-/),
      },
    ));
    await waitFor(() => expect(onContextChange).toHaveBeenCalledWith(claims));
    expect(claims).toHaveLength(4);
    const sent = (client.createJ5SecurityContext as ReturnType<typeof vi.fn>).mock.calls[0][1];
    expect(JSON.stringify(sent)).not.toMatch(/artifact|receipt|runner|credential|password/i);
  });

  it('sends the exact inline OpenAPI, code and access-policy server form', async () => {
    const client = api({
      findJ5SecurityProfiles: vi.fn().mockResolvedValue([inlineProfile]),
      findJ5SecuritySources: vi.fn().mockResolvedValue([]),
      createJ5SecurityContext: vi.fn().mockResolvedValue(
        capture(inlineProfile, null, 'Комплект API пользователей'),
      ),
    });
    render(<J5SecurityContextForm scope={scope} client={client} onContextChange={vi.fn()} />);

    await screen.findByRole('radio', { name: /Ввести JSON вручную/ });
    fireEvent.change(screen.getByLabelText('Название комплекта материалов J5'), {
      target: { value: 'Комплект API пользователей' },
    });
    fireEvent.change(screen.getByLabelText('Описание API JSON J5'), {
      target: { value: JSON.stringify(openApi) },
    });
    fireEvent.change(screen.getByLabelText('Снимок кода JSON J5'), {
      target: { value: JSON.stringify(code) },
    });
    fireEvent.change(screen.getByLabelText('Правила доступа JSON J5'), {
      target: { value: JSON.stringify(policy) },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));

    await waitFor(() => expect(client.createJ5SecurityContext).toHaveBeenCalledWith(
      scope,
      {
        profileId: inlineProfile.profileId,
        mode: 'INLINE',
        sourceLabel: 'Комплект API пользователей',
        openApi,
        code,
        accessPolicy: policy,
        idempotencyKey: expect.stringMatching(/^j5-security-context-/),
      },
    ));
    expect(screen.queryByLabelText(/адрес исполнителя|пароль|идентификатор артефакта/i)).toBeNull();
  });

  it.each([
    ['другую область', { workspaceId: '51000000-0000-4000-8000-000000000099' }],
    ['другой профиль', { profile: inlineProfile }],
    ['другой источник', { sourceId: '51000000-0000-4000-8000-000000000099' }],
    ['неполный набор материалов', { contextClaims: claims.slice(0, 3) }],
  ])('rejects a capture bound to %s', async (_label, overrides) => {
    const client = api({
      createJ5SecurityContext: vi.fn().mockResolvedValue(capture(
        storedProfile,
        storedSource.sourceId,
        storedSource.label,
        overrides as Partial<J5SecurityContextCapture>,
      )),
    });
    const onContextChange = vi.fn();
    render(<J5SecurityContextForm scope={scope} client={client} onContextChange={onContextChange} />);

    await screen.findByRole('option', { name: /Снимок сервиса пользователей/ });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));

    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(onContextChange).not.toHaveBeenCalledWith(claims);
  });

  it('ignores catalog responses from a previous scope that arrive out of order', async () => {
    const nextScope = {
      ...scope,
      workspaceId: '51000000-0000-4000-8000-000000000090',
      sessionId: '51000000-0000-4000-8000-000000000091',
    };
    let resolveOldProfiles!: (value: J5SecurityProfile[]) => void;
    let resolveOldSources!: (value: J5SecurityStoredSource[]) => void;
    const oldProfiles = new Promise<J5SecurityProfile[]>((resolve) => { resolveOldProfiles = resolve; });
    const oldSources = new Promise<J5SecurityStoredSource[]>((resolve) => { resolveOldSources = resolve; });
    const profileB = { ...storedProfile, profileId: 'profile-b', label: 'Профиль новой области' };
    const client = api({
      findJ5SecurityProfiles: vi.fn()
        .mockReturnValueOnce(oldProfiles)
        .mockResolvedValueOnce([profileB]),
      findJ5SecuritySources: vi.fn()
        .mockReturnValueOnce(oldSources)
        .mockResolvedValueOnce([]),
    });
    const rendered = render(
      <J5SecurityContextForm scope={scope} client={client} onContextChange={vi.fn()} />,
    );
    rendered.rerender(
      <J5SecurityContextForm scope={nextScope} client={client} onContextChange={vi.fn()} />,
    );

    expect(await screen.findByRole('option', { name: profileB.label })).toBeTruthy();
    await act(async () => {
      resolveOldProfiles([{ ...storedProfile, label: 'Устаревший профиль' }]);
      resolveOldSources([storedSource]);
      await Promise.resolve();
    });

    expect(screen.getByRole('option', { name: profileB.label })).toBeTruthy();
    expect(screen.queryByRole('option', { name: 'Устаревший профиль' })).toBeNull();
  });

  it('keeps the same retry key and rejects addresses or credentials in inline JSON', async () => {
    const successful = capture(inlineProfile, null, 'Комплект API пользователей');
    const create = vi.fn()
      .mockRejectedValueOnce(new Error('Временная ошибка'))
      .mockResolvedValueOnce(successful);
    const client = api({
      findJ5SecurityProfiles: vi.fn().mockResolvedValue([inlineProfile]),
      findJ5SecuritySources: vi.fn().mockResolvedValue([]),
      createJ5SecurityContext: create,
    });
    render(<J5SecurityContextForm scope={scope} client={client} onContextChange={vi.fn()} />);
    await screen.findByRole('radio', { name: /Ввести JSON вручную/ });
    fireEvent.change(screen.getByLabelText('Название комплекта материалов J5'), {
      target: { value: 'Комплект API пользователей' },
    });
    fireEvent.change(screen.getByLabelText('Описание API JSON J5'), {
      target: { value: JSON.stringify(openApi) },
    });
    fireEvent.change(screen.getByLabelText('Снимок кода JSON J5'), {
      target: { value: JSON.stringify(code) },
    });
    fireEvent.change(screen.getByLabelText('Правила доступа JSON J5'), {
      target: { value: JSON.stringify(policy) },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));
    expect(await screen.findByText('Временная ошибка')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));
    await waitFor(() => expect(create).toHaveBeenCalledTimes(2));
    expect(create.mock.calls[0][1].idempotencyKey).toBe(create.mock.calls[1][1].idempotencyKey);

    fireEvent.change(screen.getByLabelText('Описание API JSON J5'), {
      target: { value: JSON.stringify({ ...openApi, runnerUrl: 'https://runner.example' }) },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));
    expect((await screen.findByRole('alert')).textContent)
      .toMatch(/без адресов исполнителя и секретов/i);
    expect(create).toHaveBeenCalledTimes(2);
  });

  it('rejects an executor address or secret in the inline source label before a request', async () => {
    const client = api({
      findJ5SecurityProfiles: vi.fn().mockResolvedValue([inlineProfile]),
      findJ5SecuritySources: vi.fn().mockResolvedValue([]),
    });
    render(<J5SecurityContextForm scope={scope} client={client} onContextChange={vi.fn()} />);
    await screen.findByRole('radio', { name: /Ввести JSON вручную/ });
    fireEvent.change(screen.getByLabelText('Название комплекта материалов J5'), {
      target: { value: 'https://runner.example?token=secret' },
    });
    fireEvent.change(screen.getByLabelText('Описание API JSON J5'), {
      target: { value: JSON.stringify(openApi) },
    });
    fireEvent.change(screen.getByLabelText('Снимок кода JSON J5'), {
      target: { value: JSON.stringify(code) },
    });
    fireEvent.change(screen.getByLabelText('Правила доступа JSON J5'), {
      target: { value: JSON.stringify(policy) },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));

    expect((await screen.findByRole('alert')).textContent).toContain(
      'Название комплекта не должно содержать адрес исполнителя или секрет',
    );
    expect(client.createJ5SecurityContext).not.toHaveBeenCalled();
  });

  it('ignores a late capture returned for the previous exact scope', async () => {
    const nextScope: J5SecurityScope = {
      ...scope,
      sessionId: '51000000-0000-4000-8000-000000000090',
      workspaceId: '51000000-0000-4000-8000-000000000091',
    };
    let resolveCapture!: (value: J5SecurityContextCapture) => void;
    const oldCapture = new Promise<J5SecurityContextCapture>((resolve) => {
      resolveCapture = resolve;
    });
    const client = api({
      createJ5SecurityContext: vi.fn().mockReturnValue(oldCapture),
    });
    const onContextChange = vi.fn();
    const rendered = render(
      <J5SecurityContextForm scope={scope} client={client} onContextChange={onContextChange} />,
    );
    await screen.findByRole('option', { name: /Снимок сервиса пользователей/ });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));
    await waitFor(() => expect(client.createJ5SecurityContext).toHaveBeenCalledTimes(1));

    rendered.rerender(
      <J5SecurityContextForm scope={nextScope} client={client} onContextChange={onContextChange} />,
    );
    await waitFor(() => expect(client.findJ5SecurityProfiles).toHaveBeenCalledTimes(2));
    onContextChange.mockClear();
    await act(async () => {
      resolveCapture(capture());
      await Promise.resolve();
    });

    expect(onContextChange).not.toHaveBeenCalledWith(claims);
    expect(screen.queryByText('Материалы J5 подготовлены')).toBeNull();
  });
});
