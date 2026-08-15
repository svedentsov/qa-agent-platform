import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ConfirmationDialogHost } from '../../components/confirmation';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import type {
  PushGlobalEvaluatorContentV1,
  PushGlobalEvaluatorDetailV1,
  PushGlobalEvaluatorEnvelope,
  PushGlobalEvaluatorVersionV1,
} from './pushGlobalEvaluatorApi';

const mocks = vi.hoisted(() => ({
  detail: vi.fn(),
  version: vi.fn(),
  preview: vi.fn(),
  createVersion: vi.fn(),
  moveLabel: vi.fn(),
  activate: vi.fn(),
}));

vi.mock('./pushGlobalEvaluatorApi', () => ({
  getGlobalPushEvaluator: mocks.detail,
  getGlobalPushEvaluatorVersion: mocks.version,
  previewGlobalPushEvaluator: mocks.preview,
  createGlobalPushEvaluatorVersion: mocks.createVersion,
  moveGlobalPushEvaluatorLabel: mocks.moveLabel,
  activateGlobalPushEvaluator: mocks.activate,
  createGlobalPushEvaluatorIdempotencyKey: (operation: string) => `test-${operation}`,
}));

const timestamp = '2026-08-10T12:00:00Z';

const content = (objective: string): PushGlobalEvaluatorContentV1 => ({
  contentVersion: 'push-evaluator-template-content-v2',
  objective,
  applicability: ['APPLICABLE'],
  violationCriteria: ['Найдено доказанное нарушение.'],
  compliantCriteria: ['Нарушение не найдено.'],
  exclusions: ['Не додумывать факты.'],
  exceptions: [],
  requiredContext: [],
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  examples: [
    {
      kind: 'COMPLIANT',
      title: 'Заказ готов',
      description: 'Откройте приложение',
      context: {},
      expectedOutcome: 'COMPLIANT',
      expectedReasonCodes: ['RULE_COMPLIANT'],
      expectedEvidence: [],
      expectedScore: null,
      expectedReason: null,
    },
    {
      kind: 'VIOLATION',
      title: 'Случайная тема',
      description: 'Прогноз погоды',
      context: {},
      expectedOutcome: 'VIOLATION',
      expectedReasonCodes: ['RULE_VIOLATION_OBSERVED'],
      expectedEvidence: [{ field: 'title', exactExcerpt: 'Случайная тема' }],
      expectedScore: null,
      expectedReason: null,
    },
    {
      kind: 'NEAR_MISS',
      title: 'Новости заказа',
      description: 'Есть и посторонняя тема',
      context: {},
      expectedOutcome: 'MINOR_DEVIATION',
      expectedReasonCodes: ['MINOR_DEVIATION_OBSERVED'],
      expectedEvidence: [],
      expectedScore: null,
      expectedReason: null,
    },
  ],
  rendererConfiguration: {
    configurationVersion: 'push-evaluator-template-renderer-configuration-v1',
    promptTemplate: [
      '{{evaluatorCode}}',
      '{{objective}}',
      '{{applicability}}',
      '{{violationCriteria}}',
      '{{compliantCriteria}}',
      '{{exclusions}}',
      '{{exceptions}}',
      '{{requiredContext}}',
      '{{missingContextDecision}}',
      '{{examples}}',
    ].join('\n'),
    listItemTemplate: '— {{item}}',
    emptyListText: '— Нет.',
    exampleTemplate: '{{kind}} {{title}} {{description}} {{context}} {{expectedOutcome}} {{reasonCodes}} {{evidence}}',
    contextEntryTemplate: '{{key}}={{value}}',
    evidenceTemplate: '{{field}}={{exactExcerpt}}',
    missingContextDecisions: {
      noContextRequired: 'Решить по сообщению',
      notApplicable: 'COMPLIANT',
      review: 'REVIEW',
      reviewFactCheck: 'REVIEW',
      deferred: 'REVIEW',
    },
    anchorTemplate: null,
  },
});

const definition = (evaluatorCode: string, versionId: string) => ({
  evaluatorCode,
  familyCode: 'CONTENT',
  label: `Шаблон ${evaluatorCode}`,
  description: `Описание ${evaluatorCode}`,
  lifecycleState: 'ACTIVE' as const,
  definitionRevision: 1,
  currentVersionId: versionId,
  productionVersionId: versionId,
  updatedAt: timestamp,
});

const detail = (
  evaluatorCode: string,
  versionId: string,
): PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1> => ({
  etag: `"push-global-evaluator-${evaluatorCode}-1"`,
  resource: {
    contractVersion: 'push-global-evaluator-contract-v1',
    definition: definition(evaluatorCode, versionId),
    versions: [{
      versionId,
      version: 1,
      baseVersionId: null,
      contentDigest: 'a'.repeat(64),
      promptDigest: 'b'.repeat(64),
      current: true,
      production: true,
      createdBy: 'test-user',
      createdAt: timestamp,
    }],
  },
});

const version = (
  evaluatorCode: string,
  versionId: string,
  options: {
    versionNumber?: number;
    current?: boolean;
    production?: boolean;
  } = {},
): PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1> => ({
  etag: `"push-global-evaluator-${evaluatorCode}-1"`,
  resource: {
    contractVersion: 'push-global-evaluator-contract-v1',
    evaluatorCode,
    familyCode: 'CONTENT',
    label: `Шаблон ${evaluatorCode}`,
    description: `Описание ${evaluatorCode}`,
    lifecycleState: 'ACTIVE',
    definitionRevision: 1,
    versionId,
    version: options.versionNumber ?? 1,
    baseVersionId: null,
    content: content(`Цель ${evaluatorCode}`),
    compiledPrompt: `Compiled ${evaluatorCode}`,
    contentDigest: 'a'.repeat(64),
    promptDigest: 'b'.repeat(64),
    modelConfiguration: { temperature: 0, maxOutputTokens: 512 },
    runtimeConfiguration: {
      configurationVersion: 'push-configurable-evaluator-runtime-v1',
      mechanism: 'LLM',
      inputs: [
        { name: 'title', source: 'TITLE', required: true },
        { name: 'description', source: 'DESCRIPTION', required: true },
      ],
      output: {
        schemaVersion: 'configurable-evaluator-v1',
        allowedOutcomes: ['COMPLIANT', 'VIOLATION'],
        evidenceRequired: true,
      },
      failureAction: 'MARK_FAILED',
    },
    lintIssues: [],
    current: options.current ?? true,
    production: options.production ?? true,
    createdBy: 'test-user',
    createdAt: timestamp,
  },
});

const renderEditor = (
  evaluatorCode = 'CHECK_A',
  evaluatorVersionId = '10000000-0000-4000-8000-000000000001',
  callbacks: {
    onEvaluatorVersionChange?: (versionId: string) => void;
    onDirtyChange?: (dirty: boolean) => void;
    onEvaluatorChanged?: () => void;
  } = {},
) => render(
  <>
    <ConfirmationDialogHost />
    <PushGlobalEvaluatorEditor
      evaluatorCode={evaluatorCode}
      evaluatorVersionId={evaluatorVersionId}
      {...callbacks}
    />
  </>,
);

describe('PushGlobalEvaluatorCatalogPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.detail.mockImplementation(async (evaluatorCode: string) => (
      evaluatorCode === 'CHECK_A'
        ? detail('CHECK_A', '10000000-0000-4000-8000-000000000001')
        : detail('CHECK_B', '20000000-0000-4000-8000-000000000002')
    ));
    mocks.version.mockImplementation(async (
      evaluatorCode: string,
      versionId: string,
    ) => {
      const expected = evaluatorCode === 'CHECK_A'
        ? '10000000-0000-4000-8000-000000000001'
        : '20000000-0000-4000-8000-000000000002';
      if (versionId !== expected) throw new Error('version belongs to another template');
      return version(evaluatorCode, versionId);
    });
    mocks.preview.mockImplementation(async (_code: string, request: {
      content: PushGlobalEvaluatorContentV1;
      runtimeConfiguration: PushGlobalEvaluatorVersionV1['runtimeConfiguration'];
    }) => ({
      contractVersion: 'push-global-evaluator-contract-v1',
      content: request.content,
      compiledPrompt: `Preview: ${request.content.objective}`,
      contentDigest: 'c'.repeat(64),
      promptDigest: 'd'.repeat(64),
      lintIssues: [],
    }));
  });

  afterEach(cleanup);

  it('не запрашивает versionId предыдущего шаблона при смене координат редактора', async () => {
    const view = renderEditor();

    await screen.findByDisplayValue('Цель CHECK_A');
    view.rerender(
      <>
        <ConfirmationDialogHost />
        <PushGlobalEvaluatorEditor
          evaluatorCode="CHECK_B"
          evaluatorVersionId="20000000-0000-4000-8000-000000000002"
        />
      </>,
    );

    await screen.findByDisplayValue('Цель CHECK_B');
    expect(mocks.version).toHaveBeenCalledWith(
      'CHECK_B',
      '20000000-0000-4000-8000-000000000002',
    );
    expect(mocks.version).not.toHaveBeenCalledWith(
      'CHECK_B',
      '10000000-0000-4000-8000-000000000001',
    );
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('нормализует неизвестную координату на точную текущую версию', async () => {
    const onEvaluatorVersionChange = vi.fn();
    renderEditor(
      'CHECK_A',
      '90000000-0000-4000-8000-000000000009',
      { onEvaluatorVersionChange },
    );
    await screen.findByDisplayValue('Цель CHECK_A');

    await waitFor(() => expect(onEvaluatorVersionChange).toHaveBeenCalledWith(
      '10000000-0000-4000-8000-000000000001',
    ));
    expect(mocks.version).toHaveBeenCalledWith(
      'CHECK_A',
      '10000000-0000-4000-8000-000000000001',
    );
    expect(screen.getByRole('region', { name: 'Редактор глобальной проверки' })).toBeTruthy();
    expect(screen.queryByText('CHECK_B', { exact: true })).toBeNull();
  });

  it('показывает точный UUID и digest выбранной глобальной версии', async () => {
    const versionId = '10000000-0000-4000-8000-000000000001';
    renderEditor('CHECK_A', versionId);

    await screen.findByDisplayValue('Цель CHECK_A');
    const identity = screen.getByRole('group', {
      name: 'Идентификаторы глобальной версии',
    });
    expect(identity.textContent).toContain(versionId);
    expect(identity.textContent).toContain('b'.repeat(64));
  });

  it('не теряет изменённый шаблон при выборе исторической версии', async () => {
    const currentId = '10000000-0000-4000-8000-000000000001';
    const historicalId = '10000000-0000-4000-8000-000000000009';
    const currentDetail = detail('CHECK_A', currentId);
    currentDetail.resource.versions = [
      { ...currentDetail.resource.versions[0], version: 2 },
      {
        ...currentDetail.resource.versions[0],
        versionId: historicalId,
        version: 1,
        baseVersionId: null,
        current: false,
        production: false,
      },
    ];
    mocks.detail.mockResolvedValue(currentDetail);
    mocks.version.mockImplementation(async (evaluatorCode: string, versionId: string) => (
      versionId === historicalId
        ? version(evaluatorCode, versionId, {
          versionNumber: 1,
          current: false,
          production: false,
        })
        : version(evaluatorCode, versionId, { versionNumber: 2 })
    ));

    renderEditor('CHECK_A', currentId);
    const objective = await screen.findByDisplayValue('Цель CHECK_A');
    fireEvent.change(objective, { target: { value: 'Несохранённая цель' } });

    fireEvent.change(screen.getByLabelText('Версия'), {
      target: { value: historicalId },
    });
    expect(await screen.findByRole('alertdialog', { name: 'Закрыть без сохранения?' }))
      .toBeTruthy();
    expect(screen.getByDisplayValue('Несохранённая цель')).toBeTruthy();
    expect(mocks.version).not.toHaveBeenCalledWith(
      'CHECK_A',
      historicalId,
    );
  });

  it('переводит категориальный шаблон в числовую rubric v3 и строит точный preview', async () => {
    renderEditor();
    await screen.findByDisplayValue('Цель CHECK_A');

    fireEvent.click(screen.getByRole('button', { name: 'Перевести в числовую рубрику' }));
    expect(screen.getByRole('heading', { name: 'Числовая рубрика judge' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Шкала и якоря' })).toBeTruthy();
    expect((screen.getByLabelText('Режим шкалы') as HTMLSelectElement).value)
      .toBe('CONTINUOUS');
    expect(screen.getAllByLabelText(/Значение якоря/u)).toHaveLength(5);

    fireEvent.change(screen.getByLabelText('Точное определение метрики'), {
      target: { value: 'Измерь релевантность текста цели сообщения.' },
    });
    fireEvent.change(screen.getByLabelText('Разрешённые исключения'), {
      target: { value: 'Солёненького без явного алкоголя — соответствие.' },
    });
    fireEvent.change(screen.getByLabelText('Типы проектных справочников'), {
      target: { value: 'LEGAL_REFERENCE\nPRODUCT_CATALOG' },
    });
    fireEvent.change(screen.getByLabelText('Пустой список'), {
      target: { value: '— Пусто.' },
    });
    expect(screen.queryByLabelText('Ожидаемый результат')).toBeNull();
    expect(screen.getAllByLabelText('Ожидаемый score').map(input => (
      (input as HTMLInputElement).value
    ))).toEqual(['1', '0', '0.5']);
    fireEvent.click(screen.getByRole('button', { name: 'Preview и lint' }));

    await waitFor(() => expect(mocks.preview).toHaveBeenCalledTimes(1));
    expect(mocks.preview.mock.calls[0][1]).toMatchObject({
      runtimeConfiguration: {
        configurationVersion: 'push-configurable-evaluator-runtime-v2',
        output: {
          schemaVersion: 'configurable-evaluator-score-v2',
          scoreScale: {
            scaleVersion: 'push-evaluator-score-scale-v2',
            mode: 'CONTINUOUS',
            allowedValues: [],
          },
        },
      },
      content: {
      exceptions: ['Солёненького без явного алкоголя — соответствие.'],
      requiredReferenceTypes: ['LEGAL_REFERENCE', 'PRODUCT_CATALOG'],
      contentVersion: 'push-evaluator-template-content-v3',
      numericRubric: {
        metricDefinition: 'Измерь релевантность текста цели сообщения.',
      },
      rendererConfiguration: { emptyListText: '— Пусто.' },
      examples: [
        { kind: 'GOOD', expectedOutcome: null, expectedScore: 1 },
        { kind: 'BAD', expectedOutcome: null, expectedScore: 0 },
        { kind: 'BOUNDARY', expectedOutcome: null, expectedScore: 0.5 },
      ],
      },
    });
    expect(await screen.findByText('Preview построен, ошибок lint нет.')).toBeTruthy();
    expect(screen.getAllByText('Preview: Цель CHECK_A', { exact: true }))
      .toHaveLength(2);
    expect(screen.getByText('Изменения относительно v1')).toBeTruthy();
  });
});
