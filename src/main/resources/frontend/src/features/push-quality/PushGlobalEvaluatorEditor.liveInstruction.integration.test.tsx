import { act, render, screen, waitFor, within } from '@testing-library/react';
import {
  $createParagraphNode,
  $createTextNode,
  $getRoot,
  getNearestEditorFromDOMNode,
} from 'lexical';
import React from 'react';
import { describe, expect, it, vi } from 'vitest';

import { ApiError } from '../../api';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import { LIVE_TERMINAL_TABLE_INSTRUCTION } from './PushEvaluatorInstructionEditor.livePrompt.fixture';
import type {
  PushGlobalEvaluatorContentV1,
  PushGlobalEvaluatorDetailV1,
  PushGlobalEvaluatorEnvelope,
  PushGlobalEvaluatorVersionV1,
} from './pushGlobalEvaluatorApi';

const VERSION_ID = 'ccf5e464-b0f7-4b26-896f-ea4fa9e8bb9f';

const mocks = vi.hoisted(() => ({
  detail: vi.fn(),
  version: vi.fn(),
  createVersion: vi.fn(),
  idempotencyKey: vi.fn((operation: string) => `${operation}-attempt-key`),
  dictionaries: vi.fn().mockResolvedValue([]),
}));

vi.mock('./pushGlobalEvaluatorApi', () => ({
  getGlobalPushEvaluator: mocks.detail,
  getGlobalPushEvaluatorVersion: mocks.version,
  updateGlobalPushEvaluator: vi.fn(),
  createGlobalPushEvaluatorVersion: mocks.createVersion,
  moveGlobalPushEvaluatorLabel: vi.fn(),
  activateGlobalPushEvaluator: vi.fn(),
  createGlobalPushEvaluatorIdempotencyKey: mocks.idempotencyKey,
}));

vi.mock('./pushProfileApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushProfileApi')>()),
  listPushProjectDictionaries: mocks.dictionaries,
}));

const content: PushGlobalEvaluatorContentV1 = {
  contentVersion: 'push-evaluator-template-content-v3',
  objective: 'Проверить смысловую связь частей.',
  applicability: ['Проверка применима к title и description.'],
  violationCriteria: [],
  compliantCriteria: [],
  exclusions: [],
  exceptions: [],
  requiredContext: [],
  requiredReferenceTypes: [],
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  examples: [],
  rendererConfiguration: {
    configurationVersion: 'push-evaluator-template-renderer-configuration-v3',
    additionalInstructions: LIVE_TERMINAL_TABLE_INSTRUCTION,
    promptTemplate: '{{additionalInstructions}}',
    listItemTemplate: '- {{item}}',
    emptyListText: '—',
    exampleTemplate: '{{kind}} {{title}} {{description}}',
    contextEntryTemplate: '{{key}}={{value}}',
    evidenceTemplate: '{{field}}={{exactExcerpt}}',
    missingContextDecisions: {
      noContextRequired: 'Решить по сообщению',
      notApplicable: 'SKIPPED',
      review: 'SKIPPED',
      reviewFactCheck: 'SKIPPED',
      deferred: 'SKIPPED',
    },
    anchorTemplate: '{{value}} — {{label}}',
  },
  numericRubric: {
    rubricVersion: 'push-evaluator-numeric-rubric-v1',
    judgeRole: 'Эксперт.',
    metricDefinition: 'Смысловая связь частей.',
    allowedInputs: ['title', 'description'],
    procedure: ['Сопоставьте части сообщения.'],
    highScoreCriteria: ['Части связаны.'],
    lowScoreCriteria: ['Части не связаны.'],
    reasonPolicy: 'Объясните по-русски.',
    evidencePolicy: 'Приведите точную цитату при снижении.',
  },
  sourceTrace: null,
};

const detail: PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1> = {
  etag: '"push-global-evaluator-TOV_PART_COHERENCE-1"',
  resource: {
    contractVersion: 'push-global-evaluator-contract-v1',
    definition: {
      evaluatorCode: 'TOV_PART_COHERENCE',
      familyCode: 'CONTENT',
      label: 'Смысловая связь частей',
      description: 'Проверяет связь title и description.',
      lifecycleState: 'ACTIVE',
      definitionRevision: 1,
      currentVersionId: VERSION_ID,
      productionVersionId: VERSION_ID,
      updatedAt: '2026-09-03T10:00:00Z',
    },
    versions: [{
      versionId: VERSION_ID,
      version: 63,
      baseVersionId: null,
      contentDigest: 'a'.repeat(64),
      promptDigest: 'b'.repeat(64),
      current: true,
      production: true,
      createdBy: 'pcqg-e2e-admin',
      createdAt: '2026-09-03T10:00:00Z',
    }],
  },
};

const version: PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1> = {
  etag: detail.etag,
  resource: {
    contractVersion: 'push-global-evaluator-contract-v1',
    evaluatorCode: 'TOV_PART_COHERENCE',
    familyCode: 'CONTENT',
    label: 'Смысловая связь частей',
    description: 'Проверяет связь title и description.',
    lifecycleState: 'ACTIVE',
    definitionRevision: 1,
    versionId: VERSION_ID,
    version: 63,
    baseVersionId: null,
    content,
    compiledPrompt: LIVE_TERMINAL_TABLE_INSTRUCTION,
    contentDigest: 'a'.repeat(64),
    promptDigest: 'b'.repeat(64),
    modelConfiguration: { temperature: 0, maxOutputTokens: 512 },
    runtimeConfiguration: {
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
            { value: 1, label: 'Да', description: 'Соответствует.' },
          ],
        },
      },
      failureAction: 'MARK_FAILED',
    },
    lintIssues: [],
    current: true,
    production: true,
    createdBy: 'pcqg-e2e-admin',
    createdAt: '2026-09-03T10:00:00Z',
  },
};

describe('PushGlobalEvaluatorEditor live instruction', () => {
  it('retains the real Lexical draft after exposed save rejects with 412 and an identical retry', async () => {
    vi.clearAllMocks();
    Object.defineProperty(HTMLElement.prototype, 'scrollTo', {
      configurable: true,
      value: vi.fn(),
    });
    mocks.detail.mockResolvedValue(detail);
    mocks.version.mockResolvedValue(version);
    let rejectSave!: (error: ApiError) => void;
    mocks.createVersion.mockImplementation(() => new Promise((_, reject) => {
      rejectSave = reject;
    }));
    let save: (() => Promise<string | null>) | null = null;
    const registerSave = (callback: typeof save) => { save = callback; };
    const onDirtyChange = vi.fn();
    const onVersionChange = vi.fn();
    const onEvaluatorChanged = vi.fn();
    const localMarker = 'Локальная правка после отклонённого сохранения';
    const { container } = render(
      <PushGlobalEvaluatorEditor
        evaluatorCode="TOV_PART_COHERENCE"
        evaluatorVersionId={VERSION_ID}
        surface="page"
        onDirtyChange={onDirtyChange}
        onEvaluatorVersionChange={onVersionChange}
        onEvaluatorChanged={onEvaluatorChanged}
        onSaveVersionReady={registerSave}
      />,
    );
    const instructionEditor = () => container.querySelector(
      '[data-push-evaluator-instruction-editor="true"] [contenteditable="true"]',
    );
    await waitFor(() => expect(instructionEditor()).not.toBeNull());
    await act(async () => { await Promise.resolve(); });
    const editor = getNearestEditorFromDOMNode(instructionEditor());
    await act(async () => {
      editor!.update(() => {
        $getRoot().append($createParagraphNode().append($createTextNode(localMarker)));
      }, { discrete: true });
    });
    await waitFor(() => expect(onDirtyChange).toHaveBeenLastCalledWith(true));
    onVersionChange.mockClear();

    for (let attempt = 0; attempt < 2; attempt += 1) {
      let pendingSave!: Promise<string | null>;
      act(() => { pendingSave = save!(); });
      expect(mocks.createVersion).toHaveBeenCalledTimes(attempt + 1);
      expect(instructionEditor()).toBeNull();
      expect(container.querySelector('[data-push-evaluator-instruction-editor="true"]')?.textContent)
        .toContain(localMarker);
      await act(async () => {
        rejectSave(new ApiError(412, {}, 'Revision conflict'));
        expect(await pendingSave).toBeNull();
      });
      await waitFor(() => expect(instructionEditor()?.textContent).toContain(localMarker));
      expect(onDirtyChange).toHaveBeenLastCalledWith(true);
      expect(within(screen.getByRole('region', { name: 'Редактор глобальной проверки', exact: true }))
        .getByRole('combobox', { name: 'Версия', exact: true }))
        .toHaveProperty('value', VERSION_ID);
      expect(screen.getByText('Проверка изменена в другой сессии')).toBeTruthy();
    }

    expect(mocks.createVersion.mock.calls[1]).toEqual(mocks.createVersion.mock.calls[0]);
    expect(mocks.createVersion.mock.calls[0][3].content.rendererConfiguration.additionalInstructions)
      .toContain(localMarker);
    expect(mocks.idempotencyKey).toHaveBeenCalledTimes(1);
    expect(mocks.detail).toHaveBeenCalledTimes(1);
    expect(mocks.version).toHaveBeenCalledTimes(1);
    expect(onVersionChange).not.toHaveBeenCalled();
    expect(onEvaluatorChanged).not.toHaveBeenCalled();
  });

  it('keeps a freshly loaded current instruction pristine', async () => {
    Object.defineProperty(HTMLElement.prototype, 'scrollTo', {
      configurable: true,
      value: vi.fn(),
    });
    mocks.detail.mockResolvedValue(detail);
    mocks.version.mockResolvedValue(version);
    const onDirtyChange = vi.fn();

    render(
      <PushGlobalEvaluatorEditor
        evaluatorCode="TOV_PART_COHERENCE"
        evaluatorVersionId={VERSION_ID}
        onDirtyChange={onDirtyChange}
      />,
    );

    await waitFor(() => expect(screen.getByRole('table')).toBeTruthy());
    await new Promise(resolve => window.setTimeout(resolve, 250));

    expect(onDirtyChange).not.toHaveBeenCalledWith(true);
  });
});
