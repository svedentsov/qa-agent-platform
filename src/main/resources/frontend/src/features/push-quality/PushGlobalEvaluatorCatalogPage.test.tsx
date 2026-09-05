import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ConfirmationDialogHost } from '../../components/confirmation';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import { ApiError } from '../../api';
import type {
  PushGlobalEvaluatorContentV1,
  PushGlobalEvaluatorDetailV1,
  PushGlobalEvaluatorEnvelope,
  PushGlobalEvaluatorVersionV1,
} from './pushGlobalEvaluatorApi';

const mocks = vi.hoisted(() => ({
  detail: vi.fn(),
  version: vi.fn(),
  update: vi.fn(),
  createVersion: vi.fn(),
  moveLabel: vi.fn(),
  activate: vi.fn(),
  projectDetail: vi.fn(),
  projectVersion: vi.fn(),
}));

vi.mock('./pushGlobalEvaluatorApi', () => ({
  getGlobalPushEvaluator: mocks.detail,
  getGlobalPushEvaluatorVersion: mocks.version,
  getProjectPushEvaluatorDefinition: mocks.projectDetail,
  getProjectPushEvaluatorDefinitionVersion: mocks.projectVersion,
  updateGlobalPushEvaluator: mocks.update,
  createGlobalPushEvaluatorVersion: mocks.createVersion,
  moveGlobalPushEvaluatorLabel: mocks.moveLabel,
  activateGlobalPushEvaluator: mocks.activate,
  createGlobalPushEvaluatorIdempotencyKey: (operation: string) => `test-${operation}`,
}));

vi.mock('./PushEvaluatorInstructionEditor', () => ({
  PushEvaluatorInstructionEditor: ({
    value,
    readOnly,
    onChange,
  }: {
    value: string;
    readOnly?: boolean;
    onChange: (value: string) => void;
  }) => (
    <textarea
      aria-label="Инструкция"
      value={value}
      readOnly={readOnly}
      onChange={event => onChange(event.target.value)}
    />
  ),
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
    additionalInstructions: null,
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

const legacyLiteralNumericContent = (
  objective: string,
): PushGlobalEvaluatorContentV1 => {
  const base = content(objective);
  return {
    ...base,
    contentVersion: 'push-evaluator-template-content-v3',
    violationCriteria: [],
    compliantCriteria: [],
    examples: [
      { ...base.examples[0], kind: 'GOOD', expectedOutcome: null,
        expectedReasonCodes: [], expectedScore: 1, expectedReason: 'Соответствует.' },
      { ...base.examples[1], kind: 'BAD', expectedOutcome: null,
        expectedReasonCodes: [], expectedScore: 0, expectedReason: 'Не соответствует.' },
      { ...base.examples[2], kind: 'BOUNDARY', expectedOutcome: null,
        expectedReasonCodes: [], expectedScore: 0.5, expectedReason: 'Пограничный случай.' },
    ],
    rendererConfiguration: {
      ...base.rendererConfiguration!,
      configurationVersion: 'push-evaluator-template-renderer-configuration-v2',
      promptTemplate: 'ЦЕЛЬНАЯ ИНСТРУКЦИЯ БЕЗ PLACEHOLDERS.',
      anchorTemplate: '{{value}} — {{label}}: {{description}}',
    },
    numericRubric: {
      rubricVersion: 'push-evaluator-numeric-rubric-v1',
      judgeRole: 'Эксперт.',
      metricDefinition: objective,
      allowedInputs: ['title', 'description'],
      procedure: ['Сопоставьте текст с критерием.'],
      highScoreCriteria: ['Критерий выполнен.'],
      lowScoreCriteria: ['Критерий не выполнен.'],
      reasonPolicy: 'Одно русское предложение.',
      evidencePolicy: 'Точная цитата при снижении.',
    },
  };
};

const uncalibratedV5Content = (
  objective: string,
): PushGlobalEvaluatorContentV1 => {
  const base = legacyLiteralNumericContent(objective);
  return {
    ...base,
    contentVersion: 'push-evaluator-template-content-v5',
    examples: [],
    sourceTrace: {
      traceVersion: 'push-evaluator-source-trace-v1',
      sourceClauseIds: ['PUSH-001'],
      sourceDigests: ['c'.repeat(64)],
      scopeStatement: 'Synthetic source scope for contract coverage.',
      contributionOwner: 'synthetic-test',
      overlapExclusions: [],
    },
    rendererConfiguration: {
      ...base.rendererConfiguration!,
      configurationVersion: 'push-evaluator-template-renderer-configuration-v3',
      promptTemplate: '{{additionalInstructions}}',
      additionalInstructions: 'Synthetic instruction for contract coverage.',
    },
  };
};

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
    numericLegacy?: boolean;
    uncalibratedV5?: boolean;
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
    content: options.uncalibratedV5
      ? uncalibratedV5Content(`Цель ${evaluatorCode}`)
      : options.numericLegacy
      ? legacyLiteralNumericContent(`Цель ${evaluatorCode}`)
      : content(`Цель ${evaluatorCode}`),
    compiledPrompt: `Compiled ${evaluatorCode}`,
    contentDigest: 'a'.repeat(64),
    promptDigest: 'b'.repeat(64),
    modelConfiguration: { temperature: 0, maxOutputTokens: 512 },
    runtimeConfiguration: options.numericLegacy || options.uncalibratedV5 ? {
      configurationVersion: 'push-configurable-evaluator-runtime-v2',
      mechanism: 'LLM',
      inputs: [
        { name: 'title', source: 'TITLE', required: true },
        { name: 'description', source: 'DESCRIPTION', required: true },
      ],
      output: {
        schemaVersion: 'configurable-evaluator-score-v2',
        allowedOutcomes: [],
        evidenceRequired: true,
        scoreScale: {
          scaleVersion: 'push-evaluator-score-scale-v2',
          direction: 'HIGHER_IS_BETTER',
          mode: 'CONTINUOUS',
          allowedValues: [],
          anchors: [
            { value: 0, label: 'Нет', description: 'Не соответствует.' },
            { value: 0.5, label: 'Частично', description: 'Погранично.' },
            { value: 1, label: 'Да', description: 'Соответствует.' },
          ],
        },
      },
      failureAction: 'MARK_FAILED',
    } : {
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
    onSelectedVersionSummaryChange?: (
      version: PushGlobalEvaluatorDetailV1['versions'][number] | null,
    ) => void;
    onDirtyChange?: (dirty: boolean) => void;
    onEvaluatorChanged?: () => void;
    onSaveVersionReady?: (save: (() => Promise<string | null>) | null) => void;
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
    mocks.update.mockImplementation(async (
      evaluatorCode: string,
      _etag: string,
      body: { label: string; description: string },
    ) => {
      const updated = detail(
        evaluatorCode,
        evaluatorCode === 'CHECK_A'
          ? '10000000-0000-4000-8000-000000000001'
          : '20000000-0000-4000-8000-000000000002',
      );
      updated.resource.definition = {
        ...updated.resource.definition,
        ...body,
        definitionRevision: 2,
      };
      updated.etag = `"push-global-evaluator-${evaluatorCode}-2"`;
      return updated;
    });
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('exposes a single-flight save returning the exact created VID and unregisters on unmount', async () => {
    const base = '10000000-0000-4000-8000-000000000001', createdId = '10000000-0000-4000-8000-000000000003';
    const created = version('CHECK_A', createdId, { numericLegacy: true, versionNumber: 3 });
    mocks.version.mockImplementation(async (_code: string, vid: string) => version('CHECK_A', vid, { numericLegacy: true }));
    let resolve!: (value: typeof created) => void;
    mocks.createVersion.mockImplementation(() => new Promise(done => { resolve = done; }));
    let externalSave: (() => Promise<string | null>) | null = null;
    const onVersion = vi.fn(), registration = vi.fn((save: typeof externalSave) => { externalSave = save; });
    const view = renderEditor('CHECK_A', base, { onSaveVersionReady: registration, onEvaluatorVersionChange: onVersion });
    await screen.findByLabelText('Инструкция');
    fireEvent.change(screen.getByLabelText('Инструкция'), { target: { value: 'Новая цельная инструкция.' } });
    let first!: Promise<string | null>, duplicate!: Promise<string | null>;
    act(() => { first = externalSave!(); duplicate = externalSave!(); });
    expect(mocks.createVersion).toHaveBeenCalledTimes(1);
    await expect(duplicate).resolves.toBeNull();
    mocks.detail.mockResolvedValue(detail('CHECK_A', createdId));
    await act(async () => { resolve(created); expect(await first).toBe(createdId); });
    expect(onVersion).toHaveBeenCalledWith(createdId);
    view.unmount(); expect(registration).toHaveBeenLastCalledWith(null);
  });

  it('exposed save returns null after transport failure and reuses the version-create key', async () => {
    const base = '10000000-0000-4000-8000-000000000001';
    mocks.version.mockResolvedValue(version('CHECK_A', base, { numericLegacy: true }));
    mocks.createVersion.mockRejectedValue(new TypeError('network'));
    let save: (() => Promise<string | null>) | null = null;
    renderEditor('CHECK_A', base, { onSaveVersionReady: callback => { save = callback; } });
    await screen.findByLabelText('Инструкция');
    fireEvent.change(screen.getByLabelText('Инструкция'), { target: { value: 'Новая инструкция.' } });
    await act(async () => { expect(await save!()).toBeNull(); });
    await act(async () => { expect(await save!()).toBeNull(); });
    expect(mocks.createVersion).toHaveBeenCalledTimes(2);
    expect(mocks.createVersion.mock.calls[1]).toEqual(mocks.createVersion.mock.calls[0]);
  });

  it('reads a project projection without global admin endpoints or write controls', async () => {
    const versionId = '10000000-0000-4000-8000-000000000001';
    mocks.projectDetail.mockResolvedValue(detail('CHECK_A', versionId));
    mocks.projectVersion.mockResolvedValue(version('CHECK_A', versionId));
    render(<PushGlobalEvaluatorEditor evaluatorCode="CHECK_A" evaluatorVersionId={versionId}
      readOnly readProjectId="project-reader" surface="page" />);
    expect(await screen.findByLabelText('Инструкция')).toHaveProperty('readOnly', true);
    expect(screen.getByRole('textbox', { name: 'Название' })).toHaveProperty('readOnly', true);
    expect(mocks.projectDetail).toHaveBeenCalledWith('project-reader', 'CHECK_A');
    expect(mocks.projectVersion).toHaveBeenCalledWith('project-reader', 'CHECK_A', versionId);
    expect(mocks.detail).not.toHaveBeenCalled();
    expect(mocks.version).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: 'Создать версию' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Сохранить сведения' })).toBeNull();
    expect(screen.getByText('Сохранённая конфигурация версии v1')).toBeTruthy();
  });

  it('does not discard the instruction draft when metadata is saved', async () => {
    renderEditor();
    fireEvent.change(await screen.findByLabelText('Инструкция'), { target: { value: 'Несохранённая новая инструкция' } });
    fireEvent.change(screen.getByRole('textbox', { name: 'Название' }), { target: { value: 'Новое название' } });
    const count = mocks.version.mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить сведения' }));
    await screen.findByText('Название и описание сохранены.');
    expect(screen.getByLabelText('Инструкция')).toHaveProperty('value', 'Несохранённая новая инструкция');
    expect(mocks.version).toHaveBeenCalledTimes(count);
  });

  it('preserves all local fields when conflict recovery is cancelled or its read fails, then explicitly loads the winner', async () => {
    const base = '10000000-0000-4000-8000-000000000001', winner = '10000000-0000-4000-8000-000000000003';
    mocks.version.mockResolvedValue(version('CHECK_A', base, { numericLegacy: true }));
    mocks.createVersion.mockRejectedValue(new ApiError(412, {}, 'Revision conflict'));
    const onVersion = vi.fn();
    renderEditor('CHECK_A', base, { onEvaluatorVersionChange: onVersion });
    fireEvent.change(await screen.findByLabelText('Инструкция'), { target: { value: 'Локальная инструкция после конфликта' } });
    fireEvent.click(screen.getByRole('button', { name: 'Создать версию' }));
    await screen.findByText('Проверка изменена в другой сессии');
    fireEvent.change(screen.getByRole('textbox', { name: 'Название' }), { target: { value: 'Локальное название' } });
    const reads = mocks.detail.mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: 'Загрузить актуальную версию' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Оставить мой черновик' }));
    expect(mocks.detail).toHaveBeenCalledTimes(reads);
    expect(screen.getByLabelText('Инструкция')).toHaveProperty('value', 'Локальная инструкция после конфликта');
    mocks.detail.mockResolvedValue(detail('CHECK_A', winner));
    mocks.version.mockRejectedValueOnce(new TypeError('offline during recovery'));
    fireEvent.click(screen.getByRole('button', { name: 'Загрузить актуальную версию' }));
    const confirm = await screen.findByRole('alertdialog', { name: 'Загрузить актуальную версию?' });
    fireEvent.click(within(confirm).getByRole('button', { name: 'Загрузить актуальную версию' }));
    await waitFor(() => expect(mocks.version).toHaveBeenLastCalledWith('CHECK_A', winner));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Загрузить актуальную версию' })).toHaveProperty('disabled', false));
    expect(screen.getByLabelText('Инструкция')).toHaveProperty('value', 'Локальная инструкция после конфликта');
    expect(screen.getByRole('textbox', { name: 'Название' })).toHaveProperty('value', 'Локальное название');
    mocks.version.mockResolvedValue(version('CHECK_A', winner, { numericLegacy: true }));
    fireEvent.click(screen.getByRole('button', { name: 'Загрузить актуальную версию' }));
    const nextConfirm = await screen.findByRole('alertdialog', { name: 'Загрузить актуальную версию?' });
    fireEvent.click(within(nextConfirm).getByRole('button', { name: 'Загрузить актуальную версию' }));
    await screen.findByText('Актуальная версия загружена. Локальные изменения не переносились и не отправлялись на сервер.');
    expect(onVersion).toHaveBeenLastCalledWith(winner);
    expect(screen.getByLabelText('Инструкция')).not.toHaveProperty('value', 'Локальная инструкция после конфликта');
    expect(screen.queryByText('Проверка изменена в другой сессии')).toBeNull();
    expect(mocks.createVersion).toHaveBeenCalledTimes(1);
    expect(mocks.update).not.toHaveBeenCalled();
  });

  it('keeps an edit when its parent changes a navigation callback', async () => {
    const view = renderEditor();
    fireEvent.change(await screen.findByLabelText('Инструкция'), { target: { value: 'Черновик между вкладками' } });
    const count = mocks.detail.mock.calls.length;
    view.rerender(<><ConfirmationDialogHost /><PushGlobalEvaluatorEditor evaluatorCode="CHECK_A" evaluatorVersionId="10000000-0000-4000-8000-000000000001"
      onEvaluatorVersionChange={() => undefined} /></>);
    expect(screen.getByLabelText('Инструкция')).toHaveProperty('value', 'Черновик между вкладками');
    expect(mocks.detail).toHaveBeenCalledTimes(count);
  });

  it('не запрашивает versionId предыдущего шаблона при смене координат редактора', async () => {
    const view = renderEditor();

    await screen.findByLabelText('Инструкция');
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

  it('передаёт выбранный номер версии в заголовок панели', async () => {
    const onSelectedVersionSummaryChange = vi.fn();
    renderEditor(
      'CHECK_A',
      '10000000-0000-4000-8000-000000000001',
      { onSelectedVersionSummaryChange },
    );

    await screen.findByDisplayValue('Цель CHECK_A');
    await waitFor(() => expect(onSelectedVersionSummaryChange).toHaveBeenCalledWith(
      expect.objectContaining({
        versionId: '10000000-0000-4000-8000-000000000001',
        version: 1,
      }),
    ));
  });

  it('скрывает служебные идентификаторы и ревизию выбранной версии', async () => {
    const versionId = '10000000-0000-4000-8000-000000000001';
    renderEditor('CHECK_A', versionId);

    await screen.findByDisplayValue('Цель CHECK_A');
    expect(screen.queryByRole('group', {
      name: 'Идентификаторы глобальной версии',
    })).toBeNull();
    expect(screen.queryByText('UUID версии')).toBeNull();
    expect(screen.queryByText('Хеш промпта')).toBeNull();
    expect(screen.queryByText(/ревизия\s+\d+/u)).toBeNull();
    expect(document.body.textContent).not.toContain(versionId);
    expect(document.body.textContent).not.toContain('b'.repeat(64));
  });

  it('редактирует и отдельно сохраняет название и описание проверки', async () => {
    renderEditor();

    const name = await screen.findByRole('textbox', { name: 'Название' });
    const description = screen.getByRole('textbox', { name: 'Описание' });

    expect((name as HTMLInputElement).value).toBe('Шаблон CHECK_A');
    expect((description as HTMLTextAreaElement).value).toBe('Описание CHECK_A');
    expect((name as HTMLInputElement).readOnly).toBe(false);
    expect((description as HTMLTextAreaElement).readOnly).toBe(false);
    expect(screen.getByRole('region', { name: 'Название и описание' })).toBeTruthy();

    const save = screen.getByRole('button', { name: 'Сохранить сведения' });
    expect((save as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(name, { target: { value: '  Новое название  ' } });
    fireEvent.change(description, { target: { value: '  Новое описание  ' } });
    expect((save as HTMLButtonElement).disabled).toBe(false);

    fireEvent.click(save);
    await waitFor(() => expect(mocks.update).toHaveBeenCalledWith(
      'CHECK_A',
      '"push-global-evaluator-CHECK_A-1"',
      {
        label: 'Новое название',
        description: 'Новое описание',
      },
    ));
    expect(await screen.findByDisplayValue('Новое название')).toBeTruthy();
    expect(screen.getByDisplayValue('Новое описание')).toBeTruthy();
    expect(screen.getByText('Название и описание сохранены.')).toBeTruthy();
    expect((save as HTMLButtonElement).disabled).toBe(true);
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
    const instruction = await screen.findByDisplayValue('Цель CHECK_A');
    fireEvent.change(instruction, {
      target: { value: 'Несохранённая инструкция' },
    });

    fireEvent.change(screen.getByLabelText('Версия'), {
      target: { value: historicalId },
    });
    expect(await screen.findByRole('alertdialog', { name: 'Сменить версию без сохранения?' }))
      .toBeTruthy();
    expect(screen.getByDisplayValue('Несохранённая инструкция')).toBeTruthy();
    expect(mocks.version).not.toHaveBeenCalledWith(
      'CHECK_A',
      historicalId,
    );
  });

  it('переводит категориальный шаблон в числовую rubric v3 с единой инструкцией', async () => {
    renderEditor();
    await screen.findByDisplayValue('Цель CHECK_A');

    fireEvent.click(screen.getByRole('button', { name: 'Перевести в числовую рубрику' }));
    expect(screen.queryByText(
      'Единая инструкция готова к редактированию',
    )).toBeNull();
    expect((screen.getByLabelText('Инструкция') as HTMLTextAreaElement).value)
      .toBe('Compiled CHECK_A');
    expect(screen.queryByLabelText(
      'Дополнительные специализированные инструкции',
    )).toBeNull();
    expect(screen.queryByText('Дополнительные параметры')).toBeNull();
    expect(screen.queryByLabelText('Цель проверки')).toBeNull();
    expect(screen.queryByLabelText('Когда применять')).toBeNull();
    expect(screen.queryByLabelText('Точное определение метрики')).toBeNull();
    expect(screen.queryByLabelText('Режим шкалы')).toBeNull();
    expect(screen.queryByLabelText('Разрешённые исключения')).toBeNull();
    expect(screen.queryByText('Контекст и границы')).toBeNull();
    expect(screen.queryByText('Примеры решений')).toBeNull();
    expect(screen.queryByText('Структура промпта')).toBeNull();

    fireEvent.change(screen.getByLabelText('Инструкция'), {
      target: {
        value: '\n# Проверка релевантности\n\n'
          + 'Сверьте сообщение с {{reference:LEGAL_REFERENCE}} '
          + 'и {{reference:PRODUCT_CATALOG}}.\n',
      },
    });
    expect(screen.queryByRole('button', { name: 'Проверить инструкцию' }))
      .toBeNull();
    expect(screen.queryByRole('heading', { name: 'Запрос к модели' }))
      .toBeNull();
    expect(screen.queryByText('1. Инструкция проверки')).toBeNull();
    expect(screen.queryByText(
      '2. Сообщение пользователя — данные и справочники',
    )).toBeNull();
    expect(screen.queryByText('Какие данные получит модель')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Создать версию' }));
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(1));
    expect(mocks.createVersion.mock.calls[0][3]).toMatchObject({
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
      objective: 'Цель CHECK_A',
      exceptions: [],
      requiredReferenceTypes: ['LEGAL_REFERENCE', 'PRODUCT_CATALOG'],
      contentVersion: 'push-evaluator-template-content-v3',
      numericRubric: {
        metricDefinition: 'Цель CHECK_A',
      },
      rendererConfiguration: {
        configurationVersion:
          'push-evaluator-template-renderer-configuration-v3',
        emptyListText: '— Нет.',
        additionalInstructions: '\n# Проверка релевантности\n\n'
          + 'Сверьте сообщение с {{reference:LEGAL_REFERENCE}} '
          + 'и {{reference:PRODUCT_CATALOG}}.\n',
        promptTemplate: '{{additionalInstructions}}',
      },
      examples: [
        { kind: 'GOOD', expectedOutcome: null, expectedScore: 1 },
        { kind: 'BAD', expectedOutcome: null, expectedScore: 0 },
        { kind: 'BOUNDARY', expectedOutcome: null, expectedScore: 0.5 },
      ],
      },
    });
  });

  it('сохраняет uncalibrated numeric v5 при создании successor', async () => {
    const base = '10000000-0000-4000-8000-000000000001';
    mocks.version.mockResolvedValue(version(
      'CHECK_A',
      base,
      { uncalibratedV5: true },
    ));
    renderEditor('CHECK_A', base);

    await screen.findByLabelText('Инструкция');
    fireEvent.click(screen.getByRole('button', { name: 'Создать версию' }));
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(1));

    const request = mocks.createVersion.mock.calls[0][3];
    expect(request).toMatchObject({
      baseVersionId: base,
      modelConfiguration: { temperature: 0, maxOutputTokens: 512 },
      runtimeConfiguration: {
        configurationVersion: 'push-configurable-evaluator-runtime-v2',
        mechanism: 'LLM',
      },
      content: {
        contentVersion: 'push-evaluator-template-content-v5',
        examples: [],
        rendererConfiguration: {
          configurationVersion:
            'push-evaluator-template-renderer-configuration-v3',
          promptTemplate: '{{additionalInstructions}}',
        },
      },
    });
    expect(request.content.sourceTrace).toBeTruthy();
  });

  it('переносит исторический literal-промпт в единую инструкцию без потери текста', async () => {
    mocks.version.mockResolvedValue(version(
      'CHECK_A',
      '10000000-0000-4000-8000-000000000001',
      { numericLegacy: true },
    ));
    renderEditor();

    await screen.findByLabelText('Инструкция');
    expect(screen.getByText('Исторический формат настройки')).toBeTruthy();
    expect((screen.getByLabelText('Инструкция') as HTMLTextAreaElement).value)
      .toBe('ЦЕЛЬНАЯ ИНСТРУКЦИЯ БЕЗ PLACEHOLDERS.');
    fireEvent.click(screen.getByRole('button', {
      name: 'Перейти на единую инструкцию',
    }));

    expect(screen.queryByText(
      'Единая инструкция готова к редактированию',
    )).toBeNull();
    expect((screen.getByLabelText('Инструкция') as HTMLTextAreaElement).value)
      .toBe('Compiled CHECK_A');

    fireEvent.click(screen.getByRole('button', { name: 'Создать версию' }));
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(1));
    expect(mocks.createVersion.mock.calls[0][3]).toMatchObject({
      content: {
        objective: 'Цель CHECK_A',
        applicability: ['APPLICABLE'],
        exclusions: ['Не додумывать факты.'],
        examples: [
          { kind: 'GOOD', expectedScore: 1 },
          { kind: 'BAD', expectedScore: 0 },
          { kind: 'BOUNDARY', expectedScore: 0.5 },
        ],
        numericRubric: {
          judgeRole: 'Эксперт.',
          metricDefinition: 'Цель CHECK_A',
          procedure: ['Сопоставьте текст с критерием.'],
        },
        rendererConfiguration: {
          configurationVersion:
            'push-evaluator-template-renderer-configuration-v3',
          additionalInstructions:
            'Compiled CHECK_A',
          promptTemplate: '{{additionalInstructions}}',
        },
      },
    });
  });

  it('требует явного перехода на единую инструкцию для старого renderer v3', async () => {
    const broken = version(
      'CHECK_A',
      '10000000-0000-4000-8000-000000000001',
      { numericLegacy: true },
    );
    broken.resource.content.rendererConfiguration!.configurationVersion =
      'push-evaluator-template-renderer-configuration-v3';
    mocks.version.mockResolvedValue(broken);

    renderEditor();

    expect(await screen.findByText(
      'Исторический формат настройки',
    )).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: 'Проверить инструкцию',
    })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Запрос к модели' }))
      .toBeNull();
    expect(screen.queryByText(
      'Единая инструкция готова к редактированию',
    )).toBeNull();
  });

  it('не создаёт отдельный preview после изменения авторитетной инструкции', async () => {
    renderEditor();
    await screen.findByDisplayValue('Цель CHECK_A');

    fireEvent.click(screen.getByRole('button', { name: 'Перевести в числовую рубрику' }));
    fireEvent.change(screen.getByLabelText('Инструкция'), {
      target: { value: 'Новая единая инструкция' },
    });

    expect((screen.getByLabelText('Инструкция') as HTMLTextAreaElement).value)
      .toBe('Новая единая инструкция');
    expect(screen.queryByRole('heading', { name: 'Запрос к модели' }))
      .toBeNull();
    expect(screen.queryByText('Предпросмотр инструкции устарел')).toBeNull();
  });

  it('не называет literal-промпт исторической версии результатом полей конструктора', async () => {
    const currentId = '10000000-0000-4000-8000-000000000012';
    const historicalId = '10000000-0000-4000-8000-000000000010';
    const evaluatorDetail = detail('CHECK_A', currentId);
    evaluatorDetail.resource.versions = [
      { ...evaluatorDetail.resource.versions[0], version: 12 },
      {
        ...evaluatorDetail.resource.versions[0],
        versionId: historicalId,
        version: 10,
        current: false,
        production: false,
      },
    ];
    mocks.detail.mockResolvedValue(evaluatorDetail);
    mocks.version.mockImplementation(async (_code: string, versionId: string) => (
      versionId === historicalId
        ? version('CHECK_A', historicalId, {
          versionNumber: 10,
          current: false,
          production: false,
          numericLegacy: true,
        })
        : version('CHECK_A', currentId, { versionNumber: 12 })
    ));

    renderEditor('CHECK_A', historicalId);

    expect(await screen.findByDisplayValue(
      'ЦЕЛЬНАЯ ИНСТРУКЦИЯ БЕЗ PLACEHOLDERS.',
    )).toBeTruthy();
    expect(screen.queryByDisplayValue('Compiled CHECK_A')).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Запрос к модели' }))
      .toBeNull();
    expect(screen.queryByText(
      '1. Сохранённая инструкция исторической версии',
    )).toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Проверить инструкцию',
    })).toBeNull();
    expect(screen.getAllByRole('button', { name: 'Открыть текущую v12' }))
      .toHaveLength(1);
  });
});
