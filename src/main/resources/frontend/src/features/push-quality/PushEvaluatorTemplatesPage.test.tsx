import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ConfirmationDialogHost } from '../../components/confirmation';
import { PushEvaluatorTemplateEditor } from './PushEvaluatorTemplatesPage';
import type {
  PushEvaluatorTemplateContentV1,
  PushEvaluatorTemplateDetailV1,
  PushEvaluatorTemplateEnvelope,
  PushEvaluatorTemplateVersionV1,
} from './pushEvaluatorTemplateApi';

const mocks = vi.hoisted(() => ({
  detail: vi.fn(),
  version: vi.fn(),
  preview: vi.fn(),
  createVersion: vi.fn(),
  moveLabel: vi.fn(),
  activate: vi.fn(),
}));

vi.mock('./pushEvaluatorTemplateApi', () => ({
  getPushEvaluatorTemplate: mocks.detail,
  getPushEvaluatorTemplateVersion: mocks.version,
  previewPushEvaluatorTemplate: mocks.preview,
  createPushEvaluatorTemplateVersion: mocks.createVersion,
  movePushEvaluatorTemplateLabel: mocks.moveLabel,
  activatePushEvaluatorTemplate: mocks.activate,
  createPushEvaluatorTemplateIdempotencyKey: (operation: string) => `test-${operation}`,
}));

const timestamp = '2026-08-10T12:00:00Z';

const content = (objective: string): PushEvaluatorTemplateContentV1 => ({
  contentVersion: 'push-evaluator-template-content-v2',
  objective,
  applicability: ['APPLICABLE'],
  violationCriteria: ['Найдено доказанное нарушение.'],
  compliantCriteria: ['Нарушение не найдено.'],
  exclusions: ['Не додумывать факты.'],
  exceptions: [],
  requiredContext: [],
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  examples: [],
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
): PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateDetailV1> => ({
  etag: `"push-evaluator-template-${evaluatorCode}-1"`,
  resource: {
    contractVersion: 'push-evaluator-template-contract-v1',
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
): PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateVersionV1> => ({
  etag: `"push-evaluator-template-${evaluatorCode}-1"`,
  resource: {
    contractVersion: 'push-evaluator-template-contract-v1',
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
  templateVersionId = '10000000-0000-4000-8000-000000000001',
  callbacks: {
    onTemplateVersionChange?: (versionId: string) => void;
    onDirtyChange?: (dirty: boolean) => void;
    onTemplateChanged?: () => void;
  } = {},
) => render(
  <>
    <ConfirmationDialogHost />
    <PushEvaluatorTemplateEditor
      evaluatorCode={evaluatorCode}
      templateVersionId={templateVersionId}
      {...callbacks}
    />
  </>,
);

describe('PushEvaluatorTemplatesPage', () => {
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
      content: PushEvaluatorTemplateContentV1;
    }) => ({
      contractVersion: 'push-evaluator-template-contract-v1',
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
        <PushEvaluatorTemplateEditor
          evaluatorCode="CHECK_B"
          templateVersionId="20000000-0000-4000-8000-000000000002"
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
    const onTemplateVersionChange = vi.fn();
    renderEditor(
      'CHECK_A',
      '90000000-0000-4000-8000-000000000009',
      { onTemplateVersionChange },
    );
    await screen.findByDisplayValue('Цель CHECK_A');

    await waitFor(() => expect(onTemplateVersionChange).toHaveBeenCalledWith(
      '10000000-0000-4000-8000-000000000001',
    ));
    expect(mocks.version).toHaveBeenCalledWith(
      'CHECK_A',
      '10000000-0000-4000-8000-000000000001',
    );
    expect(screen.getByRole('region', { name: 'Редактор шаблона проверки' })).toBeTruthy();
    expect(screen.queryByText('CHECK_B', { exact: true })).toBeNull();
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

  it('строит preview из редактируемого правила и типизированного evidence', async () => {
    renderEditor();
    await screen.findByDisplayValue('Цель CHECK_A');

    fireEvent.change(screen.getByLabelText('Разрешённые исключения'), {
      target: { value: 'Солёненького без явного алкоголя — соответствие.' },
    });
    fireEvent.change(screen.getByLabelText('Пустой список'), {
      target: { value: '— Пусто.' },
    });
    expect(screen.queryByLabelText('Примеры решений (JSON)')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Добавить пример' }));
    fireEvent.change(screen.getByLabelText('Заголовок'), {
      target: { value: 'Солёненького на ночь' },
    });
    fireEvent.change(screen.getByLabelText('Содержимое push'), {
      target: { value: 'Закажите снеки' },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Добавить пример' }));
    fireEvent.change(screen.getAllByLabelText('Тип примера')[1], {
      target: { value: 'VIOLATION' },
    });
    fireEvent.change(screen.getAllByLabelText('Ожидаемый результат')[1], {
      target: { value: 'VIOLATION' },
    });
    fireEvent.change(screen.getAllByLabelText('Причина решения')[1], {
      target: { value: 'RULE_VIOLATION_OBSERVED' },
    });
    fireEvent.change(screen.getAllByLabelText('Заголовок')[1], {
      target: { value: 'Вино к ужину' },
    });
    fireEvent.change(screen.getAllByLabelText('Содержимое push')[1], {
      target: { value: 'Закажите напиток' },
    });
    fireEvent.click(screen.getAllByRole('button', { name: 'Добавить evidence' })[1]);
    fireEvent.change(screen.getByLabelText('Точный фрагмент 1'), {
      target: { value: 'Вино' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Preview и lint' }));

    await waitFor(() => expect(mocks.preview).toHaveBeenCalledTimes(1));
    expect(mocks.preview.mock.calls[0][1].content).toMatchObject({
      exceptions: ['Солёненького без явного алкоголя — соответствие.'],
      contentVersion: 'push-evaluator-template-content-v2',
      rendererConfiguration: { emptyListText: '— Пусто.' },
      examples: [{ expectedOutcome: 'COMPLIANT' }, {
        expectedEvidence: [{ field: 'title', exactExcerpt: 'Вино' }],
      }],
    });
    expect(await screen.findByText('Preview построен, ошибок lint нет.')).toBeTruthy();
    expect(screen.getAllByText('Preview: Цель CHECK_A', { exact: true }))
      .toHaveLength(2);
    expect(screen.getByText('Изменения относительно v1')).toBeTruthy();
  });
});
