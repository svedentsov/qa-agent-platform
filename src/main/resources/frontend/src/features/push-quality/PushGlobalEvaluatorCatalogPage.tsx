import {
  Button,
  Field,
  Input,
  Select,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  Checkmark20Regular,
  Delete20Regular,
  Eye20Regular,
  Save20Regular,
} from '@fluentui/react-icons';
import React, { useEffect, useMemo, useState } from 'react';
import { diffLines } from 'diff';
import { confirmAction } from '../../components/confirmation';
import { AppPageState, AppStatusBadge } from '../../components/fluent';
import {
  activateGlobalPushEvaluator,
  createGlobalPushEvaluatorIdempotencyKey,
  createGlobalPushEvaluatorVersion,
  getGlobalPushEvaluator,
  getGlobalPushEvaluatorVersion,
  moveGlobalPushEvaluatorLabel,
  previewGlobalPushEvaluator,
  type PushGlobalEvaluatorContentV1,
  type PushGlobalEvaluatorDetailV1,
  type PushGlobalEvaluatorEnvelope,
  type PushGlobalEvaluatorExampleV1,
  type PushEvaluatorNumericRubricV1,
  type PushGlobalEvaluatorPreviewV1,
  type PushGlobalEvaluatorRendererConfigurationV1,
  type PushGlobalEvaluatorVersionV1,
} from './pushGlobalEvaluatorApi';
import type { PushEvaluatorRuntimeConfigurationV1 } from './pushQualityAuditApiContract.generated';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushGlobalEvaluatorCatalogPage.module.css';

type GlobalEvaluatorDraft = {
  objective: string;
  applicability: string;
  violationCriteria: string;
  compliantCriteria: string;
  exclusions: string;
  exceptions: string;
  requiredContext: string;
  requiredReferenceTypes: string;
  missingContextOutcome: PushGlobalEvaluatorContentV1['missingContextOutcome'];
  examples: PushGlobalEvaluatorExampleV1[];
  rendererConfiguration: PushGlobalEvaluatorRendererConfigurationV1 | null;
  numericRubric: PushEvaluatorNumericRubricV1 | null;
};

type GlobalEvaluatorExampleKind = PushGlobalEvaluatorExampleV1['kind'];
type GlobalEvaluatorExampleOutcome = PushGlobalEvaluatorExampleV1['expectedOutcome'];
type GlobalEvaluatorReasonCode = PushGlobalEvaluatorExampleV1['expectedReasonCodes'][number];
type GlobalEvaluatorEvidence = PushGlobalEvaluatorExampleV1['expectedEvidence'][number];

const lines = (values: string[]): string => values.join('\n');

const parseLines = (value: string): string[] => Array.from(new Set(
  value.split(/\r?\n/u).map(item => item.trim()).filter(Boolean),
));

type ProjectReferenceType = NonNullable<
  PushGlobalEvaluatorContentV1['requiredReferenceTypes']
>[number];

const PROJECT_REFERENCE_TYPES = [
  'COUNTRY_POLICY',
  'HOLIDAY_POLICY',
  'LEGAL_REFERENCE',
  'EMOJI_COMPATIBILITY_POLICY',
  'PRODUCT_CATALOG',
  'EDITORIAL_LEXICON',
  'PAIN_WORD_LIST',
  'BRAND_DICTIONARY',
  'WORD_REPLACEMENTS',
  'EXCEPTIONS',
  'EMOJI_ALLOWLIST',
] as const satisfies readonly ProjectReferenceType[];

const parseReferenceTypes = (value: string): ProjectReferenceType[] => {
  const values = parseLines(value);
  const invalid = values.filter(item => !PROJECT_REFERENCE_TYPES.includes(
    item as ProjectReferenceType,
  ));
  if (invalid.length > 0) {
    throw new Error(`Неизвестные типы проектных справочников: ${invalid.join(', ')}.`);
  }
  return values as ProjectReferenceType[];
};

const draftFrom = (content: PushGlobalEvaluatorContentV1): GlobalEvaluatorDraft => ({
  objective: content.objective,
  applicability: lines(content.applicability),
  violationCriteria: lines(content.violationCriteria),
  compliantCriteria: lines(content.compliantCriteria),
  exclusions: lines(content.exclusions),
  exceptions: lines(content.exceptions),
  requiredContext: lines(content.requiredContext),
  requiredReferenceTypes: lines(content.requiredReferenceTypes ?? []),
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
});

const contentFrom = (draft: GlobalEvaluatorDraft): PushGlobalEvaluatorContentV1 => {
  if (!draft.rendererConfiguration) {
    throw new Error('У исторической версии нет управляемой конфигурации renderer.');
  }
  if (!draft.numericRubric
    || draft.rendererConfiguration.configurationVersion
      !== 'push-evaluator-template-renderer-configuration-v2') {
    throw new Error('Переведите проверку на числовую рубрику v3.');
  }
  return {
    contentVersion: 'push-evaluator-template-content-v3',
    objective: draft.objective.trim(),
    applicability: parseLines(draft.applicability),
    violationCriteria: parseLines(draft.violationCriteria),
    compliantCriteria: parseLines(draft.compliantCriteria),
    exclusions: parseLines(draft.exclusions),
    exceptions: parseLines(draft.exceptions),
    requiredContext: parseLines(draft.requiredContext),
    requiredReferenceTypes: parseReferenceTypes(draft.requiredReferenceTypes),
    missingContextOutcome: draft.missingContextOutcome,
    examples: draft.examples.map(example => ({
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
      promptTemplate: draft.rendererConfiguration.promptTemplate.trim(),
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
  };
};

const emptyDraft: GlobalEvaluatorDraft = {
  objective: '',
  applicability: '',
  violationCriteria: '',
  compliantCriteria: '',
  exclusions: '',
  exceptions: '',
  requiredContext: '',
  requiredReferenceTypes: '',
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  examples: [],
  rendererConfiguration: null,
  numericRubric: null,
};

const EXAMPLE_KIND_OPTIONS: Array<{ value: GlobalEvaluatorExampleKind; label: string }> = [
  { value: 'COMPLIANT', label: 'Соответствие' },
  { value: 'VIOLATION', label: 'Нарушение' },
  { value: 'NEAR_MISS', label: 'Пограничный случай' },
  { value: 'EXCEPTION', label: 'Исключение' },
  { value: 'MISSING_CONTEXT', label: 'Нет контекста' },
];

const NUMERIC_EXAMPLE_KIND_OPTIONS: Array<{ value: GlobalEvaluatorExampleKind; label: string }> = [
  { value: 'GOOD', label: 'Высокая оценка' },
  { value: 'BAD', label: 'Низкая оценка' },
  { value: 'BOUNDARY', label: 'Пограничная оценка' },
  { value: 'REFERENCE', label: 'Справочный контекст' },
  { value: 'MISSING_REFERENCE', label: 'Нет справочного контекста' },
];

const OUTCOME_OPTIONS: Array<{ value: GlobalEvaluatorExampleOutcome; label: string }> = [
  { value: 'COMPLIANT', label: 'Соответствие' },
  { value: 'MINOR_DEVIATION', label: 'Небольшое отклонение' },
  { value: 'MAJOR_DEVIATION', label: 'Существенное отклонение' },
  { value: 'VIOLATION', label: 'Нарушение' },
  { value: 'REVIEW', label: 'Ручная проверка' },
  { value: 'ABSTAIN', label: 'Недостаточно данных' },
];

const REASON_CODE_OPTIONS: Array<{ value: GlobalEvaluatorReasonCode; label: string }> = [
  { value: 'RULE_COMPLIANT', label: 'Правило соблюдено' },
  { value: 'MINOR_DEVIATION_OBSERVED', label: 'Небольшое отклонение' },
  { value: 'MAJOR_DEVIATION_OBSERVED', label: 'Существенное отклонение' },
  { value: 'RULE_VIOLATION_OBSERVED', label: 'Нарушение правила' },
  { value: 'MANUAL_REVIEW_REQUIRED', label: 'Нужна ручная проверка' },
];

const newExample = (): PushGlobalEvaluatorExampleV1 => ({
  kind: 'GOOD',
  title: '',
  description: '',
  context: {},
  expectedOutcome: null,
  expectedReasonCodes: [],
  expectedEvidence: [],
  expectedScore: 1,
  expectedReason: '',
});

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
  configurationVersion: 'push-evaluator-template-renderer-configuration-v2',
  promptTemplate: [
    'Роль оценщика:',
    '{{judgeRole}}',
    '',
    'Выполни только проверку {{evaluatorCode}}.',
    '',
    'Определение метрики:',
    '{{metricDefinition}}',
    '',
    'Разрешённые входы:',
    '{{allowedInputs}}',
    '',
    'Применимость:',
    '{{applicability}}',
    '',
    'Процедура оценки:',
    '{{procedure}}',
    '',
    'Признаки высокой оценки:',
    '{{highScoreCriteria}}',
    '',
    'Признаки низкой оценки:',
    '{{lowScoreCriteria}}',
    '',
    'Требования к краткому объяснению:',
    '{{reasonPolicy}}',
    '',
    'Требования к доказательствам:',
    '{{evidencePolicy}}',
    '',
    'Не учитывать:',
    '{{exclusions}}',
    '',
    'Исключения:',
    '{{exceptions}}',
    '',
    'Обязательный контекст:',
    '{{requiredContext}}',
    '',
    'Якорная шкала:',
    '{{anchors}}',
    '',
    'Примеры:',
    '{{examples}}',
    '',
    'Верни только JSON с полями score, reason и evidence. Не возвращай бизнес-статус, verdict, вес или итог аудита.',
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
    version.production ? 'production' : '',
  ].filter(Boolean).join(', ');
  return `v${version.version}${labels ? ` · ${labels}` : ''}`;
};

export type PushGlobalEvaluatorEditorProps = {
  evaluatorCode: string;
  evaluatorVersionId?: string;
  onEvaluatorVersionChange?: (versionId: string) => void;
  onDirtyChange?: (dirty: boolean) => void;
  onEvaluatorChanged?: () => void;
};

export const PushGlobalEvaluatorEditor: React.FC<
  PushGlobalEvaluatorEditorProps
> = ({
  evaluatorCode,
  evaluatorVersionId = '',
  onEvaluatorVersionChange,
  onDirtyChange,
  onEvaluatorChanged,
}) => {
  const selectedCode = evaluatorCode;
  const [detail, setDetail] = useState<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1> | null>(null);
  const [selectedVersionId, setSelectedVersionId] = useState(evaluatorVersionId);
  const [version, setVersion] = useState<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1> | null>(null);
  const [draft, setDraft] = useState<GlobalEvaluatorDraft>(emptyDraft);
  const [runtimeConfiguration, setRuntimeConfiguration] = useState<PushEvaluatorRuntimeConfigurationV1 | null>(null);
  const [preview, setPreview] = useState<PushGlobalEvaluatorPreviewV1 | null>(null);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  useEffect(() => {
    if (evaluatorVersionId && evaluatorVersionId !== selectedVersionId) {
      setSelectedVersionId(evaluatorVersionId);
    }
  }, [evaluatorVersionId]);

  useEffect(() => {
    if (!selectedCode) {
      setDetail(null);
      setVersion(null);
      setRuntimeConfiguration(null);
      return;
    }
    let active = true;
    setLoadingDetail(true);
    setError('');
    setNotice('');
    setPreview(null);
    void getGlobalPushEvaluator(selectedCode).then(loaded => {
      if (!active) return;
      setDetail(loaded);
      const requestedBelongs = loaded.resource.versions.some(
        item => item.versionId === evaluatorVersionId,
      );
      const nextVersionId = (requestedBelongs ? evaluatorVersionId : '')
        || loaded.resource.definition.currentVersionId
        || loaded.resource.versions[0]?.versionId
        || '';
      setSelectedVersionId(nextVersionId);
      onEvaluatorVersionChange?.(nextVersionId);
    }).catch(caught => {
      if (active) setError(pushErrorText(caught, 'Не удалось открыть глобальную проверку.'));
    }).finally(() => {
      if (active) setLoadingDetail(false);
    });
    return () => {
      active = false;
    };
  }, [onEvaluatorVersionChange, selectedCode, evaluatorVersionId]);

  useEffect(() => {
    const selectedVersionBelongsToDetail = Boolean(
      selectedCode
        && selectedVersionId
        && detail?.resource.definition.evaluatorCode === selectedCode
        && detail.resource.versions.some(item => item.versionId === selectedVersionId),
    );
    if (!selectedVersionBelongsToDetail) {
      setVersion(null);
      return;
    }
    let active = true;
    setLoadingDetail(true);
    setPreview(null);
    void getGlobalPushEvaluatorVersion(selectedCode, selectedVersionId).then(loaded => {
      if (!active) return;
      setVersion(loaded);
      setDraft(draftFrom(loaded.resource.content));
      setRuntimeConfiguration(loaded.resource.runtimeConfiguration);
    }).catch(caught => {
      if (active) setError(pushErrorText(caught, 'Не удалось загрузить версию проверки.'));
    }).finally(() => {
      if (active) setLoadingDetail(false);
    });
    return () => {
      active = false;
    };
  }, [detail, selectedCode, selectedVersionId]);

  const compiledPromptDiff = useMemo(() => (
    preview && version
      ? diffLines(version.resource.compiledPrompt, preview.compiledPrompt)
      : []
  ), [preview, version]);
  const draftDirty = useMemo(() => Boolean(
    version?.resource.current
      && (JSON.stringify(draft) !== JSON.stringify(draftFrom(version.resource.content))
        || JSON.stringify(runtimeConfiguration) !== JSON.stringify(version.resource.runtimeConfiguration)),
  ), [draft, runtimeConfiguration, version]);

  useEffect(() => {
    onDirtyChange?.(draftDirty);
    return () => onDirtyChange?.(false);
  }, [draftDirty, onDirtyChange]);

  const canLeaveDraft = async (): Promise<boolean> => (
    !draftDirty || confirmAction({
      title: 'Закрыть без сохранения?',
      message: 'Есть несохранённые изменения проверки. Закрыть их без сохранения?',
      confirmLabel: 'Закрыть без сохранения',
      cancelLabel: 'Продолжить редактирование',
      tone: 'warning',
    })
  );

  const selectVersion = async (versionId: string) => {
    if (versionId === selectedVersionId || !await canLeaveDraft()) return;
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

  const refreshDetail = async (
    code: string,
    nextVersionId = selectedVersionId,
  ) => {
    const loaded = await getGlobalPushEvaluator(code);
    setDetail(loaded);
    onEvaluatorChanged?.();
    const target = nextVersionId || loaded.resource.definition.currentVersionId || '';
    setSelectedVersionId(target);
    if (target) {
      const loadedVersion = await getGlobalPushEvaluatorVersion(code, target);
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
      throw new Error('Заполните title, description, score и reason каждого числового примера.');
    }
    return content;
  };

  const requireNumericRuntime = (): PushEvaluatorRuntimeConfigurationV1 => {
    if (!runtimeConfiguration
      || runtimeConfiguration.configurationVersion !== 'push-configurable-evaluator-runtime-v2'
      || runtimeConfiguration.output.schemaVersion !== 'configurable-evaluator-score-v2'
      || !runtimeConfiguration.output.scoreScale) {
      throw new Error('Переведите runtime проверки на числовую шкалу v2.');
    }
    return runtimeConfiguration;
  };

  const convertToNumericRubric = () => {
    if (!draft.rendererConfiguration || !version) {
      setError('Для исторической версии без управляемой структуры сначала создайте актуальную v2-версию.');
      return;
    }
    setError('');
    setPreview(null);
    setDraft(current => ({
      ...current,
      numericRubric: numericRubricFrom(current),
      rendererConfiguration: defaultNumericRenderer(current.rendererConfiguration!),
      examples: numericExamplesFrom(current.examples),
    }));
    setRuntimeConfiguration(numericRuntimeFrom(version.resource.runtimeConfiguration));
    setNotice('Создан черновик числовой рубрики v3. Проверьте каждый якорь и заполните три обязательных примера перед сохранением.');
  };

  const runPreview = async () => {
    if (!selectedCode || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const loaded = await previewGlobalPushEvaluator(selectedCode, {
        content: buildContent(),
        runtimeConfiguration: requireNumericRuntime(),
      });
      setPreview(loaded);
      setNotice(loaded.lintIssues.length === 0
        ? 'Preview построен, ошибок lint нет.'
        : `Preview построен: замечаний lint — ${loaded.lintIssues.length}.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось построить preview.'));
    } finally {
      setBusy(false);
    }
  };

  const saveVersion = async () => {
    if (!selectedCode || !detail || !version || !isCurrent || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const created = await createGlobalPushEvaluatorVersion(
        selectedCode,
        detail.etag,
        createGlobalPushEvaluatorIdempotencyKey(`${selectedCode.toLowerCase()}-version`),
        {
          baseVersionId: currentVersionId,
          content: buildContent(),
          modelConfiguration: version.resource.modelConfiguration,
          runtimeConfiguration: requireNumericRuntime(),
        },
      );
      setSelectedVersionId(created.resource.versionId);
      setVersion(created);
      setDraft(draftFrom(created.resource.content));
      setRuntimeConfiguration(created.resource.runtimeConfiguration);
      await refreshDetail(selectedCode, created.resource.versionId);
      setPreview(null);
      setNotice(`Создана неизменяемая версия v${created.resource.version}.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось создать версию глобальной проверки.'));
    } finally {
      setBusy(false);
    }
  };

  const publishVersion = async () => {
    if (!selectedCode || !detail || !version || !isCurrent || busy) return;
    setBusy(true);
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
      setNotice(`Версия v${version.resource.version} назначена production.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось назначить production-версию.'));
    } finally {
      setBusy(false);
    }
  };

  const activateEvaluator = async () => {
    if (!selectedCode || !detail || !version || !canActivate || busy) return;
    setBusy(true);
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
      setBusy(false);
    }
  };

  const updateExample = (
    index: number,
    next: PushGlobalEvaluatorExampleV1,
  ) => {
    setDraft(current => ({
      ...current,
      examples: current.examples.map((example, candidateIndex) => (
        candidateIndex === index ? next : example
      )),
    }));
  };

  const removeExample = (index: number) => {
    setDraft(current => ({
      ...current,
      examples: current.examples.filter((_, candidateIndex) => candidateIndex !== index),
    }));
  };

  return (
    <section
      className={`${styles.editor} ${styles.embeddedEditor}`}
      aria-label="Редактор глобальной проверки"
      data-push-global-evaluator-editor="true"
    >
          {error && <div role="alert" className={styles.error}>{error}</div>}
          {notice && <div role="status" className={styles.notice}>{notice}</div>}
          {!selectedCode ? (
            <AppPageState kind="empty" title="Выберите проверку" />
          ) : loadingDetail && !version ? (
            <AppPageState kind="loading" title="Загружаем версию…" />
          ) : !detail || !version ? (
            <AppPageState kind="error" title="Версия проверки недоступна" />
          ) : (
            <>
              <div className={styles.editorHeader}>
                <div>
                  <div className={styles.titleLine}>
                    <Text as="h2" size={700} weight="semibold">{detail.resource.definition.label}</Text>
                    <AppStatusBadge tone={detail.resource.definition.lifecycleState === 'ACTIVE' ? 'success' : 'warning'}>
                      {detail.resource.definition.lifecycleState}
                    </AppStatusBadge>
                  </div>
                  <Text>{detail.resource.definition.description}</Text>
                  <div className={styles.coordinates}>
                    <code>{selectedCode}</code>
                    <span>revision {detail.resource.definition.definitionRevision}</span>
                  </div>
                </div>
                <div className={styles.versionSelector}>
                  <Field label="Версия">
                    <Select
                      value={selectedVersionId}
                      onChange={event => { void selectVersion(event.target.value); }}
                    >
                      {detail.resource.versions.map(item => (
                        <option key={item.versionId} value={item.versionId}>{versionLabel(item)}</option>
                      ))}
                    </Select>
                  </Field>
                  <dl
                    className={styles.versionIdentity}
                    role="group"
                    aria-label="Идентификаторы глобальной версии"
                  >
                    <div>
                      <dt>Global version UUID</dt>
                      <dd><code>{version.resource.versionId}</code></dd>
                    </div>
                    <div>
                      <dt>Prompt digest</dt>
                      <dd><code>{version.resource.promptDigest}</code></dd>
                    </div>
                  </dl>
                </div>
              </div>

              {!isCurrent && (
                <div className={styles.historyNotice}>
                  Открыта историческая immutable-версия. Для редактирования выберите текущую.
                </div>
              )}

              {!draft.numericRubric && isCurrent && (
                <div className={styles.historyNotice}>
                  <div>
                    <strong>Эта версия возвращает категориальный статус.</strong>{' '}
                    Для формул с весами нужна числовая rubric v3: score, короткий reason и проверяемое evidence.
                  </div>
                  <Button appearance="primary" onClick={convertToNumericRubric} disabled={busy}>
                    Перевести в числовую рубрику
                  </Button>
                </div>
              )}

              <section className={styles.formSection} aria-labelledby="global-evaluator-rule-heading">
                <div className={styles.sectionHeading}>
                  <div>
                    <Text id="global-evaluator-rule-heading" as="h3" size={500} weight="semibold">
                      {draft.numericRubric ? 'Критерий оценки' : 'Логика решения'}
                    </Text>
                    <Text>
                      {draft.numericRubric
                        ? 'Кратко назовите одну измеряемую характеристику; подробная шкала задаётся ниже.'
                        : 'Опишите одно наблюдаемое правило без технических деталей вызова модели.'}
                    </Text>
                  </div>
                </div>
                <div className={styles.formGrid}>
                  <Field label="Цель проверки" className={styles.fullWidth}>
                    <Textarea
                      value={draft.objective}
                      onChange={(_, data) => setDraft(current => ({ ...current, objective: data.value }))}
                      resize="vertical"
                      readOnly={!isCurrent}
                    />
                  </Field>
                  <ListField label="Когда применять" value={draft.applicability} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, applicability: value }))} />
                  {!draft.numericRubric && (
                    <>
                      <ListField label="Критерии нарушения" value={draft.violationCriteria} readOnly={!isCurrent}
                        onChange={value => setDraft(current => ({ ...current, violationCriteria: value }))} />
                      <ListField label="Критерии соответствия" value={draft.compliantCriteria} readOnly={!isCurrent}
                        onChange={value => setDraft(current => ({ ...current, compliantCriteria: value }))} />
                    </>
                  )}
                </div>
              </section>

              {draft.numericRubric && (
                <>
                  <NumericRubricEditor
                    value={draft.numericRubric}
                    readOnly={!isCurrent}
                    onChange={numericRubric => setDraft(current => ({
                      ...current,
                      numericRubric,
                    }))}
                  />
                  <ScoreScaleEditor
                    value={runtimeConfiguration}
                    readOnly={!isCurrent}
                    onChange={setRuntimeConfiguration}
                  />
                </>
              )}

              <section className={styles.formSection} aria-labelledby="global-evaluator-context-heading">
                <div className={styles.sectionHeading}>
                  <div>
                    <Text id="global-evaluator-context-heading" as="h3" size={500} weight="semibold">Контекст и границы</Text>
                    <Text>Зафиксируйте исключения и поведение при отсутствии обязательных данных.</Text>
                  </div>
                </div>
                <div className={styles.formGrid}>
                  <ListField label="Исключения из проверки" value={draft.exclusions} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, exclusions: value }))} />
                  <ListField label="Разрешённые исключения" value={draft.exceptions} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, exceptions: value }))} />
                  <ListField label="Обязательный контекст" value={draft.requiredContext} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, requiredContext: value }))} />
                  <ListField
                    label="Типы проектных справочников"
                    value={draft.requiredReferenceTypes}
                    readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({
                      ...current,
                      requiredReferenceTypes: value,
                    }))}
                  />
                  <Field label="Если контекста нет">
                    <Select
                      value={draft.missingContextOutcome}
                      disabled={!isCurrent}
                      onChange={event => setDraft(current => ({
                        ...current,
                        missingContextOutcome: event.target.value as GlobalEvaluatorDraft['missingContextOutcome'],
                      }))}
                    >
                      <option value="NO_CONTEXT_REQUIRED">Контекст не нужен</option>
                      <option value="NOT_APPLICABLE">Не применимо</option>
                      <option value="REVIEW">Ручная проверка</option>
                      <option value="REVIEW_FACT_CHECK">Проверка фактов</option>
                      <option value="DEFERRED">Отложить</option>
                    </Select>
                  </Field>
                </div>
              </section>

              <ExamplesEditor
                value={draft.examples}
                numeric={Boolean(draft.numericRubric)}
                readOnly={!isCurrent}
                onAdd={() => setDraft(current => ({
                  ...current,
                  examples: [...current.examples, newExample()],
                }))}
                onChange={updateExample}
                onRemove={removeExample}
              />

              <RendererConfigurationEditor
                value={draft.rendererConfiguration}
                readOnly={!isCurrent}
                onChange={rendererConfiguration => setDraft(current => ({
                  ...current,
                  rendererConfiguration,
                }))}
              />

              <div className={styles.actions}>
                <Button icon={<Eye20Regular />} onClick={() => { void runPreview(); }} disabled={busy}>
                  Preview и lint
                </Button>
                <Button appearance="primary" icon={<Save20Regular />} onClick={() => { void saveVersion(); }} disabled={busy || !isCurrent}>
                  Создать новую версию
                </Button>
                <Button icon={<Checkmark20Regular />} onClick={() => { void publishVersion(); }} disabled={busy || !isCurrent || isProduction}>
                  Сделать production
                </Button>
                {detail.resource.definition.lifecycleState === 'DRAFT' && (
                  <Button appearance="primary" onClick={() => { void activateEvaluator(); }} disabled={busy || !canActivate}>
                    Активировать проверку
                  </Button>
                )}
              </div>

              <section className={styles.preview} aria-labelledby="compiled-prompt-heading">
                <div className={styles.previewHeading}>
                  <Text id="compiled-prompt-heading" as="h3" size={500} weight="semibold">Скомпилированный prompt</Text>
                  <span>{preview ? `digest ${preview.promptDigest.slice(0, 12)}…` : `v${version.resource.version}`}</span>
                </div>
                {(preview?.lintIssues ?? version.resource.lintIssues).length > 0 && (
                  <ul className={styles.lintList}>
                    {(preview?.lintIssues ?? version.resource.lintIssues).map((issue, index) => (
                      <li key={`${issue.code}-${issue.line}-${issue.column}-${index}`}>
                        <strong>{issue.severity}</strong> · {issue.code}: {issue.message}
                      </li>
                    ))}
                  </ul>
                )}
                <details className={styles.previewDisclosure} open={Boolean(preview)}>
                  <summary>Показать полный текст, который получит модель</summary>
                  <pre>{preview?.compiledPrompt ?? version.resource.compiledPrompt}</pre>
                </details>
                {preview && (
                  <details className={styles.previewDisclosure}>
                    <summary>Изменения относительно v{version.resource.version}</summary>
                    <pre className={styles.promptDiff}>
                      {compiledPromptDiff.map((part, index) => (
                        <span
                          key={`${part.added ? 'added' : part.removed ? 'removed' : 'same'}-${index}`}
                          className={part.added
                            ? styles.promptDiffAdded
                            : part.removed ? styles.promptDiffRemoved : undefined}
                        >
                          {part.value}
                        </span>
                      ))}
                    </pre>
                  </details>
                )}
              </section>
            </>
          )}
    </section>
  );
};

const ExamplesEditor = ({
  value,
  numeric,
  readOnly,
  onAdd,
  onChange,
  onRemove,
}: {
  value: PushGlobalEvaluatorExampleV1[];
  numeric: boolean;
  readOnly: boolean;
  onAdd: () => void;
  onChange: (index: number, value: PushGlobalEvaluatorExampleV1) => void;
  onRemove: (index: number) => void;
}) => (
  <section className={styles.formSection} aria-labelledby="global-evaluator-examples-heading">
    <div className={styles.sectionHeading}>
      <div>
        <Text id="global-evaluator-examples-heading" as="h3" size={500} weight="semibold">Примеры решений</Text>
        <Text>
          {numeric
            ? 'Для рубрики обязательны высокая, низкая и пограничная оценки с коротким reason.'
            : 'Покажите модели позитивные, негативные и пограничные случаи без ручного редактирования JSON.'}
        </Text>
      </div>
      <Button icon={<Add20Regular />} onClick={onAdd} disabled={readOnly}>
        Добавить пример
      </Button>
    </div>

    {value.length === 0 ? (
      <div className={styles.examplesEmpty}>
        Примеров пока нет. Добавьте хотя бы один позитивный и один негативный случай.
      </div>
    ) : (
      <div className={styles.exampleList}>
        {value.map((example, index) => (
          <ExampleCard
            key={`${example.kind}-${index}`}
            index={index}
            value={example}
            numeric={numeric}
            readOnly={readOnly}
            onChange={next => onChange(index, next)}
            onRemove={() => onRemove(index)}
          />
        ))}
      </div>
    )}
  </section>
);

const NumericRubricEditor = ({
  value,
  readOnly,
  onChange,
}: {
  value: PushEvaluatorNumericRubricV1;
  readOnly: boolean;
  onChange: (value: PushEvaluatorNumericRubricV1) => void;
}) => {
  const patch = (next: Partial<PushEvaluatorNumericRubricV1>) => onChange({
    ...value,
    ...next,
  });
  return (
    <section className={styles.formSection} aria-labelledby="numeric-rubric-heading">
      <div className={styles.sectionHeading}>
        <div>
          <Text id="numeric-rubric-heading" as="h3" size={500} weight="semibold">
            Числовая рубрика judge
          </Text>
          <Text>
            Все инструкции ниже сохраняются в immutable-версии проверки и целиком видны в preview.
          </Text>
        </div>
      </div>
      <div className={styles.formGrid}>
        <Field label="Роль оценщика" className={styles.fullWidth}>
          <Textarea
            value={value.judgeRole}
            readOnly={readOnly}
            resize="vertical"
            onChange={(_, data) => patch({ judgeRole: data.value })}
          />
        </Field>
        <Field label="Точное определение метрики" className={styles.fullWidth}>
          <Textarea
            value={value.metricDefinition}
            readOnly={readOnly}
            resize="vertical"
            onChange={(_, data) => patch({ metricDefinition: data.value })}
          />
        </Field>
        <ListField
          label="Разрешённые входы"
          value={lines(value.allowedInputs)}
          readOnly={readOnly}
          onChange={next => patch({ allowedInputs: parseLines(next) })}
        />
        <ListField
          label="Процедура оценки"
          value={lines(value.procedure)}
          readOnly={readOnly}
          onChange={next => patch({ procedure: parseLines(next) })}
        />
        <ListField
          label="Признаки высокой оценки"
          value={lines(value.highScoreCriteria)}
          readOnly={readOnly}
          onChange={next => patch({ highScoreCriteria: parseLines(next) })}
        />
        <ListField
          label="Признаки низкой оценки"
          value={lines(value.lowScoreCriteria)}
          readOnly={readOnly}
          onChange={next => patch({ lowScoreCriteria: parseLines(next) })}
        />
        <Field label="Требования к объяснению" className={styles.fullWidth}>
          <Textarea
            value={value.reasonPolicy}
            readOnly={readOnly}
            resize="vertical"
            onChange={(_, data) => patch({ reasonPolicy: data.value })}
          />
        </Field>
        <Field label="Требования к доказательствам" className={styles.fullWidth}>
          <Textarea
            value={value.evidencePolicy}
            readOnly={readOnly}
            resize="vertical"
            onChange={(_, data) => patch({ evidencePolicy: data.value })}
          />
        </Field>
      </div>
    </section>
  );
};

const ScoreScaleEditor = ({
  value,
  readOnly,
  onChange,
}: {
  value: PushEvaluatorRuntimeConfigurationV1 | null;
  readOnly: boolean;
  onChange: (value: PushEvaluatorRuntimeConfigurationV1) => void;
}) => {
  const scale = value?.output.scoreScale;
  if (!value || !scale) {
    return (
      <section className={styles.formSection} aria-labelledby="score-scale-heading">
        <Text id="score-scale-heading" as="h3" size={500} weight="semibold">Шкала оценки</Text>
        <div role="alert" className={styles.error}>Числовая runtime-шкала не задана.</div>
      </section>
    );
  }
  const patchAnchor = (
    index: number,
    next: Partial<(typeof scale.anchors)[number]>,
  ) => {
    const anchors = scale.anchors.map((anchor, candidateIndex) => (
      candidateIndex === index ? { ...anchor, ...next } : anchor
    ));
    onChange({
      ...value,
      output: {
        ...value.output,
        scoreScale: {
          ...scale,
          anchors,
          allowedValues: scale.mode === 'BINARY'
            ? anchors.map(anchor => anchor.value)
            : [],
        },
      },
    });
  };
  const legacyDiscrete = scale.scaleVersion === 'push-evaluator-score-scale-v1';
  const scaleMode = scale.mode ?? (scale.allowedValues?.length === 2
    ? 'BINARY'
    : 'CONTINUOUS');
  return (
    <section className={styles.formSection} aria-labelledby="score-scale-heading">
      <div className={styles.sectionHeading}>
        <div>
          <Text id="score-scale-heading" as="h3" size={500} weight="semibold">Шкала и якоря</Text>
          <Text>
            Непрерывная шкала принимает любое число от 0 до 1; якоря объясняют
            смысл диапазона. Бинарная шкала принимает только 0 или 1.
          </Text>
        </div>
      </div>
      <Field label="Режим шкалы">
        <Select
          value={legacyDiscrete ? 'LEGACY_DISCRETE' : scaleMode}
          disabled={readOnly}
          onChange={event => {
            const mode = event.target.value as 'BINARY' | 'CONTINUOUS';
            const anchors = mode === 'BINARY'
              ? [
                { value: 0, label: 'Не соответствует', description: 'Критерий не выполнен.' },
                { value: 1, label: 'Соответствует', description: 'Критерий выполнен.' },
              ]
              : numericRuntimeFrom(value).output.scoreScale!.anchors;
            onChange({
              ...value,
              output: {
                ...value.output,
                scoreScale: {
                  scaleVersion: 'push-evaluator-score-scale-v2',
                  direction: 'HIGHER_IS_BETTER',
                  mode,
                  allowedValues: mode === 'BINARY' ? [0, 1] : [],
                  anchors,
                },
              },
            });
          }}
        >
          {legacyDiscrete && (
            <option value="LEGACY_DISCRETE" disabled>Историческая дискретная шкала</option>
          )}
          <option value="CONTINUOUS">Непрерывная — любое число 0…1</option>
          <option value="BINARY">Бинарная — только 0 или 1</option>
        </Select>
      </Field>
      {legacyDiscrete && !readOnly && (
        <Button
          onClick={() => {
            const mode = scale.allowedValues?.length === 2
              ? 'BINARY'
              : 'CONTINUOUS';
            onChange({
              ...value,
              output: {
                ...value.output,
                scoreScale: {
                  ...scale,
                  scaleVersion: 'push-evaluator-score-scale-v2',
                  mode,
                  allowedValues: mode === 'BINARY' ? [0, 1] : [],
                },
              },
            });
          }}
        >
          Перевести шкалу в актуальный режим
        </Button>
      )}
      <div className={styles.exampleList}>
        {scale.anchors.map((anchor, index) => (
          <div className={styles.exampleCard} key={`${anchor.value}-${index}`}>
            <div className={styles.formGrid}>
              <Field label={`Значение якоря ${index + 1}`}>
                <Input
                  type="number"
                  min={0}
                  max={1}
                  step={0.0001}
                  value={String(anchor.value)}
                  readOnly={readOnly}
                  onChange={(_, data) => {
                    const nextValue = Number(data.value);
                    if (Number.isFinite(nextValue)) patchAnchor(index, { value: nextValue });
                  }}
                />
              </Field>
              <Field label="Название уровня">
                <Input
                  value={anchor.label}
                  readOnly={readOnly}
                  onChange={(_, data) => patchAnchor(index, { label: data.value })}
                />
              </Field>
              <Field label="Наблюдаемое описание уровня" className={styles.fullWidth}>
                <Textarea
                  value={anchor.description}
                  readOnly={readOnly}
                  resize="vertical"
                  onChange={(_, data) => patchAnchor(index, { description: data.value })}
                />
              </Field>
            </div>
          </div>
        ))}
      </div>
    </section>
  );
};

const RendererConfigurationEditor = ({
  value,
  readOnly,
  onChange,
}: {
  value: PushGlobalEvaluatorRendererConfigurationV1 | null;
  readOnly: boolean;
  onChange: (value: PushGlobalEvaluatorRendererConfigurationV1) => void;
}) => {
  if (!value) {
    return (
      <section className={styles.formSection} aria-labelledby="global-evaluator-renderer-heading">
        <div className={styles.sectionHeading}>
          <div>
            <Text id="global-evaluator-renderer-heading" as="h3" size={500} weight="semibold">
              Структура промпта
            </Text>
            <Text>
              Эта историческая v1-версия хранит только готовый prompt. Откройте текущую v2-версию для редактирования структуры.
            </Text>
          </div>
        </div>
      </section>
    );
  }

  const patch = (next: Partial<PushGlobalEvaluatorRendererConfigurationV1>) => onChange({
    ...value,
    ...next,
  });
  const patchDecision = (
    key: keyof PushGlobalEvaluatorRendererConfigurationV1['missingContextDecisions'],
    decision: string,
  ) => patch({
    missingContextDecisions: {
      ...value.missingContextDecisions,
      [key]: decision,
    },
  });
  const numeric = value.configurationVersion
    === 'push-evaluator-template-renderer-configuration-v2';

  return (
    <section className={styles.formSection} aria-labelledby="global-evaluator-renderer-heading">
      <div className={styles.sectionHeading}>
        <div>
          <Text id="global-evaluator-renderer-heading" as="h3" size={500} weight="semibold">
            Структура промпта
          </Text>
          <Text>
            Это часть immutable-версии. Preview ниже показывает точный текст, который получит модель; скрытого дополнения нет.
          </Text>
        </div>
      </div>
      <Field
        label="Шаблон полного промпта"
        hint={numeric
          ? 'Placeholders: evaluatorCode, judgeRole, metricDefinition, allowedInputs, applicability, procedure, highScoreCriteria, lowScoreCriteria, reasonPolicy, evidencePolicy, exclusions, exceptions, requiredContext, anchors, examples.'
          : 'Placeholders: evaluatorCode, objective, applicability, violationCriteria, compliantCriteria, exclusions, exceptions, requiredContext, missingContextDecision, examples.'}
      >
        <Textarea
          value={value.promptTemplate}
          readOnly={readOnly}
          resize="vertical"
          className={styles.promptTemplateInput}
          onChange={(_, data) => patch({ promptTemplate: data.value })}
        />
      </Field>
      <details className={styles.rendererDetails}>
        <summary>Формат списков, примеров и решений без контекста</summary>
        <div className={styles.formGrid}>
          <Field label="Пункт списка" hint="Placeholder: item">
            <Input
              value={value.listItemTemplate}
              readOnly={readOnly}
              onChange={(_, data) => patch({ listItemTemplate: data.value })}
            />
          </Field>
          <Field label="Пустой список">
            <Input
              value={value.emptyListText}
              readOnly={readOnly}
              onChange={(_, data) => patch({ emptyListText: data.value })}
            />
          </Field>
          <Field
            label="Шаблон примера"
            hint={numeric
              ? 'Placeholders: kind, title, description, context, expectedScore, expectedReason, evidence.'
              : 'Placeholders: kind, title, description, context, expectedOutcome, reasonCodes, evidence.'}
            className={styles.fullWidth}
          >
            <Textarea
              value={value.exampleTemplate}
              readOnly={readOnly}
              resize="vertical"
              onChange={(_, data) => patch({ exampleTemplate: data.value })}
            />
          </Field>
          {numeric && (
            <Field
              label="Шаблон якоря"
              hint="Placeholders: value, label, description."
              className={styles.fullWidth}
            >
              <Input
                value={value.anchorTemplate ?? ''}
                readOnly={readOnly}
                onChange={(_, data) => patch({ anchorTemplate: data.value })}
              />
            </Field>
          )}
          <Field label="Строка контекста" hint="Placeholders: key, value">
            <Input
              value={value.contextEntryTemplate}
              readOnly={readOnly}
              onChange={(_, data) => patch({ contextEntryTemplate: data.value })}
            />
          </Field>
          <Field label="Строка доказательства" hint="Placeholders: field, exactExcerpt">
            <Input
              value={value.evidenceTemplate}
              readOnly={readOnly}
              onChange={(_, data) => patch({ evidenceTemplate: data.value })}
            />
          </Field>
          {!numeric && <Field label="Контекст не требуется">
            <Input
              value={value.missingContextDecisions.noContextRequired}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('noContextRequired', data.value)}
            />
          </Field>}
          {!numeric && <Field label="Не применимо">
            <Input
              value={value.missingContextDecisions.notApplicable}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('notApplicable', data.value)}
            />
          </Field>}
          {!numeric && <Field label="Ручная проверка">
            <Input
              value={value.missingContextDecisions.review}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('review', data.value)}
            />
          </Field>}
          {!numeric && <Field label="Проверка фактов">
            <Input
              value={value.missingContextDecisions.reviewFactCheck}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('reviewFactCheck', data.value)}
            />
          </Field>}
          {!numeric && <Field label="Отложенное решение">
            <Input
              value={value.missingContextDecisions.deferred}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('deferred', data.value)}
            />
          </Field>}
        </div>
      </details>
    </section>
  );
};

const ExampleCard = ({
  index,
  value,
  numeric,
  readOnly,
  onChange,
  onRemove,
}: {
  index: number;
  value: PushGlobalEvaluatorExampleV1;
  numeric: boolean;
  readOnly: boolean;
  onChange: (value: PushGlobalEvaluatorExampleV1) => void;
  onRemove: () => void;
}) => {
  const patch = (next: Partial<PushGlobalEvaluatorExampleV1>) => onChange({
    ...value,
    ...next,
  });
  const contextEntries = Object.entries(value.context);

  const updateContext = (
    entryIndex: number,
    nextKey: string,
    nextValue: string,
  ) => {
    const entries = contextEntries.map(([key, contextValue], candidateIndex) => (
      candidateIndex === entryIndex ? [nextKey, nextValue] : [key, contextValue]
    ));
    patch({ context: Object.fromEntries(entries.filter(([key]) => key.trim())) });
  };

  const updateEvidence = (
    evidenceIndex: number,
    next: GlobalEvaluatorEvidence,
  ) => patch({
    expectedEvidence: value.expectedEvidence.map((evidence, candidateIndex) => (
      candidateIndex === evidenceIndex ? next : evidence
    )),
  });

  return (
    <article className={styles.exampleCard} aria-label={`Пример решения ${index + 1}`}>
      <header className={styles.exampleHeader}>
        <div className={styles.exampleTitle}>
          <span className={styles.exampleNumber}>{index + 1}</span>
          <Text weight="semibold">Пример решения</Text>
        </div>
        <Button
          appearance="subtle"
          icon={<Delete20Regular />}
          aria-label={`Удалить пример ${index + 1}`}
          onClick={onRemove}
          disabled={readOnly}
        />
      </header>

      <div className={styles.exampleGrid}>
        <Field label="Тип примера">
          <Select
            value={value.kind}
            disabled={readOnly}
            onChange={event => patch({ kind: event.target.value as GlobalEvaluatorExampleKind })}
          >
            {(numeric ? NUMERIC_EXAMPLE_KIND_OPTIONS : EXAMPLE_KIND_OPTIONS).map(option => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
        </Field>
        {numeric ? (
          <>
            <Field label="Ожидаемый score">
              <Input
                type="number"
                min={0}
                max={1}
                step={0.0001}
                value={value.expectedScore == null ? '' : String(value.expectedScore)}
                readOnly={readOnly}
                onChange={(_, data) => patch({
                  expectedScore: data.value === '' ? null : Number(data.value),
                  expectedOutcome: null,
                  expectedReasonCodes: [],
                })}
              />
            </Field>
            <Field label="Ожидаемое объяснение" className={styles.fullWidth}>
              <Textarea
                value={value.expectedReason ?? ''}
                readOnly={readOnly}
                resize="vertical"
                onChange={(_, data) => patch({ expectedReason: data.value })}
              />
            </Field>
          </>
        ) : (
          <>
            <Field label="Ожидаемый результат">
              <Select
                value={value.expectedOutcome ?? ''}
                disabled={readOnly}
                onChange={event => patch({ expectedOutcome: event.target.value as GlobalEvaluatorExampleOutcome })}
              >
                {OUTCOME_OPTIONS.map(option => (
                  <option key={option.value ?? 'none'} value={option.value ?? ''}>{option.label}</option>
                ))}
              </Select>
            </Field>
            <Field label="Причина решения">
              <Select
                value={value.expectedReasonCodes[0] ?? ''}
                disabled={readOnly}
                onChange={event => patch({
                  expectedReasonCodes: event.target.value
                    ? [event.target.value as GlobalEvaluatorReasonCode] : [],
                })}
              >
                <option value="">Без reason code</option>
                {REASON_CODE_OPTIONS.map(option => (
                  <option key={option.value} value={option.value}>{option.label}</option>
                ))}
              </Select>
            </Field>
          </>
        )}
        <Field label="Заголовок" className={styles.fullWidth}>
          <Input
            value={value.title}
            readOnly={readOnly}
            onChange={(_, data) => patch({ title: data.value })}
          />
        </Field>
        <Field label="Содержимое push" className={styles.fullWidth}>
          <Textarea
            value={value.description}
            readOnly={readOnly}
            resize="vertical"
            onChange={(_, data) => patch({ description: data.value })}
          />
        </Field>
      </div>

      <fieldset className={styles.subEditor}>
        <legend>Контекст примера</legend>
        {contextEntries.length === 0 ? (
          <Text className={styles.emptySubEditor}>Контекст не задан.</Text>
        ) : contextEntries.map(([key, contextValue], entryIndex) => (
          <div className={styles.keyValueRow} key={`${key}-${entryIndex}`}>
            <Input
              aria-label={`Ключ контекста ${entryIndex + 1}`}
              value={key}
              readOnly={readOnly}
              onChange={(_, data) => updateContext(entryIndex, data.value, contextValue)}
            />
            <Input
              aria-label={`Значение контекста ${entryIndex + 1}`}
              value={contextValue}
              readOnly={readOnly}
              onChange={(_, data) => updateContext(entryIndex, key, data.value)}
            />
            <Button
              appearance="subtle"
              icon={<Delete20Regular />}
              aria-label={`Удалить контекст ${entryIndex + 1}`}
              disabled={readOnly}
              onClick={() => patch({
                context: Object.fromEntries(
                  contextEntries.filter((_, candidateIndex) => candidateIndex !== entryIndex),
                ),
              })}
            />
          </div>
        ))}
        <Button
          appearance="subtle"
          icon={<Add20Regular />}
          disabled={readOnly || contextEntries.length >= 16}
          onClick={() => {
            let suffix = contextEntries.length + 1;
            while (Object.prototype.hasOwnProperty.call(
              value.context,
              `context_${suffix}`,
            )) suffix += 1;
            patch({ context: { ...value.context, [`context_${suffix}`]: '' } });
          }}
        >
          Добавить контекст
        </Button>
      </fieldset>

      <fieldset className={styles.subEditor}>
        <legend>Точное доказательство</legend>
        {value.expectedEvidence.length === 0 ? (
          <Text className={styles.emptySubEditor}>Для этого примера evidence не требуется.</Text>
        ) : value.expectedEvidence.map((evidence, evidenceIndex) => (
          <div className={styles.evidenceRow} key={`${evidence.field}-${evidenceIndex}`}>
            <Select
              aria-label={`Поле evidence ${evidenceIndex + 1}`}
              value={evidence.field}
              disabled={readOnly}
              onChange={event => updateEvidence(evidenceIndex, {
                ...evidence,
                field: event.target.value as GlobalEvaluatorEvidence['field'],
              })}
            >
              <option value="title">Заголовок</option>
              <option value="description">Содержимое push</option>
            </Select>
            <Input
              aria-label={`Точный фрагмент ${evidenceIndex + 1}`}
              value={evidence.exactExcerpt}
              readOnly={readOnly}
              placeholder="Точный фрагмент из сообщения"
              onChange={(_, data) => updateEvidence(evidenceIndex, {
                ...evidence,
                exactExcerpt: data.value,
              })}
            />
            <Button
              appearance="subtle"
              icon={<Delete20Regular />}
              aria-label={`Удалить evidence ${evidenceIndex + 1}`}
              disabled={readOnly}
              onClick={() => patch({
                expectedEvidence: value.expectedEvidence.filter(
                  (_, candidateIndex) => candidateIndex !== evidenceIndex,
                ),
              })}
            />
          </div>
        ))}
        <Button
          appearance="subtle"
          icon={<Add20Regular />}
          disabled={readOnly || value.expectedEvidence.length >= 2}
          onClick={() => patch({
            expectedEvidence: [
              ...value.expectedEvidence,
              { field: 'title', exactExcerpt: '' },
            ],
          })}
        >
          Добавить evidence
        </Button>
      </fieldset>
    </article>
  );
};

const ListField = ({
  label,
  value,
  readOnly,
  onChange,
}: {
  label: string;
  value: string;
  readOnly: boolean;
  onChange: (value: string) => void;
}) => (
  <Field label={label} hint="Один пункт на строку">
    <Textarea
      value={value}
      onChange={(_, data) => onChange(data.value)}
      resize="vertical"
      readOnly={readOnly}
    />
  </Field>
);

export default PushGlobalEvaluatorEditor;
