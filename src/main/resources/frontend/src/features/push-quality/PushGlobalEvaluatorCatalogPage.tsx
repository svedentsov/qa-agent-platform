import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushTextarea,
} from './PushQualityPlatformUi';
import {
  Check,
  Save,
} from 'lucide-react';
import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { DetailsDrawerActionBar } from '../../components';
import { confirmAction } from '../../components/confirmation';
import { ApiError } from '../../api';
import {
  activateGlobalPushEvaluator,
  createGlobalPushEvaluatorIdempotencyKey,
  createGlobalPushEvaluatorVersion,
  getGlobalPushEvaluator,
  getGlobalPushEvaluatorVersion,
  getProjectPushEvaluatorDefinition,
  getProjectPushEvaluatorDefinitionVersion,
  moveGlobalPushEvaluatorLabel,
  updateGlobalPushEvaluator,
  type PushGlobalEvaluatorContentV1,
  type PushGlobalEvaluatorDetailV1,
  type PushGlobalEvaluatorEnvelope,
  type PushGlobalEvaluatorExampleV1,
  type PushEvaluatorNumericRubricV1,
  type PushGlobalEvaluatorRendererConfigurationV1,
  type PushGlobalEvaluatorVersionV1,
} from './pushGlobalEvaluatorApi';
import type { PushEvaluatorRuntimeConfigurationV1 } from './pushQualityAuditApiContract.generated';
import {
  pushErrorText,
} from './pushQualityLabels';
import { PushEvaluatorInstructionEditor } from './PushEvaluatorInstructionEditor';
import {
  instructionFromEvaluatorContent,
  parseEvaluatorInstructionReferences,
  SIMPLE_EVALUATOR_PROMPT_TEMPLATE,
  syncEvaluatorExampleReasonsFromInstruction,
} from './pushEvaluatorInstructionAuthoring';
import styles from './PushGlobalEvaluatorCatalogPage.module.css';

type GlobalEvaluatorDraft = {
  contentVersion: PushGlobalEvaluatorContentV1['contentVersion'];
  instructionMarkdown: string;
  objective: string;
  applicability: string;
  violationCriteria: string;
  compliantCriteria: string;
  exclusions: string;
  exceptions: string;
  requiredContext: string;
  missingContextOutcome: PushGlobalEvaluatorContentV1['missingContextOutcome'];
  examples: PushGlobalEvaluatorExampleV1[];
  rendererConfiguration: PushGlobalEvaluatorRendererConfigurationV1 | null;
  numericRubric: PushEvaluatorNumericRubricV1 | null;
  sourceTrace: PushGlobalEvaluatorContentV1['sourceTrace'];
};

type GlobalEvaluatorDefinitionDraft = {
  label: string;
  description: string;
};

const emptyDefinitionDraft: GlobalEvaluatorDefinitionDraft = {
  label: '',
  description: '',
};

const definitionDraftFrom = (
  detail: PushGlobalEvaluatorDetailV1,
): GlobalEvaluatorDefinitionDraft => ({
  label: detail.definition.label,
  description: detail.definition.description,
});

const lines = (values: string[]): string => values.join('\n');

const parseLines = (value: string): string[] => Array.from(new Set(
  value.split(/\r?\n/u).map(item => item.trim()).filter(Boolean),
));

const draftFrom = (
  content: PushGlobalEvaluatorContentV1,
): GlobalEvaluatorDraft => ({
  contentVersion: content.contentVersion,
  instructionMarkdown: instructionFromEvaluatorContent(content),
  objective: content.objective,
  applicability: lines(content.applicability),
  violationCriteria: lines(content.violationCriteria),
  compliantCriteria: lines(content.compliantCriteria),
  exclusions: lines(content.exclusions),
  exceptions: lines(content.exceptions),
  requiredContext: lines(content.requiredContext),
  missingContextOutcome: content.missingContextOutcome,
  examples: content.examples.map(example => ({
    ...example,
    context: { ...example.context },
    expectedReasonCodes: [...example.expectedReasonCodes],
    expectedEvidence: example.expectedEvidence.map(evidence => ({ ...evidence })),
  })),
  rendererConfiguration: content.rendererConfiguration
    ? {
      ...content.rendererConfiguration,
      missingContextDecisions: {
        ...content.rendererConfiguration.missingContextDecisions,
      },
    }
    : null,
  numericRubric: content.numericRubric
    ? {
      ...content.numericRubric,
      allowedInputs: [...content.numericRubric.allowedInputs],
      procedure: [...content.numericRubric.procedure],
      highScoreCriteria: [...content.numericRubric.highScoreCriteria],
      lowScoreCriteria: [...content.numericRubric.lowScoreCriteria],
    }
    : null,
  sourceTrace: content.sourceTrace
    ? {
      ...content.sourceTrace,
      sourceClauseIds: [...content.sourceTrace.sourceClauseIds],
      sourceDigests: [...content.sourceTrace.sourceDigests],
      overlapExclusions: [...content.sourceTrace.overlapExclusions],
    }
    : null,
});

const COMPOSED_PROMPT_FIELDS = [
  'additionalInstructions',
  'objective',
  'judgeRole',
  'metricDefinition',
  'allowedInputs',
  'applicability',
  'procedure',
  'highScoreCriteria',
  'lowScoreCriteria',
  'reasonPolicy',
  'evidencePolicy',
  'exclusions',
  'exceptions',
  'requiredContext',
  'anchors',
  'examples',
] as const;

const hasFieldLinkedPrompt = (
  configuration: PushGlobalEvaluatorRendererConfigurationV1 | null,
): boolean => {
  if (configuration?.configurationVersion
    !== 'push-evaluator-template-renderer-configuration-v3') return false;
  if (configuration.promptTemplate.trim() === SIMPLE_EVALUATOR_PROMPT_TEMPLATE) {
    return Boolean(configuration.additionalInstructions?.trim());
  }
  const placeholders = new Set(Array.from(
    configuration.promptTemplate.matchAll(
      /\{\{([A-Za-z][A-Za-z0-9]*)\}\}/gu,
    ),
    match => match[1],
  ));
  return placeholders.size === COMPOSED_PROMPT_FIELDS.length
    && COMPOSED_PROMPT_FIELDS.every(field => placeholders.has(field));
};

const contentFrom = (draft: GlobalEvaluatorDraft): PushGlobalEvaluatorContentV1 => {
  if (!draft.rendererConfiguration) {
    throw new Error('У исторической версии нет управляемой конфигурации renderer.');
  }
  if (!draft.numericRubric
    || !draft.instructionMarkdown.trim()) {
    throw new Error(
      'Заполните единую инструкцию перед созданием версии.',
    );
  }
  const instructionReferences = parseEvaluatorInstructionReferences(
    draft.instructionMarkdown,
  );
  if (instructionReferences.unknownTypes.length > 0) {
    throw new Error(
      `Неизвестные ссылки на справочники: ${instructionReferences.unknownTypes.join(', ')}.`,
    );
  }
  const examplesWithInstructionReasons = syncEvaluatorExampleReasonsFromInstruction(
    draft.examples,
    draft.instructionMarkdown,
  );
  return {
    contentVersion: draft.contentVersion === 'push-evaluator-template-content-v5'
      ? 'push-evaluator-template-content-v5'
      : draft.sourceTrace
        ? 'push-evaluator-template-content-v4'
        : 'push-evaluator-template-content-v3',
    objective: draft.objective.trim(),
    applicability: parseLines(draft.applicability),
    violationCriteria: parseLines(draft.violationCriteria),
    compliantCriteria: parseLines(draft.compliantCriteria),
    exclusions: parseLines(draft.exclusions),
    exceptions: parseLines(draft.exceptions),
    requiredContext: parseLines(draft.requiredContext),
    requiredReferenceTypes: instructionReferences.referenceTypes,
    missingContextOutcome: draft.missingContextOutcome,
    examples: examplesWithInstructionReasons.map(example => ({
      ...example,
      title: example.title.trim(),
      description: example.description.trim(),
      context: { ...example.context },
      expectedReasonCodes: [],
      expectedOutcome: null,
      expectedScore: example.expectedScore,
      expectedReason: example.expectedReason?.trim() ?? null,
      expectedEvidence: example.expectedEvidence.map(evidence => ({
        ...evidence,
        exactExcerpt: evidence.exactExcerpt.trim(),
      })),
    })),
    rendererConfiguration: {
      ...draft.rendererConfiguration,
      configurationVersion: 'push-evaluator-template-renderer-configuration-v3',
      promptTemplate: SIMPLE_EVALUATOR_PROMPT_TEMPLATE,
      additionalInstructions: draft.instructionMarkdown,
      listItemTemplate: draft.rendererConfiguration.listItemTemplate.trim(),
      emptyListText: draft.rendererConfiguration.emptyListText.trim(),
      exampleTemplate: draft.rendererConfiguration.exampleTemplate.trim(),
      contextEntryTemplate: draft.rendererConfiguration.contextEntryTemplate.trim(),
      evidenceTemplate: draft.rendererConfiguration.evidenceTemplate.trim(),
      missingContextDecisions: {
        ...draft.rendererConfiguration.missingContextDecisions,
      },
      anchorTemplate: draft.rendererConfiguration.anchorTemplate?.trim() ?? null,
    },
    numericRubric: {
      ...draft.numericRubric,
      judgeRole: draft.numericRubric.judgeRole.trim(),
      metricDefinition: draft.numericRubric.metricDefinition.trim(),
      allowedInputs: [...draft.numericRubric.allowedInputs],
      procedure: [...draft.numericRubric.procedure],
      highScoreCriteria: [...draft.numericRubric.highScoreCriteria],
      lowScoreCriteria: [...draft.numericRubric.lowScoreCriteria],
      reasonPolicy: draft.numericRubric.reasonPolicy.trim(),
      evidencePolicy: draft.numericRubric.evidencePolicy.trim(),
    },
    sourceTrace: draft.sourceTrace
      ? {
        ...draft.sourceTrace,
        sourceClauseIds: [...draft.sourceTrace.sourceClauseIds],
        sourceDigests: [...draft.sourceTrace.sourceDigests],
        overlapExclusions: [...draft.sourceTrace.overlapExclusions],
      }
      : null,
  };
};

const emptyDraft: GlobalEvaluatorDraft = {
  contentVersion: 'push-evaluator-template-content-v3',
  instructionMarkdown: '',
  objective: '',
  applicability: '',
  violationCriteria: '',
  compliantCriteria: '',
  exclusions: '',
  exceptions: '',
  requiredContext: '',
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  examples: [],
  rendererConfiguration: null,
  numericRubric: null,
  sourceTrace: null,
};

const numericExample = (
  kind: 'GOOD' | 'BAD' | 'BOUNDARY',
  score: number,
  source?: PushGlobalEvaluatorExampleV1,
): PushGlobalEvaluatorExampleV1 => ({
  kind,
  title: source?.title ?? '',
  description: source?.description ?? '',
  context: { ...(source?.context ?? {}) },
  expectedOutcome: null,
  expectedReasonCodes: [],
  expectedEvidence: (source?.expectedEvidence ?? []).map(evidence => ({ ...evidence })),
  expectedScore: score,
  expectedReason: kind === 'GOOD'
    ? 'Текст полностью соответствует определению метрики.'
    : kind === 'BAD'
      ? 'Текст явно не соответствует определению метрики.'
      : 'Текст находится на содержательной границе между высокой и низкой оценкой.',
});

const numericExamplesFrom = (
  examples: PushGlobalEvaluatorExampleV1[],
): PushGlobalEvaluatorExampleV1[] => [
  numericExample(
    'GOOD',
    1,
    examples.find(example => example.kind === 'COMPLIANT') ?? examples[0],
  ),
  numericExample(
    'BAD',
    0,
    examples.find(example => example.kind === 'VIOLATION') ?? examples[1],
  ),
  numericExample(
    'BOUNDARY',
    0.5,
    examples.find(example => example.kind === 'NEAR_MISS') ?? examples[2],
  ),
];

const numericRuntimeFrom = (
  current: PushEvaluatorRuntimeConfigurationV1,
): PushEvaluatorRuntimeConfigurationV1 => ({
  configurationVersion: 'push-configurable-evaluator-runtime-v2',
  mechanism: 'LLM',
  inputs: current.inputs.map(input => ({ ...input })),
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
        { value: 0, label: 'Не соответствует', description: 'Наблюдаемые признаки полностью противоречат определению метрики.' },
        { value: 0.25, label: 'Скорее не соответствует', description: 'Преобладают признаки несоответствия, хотя есть отдельные положительные элементы.' },
        { value: 0.5, label: 'Частично соответствует', description: 'Положительные и отрицательные признаки сбалансированы или случай пограничный.' },
        { value: 0.75, label: 'Скорее соответствует', description: 'Преобладают признаки соответствия при небольших содержательных отклонениях.' },
        { value: 1, label: 'Полностью соответствует', description: 'Все наблюдаемые признаки соответствуют определению метрики.' },
      ],
    },
  },
  failureAction: 'MARK_FAILED',
});

const defaultNumericRenderer = (
  current: PushGlobalEvaluatorRendererConfigurationV1,
): PushGlobalEvaluatorRendererConfigurationV1 => ({
  ...current,
  configurationVersion: 'push-evaluator-template-renderer-configuration-v3',
  additionalInstructions: current.configurationVersion
    === 'push-evaluator-template-renderer-configuration-v3'
    ? current.additionalInstructions ?? ''
    : current.promptTemplate.includes('{{') ? '' : current.promptTemplate,
  promptTemplate: [
    '## Специальные инструкции',
    '{{additionalInstructions}}',
    '',
    '## Цель',
    '{{objective}}',
    '',
    '## Роль',
    '{{judgeRole}}',
    '',
    '## Метрика',
    '{{metricDefinition}}',
    '',
    '## Входы',
    '{{allowedInputs}}',
    '',
    '## Применимость',
    '{{applicability}}',
    '',
    '## Процедура',
    '{{procedure}}',
    '',
    '## Высокая оценка',
    '{{highScoreCriteria}}',
    '',
    '## Низкая оценка',
    '{{lowScoreCriteria}}',
    '',
    '## Объяснение',
    '{{reasonPolicy}}',
    '',
    '## Доказательства',
    '{{evidencePolicy}}',
    '',
    '## Не учитывать',
    '{{exclusions}}',
    '',
    '## Исключения',
    '{{exceptions}}',
    '',
    '## Контекст',
    '{{requiredContext}}',
    '',
    '## Шкала',
    '{{anchors}}',
    '',
    '## Примеры',
    '{{examples}}',
    '',
    'Верните только JSON с массивом results. В каждом элементе поля должны идти в порядке reason, evidence, score; score — последнее поле. Не возвращайте бизнес-статус, verdict, вес или итог аудита.',
  ].join('\n'),
  exampleTemplate: '{{kind}}: title="{{title}}"; description="{{description}}"{{context}} → score={{expectedScore}}; reason="{{expectedReason}}"{{evidence}}',
  anchorTemplate: '{{value}} · {{label}} — {{description}}',
});

const numericRubricFrom = (draft: GlobalEvaluatorDraft): PushEvaluatorNumericRubricV1 => ({
  rubricVersion: 'push-evaluator-numeric-rubric-v1',
  judgeRole: 'Вы — эксперт по оценке качества push-сообщений по одному явно заданному критерию.',
  metricDefinition: draft.objective.trim(),
  allowedInputs: ['title', 'description'],
  procedure: [
    'Сопоставьте только разрешённые входы с определением метрики и исключениями.',
    'Выберите ближайший содержательный якорь шкалы.',
    'Дайте краткое проверяемое объяснение без внутренней цепочки рассуждений.',
  ],
  highScoreCriteria: parseLines(draft.compliantCriteria),
  lowScoreCriteria: parseLines(draft.violationCriteria),
  reasonPolicy: 'Кратко объясните оценку наблюдаемыми признаками текста; не предлагайте улучшения.',
  evidencePolicy: 'Цитируйте только точный фрагмент title или description, если он подтверждает оценку; ничего не выдумывайте.',
});

const versionLabel = (version: PushGlobalEvaluatorDetailV1['versions'][number]): string => {
  const labels = [
    version.current ? 'текущая' : '',
    version.production ? 'рабочая' : '',
  ].filter(Boolean).join(', ');
  return `v${version.version}${labels ? ` · ${labels}` : ''}`;
};

export type PushGlobalEvaluatorEditorProps = {
  evaluatorCode: string;
  surface?: 'drawer' | 'page';
  readOnly?: boolean;
  readProjectId?: string | null;
  evaluatorVersionId?: string;
  onEvaluatorVersionChange?: (versionId: string) => void;
  onSelectedVersionSummaryChange?: (
    version: PushGlobalEvaluatorDetailV1['versions'][number] | null,
  ) => void;
  onDirtyChange?: (dirty: boolean) => void;
  onMetadataDirtyChange?: (dirty: boolean) => void;
  onEvaluatorChanged?: () => void;
  onSavedVersion?: (versionId: string) => void;
  onSaveVersionReady?: (save: (() => Promise<string | null>) | null) => void;
};

const EditorActions: React.FC<{
  surface: 'drawer' | 'page';
  children: React.ReactNode;
}> = ({ surface, children }) => surface === 'drawer'
  ? <DetailsDrawerActionBar>{children}</DetailsDrawerActionBar>
  : <div className={styles.pageActions} aria-label="Действия с проверкой">{children}</div>;

export const PushGlobalEvaluatorEditor: React.FC<
  PushGlobalEvaluatorEditorProps
> = ({
  evaluatorCode,
  surface = 'drawer',
  readOnly = false,
  readProjectId,
  evaluatorVersionId = '',
  onEvaluatorVersionChange,
  onSelectedVersionSummaryChange,
  onDirtyChange,
  onMetadataDirtyChange,
  onEvaluatorChanged,
  onSavedVersion,
  onSaveVersionReady,
}) => {
  const selectedCode = evaluatorCode;
  const savingVersion = useRef(false);
  const saveAttempt = useRef<{ fingerprint: string; key: string } | null>(null);
  const exposedSave = useRef<() => Promise<string | null>>(async () => null);
  useEffect(() => {
    onSaveVersionReady?.(() => exposedSave.current());
    return () => onSaveVersionReady?.(null);
  }, [onSaveVersionReady]);
  const [detail, setDetail] = useState<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1> | null>(null);
  const [selectedVersionId, setSelectedVersionId] = useState(evaluatorVersionId);
  const [version, setVersion] = useState<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1> | null>(null);
  const [draft, setDraft] = useState<GlobalEvaluatorDraft>(emptyDraft);
  const [definitionDraft, setDefinitionDraft] = useState<GlobalEvaluatorDefinitionDraft>(
    emptyDefinitionDraft,
  );
  const [runtimeConfiguration, setRuntimeConfiguration] = useState<PushEvaluatorRuntimeConfigurationV1 | null>(null);
  const [loadingDefinition, setLoadingDefinition] = useState(false);
  const [loadingVersion, setLoadingVersion] = useState(false);
  const [busyAction, setBusyAction] = useState<
    'activate' | 'metadata' | 'publish' | 'save' | 'recover' | null
  >(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [revisionConflict, setRevisionConflict] = useState(false);
  const [recoveryNotice, setRecoveryNotice] = useState('');
  const recoveryIdentity = useRef(selectedCode);
  recoveryIdentity.current = selectedCode;
  const recoveryMounted = useRef(true);
  useEffect(() => {
    recoveryMounted.current = true;
    return () => { recoveryMounted.current = false; };
  }, []);
  const busy = busyAction !== null;
  const loadingDetail = loadingDefinition || loadingVersion;
  const versionChangeRef = useRef(onEvaluatorVersionChange);
  versionChangeRef.current = onEvaluatorVersionChange;
  const loadDefinition = useCallback((code: string) => {
    if (!readOnly) return getGlobalPushEvaluator(code);
    if (!readProjectId) return Promise.reject(new Error('Выберите проект для просмотра определения.'));
    return getProjectPushEvaluatorDefinition(readProjectId, code);
  }, [readOnly, readProjectId]);
  const loadVersion = useCallback((code: string, versionId: string) => {
    if (!readOnly) return getGlobalPushEvaluatorVersion(code, versionId);
    if (!readProjectId) return Promise.reject(new Error('Выберите проект для просмотра версии.'));
    return getProjectPushEvaluatorDefinitionVersion(readProjectId, code, versionId);
  }, [readOnly, readProjectId]);
  const selectedVersionSummary = useMemo(
    () => detail?.resource.versions.find(
      item => item.versionId === selectedVersionId,
    ) ?? null,
    [detail, selectedVersionId],
  );

  useEffect(() => {
    onSelectedVersionSummaryChange?.(selectedVersionSummary);
  }, [onSelectedVersionSummaryChange, selectedVersionSummary]);

  useEffect(() => {
    if (evaluatorVersionId && evaluatorVersionId !== selectedVersionId) {
      setSelectedVersionId(evaluatorVersionId);
    }
  }, [evaluatorVersionId]);

  useEffect(() => {
    if (!selectedCode) {
      setDetail(null);
      setVersion(null);
      setDefinitionDraft(emptyDefinitionDraft);
      setRuntimeConfiguration(null);
      setLoadingDefinition(false);
      setLoadingVersion(false);
      return;
    }
    let active = true;
    setLoadingDefinition(true);
    setDetail(null);
    setVersion(null);
    setRuntimeConfiguration(null);
    setError('');
    setNotice('');
    setRevisionConflict(false);
    setRecoveryNotice('');
    void loadDefinition(selectedCode).then(loaded => {
      if (!active) return;
      setDetail(loaded);
      setDefinitionDraft(definitionDraftFrom(loaded.resource));
      const requestedBelongs = loaded.resource.versions.some(
        item => item.versionId === evaluatorVersionId,
      );
      const nextVersionId = (requestedBelongs ? evaluatorVersionId : '')
        || loaded.resource.definition.currentVersionId
        || loaded.resource.versions[0]?.versionId
        || '';
      setSelectedVersionId(nextVersionId);
      versionChangeRef.current?.(nextVersionId);
    }).catch(caught => {
      if (active) setError(pushErrorText(caught, 'Не удалось открыть глобальную проверку.'));
    }).finally(() => {
      if (active) setLoadingDefinition(false);
    });
    return () => {
      active = false;
    };
  }, [
    evaluatorVersionId,
    loadDefinition,
    reloadKey,
    selectedCode,
  ]);

  const selectedVersionBelongsToDetail = Boolean(
      selectedCode
        && selectedVersionId
        && detail?.resource.definition.evaluatorCode === selectedCode
        && detail.resource.versions.some(item => item.versionId === selectedVersionId),
    );
  useEffect(() => {
    if (!selectedVersionBelongsToDetail) {
      setVersion(null);
      setRuntimeConfiguration(null);
      setLoadingVersion(false);
      return;
    }
    let active = true;
    setLoadingVersion(true);
    setVersion(null);
    setRuntimeConfiguration(null);
    setError('');
    void loadVersion(selectedCode, selectedVersionId).then(loaded => {
      if (!active) return;
      setVersion(loaded);
      setDraft(draftFrom(loaded.resource.content));
      setRuntimeConfiguration(loaded.resource.runtimeConfiguration);
    }).catch(caught => {
      if (active) setError(pushErrorText(caught, 'Не удалось загрузить версию проверки.'));
    }).finally(() => {
      if (active) setLoadingVersion(false);
    });
    return () => {
      active = false;
    };
  }, [loadVersion, selectedVersionBelongsToDetail, selectedCode, selectedVersionId]);

  const versionDraftDirty = useMemo(() => Boolean(
    version?.resource.current
      && (JSON.stringify(draft) !== JSON.stringify(draftFrom(
        version.resource.content,
      ))
        || JSON.stringify(runtimeConfiguration) !== JSON.stringify(version.resource.runtimeConfiguration)),
  ), [draft, runtimeConfiguration, version]);

  const definitionDirty = useMemo(() => Boolean(
    detail && (
      definitionDraft.label !== detail.resource.definition.label
      || definitionDraft.description !== detail.resource.definition.description
    )
  ), [definitionDraft, detail]);

  const draftDirty = !readOnly && (versionDraftDirty || definitionDirty);

  const updateInstructionMarkdown = useCallback((instructionMarkdown: string) => {
    setDraft(current => current.instructionMarkdown === instructionMarkdown
      ? current
      : {
          ...current,
          instructionMarkdown,
        });
  }, []);

  useEffect(() => {
    onDirtyChange?.(draftDirty);
    return () => onDirtyChange?.(false);
  }, [draftDirty, onDirtyChange]);

  useEffect(() => {
    onMetadataDirtyChange?.(!readOnly && definitionDirty);
    return () => onMetadataDirtyChange?.(false);
  }, [definitionDirty, onMetadataDirtyChange, readOnly]);

  const canLeaveDraft = async (): Promise<boolean> => (
    !draftDirty || confirmAction({
      title: 'Сменить версию без сохранения?',
      message: 'В проверке есть несохранённые изменения. При переключении они будут потеряны.',
      confirmLabel: 'Сменить версию',
      cancelLabel: 'Продолжить редактирование',
      tone: 'warning',
    })
  );

  const selectVersion = async (versionId: string) => {
    if (versionId === selectedVersionId || !await canLeaveDraft()) return;
    if (detail) setDefinitionDraft(definitionDraftFrom(detail.resource));
    setSelectedVersionId(versionId);
    onEvaluatorVersionChange?.(versionId);
  };

  const currentVersionId = detail?.resource.definition.currentVersionId ?? null;
  const isCurrent = Boolean(version && version.resource.versionId === currentVersionId);
  const isProduction = Boolean(version?.resource.production);
  const canActivate = Boolean(
    detail?.resource.definition.lifecycleState === 'DRAFT'
      && version?.resource.current
      && version.resource.production,
  );
  const editorReadOnly = readOnly || !isCurrent || busy;
  const structuredComposition = hasFieldLinkedPrompt(
    draft.rendererConfiguration,
  );
  const currentVersionSummary = detail?.resource.versions.find(
    item => item.versionId === currentVersionId,
  );

  const refreshDetail = async (
    code: string,
    nextVersionId = selectedVersionId,
  ) => {
    const loaded = await loadDefinition(code);
    setDetail(loaded);
    setDefinitionDraft(definitionDraftFrom(loaded.resource));
    onEvaluatorChanged?.();
    const target = nextVersionId || loaded.resource.definition.currentVersionId || '';
    setSelectedVersionId(target);
    if (target) {
      const loadedVersion = await loadVersion(code, target);
      setVersion(loadedVersion);
      setDraft(draftFrom(loadedVersion.resource.content));
      setRuntimeConfiguration(loadedVersion.resource.runtimeConfiguration);
    }
  };

  const buildContent = (): PushGlobalEvaluatorContentV1 => {
    const content = contentFrom(draft);
    if (!content.objective || !content.numericRubric
      || content.numericRubric.allowedInputs.length === 0
      || content.numericRubric.procedure.length === 0
      || content.numericRubric.highScoreCriteria.length === 0
      || content.numericRubric.lowScoreCriteria.length === 0) {
      throw new Error('Заполните цель, определение метрики, входы, процедуру и критерии числовой оценки.');
    }
    if (content.examples.some(example => !example.title || !example.description
      || example.expectedScore == null || !example.expectedReason)) {
      throw new Error('Заполните заголовок, текст, оценку и обоснование каждого числового примера.');
    }
    return content;
  };

  const requireNumericRuntime = (): PushEvaluatorRuntimeConfigurationV1 => {
    if (!runtimeConfiguration
      || runtimeConfiguration.configurationVersion !== 'push-configurable-evaluator-runtime-v2'
      || runtimeConfiguration.output.schemaVersion !== 'configurable-evaluator-score-v2'
      || !runtimeConfiguration.output.scoreScale) {
      throw new Error('Переведите настройки выполнения проверки на числовую шкалу v2.');
    }
    return runtimeConfiguration;
  };

  const convertToNumericRubric = () => {
    if (!draft.rendererConfiguration || !version) {
      setError('Для исторической версии без управляемой структуры сначала создайте актуальную v2-версию.');
      return;
    }
    setError('');
    const migratedInstruction = version.resource.compiledPrompt.trim()
      || draft.instructionMarkdown;
    setDraft(current => ({
      ...current,
      instructionMarkdown: migratedInstruction,
      numericRubric: numericRubricFrom(current),
      rendererConfiguration: {
        ...defaultNumericRenderer(current.rendererConfiguration!),
        promptTemplate: SIMPLE_EVALUATOR_PROMPT_TEMPLATE,
        additionalInstructions: migratedInstruction,
      },
      examples: numericExamplesFrom(current.examples),
    }));
    setRuntimeConfiguration(numericRuntimeFrom(version.resource.runtimeConfiguration));
    setNotice('Проверка переведена на числовую оценку. Основное правило редактируется в единой инструкции.');
  };

  const convertToStructuredComposition = () => {
    if (!draft.rendererConfiguration || !draft.numericRubric || !isCurrent) {
      setError('Связать поля можно только в текущей числовой версии.');
      return;
    }
    setError('');
    const migratedInstruction = version?.resource.compiledPrompt.trim()
      || draft.instructionMarkdown;
    setDraft(current => ({
      ...current,
      instructionMarkdown: migratedInstruction,
      rendererConfiguration: {
        ...defaultNumericRenderer(current.rendererConfiguration!),
        promptTemplate: SIMPLE_EVALUATOR_PROMPT_TEMPLATE,
        additionalInstructions: migratedInstruction,
      },
    }));
    setNotice(
      'Фактически сохранённый текст для модели перенесён в единую инструкцию. '
        + 'Проверьте текст перед созданием версии.',
    );
  };

  const saveVersion = async () => {
    if (savingVersion.current || readOnly || !selectedCode || !detail || !version || !isCurrent || busy || definitionDirty) return null;
    savingVersion.current = true;
    setBusyAction('save');
    setError('');
    setNotice('');
    try {
      const body = {
        baseVersionId: currentVersionId, content: buildContent(),
        modelConfiguration: version.resource.modelConfiguration, runtimeConfiguration: requireNumericRuntime(),
      };
      const fingerprint = JSON.stringify([selectedCode, detail.etag, body]);
      if (saveAttempt.current?.fingerprint !== fingerprint) saveAttempt.current = {
        fingerprint, key: createGlobalPushEvaluatorIdempotencyKey(selectedCode.toLowerCase() + '-version'),
      };
      const created = await createGlobalPushEvaluatorVersion(
        selectedCode,
        detail.etag,
        saveAttempt.current.key,
        body,
      );
      setSelectedVersionId(created.resource.versionId);
      setVersion(created);
      setDraft(draftFrom(created.resource.content));
      setRuntimeConfiguration(created.resource.runtimeConfiguration);
      await refreshDetail(selectedCode, created.resource.versionId);
      versionChangeRef.current?.(created.resource.versionId);
      onSavedVersion?.(created.resource.versionId);
      setNotice(`Создана неизменяемая версия v${created.resource.version}.`);
      saveAttempt.current = null;
      setRevisionConflict(false);
      return created.resource.versionId;
    } catch (caught) {
      if (caught instanceof ApiError && caught.status === 412) setRevisionConflict(true);
      setError(pushErrorText(caught, 'Не удалось создать версию глобальной проверки.'));
      return null;
    } finally {
      savingVersion.current = false;
      setBusyAction(null);
    }
  };
  exposedSave.current = saveVersion;

  const saveDefinition = async () => {
    if (readOnly || !selectedCode || !detail || busy || !definitionDirty) return;
    const label = definitionDraft.label.trim();
    const description = definitionDraft.description.trim();
    if (!label || !description) {
      setError('Заполните название и описание проверки.');
      return;
    }
    setBusyAction('metadata');
    setError('');
    setNotice('');
    try {
      const updated = await updateGlobalPushEvaluator(
        selectedCode,
        detail.etag,
        { label, description },
      );
      setDetail(updated);
      setDefinitionDraft(definitionDraftFrom(updated.resource));
      setVersion(current => current ? {
        ...current,
        etag: updated.etag,
        resource: {
          ...current.resource,
          label: updated.resource.definition.label,
          description: updated.resource.definition.description,
          definitionRevision: updated.resource.definition.definitionRevision,
        },
      } : current);
      onEvaluatorChanged?.();
      setNotice('Название и описание сохранены.');
    } catch (caught) {
      if (caught instanceof ApiError && caught.status === 412) setRevisionConflict(true);
      setError(pushErrorText(caught, 'Не удалось сохранить название и описание проверки.'));
    } finally {
      setBusyAction(null);
    }
  };

  const copyLocalInstruction = async () => {
    try {
      if (!navigator.clipboard?.writeText) throw new Error('Clipboard unavailable');
      await navigator.clipboard.writeText(draft.instructionMarkdown);
      setRecoveryNotice('Инструкция скопирована. Название и описание входят только в скачиваемый черновик.');
    } catch {
      setRecoveryNotice('Не удалось скопировать инструкцию. Скачайте локальный черновик — он сохранит все поля.');
    }
  };

  const downloadLocalDraft = () => {
    const blob = new Blob([JSON.stringify({ format: 'push-evaluator-local-draft-v1', evaluatorCode: selectedCode,
      baseVersionId: selectedVersionId, observedEtag: detail?.etag, definition: definitionDraft,
      contentDraft: draft, runtimeConfiguration }, null, 2)], { type: 'application/json;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `${selectedCode}-v${version?.resource.version ?? 'draft'}-local-draft.json`;
    document.body.append(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    setRecoveryNotice('Скачивание черновика начато. Это резервная копия для ручного переноса, не сохранённая версия проверки.');
  };

  const loadCurrentAfterConflict = async () => {
    if (busy || !selectedCode) return;
    const code = selectedCode;
    if (!await confirmAction({ title: 'Загрузить актуальную версию?',
      message: 'Локальные инструкция, название и описание будут заменены сохранёнными данными. Сначала скопируйте инструкцию или скачайте черновик. Автоматического переноса изменений не будет.',
      confirmLabel: 'Загрузить актуальную версию', cancelLabel: 'Оставить мой черновик', tone: 'warning' })) return;
    if (!recoveryMounted.current || recoveryIdentity.current !== code) return;
    setBusyAction('recover');
    try {
      // Read everything before replacing any local field; a failed read must preserve the draft.
      const latest = await loadDefinition(code);
      const target = latest.resource.definition.currentVersionId;
      if (!target) throw new Error('У проверки нет актуальной сохранённой версии. Локальный черновик сохранён.');
      const latestVersion = await loadVersion(code, target);
      if (!recoveryMounted.current || recoveryIdentity.current !== code) return;
      setDetail(latest);
      setVersion(latestVersion);
      setSelectedVersionId(target);
      setDefinitionDraft(definitionDraftFrom(latest.resource));
      setDraft(draftFrom(latestVersion.resource.content));
      setRuntimeConfiguration(latestVersion.resource.runtimeConfiguration);
      saveAttempt.current = null;
      setRevisionConflict(false);
      setRecoveryNotice('');
      setError('');
      setNotice('Актуальная версия загружена. Локальные изменения не переносились и не отправлялись на сервер.');
      versionChangeRef.current?.(target);
      onEvaluatorChanged?.();
    } catch (caught) {
      if (recoveryMounted.current && recoveryIdentity.current === code) setRecoveryNotice(pushErrorText(caught, 'Не удалось загрузить актуальную версию. Локальный черновик сохранён.'));
    } finally {
      if (recoveryMounted.current && recoveryIdentity.current === code) setBusyAction(null);
    }
  };

  const publishVersion = async () => {
    if (readOnly || !selectedCode || !detail || !version || !isCurrent || busy || draftDirty) return;
    setBusyAction('publish');
    setError('');
    setNotice('');
    try {
      await moveGlobalPushEvaluatorLabel(
        selectedCode,
        'PRODUCTION',
        detail.etag,
        { versionId: version.resource.versionId },
      );
      await refreshDetail(selectedCode, version.resource.versionId);
      setNotice(`Версия v${version.resource.version} назначена рабочей.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось назначить рабочую версию.'));
    } finally {
      setBusyAction(null);
    }
  };

  const activateEvaluator = async () => {
    if (readOnly || !selectedCode || !detail || !version || !canActivate || busy || draftDirty) return;
    setBusyAction('activate');
    setError('');
    setNotice('');
    try {
      await activateGlobalPushEvaluator(
        selectedCode,
        detail.etag,
        { versionId: version.resource.versionId },
      );
      await refreshDetail(selectedCode, version.resource.versionId);
      setNotice('Глобальная проверка активирована и доступна для подключения в профили.');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось активировать глобальную проверку.'));
    } finally {
      setBusyAction(null);
    }
  };

  return (
    <section
      className={`${styles.editor} ${surface === 'drawer' ? styles.embeddedEditor : styles.pageEditor}`}
      aria-label="Редактор глобальной проверки"
      aria-busy={loadingDetail || busy}
      data-push-global-evaluator-editor="true"
      data-editor-surface={surface}
    >
          {error && version && (
            <PushFeedbackBanner intent="error" title="Действие не выполнено">
              {error}
            </PushFeedbackBanner>
          )}
          {notice && (
            <PushFeedbackBanner intent="success" title="Операция завершена">
              {notice}
            </PushFeedbackBanner>
          )}
          {revisionConflict && version && <PushFeedbackBanner intent="warning" title="Проверка изменена в другой сессии">
            <div className={styles.recoveryContent}>
              <span>Ваш черновик остался в редакторе. Скопируйте инструкцию или скачайте все локальные поля перед загрузкой актуальной версии. Чужие изменения не перезаписаны.</span>
              <div className={styles.recoveryActions}>
                <PushButton appearance="subtle" disabled={busy} onClick={() => { void copyLocalInstruction(); }}>Скопировать мою инструкцию</PushButton>
                <PushButton appearance="subtle" disabled={busy} onClick={downloadLocalDraft}>Скачать локальный черновик</PushButton>
                <PushButton disabled={busy} onClick={() => { void loadCurrentAfterConflict(); }}>
                  {busyAction === 'recover' ? 'Загружаем актуальную версию…' : 'Загрузить актуальную версию'}
                </PushButton>
              </div>
              {recoveryNotice && <p role="status">{recoveryNotice}</p>}
            </div>
          </PushFeedbackBanner>}
          {!selectedCode ? (
            <PushPageState kind="empty" title="Выберите проверку" />
          ) : loadingDetail && !version ? (
            <PushPageState kind="loading" title="Загружаем версию…" />
          ) : !detail || !version ? (
            <PushPageState
              kind="error"
              title="Версия проверки недоступна"
              description={error || 'Не удалось получить данные версии. Повторите загрузку.'}
              actionLabel="Повторить"
              onAction={() => setReloadKey(value => value + 1)}
            />
          ) : (
            <>
              <div className={styles.editorHeader}>
                <section
                  className={styles.definitionFields}
                  aria-label="Название и описание"
                >
                  <PushField label="Название">
                    <PushInput
                      value={definitionDraft.label}
                      required
                      maxLength={200}
                      disabled={busy}
                      readOnly={readOnly || !isCurrent}
                      onChange={(_, data) => setDefinitionDraft(current => ({
                        ...current,
                        label: data.value,
                      }))}
                    />
                  </PushField>
                  <PushField label="Описание">
                    <PushTextarea
                      value={definitionDraft.description}
                      required
                      maxLength={2000}
                      disabled={busy}
                      readOnly={readOnly || !isCurrent}
                      onChange={(_, data) => setDefinitionDraft(current => ({
                        ...current,
                        description: data.value,
                      }))}
                      rows={1}
                      resize="none"
                      autoResize
                    />
                  </PushField>
                </section>
                <div className={styles.versionSelector}>
                  <PushField label="Версия">
                    <PushSelect
                      value={selectedVersionId}
                      disabled={loadingDetail || busy}
                      onChange={event => { void selectVersion(event.target.value); }}
                    >
                      {detail.resource.versions.map(item => (
                        <option key={item.versionId} value={item.versionId}>{versionLabel(item)}</option>
                      ))}
                    </PushSelect>
                  </PushField>
                </div>
              </div>

              {readOnly && <PushFeedbackBanner intent="info" title="Только просмотр">
                Изменять глобальное определение может администратор каталога. Данные исполнения относятся к выбранному проекту.
              </PushFeedbackBanner>}
              {!isCurrent && (
                <PushFeedbackBanner intent="warning" title="Историческая версия">
                  <div className={styles.feedbackContent}>
                    <span>
                      Открыта неизменяемая v{version.resource.version}. Ниже показан
                      фактически сохранённый текст для модели этой версии. Если она использует
                      старый цельный шаблон, поля конструктора могли не входить в
                      отправленный модели текст.
                    </span>
                    {currentVersionId && currentVersionSummary && (
                      <PushButton
                        appearance="primary"
                        onClick={() => { void selectVersion(currentVersionId); }}
                        disabled={busy}
                      >
                        Открыть текущую v{currentVersionSummary.version}
                      </PushButton>
                    )}
                  </div>
                </PushFeedbackBanner>
              )}

              {!readOnly && !draft.numericRubric && isCurrent && (
                <PushFeedbackBanner
                  intent="warning"
                  title="Нужна числовая рубрика"
                >
                  <div className={styles.feedbackContent}>
                    <span>
                      Эта версия возвращает категориальный статус. Для формул с
                      весами нужны оценка, короткое объяснение и проверяемые
                      доказательства.
                    </span>
                    <PushButton
                      appearance="primary"
                      onClick={convertToNumericRubric}
                      disabled={busy}
                    >
                      Перевести в числовую рубрику
                    </PushButton>
                  </div>
                </PushFeedbackBanner>
              )}

              {draft.numericRubric && !structuredComposition && (
                <PushFeedbackBanner
                  intent="warning"
                  title="Исторический формат настройки"
                >
                  <div className={styles.feedbackContent}>
                    <span>
                      При сохранении новой версии фактически отправлявшийся
                      текст для модели станет единой редактируемой инструкцией. Скрытые
                      поля больше не будут менять её содержимое.
                    </span>
                    {!readOnly && isCurrent && (
                      <PushButton
                        appearance="primary"
                        onClick={convertToStructuredComposition}
                        disabled={busy}
                      >
                        Перейти на единую инструкцию
                      </PushButton>
                    )}
                  </div>
                </PushFeedbackBanner>
              )}

              <section className={`${styles.formSection} ${styles.instructionSection}`}>
                <PushEvaluatorInstructionEditor
                  value={draft.instructionMarkdown}
                  readOnly={editorReadOnly}
                  onChange={updateInstructionMarkdown}
                />
              </section>

              {surface === 'page' && <details className={styles.savedConfiguration}>
                <summary>Сохранённая конфигурация версии v{version.resource.version}</summary>
                <p>Это определение версии, не фактическая конфигурация проектного запуска. Название и описание — текущие метаданные проверки, их история здесь не восстанавливается.</p>
                <h3>Скомпилированная инструкция модели</h3>
                <pre>{version.resource.compiledPrompt}</pre>
                <h3>Модель и параметры</h3>
                <pre>{JSON.stringify(version.resource.modelConfiguration, null, 2)}</pre>
                <h3>Входы и схема результата</h3>
                <pre>{JSON.stringify(version.resource.runtimeConfiguration, null, 2)}</pre>
              </details>}
              {!readOnly && <EditorActions surface={surface}>
                <PushButton
                  id={surface === 'page' ? 'push-evaluator-save-metadata' : undefined}
                  icon={busyAction === 'metadata'
                    ? <PushSpinner size="tiny" aria-label="Сохраняем сведения" />
                    : <Save />}
                  onClick={() => { void saveDefinition(); }}
                  disabled={busy || !definitionDirty}
                >
                  {busyAction === 'metadata' ? 'Сохраняем…' : 'Сохранить сведения'}
                </PushButton>
                <PushButton
                  appearance="primary"
                  icon={busyAction === 'save'
                    ? <PushSpinner size="tiny" aria-label="Создаём версию" />
                    : <Save />}
                  onClick={() => { void saveVersion(); }}
                  disabled={busy || !isCurrent || definitionDirty}
                >
                  {busyAction === 'save' ? 'Создаём версию…' : 'Создать версию'}
                </PushButton>
                <PushButton
                  icon={busyAction === 'publish'
                    ? <PushSpinner size="tiny" aria-label="Назначаем рабочую версию" />
                    : <Check />}
                  onClick={() => { void publishVersion(); }}
                  disabled={busy || !isCurrent || isProduction || draftDirty}
                >
                  {busyAction === 'publish'
                    ? 'Назначаем…'
                    : 'Назначить рабочей'}
                </PushButton>
                {detail.resource.definition.lifecycleState === 'DRAFT' && (
                  <PushButton
                    appearance="primary"
                    icon={busyAction === 'activate'
                      ? <PushSpinner size="tiny" aria-label="Активируем проверку" />
                      : undefined}
                    onClick={() => { void activateEvaluator(); }}
                    disabled={busy || !canActivate || draftDirty}
                  >
                    {busyAction === 'activate'
                      ? 'Активируем…'
                      : 'Активировать проверку'}
                  </PushButton>
                )}
              </EditorActions>}

            </>
          )}
    </section>
  );
};

export default PushGlobalEvaluatorEditor;
