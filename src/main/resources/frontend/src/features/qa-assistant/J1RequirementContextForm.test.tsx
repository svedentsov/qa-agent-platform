import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J1RequirementContextForm } from './J1RequirementContextForm';
import type {
  ContextClaim,
  CreateJ1RequirementContextRequest,
  J1ApprovedRequirementOption,
  J1RequirementContextCaptureView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j1',
  projectId: '41100000-0000-4000-8000-000000000001',
  sessionId: '41100000-0000-4000-8000-000000000002',
  workspaceId: '41100000-0000-4000-8000-000000000003',
};

const approved: J1ApprovedRequirementOption = {
  requirementId: '41100000-0000-4000-8000-000000000010',
  title: 'Вход по одноразовому коду',
  statement: 'Пользователь входит по действующему одноразовому коду.',
  type: 'FUNCTIONAL',
  priority: 'HIGH',
  sourceType: 'TMS',
  sourceReference: 'REQ-411',
  approvedBy: 'qa-lead',
  approvedAt: '2026-07-13T08:00:00Z',
  updatedAt: '2026-07-13T08:30:00Z',
  acceptanceCriteria: [{
    criterionId: 'AC-LOGIN-1',
    statement: 'Действующий код открывает личный кабинет.',
    verifiable: true,
  }],
  businessRules: ['Код действует пять минут.'],
  openQuestions: [],
  sourceReferences: ['https://requirements.local/REQ-411'],
  canUse: true,
  unavailableReason: '',
};

const unavailable: J1ApprovedRequirementOption = {
  ...approved,
  requirementId: '41100000-0000-4000-8000-000000000011',
  title: 'Черновик восстановления пароля',
  acceptanceCriteria: [],
  canUse: false,
  unavailableReason: 'Нет критериев приёмки',
};

const claim: ContextClaim = {
  kind: 'REQUIREMENT_SNAPSHOT',
  artifactRef: '41100000-0000-4000-8000-000000000021',
  evidenceReceiptRef: '41100000-0000-4000-8000-000000000022',
  schemaVersion: 1,
};

const approvedCapture = (
  overrides: Partial<J1RequirementContextCaptureView> = {},
): J1RequirementContextCaptureView => ({
  captureId: '41100000-0000-4000-8000-000000000020',
  workspaceId: scope.workspaceId,
  sourceKind: 'APPROVED_REQUIREMENT',
  sourceRequirementId: approved.requirementId,
  requirement: {
    requirementId: approved.requirementId,
    title: approved.title,
    statement: approved.statement,
    acceptanceCriteria: approved.acceptanceCriteria,
    businessRules: approved.businessRules,
    openQuestions: approved.openQuestions,
    sourceReferences: approved.sourceReferences,
  },
  requestedBy: 'qa-author',
  artifactHash: 'a'.repeat(64),
  contextClaim: claim,
  capturedAt: '2026-07-13T09:00:00Z',
  createdNew: true,
  ...overrides,
});

const manualCapture = (
  request: CreateJ1RequirementContextRequest,
): J1RequirementContextCaptureView => {
  if (request.source.kind !== 'MANUAL_INPUT') throw new Error('manual source expected');
  return {
    captureId: '41100000-0000-4000-8000-000000000030',
    workspaceId: scope.workspaceId,
    sourceKind: 'MANUAL_INPUT',
    sourceRequirementId: null,
    requirement: {
      requirementId: '41100000-0000-4000-8000-000000000031',
      title: request.source.title,
      statement: request.source.statement,
      acceptanceCriteria: request.source.acceptanceCriteria.map((criterion, index) => ({
        criterionId: `AC-${String(index + 1).padStart(3, '0')}`,
        ...criterion,
      })),
      businessRules: request.source.businessRules,
      openQuestions: request.source.openQuestions,
      sourceReferences: request.source.sourceReferences,
    },
    requestedBy: 'qa-author',
    artifactHash: 'b'.repeat(64),
    contextClaim: claim,
    capturedAt: '2026-07-13T09:10:00Z',
    createdNew: true,
  };
};

const client = (overrides: Partial<QaAssistantClient> = {}) => ({
  listJ1ApprovedRequirements: vi.fn().mockResolvedValue([approved, unavailable]),
  createJ1RequirementContextCapture: vi.fn().mockResolvedValue(approvedCapture()),
  findJ1RequirementContextCapture: vi.fn().mockResolvedValue(approvedCapture({ createdNew: false })),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J1RequirementContextForm', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows why an approved requirement is unavailable and receives only the server-created claim', async () => {
    const api = client();
    const onContextChange = vi.fn();
    render(
      <J1RequirementContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );

    const select = screen.getByLabelText('Утверждённое требование') as HTMLSelectElement;
    await waitFor(() => expect(select.value).toBe(approved.requirementId));
    expect(screen.getByText(/Черновик восстановления пароля: Нет критериев приёмки/)).toBeTruthy();
    expect((screen.getByRole('option', {
      name: /Черновик восстановления пароля/,
    }) as HTMLOptionElement).disabled).toBe(true);
    expect(screen.queryByLabelText(/UUID|квитанц|артефакт/i)).toBeNull();
    onContextChange.mockClear();

    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить требование' }));

    await waitFor(() => expect(api.createJ1RequirementContextCapture).toHaveBeenCalledWith(
      scope,
      {
        source: {
          kind: 'APPROVED_REQUIREMENT',
          requirementId: approved.requirementId,
        },
        idempotencyKey: expect.stringMatching(/^j1-requirement-context-/),
      },
    ));
    const sent = vi.mocked(api.createJ1RequirementContextCapture).mock.calls[0][1] as Record<string, unknown>;
    expect(sent).not.toHaveProperty('artifactRef');
    expect(sent).not.toHaveProperty('evidenceReceiptRef');
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claim));
  });

  it('sends the exact understandable manual fields and requires a verifiable criterion', async () => {
    const create = vi.fn().mockImplementation((
      _scope: QaAssistantScope,
      request: CreateJ1RequirementContextRequest,
    ) => Promise.resolve(manualCapture(request)));
    const api = client({ createJ1RequirementContextCapture: create });
    const onContextChange = vi.fn();
    render(
      <J1RequirementContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Ввести вручную' }));
    fireEvent.change(screen.getByLabelText('Название требования'), {
      target: { value: 'Оплата заказа' },
    });
    fireEvent.change(screen.getByLabelText('Описание требования'), {
      target: { value: 'Оплаченный заказ получает номер операции.' },
    });
    fireEvent.change(screen.getByLabelText('Критерий приёмки 1'), {
      target: { value: 'После успешной оплаты показан номер операции.' },
    });
    fireEvent.change(screen.getByLabelText('Правила требования'), {
      target: { value: 'Сумма больше нуля\nВалюта — рубли' },
    });
    fireEvent.change(screen.getByLabelText('Открытые вопросы требования'), {
      target: { value: 'Как обрабатывать задержку банка?' },
    });
    fireEvent.change(screen.getByLabelText('Ссылки на источники требования'), {
      target: { value: 'https://requirements.local/PAY-1' },
    });
    onContextChange.mockClear();
    const prepare = screen.getByRole('button', { name: 'Проверить и сохранить требование' });
    await waitFor(() => expect((prepare as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(prepare);

    await waitFor(() => expect(create).toHaveBeenCalledWith(scope, {
      source: {
        kind: 'MANUAL_INPUT',
        title: 'Оплата заказа',
        statement: 'Оплаченный заказ получает номер операции.',
        acceptanceCriteria: [{
          statement: 'После успешной оплаты показан номер операции.',
          verifiable: true,
        }],
        businessRules: ['Сумма больше нуля', 'Валюта — рубли'],
        openQuestions: ['Как обрабатывать задержку банка?'],
        sourceReferences: ['https://requirements.local/PAY-1'],
      },
      idempotencyKey: expect.stringMatching(/^j1-requirement-context-/),
    }));
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claim));

    fireEvent.click(screen.getByLabelText('Критерий 1 проверяемый'));
    expect(onContextChange).toHaveBeenLastCalledWith(null);
    expect(screen.queryByText('Снимок требования сохранён')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить требование' }));
    expect((await screen.findByRole('alert')).textContent).toContain(
      'Хотя бы один критерий приёмки должен быть проверяемым',
    );
  });

  it('repeats an uncertain capture with the same key and clears the claim after a source change', async () => {
    const create = vi.fn()
      .mockRejectedValueOnce(new Error('временная ошибка связи'))
      .mockResolvedValueOnce(approvedCapture());
    const api = client({ createJ1RequirementContextCapture: create });
    const onContextChange = vi.fn();
    render(
      <J1RequirementContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );
    const prepare = screen.getByRole('button', { name: 'Проверить и сохранить требование' });
    await waitFor(() => expect((prepare as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(prepare);
    expect((await screen.findByRole('alert')).textContent).toContain('временная ошибка связи');
    fireEvent.click(prepare);
    await waitFor(() => expect(create).toHaveBeenCalledTimes(2));
    expect(create.mock.calls[1][1]).toEqual(create.mock.calls[0][1]);
    await waitFor(() => expect(onContextChange).toHaveBeenLastCalledWith(claim));

    fireEvent.click(screen.getByRole('button', { name: 'Ввести вручную' }));
    expect(onContextChange).toHaveBeenLastCalledWith(null);
    expect(screen.queryByText('Снимок требования сохранён')).toBeNull();
  });

  it('ignores a late approved-requirement response from the previous workspace', async () => {
    const nextScope: QaAssistantScope = {
      tenantId: 'tenant-j1-next',
      projectId: '43100000-0000-4000-8000-000000000001',
      sessionId: '43100000-0000-4000-8000-000000000002',
      workspaceId: '43100000-0000-4000-8000-000000000003',
    };
    const nextApproved: J1ApprovedRequirementOption = {
      ...approved,
      requirementId: '43100000-0000-4000-8000-000000000010',
      title: 'Требование новой рабочей области',
    };
    let resolveOld!: (value: J1ApprovedRequirementOption[]) => void;
    let resolveNew!: (value: J1ApprovedRequirementOption[]) => void;
    const oldResponse = new Promise<J1ApprovedRequirementOption[]>((resolve) => { resolveOld = resolve; });
    const newResponse = new Promise<J1ApprovedRequirementOption[]>((resolve) => { resolveNew = resolve; });
    const api = client({
      listJ1ApprovedRequirements: vi.fn().mockImplementation((exactScope: QaAssistantScope) => (
        exactScope.workspaceId === scope.workspaceId ? oldResponse : newResponse
      )),
    });
    const view = render(
      <J1RequirementContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={vi.fn()}
      />,
    );
    await waitFor(() => expect(api.listJ1ApprovedRequirements).toHaveBeenCalledTimes(1));

    view.rerender(
      <J1RequirementContextForm
        scope={nextScope}
        client={api}
        disabled={false}
        onContextChange={vi.fn()}
      />,
    );
    await waitFor(() => expect(api.listJ1ApprovedRequirements).toHaveBeenCalledTimes(2));
    await act(async () => {
      resolveNew([nextApproved]);
      await Promise.resolve();
    });
    await waitFor(() => expect(
      (screen.getByLabelText('Утверждённое требование') as HTMLSelectElement).value,
    ).toBe(nextApproved.requirementId));

    await act(async () => {
      resolveOld([approved]);
      await Promise.resolve();
    });
    expect((screen.getByLabelText('Утверждённое требование') as HTMLSelectElement).value)
      .toBe(nextApproved.requirementId);
  });

  it('ignores a late capture returned for the previous exact scope', async () => {
    const nextScope: QaAssistantScope = {
      ...scope,
      tenantId: 'tenant-j1-next',
      sessionId: '44100000-0000-4000-8000-000000000002',
      workspaceId: '44100000-0000-4000-8000-000000000003',
    };
    let resolveCapture!: (value: J1RequirementContextCaptureView) => void;
    const oldCapture = new Promise<J1RequirementContextCaptureView>((resolve) => {
      resolveCapture = resolve;
    });
    const api = client({
      createJ1RequirementContextCapture: vi.fn().mockReturnValue(oldCapture),
    });
    const onContextChange = vi.fn();
    const rendered = render(
      <J1RequirementContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );
    const prepare = screen.getByRole('button', { name: 'Проверить и сохранить требование' });
    await waitFor(() => expect((prepare as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(prepare);
    await waitFor(() => expect(api.createJ1RequirementContextCapture).toHaveBeenCalledTimes(1));

    rendered.rerender(
      <J1RequirementContextForm
        scope={nextScope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );
    await waitFor(() => expect(api.listJ1ApprovedRequirements).toHaveBeenCalledTimes(2));
    onContextChange.mockClear();
    await act(async () => {
      resolveCapture(approvedCapture());
      await Promise.resolve();
    });

    expect(onContextChange).not.toHaveBeenCalledWith(claim);
    expect(screen.queryByText('Снимок требования сохранён')).toBeNull();
  });

  it('rejects a substituted requirement capture from the server', async () => {
    const api = client({
      createJ1RequirementContextCapture: vi.fn().mockResolvedValue(approvedCapture({
        requirement: {
          ...approvedCapture().requirement,
          title: 'Другое требование',
        },
      })),
    });
    const onContextChange = vi.fn();
    render(
      <J1RequirementContextForm
        scope={scope}
        client={api}
        disabled={false}
        onContextChange={onContextChange}
      />,
    );
    const prepare = screen.getByRole('button', { name: 'Проверить и сохранить требование' });
    await waitFor(() => expect((prepare as HTMLButtonElement).disabled).toBe(false));
    onContextChange.mockClear();
    fireEvent.click(prepare);

    expect((await screen.findByRole('alert')).textContent).toContain(
      'Сервер не подтвердил точный снимок требования J1',
    );
    expect(onContextChange).not.toHaveBeenCalledWith(claim);
  });
});
