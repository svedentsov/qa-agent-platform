import {
  Button,
  Dropdown,
  Option,
  Divider,
  Field,
  Input,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  Archive20Regular,
  ArrowDown20Regular,
  ArrowRight20Regular,
  ArrowUp20Regular,
  ChevronDown20Regular,
  ChevronRight20Regular,
  FullScreenMaximize20Regular,
  FullScreenMinimize20Regular,
  Delete20Regular,
  Open20Regular,
  ArrowUndo20Regular,
  Save20Regular,
} from '@fluentui/react-icons';
import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  AppDetailsDrawer,
  AppDialog,
  AppPageState,
  AppStatusBadge,
  type AppStatusTone,
} from '../../components/fluent';
import { confirmAction } from '../../components/confirmation';
import {
  CHECKBOX_COLUMN_WIDTH,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import {
  FilterButton,
  FilterControlsPanel,
  FilterField,
  FilterSelect,
  SearchInput,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { naturalSortCompare } from '../../utils/formatters';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { listPushEvaluationProjects } from './api';
import {
  activatePushEvaluatorDefinition,
  archivePushEvaluatorDefinition,
  createPushEvaluatorDefinition,
  createPushEvaluatorIdempotencyKey,
  deletePushEvaluatorDefinition,
  getPushEvaluator,
  getPushEvaluatorDefinition,
  getPushEvaluatorExecution,
  listPushEvaluatorExecutions,
  getPushEvaluatorVersion,
  getPushEvaluatorCapabilities,
  getPushEvaluatorUsages,
  importPushEvaluatorTemplateVersion,
  listPushEvaluatorPromptVersions,
  listPushEvaluators,
  restorePushEvaluatorDefinition,
  updatePushEvaluatorDefinition,
  type PushEvaluatorFilters,
  type PushEvaluatorExecutionFilters,
  type PushEvaluatorSummaryV1,
} from './pushEvaluatorApi';
import {
  listPushEvaluatorTemplates,
  type PushEvaluatorTemplateDefinitionSummaryV1,
} from './pushEvaluatorTemplateApi';
import { PushDataTable } from './PushDataTable';
import { PushEvaluatorPromptEditor } from './PushEvaluatorPromptEditor';
import { PushEvaluatorTemplateEditor } from './PushEvaluatorTemplatesPage';
import { ToggleGroup } from '../../components/toggle-group';
import { pushErrorText } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { pushEvaluatorWorkspaceHref } from './PushEvaluatorWorkspaceModeNav';
import styles from './PushEvaluatorLibraryWorkspace.module.css';

const machineLabel = (value: string): string => ({
  ADDRESS_STYLE: 'Обращение и стиль',
  PROMO: 'Промо',
  BRAND_WORDS: 'Бренд и лексика',
  EMOJI: 'Эмодзи',
  LEGAL_SENSITIVE: 'Правовые и чувствительные темы',
  LENGTH: 'Длина',
  FORMAT: 'Формат',
  ADDRESS: 'Обращение',
  STYLE: 'Стиль',
  ETHICS: 'Этика',
  PUNCTUATION: 'Пунктуация',
  REPETITION: 'Повторы',
  INDEPENDENCE: 'Самодостаточность',
  LEXICON: 'Лексика',
  CALL_TO_ACTION: 'Призыв к действию',
  NUMBERS: 'Числа',
  BRAND: 'Бренд',
  COUNTRY: 'Страны',
  CALENDAR: 'Календарь',
  HEALTH: 'Здоровье',
  ALCOHOL: 'Алкоголь',
  CULTURE: 'Культура',
  DETERMINISTIC: 'Детерминированная',
  SEMANTIC: 'Семантическая',
  HYBRID: 'Гибридная',
  REFERENCE_CONTEXT: 'По источнику истины',
  DECISION_ELIGIBLE: 'Влияет на решение',
  ADVISORY_ONLY: 'Только рекомендация',
  DEFERRED: 'Отложено',
  RULE_MAPPED: 'Связано с правилом',
  SOURCE_GAP: 'Пробел источника',
  CONFLICT: 'Конфликт источников',
  ALWAYS: 'Всегда',
  BOTH_PARTS_PRESENT: 'Есть заголовок и подзаголовок',
  CAMPAIGN_TYPE_KNOWN: 'Известен тип кампании',
  ADDRESS_PRESENT: 'Есть обращение к пользователю',
  UNFAMILIAR_TERM_PRESENT: 'Есть потенциально незнакомый термин',
  CLAIM_PRESENT: 'Есть проверяемое утверждение',
  PROMOTION_CONTEXT: 'Промоконтекст',
  DISCOUNT_PRESENT: 'Указана скидка',
  NUMBER_PRESENT: 'Есть число',
  BRAND_PRESENT: 'Упомянут бренд',
  EMOJI_PRESENT: 'Есть эмодзи',
  COUNTRY_POLICY_AVAILABLE: 'Доступна политика страны',
  HOLIDAY_REFERENCE_PRESENT: 'Упомянут праздник',
  HEALTH_CLAIM_PRESENT: 'Есть утверждение о здоровье',
  ALCOHOL_REFERENCE_PRESENT: 'Упомянут алкоголь',
  CULTURAL_REFERENCE_PRESENT: 'Есть культурная ссылка',
  REFERENCE_MATCH_PRESENT: 'Найдено совпадение с источником',
  LOW: 'Низкая',
  MEDIUM: 'Средняя',
  HIGH: 'Высокая',
  BINARY_DETERMINISTIC_100_0: 'Бинарная оценка: 100 или 0',
  NUMERIC_LLM_SCORE: 'Числовая оценка модели по закреплённой шкале',
  ADVISORY_NO_SCORE: 'Рекомендация без влияния на балл',
  DEFERRED_NO_SCORE: 'Отложено без влияния на балл',
  NO_CONTEXT_REQUIRED: 'Дополнительный контекст не требуется',
  REVIEW: 'Нужна ручная проверка',
  REVIEW_FACT_CHECK: 'Нужна проверка фактов',
  EDITORIAL_POLICY_OWNER: 'Владелец редакционной политики',
  BRAND_VOICE_OWNER: 'Владелец голоса бренда',
  EDITORIAL_LEXICON_OWNER: 'Владелец редакционного словаря',
  LEGAL_AND_EDITORIAL_LEXICON_OWNER: 'Владелец юридического и редакционного словаря',
  SOURCE_CURATION_OWNER: 'Владелец источников истины',
  ACTIVE_DRAFT: 'Активный черновик',
  PUBLISHED: 'Опубликован',
  HISTORICAL: 'Историческая версия',
  DRAFT: 'Черновик',
  ACTIVE: 'Активна',
  ARCHIVED: 'В архиве',
  PACKAGED: 'Системная',
  PROJECT: 'Проектная',
  NO_VIOLATIONS: 'Без нарушений',
  VIOLATIONS_FOUND: 'Есть нарушения',
  INCOMPLETE: 'Неполный запуск',
  FAILED: 'Ошибка запуска',
  CANCELLED: 'Запуск отменён',
  COMPLETED: 'Завершён',
  NOT_AVAILABLE: 'Нет данных',
  CONFIGURABLE_EVALUATOR_EXECUTE: 'Настраиваемая проверка',
  NUMERIC: 'Числовой результат',
  SUBTITLE_NOT_LONGER_THAN_TITLE: 'Подзаголовок не длиннее заголовка',
}[value] ?? value.replaceAll('_', ' ').toLocaleLowerCase('ru-RU'));

const mechanismShortLabel = (value: string): string => ({
  DETERMINISTIC: 'DET',
  SEMANTIC: 'SEM',
  HYBRID: 'HYB',
  REFERENCE_CONTEXT: 'REF',
}[value] ?? value.slice(0, 4).toUpperCase());

const authorityTone = (value: string): AppStatusTone => ({
  DECISION_ELIGIBLE: 'brand',
  ADVISORY_ONLY: 'warning',
  DEFERRED: 'neutral',
}[value] as AppStatusTone | undefined) ?? 'neutral';

const lifecycleTone = (value: string): AppStatusTone => ({
  ACTIVE: 'success',
  DRAFT: 'warning',
  ARCHIVED: 'neutral',
}[value] as AppStatusTone | undefined) ?? 'neutral';

const detailError = (error: unknown): string => pushErrorText(
  error,
  'Не удалось загрузить описание проверки',
);

const facetOptions = (
  values: Array<{ value: string; count: number }> | undefined,
) => (values ?? []).map((item) => ({
  value: item.value,
  label: `${machineLabel(item.value)} · ${item.count}`,
}));

const localDateTimeToInstant = (value: string): string | undefined => {
  if (!value.trim()) return undefined;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
};

const positiveInteger = (value: string): number | undefined => {
  const normalized = value.trim();
  if (!/^\d+$/.test(normalized)) return undefined;
  const parsed = Number(normalized);
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : undefined;
};

const executionValueLabel = (key: string): string => ({
  titleCodePoints: 'Заголовок, символов',
  titleGraphemes: 'Заголовок, видимых символов',
  titleUtf8Bytes: 'Заголовок, байт',
  descriptionCodePoints: 'Подзаголовок, символов',
  descriptionGraphemes: 'Подзаголовок, видимых символов',
  descriptionUtf8Bytes: 'Подзаголовок, байт',
  payloadUtf8Bytes: 'Весь push, байт',
  recipientGroupSize: 'Размер группы получателей',
  exactContentGroupSize: 'Количество совпадающих вариантов',
  dimensions: 'Дополнительные параметры',
  status: 'Статус',
  score: 'Оценка',
  applicable: 'Применимость',
  safeSummaryCode: 'Краткий итог',
  taskType: 'Тип задачи',
  familyCode: 'Семейство проверки',
  evaluatorCode: 'Код проверки',
  definitionDigest: 'Отпечаток определения',
  evaluatorVersion: 'Версия проверки',
  evaluatorVersionId: 'ID версии проверки',
  decisionAuthority: 'Влияние на решение',
  scoreContribution: 'Вклад в оценку',
  penaltyContribution: 'Штраф',
  resultSchemaVersion: 'Версия формата результата',
  severity: 'Критичность',
  verificationStatus: 'Статус подтверждения',
}[key] ?? key.replace(/([a-zа-я])([A-ZА-Я])/g, '$1 $2'));

const executionValue = (key: string, value: unknown): React.ReactNode => {
  if (value === null || value === undefined || value === '') return '—';
  if (typeof value === 'boolean') return value ? 'Да' : 'Нет';
  if (typeof value === 'number') return value.toLocaleString('ru-RU');
  if (typeof value === 'string') {
    if (['evaluatorCode', 'familyCode', 'evaluatorVersionId', 'definitionDigest',
      'resultSchemaVersion'].includes(key)) return value;
    return machineLabel(value);
  }
  return <code className={styles.executionJson}>{JSON.stringify(value, null, 2)}</code>;
};

const ExecutionValues = ({
  title,
  values,
}: {
  title: string;
  values: Record<string, unknown>;
}) => (
  <section className={styles.executionValues}>
    <Text as="h4" weight="semibold">{title}</Text>
    {Object.keys(values).length === 0 ? (
      <Text size={200}>Значения не сохранены или срок их хранения истёк.</Text>
    ) : (
      <dl>
        {Object.entries(values).map(([key, value]) => (
          <div key={key}>
            <dt>{executionValueLabel(key)}</dt>
            <dd>{executionValue(key, value)}</dd>
          </div>
        ))}
      </dl>
    )}
  </section>
);

const DetailList = ({
  title,
  values,
}: {
  title: string;
  values: string[];
}) => (
  <section className={styles.detailSection}>
    <Text as="h3" weight="semibold">{title}</Text>
    {values.length ? (
      <ul>{values.map(value => <li key={value}>{machineLabel(value)}</li>)}</ul>
    ) : <Text size={200}>Не требуется</Text>}
  </section>
);

const operationAllowed = (
  operations: Array<{ code: string; allowed: boolean }> | undefined,
  code: string,
): boolean => operations?.some(
  operation => operation.code === code && operation.allowed,
) ?? false;

type DefinitionDialogMode = 'create' | 'archive' | 'delete' | null;

type UnifiedEvaluatorRow = {
  evaluatorCode: string;
  label: string;
  description: string;
  familyCode: string;
  project: PushEvaluatorSummaryV1 | null;
  template: PushEvaluatorTemplateDefinitionSummaryV1 | null;
};

const evaluatorSortValue = (
  item: UnifiedEvaluatorRow,
  field: string,
): string => {
  switch (field) {
    case 'label':
      return item.label;
    case 'description':
      return item.description;
    case 'evaluatorCode':
      return item.evaluatorCode;
    case 'familyCode':
      return item.familyCode;
    case 'templateRelation':
      if (!item.template?.productionVersionId) return 'Нет production-шаблона';
      return item.project?.versionRef.sourceTemplateVersionId
        === item.template.productionVersionId
        ? 'Актуальна'
        : 'Доступно обновление';
    case 'mechanisms':
      return item.project?.mechanisms.map(machineLabel).join(', ') ?? '';
    case 'authority':
      return item.project ? machineLabel(item.project.authority) : '';
    case 'projectLifecycleState':
      return item.project ? machineLabel(item.project.lifecycleState) : '';
    case 'templateLifecycleState':
      return item.template ? machineLabel(item.template.lifecycleState) : '';
    default:
      return '';
  }
};

const compareEvaluatorRows = (
  left: UnifiedEvaluatorRow,
  right: UnifiedEvaluatorRow,
  sortState: SortState,
): number => {
  const leftValue = evaluatorSortValue(left, sortState.field);
  const rightValue = evaluatorSortValue(right, sortState.field);
  if (!leftValue && rightValue) return 1;
  if (leftValue && !rightValue) return -1;

  const comparison = naturalSortCompare(leftValue, rightValue);
  if (comparison !== 0) return sortState.desc ? -comparison : comparison;
  return naturalSortCompare(left.evaluatorCode, right.evaluatorCode);
};

export const PushEvaluatorLibraryWorkspace: React.FC<{
  showTemplateMode?: boolean;
}> = ({ showTemplateMode = false }) => {
  const { navigate, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = searchParams.get('projectId') ?? '';
  const requestedEvaluator = searchParams.get('peek') ?? '';
  const requestedPolicyVersion = searchParams.get('policyVersion') ?? '';
  const requestedTemplateVersion = searchParams.get('templateVersionId') ?? '';
  const templateScope = showTemplateMode
    && searchParams.get('scope') === 'templates';
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const [selectedCode, setSelectedCode] = useState(requestedEvaluator);
  const lastSelectedCodeRef = useRef(requestedEvaluator);
  const [query, setQuery] = useState('');
  const [sortState, setSortState] = useState<SortState>({
    field: 'label',
    desc: false,
  });
  const [filters, setFilters] = useState<PushEvaluatorFilters>({
    lifecycle: 'CURRENT',
    sort: 'POLICY_ORDER',
    limit: 100,
  });
  const [showFilters, setShowFilters] = useState(false);
  const [peekExpanded, setPeekExpanded] = useState(false);
  const [promptDirty, setPromptDirty] = useState(false);
  const [templateDirty, setTemplateDirty] = useState(false);
  const [definitionEditing, setDefinitionEditing] = useState(true);
  const [definitionDialog, setDefinitionDialog] =
    useState<DefinitionDialogMode>(null);
  const [definitionCode, setDefinitionCode] = useState('CUSTOM_');
  const [definitionFamilyCode, setDefinitionFamilyCode] = useState('GENERAL');
  const [definitionLabel, setDefinitionLabel] = useState('');
  const [definitionDescription, setDefinitionDescription] = useState('');
  const [definitionFormKey, setDefinitionFormKey] = useState('');
  const [definitionReason, setDefinitionReason] = useState('');
  const [definitionBusy, setDefinitionBusy] = useState(false);
  const [templateImportBusy, setTemplateImportBusy] = useState(false);
  const [definitionError, setDefinitionError] = useState('');
  const [drawerTab, setDrawerTab] = useState<
    'definition' | 'template' | 'executions'
  >(
    templateScope ? 'template' : 'definition',
  );
  const definitionSectionRef = useRef<HTMLElement>(null);
  const templateSectionRef = useRef<HTMLElement>(null);
  const executionsSectionRef = useRef<HTMLElement>(null);
  const [executionStatus, setExecutionStatus] = useState<
    PushEvaluatorExecutionFilters['status'] | ''
  >('');
  const [executionVersion, setExecutionVersion] = useState('');
  const [executionProfileId, setExecutionProfileId] = useState('');
  const [executionRunId, setExecutionRunId] = useState('');
  const [executionFrom, setExecutionFrom] = useState('');
  const [executionTo, setExecutionTo] = useState('');
  const [selectedExecutionRunId, setSelectedExecutionRunId] = useState('');

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  const requestFilters = useMemo<PushEvaluatorFilters>(() => ({
    ...filters,
    q: query.trim() || undefined,
  }), [filters, query]);
  const catalog = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, requestFilters),
    queryFn: () => listPushEvaluators(projectId, requestFilters),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const templateCatalog = useQuery({
    queryKey: ['push-evaluator-template-catalog'],
    queryFn: listPushEvaluatorTemplates,
    enabled: showTemplateMode,
    ...pushIdentityQuery,
  });
  const unifiedCatalogItems = useMemo<UnifiedEvaluatorRow[]>(() => {
    const byCode = new Map<string, UnifiedEvaluatorRow>();
    for (const item of catalog.data?.items ?? []) {
      byCode.set(item.evaluatorCode, {
        evaluatorCode: item.evaluatorCode,
        label: item.label,
        description: item.description,
        familyCode: item.familyCode,
        project: item,
        template: null,
      });
    }
    const normalizedQuery = query.trim().toLocaleLowerCase('ru-RU');
    for (const template of templateCatalog.data?.templates ?? []) {
      const existing = byCode.get(template.evaluatorCode);
      if (existing) {
        byCode.set(template.evaluatorCode, { ...existing, template });
        continue;
      }
      const matchesQuery = !normalizedQuery || [
        template.evaluatorCode,
        template.label,
        template.description,
      ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalizedQuery));
      const matchesFamily = !filters.familyCode
        || template.familyCode === filters.familyCode;
      const matchesMechanism = !filters.mechanism;
      const matchesLifecycle = !filters.lifecycle
        || filters.lifecycle === 'CURRENT'
        || filters.lifecycle === 'ALL'
        || template.lifecycleState === filters.lifecycle;
      if (!matchesQuery || !matchesFamily || !matchesMechanism
        || !matchesLifecycle) continue;
      byCode.set(template.evaluatorCode, {
        evaluatorCode: template.evaluatorCode,
        label: template.label,
        description: template.description,
        familyCode: template.familyCode,
        project: null,
        template,
      });
    }
    return Array.from(byCode.values()).sort((left, right) => (
      left.label.localeCompare(right.label, 'ru-RU')
      || left.evaluatorCode.localeCompare(right.evaluatorCode, 'en-US')
    ));
  }, [catalog.data?.items, filters.familyCode, filters.lifecycle,
    filters.mechanism, query, templateCatalog.data?.templates]);
  const selectedCatalogItem = unifiedCatalogItems.find(
    item => item.evaluatorCode === selectedCode,
  );
  const selectedProjectEvaluator = selectedCatalogItem?.project ?? null;
  const selectedTemplate = selectedCatalogItem?.template ?? null;
  const capabilities = useQuery({
    queryKey: pushQualityKeys.evaluatorCapabilities(projectId),
    queryFn: () => getPushEvaluatorCapabilities(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const detail = useQuery({
    queryKey: pushQualityKeys.evaluatorDetail(
      projectId,
      selectedCode,
      requestedPolicyVersion || 'current',
    ),
    queryFn: () => requestedPolicyVersion
      ? getPushEvaluatorVersion(
        projectId,
        selectedCode,
        requestedPolicyVersion,
      )
      : getPushEvaluator(projectId, selectedCode),
    enabled: Boolean(projectId && selectedCode && selectedProjectEvaluator),
    ...pushIdentityQuery,
  });
  const usage = useQuery({
    queryKey: pushQualityKeys.evaluatorUsage(projectId, selectedCode),
    queryFn: () => getPushEvaluatorUsages(projectId, selectedCode),
    enabled: Boolean(projectId && selectedCode && selectedProjectEvaluator),
    ...pushIdentityQuery,
  });
  const definition = useQuery({
    queryKey: pushQualityKeys.evaluatorDefinition(projectId, selectedCode),
    queryFn: () => getPushEvaluatorDefinition(projectId, selectedCode),
    enabled: Boolean(projectId && selectedCode && selectedProjectEvaluator),
    ...pushIdentityQuery,
  });
  const promptHistory = useQuery({
    queryKey: pushQualityKeys.evaluatorPromptVersions(projectId, selectedCode),
    queryFn: () => listPushEvaluatorPromptVersions(projectId, selectedCode),
    enabled: Boolean(projectId && selectedCode && selectedProjectEvaluator
      && showTemplateMode),
    ...pushIdentityQuery,
  });
  const selectedDefinition = definition.data?.resource;
  const selectedDefinitionFormKey = selectedDefinition
    ? `${selectedDefinition.evaluatorCode}:${selectedDefinition.definitionRevision}`
    : '';
  const definitionDirty = Boolean(selectedDefinition)
    && definitionFormKey === selectedDefinitionFormKey && (
    definitionLabel !== selectedDefinition?.label
    || definitionDescription !== selectedDefinition?.description
  );
  useEffect(() => {
    if (!definition.data) return;
    setDefinitionLabel(definition.data.resource.label);
    setDefinitionDescription(definition.data.resource.description);
    setDefinitionFormKey(
      `${definition.data.resource.evaluatorCode}:${definition.data.resource.definitionRevision}`,
    );
    setDefinitionError('');
    setDefinitionEditing(true);
  }, [definition.data]);
  const executionFilters = useMemo<PushEvaluatorExecutionFilters>(() => ({
    version: positiveInteger(executionVersion),
    status: executionStatus || undefined,
    profileId: executionProfileId.trim() || undefined,
    runId: executionRunId.trim() || undefined,
    from: localDateTimeToInstant(executionFrom),
    to: localDateTimeToInstant(executionTo),
    limit: 25,
  }), [executionFrom, executionProfileId, executionRunId, executionStatus,
    executionTo, executionVersion]);
  const executions = useInfiniteQuery({
    queryKey: pushQualityKeys.evaluatorExecutions(
      projectId,
      selectedCode,
      executionFilters,
    ),
    queryFn: ({ pageParam }) => listPushEvaluatorExecutions(
      projectId,
      selectedCode,
      {
        ...executionFilters,
        cursor: typeof pageParam === 'string' ? pageParam : undefined,
      },
    ),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: page => page.nextCursor ?? undefined,
    enabled: Boolean(projectId && selectedCode && selectedProjectEvaluator
      && drawerTab === 'executions'),
    ...pushIdentityQuery,
  });
  const executionDetail = useQuery({
    queryKey: pushQualityKeys.evaluatorExecution(
      projectId,
      selectedCode,
      selectedExecutionRunId,
    ),
    queryFn: () => getPushEvaluatorExecution(
      projectId,
      selectedCode,
      selectedExecutionRunId,
    ),
    enabled: Boolean(
      projectId && selectedCode && selectedProjectEvaluator
        && selectedExecutionRunId
        && drawerTab === 'executions',
    ),
    ...pushIdentityQuery,
  });

  useEffect(() => {
    setSelectedExecutionRunId('');
  }, [selectedCode]);

  const scrollToDrawerSection = useCallback((section: string) => {
    if (section !== 'definition' && section !== 'template'
      && section !== 'executions') return;
    setDrawerTab(section);
    const target = section === 'definition'
      ? definitionSectionRef.current
      : section === 'template'
        ? templateSectionRef.current
        : executionsSectionRef.current;
    target?.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
  }, []);

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      setProjectId(next);
      setSelectedCode('');
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      const nextSearch = new URLSearchParams(search);
      nextSearch.set('projectId', next);
      if (requestedEvaluator) nextSearch.set('peek', requestedEvaluator);
      if (requestedEvaluator && requestedPolicyVersion) {
        nextSearch.set('policyVersion', requestedPolicyVersion);
      }
      replace(`/ai-agent-testing/push-quality/evaluators?${nextSearch}`);
    }
  }, [
    projectId,
    projects.data,
    replace,
    requestedEvaluator,
    requestedPolicyVersion,
    requestedProjectId,
    search,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    setSelectedCode(requestedEvaluator);
    setDefinitionEditing(true);
    setExecutionVersion('');
    setExecutionStatus('');
    setExecutionProfileId('');
    setExecutionRunId('');
    setExecutionFrom('');
    setExecutionTo('');
  }, [requestedEvaluator]);

  useEffect(() => {
    if (!selectedCode) return;
    setDrawerTab(current => {
      if (!selectedProjectEvaluator && selectedTemplate) return 'template';
      if (templateScope && selectedTemplate) return 'template';
      if (current === 'template' && !selectedTemplate) return 'definition';
      if (current === 'definition' && !selectedProjectEvaluator
        && selectedTemplate) return 'template';
      return current;
    });
  }, [selectedCode, selectedProjectEvaluator, selectedTemplate, templateScope]);

  const canLeaveWorkspace = useCallback(async () => (
    (!promptDirty && !templateDirty && !definitionDirty) || confirmAction({
      title: 'Закрыть без сохранения?',
      message: 'Есть несохранённые изменения проверки. Закрыть их без сохранения?',
      confirmLabel: 'Закрыть без сохранения',
      cancelLabel: 'Продолжить редактирование',
      tone: 'warning',
    })
  ), [definitionDirty, promptDirty, templateDirty]);

  const changeProject = useCallback(async (next: string) => {
    if (!await canLeaveWorkspace()) return;
    setProjectId(next);
    setSelectedCode('');
    setPromptDirty(false);
    setTemplateDirty(false);
    setStoredProjectId(next || null);
    navigate(pushEvaluatorWorkspaceHref(
      templateScope ? 'templates' : 'project',
      next,
    ));
  }, [canLeaveWorkspace, navigate, setStoredProjectId, templateScope]);

  const selectEvaluator = useCallback(async (item: UnifiedEvaluatorRow) => {
    if (item.evaluatorCode === selectedCode || !await canLeaveWorkspace()) return;
    lastSelectedCodeRef.current = item.evaluatorCode;
    setSelectedCode(item.evaluatorCode);
    setDefinitionEditing(true);
    setPromptDirty(false);
    setTemplateDirty(false);
    const nextSearch = new URLSearchParams(search);
    nextSearch.set('projectId', projectId);
    nextSearch.set('peek', item.evaluatorCode);
    if (!item.project && item.template) nextSearch.set('scope', 'templates');
    nextSearch.delete('policyVersion');
    nextSearch.delete('templateVersionId');
    replace(`/ai-agent-testing/push-quality/evaluators?${nextSearch}`);
  }, [canLeaveWorkspace, projectId, replace, search, selectedCode]);

  const restoreSelectedRowFocus = useCallback(() => {
    const selectedRow = Array.from(
      document.querySelectorAll<HTMLElement>('[data-table-row="true"]'),
    ).find(row => row.dataset.rowId === lastSelectedCodeRef.current);
    return selectedRow?.querySelector<HTMLElement>('[tabindex="0"]')
      ?? selectedRow
      ?? null;
  }, []);

  const closeDetail = useCallback(async () => {
    if (!await canLeaveWorkspace()) return;
    setSelectedCode('');
    setDefinitionEditing(true);
    setDrawerTab(templateScope ? 'template' : 'definition');
    setPromptDirty(false);
    setTemplateDirty(false);
    setPeekExpanded(false);
    const nextSearch = new URLSearchParams(search);
    nextSearch.delete('peek');
    nextSearch.delete('policyVersion');
    nextSearch.delete('templateVersionId');
    if (projectId) nextSearch.set('projectId', projectId);
    const suffix = nextSearch.toString();
    replace(`/ai-agent-testing/push-quality/evaluators${suffix ? `?${suffix}` : ''}`);
  }, [canLeaveWorkspace, projectId, replace, search, templateScope]);

  const changeTemplateVersion = useCallback((versionId: string) => {
    if (versionId === requestedTemplateVersion) return;
    const nextSearch = new URLSearchParams(search);
    nextSearch.set('projectId', projectId);
    nextSearch.set('peek', selectedCode);
    if (versionId) nextSearch.set('templateVersionId', versionId);
    else nextSearch.delete('templateVersionId');
    replace(`/ai-agent-testing/push-quality/evaluators?${nextSearch}`);
  }, [projectId, replace, requestedTemplateVersion, search, selectedCode]);

  const templateChanged = useCallback(() => {
    void templateCatalog.refetch();
  }, [templateCatalog.refetch]);

  const definitionCapability = useCallback((code: string) => (
    operationAllowed(capabilities.data?.operations, code)
  ), [capabilities.data?.operations]);

  const definitionAction = useCallback((code: string) => (
    definition.data?.resource.actions.some(action => (
      action.code === code && action.allowed
    )) ?? false
  ), [definition.data?.resource.actions]);

  const openDefinitionDialog = useCallback((mode: DefinitionDialogMode) => {
    if (mode === 'create') {
      // A definition can be created only independently from the currently
      // inspected evaluator. Close the non-modal detail layer first so it
      // cannot remain as an empty white surface under the creation dialog.
      setSelectedCode('');
      setPeekExpanded(false);
      const nextSearch = new URLSearchParams(search);
      nextSearch.delete('peek');
      nextSearch.delete('policyVersion');
      nextSearch.set('projectId', projectId);
      replace(`/ai-agent-testing/push-quality/evaluators?${nextSearch}`);
    }
    setDefinitionDialog(mode);
    setDefinitionError('');
    setDefinitionReason('');
    if (mode === 'create') {
      setDefinitionCode('CUSTOM_');
      setDefinitionFamilyCode('GENERAL');
      setDefinitionLabel('');
      setDefinitionDescription('');
    } else if (definition.data) {
      setDefinitionLabel(definition.data.resource.label);
      setDefinitionDescription(definition.data.resource.description);
    }
  }, [definition.data, projectId, replace, search]);

  const invalidateDefinitionViews = useCallback(async (code: string) => {
    await Promise.all([
      queryClient.invalidateQueries({
        queryKey: ['push-evaluator-catalog', projectId],
      }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.evaluatorDetail(projectId, code),
      }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.evaluatorDefinition(projectId, code),
      }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.evaluatorUsage(projectId, code),
      }),
    ]);
  }, [projectId, queryClient]);

  const submitDefinitionDialog = useCallback(async () => {
    if (!definitionDialog || !projectId) return;
    setDefinitionBusy(true);
    setDefinitionError('');
    try {
      if (definitionDialog === 'create') {
        const created = await createPushEvaluatorDefinition(
          projectId,
          createPushEvaluatorIdempotencyKey('create-definition'),
          {
            evaluatorCode: definitionCode.trim().toUpperCase(),
            familyCode: definitionFamilyCode.trim().toUpperCase(),
            label: definitionLabel.trim(),
            description: definitionDescription.trim(),
          },
        );
        // A project definition deliberately starts as a draft until its
        // evaluator-owned prompt lifecycle is complete. Keep it
        // visible immediately instead of filtering it out as an active check.
        setFilters(current => ({ ...current, lifecycle: 'CURRENT', offset: 0 }));
        await invalidateDefinitionViews(created.resource.evaluatorCode);
        lastSelectedCodeRef.current = created.resource.evaluatorCode;
        setSelectedCode(created.resource.evaluatorCode);
        const nextSearch = new URLSearchParams(search);
        nextSearch.set('projectId', projectId);
        nextSearch.set('peek', created.resource.evaluatorCode);
        nextSearch.delete('policyVersion');
        replace(`/ai-agent-testing/push-quality/evaluators?${nextSearch}`);
      } else {
        const current = definition.data;
        if (!current) throw new Error('Определение проверки ещё не загружено');
        if (definitionDialog === 'archive') {
          await archivePushEvaluatorDefinition(
            projectId,
            current.resource.evaluatorCode,
            current.etag,
            createPushEvaluatorIdempotencyKey('archive-definition'),
            definitionReason.trim(),
          );
          setFilters(value => ({ ...value, lifecycle: 'ARCHIVED', offset: 0 }));
        } else {
          await deletePushEvaluatorDefinition(
            projectId,
            current.resource.evaluatorCode,
            current.etag,
            createPushEvaluatorIdempotencyKey('delete-definition'),
            definitionReason.trim(),
          );
          // The detail endpoints now return 404 by design.  Close the UI and
          // drop their cached state before refreshing the catalog, otherwise
          // retrying a removed resource keeps the destructive dialog open.
          queryClient.removeQueries({
            queryKey: pushQualityKeys.evaluatorDetail(
              projectId,
              current.resource.evaluatorCode,
            ),
          });
          queryClient.removeQueries({
            queryKey: pushQualityKeys.evaluatorDefinition(
              projectId,
              current.resource.evaluatorCode,
            ),
          });
          queryClient.removeQueries({
            queryKey: pushQualityKeys.evaluatorUsage(
              projectId,
              current.resource.evaluatorCode,
            ),
          });
          setSelectedCode('');
          setPromptDirty(false);
          setPeekExpanded(false);
          const nextSearch = new URLSearchParams(search);
          nextSearch.delete('peek');
          nextSearch.delete('policyVersion');
          nextSearch.set('projectId', projectId);
          replace(`/ai-agent-testing/push-quality/evaluators?${nextSearch}`);
          setDefinitionDialog(null);
          void queryClient.invalidateQueries({
            queryKey: ['push-evaluator-catalog', projectId],
          });
          return;
        }
        await invalidateDefinitionViews(current.resource.evaluatorCode);
      }
      setDefinitionDialog(null);
    } catch (error) {
      setDefinitionError(pushErrorText(
        error,
        'Не удалось изменить проверку',
      ));
    } finally {
      setDefinitionBusy(false);
    }
  }, [
    closeDetail,
    definition.data,
    definitionCode,
    definitionDescription,
    definitionDialog,
    definitionLabel,
    definitionReason,
    invalidateDefinitionViews,
    projectId,
    queryClient,
    replace,
    search,
  ]);

  const cancelDefinitionEditing = useCallback(async () => {
    if (!definition.data) return;
    setDefinitionLabel(definition.data.resource.label);
    setDefinitionDescription(definition.data.resource.description);
    setDefinitionError('');
  }, [definition.data]);

  const saveDefinitionEditing = useCallback(async () => {
    const current = definition.data;
    if (!current || !projectId || !definitionLabel.trim()
      || !definitionDescription.trim()) return;
    setDefinitionBusy(true);
    setDefinitionError('');
    try {
      await updatePushEvaluatorDefinition(
        projectId,
        current.resource.evaluatorCode,
        current.etag,
        createPushEvaluatorIdempotencyKey('update-definition'),
        {
          label: definitionLabel.trim(),
          description: definitionDescription.trim(),
        },
      );
      await invalidateDefinitionViews(current.resource.evaluatorCode);
      setDefinitionEditing(true);
    } catch (error) {
      setDefinitionError(pushErrorText(
        error,
        'Не удалось сохранить настройки проверки',
      ));
    } finally {
      setDefinitionBusy(false);
    }
  }, [
    definition.data,
    definitionDescription,
    definitionLabel,
    invalidateDefinitionViews,
    projectId,
  ]);

  const restoreDefinition = useCallback(async () => {
    if (!definition.data || !projectId || !await canLeaveWorkspace()) return;
    const accepted = await confirmAction({
      title: 'Восстановить проверку?',
      message: 'Проверка снова появится среди доступных для новых настроек.',
      confirmLabel: 'Восстановить',
      cancelLabel: 'Отмена',
      tone: 'warning',
    });
    if (!accepted) return;
    setDefinitionBusy(true);
    setDefinitionError('');
    try {
      await restorePushEvaluatorDefinition(
        projectId,
        definition.data.resource.evaluatorCode,
        definition.data.etag,
        createPushEvaluatorIdempotencyKey('restore-definition'),
      );
      setFilters(current => ({ ...current, lifecycle: 'CURRENT', offset: 0 }));
      await invalidateDefinitionViews(definition.data.resource.evaluatorCode);
    } catch (error) {
      setDefinitionError(pushErrorText(error, 'Не удалось восстановить проверку'));
    } finally {
      setDefinitionBusy(false);
    }
  }, [
    canLeaveWorkspace,
    definition.data,
    invalidateDefinitionViews,
    projectId,
  ]);

  const activateDefinition = useCallback(async () => {
    if (!definition.data || !projectId || promptDirty) return;
    setDefinitionBusy(true);
    setDefinitionError('');
    try {
      await activatePushEvaluatorDefinition(
        projectId,
        definition.data.resource.evaluatorCode,
        definition.data.etag,
        createPushEvaluatorIdempotencyKey('activate-definition'),
      );
      setFilters(current => ({ ...current, lifecycle: 'CURRENT', offset: 0 }));
      await invalidateDefinitionViews(definition.data.resource.evaluatorCode);
    } catch (error) {
      setDefinitionError(pushErrorText(
        error,
        'Не удалось активировать проверку. Сначала сохраните первую версию prompt.',
      ));
    } finally {
      setDefinitionBusy(false);
    }
  }, [definition.data, invalidateDefinitionViews, projectId, promptDirty]);

  const currentPromptVersion = promptHistory.data?.resource.versions.find(
    version => version.current,
  );
  const importProductionTemplate = useCallback(async () => {
    const templateVersionId = selectedTemplate?.productionVersionId;
    if (!projectId || !selectedCode || !templateVersionId
      || !definition.data) return;
    const accepted = await confirmAction({
      title: 'Создать проектную версию из шаблона?',
      message: currentPromptVersion
        ? `Шаблон ${templateVersionId} будет сохранён как новая immutable-версия после project v${currentPromptVersion.version}. Текущий профиль не изменится.`
        : `Шаблон ${templateVersionId} станет первой immutable-версией проверки. Профиль нужно будет обновить отдельно.`,
      confirmLabel: 'Создать версию',
      cancelLabel: 'Отмена',
      tone: 'warning',
    });
    if (!accepted) return;
    setTemplateImportBusy(true);
    setDefinitionError('');
    try {
      await importPushEvaluatorTemplateVersion(
        projectId,
        selectedCode,
        currentPromptVersion ? promptHistory.data!.etag : definition.data.etag,
        createPushEvaluatorIdempotencyKey('import-template-version'),
        {
          templateVersionId,
          baseEvaluatorVersionId: currentPromptVersion?.evaluatorVersionId ?? null,
        },
      );
      await Promise.all([
        invalidateDefinitionViews(selectedCode),
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.evaluatorPromptVersions(projectId, selectedCode),
        }),
      ]);
    } catch (error) {
      setDefinitionError(pushErrorText(
        error,
        'Не удалось создать проектную версию из шаблона',
      ));
    } finally {
      setTemplateImportBusy(false);
    }
  }, [
    currentPromptVersion,
    definition.data,
    invalidateDefinitionViews,
    projectId,
    promptHistory.data,
    queryClient,
    selectedCode,
    selectedTemplate?.productionVersionId,
  ]);

  const catalogItems = useMemo(
    () => [...unifiedCatalogItems].sort(
      (left, right) => compareEvaluatorRows(left, right, sortState),
    ),
    [sortState, unifiedCatalogItems],
  );
  const sortCatalog = useCallback((field: string) => {
    setSortState(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);
  const selectedIndex = catalogItems.findIndex(
    item => item.evaluatorCode === selectedCode,
  );
  const selectByIndex = useCallback((index: number) => {
    const item = catalogItems[index];
    if (item) selectEvaluator(item);
  }, [catalogItems, selectEvaluator]);

  useEffect(() => {
    if (!selectedCode) return undefined;
    const navigatePeek = (event: KeyboardEvent) => {
      const target = event.target;
      if (target instanceof HTMLElement && (
        target.matches('input, textarea, select, [contenteditable="true"]')
        || target.closest('input, textarea, select, [contenteditable="true"]')
      )) return;
      const key = event.key.toLocaleLowerCase();
      if ((key === 'k' || event.key === 'ArrowUp') && selectedIndex > 0) {
        event.preventDefault();
        selectByIndex(selectedIndex - 1);
      }
      if ((key === 'j' || event.key === 'ArrowDown')
        && selectedIndex >= 0 && selectedIndex < catalogItems.length - 1) {
        event.preventDefault();
        selectByIndex(selectedIndex + 1);
      }
    };
    document.addEventListener('keydown', navigatePeek);
    return () => document.removeEventListener('keydown', navigatePeek);
  }, [catalogItems.length, selectByIndex, selectedCode, selectedIndex]);

  const columns = useMemo<ColumnDef<UnifiedEvaluatorRow>[]>(() => [
    {
      key: 'checkbox',
      label: '',
      width: CHECKBOX_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 0,
    },
    {
      key: 'label',
      label: 'Проверка',
      width: 'minmax(220px, 1.8fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: item => (
        <a
          className={styles.evaluatorLink}
          href={item.project
            ? `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(
              item.evaluatorCode,
            )}?projectId=${encodeURIComponent(projectId)}`
            : `/ai-agent-testing/push-quality/evaluators?projectId=${encodeURIComponent(
              projectId,
            )}&scope=templates&peek=${encodeURIComponent(item.evaluatorCode)}`}
          title={item.label}
          onClick={event => event.stopPropagation()}
        >
          {item.label}
        </a>
      ),
    },
    {
      key: 'description',
      label: 'Описание',
      width: 'minmax(260px, 1.6fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: item => item.description ? (
        <span className={styles.evaluatorDescription} title={item.description}>
          {item.description}
        </span>
      ) : <Text size={200}>—</Text>,
    },
    {
      key: 'evaluatorCode',
      label: 'Код',
      width: 'minmax(176px, 1.25fr)',
      sortable: true,
      visible: true,
      order: 3,
      render: item => <code title={item.evaluatorCode}>{item.evaluatorCode}</code>,
    },
    {
      key: 'familyCode',
      label: 'Категория',
      width: 'minmax(128px, 0.9fr)',
      sortable: true,
      visible: true,
      order: 4,
      render: item => <code>{item.familyCode}</code>,
    },
    ...(showTemplateMode ? [{
      key: 'templateRelation',
      label: 'Шаблон',
      width: 'minmax(136px, 0.85fr)',
      sortable: true,
      visible: true,
      order: 5,
      render: item => {
        const template = item.template;
        if (!template?.productionVersionId) return 'Нет production-шаблона';
        const current = item.project?.versionRef.sourceTemplateVersionId
          === template.productionVersionId;
        return (
          <AppStatusBadge tone={current ? 'success' : 'warning'}>
            {current ? 'Актуальна' : 'Доступно обновление'}
          </AppStatusBadge>
        );
      },
    } satisfies ColumnDef<UnifiedEvaluatorRow>] : []),
    {
      key: 'mechanisms',
      label: 'Механизм',
      width: '104px',
      sortable: true,
      visible: true,
      order: 6,
      render: item => (
        <div className={styles.badges}>
          {(item.project?.mechanisms ?? []).map(value => (
            <span key={value} title={machineLabel(value)}>
              <AppStatusBadge tone="neutral">
                {mechanismShortLabel(value)}
              </AppStatusBadge>
            </span>
          ))}
          {!item.project && <Text size={200}>—</Text>}
        </div>
      ),
    },
    {
      key: 'authority',
      label: 'Роль результата',
      width: '148px',
      sortable: true,
      visible: true,
      order: 7,
      render: item => item.project ? (
        <AppStatusBadge tone={authorityTone(item.project.authority)}>
          {machineLabel(item.project.authority)}
        </AppStatusBadge>
      ) : <Text size={200}>—</Text>,
    },
    {
      key: 'projectLifecycleState',
      label: 'Статус проекта',
      width: '124px',
      sortable: true,
      visible: true,
      order: 8,
      render: item => item.project ? (
        <AppStatusBadge tone={lifecycleTone(item.project.lifecycleState)}>
          {machineLabel(item.project.lifecycleState)}
        </AppStatusBadge>
      ) : <Text size={200}>—</Text>,
    },
    ...(showTemplateMode ? [{
      key: 'templateLifecycleState',
      label: 'Статус шаблона',
      width: '128px',
      sortable: true,
      visible: true,
      order: 9,
      render: item => item.template ? (
        <AppStatusBadge tone={lifecycleTone(item.template.lifecycleState)}>
          {machineLabel(item.template.lifecycleState)}
        </AppStatusBadge>
      ) : <Text size={200}>—</Text>,
    } satisfies ColumnDef<UnifiedEvaluatorRow>] : []),
  ], [projectId, showTemplateMode]);

  const activeFilterValues: Record<string, string | null> = {
    familyCode: filters.familyCode ?? null,
    mechanism: filters.mechanism ?? null,
  };
  const activeFilterCount = Object.values(activeFilterValues)
    .filter(Boolean).length;
  const clearFilters = () => setFilters({
    lifecycle: filters.lifecycle ?? 'CURRENT',
    sort: 'POLICY_ORDER',
    limit: 100,
  });
  const setFilter = (key: string, value: string | null) => {
    setFilters(current => ({
      ...current,
      [key]: value ?? undefined,
      offset: 0,
    }));
  };
  const canEditSelectedDefinition = (
    definitionAction('EDIT_METADATA') && definitionCapability('EDIT_EVALUATOR')
  ) || operationAllowed(
    capabilities.data?.operations,
    'VIEW_RAW_EVALUATOR_PROMPT',
  );
  const definitionDialogTitle = ({
    create: 'Создать проверку',
    archive: 'Архивировать проверку',
    delete: 'Удалить черновик проверки',
  } as const)[definitionDialog ?? 'create'];
  const definitionSubmitLabel = ({
    create: 'Создать',
    archive: 'Архивировать',
    delete: 'Удалить',
  } as const)[definitionDialog ?? 'create'];
  const drawerSectionOptions = [
    ...(selectedProjectEvaluator ? [{
      id: 'definition',
      label: 'В проекте',
      elementId: 'push-evaluator-section-tab-definition',
      ariaControls: 'push-evaluator-section-definition',
    }] : []),
    ...(showTemplateMode && selectedTemplate ? [{
      id: 'template',
      label: 'Шаблон для новых проектов',
      elementId: 'push-evaluator-section-tab-template',
      ariaControls: 'push-evaluator-section-template',
    }] : []),
    ...(selectedProjectEvaluator ? [{
      id: 'executions',
      label: 'Запуски',
      elementId: 'push-evaluator-section-tab-executions',
      ariaControls: 'push-evaluator-section-executions',
    }] : []),
  ];
  const templateEditorSection = showTemplateMode && selectedTemplate ? (
    <section
      id="push-evaluator-section-template"
      ref={templateSectionRef}
      className={styles.drawerScrollSection}
      aria-labelledby="push-evaluator-section-tab-template"
    >
      <PushEvaluatorTemplateEditor
        key={selectedCode}
        evaluatorCode={selectedCode}
        templateVersionId={requestedTemplateVersion}
        onTemplateVersionChange={changeTemplateVersion}
        onDirtyChange={setTemplateDirty}
        onTemplateChanged={templateChanged}
      />
    </section>
  ) : null;

  return (
    <PushQualitySectionShell
      activeSection="evaluators"
      title="Проверки"
      projectId={projectId}
      onProjectChange={changeProject}
      navigationActions={definitionCapability('CREATE_EVALUATOR') && (
        <Button
          icon={<Add20Regular />}
          onClick={() => openDefinitionDialog('create')}
        >
          Создать проверку
        </Button>
      )}
      >
      <div
        className={styles.workspace}
        data-push-evaluator-library="true"
      >
        {!projectId || (projects.isLoading && !projects.data) ? (
          <AppPageState kind="loading" title="Загружаем проекты…" />
        ) : catalog.isError && !catalog.data ? (
          <AppPageState
            kind="error"
            title="Не удалось загрузить библиотеку проверок"
            description={detailError(catalog.error)}
            actionLabel="Повторить"
            onAction={() => { void catalog.refetch(); }}
          />
        ) : catalog.isLoading && !catalog.data ? (
          <AppPageState kind="loading" title="Загружаем проверки…" />
        ) : (
          <PushDataTable<UnifiedEvaluatorRow>
            ariaLabel="Проверки"
            tableId="push-evaluator-library-v1"
            data={catalogItems}
            defaultColumns={columns}
            configurable
            pagination={{ initialPageSize: 'all' }}
            getItemId={item => item.evaluatorCode}
            sortState={sortState}
            onSort={sortCatalog}
            onRowClick={selectEvaluator}
            detailingIds={selectedCode ? new Set([selectedCode]) : undefined}
            emptyMessage="По заданным условиям проверок не найдено."
            toolbar={{
              className: styles.toolbar,
              left: (
                <>
                  <SearchInput
                    aria-label="Поиск проверок"
                    value={query}
                    onChange={event => setQuery(event.target.value)}
                    placeholder="Название или код проверки..."
                  />
                  <FilterButton
                    tooltip={activeFilterCount
                      ? `Фильтры: ${activeFilterCount}`
                      : 'Фильтры'}
                    count={activeFilterCount}
                    onClearFilters={clearFilters}
                    active={showFilters || activeFilterCount > 0}
                    aria-expanded={showFilters}
                    onClick={() => setShowFilters(current => !current)}
                  />
                </>
              ),
              right: (
                null
              ),
              below: showFilters && (
                <FilterControlsPanel role="region" aria-label="Фильтры проверок">
                  <FilterField label="Состояние">
                    <FilterSelect
                      aria-label="Состояние проверок"
                      value={filters.lifecycle ?? 'CURRENT'}
                      onChange={event => setFilters(current => ({
                        ...current,
                        lifecycle: (event.target.value || 'CURRENT') as PushEvaluatorFilters['lifecycle'],
                        offset: 0,
                      }))}
                    >
                      <option value="CURRENT">Текущие</option>
                      <option value="ACTIVE">Активные</option>
                      <option value="DRAFT">Черновики</option>
                      <option value="ARCHIVED">Архивные</option>
                      <option value="ALL">Все</option>
                    </FilterSelect>
                  </FilterField>
                  {[
                    ['familyCode', 'Категория', catalog.data?.facets.families],
                    ['mechanism', 'Механизм', catalog.data?.facets.mechanisms],
                  ].map(([key, label, values]) => (
                    <FilterField key={key as string} label={label as string}>
                      <FilterSelect
                        aria-label={label as string}
                        value={activeFilterValues[key as string] ?? ''}
                        onChange={event => setFilter(key as string, event.target.value || null)}
                      >
                        <option value="">Все</option>
                        {facetOptions(values as Array<{ value: string; count: number }> | undefined)
                          .map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                      </FilterSelect>
                    </FilterField>
                  ))}
                </FilterControlsPanel>
              ),
            }}
          />
        )}
      </div>

      <AppDetailsDrawer
        open={Boolean(selectedCode)}
        onOpenChange={open => { if (!open) closeDetail(); }}
        title={(
          <div className={styles.evaluatorDrawerTitle}>
            <Text
              className={styles.peekTitle}
              title={detail.data?.summary.label
                ?? selectedCatalogItem?.label ?? selectedCode}
              weight="semibold"
            >
              {detail.data?.summary.label
                ?? selectedCatalogItem?.label ?? selectedCode}
            </Text>
            {detail.data && (
              <dl
                className={styles.evaluatorHeaderParameters}
                aria-label="Параметры проверки"
              >
                {requestedPolicyVersion && (
                  <>
                    <dt>Версия</dt>
                    <dd>Историческая</dd>
                  </>
                )}
                <dt>Роль результата</dt>
                <dd>{machineLabel(detail.data.summary.authority)}</dd>
                <dt>Состояние</dt>
                <dd>{machineLabel(detail.data.summary.lifecycleState)}</dd>
              </dl>
            )}
            {!detail.data && selectedTemplate && (
              <dl
                className={styles.evaluatorHeaderParameters}
                aria-label="Параметры шаблона проверки"
              >
                <dt>Область</dt>
                <dd>Шаблон для новых проектов</dd>
                <dt>Состояние</dt>
                <dd>{machineLabel(selectedTemplate.lifecycleState)}</dd>
              </dl>
            )}
          </div>
        )}
        ariaLabel={detail.data?.summary.label
          ?? selectedCatalogItem?.label ?? 'Описание проверки'}
        size="large"
        modalType="non-modal"
        restoreFocusTarget={restoreSelectedRowFocus}
        suppressRestoreFocusRingOnEscape
        variant="peek"
        headerClassName={styles.evaluatorDrawerHeader}
        footerClassName={styles.evaluatorDrawerFooter}
        drawerClassName={styles.evaluatorWorkspaceDrawer}
        expanded={peekExpanded}
        headerActions={(
          <>
            <Button
              appearance="subtle"
              icon={<Open20Regular />}
              aria-label="Открыть слой в новой вкладке"
              title="Открыть слой в новой вкладке"
              onClick={() => {
                const target = selectedProjectEvaluator
                  ? `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(selectedCode)}`
                    + `?projectId=${encodeURIComponent(projectId)}`
                  : `/ai-agent-testing/push-quality/evaluators?projectId=${encodeURIComponent(projectId)}`
                    + `&scope=templates&peek=${encodeURIComponent(selectedCode)}`;
                window.open(target, '_blank', 'noopener,noreferrer');
              }}
            />
            <Button
              appearance="subtle"
              icon={<ArrowUp20Regular />}
              aria-label="Предыдущая проверка (K)"
              title="Предыдущая проверка (K)"
              disabled={selectedIndex <= 0}
              onClick={() => selectByIndex(selectedIndex - 1)}
            />
            <Button
              appearance="subtle"
              icon={<ArrowDown20Regular />}
              aria-label="Следующая проверка (J)"
              title="Следующая проверка (J)"
              disabled={selectedIndex < 0 || selectedIndex >= catalogItems.length - 1}
              onClick={() => selectByIndex(selectedIndex + 1)}
            />
            <Button
              appearance="subtle"
              icon={peekExpanded
                ? <FullScreenMinimize20Regular />
                : <FullScreenMaximize20Regular />}
              aria-label={peekExpanded ? 'Свернуть слой' : 'Развернуть слой'}
              title={peekExpanded ? 'Свернуть слой' : 'Развернуть слой'}
              onClick={() => setPeekExpanded(value => !value)}
            />
          </>
        )}
        actions={!requestedPolicyVersion && !capabilities.data?.readOnly && (
          <>
            {definitionDirty ? (
              <>
                <Button
                  appearance="secondary"
                  disabled={definitionBusy}
                  onClick={() => { void cancelDefinitionEditing(); }}
                >
                  Отмена
                </Button>
                <Button
                  appearance="primary"
                  icon={<Save20Regular />}
                  disabled={definitionBusy
                    || !definitionLabel.trim()
                    || !definitionDescription.trim()}
                  onClick={() => { void saveDefinitionEditing(); }}
                >
                  {definitionBusy ? 'Сохраняем…' : 'Сохранить настройки'}
                </Button>
              </>
            ) : null}
            {!definitionDirty && definitionAction('ACTIVATE') && definitionCapability('EDIT_EVALUATOR') && (
              <Button
                appearance="primary"
                disabled={definitionBusy || promptDirty}
                onClick={() => { void activateDefinition(); }}
              >
                Активировать
              </Button>
            )}
            {!definitionDirty && definitionAction('ARCHIVE') && definitionCapability('ARCHIVE_EVALUATOR') && (
              <Button
                appearance="secondary"
                icon={<Archive20Regular />}
                disabled={definitionBusy || promptDirty}
                onClick={() => openDefinitionDialog('archive')}
              >
                В архив
              </Button>
            )}
            {!definitionDirty && definitionAction('RESTORE') && definitionCapability('RESTORE_EVALUATOR') && (
              <Button
                appearance="secondary"
                icon={<ArrowUndo20Regular />}
                disabled={definitionBusy}
                onClick={() => { void restoreDefinition(); }}
              >
                Восстановить
              </Button>
            )}
            {!definitionDirty && definitionAction('DELETE') && definitionCapability('DELETE_EVALUATOR') && (
              <Button
                appearance="secondary"
                icon={<Delete20Regular />}
                className={styles.destructiveButton}
                disabled={definitionBusy}
                onClick={() => openDefinitionDialog('delete')}
              >
                Удалить
              </Button>
            )}
          </>
        )}
      >
        {detail.isLoading && !detail.data ? (
          <AppPageState kind="loading" title="Загружаем описание…" />
        ) : detail.isError && !detail.data ? (
          <AppPageState
            kind="error"
            description={detailError(detail.error)}
            actionLabel="Повторить"
            onAction={() => { void detail.refetch(); }}
          />
        ) : detail.data ? (
          <div className={styles.drawerContent}>
            <section className={styles.drawerLead}>
              {definitionEditing && canEditSelectedDefinition
                && !requestedPolicyVersion
                && selectedDefinition?.lifecycleState !== 'ARCHIVED' ? (
                <div className={styles.inlineDefinitionForm}>
                  <Field label="Название" required>
                    <Input
                      aria-label="Название проверки"
                      value={definitionLabel}
                      disabled={definitionBusy}
                      onChange={(_, data) => setDefinitionLabel(data.value)}
                    />
                  </Field>
                  <Field label="Описание" required>
                    <Textarea
                      aria-label="Описание проверки"
                      value={definitionDescription}
                      disabled={definitionBusy}
                      resize="vertical"
                      onChange={(_, data) => setDefinitionDescription(data.value)}
                    />
                  </Field>
                  {definitionError && (
                    <div className={styles.definitionError} role="alert">
                      <Text>{definitionError}</Text>
                    </div>
                  )}
                </div>
              ) : (
                <Text as="p">{detail.data.summary.description}</Text>
              )}
            </section>
            <div
              className={styles.drawerSectionNavigationRow}
              data-push-evaluator-navigation-row="true"
            >
              <nav
                className={styles.drawerSectionNavigation}
                aria-label="Разделы проверки"
              >
                <ToggleGroup
                  options={drawerSectionOptions}
                  activeOption={drawerTab}
                  onChange={scrollToDrawerSection}
                  persistState={false}
                  semanticRole="tablist"
                  ariaLabel="Разделы проверки"
                  className={styles.drawerSectionToggleGroup}
                />
              </nav>
            </div>
            <section
              id="push-evaluator-section-definition"
              ref={definitionSectionRef}
              className={styles.drawerScrollSection}
              aria-labelledby="push-evaluator-section-tab-definition"
            >
                {showTemplateMode && selectedTemplate && (
                  <section className={styles.peekCard} aria-label="Связь с глобальным шаблоном">
                    <Text as="h3" size={500} weight="semibold">
                      Шаблон для новых проектов
                    </Text>
                    <Text as="p">
                      {currentPromptVersion?.sourceTemplateVersionId
                        ? `Проектная версия создана из шаблона ${currentPromptVersion.sourceTemplateVersionId}.`
                        : 'Текущая проектная версия создана без глобального шаблона.'}
                      {' '}
                      {selectedTemplate.productionVersionId
                        ? `Production-шаблон: ${selectedTemplate.productionVersionId}.`
                        : 'Production-шаблон ещё не назначен.'}
                    </Text>
                    <div className={styles.badges}>
                      <Button
                        appearance="secondary"
                        onClick={() => {
                          const params = new URLSearchParams({
                            projectId,
                            scope: 'templates',
                            peek: selectedCode,
                          });
                          if (selectedTemplate.productionVersionId) {
                            params.set(
                              'templateVersionId',
                              selectedTemplate.productionVersionId,
                            );
                          }
                          navigate(`/ai-agent-testing/push-quality/evaluators?${params}`);
                        }}
                      >
                        Посмотреть шаблон и diff
                      </Button>
                      {selectedTemplate.productionVersionId
                        && currentPromptVersion?.sourceTemplateVersionId
                          !== selectedTemplate.productionVersionId && (
                        <Button
                          appearance="primary"
                          disabled={templateImportBusy || promptDirty}
                          onClick={() => { void importProductionTemplate(); }}
                        >
                          {templateImportBusy
                            ? 'Создаём версию…'
                            : 'Создать проектную версию из production-шаблона'}
                        </Button>
                      )}
                    </div>
                  </section>
                )}
                <PushEvaluatorPromptEditor
                  projectId={projectId}
                  detail={detail.data}
                  editing={canEditSelectedDefinition}
                  canEditPrompt={operationAllowed(
                    capabilities.data?.operations,
                    'VIEW_RAW_EVALUATOR_PROMPT',
                  )}
                  historicalDefinition={Boolean(requestedPolicyVersion)
                    || selectedDefinition?.lifecycleState === 'ARCHIVED'}
                  onDirtyChange={setPromptDirty}
                />
            <section className={styles.peekCard}>
              <Text as="h3" size={500} weight="semibold">Определение</Text>
              <dl className={styles.definitionGrid}>
                <div>
                  <dt>Код проверки</dt>
                  <dd><code>{detail.data.summary.evaluatorCode}</code></dd>
                </div>
                <div><dt>Категория</dt><dd><code>{detail.data.summary.familyCode}</code></dd></div>
                <div><dt>Применимость</dt><dd>{machineLabel(detail.data.summary.applicability)}</dd></div>
                <div><dt>Критичность</dt><dd>{machineLabel(detail.data.summary.severity)}</dd></div>
                <div><dt>Версия политики</dt><dd>{detail.data.summary.versionRef.policyVersion}</dd></div>
                <div><dt>Ответственный</dt><dd>{machineLabel(detail.data.summary.maintainer)}</dd></div>
                <div><dt>Владение</dt><dd>{machineLabel(detail.data.summary.definitionOwnership)}</dd></div>
                <div><dt>Ревизия определения</dt><dd>{detail.data.summary.definitionRevision}</dd></div>
              </dl>
            </section>
            {definitionError && (
              <section className={styles.definitionError} role="alert">
                <Text>{definitionError}</Text>
              </section>
            )}
            <Divider />
            <DetailList
              title="Механизм"
              values={detail.data.implementation.mechanisms}
            />
            <DetailList
              title="Требования к контексту"
              values={detail.data.contextRequirements}
            />
            <DetailList
              title="Версионированные источники"
              values={detail.data.referenceRequirements}
            />
            <section className={styles.detailSection}>
              <Text as="h3" weight="semibold">Контракт результата</Text>
              <Text as="p">
                {machineLabel(detail.data.summary.resultContract.outcomeMapping)}.
                Полный фактический запрос и ответ LLM доступны на отдельной
                странице проверки в истории вызовов.
              </Text>
              {detail.data.summary.resultContract.scoreScale && (
                <ul className={styles.usageList} aria-label="Шкала числовой оценки">
                  {detail.data.summary.resultContract.scoreScale.anchors.map(anchor => (
                    <li key={anchor.value}>
                      <strong>{anchor.value}</strong>
                      <span>{anchor.label}: {anchor.description}</span>
                    </li>
                  ))}
                </ul>
              )}
            </section>
            {usage.data?.summary.available && (
              <section className={styles.detailSection}>
                <Text as="h3" weight="semibold">Использование в профилях</Text>
                <Text as="p">
                  Опубликовано: {usage.data.summary.publishedProfileCount};
                  {' '}активных черновиков: {usage.data.summary.activeDraftCount};
                  {' '}исторических версий: {usage.data.summary.historicalPublishedProfileCount}.
                </Text>
                {usage.data.rows.length > 0 && (
                  <ul className={styles.usageList}>
                    {usage.data.rows.map(row => (
                      <li key={`${row.kind}-${row.draftId ?? row.profileId}`}>
                        <button type="button" onClick={() => navigate(row.href)}>
                          {row.profileName}
                        </button>
                        <span>{machineLabel(row.kind)}</span>
                      </li>
                    ))}
                  </ul>
                )}
              </section>
            )}
            {usage.isError && (
              <section className={styles.pendingNote}>
                <ArrowRight20Regular />
                <Text>Не удалось загрузить использование; определение проверки доступно.</Text>
              </section>
            )}
            {!detail.data.summary.usageSummary.available && !usage.data?.summary.available && (
              <section className={styles.pendingNote}>
                <ArrowRight20Regular />
                <Text>
                  Использование в профилях пока не показано: проекция будет
                  включена только после проверки точности счётчиков.
                </Text>
              </section>
            )}
            {capabilities.data?.readOnly && (
              <Text size={200}>Доступ только для чтения.</Text>
            )}
            </section>
            {templateEditorSection}
            <section
              id="push-evaluator-section-executions"
              ref={executionsSectionRef}
              className={`${styles.executionPanel} ${styles.drawerScrollSection}`}
              aria-labelledby="push-evaluator-section-tab-executions"
            >
                <div className={styles.executionPanelHeader}>
                  <div className={styles.executionPanelCopy}>
                    <Text as="h3" size={500} weight="semibold">Запуски</Text>
                    <Text size={200}>
                      История построена по неизменяемым profile и run snapshot.
                      Полный запрос и финальный ответ LLM доступны на отдельной
                      странице проверки; внутренние рассуждения не сохраняются.
                    </Text>
                  </div>
                  <div className={styles.executionFilterGrid}>
                    <Field label="Версия evaluator">
                      <Input
                        aria-label="Фильтр по версии evaluator"
                        placeholder="Номер версии"
                        type="number"
                        min={1}
                        step={1}
                        value={executionVersion}
                        onChange={(_, data) => setExecutionVersion(data.value)}
                      />
                    </Field>
                    <Dropdown
                      aria-label="Статус запусков"
                      value={executionStatus || 'Все статусы'}
                      selectedOptions={executionStatus ? [executionStatus] : []}
                      onOptionSelect={(_, data) => setExecutionStatus(
                        (data.optionValue ?? '') as PushEvaluatorExecutionFilters['status'] | '',
                      )}
                    >
                      <Option value="">Все статусы</Option>
                      <Option value="COMPLETED">Завершён</Option>
                      <Option value="EVALUATING">Выполняется</Option>
                      <Option value="FAILED">Ошибка</Option>
                      <Option value="CANCELLED">Отменён</Option>
                    </Dropdown>
                    <Field label="ID профиля">
                      <Input
                        aria-label="Фильтр по ID профиля"
                        placeholder="UUID профиля"
                        value={executionProfileId}
                        onChange={(_, data) => setExecutionProfileId(data.value)}
                      />
                    </Field>
                    <Field label="ID запуска">
                      <Input
                        aria-label="Фильтр по ID запуска"
                        placeholder="UUID запуска"
                        value={executionRunId}
                        onChange={(_, data) => setExecutionRunId(data.value)}
                      />
                    </Field>
                    <Field label="Начало периода">
                      <Input
                        aria-label="Фильтр запусков от"
                        type="datetime-local"
                        value={executionFrom}
                        onChange={(_, data) => setExecutionFrom(data.value)}
                      />
                    </Field>
                    <Field label="Конец периода">
                      <Input
                        aria-label="Фильтр запусков до"
                        type="datetime-local"
                        value={executionTo}
                        onChange={(_, data) => setExecutionTo(data.value)}
                      />
                    </Field>
                    {(executionVersion || executionStatus || executionProfileId || executionRunId
                      || executionFrom || executionTo) && (
                      <Button
                        appearance="subtle"
                        icon={<ArrowUndo20Regular />}
                        onClick={() => {
                          setExecutionVersion('');
                          setExecutionStatus('');
                          setExecutionProfileId('');
                          setExecutionRunId('');
                          setExecutionFrom('');
                          setExecutionTo('');
                        }}
                      >
                        Сбросить фильтры
                      </Button>
                    )}
                  </div>
                </div>
                {executions.isLoading && !executions.data ? (
                  <AppPageState kind="loading" title="Загружаем запуски…" />
                ) : executions.isError && !executions.data ? (
                  <AppPageState
                    kind="error"
                    title="Не удалось загрузить историю запусков"
                    description={pushErrorText(
                      executions.error,
                      'Повторите запрос истории запусков.',
                    )}
                    actionLabel="Повторить"
                    onAction={() => { void executions.refetch(); }}
                  />
                ) : (executions.data?.pages.flatMap(page => page.items) ?? []).length === 0 ? (
                  <AppPageState
                    kind="empty"
                    title="Запусков пока нет"
                    description="После аудита эта проверка появится здесь с точной версией и ссылкой на run."
                  />
                ) : (
                  <>
                    <ul className={styles.executionList}>
                      {executions.data?.pages.flatMap(page => page.items).map(item => (
                        <li key={`${item.runId}-${item.evaluatorVersionId}`}>
                          <button
                            type="button"
                            className={styles.executionRow}
                            aria-expanded={selectedExecutionRunId === item.runId}
                            aria-controls={`push-evaluator-execution-${item.runId}`}
                            onClick={() => setSelectedExecutionRunId(current => (
                              current === item.runId ? '' : item.runId
                            ))}
                          >
                            <span className={styles.executionRowTitle}>
                              {selectedExecutionRunId === item.runId
                                ? <ChevronDown20Regular />
                                : <ChevronRight20Regular />}
                              <span>
                              <strong>{item.profileName} · v{item.profileVersion}</strong>
                              <small>
                                {new Intl.DateTimeFormat('ru-RU', {
                                  dateStyle: 'short', timeStyle: 'short',
                                }).format(new Date(item.startedAt))}
                                {' · '}проверка v{item.evaluatorVersion}
                              </small>
                              </span>
                            </span>
                            <span className={styles.executionBadges}>
                              <AppStatusBadge tone={item.outcomeState === 'NO_VIOLATIONS'
                                ? 'success'
                                : item.outcomeState === 'VIOLATIONS_FOUND'
                                  ? 'warning' : 'neutral'}>
                                {machineLabel(item.outcomeState)}
                              </AppStatusBadge>
                              <Text size={200}>{item.findingCount} нарушений</Text>
                            </span>
                          </button>
                          <Text size={200} className={styles.executionMeta}>
                            Запуск {item.runId} · {item.processedRows}/{item.totalRows} строк
                            {' · '}{item.latencyMillis} мс
                            {item.semanticAttemptCount > 0
                              ? ` · семантических попыток: ${item.semanticAttemptCount}`
                              : ''}
                            {item.sharedSemanticTrace
                              ? ' · общая semantic-трасса группы'
                              : ''}
                            {item.sourceState !== 'AVAILABLE'
                              ? ` · исходные данные: ${machineLabel(item.sourceState)}`
                              : ''}
                          </Text>
                          {selectedExecutionRunId === item.runId && (
                            <div
                              id={`push-evaluator-execution-${item.runId}`}
                              className={styles.executionDetail}
                            >
                              {executionDetail.isLoading ? (
                                <AppPageState
                                  kind="loading"
                                  title="Загружаем значения и результат…"
                                />
                              ) : executionDetail.isError ? (
                                <AppPageState
                                  kind="error"
                                  title="Не удалось загрузить подробности запуска"
                                  description={pushErrorText(
                                    executionDetail.error,
                                    'Повторите запрос подробностей запуска.',
                                  )}
                                  actionLabel="Повторить"
                                  onAction={() => { void executionDetail.refetch(); }}
                                />
                              ) : (
                                <>
                                  {(executionDetail.data?.rows ?? []).length === 0 ? (
                                    <Text size={200}>
                                      Для этого запуска построчные значения не сохранены.
                                    </Text>
                                  ) : executionDetail.data?.rows.map(row => (
                                    <article
                                      key={row.rowId}
                                      className={styles.executionRowDetail}
                                    >
                                      <div className={styles.executionRowDetailHeader}>
                                        <Text as="h4" weight="semibold">
                                          Строка {row.rowNumber}
                                        </Text>
                                        <AppStatusBadge tone={
                                          String(row.result.status) === 'COMPLETED'
                                            ? 'success' : 'neutral'
                                        }>
                                          {machineLabel(String(
                                            row.result.status ?? 'NOT_AVAILABLE',
                                          ))}
                                        </AppStatusBadge>
                                      </div>
                                      <div className={styles.executionValueColumns}>
                                        <ExecutionValues
                                          title="Использованные значения"
                                          values={row.inputValues}
                                        />
                                        <ExecutionValues
                                          title="Полученный результат"
                                          values={row.result}
                                        />
                                      </div>
                                      {row.findings.length > 0 && (
                                        <section className={styles.executionFindings}>
                                          <Text as="h4" weight="semibold">
                                            Найденные нарушения
                                          </Text>
                                          {row.findings.map(finding => (
                                            <div key={finding.findingId}>
                                              <AppStatusBadge tone="warning">
                                                {machineLabel(finding.severity)}
                                              </AppStatusBadge>
                                              <ExecutionValues
                                                title="Подтверждение"
                                                values={{
                                                  verificationStatus:
                                                    finding.verificationStatus,
                                                  evidence: finding.evidence,
                                                  details: finding.details,
                                                }}
                                              />
                                            </div>
                                          ))}
                                        </section>
                                      )}
                                    </article>
                                  ))}
                                  <Button
                                    appearance="subtle"
                                    icon={<Open20Regular />}
                                    onClick={() => navigate(item.runHref)}
                                  >
                                    Открыть весь аудит
                                  </Button>
                                </>
                              )}
                            </div>
                          )}
                        </li>
                      ))}
                    </ul>
                    {executions.hasNextPage && (
                      <Button
                        appearance="secondary"
                        disabled={executions.isFetchingNextPage}
                        onClick={() => { void executions.fetchNextPage(); }}
                      >
                        {executions.isFetchingNextPage
                          ? 'Загружаем…' : 'Показать ещё'}
                      </Button>
                    )}
                  </>
                )}
            </section>
          </div>
        ) : selectedTemplate ? (
          <div className={styles.drawerContent}>
            <section className={styles.drawerLead}>
              <Text as="p">{selectedTemplate.description}</Text>
            </section>
            <div
              className={styles.drawerSectionNavigationRow}
              data-push-evaluator-navigation-row="true"
            >
              <nav
                className={styles.drawerSectionNavigation}
                aria-label="Разделы проверки"
              >
                <ToggleGroup
                  options={drawerSectionOptions}
                  activeOption={drawerTab}
                  onChange={scrollToDrawerSection}
                  persistState={false}
                  semanticRole="tablist"
                  ariaLabel="Разделы проверки"
                  className={styles.drawerSectionToggleGroup}
                />
              </nav>
            </div>
            {templateEditorSection}
          </div>
        ) : templateCatalog.isLoading ? (
          <AppPageState kind="loading" title="Загружаем шаблон проверки…" />
        ) : (
          <AppPageState
            kind="error"
            title="Проверка недоступна"
            description="Код отсутствует и в проекте, и в глобальном каталоге шаблонов."
          />
        )}
      </AppDetailsDrawer>

      <AppDialog
        open={definitionDialog !== null}
        onOpenChange={(open) => {
          if (!open && !definitionBusy) setDefinitionDialog(null);
        }}
        title={definitionDialogTitle}
        ariaLabel={definitionDialogTitle}
        width={620}
        actions={(
          <>
            <Button
              appearance="secondary"
              disabled={definitionBusy}
              onClick={() => setDefinitionDialog(null)}
            >
              Отмена
            </Button>
            <Button
              appearance="primary"
              className={definitionDialog === 'delete'
                ? styles.destructivePrimaryButton
                : undefined}
              disabled={definitionBusy
                || (definitionDialog === 'create' && (
                  !definitionCode.trim()
                  || !definitionFamilyCode.trim()
                  || !definitionLabel.trim()
                  || !definitionDescription.trim()
                ))
                || ((definitionDialog === 'archive' || definitionDialog === 'delete')
                  && !definitionReason.trim())}
              onClick={() => { void submitDefinitionDialog(); }}
            >
              {definitionBusy ? 'Сохраняем…' : definitionSubmitLabel}
            </Button>
          </>
        )}
      >
        <div className={styles.definitionForm}>
          {definitionDialog === 'create' && (
            <>
              <Text as="p">
                Создайте черновик, затем явно задайте prompt и параметры модели
                в первой версии. Скрытый системный шаблон не используется.
              </Text>
              <Field
                label="Код проверки"
                hint="Используйте уникальный код, например CUSTOM_BRAND_PROMISE; после создания код не меняется."
                required
              >
                <Input
                  value={definitionCode}
                  onChange={(_, data) => setDefinitionCode(data.value.toUpperCase())}
                  placeholder="CUSTOM_BRAND_PROMISE"
                  disabled={definitionBusy}
                />
              </Field>
              <Field
                label="Категория проверки"
                hint="Категория является данными каталога и не включает специальную логику на бэке."
                required
              >
                <Input
                  value={definitionFamilyCode}
                  onChange={(_, data) => setDefinitionFamilyCode(data.value.toUpperCase())}
                  placeholder="CONTENT_QUALITY"
                  disabled={definitionBusy}
                />
              </Field>
            </>
          )}

          {definitionDialog === 'create' && (
            <>
              <Field label="Название" required>
                <Input
                  value={definitionLabel}
                  onChange={(_, data) => setDefinitionLabel(data.value)}
                  disabled={definitionBusy}
                />
              </Field>
              <Field label="Описание" required>
                <Textarea
                  value={definitionDescription}
                  onChange={(_, data) => setDefinitionDescription(data.value)}
                  resize="vertical"
                  disabled={definitionBusy}
                />
              </Field>
            </>
          )}

          {definitionDialog === 'archive' && (
            <Text as="p">
              Архивная проверка исчезнет из списка доступных для новых профилей.
              Существующие и исторические результаты сохранятся; проверку можно
              будет восстановить.
            </Text>
          )}

          {definitionDialog === 'delete' && selectedDefinition && (
            <>
              <Text as="p">
                Удаление необратимо и доступно только для неиспользованного
                проектного черновика без prompt-версий и истории запусков.
              </Text>
              <dl className={styles.deletionBlockers}>
                <div><dt>Активные черновики профилей</dt><dd>{selectedDefinition.deletionBlockers.activeDraftCount}</dd></div>
                <div><dt>Опубликованные профили</dt><dd>{selectedDefinition.deletionBlockers.publishedProfileCount}</dd></div>
                <div><dt>Исторические версии</dt><dd>{selectedDefinition.deletionBlockers.historicalPublishedProfileCount}</dd></div>
              </dl>
            </>
          )}

          {(definitionDialog === 'archive' || definitionDialog === 'delete') && (
            <Field
              label="Причина"
              hint="Причина сохраняется в журнале изменений."
              required
            >
              <Textarea
                value={definitionReason}
                onChange={(_, data) => setDefinitionReason(data.value)}
                resize="vertical"
                disabled={definitionBusy}
              />
            </Field>
          )}

          {definitionError && (
            <div className={styles.definitionError} role="alert">
              <Text>{definitionError}</Text>
            </div>
          )}
        </div>
      </AppDialog>
    </PushQualitySectionShell>
  );
};
