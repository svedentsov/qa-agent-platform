import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  PushTextarea,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import {
  ArrowLeft,
  ExternalLink,
  Maximize2,
  Minimize2,
  Pencil,
  Plus,
  RefreshCw,
  Trash2,
} from 'lucide-react';
import {
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  DATE_TIME_COLUMN_WIDTH,
  DateCell,
  orderTableData,
  TableCellValue,
  TitleCell,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import {
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { DetailsDrawer, DetailsDrawerActionBar } from '../../components';
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '../../components/confirmation/confirmAction';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  listPushEvaluationProfiles,
  listPushEvaluationProjects,
} from './api';
import { PushAsyncState } from './PushAsyncState';
import { PushDataTable } from './PushDataTable';
import { PushGoldenPipelineRunControl } from './PushGoldenPipelineRunControl';
import { PushLlmExchangeViewer } from './PushLlmExchangeViewer';
import {
  PreparationCallDetail,
  PushDatasetPreparationHistory,
  preparationRoleLabel,
  preparationStageLabel,
} from './PushDatasetPreparationHistory';
import {
  GoldenDatasetLifecyclePanel,
  type ReleaseActionCapabilities,
} from './PushGoldenDatasetLifecyclePanel';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import {
  getPushGoldenDatasetOrNull,
  getCurrentPushGoldenPipelineRunOrNull,
  listCurrentPushGoldenDatasets,
  listPushGoldenPipelineRunHistory,
  type PushQualityGoldenPipelineRunV1,
} from './pushGoldenProgramApi';
import {
  pushDatasetSubjectAdapterRegistry,
  type PushDatasetSubjectAdapter,
  type PushDatasetSubjectSchema,
} from './pushDatasetSubjectAdapterRegistry';
import type {
  PushQualityGoldenDatasetProgressV1,
  PushQualityGoldenDatasetV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushGoldenInference } from './pushGoldenInferenceApi';
import { getPushEvaluatorQualityRuntimeCapabilities } from './pushEvaluatorQualityHttpClient';
import {
  createPushDatasetItemMvp,
  createPushDatasetMvp,
  createPushDatasetTestRevision,
  createPushDatasetIndependentControlIsolationReceipt,
  attestPushDatasetRevisionClean,
  adjudicatePushDatasetItemMvp,
  deletePushDatasetItemMvp,
  deletePushDatasetMvp,
  getPushGoldenWorkingRevisionGate,
  getPushDatasetMvp,
  getPushDatasetTestRunItemEvaluatorExchange,
  isTemporalV3DatasetTestRevision,
  labelPushDatasetItemMvp,
  launchPushDatasetExactSingleEvaluatorRun,
  launchPushDatasetIndependentControlExactSingleEvaluatorRun,
  launchPushGoldenWorkingEvaluation,
  launchPushDatasetTestRun,
  listPushDatasetTestRevisions,
  listPushDatasetTestRunItems,
  listPushDatasetTestRuns,
  listPushDatasetsMvp,
  pushDatasetErrorCode,
  pushDatasetRunPollInterval,
  reviewPushDatasetItemMvp,
  retryPushDatasetTestRun,
  updatePushDatasetItemMvp,
  updatePushDatasetMvp,
  type PushDataset,
  type PushDatasetCatalog,
  type PushDatasetCatalogPurpose,
  type CreatePushDatasetInput,
  type PushDatasetDecision,
  type PushDatasetEvaluatorExpectation,
  type PushDatasetGoldenMetadata,
  type PushDatasetItem,
  type PushDatasetReviewDecision,
  type PushDatasetIndependentControlIsolationReceipt,
  type PushDatasetPurpose,
  type PushDatasetRunTarget,
  type PushDatasetSummary,
  type PushDatasetTestRun,
  type PushDatasetTestRunItem,
  type PushDatasetVerdict,
} from './pushDatasetMvpStore';
import { getPushEvaluatorProfileV1Publication } from './pushEvaluatorProfileV1Api';
import type {
  PushEvaluatorProfileV1EvaluatorBinding,
} from './pushEvaluatorProfileV1ApiContract.generated';
import {
  getGlobalPushEvaluator,
} from './pushGlobalEvaluatorApi';
import {
  matchPushDatasetRoute,
  pushDatasetCatalogHref,
  pushDatasetHref,
  pushDatasetItemHref,
} from './pushDatasetRoute';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import { PUSH_QUALITY_INPUT_COLUMN_WIDTHS } from './pushQualityInputColumnPresentation';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import evidenceStyles from './PushQualityInvestigation.module.css';
import styles from './PushDatasetsPage.module.css';

const PURPOSE_LABELS: Record<PushDatasetCatalogPurpose, string> = {
  REGRESSION: 'Регрессия',
  CALIBRATION: 'Калибровка',
  HELD_OUT: 'Контрольная выборка',
  PRODUCTION_MONITORING: 'Мониторинг продакшена',
  SCREENING: 'Скрининг',
};

const CREATABLE_PURPOSES: readonly PushDatasetPurpose[] = [
  'REGRESSION',
  'CALIBRATION',
  'HELD_OUT',
];

const isCreatablePurpose = (
  purpose: PushDatasetCatalogPurpose | undefined,
): purpose is PushDatasetPurpose => (
  purpose !== undefined
  && CREATABLE_PURPOSES.includes(purpose as PushDatasetPurpose)
);

const DEFAULT_DATASET_SORT_STATE: SortState = {
  field: 'name',
  desc: false,
};
const DEFAULT_DATASET_ITEM_SORT_STATE: SortState = {
  field: 'push',
  desc: false,
};

const VERDICT_LABELS: Record<PushDatasetVerdict, string> = {
  PASS: 'Пропустить',
  WARN: 'Предупредить',
  REVIEW: 'На проверку',
  BLOCK: 'Заблокировать',
};

const VERDICT_TONES: Record<PushDatasetVerdict, PushStatusTone> = {
  PASS: 'success',
  WARN: 'warning',
  REVIEW: 'warning',
  BLOCK: 'danger',
};

const decisionLabel = (decision: PushDatasetDecision): string => (
  decision === 'ABSTAIN'
    ? 'Воздержаться (ABSTAIN)'
    : `${VERDICT_LABELS[decision]} (${decision})`
);

const isEditableVerdict = (
  decision: PushDatasetDecision | null,
): decision is PushDatasetVerdict => decision !== null && decision !== 'ABSTAIN';

const verdictTone = (decision: PushDatasetDecision | null): PushStatusTone => (
  decision === null || decision === 'ABSTAIN' ? 'neutral' : VERDICT_TONES[decision]
);

const scoreRangeLabel = (minimum: number | null, maximum: number | null): string => {
  if (minimum == null && maximum == null) return 'Не проверяется';
  if (minimum != null && maximum != null) {
    return minimum === maximum ? String(minimum) : `${minimum}–${maximum}`;
  }
  return minimum != null ? `Не ниже ${minimum}` : `Не выше ${maximum}`;
};

const LABEL_STATUS_LABELS: Record<PushDatasetItem['labelStatus'], string> = {
  UNLABELED: 'Без разметки',
  LABELED: 'Размечен',
  REVIEWED: 'Проверен',
  ADJUDICATED: 'Согласован',
};

const RUN_STATUS_LABELS: Record<PushDatasetTestRun['status'], string> = {
  PREPARING: 'Подготовка',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершён',
  PARTIAL: 'Частично',
  FAILED: 'Ошибка',
};

const RUN_STATUS_TONES: Record<PushDatasetTestRun['status'], PushStatusTone> = {
  PREPARING: 'informative',
  RUNNING: 'informative',
  COMPLETED: 'success',
  PARTIAL: 'warning',
  FAILED: 'danger',
};

const REVIEW_DECISION_LABELS: Record<PushDatasetReviewDecision, string> = {
  APPROVE: 'Подтвердить',
  RETURN: 'Вернуть на разметку',
  CONFLICT: 'Зафиксировать разногласие',
};

const RUN_TARGET_LABELS: Record<PushDatasetRunTarget, string> = {
  PROFILE: 'Профиль оценки',
  EVALUATOR_VERSION: 'Конкретная проверка',
};

const RUN_TARGET_TONES: Record<PushDatasetRunTarget, PushStatusTone> = {
  PROFILE: 'brand',
  EVALUATOR_VERSION: 'informative',
};

const DATASET_FIELD_LIMITS = {
  name: 160,
  description: 2_000,
} as const;

const EVALUATOR_CODE_PATTERN = /^[A-Z][A-Z0-9_]{1,119}$/;

type EvaluatorExpectationDraft = {
  code: string;
  decision: PushDatasetVerdict;
  minimumScore: string;
  maximumScore: string;
  findingCodes: string;
};

const expectationDraft = (
  expectation?: PushDatasetEvaluatorExpectation,
  boundEvaluatorCode = '',
): EvaluatorExpectationDraft => ({
  code: expectation?.code ?? boundEvaluatorCode,
  decision: expectation?.decision === 'ABSTAIN'
    ? 'REVIEW'
    : expectation?.decision ?? 'PASS',
  minimumScore: expectation?.minimumScore == null
    ? ''
    : String(expectation.minimumScore),
  maximumScore: expectation?.maximumScore == null
    ? ''
    : String(expectation.maximumScore),
  findingCodes: expectation?.findingCodes.join(', ') ?? '',
});

const parseOptionalScore = (value: string): number | null => (
  value.trim() === '' ? null : Number(value.trim().replace(',', '.'))
);

const scoreInputError = (value: string): string => {
  if (value.trim() === '') return '';
  const score = parseOptionalScore(value);
  return score == null || !Number.isFinite(score) || score < 0 || score > 1
    ? 'Введите число от 0 до 1 или оставьте поле пустым.'
    : '';
};

const expectationCodeError = (
  drafts: readonly EvaluatorExpectationDraft[],
  index: number,
): string => {
  const code = drafts[index]?.code.trim().toUpperCase() ?? '';
  if (!EVALUATOR_CODE_PATTERN.test(code)) {
    return 'Укажите код проверки заглавными буквами, цифрами и подчёркиваниями.';
  }
  const duplicates = drafts.filter(draft => (
    draft.code.trim().toUpperCase() === code
  )).length;
  return duplicates > 1 ? 'Этот код проверки уже добавлен.' : '';
};

const expectationScoreRangeError = (
  draft: EvaluatorExpectationDraft,
): string => {
  const minimumError = scoreInputError(draft.minimumScore);
  const maximumError = scoreInputError(draft.maximumScore);
  if (minimumError || maximumError) return maximumError || minimumError;
  const minimum = parseOptionalScore(draft.minimumScore);
  const maximum = parseOptionalScore(draft.maximumScore);
  return minimum != null && maximum != null && minimum > maximum
    ? 'Минимальная оценка не может быть выше максимальной.'
    : '';
};

const normalizeFindingCodes = (value: string): string[] => (
  [...new Set(value
    .split(/[,\n]/u)
    .map(code => code.trim())
    .filter(Boolean))]
);

const normalizeExpectations = (
  drafts: readonly EvaluatorExpectationDraft[],
  boundEvaluatorCode = '',
): PushDatasetEvaluatorExpectation[] => drafts.slice(0, 1).map(draft => ({
  code: (boundEvaluatorCode || draft.code).trim().toUpperCase(),
  decision: draft.decision,
  minimumScore: parseOptionalScore(draft.minimumScore),
  maximumScore: parseOptionalScore(draft.maximumScore),
  findingCodes: normalizeFindingCodes(draft.findingCodes),
}));

type DatasetWorkspaceTab = 'overview' | 'items' | 'runs' | 'calls' | 'lifecycle';

const DATASET_WORKSPACE_TABS: ReadonlyArray<{
  id: DatasetWorkspaceTab;
  label: string;
  goldenOnly?: boolean;
}> = [
  { id: 'overview', label: 'Обзор' },
  { id: 'items', label: 'Значения' },
  { id: 'runs', label: 'Запуск' },
  { id: 'calls', label: 'История вызовов' },
  { id: 'lifecycle', label: 'Жизненный цикл', goldenOnly: true },
];

const isDatasetWorkspaceTab = (value: string | null): value is DatasetWorkspaceTab => (
  DATASET_WORKSPACE_TABS.some(tab => tab.id === value)
);

const datasetSectionFromHash = (): DatasetWorkspaceTab => {
  const value = window.location.hash.replace(/^#push-dataset-section-/, '');
  return isDatasetWorkspaceTab(value) ? value : 'overview';
};

const CREATE_ERROR_MESSAGES: Record<string, string> = {
  PUSH_DATASET_NAME_INVALID: 'Укажите название датасета длиной от 1 до 160 символов.',
  PUSH_DATASET_DESCRIPTION_INVALID: 'Описание датасета не должно превышать 2000 символов.',
  PUSH_DATASET_PURPOSE_REQUIRED: 'Выберите назначение датасета.',
  PUSH_DATASET_ITEM_NAME_INVALID: 'Тестовый заголовок должен содержать от 1 до 32 768 символов.',
  PUSH_DATASET_INPUT_REQUIRED: 'Заполните данные push-сообщения.',
  PUSH_DATASET_TITLE_INVALID: 'Тестовый заголовок должен содержать от 1 до 32 768 символов.',
  PUSH_DATASET_BODY_INVALID: 'Тестовый текст должен содержать от 1 до 32 768 символов.',
  PUSH_DATASET_INSIGHT_TITLE_INVALID: 'Название инсайта не должно превышать 32 768 символов.',
  PUSH_DATASET_INSIGHT_DESCRIPTION_INVALID: 'Описание инсайта не должно превышать 32 768 символов.',
  PUSH_DATASET_INSIGHT_PAIR_REQUIRED: 'Заполните название и описание инсайта вместе.',
  PUSH_DATASET_EVALUATOR_CODE_INVALID: 'Проверьте код ожидаемой проверки.',
  PUSH_DATASET_EXPECTATION_INVALID: 'Для ожидаемой проверки выберите итоговое решение.',
  PUSH_DATASET_EXPECTATION_CARDINALITY_INVALID: 'У одного значения датасета может быть только одна проверка.',
  PUSH_DATASET_EXPECTED_SCORE_INVALID: 'Ожидаемая оценка должна быть от 0 до 1, минимум не выше максимума.',
  PUSH_DATASET_EXACT_ORACLE_EXPECTATION_MISSING: 'Для выбранной проверки не задан ожидаемый результат у всех примеров.',
  PUSH_DATASET_HELD_OUT_TARGET_REQUIRED: 'Для контрольной выборки выберите опубликованную проверку и её точную версию.',
  PUSH_DATASET_HELD_OUT_TARGET_UNKNOWN: 'У этой ревизии нет подтверждённой привязки к проверке. Обновите набор; добавление заблокировано.',
  PUSH_DATASET_HELD_OUT_ORACLE_TARGET_REQUIRED: 'Для контрольной выборки задайте ожидаемый результат выбранной проверки.',
  PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH: 'Ожидаемый результат должен относиться к точной проверке, закреплённой за контрольной выборкой.',
  PUSH_DATASET_NON_GOLDEN_TARGET_FORBIDDEN: 'Для этого назначения нельзя задавать привязку к контрольной проверке.',
  PUSH_DATASET_INITIAL_LABEL_STATUS_INVALID: 'При добавлении выберите «Без разметки» или «Размечен».',
};

const requestErrorMessage = (
  error: unknown,
  fallback: string,
): string => {
  if (!(error instanceof Error)) return fallback;

  const knownCode = Object.keys(CREATE_ERROR_MESSAGES)
    .find(code => error.message.includes(code));
  if (knownCode) return CREATE_ERROR_MESSAGES[knownCode];
  // The API supplies status separately from its human-readable detail. A
  // numeric substring in that detail is neither an HTTP contract nor authority.
  const status = 'status' in error && typeof error.status === 'number'
    ? error.status : null;
  if (status === 401 || status === 403) {
    return 'Недостаточно прав для изменения датасета. Обновите сессию или обратитесь к администратору.';
  }
  if (status === 409 || status === 412) {
    return 'Датасет изменился в другой сессии. Обновите страницу и повторите действие.';
  }
  if (status === 429) {
    return 'Слишком много запросов. Подождите немного и повторите действие.';
  }
  if (/Failed to fetch|NetworkError|Load failed/i.test(error.message)) {
    return 'Не удалось связаться с сервером. Проверьте подключение и повторите действие.';
  }
  if (status !== null && status >= 500 && status <= 599) {
    return 'Сервис датасетов временно недоступен. Повторите действие позже.';
  }

  return fallback;
};

const revisionFreezeErrorMessage = (error: unknown): string => {
  const code = pushDatasetErrorCode(error);
  if (code === 'PUSH_DATASET_REVISION_CONFLICT') {
    return 'Текущая ревизия уже изменилась или перестала быть последней. Обновите страницу и повторите фиксацию.';
  }
  const status = error && typeof error === 'object' && 'status' in error
    && typeof error.status === 'number' ? error.status : null;
  if (status === 409 || status === 412 || status === 422) {
    return 'Сервер не подтвердил готовность и актуальность текущей ревизии. Проверьте ready manifest, обновите страницу и повторите фиксацию.';
  }
  return requestErrorMessage(
    error,
    'Не удалось зафиксировать текущую ревизию. Сервер не подтвердил её готовность.',
  );
};

const independentControlErrorMessage = (error: unknown): string => {
  const code = pushDatasetErrorCode(error);
  if (code === 'PUSH_DATASET_INDEPENDENT_CONTROL_ISOLATION_REQUIRED') {
    return 'Сервер не подтвердил изоляцию для выбранной ревизии и версии проверки. Независимый контроль не запущен.';
  }
  if (code === 'PUSH_DATASET_INDEPENDENT_CONTROL_REVISION_NOT_READY') {
    return 'Сервер не допустил ревизию к независимому контролю. Требуются назначение HELD_OUT, статус CLEAN и не менее 120 примеров.';
  }
  const status = error && typeof error === 'object' && 'status' in error
    && typeof error.status === 'number' ? error.status : null;
  if (status === 409 || status === 422) {
    return 'Сервер не подтвердил допуск к независимому контролю. Проверьте, что ревизия HELD_OUT и CLEAN, в ней не менее 120 примеров и есть подтверждение изоляции.';
  }
  return requestErrorMessage(
    error,
    'Не удалось начать независимый контроль. Допуск проверяется сервером при запуске.',
  );
};

const independentControlReceiptErrorMessage = (error: unknown): string => {
  const code = pushDatasetErrorCode(error);
  if (code === 'PUSH_DATASET_CONTROL_ISOLATION_BINDING_MISMATCH'
    || code === 'PUSH_DATASET_CONTROL_ISOLATION_PUBLICATION_INVALID') {
    return 'Выбранная публикация не содержит точную проверку и версию, закреплённые в ready manifest.';
  }
  if (code === 'PUSH_DATASET_CONTROL_ISOLATION_REVIEW_COUNT_INVALID'
    || code === 'PUSH_DATASET_CONTROL_ISOLATION_REVIEW_LINEAGE_INVALID') {
    return 'Сервер не подтвердил полный набор финально размеченных и проверенных примеров с независимыми ролями.';
  }
  if (code === 'PUSH_DATASET_CONTROL_ISOLATION_LINEAGE_INVALID') {
    return 'Сервер не подтвердил HELD_OUT/CLEAN lineage выбранной frozen-ревизии и ready manifest.';
  }
  if (code === 'PUSH_DATASET_CONTROL_ISOLATION_AUDIT_UNAVAILABLE'
    || code === 'PUSH_DATASET_CONTROL_ISOLATION_INPUT_UNAVAILABLE'
    || code === 'PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_INVALID'
    || code === 'PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_SCHEMA_INVALID') {
    return 'Сервер не смог завершить независимый аудит; receipt не создан.';
  }
  const status = error && typeof error === 'object' && 'status' in error
    && typeof error.status === 'number' ? error.status : null;
  if (status === 401) {
    return 'Сессия истекла. Войдите снова и повторите создание receipt.';
  }
  if (status === 403) {
    return 'Недостаточно прав: нужны доступ к проекту и право согласования качества, чтобы создать receipt.';
  }
  if (status === 404) {
    return 'Выбранная frozen-ревизия или публикация не найдена в проекте. Обновите данные и повторите действие.';
  }
  if (status === 409) {
    return 'Сервер не подтвердил независимость выбранной ревизии, публикации и проверок. Receipt не создан.';
  }
  if (status === 422) {
    return 'Сервер отказал в выдаче receipt по результатам проверки допуска. Исправьте состояние набора и повторите действие.';
  }
  if (status === 400) {
    return 'Сервер отклонил запрос receipt. Обновите страницу и повторите действие.';
  }
  return requestErrorMessage(
    error,
    'Не удалось создать подтверждение изоляции. Независимый контроль не запущен.',
  );
};

const contaminationAttestationErrorMessage = (error: unknown): string => {
  const code = pushDatasetErrorCode(error);
  if (code === 'PUSH_DATASET_CONTAMINATION_REQUIRES_HELD_OUT') {
    return 'Сервер принимает это подтверждение только для HELD_OUT-ревизии.';
  }
  if (code === 'PUSH_DATASET_CONTAMINATION_RATIONALE_INVALID') {
    return 'Введите основание длиной от 1 до 2000 символов.';
  }
  const status = error && typeof error === 'object' && 'status' in error
    && typeof error.status === 'number' ? error.status : null;
  if (status === 401) {
    return 'Сессия истекла. Войдите снова и повторите подтверждение.';
  }
  if (status === 403) {
    return 'Недостаточно прав: нужны права управления политикой и подтверждения evaluator.';
  }
  if (status === 409) {
    return 'Состояние ревизии изменилось. Обновите данные и повторите действие.';
  }
  if (status === 422) {
    return 'Сервер не подтвердил выбранную HELD_OUT-ревизию.';
  }
  return requestErrorMessage(
    error,
    'Не удалось сохранить ручное подтверждение CLEAN. Статус ревизии не изменён.',
  );
};

const createErrorMessage = (error: unknown): string => (
  error == null
    ? ''
    : requestErrorMessage(
      error,
      'Не удалось сохранить изменения. Проверьте данные и повторите действие.',
    )
);

const isDatasetRevisionConflict = (error: unknown): boolean => {
  const status = error && typeof error === 'object'
    && 'status' in error && typeof error.status === 'number'
    ? error.status
    : null;
  return status === 409 || status === 412
    || pushDatasetErrorCode(error) === 'PUSH_DATASET_REVISION_CONFLICT'
    || pushDatasetErrorCode(error) === 'PUSH_DATASET_ITEM_REVISION_CONFLICT';
};

const DatasetConflictRecovery = ({
  onReload,
}: {
  onReload: () => void | Promise<unknown>;
}) => (
  <PushFeedbackBanner intent="warning" title="Получите актуальную ревизию">
    <PushFeedbackBody>
      <span>
        Введённые значения останутся в форме. Загрузите актуальную ревизию,
        затем проверьте различия и повторите сохранение.
      </span>
      <PushButton
        size="small"
        icon={<RefreshCw size={16} aria-hidden="true" />}
        onClick={() => void onReload()}
      >
        Загрузить актуальную ревизию
      </PushButton>
    </PushFeedbackBody>
  </PushFeedbackBanner>
);

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  timeZone: 'Europe/Moscow',
  timeZoneName: 'short',
}).format(new Date(value));

const formatPercent = (value: number): string => new Intl.NumberFormat('ru-RU', {
  style: 'percent',
  maximumFractionDigits: 1,
}).format(value);

const formatRuCount = (
  count: number,
  one: string,
  few: string,
  many: string,
): string => {
  const lastTwoDigits = Math.abs(count) % 100;
  const lastDigit = lastTwoDigits % 10;
  const form = lastTwoDigits >= 11 && lastTwoDigits <= 14
    ? many
    : lastDigit === 1
      ? one
      : lastDigit >= 2 && lastDigit <= 4
        ? few
        : many;
  return `${count} ${form}`;
};

const labeledCount = (dataset: PushDatasetSummary): number => dataset.labeledItemCount;

const GOLDEN_STATUS_LABELS: Record<string, string> = {
  DRAFT: 'Черновик',
  REGISTRY_FROZEN: 'Состав зафиксирован',
  CORPUS_IMPORTED: 'Источник загружен',
  CORPUS_FROZEN: 'Источник зафиксирован',
  LABELING: 'Идёт разметка',
  ADJUDICATING: 'Идёт согласование',
  READY_TO_PUBLISH: 'Готов к публикации',
  INSUFFICIENT_EVIDENCE: 'Недостаточно данных',
  BLOCKED: 'Заблокирован',
  PUBLISHED: 'Опубликован',
  CANCELLED: 'Остановлен',
  SUPERSEDED: 'Заменён',
};

type GoldenPipelineStage = PushQualityGoldenDatasetProgressV1['stage']
  | PushQualityGoldenPipelineRunV1['stage'];
type GoldenPipelineStatus = PushQualityGoldenDatasetProgressV1['runStatus']
  | PushQualityGoldenPipelineRunV1['status'];

const GOLDEN_PIPELINE_STAGE_LABELS: Record<GoldenPipelineStage, string> = {
  NOT_STARTED: 'Прогон не запускался',
  UNKNOWN: 'Определение этапа',
  REGISTRY: 'Подготовка состава',
  AUTHORITY: 'Закрепление полномочий',
  REFERENCES: 'Фиксация источников истины',
  SOURCE: 'Подготовка исходных значений',
  IMPORT: 'Импорт значений',
  CORPUS: 'Подготовка корпуса',
  ANNOTATION: 'Машинная разметка',
  READINESS: 'Проверка готовности',
  MATERIALIZE: 'Создание ревизий',
  CONTROL: 'Независимый контроль',
  DECISION: 'Решения о публикации',
  MANIFEST: 'Итоговый манифест',
  COMPLETE: 'Завершено',
};

const GOLDEN_PIPELINE_STATUS_LABELS: Record<GoldenPipelineStatus, string> = {
  NOT_STARTED: 'Не запускалось',
  RUNNING: 'Выполняется',
  CANCELLED: 'Остановлено',
  COMPLETED: 'Завершено',
  COMPLETED_WITH_REJECTIONS: 'Завершено с отклонениями',
  FAILED: 'Завершено с ошибкой',
};

const GOLDEN_PIPELINE_DATASET_STATUS_LABELS: Record<
  PushQualityGoldenPipelineRunV1['datasets'][number]['status'],
  string
> = {
  PENDING: 'Ожидает',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершён',
  BLOCKED: 'Остановлен',
  FAILED: 'Ошибка',
};

const goldenPipelinePollInterval = (
  progress?: PushQualityGoldenDatasetProgressV1 | null,
): 3_000 | false => progress?.runStatus === 'RUNNING' ? 3_000 : false;

const GoldenPipelineProgress = ({
  progress,
  durableRun,
  history = [],
  datasetId,
  compact = false,
}: {
  progress?: PushQualityGoldenDatasetProgressV1 | null;
  durableRun?: PushQualityGoldenPipelineRunV1 | null;
  history?: PushQualityGoldenPipelineRunV1[];
  datasetId?: string;
  compact?: boolean;
}) => {
  if (!progress && !durableRun) return null;
  const stage: GoldenPipelineStage = durableRun?.stage
    ?? progress?.stage ?? 'UNKNOWN';
  const status: GoldenPipelineStatus = durableRun?.status
    ?? progress?.runStatus ?? 'NOT_STARTED';
  const updatedAt = durableRun?.heartbeatAt
    ?? progress?.updatedAt ?? new Date(0).toISOString();
  const staleAfterSeconds = progress?.staleAfterSeconds ?? 900;
  const running = status === 'RUNNING';
  const stale = running && (durableRun
    ? Date.now() - Date.parse(updatedAt) > staleAfterSeconds * 1_000
    : !progress?.activityFresh);
  const completed = Math.max(
    0, durableRun?.completedCount ?? progress?.stageCompleted ?? 0,
  );
  const required = Math.max(
    0, durableRun?.requiredCount ?? progress?.stageRequired ?? 0,
  );
  const meterValue = required > 0 ? Math.min(completed, required) : 0;
  const statusTone: PushStatusTone = stale
    ? 'warning'
    : status === 'COMPLETED'
      ? 'success'
      : status === 'COMPLETED_WITH_REJECTIONS'
        ? 'warning'
        : status === 'FAILED'
          ? 'danger'
          : status === 'CANCELLED'
          ? 'neutral'
          : 'informative';
  const number = (value: number) => value.toLocaleString('ru-RU');
  const datasetProgress = datasetId
    ? durableRun?.datasets.find(value => value.goldenDatasetId === datasetId)
    : undefined;
  const total = progress?.total ?? durableRun?.datasets.length ?? 0;
  const sourceCount = Math.max(
    durableRun?.sourceItemCount ?? 0,
    progress?.sourceItemCount ?? 0,
  );
  const sourceRequired = progress?.requiredSourceItemCount ?? sourceCount;
  const elapsedUntil = status === 'RUNNING'
    ? Date.now()
    : Date.parse(durableRun?.completedAt ?? updatedAt);
  const elapsedSeconds = Math.max(0, Math.floor(
    (elapsedUntil - Date.parse(durableRun?.startedAt
      ?? progress?.startedAt ?? updatedAt)) / 1_000,
  ));
  const elapsedLabel = elapsedSeconds < 3_600
    ? `${Math.floor(elapsedSeconds / 60)} мин`
    : `${Math.floor(elapsedSeconds / 3_600)} ч ${Math.floor((elapsedSeconds % 3_600) / 60)} мин`;
  const previousRuns = history.filter(run => run.id !== durableRun?.id);

  return (
    <section
      className={`${styles.goldenPipelineProgress} ${
        compact ? styles.goldenPipelineProgressCompact : ''
      }`}
      aria-label="Прогресс подготовки Golden-наборов"
      aria-live={running ? 'polite' : undefined}
      data-golden-pipeline-stage={stage}
      data-golden-pipeline-status={status}
      data-golden-pipeline-run-id={durableRun?.id}
    >
      <div className={styles.goldenPipelineHeading}>
        <div>
          <span className={styles.goldenPipelineEyebrow}>Golden-наборы проекта</span>
          <strong>{GOLDEN_PIPELINE_STAGE_LABELS[stage]}</strong>
        </div>
        <PushStatusBadge tone={statusTone}>
          {stale ? 'Нет свежей активности' : GOLDEN_PIPELINE_STATUS_LABELS[status]}
        </PushStatusBadge>
      </div>
      <div className={styles.goldenPipelineStage}>
        <div className={styles.goldenPipelineStageCopy}>
          <span>Прогресс текущего этапа</span>
          <strong>{required > 0
            ? `${number(completed)} из ${number(required)}`
            : 'Ожидает данных'}</strong>
        </div>
        <progress
          className={styles.goldenPipelineMeter}
          value={meterValue}
          max={required || 1}
          aria-label={`Этап «${GOLDEN_PIPELINE_STAGE_LABELS[stage]}»: ${number(completed)} из ${number(required)}`}
        />
      </div>
      <dl className={styles.goldenPipelineFacts}>
        <div>
          <dt>Наборы</dt>
          <dd>{number(total)}</dd>
        </div>
        <div>
          <dt>Значения в БД</dt>
          <dd>{number(sourceCount)} / {number(sourceRequired)}</dd>
        </div>
        <div>
          <dt>Голоса</dt>
          <dd>{number(progress?.reviewVoteCount ?? 0)}</dd>
        </div>
        <div>
          <dt>Эталоны</dt>
          <dd>{number(progress?.oracleCount ?? 0)} / {number(progress?.annotationUnitCount ?? 0)}</dd>
        </div>
        <div>
          <dt>Готовы</dt>
          <dd>{number((progress?.ready ?? 0) + (progress?.published ?? 0))} / {number(total)}</dd>
        </div>
        <div>
          <dt>Отклонены</dt>
          <dd>{number(progress?.blocked ?? 0)}</dd>
        </div>
        {durableRun && <div>
          <dt>Пакеты</dt>
          <dd>{number(durableRun.packetCount)}</dd>
        </div>}
      </dl>
      <div className={styles.goldenPipelineMeta}>
        {(durableRun?.currentEvaluatorCode ?? progress?.currentEvaluatorCode) && (
          <span>Текущая проверка: <code>{durableRun?.currentEvaluatorCode ?? progress?.currentEvaluatorCode}</code></span>
        )}
        {status !== 'NOT_STARTED' && <span>Прошло: {elapsedLabel}</span>}
        <span>Последняя серверная активность: {formatDateTime(updatedAt)}</span>
        {durableRun && <span>Запуск: <code>{durableRun.id}</code> · ревизия {durableRun.revision}</span>}
      </div>
      {datasetProgress && (
        <p className={styles.goldenPipelineDatasetProgress}>
          Этот набор: {GOLDEN_PIPELINE_STAGE_LABELS[datasetProgress.stage]}
          {' · '}{GOLDEN_PIPELINE_DATASET_STATUS_LABELS[datasetProgress.status]}
          {' · '}{number(datasetProgress.completedCount)} из {number(datasetProgress.requiredCount)}
        </p>
      )}
      {stale && (
        <p className={styles.goldenPipelineWarning} role="alert">
          Новых записей в БД не было более {Math.round(staleAfterSeconds / 60)} мин.
          Сохранённый прогресс не потерян; необходимо проверить состояние оператора.
        </p>
      )}
      {(durableRun?.failureCode ?? datasetProgress?.failureCode ?? progress?.failureCode) && (
        <p className={styles.goldenPipelineWarning}>
          Код причины: <code>{durableRun?.failureCode ?? datasetProgress?.failureCode ?? progress?.failureCode}</code>
        </p>
      )}
      {previousRuns.length > 0 && (
        <details className={styles.goldenPipelineHistory}>
          <summary>Предыдущие запуски ({number(previousRuns.length)})</summary>
          <ol>
            {previousRuns.map(run => {
              const historicalDataset = datasetId
                ? run.datasets.find(value => value.goldenDatasetId === datasetId)
                : undefined;
              const historicalCompleted = historicalDataset?.completedCount
                ?? run.completedCount;
              const historicalRequired = historicalDataset?.requiredCount
                ?? run.requiredCount;
              return (
                <li key={run.id}>
                  <div>
                    <strong>{GOLDEN_PIPELINE_STATUS_LABELS[run.status]}</strong>
                    <span>
                      {GOLDEN_PIPELINE_STAGE_LABELS[historicalDataset?.stage ?? run.stage]}
                      {' · '}{number(historicalCompleted)} из {number(historicalRequired)}
                    </span>
                  </div>
                  <span>
                    Завершён: {formatDateTime(run.completedAt ?? run.updatedAt)}
                  </span>
                  <code>{run.id}</code>
                </li>
              );
            })}
          </ol>
        </details>
      )}
    </section>
  );
};

type DatasetCatalogRow = {
  kind: 'STANDARD' | 'GOLDEN';
  id: string;
  name: string;
  description: string;
  purposeLabel: string;
  goldenStage: string | null;
  goldenReadiness: GoldenCatalogIndicator | null;
  goldenControl: GoldenCatalogIndicator | null;
  goldenPublication: GoldenCatalogIndicator | null;
  itemCount: number;
  labeledItemCount: number;
  revision: number;
  createdAt: string | null;
  updatedAt: string;
  standard?: PushDatasetSummary;
  golden?: PushDatasetGoldenMetadata;
};

type GoldenCatalogIndicator = {
  label: string;
  tone: PushStatusTone;
  sortValue: number;
};

type GoldenPipelineDatasetProgress = PushQualityGoldenPipelineRunV1['datasets'][number];

const goldenReadiness = (
  golden: PushDatasetGoldenMetadata | undefined,
): GoldenCatalogIndicator | null => {
  if (!golden) return null;
  return golden.readinessReady
    ? { label: 'Готов', tone: 'success', sortValue: 1 }
    : { label: 'Не готов', tone: 'warning', sortValue: 0 };
};

const goldenControl = (
  golden: PushDatasetGoldenMetadata | undefined,
  pipeline: GoldenPipelineDatasetProgress | undefined,
): GoldenCatalogIndicator | null => {
  if (!golden) return null;
  if (golden.published) {
    return { label: 'Подтверждён', tone: 'success', sortValue: 4 };
  }
  if (pipeline?.stage === 'CONTROL') {
    if (pipeline.status === 'RUNNING') {
      return { label: 'Выполняется', tone: 'informative', sortValue: 3 };
    }
    if (pipeline.status === 'COMPLETED') {
      return { label: 'Пройден', tone: 'success', sortValue: 4 };
    }
    if (pipeline.status === 'FAILED' || pipeline.status === 'BLOCKED') {
      return { label: 'Не пройден', tone: 'danger', sortValue: 1 };
    }
    return { label: 'Ожидает', tone: 'warning', sortValue: 2 };
  }
  return golden.materialized
    ? { label: 'Ожидает', tone: 'warning', sortValue: 2 }
    : { label: 'Не начат', tone: 'neutral', sortValue: 0 };
};

const goldenPublication = (
  golden: PushDatasetGoldenMetadata | undefined,
): GoldenCatalogIndicator | null => {
  if (!golden) return null;
  return golden.published
    ? { label: 'Опубликован', tone: 'success', sortValue: 1 }
    : { label: 'Не опубликован', tone: 'neutral', sortValue: 0 };
};

const toCatalogRow = (
  dataset: PushDatasetSummary,
  goldenPipelineRun?: PushQualityGoldenPipelineRunV1 | null,
): DatasetCatalogRow => {
  const golden = dataset.golden ?? undefined;
  const pipeline = golden
    ? goldenPipelineRun?.datasets.find(value => value.goldenDatasetId === dataset.id)
    : undefined;
  return {
    kind: golden ? 'GOLDEN' : 'STANDARD',
    id: dataset.id,
    name: dataset.name,
    description: dataset.description,
    purposeLabel: golden ? 'Golden · проверка' : PURPOSE_LABELS[dataset.purpose],
    goldenStage: golden
      ? GOLDEN_STATUS_LABELS[golden.lifecycleStage] ?? golden.lifecycleStage
      : null,
    goldenReadiness: goldenReadiness(golden),
    goldenControl: goldenControl(golden, pipeline),
    goldenPublication: goldenPublication(golden),
    itemCount: dataset.itemCount,
    labeledItemCount: dataset.labeledItemCount,
    revision: dataset.revision,
    createdAt: dataset.createdAt,
    updatedAt: dataset.updatedAt,
    standard: golden ? undefined : dataset,
    golden,
  };
};

const matchesCatalogRow = (dataset: DatasetCatalogRow, query: string): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    dataset.id,
    dataset.name,
    dataset.description,
    dataset.purposeLabel,
    dataset.golden?.evaluatorCode ?? '',
    dataset.golden?.anchorEvaluatorVersionId ?? '',
    dataset.golden ? String(dataset.golden.anchorEvaluatorVersionNumber) : '',
    dataset.golden
      ? GOLDEN_STATUS_LABELS[dataset.golden.lifecycleStage]
        ?? dataset.golden.lifecycleStage
      : '',
  ]
    .some(value => String(value ?? '').toLocaleLowerCase('ru-RU').includes(needle));
};

const toDatasetSummary = ({
  items: _items,
  ...summary
}: PushDataset): PushDatasetSummary => summary;

const updateCatalogDatasets = (
  catalog: PushDatasetCatalog | undefined,
  update: (datasets: PushDatasetSummary[]) => PushDatasetSummary[],
): PushDatasetCatalog | undefined => catalog ? {
  ...catalog,
  datasets: update(catalog.datasets),
} : catalog;

const matchesItem = (item: PushDatasetItem, query: string): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    item.title,
    item.description,
    item.insightTitle ?? '',
    item.insightDescription ?? '',
    ...item.tags,
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

const DatasetMvpNotice = () => (
  <PushFeedbackBanner
    intent="info"
    title="О хранении данных"
    className={styles.mvpNotice}
  >
    Все значения датасетов хранятся в БД выбранного проекта. Ожидаемые ответы
    доступны для просмотра и редактирования и не передаются языковой модели.
  </PushFeedbackBanner>
);

const DatasetRetryBanner = ({
  title,
  message,
  onRetry,
}: {
  title: string;
  message: string;
  onRetry: () => void;
}) => (
  <PushFeedbackBanner intent="error" title={title} className={styles.runFeedback}>
    <PushFeedbackBody>
      <span>{message}</span>
      <PushButton size="small" onClick={onRetry}>Повторить</PushButton>
    </PushFeedbackBody>
  </PushFeedbackBanner>
);

const DatasetCreatePanel = ({
  projectId,
  panelId,
  busy,
  dataset,
  error,
  hasRevisionConflict = false,
  onCancel,
  onCreate,
  onReloadAfterConflict,
  embedded = false,
}: {
  projectId: string;
  panelId: string;
  busy: boolean;
  dataset?: PushDatasetSummary | null;
  error: string;
  hasRevisionConflict?: boolean;
  onCancel: () => void;
  onCreate: (input: { name: string; description: string } | CreatePushDatasetInput) => void;
  onReloadAfterConflict?: () => void | Promise<unknown>;
  embedded?: boolean;
}) => {
  const isEditing = Boolean(dataset);
  const [name, setName] = useState(dataset?.name ?? '');
  const [description, setDescription] = useState(dataset?.description ?? '');
  const [purpose, setPurpose] = useState<PushDatasetCatalogPurpose>(
    dataset?.purpose ?? 'REGRESSION',
  );
  const [profileKey, setProfileKey] = useState('');
  const [bindingKey, setBindingKey] = useState('');
  const heldOutProfiles = useQuery({
    queryKey: ['push-dataset-create-profiles', projectId],
    queryFn: () => listPushEvaluationProfiles(projectId),
    enabled: Boolean(projectId && !isEditing && purpose === 'HELD_OUT'),
    retry: false,
    ...pushIdentityQuery,
  });
  const selectedProfile = heldOutProfiles.data?.find(profile => (
    `${profile.id}:${profile.version}` === profileKey
  ));
  const selectedProfilePublication = useQuery({
    queryKey: [
      'push-dataset-create-profile-publication',
      projectId,
      selectedProfile?.id,
      selectedProfile?.version,
    ],
    queryFn: () => getPushEvaluatorProfileV1Publication(
      projectId,
      selectedProfile!.id,
      selectedProfile!.version,
    ),
    enabled: Boolean(!isEditing && purpose === 'HELD_OUT' && selectedProfile),
    retry: false,
    ...pushIdentityQuery,
  });
  const publishedBindings = selectedProfilePublication.data?.publication.bindings ?? [];
  const selectedBinding = publishedBindings.find(binding => (
    `${binding.evaluatorCode}:${binding.evaluatorVersionId}` === bindingKey
  ));
  const purposeOptions: readonly PushDatasetCatalogPurpose[] = dataset
    && !isCreatablePurpose(dataset.purpose)
    ? [...CREATABLE_PURPOSES, dataset.purpose]
    : CREATABLE_PURPOSES;
  const formActions = (
    <>
      <PushButton type="button" disabled={busy} onClick={onCancel}>Отмена</PushButton>
      <PushButton
        appearance="primary"
        type="submit"
        form={panelId}
        disabled={busy || !name.trim() || (!isEditing && purpose === 'HELD_OUT'
          && !selectedBinding)}
      >
        {busy
          ? isEditing ? 'Сохраняем…' : 'Создаём…'
          : isEditing ? 'Сохранить изменения' : 'Создать датасет'}
      </PushButton>
    </>
  );

  return (
    <form
      id={panelId}
      className={styles.createPanel}
      aria-busy={busy || undefined}
      aria-labelledby={embedded ? undefined : `${panelId}-heading`}
      aria-label={embedded ? 'Форма датасета' : undefined}
      onSubmit={(event) => {
        event.preventDefault();
        if (!name.trim()) return;
        const input = {
          name: name.trim(),
          description: description.trim(),
        };
        if (isEditing) {
          onCreate(input);
        } else if (purpose === 'HELD_OUT' && selectedBinding) {
          onCreate({
            ...input,
            purpose,
            targetEvaluatorCode: selectedBinding.evaluatorCode,
            anchorEvaluatorVersionId: selectedBinding.evaluatorVersionId,
          });
        } else if (isCreatablePurpose(purpose)) {
          onCreate({ ...input, purpose });
        }
      }}
    >
      <div className={styles.panelHeading}>
        <div>
          <h2 id={`${panelId}-heading`}>
            {isEditing ? 'Редактировать датасет' : 'Создать датасет'}
          </h2>
          <p>
            {isEditing
              ? 'Измените название и описание набора. Назначение задаётся при создании.'
              : 'Соберите размеченные push-сообщения в отдельный набор для повторных проверок.'}
          </p>
        </div>
      </div>
      {error && (
        <PushFeedbackBanner
          intent="error"
          title={isEditing
            ? 'Не удалось сохранить датасет'
            : 'Не удалось создать датасет'}
        >
          {error}
        </PushFeedbackBanner>
      )}
      {error && hasRevisionConflict && onReloadAfterConflict && (
        <DatasetConflictRecovery onReload={onReloadAfterConflict} />
      )}
      <div className={styles.formGrid}>
        <PushField label="Название датасета" required hint="До 160 символов">
          <PushInput
            autoFocus
            maxLength={DATASET_FIELD_LIMITS.name}
            value={name}
            onChange={(_, data) => setName(data.value)}
            placeholder="Например, Регрессия сервисных пушей"
          />
        </PushField>
        <PushField label="Назначение датасета">
          <PushSelect
            value={purpose}
            disabled={isEditing}
            onChange={(_, data) => setPurpose(data.value as PushDatasetCatalogPurpose)}
          >
            {purposeOptions.map(value => (
              <option key={value} value={value}>{PURPOSE_LABELS[value]}</option>
            ))}
          </PushSelect>
        </PushField>
        {!isEditing && purpose === 'HELD_OUT' && (
          <>
            <PushField
              className={styles.fullWidth}
              label="Опубликованный профиль и версия"
              required
              hint="Привязка датасета будет зафиксирована по выбранной публикации."
            >
              <PushSelect
                value={profileKey}
                disabled={heldOutProfiles.isLoading || heldOutProfiles.isError}
                onChange={(_, data) => {
                  setProfileKey(data.value);
                  setBindingKey('');
                }}
              >
                <option value="">Выберите профиль и версию</option>
                {(heldOutProfiles.data ?? []).map(profile => (
                  <option key={`${profile.id}:${profile.version}`} value={`${profile.id}:${profile.version}`}>
                    {profile.name} · v{profile.version}
                  </option>
                ))}
              </PushSelect>
            </PushField>
            <PushField
              className={styles.fullWidth}
              label="Опубликованная проверка и точная версия"
              required
              hint="Доступны только привязки выбранной опубликованной версии профиля."
            >
              <PushSelect
                value={bindingKey}
                disabled={!selectedProfile || selectedProfilePublication.isLoading
                  || selectedProfilePublication.isError || publishedBindings.length === 0}
                onChange={(_, data) => setBindingKey(data.value)}
              >
                <option value="">Выберите опубликованную привязку</option>
                {publishedBindings.map(binding => (
                  <option
                    key={`${binding.evaluatorCode}:${binding.evaluatorVersionId}`}
                    value={`${binding.evaluatorCode}:${binding.evaluatorVersionId}`}
                  >
                    {binding.evaluatorCode} · версия {binding.evaluatorVersion} · {binding.evaluatorVersionId}
                  </option>
                ))}
              </PushSelect>
            </PushField>
            {(heldOutProfiles.isError || selectedProfilePublication.isError) && (
              <PushFeedbackBanner
                intent="error"
                title="Не удалось загрузить опубликованные привязки"
              >
                Проверьте доступ к опубликованным профилям и повторите попытку.
              </PushFeedbackBanner>
            )}
            {selectedProfile && !selectedProfilePublication.isLoading
              && !selectedProfilePublication.isError && publishedBindings.length === 0 && (
              <p className={styles.fullWidth} role="status">
                В выбранной версии профиля нет опубликованных привязок.
              </p>
            )}
          </>
        )}
        <PushField className={styles.fullWidth} label="Описание датасета" hint="До 2000 символов">
          <PushTextarea
            maxLength={DATASET_FIELD_LIMITS.description}
            resize="vertical"
            value={description}
            onChange={(_, data) => setDescription(data.value)}
            placeholder="Что проверяет набор и когда его использовать"
          />
        </PushField>
      </div>
      {embedded ? (
        <DetailsDrawerActionBar>{formActions}</DetailsDrawerActionBar>
      ) : (
        <div className={styles.formActions}>{formActions}</div>
      )}
    </form>
  );
};

const ReadOnlyFieldValue = ({
  value,
  multiline = false,
  placeholder = 'Не указано',
}: {
  value: React.ReactNode;
  multiline?: boolean;
  placeholder?: string;
}) => {
  const hasValue = value !== null && value !== undefined && value !== '';

  return (
    <div
      className={`${styles.readOnlyControl} ${multiline ? styles.readOnlyControlMultiline : ''}`.trim()}
      role="textbox"
      aria-readonly="true"
    >
      {hasValue ? value : <span className={styles.readOnlyPlaceholder}>{placeholder}</span>}
    </div>
  );
};

const SubjectInputFields = ({
  adapter,
  readOnly,
  values,
  insightPairComplete,
  onChange,
}: {
  adapter: PushDatasetSubjectAdapter;
  readOnly: boolean;
  values: Readonly<Record<string, string>>;
  insightPairComplete: boolean;
  onChange: (key: string, value: string) => void;
}) => (
  <>
    {adapter.inputFields.map((field, index) => {
      const multiline = field.kind === 'TEXTAREA';
      const insightPairError = field.key === 'insightDescription' && !insightPairComplete;
      const value = values[field.key] ?? '';
      return (
        <PushField
          key={field.key}
          className={multiline ? styles.fullWidth : undefined}
          label={field.label}
          required={field.required}
          hint={field.hint}
          validationMessage={insightPairError
            ? 'Заполните название и описание инсайта вместе.'
            : undefined}
          validationState={insightPairError ? 'error' : 'none'}
        >
          {readOnly ? (
            <ReadOnlyFieldValue value={value} multiline={multiline} />
          ) : multiline ? (
            <PushTextarea
              maxLength={field.maxLength}
              resize="vertical"
              value={value}
              onChange={(_, data) => onChange(field.key, data.value)}
              placeholder={field.placeholder}
            />
          ) : (
            <PushInput
              autoFocus={index === 0}
              maxLength={field.maxLength}
              value={value}
              onChange={(_, data) => onChange(field.key, data.value)}
              placeholder={field.placeholder}
            />
          )}
        </PushField>
      );
    })}
  </>
);

type ItemFormSubmission = {
  title: string;
  description: string;
  insightTitle: string | null;
  insightDescription: string | null;
  expectedVerdict: PushDatasetVerdict;
  evaluatorExpectations: PushDatasetEvaluatorExpectation[];
  labelStatus?: PushDatasetItem['labelStatus'];
};

const ItemCreatePanel = ({
  panelId,
  busy,
  item,
  subject,
  entityLabel = 'пример',
  boundEvaluatorCode,
  requireBoundEvaluatorExpectation = false,
  error,
  hasRevisionConflict = false,
  onCancel,
  onCreate,
  onReloadAfterConflict,
  embedded = false,
  readOnly = false,
}: {
  panelId: string;
  busy: boolean;
  item?: PushDatasetItem | null;
  subject: PushDatasetSubjectSchema;
  entityLabel?: 'пример' | 'значение';
  boundEvaluatorCode?: string | null;
  requireBoundEvaluatorExpectation?: boolean;
  error: string;
  hasRevisionConflict?: boolean;
  onCancel: () => void;
  onCreate: (input: ItemFormSubmission) => void;
  onReloadAfterConflict?: () => void | Promise<unknown>;
  embedded?: boolean;
  readOnly?: boolean;
}) => {
  const isEditing = Boolean(item);
  const oracleAvailable = !readOnly || item?.oracleVisible !== false;
  const subjectAdapter = useMemo(
    () => pushDatasetSubjectAdapterRegistry.resolve(subject),
    [subject],
  );
  const [subjectValues, setSubjectValues] = useState<Record<string, string>>(() => ({
    title: item?.title ?? '',
    body: item?.description ?? '',
    insightTitle: item?.insightTitle ?? '',
    insightDescription: item?.insightDescription ?? '',
  }));
  const title = subjectValues.title ?? '';
  const description = subjectValues.body ?? '';
  const insightTitle = subjectValues.insightTitle ?? '';
  const insightDescription = subjectValues.insightDescription ?? '';
  const [expectedVerdict, setExpectedVerdict] = useState<PushDatasetDecision | null>(
    item?.expectedVerdict ?? null,
  );
  const [labelStatus, setLabelStatus] = useState<PushDatasetItem['labelStatus']>(
    item?.labelStatus ?? 'LABELED',
  );
  const normalizedBoundEvaluatorCode = boundEvaluatorCode?.trim().toUpperCase() ?? '';
  const [evaluatorExpectations, setEvaluatorExpectations] = useState<
    EvaluatorExpectationDraft[]
  >(() => item?.evaluatorExpectations.slice(0, 1).map(expectation => (
    expectationDraft(expectation, normalizedBoundEvaluatorCode)
  )) ?? []);
  const insightPairComplete = Boolean(insightTitle.trim()) === Boolean(insightDescription.trim());
  const expectationCodeErrors = evaluatorExpectations.map((_, index) => (
    expectationCodeError(evaluatorExpectations, index)
  ));
  const expectationScoreErrors = evaluatorExpectations.map(expectationScoreRangeError);
  const expectationsValid = expectationCodeErrors.every(message => !message)
    && expectationScoreErrors.every(message => !message);
  const exactBoundExpectationValid = !requireBoundEvaluatorExpectation || isEditing
    || (Boolean(normalizedBoundEvaluatorCode)
      && evaluatorExpectations.length === 1
      && evaluatorExpectations[0]?.code.trim().toUpperCase() === normalizedBoundEvaluatorCode);
  const changeExpectation = (
    index: number,
    patch: Partial<EvaluatorExpectationDraft>,
  ) => setEvaluatorExpectations(current => current.map((draft, draftIndex) => (
    draftIndex === index ? { ...draft, ...patch } : draft
  )));
  const formActions = (
    <>
      <PushButton type="button" disabled={busy} onClick={onCancel}>Отмена</PushButton>
      <PushButton
        appearance="primary"
        type="submit"
        form={panelId}
        disabled={busy || !subjectAdapter || !title.trim() || !description.trim()
          || !insightPairComplete || !expectationsValid
          || !exactBoundExpectationValid
          || (oracleAvailable && !isEditableVerdict(expectedVerdict))}
      >
        {busy
          ? isEditing ? 'Сохраняем…' : 'Добавляем…'
          : isEditing ? 'Сохранить изменения' : `Добавить ${entityLabel}`}
      </PushButton>
    </>
  );

  return (
    <form
      id={panelId}
      className={`${styles.createPanel} ${readOnly ? styles.readOnlyPanel : ''}`.trim()}
      data-panel-mode={readOnly ? 'view' : isEditing ? 'edit' : 'create'}
      aria-busy={busy || undefined}
      aria-readonly={readOnly || undefined}
      aria-labelledby={embedded ? undefined : `${panelId}-heading`}
      aria-label={embedded
        ? readOnly
          ? entityLabel === 'значение' ? 'Просмотр значения датасета' : 'Просмотр примера датасета'
          : entityLabel === 'значение' ? 'Форма значения датасета' : 'Форма примера датасета'
        : undefined}
      onSubmit={(event) => {
        event.preventDefault();
        if (readOnly) return;
        if (subjectAdapter && title.trim() && description.trim() && insightPairComplete
          && expectationsValid && exactBoundExpectationValid
          && isEditableVerdict(expectedVerdict)) {
          onCreate({
            title: title.trim(),
            description: description.trim(),
            insightTitle: insightTitle.trim() || null,
            insightDescription: insightDescription.trim() || null,
            expectedVerdict,
            evaluatorExpectations: normalizeExpectations(
              evaluatorExpectations,
              normalizedBoundEvaluatorCode,
            ),
            ...(!isEditing ? { labelStatus } : {}),
          });
        }
      }}
    >
      <div className={styles.panelHeading}>
        <div>
          <h2 id={`${panelId}-heading`}>
            {readOnly
              ? `Просмотр ${entityLabel}`
              : isEditing
              ? `Редактировать ${entityLabel}`
              : `Добавить ${entityLabel}`}
          </h2>
          <p>
            {readOnly
              ? 'Сохранённые входные данные и ожидаемый результат в рабочей ревизии.'
              : isEditing
              ? 'Измените входные данные и ожидаемый результат. Сохранение проверит текущую ревизию.'
              : 'Укажите push-сообщение и результат, который должна вернуть проверка.'}
          </p>
        </div>
      </div>
      {error && (
        <PushFeedbackBanner
          intent="error"
          title={isEditing
            ? `Не удалось сохранить ${entityLabel}`
            : `Не удалось добавить ${entityLabel}`}
        >
          {error}
        </PushFeedbackBanner>
      )}
      {error && hasRevisionConflict && onReloadAfterConflict && (
        <DatasetConflictRecovery onReload={onReloadAfterConflict} />
      )}
      {!subjectAdapter && (
        <PushFeedbackBanner
          intent="error"
          title="Схема типа датасета не поддерживается"
        >
          Эта версия формы не интерпретирует неизвестный тип как push-значение.
          Обновите приложение до версии с зарегистрированным адаптером.
        </PushFeedbackBanner>
      )}
      {!isEditing && requireBoundEvaluatorExpectation && !normalizedBoundEvaluatorCode && (
        <PushFeedbackBanner intent="error" title="Нельзя добавить значение">
          У этой ревизии нет подтверждённой привязки к проверке. Обновите набор; добавление
          значения заблокировано.
        </PushFeedbackBanner>
      )}
      <div className={styles.formGrid}>
        {readOnly && (
          <section
            className={`${styles.readOnlySectionHeading} ${styles.fullWidth}`}
            aria-labelledby={`${panelId}-input-heading`}
          >
            <h2 id={`${panelId}-input-heading`}>Что отправится в проверку</h2>
            <p>Данные, которые получит выбранная проверка во время прогона.</p>
          </section>
        )}
        {subjectAdapter && (
          <SubjectInputFields
            adapter={subjectAdapter}
            readOnly={readOnly}
            values={subjectValues}
            insightPairComplete={insightPairComplete}
            onChange={(key, value) => setSubjectValues(current => ({
              ...current,
              [key]: value,
            }))}
          />
        )}
        {readOnly && (
          <section
            className={`${styles.readOnlySectionHeading} ${styles.fullWidth}`}
            aria-labelledby={`${panelId}-oracle-heading`}
          >
            <h2 id={`${panelId}-oracle-heading`}>Что считается правильным</h2>
            <p>Эталон, с которым система сравнит результат проверки.</p>
            <div className={styles.readOnlyOracleBoundary} role="note">
              <strong>Не передаётся языковой модели</strong>
              <span>Система сравнит эталон с ответом после выполнения проверки.</span>
            </div>
          </section>
        )}
        <section
          className={`${styles.expectationEditor} ${styles.fullWidth}`}
          aria-labelledby={`${panelId}-expectations-heading`}
        >
          <div className={styles.expectationEditorHeading}>
            <div>
              <h3 id={`${panelId}-expectations-heading`}>Ожидаемый результат проверки</h3>
              <p>
                Для значения задаётся один ожидаемый результат. Проверка определяется
                контекстом запуска или самим Golden-набором — код здесь не вводится.
              </p>
            </div>
            {!readOnly && normalizedBoundEvaluatorCode && evaluatorExpectations.length === 0 && (
              <PushButton
                type="button"
                appearance="subtle"
                icon={<Plus size={16} />}
                disabled={busy}
                onClick={() => setEvaluatorExpectations(current => [
                  ...current,
                  expectationDraft(undefined, normalizedBoundEvaluatorCode),
                ])}
              >
                Добавить ожидаемый результат
              </PushButton>
            )}
          </div>
          <PushField label="Ожидаемый результат">
            {oracleAvailable ? readOnly ? (
              <ReadOnlyFieldValue value={expectedVerdict === null
                ? 'Не задано'
                : decisionLabel(expectedVerdict)} />
            ) : (
              <PushSelect
                value={expectedVerdict ?? ''}
                onChange={(_, data) => setExpectedVerdict(
                  data.value === '' ? null : data.value as PushDatasetDecision,
                )}
              >
                <option value="">Выберите ожидаемый результат</option>
                {expectedVerdict === 'ABSTAIN' && (
                  <option value="ABSTAIN">Воздержаться (ABSTAIN)</option>
                )}
                {Object.entries(VERDICT_LABELS).map(([value, label]) => (
                  <option key={value} value={value}>{label}</option>
                ))}
              </PushSelect>
            ) : (
              <ReadOnlyFieldValue value="Эталонный результат скрыт" />
            )}
          </PushField>
          {!oracleAvailable ? (
            <div className={styles.expectationNotice}>
              <strong>Эталонные результаты скрыты</strong>
              <p>Для контрольного набора эталон используется только при сравнении результатов.</p>
            </div>
          ) : evaluatorExpectations.length === 0 ? (
            <div className={styles.expectationEditorEmpty}>
              Точный запуск по одной проверке пока не настроен. Общий результат
              останется доступен для запуска всего профиля.
            </div>
          ) : (
            <div className={styles.expectationEditorList}>
              {evaluatorExpectations.slice(0, 1).map((expectation, index) => (
                <div
                  // Controlled fields make the positional key safe when a row is removed.
                  key={index}
                  className={styles.expectationEditorItem}
                >
                  {!readOnly && (
                    <div className={styles.expectationEditorItemHeading}>
                      <PushButton
                        type="button"
                        appearance="subtle"
                        size="small"
                        icon={<Trash2 size={15} />}
                        disabled={busy}
                        aria-label="Удалить ожидаемый результат проверки"
                        onClick={() => setEvaluatorExpectations(current => (
                          current.filter((_, draftIndex) => draftIndex !== index)
                        ))}
                      >
                        Удалить
                      </PushButton>
                    </div>
                  )}
                  <div className={styles.expectationEditorGrid}>
                    <PushField label="Решение проверки">
                      {readOnly ? (
                        <ReadOnlyFieldValue value={decisionLabel(expectation.decision)} />
                      ) : (
                        <PushSelect
                          value={expectation.decision}
                          onChange={(_, data) => changeExpectation(index, {
                            decision: data.value as PushDatasetVerdict,
                          })}
                        >
                          {Object.entries(VERDICT_LABELS).map(([value, label]) => (
                            <option key={value} value={value}>{label} ({value})</option>
                          ))}
                        </PushSelect>
                      )}
                    </PushField>
                    <PushField
                      label="Минимальная оценка"
                      hint="От 0 до 1; пусто — не проверять"
                      validationState={scoreInputError(expectation.minimumScore) ? 'error' : 'none'}
                      validationMessage={scoreInputError(expectation.minimumScore) || undefined}
                    >
                      {readOnly ? (
                        <ReadOnlyFieldValue
                          value={expectation.minimumScore == null
                            ? '' : String(expectation.minimumScore)}
                          placeholder="Не проверяется"
                        />
                      ) : (
                        <PushInput
                          inputMode="decimal"
                          value={expectation.minimumScore}
                          placeholder="Например, 0,8"
                          onChange={(_, data) => changeExpectation(index, {
                            minimumScore: data.value,
                          })}
                        />
                      )}
                    </PushField>
                    <PushField
                      label="Максимальная оценка"
                      hint="От 0 до 1; пусто — не проверять"
                      validationState={expectationScoreErrors[index] ? 'error' : 'none'}
                      validationMessage={expectationScoreErrors[index] || undefined}
                    >
                      {readOnly ? (
                        <ReadOnlyFieldValue
                          value={expectation.maximumScore == null
                            ? '' : String(expectation.maximumScore)}
                          placeholder="Не проверяется"
                        />
                      ) : (
                        <PushInput
                          inputMode="decimal"
                          value={expectation.maximumScore}
                          placeholder="Например, 1"
                          onChange={(_, data) => changeExpectation(index, {
                            maximumScore: data.value,
                          })}
                        />
                      )}
                    </PushField>
                    <PushField
                      className={styles.fullWidth}
                      label="Коды нарушений"
                      hint="Необязательно; несколько кодов разделите запятыми"
                    >
                      {readOnly ? (
                        <ReadOnlyFieldValue
                          value={expectation.findingCodes}
                          placeholder="Не проверяются"
                        />
                      ) : (
                        <PushInput
                          maxLength={1_000}
                          value={expectation.findingCodes}
                          placeholder="Например, LETTER_E, MISSING_YO"
                          onChange={(_, data) => changeExpectation(index, {
                            findingCodes: data.value,
                          })}
                        />
                      )}
                    </PushField>
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>
        {(readOnly || !isEditing) && (
          <PushField
            className={styles.fullWidth}
            label="Статус разметки"
            hint="Отражает текущий этап проверки эталонного результата."
          >
            {readOnly ? (
              <ReadOnlyFieldValue value={LABEL_STATUS_LABELS[item?.labelStatus ?? labelStatus]} />
            ) : (
              <PushSelect
                value={labelStatus}
                onChange={(_, data) => setLabelStatus(data.value as PushDatasetItem['labelStatus'])}
              >
                {Object.entries(LABEL_STATUS_LABELS)
                  .filter(([value]) => value === 'UNLABELED' || value === 'LABELED')
                  .map(([value, label]) => (
                  <option key={value} value={value}>{label}</option>
                  ))}
              </PushSelect>
            )}
          </PushField>
        )}
      </div>
      {readOnly ? null : embedded ? (
        <DetailsDrawerActionBar>{formActions}</DetailsDrawerActionBar>
      ) : (
        <div className={styles.formActions}>{formActions}</div>
      )}
    </form>
  );
};

const Catalog = ({
  datasets,
  goldenProgress,
  goldenPipelineRun,
  goldenPipelineHistory,
  canCurateGolden,
  information,
  projectId,
  query,
  onQueryChange,
  onCreate,
  onOpen,
  onEdit,
  onDelete,
  hrefForDataset,
  isRefreshing,
  onRefresh,
  processingDatasetId,
}: {
  datasets: PushDatasetSummary[];
  goldenProgress?: PushQualityGoldenDatasetProgressV1 | null;
  goldenPipelineRun?: PushQualityGoldenPipelineRunV1 | null;
  goldenPipelineHistory?: PushQualityGoldenPipelineRunV1[];
  canCurateGolden: boolean;
  information?: React.ReactNode;
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onCreate: () => void;
  onOpen: (dataset: DatasetCatalogRow) => void;
  onEdit: (dataset: PushDatasetSummary) => void;
  onDelete: (dataset: PushDatasetSummary) => void;
  hrefForDataset: (dataset: DatasetCatalogRow) => string;
  isRefreshing: boolean;
  onRefresh: () => void;
  processingDatasetId?: string;
}) => {
  const rows = useMemo(
    () => datasets.map(dataset => toCatalogRow(dataset, goldenPipelineRun))
      .filter(dataset => matchesCatalogRow(dataset, query)),
    [datasets, goldenPipelineRun, query],
  );
  const columns = useMemo<ColumnDef<DatasetCatalogRow>[]>(() => [
    {
      key: 'name',
      label: 'Датасет',
      headerTooltip: 'Название набора примеров. Откройте его для просмотра значений, разметки и истории проверок.',
      width: '245px',
      stretch: true,
      sortable: true,
      visible: true,
      order: 0,
      sortValue: dataset => dataset.name,
      render: dataset => (
        <TitleCell
          title={dataset.name}
          href={hrefForDataset(dataset)}
          onClick={() => onOpen(dataset)}
        />
      ),
    },
    {
      key: 'description',
      label: 'Описание',
      headerTooltip: 'Описание содержимого и области применения набора.',
      width: '215px',
      stretch: true,
      sortable: true,
      visible: true,
      order: 1,
      sortValue: dataset => dataset.description || '',
      renderValue: dataset => dataset.description || 'Без описания',
    },
    {
      key: 'purpose',
      label: 'Назначение',
      headerTooltip: 'Роль набора: регрессия — поиск ухудшений; калибровка — настройка проверки; контрольная выборка — независимая оценка. Golden — эталонный набор.',
      width: '122px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 2,
      sortValue: dataset => dataset.purposeLabel,
      render: dataset => (
        <PushStatusBadge className={styles.metadataBadge} tone="neutral">
          {dataset.purposeLabel}
        </PushStatusBadge>
      ),
    },
    {
      key: 'evaluator',
      label: 'Проверка / версия',
      headerTooltip: 'Код evaluator и точная immutable версия, закреплённая за Golden-набором.',
      width: '190px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 3,
      sortValue: dataset => dataset.golden?.evaluatorCode ?? '',
      renderValue: dataset => dataset.golden
        ? `${dataset.golden.evaluatorCode} · v${dataset.golden.anchorEvaluatorVersionNumber}`
        : '—',
    },
    {
      key: 'goldenStage',
      label: 'Этап источника / разметки',
      headerTooltip: 'Сохранённый lifecycle-этап Golden-набора: источник, корпус, разметка, готовность или публикация.',
      width: '170px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 4,
      sortValue: dataset => dataset.goldenStage ?? '',
      render: dataset => dataset.goldenStage
        ? <PushStatusBadge className={styles.metadataBadge} tone="informative">
            {dataset.goldenStage}
          </PushStatusBadge>
        : <TableCellValue>—</TableCellValue>,
    },
    {
      key: 'goldenRows',
      label: 'Строки',
      headerTooltip: 'Для Golden-набора: исходные строки / размеченные строки. Для остальных наборов поле неприменимо.',
      width: '104px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 5,
      sortValue: dataset => dataset.golden?.sourceItemCount ?? -1,
      renderValue: dataset => dataset.golden
        ? `${dataset.golden.sourceItemCount} / ${dataset.golden.labeledItemCount}`
        : '—',
    },
    {
      key: 'goldenReadiness',
      label: 'Готовность',
      headerTooltip: 'Результат проверки готовности Golden-набора перед созданием кандидата.',
      width: '112px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 6,
      sortValue: dataset => dataset.goldenReadiness?.sortValue ?? -1,
      render: dataset => dataset.goldenReadiness
        ? <PushStatusBadge
            className={styles.metadataBadge}
            tone={dataset.goldenReadiness.tone}
          >
            {dataset.goldenReadiness.label}
          </PushStatusBadge>
        : <TableCellValue>—</TableCellValue>,
    },
    {
      key: 'goldenControl',
      label: 'Контроль',
      headerTooltip: 'Статус независимого контроля кандидата; без кандидата контроль не начинается.',
      width: '116px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 7,
      sortValue: dataset => dataset.goldenControl?.sortValue ?? -1,
      render: dataset => dataset.goldenControl
        ? <PushStatusBadge
            className={styles.metadataBadge}
            tone={dataset.goldenControl.tone}
          >
            {dataset.goldenControl.label}
          </PushStatusBadge>
        : <TableCellValue>—</TableCellValue>,
    },
    {
      key: 'goldenPublication',
      label: 'Публикация',
      headerTooltip: 'Опубликован только Golden-набор с подтверждённой independent-control стадией.',
      width: '122px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 8,
      sortValue: dataset => dataset.goldenPublication?.sortValue ?? -1,
      render: dataset => dataset.goldenPublication
        ? <PushStatusBadge
            className={styles.metadataBadge}
            tone={dataset.goldenPublication.tone}
          >
            {dataset.goldenPublication.label}
          </PushStatusBadge>
        : <TableCellValue>—</TableCellValue>,
    },
    {
      key: 'items',
      label: 'Примеры',
      headerTooltip: 'Общее количество примеров в наборе, включая ещё не размеченные.',
      width: '67px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 9,
      sortValue: dataset => dataset.itemCount,
      renderValue: dataset => dataset.itemCount,
    },
    {
      key: 'labeled',
      label: 'Размечено',
      headerTooltip: 'Количество примеров с разметкой / общее количество примеров. Это не число успешно пройденных проверок.',
      width: '74px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 10,
      sortValue: dataset => dataset.labeledItemCount,
      renderValue: dataset => `${dataset.labeledItemCount} / ${dataset.itemCount}`,
    },
    {
      key: 'revision',
      label: 'Ревизия',
      headerTooltip: 'Номер версии содержимого набора. Префикс r означает ревизию; это не версия проверки или профиля.',
      width: '58px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 11,
      sortValue: dataset => dataset.revision,
      renderValue: dataset => `r${dataset.revision}`,
    },
    {
      key: 'createdAt',
      label: 'Создано',
      headerTooltip: 'Дата и время создания набора. Прочерк означает, что дата не предоставлена.',
      width: '132px',
      sortable: true,
      visible: true,
      order: 12,
      stretch: false,
      sortValue: dataset => dataset.createdAt ? Date.parse(dataset.createdAt) : 0,
      render: dataset => dataset.createdAt
        ? <DateCell date={dataset.createdAt} includeTime />
        : <TableCellValue>—</TableCellValue>,
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      headerTooltip: 'Дата и время последнего обновления набора.',
      width: '132px',
      sortable: true,
      visible: true,
      order: 13,
      stretch: false,
      sortValue: dataset => Date.parse(dataset.updatedAt),
      render: dataset => <DateCell date={dataset.updatedAt} includeTime />,
    },
  ], [hrefForDataset, onOpen]);
  const getContextMenuItems = useCallback((
    dataset: DatasetCatalogRow,
  ): ContextMenuItem[] => {
    const open: ContextMenuItem = {
      key: 'open',
      label: 'Открыть',
      icon: <ExternalLink size={16} />,
      onClick: () => onOpen(dataset),
    };
    if (!dataset.standard) return [open];
    return [open, {
      key: 'edit',
      label: 'Редактировать',
      icon: <Pencil size={16} />,
      onClick: () => onEdit(dataset.standard!),
    }, {
      key: 'create',
      label: 'Новый датасет',
      icon: <Plus size={16} />,
      onClick: onCreate,
    }, {
      key: 'delete',
      label: 'Удалить',
      icon: <Trash2 size={16} />,
      onClick: () => onDelete(dataset.standard!),
      variant: 'danger',
      disabled: Boolean(processingDatasetId),
    }];
  }, [onCreate, onDelete, onEdit, onOpen, processingDatasetId]);
  const processingIds = useMemo(
    () => processingDatasetId ? new Set([processingDatasetId]) : undefined,
    [processingDatasetId],
  );

  return (
    <PushQualityResizableRailLayout
      className={styles.catalogLayout}
      mainClassName={styles.catalogMain}
      railClassName={styles.catalogRail}
      railAriaLabel="Информация о датасетах"
      resizeAriaLabel="Изменить ширину информации о датасетах"
      storageKey="push-datasets-catalog-rail-width"
      defaultRailWidth={360}
      rail={<>
        {information}
        <GoldenPipelineProgress
          progress={goldenProgress}
          durableRun={goldenPipelineRun}
          history={goldenPipelineHistory}
          compact
        />
        <PushGoldenPipelineRunControl
          projectId={projectId}
          programId={goldenProgress?.programId ?? goldenPipelineRun?.programId ?? ''}
          canCurateGolden={canCurateGolden}
          currentRun={goldenPipelineRun}
        />
      </>}
      main={<section
      className={`${styles.catalogWorkspace} table-section-shell`}
      data-table-section="true"
      aria-label="Датасеты проекта"
      aria-busy={isRefreshing || Boolean(processingDatasetId) || undefined}
    >
      <PushDataTable
        ariaLabel="Датасеты проекта"
        tableId={`push-datasets-mvp-${projectId}`}
        className={styles.catalogTableFrame}
        data={rows}
        defaultSortState={DEFAULT_DATASET_SORT_STATE}
        defaultColumns={columns}
        columnOrderRevision={2}
        columnVisibilityRevision={2}
        configurable
        pagination={{ initialPageSize: 100 }}
        getItemId={dataset => dataset.id}
        getRowLabel={dataset => dataset.name}
        getAdditionalContextMenuItems={getContextMenuItems}
        processingIds={processingIds}
        toolbar={{
          className: styles.catalogToolbar,
          layout: 'table',
          left: (
            <SearchInput
              aria-label="Поиск датасетов"
              value={query}
              onChange={onQueryChange}
              placeholder="Найти датасет…"
            />
          ),
          right: (
            <TableToolbarButton
              type="button"
              icon={isRefreshing
                ? <PushSpinner size="tiny" />
                : <RefreshCw size={16} aria-hidden="true" />}
              tooltip="Обновить датасеты"
              aria-label="Обновить датасеты"
              disabled={isRefreshing}
              onClick={onRefresh}
            />
          ),
        }}
        renderEmptyState={() => (
          <PushPageState
            className={styles.catalogEmptyState}
            kind={query ? 'no-results' : 'empty'}
            variant="compact"
            title={query ? 'Ничего не найдено' : 'Пока нет датасетов'}
            description={query
              ? 'Измените запрос или очистите поиск.'
              : 'Создайте первый набор и добавьте в него примеры.'}
          />
        )}
      />
    </section>}
    />
  );
};

const DatasetDetailLayout = ({
  children,
  information,
  selection,
}: {
  children: React.ReactNode;
  information: React.ReactNode;
  selection?: React.ReactNode;
}) => {
  useEffect(() => {
    const frame = requestAnimationFrame(() => {
      const id = window.location.hash.slice(1);
      if (id.startsWith('push-dataset-section-')) {
        document.getElementById(id)?.scrollIntoView?.({ block: 'start' });
      }
    });
    return () => cancelAnimationFrame(frame);
  }, []);
  return (
  <PushQualityResizableRailLayout
    className={styles.detailLayout}
    mainClassName={styles.detailMain}
    railClassName={`${styles.catalogRail} ${selection ? styles.selectionRailHost : ''}`}
    railAriaLabel="Информация о датасете"
    resizeAriaLabel="Изменить ширину информации о датасете"
    storageKey="push-dataset-detail-rail-width-v2"
    main={<div
      className={styles.datasetWorkspace}
    >{children}</div>}
    rail={selection ?? <>{information}<DatasetMvpNotice /></>}
  />
  );
};

const DatasetDetailSection = ({ id, children }: {
  id: DatasetWorkspaceTab;
  children: React.ReactNode;
}) => (
  <section id={`push-dataset-section-${id}`} data-dataset-section={id}
    aria-label={DATASET_WORKSPACE_TABS.find(section => section.id === id)?.label}
    className={styles.detailSectionAnchor} tabIndex={-1}>
    {children}
  </section>
);

type DatasetRunsPanelView = 'launch' | 'history';

const DatasetRunEvaluatorVersions = ({ run }: {
  run: PushDatasetTestRun;
}) => {
  const versions = run.evaluatorVersions ?? [];
  return (
    <section
      className={styles.runEvaluatorVersions}
      aria-label="Точные версии проверок"
      data-run-evaluator-count={versions.length}
    >
      <strong>Зафиксированные проверки</strong>
      {versions.length === 0 ? (
        <span>Точные версии не сохранены</span>
      ) : versions.length === 1 ? (
        <span
          data-evaluator-code={versions[0].evaluatorCode}
          data-evaluator-version-id={versions[0].evaluatorVersionId}
        >
          <code>{versions[0].evaluatorCode}</code> · v{versions[0].evaluatorVersion}
        </span>
      ) : (
        <details>
          <summary>{formatRuCount(versions.length, 'версия', 'версии', 'версий')}</summary>
          <ul>
            {versions.map(version => (
              <li
                key={`${version.evaluatorCode}:${version.evaluatorVersionId}`}
                data-evaluator-code={version.evaluatorCode}
                data-evaluator-version-id={version.evaluatorVersionId}
              >
                <code>{version.evaluatorCode}</code> · v{version.evaluatorVersion}
              </li>
            ))}
          </ul>
        </details>
      )}
    </section>
  );
};

const DatasetRunTargetBadge = ({ target }: {
  target: PushDatasetRunTarget;
}) => (
  <PushStatusBadge
    className={styles.runTargetBadge}
    tone={RUN_TARGET_TONES[target]}
  >
    {RUN_TARGET_LABELS[target]}
  </PushStatusBadge>
);

const shortDigest = (value: string): string => (
  value.length > 14 ? `${value.slice(0, 12)}…` : value
);

const bindingPreview = (
  binding: PushEvaluatorProfileV1EvaluatorBinding,
) => {
  const inputs = binding.executionConfiguration.inputs;
  const mapping = inputs.map(input => `${input.name} ← ${input.source}`);
  const references = inputs.filter(input => input.referenceType);
  return {
    mapping: mapping.length > 0 ? mapping.join(' · ') : 'Входы не требуются',
    references: references.length > 0
      ? references.map(input => (
        `${input.referenceType}${input.referenceVersionId
          ? ` · ${shortDigest(input.referenceVersionId)}` : ''}`
      )).join(' · ')
      : 'Справочники не требуются',
    runtime: [
      binding.executionConfiguration.mechanism === 'LLM'
        ? 'Модельный runtime'
        : binding.executionConfiguration.mechanism,
      binding.executionConfiguration.configurationVersion,
      binding.executionConfiguration.output.schemaVersion,
      binding.executionConfiguration.failureAction,
    ].join(' · '),
  };
};

const DatasetRunTargetPreview = ({
  target,
  profileName,
  profileVersion,
  executionPlanDigest,
  bindings,
}: {
  target: PushDatasetRunTarget;
  profileName?: string;
  profileVersion?: number;
  executionPlanDigest?: string;
  bindings: readonly PushEvaluatorProfileV1EvaluatorBinding[];
}) => {
  const initialBindings = target === 'EVALUATOR_VERSION'
    ? bindings.slice(0, 1)
    : bindings.slice(0, 3);
  const remainingBindings = target === 'PROFILE'
    ? bindings.slice(initialBindings.length)
    : [];
  const renderBinding = (binding: PushEvaluatorProfileV1EvaluatorBinding) => {
    const preview = bindingPreview(binding);
    return (
      <li key={`${binding.evaluatorCode}:${binding.evaluatorVersionId}`}>
        <div className={styles.runTargetBindingHeading}>
          <strong><code>{binding.evaluatorCode}</code> · v{binding.evaluatorVersion}</strong>
          <span>{binding.familyCode} · {binding.taskType}</span>
        </div>
        <dl className={styles.runTargetBindingFacts}>
          <dt>Сопоставление</dt><dd>{preview.mapping}</dd>
          <dt>Справочники</dt><dd>{preview.references}</dd>
          <dt>Разрешённый runtime</dt><dd>{preview.runtime}</dd>
        </dl>
      </li>
    );
  };

  return (
    <section className={styles.runTargetPreview} aria-labelledby="dataset-run-target-preview-heading">
      <div className={styles.runTargetPreviewHeading}>
        <div>
          <h3 id="dataset-run-target-preview-heading">Зафиксированная конфигурация</h3>
          <p>
            {target === 'PROFILE'
              ? 'Будет выполнен весь опубликованный профиль. Переопределение версии меняет только версию внутри профиля.'
              : 'Будет создан отдельный запуск только для выбранной проверки и её точной версии.'}
          </p>
        </div>
        <DatasetRunTargetBadge target={target} />
      </div>
      <dl className={styles.runTargetSummary}>
        <div><dt>Профиль</dt><dd>{profileName ?? 'Не выбран'}{profileVersion ? ` · v${profileVersion}` : ''}</dd></div>
        <div><dt>Проверок в запуске</dt><dd>{target === 'EVALUATOR_VERSION' ? '1' : bindings.length}</dd></div>
        <div><dt>План</dt><dd><code>{executionPlanDigest ? shortDigest(executionPlanDigest) : '—'}</code></dd></div>
      </dl>
      {initialBindings.length > 0 ? (
        <ul className={styles.runTargetBindings}>
          {initialBindings.map(renderBinding)}
        </ul>
      ) : (
        <p className={styles.runTargetEmpty}>Для выбранного профиля пока нет зафиксированных проверок.</p>
      )}
      {remainingBindings.length > 0 && (
        <details className={styles.runTargetMoreBindings}>
          <summary>Ещё {formatRuCount(remainingBindings.length, 'проверка', 'проверки', 'проверок')}</summary>
          <ul className={styles.runTargetBindings}>
            {remainingBindings.map(renderBinding)}
          </ul>
        </details>
      )}
    </section>
  );
};

const GoldenRunItemExchange = ({
  projectId,
  datasetId,
  runId,
  item,
  evaluatorCode,
}: {
  projectId: string;
  datasetId: string;
  runId: string;
  item: PushDatasetTestRunItem;
  evaluatorCode: string;
}) => {
  const [open, setOpen] = useState(false);
  const exchange = useQuery({
    queryKey: [
      'push-dataset-test-run-item-evaluator-exchange',
      projectId,
      datasetId,
      runId,
      item.itemId,
      evaluatorCode,
    ],
    queryFn: ({ signal }) => getPushDatasetTestRunItemEvaluatorExchange(
      projectId,
      runId,
      item.itemId,
      evaluatorCode,
      signal,
    ),
    enabled: open && !item.detailsRedacted,
    retry: false,
    ...pushIdentityQuery,
    gcTime: 0,
    staleTime: 0,
    placeholderData: undefined,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });

  if (item.detailsRedacted) {
    return <span className={styles.selectionFooterHint}>
      Точная трассировка недоступна для этого прогона.
    </span>;
  }

  return (
    <>
      <PushButton
        type="button"
        appearance="subtle"
        size="small"
        aria-expanded={open}
        onClick={() => setOpen(current => !current)}
      >
        {open ? 'Скрыть запрос и ответ' : 'Открыть запрос и ответ'}
      </PushButton>
      {open && (
        <section className={styles.runDetail} aria-label="Запрос и ответ тестового прогона">
          {exchange.isLoading ? (
            <PushSpinner size="tiny" label="Загружаем запрос и ответ модели" />
          ) : exchange.isError ? (
            <PushFeedbackBanner intent="warning" title="Запрос и ответ недоступны">
              <PushFeedbackBody>
                Сервер не подтвердил сохранённую evaluator-трассировку или право
                её просмотра. Повторное чтение не запускает evaluator.
              </PushFeedbackBody>
              <PushButton
                size="small"
                appearance="subtle"
                onClick={() => void exchange.refetch()}
              >
                Повторить чтение
              </PushButton>
            </PushFeedbackBanner>
          ) : exchange.data ? (
            <PushLlmExchangeViewer
              layout="history"
              exchangeKey={exchange.data.stageAttemptId}
              request={{
                value: exchange.data.request?.body ?? exchange.data.llmRequestText,
                available: exchange.data.request !== null
                  || exchange.data.llmRequestText !== null,
                unavailableMessage: 'Запрос к языковой модели недоступен.',
              }}
              response={{
                value: exchange.data.llmResponseText,
                available: exchange.data.llmResponseText !== null,
                unavailableMessage: 'Точный сохранённый ответ языковой модели недоступен.',
              }}
            />
          ) : null}
        </section>
      )}
    </>
  );
};

const DatasetRunsPanel = ({
  dataset,
  projectId,
  view,
  lockedEvaluator,
  goldenEvaluatorCode,
  historyHeading = 'История вызовов',
  onRunSelected,
  renderSelectedRunDetail = true,
  selectionResetToken = 0,
}: {
  dataset: PushDataset;
  projectId: string;
  view: DatasetRunsPanelView;
  lockedEvaluator?: { code: string; versionId: string };
  goldenEvaluatorCode?: string;
  historyHeading?: string;
  onRunSelected?: (run: PushDatasetTestRun | null) => void;
  renderSelectedRunDetail?: boolean;
  selectionResetToken?: number;
}) => {
  const queryClient = useQueryClient();
  const lockedEvaluatorCode = lockedEvaluator?.code ?? '';
  const lockedEvaluatorVersionId = lockedEvaluator?.versionId ?? '';
  const [selectionMode, setSelectionMode] = useState<PushDatasetRunTarget>(
    lockedEvaluator ? 'EVALUATOR_VERSION' : 'PROFILE',
  );
  const [selectedProfileKey, setSelectedProfileKey] = useState('');
  const [selectedRunId, setSelectedRunId] = useState('');
  const [selectedTestRevisionId, setSelectedTestRevisionId] = useState('');
  const [cleanAttestationRationale, setCleanAttestationRationale] = useState('');
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState(
    lockedEvaluatorCode,
  );
  const [selectedEvaluatorVersionId, setSelectedEvaluatorVersionId] = useState(
    lockedEvaluatorVersionId,
  );
  const [evaluatorQuery, setEvaluatorQuery] = useState('');
  const [evaluatorVersionQuery, setEvaluatorVersionQuery] = useState('');
  const showLaunch = view === 'launch';
  const runsHeadingId = useId();

  const testRevisions = useQuery({
    queryKey: ['push-dataset-test-revisions', projectId, dataset.id],
    queryFn: () => listPushDatasetTestRevisions(projectId, dataset.id),
    enabled: Boolean(projectId && showLaunch),
    ...pushIdentityQuery,
  });
  const runs = useQuery({
    queryKey: ['push-dataset-test-runs', projectId, dataset.id],
    queryFn: () => listPushDatasetTestRuns(projectId, dataset.id),
    enabled: Boolean(projectId),
    refetchInterval: query => pushDatasetRunPollInterval(query.state.data),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const profiles = useQuery({
    queryKey: ['push-dataset-profiles', projectId],
    queryFn: () => listPushEvaluationProfiles(projectId),
    enabled: Boolean(projectId && showLaunch),
    retry: false,
    ...pushIdentityQuery,
  });
  const selectedProfile = profiles.data?.find(profile => (
    `${profile.id}:${profile.version}` === selectedProfileKey
  ));
  const profilePublication = useQuery({
    queryKey: [
      'push-dataset-profile-publication',
      projectId,
      selectedProfile?.id,
      selectedProfile?.version,
    ],
    queryFn: () => getPushEvaluatorProfileV1Publication(
      projectId,
      selectedProfile!.id,
      selectedProfile!.version,
    ),
    enabled: Boolean(showLaunch && selectedProfile),
    retry: false,
    ...pushIdentityQuery,
  });
  const bindings = useMemo(
    () => profilePublication.data?.publication.bindings ?? [],
    [profilePublication.data],
  );
  const selectedBinding = bindings.find(binding => (
    binding.evaluatorCode === selectedEvaluatorCode
  ));
  const evaluatorVersions = useQuery({
    queryKey: ['push-dataset-evaluator-history', selectedEvaluatorCode],
    queryFn: () => getGlobalPushEvaluator(selectedEvaluatorCode),
    enabled: Boolean(
      showLaunch && selectionMode === 'EVALUATOR_VERSION' && selectedEvaluatorCode,
    ),
    staleTime: 30_000,
    ...pushIdentityQuery,
  });
  const evaluatorOptions = useMemo(() => {
    const query = evaluatorQuery.trim().toLowerCase();
    const matching = query === '' ? bindings : bindings.filter(binding => (
      `${binding.evaluatorCode} ${binding.familyCode} ${binding.taskType}`
        .toLowerCase().includes(query)
    ));
    return selectedBinding && !matching.some(binding => (
      binding.evaluatorCode === selectedBinding.evaluatorCode
    )) ? [selectedBinding, ...matching] : matching;
  }, [bindings, evaluatorQuery, selectedBinding]);
  const availableEvaluatorVersions = evaluatorVersions.data?.resource.versions ?? [];
  const evaluatorVersionOptions = useMemo(() => {
    const query = evaluatorVersionQuery.trim().toLowerCase();
    const matching = query === '' ? availableEvaluatorVersions
      : availableEvaluatorVersions.filter(version => (
        `v${version.version} ${version.versionId} ${version.production ? 'рабочая' : ''} ${version.current ? 'последняя' : ''}`
          .toLowerCase().includes(query)
      ));
    const selected = availableEvaluatorVersions.find(version => (
      version.versionId === selectedEvaluatorVersionId
    ));
    return selected && !matching.some(version => version.versionId === selected.versionId)
      ? [selected, ...matching] : matching;
  }, [availableEvaluatorVersions, evaluatorVersionQuery, selectedEvaluatorVersionId]);
  const previewBindings = selectionMode === 'EVALUATOR_VERSION'
    ? selectedBinding ? [selectedBinding] : []
    : bindings;
  const selectedRun = runs.data?.find(run => run.id === selectedRunId);
  const selectedTestRevision = testRevisions.data?.find(revision => (
    revision.id === selectedTestRevisionId
  ));
  const selectedTestRevisionIsTemporal = selectedTestRevision
    ? isTemporalV3DatasetTestRevision(selectedTestRevision)
    : false;
  const runItems = useQuery({
    queryKey: ['push-dataset-test-run-items', projectId, selectedRunId],
    queryFn: () => listPushDatasetTestRunItems(projectId, selectedRunId),
    enabled: Boolean(selectedRunId),
    refetchInterval: pushDatasetRunPollInterval(selectedRun ? [selectedRun] : undefined),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!profiles.data?.length || selectedProfileKey) return;
    const initial = profiles.data.find(profile => profile.defaultProfile)
      ?? profiles.data[0];
    setSelectedProfileKey(`${initial.id}:${initial.version}`);
  }, [profiles.data, selectedProfileKey]);

  useEffect(() => {
    if (!bindings.length) return;
    const preferred = lockedEvaluatorCode
      ? bindings.find(binding => binding.evaluatorCode === lockedEvaluatorCode)
      : bindings.find(binding => binding.evaluatorCode === selectedEvaluatorCode)
        ?? bindings[0];
    if (!preferred) return;
    setSelectedEvaluatorCode(preferred.evaluatorCode);
    setSelectedEvaluatorVersionId(current => (
      lockedEvaluatorVersionId || current || preferred.evaluatorVersionId
    ));
  }, [bindings, lockedEvaluatorCode, lockedEvaluatorVersionId, selectedEvaluatorCode]);

  useEffect(() => {
    if (!selectedBinding) return;
    const available = evaluatorVersions.data?.resource.versions ?? [];
    if (available.some(version => version.versionId === selectedEvaluatorVersionId)) return;
    const preferred = available.find(version => version.production)
      ?? available.find(version => version.current)
      ?? available[0];
    setSelectedEvaluatorVersionId(
      lockedEvaluatorVersionId || preferred?.versionId || selectedBinding.evaluatorVersionId,
    );
  }, [evaluatorVersions.data, lockedEvaluatorVersionId, selectedBinding, selectedEvaluatorVersionId]);

  useEffect(() => {
    const availableRuns = runs.data ?? [];
    if (availableRuns.length === 0) {
      if (selectedRunId) setSelectedRunId('');
      return;
    }
    if (!availableRuns.some(run => run.id === selectedRunId)) {
      setSelectedRunId(availableRuns[0].id);
    }
  }, [runs.data, selectedRunId]);

  useEffect(() => {
    setSelectedRunId('');
  }, [selectionResetToken]);

  useEffect(() => {
    setSelectedTestRevisionId('');
  }, [dataset.id]);

  useEffect(() => {
    setCleanAttestationRationale('');
  }, [dataset.id, selectedTestRevisionId]);

  const freezeRevision = useMutation({
    mutationFn: () => createPushDatasetTestRevision(
      projectId, dataset.id, dataset.revision,
    ),
    onSuccess: async revision => {
      setSelectedTestRevisionId(revision.id);
      await queryClient.invalidateQueries({
        queryKey: ['push-dataset-test-revisions', projectId, dataset.id],
      });
    },
  });

  const attestRevisionClean = useMutation({
    mutationFn: () => {
      if (!selectedTestRevision
        || dataset.purpose !== 'HELD_OUT'
        || selectedTestRevision.purpose !== 'HELD_OUT'
        || !isTemporalV3DatasetTestRevision(selectedTestRevision)
        || selectedTestRevision.contaminationStatus !== 'UNKNOWN') {
        throw new Error('Для CLEAN выберите temporal-v3 HELD_OUT-ревизию со статусом UNKNOWN.');
      }
      const rationale = cleanAttestationRationale.trim();
      if (!rationale || rationale.length > 2000) {
        throw new Error('PUSH_DATASET_CONTAMINATION_RATIONALE_INVALID');
      }
      return attestPushDatasetRevisionClean(
        projectId,
        dataset.id,
        selectedTestRevision.id,
        rationale,
      );
    },
    onSuccess: async () => {
      setCleanAttestationRationale('');
      await queryClient.invalidateQueries({
        queryKey: ['push-dataset-test-revisions', projectId, dataset.id],
      });
    },
  });

  const createIsolationReceipt = useMutation({
    mutationFn: () => {
      const publication = profilePublication.data;
      if (!publication || !selectedTestRevision
        || !isTemporalV3DatasetTestRevision(selectedTestRevision)
        || dataset.purpose !== 'HELD_OUT'
        || selectedTestRevision.purpose !== 'HELD_OUT'
        || selectedTestRevision.contaminationStatus !== 'CLEAN') {
        throw new Error('Для receipt выберите temporal-v3 frozen HELD_OUT-ревизию и опубликованный профиль.');
      }
      return createPushDatasetIndependentControlIsolationReceipt(
        projectId,
        dataset.id,
        selectedTestRevision.id,
        publication.id,
      );
    },
  });

  useEffect(() => {
    createIsolationReceipt.reset();
  }, [
    dataset.id,
    selectedTestRevisionId,
    profilePublication.data?.id,
  ]);

  const issuedIsolationReceipt = createIsolationReceipt.data;
  const isolationReceiptForSelection = issuedIsolationReceipt
    && selectedTestRevision
    && profilePublication.data
    && issuedIsolationReceipt.datasetId === dataset.id
    && issuedIsolationReceipt.revisionId === selectedTestRevision.id
    && issuedIsolationReceipt.contentSha256 === selectedTestRevision.contentSha256
    && issuedIsolationReceipt.sourceReadyManifestId === selectedTestRevision.sourceReadyManifestId
    && issuedIsolationReceipt.sourceReadyManifestSha256
      === selectedTestRevision.sourceReadyManifestSha256
    && issuedIsolationReceipt.profilePublicationId === profilePublication.data.id
    ? issuedIsolationReceipt
    : null;
  const selectedEvaluatorVersionNumber = selectedBinding?.evaluatorVersionId
    === selectedEvaluatorVersionId
    ? selectedBinding.evaluatorVersion
    : availableEvaluatorVersions.find(version => (
      version.versionId === selectedEvaluatorVersionId
    ))?.version ?? null;
  const isolationReceiptMatchesSelection = Boolean(
    isolationReceiptForSelection
    && isolationReceiptForSelection.status === 'CLEAN'
    && isolationReceiptForSelection.projectId === projectId
    && isolationReceiptForSelection.evaluatorCode === selectedEvaluatorCode
    && isolationReceiptForSelection.evaluatorVersionId === selectedEvaluatorVersionId
    && isolationReceiptForSelection.evaluatorVersionNumber === selectedEvaluatorVersionNumber
    && selectedBinding?.evaluatorVersionId === selectedEvaluatorVersionId,
  );

  const launch = useMutation({
    mutationFn: async () => {
      const publication = profilePublication.data;
      if (!publication) throw new Error('Сначала опубликуйте и выберите профиль проверок.');
      const revision = testRevisions.data?.find(item => (
        item.id === selectedTestRevisionId
      ));
      if (!revision) throw new Error('Выберите уже зафиксированную ревизию датасета.');
      if (selectionMode === 'EVALUATOR_VERSION') {
        if (!selectedEvaluatorCode || !selectedEvaluatorVersionId) {
          throw new Error('Выберите проверку и её точную версию.');
        }
        return launchPushDatasetExactSingleEvaluatorRun(projectId, dataset.id, {
          datasetRevisionId: revision.id,
          profilePublicationId: publication.id,
          evaluatorVersion: {
            evaluatorCode: selectedEvaluatorCode,
            evaluatorVersionId: selectedEvaluatorVersionId,
          },
        });
      }
      return launchPushDatasetTestRun(projectId, dataset.id, {
        datasetRevisionId: revision.id,
        profilePublicationId: publication.id,
        evaluatorVersionOverrides: [],
      });
    },
    onSuccess: async (run) => {
      setSelectedRunId(run.id);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['push-dataset-test-runs', projectId, dataset.id] }),
      ]);
    },
  });
  const independentControl = useMutation({
    mutationFn: async () => {
      const publication = profilePublication.data;
      if (!publication) throw new Error('Сначала опубликуйте и выберите профиль проверок.');
      if (selectionMode !== 'EVALUATOR_VERSION'
        || !selectedEvaluatorCode || !selectedEvaluatorVersionId) {
        throw new Error('Для независимого контроля выберите одну проверку и её точную версию.');
      }
      const revision = testRevisions.data?.find(item => (
        item.id === selectedTestRevisionId
      ));
      if (dataset.purpose !== 'HELD_OUT' || revision?.purpose !== 'HELD_OUT'
        || !revision || !isTemporalV3DatasetTestRevision(revision)) {
        throw new Error('Независимый контроль доступен только для выбранной frozen HELD_OUT-ревизии.');
      }
      return launchPushDatasetIndependentControlExactSingleEvaluatorRun(
        projectId,
        dataset.id,
        {
          datasetRevisionId: revision.id,
          profilePublicationId: publication.id,
          evaluatorVersion: {
            evaluatorCode: selectedEvaluatorCode,
            evaluatorVersionId: selectedEvaluatorVersionId,
          },
        },
      );
    },
    onSuccess: async run => {
      setSelectedRunId(run.id);
      await queryClient.invalidateQueries({
        queryKey: ['push-dataset-test-runs', projectId, dataset.id],
      });
    },
  });
  const retryRun = useMutation({
    mutationFn: (runId: string) => retryPushDatasetTestRun(projectId, runId),
    onSuccess: async (run) => {
      setSelectedRunId(run.id);
      await queryClient.invalidateQueries({
        queryKey: ['push-dataset-test-runs', projectId, dataset.id],
      });
    },
  });

  const currentRevision = testRevisions.data?.find(item => (
    item.datasetRevision === dataset.revision
    && isTemporalV3DatasetTestRevision(item)
  ));
  const selectedRevisionIsCurrent = selectedTestRevision?.datasetRevision === dataset.revision;
  const missingEvaluatorExpectationCount = selectedRevisionIsCurrent
    && selectionMode === 'EVALUATOR_VERSION'
    && selectedEvaluatorCode
    ? dataset.items.filter(item => (
      item.oracleVisible
        && !item.evaluatorExpectations.some(expectation => (
          expectation.code === selectedEvaluatorCode
        ))
    )).length
    : 0;
  const evaluatorVersionReady = selectionMode === 'PROFILE'
    || Boolean(
      selectedBinding
        && selectedEvaluatorVersionId
        && missingEvaluatorExpectationCount === 0,
    );
  const canLaunch = Boolean(selectedTestRevision && selectedTestRevision.itemCount > 0
      && (!selectedRevisionIsCurrent || labeledCount(dataset) > 0))
    && Boolean(profilePublication.data)
    && bindings.length > 0
    && evaluatorVersionReady
    && !testRevisions.isError
    && !launch.isPending
    && !independentControl.isPending;
  const canCreateIsolationReceipt = dataset.purpose === 'HELD_OUT'
    && selectedTestRevision?.purpose === 'HELD_OUT'
    && selectedTestRevisionIsTemporal
    && selectedTestRevision.contaminationStatus === 'CLEAN'
    && Boolean(profilePublication.data)
    && selectionMode === 'EVALUATOR_VERSION'
    && Boolean(selectedBinding && selectedEvaluatorVersionId
      && selectedBinding.evaluatorVersionId === selectedEvaluatorVersionId
      && selectedEvaluatorVersionNumber === selectedBinding.evaluatorVersion)
    && !isolationReceiptMatchesSelection
    && !createIsolationReceipt.isPending
    && !launch.isPending
    && !independentControl.isPending;
  const canLaunchIndependentControl = canLaunch
    && dataset.purpose === 'HELD_OUT'
    && selectedTestRevision?.purpose === 'HELD_OUT'
    && selectedTestRevision.contaminationStatus === 'CLEAN'
    && Boolean(selectedTestRevision && isTemporalV3DatasetTestRevision(selectedTestRevision))
    && selectionMode === 'EVALUATOR_VERSION'
    && isolationReceiptMatchesSelection
    && !independentControl.isPending;
  return (
    <section className={styles.runsPanel} aria-labelledby={runsHeadingId}>
      {showLaunch && (
        <>
          <section className={styles.versionPanel} aria-labelledby="dataset-frozen-revision-heading">
            <div className={styles.versionToolbar}>
              <div>
                <h3 id="dataset-frozen-revision-heading">Замороженная ревизия</h3>
                <p>Сначала выберите существующий снимок или отдельно зафиксируйте текущую ревизию.</p>
              </div>
            </div>
            <div className={styles.runActions}>
              <PushField label="Замороженная ревизия">
                <PushSelect
                  aria-label="Замороженная ревизия"
                  disabled={testRevisions.isLoading || testRevisions.isError}
                  value={selectedTestRevisionId}
                  onChange={(_, data) => setSelectedTestRevisionId(data.value)}
                >
                  <option value="">
                    {testRevisions.isLoading
                      ? 'Загружаем ревизии…'
                      : testRevisions.data?.length
                        ? 'Выберите замороженную ревизию'
                        : 'Нет замороженных ревизий'}
                  </option>
                  {testRevisions.data?.map(revision => (
                    <option key={revision.id} value={revision.id}>
                      r{revision.datasetRevision} · {revision.purpose} · {revision.itemCount} прим. · {revision.contentSha256.slice(0, 12)}{isTemporalV3DatasetTestRevision(revision) ? '' : ' · legacy/unknown'}
                    </option>
                  ))}
                </PushSelect>
              </PushField>
              {dataset.status === 'ACTIVE' && !currentRevision && (
                <PushButton
                  disabled={freezeRevision.isPending || testRevisions.isLoading || testRevisions.isError}
                  onClick={() => freezeRevision.mutate()}
                >
                  {freezeRevision.isPending ? 'Фиксируем…' : `Зафиксировать текущую r${dataset.revision}`}
                </PushButton>
              )}
            </div>
            {selectedTestRevision && (
              <div className={styles.runMeta}>
                <span>Выбрана frozen-ревизия r{selectedTestRevision.datasetRevision}</span>
                <span>{selectedTestRevision.purpose} · {selectedTestRevision.itemCount} прим.</span>
                <span>SHA-256: {selectedTestRevision.contentSha256.slice(0, 16)}</span>
                <span>Статус загрязнения: {selectedTestRevision.contaminationStatus}</span>
                <span>{selectedTestRevisionIsTemporal
                  ? `Temporal-v3 · ready manifest ${selectedTestRevision.sourceReadyManifestSha256?.slice(0, 16)}`
                  : 'Legacy/unknown · ready manifest не подтверждён'}</span>
                <span>ID: {selectedTestRevision.id}</span>
              </div>
            )}
            {dataset.purpose === 'HELD_OUT' && (
              <>
                <div className={styles.runMessage} role="note">
                  {!selectedTestRevision
                    ? 'Выберите frozen HELD_OUT-ревизию, затем создайте подтверждение изоляции.'
                    : !selectedTestRevisionIsTemporal
                      ? 'Выбрана legacy/unknown ревизия без ready-manifest receipt. Для независимого контроля зафиксируйте текущую temporal-v3 ревизию.'
                      : selectedTestRevision.contaminationStatus === 'UNKNOWN'
                        ? 'Статус HELD_OUT-ревизии пока UNKNOWN. Человек должен отдельно подтвердить CLEAN с обоснованием; receipt до этого недоступен.'
                        : selectedTestRevision.contaminationStatus === 'CONTAMINATED'
                          ? 'Сервер сообщает CONTAMINATED. Подтверждение изоляции недоступно.'
                          : !profilePublication.data
                        ? 'Дождитесь загрузки опубликованного профиля, чтобы создать подтверждение изоляции.'
                        : !isolationReceiptForSelection
                          ? 'После ручного подтверждения CLEAN выберите конкретную проверку и её опубликованную точную версию, затем создайте receipt. Сервер проверит число проверенных примеров, независимость ролей и overlap audit.'
                          : isolationReceiptMatchesSelection
                            ? `Сервер подтвердил изоляцию для ${isolationReceiptForSelection.evaluatorCode} v${isolationReceiptForSelection.evaluatorVersionNumber}; запуск повторно проверит остальные условия допуска.`
                            : `Receipt выдан для ${isolationReceiptForSelection.evaluatorCode} v${isolationReceiptForSelection.evaluatorVersionNumber}; выберите эту точную проверку и версию, чтобы запуск совпал с receipt.`}
                </div>
                {selectedTestRevision?.purpose === 'HELD_OUT'
                  && selectedTestRevisionIsTemporal
                  && selectedTestRevision.contaminationStatus === 'UNKNOWN' && (
                    <>
                      <PushField
                        className={styles.fullWidth}
                        label="Обоснование ручного подтверждения CLEAN"
                        required
                        hint="Укажите основание, проверенное человеком. До 2000 символов."
                      >
                        <PushTextarea
                          aria-label="Обоснование ручного подтверждения CLEAN"
                          maxLength={2000}
                          required
                          resize="vertical"
                          value={cleanAttestationRationale}
                          onChange={(_, data) => setCleanAttestationRationale(data.value)}
                          placeholder="Введите проверенное вами основание"
                        />
                      </PushField>
                      <div className={styles.runActions}>
                        <PushButton
                          disabled={!cleanAttestationRationale.trim()
                            || cleanAttestationRationale.trim().length > 2000
                            || attestRevisionClean.isPending}
                          onClick={() => attestRevisionClean.mutate()}
                        >
                          {attestRevisionClean.isPending
                            ? 'Сохраняем подтверждение…'
                            : 'Подтвердить CLEAN вручную'}
                        </PushButton>
                      </div>
                    </>
                  )}
                {attestRevisionClean.error && (
                  <PushFeedbackBanner
                    intent="error"
                    title="Подтверждение CLEAN не сохранено"
                    className={styles.runFeedback}
                  >
                    {contaminationAttestationErrorMessage(attestRevisionClean.error)}
                  </PushFeedbackBanner>
                )}
                <PushButton
                  disabled={!canCreateIsolationReceipt}
                  onClick={() => createIsolationReceipt.mutate()}
                >
                  {createIsolationReceipt.isPending
                    ? 'Проверяем и создаём receipt…'
                    : 'Создать подтверждение изоляции'}
                </PushButton>
                {createIsolationReceipt.error && (
                  <PushFeedbackBanner
                    intent="error"
                    title="Подтверждение изоляции не создано"
                    className={styles.runFeedback}
                  >
                    {independentControlReceiptErrorMessage(createIsolationReceipt.error)}
                  </PushFeedbackBanner>
                )}
                {isolationReceiptForSelection && (
                  <PushFeedbackBanner
                    intent={isolationReceiptMatchesSelection ? 'success' : 'warning'}
                    title={isolationReceiptMatchesSelection
                      ? 'Подтверждение изоляции выдано'
                      : 'Receipt выдан для другой версии проверки'}
                    className={styles.runFeedback}
                  >
                    {isolationReceiptForSelection.status} · {isolationReceiptForSelection.evaluatorCode}
                    {' '}v{isolationReceiptForSelection.evaluatorVersionNumber} · проверено примеров: {
                      isolationReceiptForSelection.reviewedItemCount
                    } · ссылок: {isolationReceiptForSelection.comparableReferenceCount}/
                    {isolationReceiptForSelection.referenceCount} · выдано: {
                      isolationReceiptForSelection.issuedAt
                    }. Подтверждение не означает PASS; запуск доступен только при точном совпадении публикации, проверки и версии.
                  </PushFeedbackBanner>
                )}
              </>
            )}
            {freezeRevision.error && (
              <PushFeedbackBanner
                intent="error"
                title="Текущую ревизию не удалось зафиксировать"
                className={styles.runFeedback}
              >
                {revisionFreezeErrorMessage(freezeRevision.error)}
              </PushFeedbackBanner>
            )}
          </section>
          <div className={styles.runsHeading}>
            <div>
              <h2 id={runsHeadingId}>Запуск проверки</h2>
              <p>
                Запустите опубликованный профиль или одну выбранную
                проверку. Датасет, версия проверки и настройки исполнения
                фиксируются до начала обработки.
              </p>
            </div>
            <div className={styles.runActions}>
              <PushField label="Профиль оценки">
                <PushSelect
                  aria-label="Профиль оценки"
                  disabled={!profiles.data?.length}
                  value={selectedProfileKey}
                  onChange={(_, data) => {
                    setSelectedProfileKey(data.value);
                    setSelectedEvaluatorCode(lockedEvaluatorCode);
                    setSelectedEvaluatorVersionId(lockedEvaluatorVersionId);
                    setEvaluatorQuery('');
                    setEvaluatorVersionQuery('');
                  }}
                >
                  {!profiles.data?.length && (
                    <option value="">
                      {profiles.isError
                        ? 'Профили недоступны'
                        : profiles.isLoading
                          ? 'Загружаем профили…'
                          : 'Нет опубликованных профилей'}
                    </option>
                  )}
                  {profiles.data?.map(profile => (
                    <option
                      key={`${profile.id}:${profile.version}`}
                      value={`${profile.id}:${profile.version}`}
                    >
                      {profile.name} · v{profile.version}{profile.defaultProfile ? ' · по умолчанию' : ''}
                    </option>
                  ))}
                </PushSelect>
              </PushField>
              <PushField label="Цель запуска">
                <PushSelect
                  aria-label="Цель запуска"
                  disabled={Boolean(lockedEvaluator) || !profiles.data?.length || !selectedProfileKey}
                  value={selectionMode}
                  onChange={(_, data) => setSelectionMode(data.value as PushDatasetRunTarget)}
                >
                  {!lockedEvaluator && <option value="PROFILE">Профиль оценки</option>}
                  <option value="EVALUATOR_VERSION">Конкретная проверка</option>
                </PushSelect>
              </PushField>
              <PushButton
                appearance="primary"
                className={styles.primaryAction}
                disabled={!canLaunch}
                onClick={() => launch.mutate()}
              >
                {launch.isPending ? 'Запускаем…' : 'Обычный запуск'}
              </PushButton>
              {dataset.purpose === 'HELD_OUT' && (
                <PushButton
                  disabled={!canLaunchIndependentControl}
                  onClick={() => independentControl.mutate()}
                >
                  {independentControl.isPending ? 'Запускаем контроль…' : 'Независимый контроль'}
                </PushButton>
              )}
            </div>
          </div>

          {profiles.isLoading || profilePublication.isLoading || testRevisions.isLoading ? (
            <div className={styles.runMessage} role="status">Загружаем настройки и версии проверок…</div>
          ) : profiles.isError || profilePublication.isError || testRevisions.isError ? (
            <DatasetRetryBanner
              title="Не удалось подготовить запуск"
              message="Профиль оценки или замороженные ревизии недоступны. Проверьте подключение и повторите загрузку."
              onRetry={() => {
                void profiles.refetch();
                void profilePublication.refetch();
                void testRevisions.refetch();
              }}
            />
          ) : !profiles.data?.length ? (
            <div className={styles.runMessage} role="status">
              Для запуска сначала опубликуйте настройки проекта.
            </div>
          ) : bindings.length === 0 ? (
            <div className={styles.runMessage} role="status">
              <span>В выбранных настройках нет проверок. Добавьте проверку и опубликуйте новую версию.</span>
              <PushButton
                as="a"
                size="small"
                href={`/ai-agent-testing/push-quality/profiles?projectId=${encodeURIComponent(projectId)}`}
              >
                Открыть настройки
              </PushButton>
            </div>
          ) : lockedEvaluator && !selectedBinding ? (
            <div className={styles.runMessage} role="alert">
              Проверка {lockedEvaluatorCode} отсутствует в выбранных настройках запуска.
            </div>
          ) : labeledCount(dataset) === 0 ? (
            <div className={styles.runMessage} role="status">Для запуска нужен хотя бы один размеченный пример.</div>
          ) : missingEvaluatorExpectationCount > 0 ? (
            <div className={styles.runMessage} role="alert">
              <span>
                Для проверки {selectedEvaluatorCode} не задан ожидаемый результат у {
                  formatRuCount(
                    missingEvaluatorExpectationCount,
                    'примера',
                    'примеров',
                    'примеров',
                  )
                }. Откройте значения датасета и добавьте ожидание в каждом примере.
              </span>
              <PushButton
                as="a"
                size="small"
                href={`${pushDatasetHref(projectId, dataset.id)}#push-dataset-section-items`}
              >
                Открыть значения
              </PushButton>
            </div>
          ) : (
            <div className={styles.runMeta}>
              <span>{selectedProfile?.name} · v{selectedProfile?.version}</span>
              {!selectedProfile?.defaultProfile && <span>Настройки не по умолчанию</span>}
              <span>{selectionMode === 'EVALUATOR_VERSION'
                ? `Конкретная проверка: ${selectedEvaluatorCode}`
                : `Профиль оценки: ${formatRuCount(bindings.length, 'проверка', 'проверки', 'проверок')}`}</span>
              <span>{selectedTestRevision
                ? `Используется замороженная ревизия r${selectedTestRevision.datasetRevision}`
                : 'Выберите замороженную ревизию перед запуском'}</span>
            </div>
          )}

          {selectionMode === 'EVALUATOR_VERSION' && (
            <section className={styles.versionPanel} aria-labelledby="dataset-version-selection-heading">
              <div className={styles.versionToolbar}>
                <div>
                  <h3 id="dataset-version-selection-heading">Конкретная проверка</h3>
                  <p>В план попадёт только одна проверка и одна неизменяемая версия.</p>
                </div>
              </div>
              <div className={styles.singleEvaluatorGrid}>
                <PushField label="Поиск проверки">
                  <PushInput
                    aria-label="Поиск конкретной проверки"
                    disabled={Boolean(lockedEvaluator) || bindings.length === 0}
                    value={evaluatorQuery}
                    placeholder="Код, family или тип"
                    onChange={event => setEvaluatorQuery(event.target.value)}
                  />
                </PushField>
                <PushField label="Проверка">
                  <PushSelect
                    aria-label="Конкретная проверка"
                    disabled={Boolean(lockedEvaluator) || bindings.length === 0}
                    value={selectedEvaluatorCode}
                    onChange={(_, data) => {
                      const binding = bindings.find(item => item.evaluatorCode === data.value);
                      setSelectedEvaluatorCode(data.value);
                      setSelectedEvaluatorVersionId(binding?.evaluatorVersionId ?? '');
                      setEvaluatorVersionQuery('');
                    }}
                  >
                    {!evaluatorOptions.length && <option value="">Нет подходящих проверок</option>}
                    {evaluatorOptions.map(binding => (
                      <option key={binding.evaluatorCode} value={binding.evaluatorCode}>
                        {binding.evaluatorCode} · {binding.familyCode} · {binding.taskType}
                      </option>
                    ))}
                  </PushSelect>
                </PushField>
                <PushField label="Поиск версии">
                  <PushInput
                    aria-label="Поиск версии конкретной проверки"
                    disabled={!selectedBinding || evaluatorVersions.isLoading}
                    value={evaluatorVersionQuery}
                    placeholder="Номер или идентификатор"
                    onChange={event => setEvaluatorVersionQuery(event.target.value)}
                  />
                </PushField>
                <PushField
                  label="Версия"
                  validationState={evaluatorVersions.isError ? 'error' : 'none'}
                  validationMessage={evaluatorVersions.isError
                    ? 'Не удалось загрузить версии проверки.'
                    : undefined}
                >
                  <PushSelect
                    aria-label="Версия конкретной проверки"
                    disabled={!selectedBinding || evaluatorVersions.isLoading}
                    value={selectedEvaluatorVersionId}
                    onChange={(_, data) => setSelectedEvaluatorVersionId(data.value)}
                  >
                    {!evaluatorVersionOptions.length && evaluatorVersions.data && (
                      <option value="">Нет подходящих версий</option>
                    )}
                    {evaluatorVersionOptions.map(version => (
                      <option key={version.versionId} value={version.versionId}>
                        v{version.version}{version.production ? ' · рабочая' : ''}{version.current ? ' · последняя' : ''}
                      </option>
                    ))}
                    {!evaluatorVersions.data && selectedBinding && (
                      <option value={selectedBinding.evaluatorVersionId}>
                        v{selectedBinding.evaluatorVersion} · {evaluatorVersions.isError ? 'недоступно' : 'загружаем…'}
                      </option>
                    )}
                  </PushSelect>
                </PushField>
              </div>
              {evaluatorVersions.isError && (
                <PushButton size="small" appearance="subtle" onClick={() => void evaluatorVersions.refetch()}>
                  Повторить загрузку версий
                </PushButton>
              )}
            </section>
          )}

          {profilePublication.data && (
            <DatasetRunTargetPreview
              target={selectionMode}
              profileName={selectedProfile?.name}
              profileVersion={selectedProfile?.version}
              executionPlanDigest={profilePublication.data.publication.executionPlanDigest}
              bindings={previewBindings}
            />
          )}

          {launch.error && (
            <PushFeedbackBanner intent="error" title="Запуск не создан" className={styles.runFeedback}>
              {requestErrorMessage(
                launch.error,
                'Не удалось запустить проверку. Повторите действие.',
              )}
            </PushFeedbackBanner>
          )}
          {independentControl.error && (
            <PushFeedbackBanner
              intent="error"
              title="Независимый контроль не запущен"
              className={styles.runFeedback}
            >
              {independentControlErrorMessage(independentControl.error)}
            </PushFeedbackBanner>
          )}
          {launch.data && (
            <PushFeedbackBanner intent="success" title="Запуск создан" className={styles.runFeedback}>
              Прогресс и результаты доступны во вкладке «История вызовов».
            </PushFeedbackBanner>
          )}
          {independentControl.data && (
            <PushFeedbackBanner
              intent="success"
              title="Запрос независимого контроля принят"
              className={styles.runFeedback}
            >
              Сервер принял команду. Допуск и результат выполнения смотрите в истории вызовов; принятие команды само по себе не означает PASS.
            </PushFeedbackBanner>
          )}
        </>
      )}

      {!showLaunch && (
        <div className={styles.runsHeading}>
          <div>
            <h2 id={runsHeadingId}>{historyHeading}</h2>
            <p>Статус, попытки, метрики и результаты всех запусков этого датасета.</p>
          </div>
        </div>
      )}

      {!showLaunch && retryRun.error && (
        <PushFeedbackBanner intent="error" title="Повторный запуск не создан" className={styles.runFeedback}>
          {requestErrorMessage(retryRun.error, 'Не удалось повторить запуск.')}
        </PushFeedbackBanner>
      )}

      {!showLaunch && (runs.isError ? (
        <DatasetRetryBanner
          title="История прогонов недоступна"
          message="Не удалось загрузить прогоны этого датасета."
          onRetry={() => void runs.refetch()}
        />
      ) : runs.data?.length ? (
        <div className={styles.runLayout}>
          <ul className={styles.runList} aria-label="История тестовых прогонов">
            {runs.data.slice(0, 8).map(run => (
              <li key={run.id}>
                <PushButton
                  type="button"
                  appearance="transparent"
                  className={`${styles.runRow} ${selectedRunId === run.id ? styles.runRowSelected : ''}`}
                  aria-pressed={selectedRunId === run.id}
                  data-dataset-selection-trigger="run"
                  data-dataset-selection-id={run.id}
                  onClick={() => {
                    setSelectedRunId(run.id);
                    onRunSelected?.(run);
                  }}
                >
                  <PushStatusBadge
                    className={styles.runStatus}
                    tone={RUN_STATUS_TONES[run.status]}
                  >
                    {RUN_STATUS_LABELS[run.status]}
                  </PushStatusBadge>
                  <div className={styles.runRowCopy}>
                    <div className={styles.runRowHeading}>
                      <strong>{formatDateTime(run.createdAt)}</strong>
                      <DatasetRunTargetBadge target={run.target} />
                    </div>
                    <span
                      title={`Обработано ${run.completedItemCount} из ${run.itemCount} · попытка ${run.attempt}`}
                    >
                      {run.completedItemCount} из {run.itemCount} · попытка {run.attempt}
                    </span>
                  </div>
                </PushButton>
              </li>
            ))}
          </ul>
          {!renderSelectedRunDetail ? null : selectedRun ? (
            <div className={styles.runDetail} aria-live="polite">
              <div className={styles.runDetailHeading}>
                <div>
                  <h3>Результат прогона</h3>
                  <p>
                    {RUN_STATUS_LABELS[selectedRun.status]} · {RUN_TARGET_LABELS[selectedRun.target]} · профиль v{selectedRun.profileVersion}
                  </p>
                </div>
                {!goldenEvaluatorCode
                  && (selectedRun.status === 'FAILED' || selectedRun.status === 'PARTIAL') && (
                  <PushButton
                    size="small"
                    disabled={retryRun.isPending}
                    onClick={() => retryRun.mutate(selectedRun.id)}
                  >
                    {retryRun.isPending ? 'Повторяем…' : 'Повторить'}
                  </PushButton>
                )}
              </div>
              <DatasetRunEvaluatorVersions run={selectedRun} />
              {selectedRun.failureCode && (
                <div className={styles.failureCode} role="alert">
                  <span>Код ошибки</span>
                  <code>{selectedRun.failureCode}</code>
                </div>
              )}
              {selectedRun.metrics && Object.entries(selectedRun.metrics.evaluators).length > 0 ? (
                <div className={styles.metricTable}>
                  <div className={styles.metricHeader}><span>Проверка</span><span>Точность</span><span>F1</span><span>Без решения</span></div>
                  {Object.entries(selectedRun.metrics.evaluators).map(([code, metric]) => (
                    <div key={code} className={styles.metricRow}>
                      <strong title={code}>{code}</strong>
                      <span>{formatPercent(metric.accuracy)}</span>
                      <span>{formatPercent(metric.f1)}</span>
                      <span>{metric.abstained}</span>
                    </div>
                  ))}
                </div>
              ) : (
                <p className={styles.runEmptyDetail}>Метрики появятся после завершения прогона.</p>
              )}
              {runItems.isLoading ? (
                <p className={styles.runEmptyDetail}>Загружаем примеры…</p>
              ) : runItems.isError ? (
                <DatasetRetryBanner
                  title="Примеры прогона недоступны"
                  message="Не удалось загрузить состояние примеров."
                  onRetry={() => void runItems.refetch()}
                />
              ) : runItems.data?.length ? (
                <ul className={styles.runItemList}>
                  {runItems.data.slice(0, 5).map((item) => {
                    const itemMetrics = Object.values(item.quality ?? {});
                    const metricLabel = item.detailsRedacted
                      ? 'Детали скрыты'
                      : itemMetrics.length
                        ? `${formatPercent(itemMetrics[0].exactDecisionAccuracy)} совпадений`
                        : item.status === 'COMPLETED'
                          ? 'Готово'
                          : item.status === 'FAILED' ? 'Ошибка' : 'В очереди';
                    return (
                      <li key={item.itemId}>
                        <span>{item.name}</span>
                        <div className={styles.runItemActions}>
                          <strong>{metricLabel}</strong>
                          {goldenEvaluatorCode ? (
                            <GoldenRunItemExchange
                              projectId={projectId}
                              datasetId={dataset.id}
                              runId={selectedRun.id}
                              item={item}
                              evaluatorCode={goldenEvaluatorCode}
                            />
                          ) : selectedRun.operationalRunId
                            && item.operationalRowId
                            && !item.detailsRedacted && (
                            <PushButton
                              as="a"
                              appearance="subtle"
                              size="small"
                              icon={<ExternalLink aria-hidden="true" />}
                              href={`/ai-agent-testing/push-quality/${encodeURIComponent(
                                selectedRun.operationalRunId,
                              )}/rows/${encodeURIComponent(item.operationalRowId)}/next?projectId=${encodeURIComponent(projectId)}`}
                            >
                              Открыть запрос и ответ
                            </PushButton>
                          )}
                        </div>
                      </li>
                    );
                  })}
                </ul>
              ) : selectedRun.itemCount > 0 ? (
                <p className={styles.runEmptyDetail}>Состояние примеров пока не сохранено.</p>
              ) : null}
            </div>
          ) : (
            <div className={styles.runEmptyDetail}>Выберите прогон, чтобы увидеть метрики и состояние примеров.</div>
          )}
        </div>
      ) : (
        <div className={styles.runEmptyDetail}>Прогонов пока нет. Первый запуск сохранит неизменяемый снимок текущей разметки.</div>
      ))}
    </section>
  );
};

const DatasetItemsPanel = ({
  dataset,
  projectId,
  query,
  onQueryChange,
  onOpenItem,
  hrefForItem,
  isRefreshing,
  onRefresh,
  heading = 'Примеры',
  description,
  ariaLabel = 'Примеры датасета',
  tableIdPrefix = 'push-dataset-items-mvp',
}: {
  dataset: PushDataset;
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onOpenItem: (item: PushDatasetItem) => void;
  hrefForItem: (item: PushDatasetItem) => string;
  isRefreshing: boolean;
  onRefresh: () => void;
  heading?: string;
  description?: string;
  ariaLabel?: string;
  tableIdPrefix?: string;
}) => {
  const rows = useMemo(
    () => orderTableData({
      data: dataset.items.filter(item => matchesItem(item, query)),
      sortStates: [DEFAULT_DATASET_ITEM_SORT_STATE],
      getSortValue: item => item.title,
    }),
    [dataset.items, query],
  );
  const columns = useMemo<ColumnDef<PushDatasetItem>[]>(() => [
    {
      key: 'push',
      label: PUSH_QUALITY_COLUMN_LABELS.pushTitle,
      width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle,
      sortable: true,
      visible: true,
      order: 0,
      sortValue: item => item.title,
      render: item => (
        <PushQualityNavigationLink
          className={styles.cellLink}
          href={hrefForItem(item)}
          data-dataset-selection-trigger="item"
          data-dataset-selection-id={item.id}
          data-push-quality-local-selection="true"
          onNavigate={() => onOpenItem(item)}
        >
          <TableCellValue title={item.title}>{item.title}</TableCellValue>
        </PushQualityNavigationLink>
      ),
    },
    {
      key: 'description',
      label: PUSH_QUALITY_COLUMN_LABELS.pushText,
      width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushText,
      sortable: true,
      visible: true,
      order: 1,
      sortValue: item => item.description,
      renderValue: item => item.description || '—',
    },
    {
      key: 'verdict',
      label: 'Ожидаемый результат',
      width: '132px',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: item => item.oracleVisible ? item.expectedVerdict ?? '' : '',
      render: item => (
        <PushStatusBadge
          className={styles.metadataBadge}
          tone={item.oracleVisible ? verdictTone(item.expectedVerdict) : 'neutral'}
        >
          {item.oracleVisible
            ? item.expectedVerdict === null ? 'Не задано' : decisionLabel(item.expectedVerdict)
            : 'Скрыто'}
        </PushStatusBadge>
      ),
    },
    {
      key: 'labelStatus',
      label: 'Разметка',
      width: '112px',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: item => item.labelStatus,
      renderValue: item => LABEL_STATUS_LABELS[item.labelStatus],
    },
    {
      key: 'updatedAt',
      label: 'Обновлён',
      width: '132px',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: item => item.updatedAt,
      renderValue: item => formatDate(item.updatedAt),
    },
  ], [hrefForItem, onOpenItem]);

  const headingId = `${tableIdPrefix}-${dataset.id}-heading`;
  return (
    <section
      className={`${styles.examplesSection} table-section-shell`}
      data-table-section="true"
      aria-labelledby={headingId}
      aria-busy={isRefreshing || undefined}
    >
      <div className={styles.examplesHeading}>
        <h2 id={headingId}>{heading}</h2>
        <p>{description ?? (
          dataset.description
          || 'Размеченные push-сообщения этого набора.'
        )}</p>
      </div>
      <PushDataTable
          ariaLabel={ariaLabel}
          tableId={`${tableIdPrefix}-${projectId}-${dataset.id}`}
          className={styles.examplesTableFrame}
          contained
          data={rows}
          defaultSortState={DEFAULT_DATASET_ITEM_SORT_STATE}
          defaultColumns={columns}
          configurable
          pagination={{ initialPageSize: 10 }}
          getItemId={item => item.id}
          onRowClick={onOpenItem}
          toolbar={{
            className: styles.examplesToolbar,
            layout: 'table',
            left: (
              <SearchInput
                aria-label="Поиск примеров"
                value={query}
                onChange={onQueryChange}
                placeholder="Текст, локаль или тег…"
                wrapperClassName={styles.examplesSearch}
              />
            ),
            right: (
              <TableToolbarButton
                type="button"
                icon={isRefreshing
                  ? <PushSpinner size="tiny" />
                  : <RefreshCw size={16} aria-hidden="true" />}
                tooltip="Обновить примеры"
                aria-label="Обновить примеры"
                disabled={isRefreshing}
                onClick={onRefresh}
              />
            ),
          }}
          renderEmptyState={() => (
            <PushPageState
              className={styles.examplesEmptyState}
              kind={query ? 'no-results' : 'empty'}
              variant="compact"
              title={query ? 'Ничего не найдено' : 'В датасете пока нет примеров'}
              description={query
                ? 'Измените запрос или очистите поиск.'
                : 'Добавьте первое push-сообщение и ожидаемый результат проверки.'}
            />
          )}
      />
    </section>
  );
};

const DatasetWorkspace = ({
  dataset,
  projectId,
  query,
  onQueryChange,
  onOpenItem,
  hrefForItem,
  isRefreshing,
  onRefresh,
  selection,
  onRunSelected,
  selectionResetToken,
}: {
  dataset: PushDataset;
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onOpenItem: (item: PushDatasetItem) => void;
  hrefForItem: (item: PushDatasetItem) => string;
  isRefreshing: boolean;
  onRefresh: () => void;
  selection?: React.ReactNode;
  onRunSelected?: (run: PushDatasetTestRun | null) => void;
  selectionResetToken?: number;
}) => (
    <DatasetDetailLayout key={dataset.id} information={
      <section className={styles.datasetFacts} aria-label="Сводка датасета">
        <h2>О датасете</h2>
        <dl className={styles.goldenFacts}>
          <div><dt>Назначение</dt><dd>{PURPOSE_LABELS[dataset.purpose]}</dd></div>
          <div><dt>Ревизия</dt><dd>r{dataset.revision}</dd></div>
          <div><dt>Примеры</dt><dd>{dataset.itemCount}</dd></div>
          <div><dt>Размечено</dt><dd>{labeledCount(dataset)}</dd></div>
        </dl>
      </section>
    } selection={selection}>
      <DatasetDetailSection id="overview"><div className={styles.datasetOverview}>
        <PushFeedbackBanner intent="info" title="Датасет готов к управлению">
          {dataset.description || 'Описание пока не заполнено.'}
        </PushFeedbackBanner>
      </div></DatasetDetailSection>
      <DatasetDetailSection id="items"><DatasetItemsPanel
        dataset={dataset}
        projectId={projectId}
        query={query}
        onQueryChange={onQueryChange}
        onOpenItem={onOpenItem}
        hrefForItem={hrefForItem}
        isRefreshing={isRefreshing}
        onRefresh={onRefresh}
      /></DatasetDetailSection>
      <DatasetDetailSection id="runs">
        <DatasetRunsPanel dataset={dataset} projectId={projectId} view="launch" />
      </DatasetDetailSection>
      <DatasetDetailSection id="calls">
        <DatasetRunsPanel
          dataset={dataset}
          projectId={projectId}
          view="history"
          onRunSelected={onRunSelected}
          renderSelectedRunDetail={!selection}
          selectionResetToken={selectionResetToken}
        />
      </DatasetDetailSection>
    </DatasetDetailLayout>
  );

const ExpectedOutput = ({ item }: { item: PushDatasetItem }) => {
  if (!item.oracleVisible) {
    return (
      <div className={styles.expectationNotice}>
        <strong>Эталонный результат скрыт</strong>
        <p>Для контрольного набора эталон хранится на сервере и используется только при сравнении результатов.</p>
      </div>
    );
  }

  if (item.evaluatorExpectations.length === 0) {
    return (
      <>
        <div className={styles.expectedOutput}>
          <h3>Ожидаемый результат проверки</h3>
          <dl className={styles.outputGrid}>
            <div><dt>Решение <code>decision</code></dt><dd>{item.expectedVerdict === null
              ? 'Не задано'
              : decisionLabel(item.expectedVerdict)}</dd></div>
            <div><dt>Оценка <code>score</code></dt><dd>Не проверяется</dd></div>
            <div><dt>Коды нарушений <code>findingCodes</code></dt><dd>Не проверяются</dd></div>
          </dl>
        </div>
        <div className={styles.expectationNotice}>
          <strong>{item.expectedVerdict === null
            ? 'Эталонный результат не задан'
            : 'Точный запуск ещё не настроен'}</strong>
          <p>{item.expectedVerdict === null
            ? 'Перед запуском проверьте и задайте ожидаемый результат.'
            : 'Задано только общее решение для запуска всего профиля. Чтобы запустить одну конкретную проверку, отредактируйте пример и добавьте ожидаемый результат; проверка будет определена контекстом запуска или привязкой Golden-набора.'}</p>
        </div>
      </>
    );
  }

  const expectation = item.evaluatorExpectations[0];
  if (!expectation) return null;

  return (
    <div className={styles.expectedOutput}>
      <h3>Ожидаемый результат проверки</h3>
      <dl className={styles.outputGrid}>
        <div><dt>Код проверки <code>evaluatorCode</code></dt><dd>{expectation.code}</dd></div>
        <div><dt>Решение <code>decision</code></dt><dd>{decisionLabel(expectation.decision)}</dd></div>
        <div><dt>Оценка <code>score</code></dt><dd>{scoreRangeLabel(expectation.minimumScore, expectation.maximumScore)}</dd></div>
        <div>
          <dt>Коды нарушений <code>findingCodes</code></dt>
          <dd>{expectation.findingCodes.length ? expectation.findingCodes.join(', ') : 'Не проверяются'}</dd>
        </div>
      </dl>
    </div>
  );
};

const ItemDetail = ({ dataset, item }: {
  dataset: PushDataset;
  item: PushDatasetItem;
}) => (
  <div className={styles.detailGrid}>
    <section className={styles.detailSection} aria-labelledby="dataset-item-input-heading">
      <div className={styles.detailHeading}>
        <div>
          <h2 id="dataset-item-input-heading">Что отправится в проверку</h2>
          <p>Данные, которые получит выбранная проверка во время прогона.</p>
        </div>
      </div>
      <div className={styles.contextBlock}>
        <h3>Что проверяем</h3>
        <p>Текст push-сообщения.</p>
        <div className={styles.payloadFields}>
          <div className={styles.payloadField}>
            <code>push_title</code>
            <p>{item.title}</p>
          </div>
          <div className={styles.payloadField}>
            <code>push_text</code>
            <p>{item.description}</p>
          </div>
        </div>
      </div>
      <div className={styles.contextBlock}>
        <h3>Контекст персонализации</h3>
        {item.insightTitle && item.insightDescription ? (
          <div className={styles.payloadFields}>
            <div className={styles.payloadField}>
              <code>insight_title</code>
              <p>{item.insightTitle}</p>
            </div>
            <div className={styles.payloadField}>
              <code>insight_description</code>
              <p>{item.insightDescription}</p>
            </div>
          </div>
        ) : (
          <p>Инсайт не задан. Проверки, которым он нужен, вернут «не применимо» без обращения к языковой модели.</p>
        )}
      </div>
      <div className={styles.contextBlock}>
        <h3>Датасет</h3>
        <dl className={styles.definitionGrid}>
          <div><dt>Датасет</dt><dd>{dataset.name}</dd></div>
        </dl>
      </div>
    </section>
    <section className={styles.detailSection} aria-labelledby="dataset-item-oracle-heading">
      <div className={styles.oracleHeadline}>
        <div>
          <h2 id="dataset-item-oracle-heading">Что считается правильным</h2>
          <p>Эталон, с которым система сравнит результат проверки.</p>
        </div>
        <PushStatusBadge
          className={styles.metadataBadge}
          tone={item.oracleVisible ? verdictTone(item.expectedVerdict) : 'neutral'}
        >
          {item.oracleVisible
            ? item.expectedVerdict === null ? 'Не задано' : decisionLabel(item.expectedVerdict)
            : 'Скрыто'}
        </PushStatusBadge>
      </div>
      <div className={styles.oracleBoundary} role="note">
        <strong>Не передаётся языковой модели</strong>
        <span>Система сравнит эталон с ответом после выполнения проверки.</span>
      </div>
      <ExpectedOutput item={item} />
      <dl className={styles.detailMeta}>
        <div><dt>Статус разметки</dt><dd>{LABEL_STATUS_LABELS[item.labelStatus]}</dd></div>
        <div><dt>Обновлён</dt><dd>{formatDate(item.updatedAt)}</dd></div>
      </dl>
      {item.tags.length > 0 && (
        <div className={styles.tags} aria-label="Теги">
          {item.tags.map(tag => <span key={tag}>#{tag}</span>)}
        </div>
      )}
    </section>
  </div>
);

type DatasetSelection =
  | { kind: 'item'; item: PushDatasetItem }
  | { kind: 'run'; run: PushDatasetTestRun }
  | { kind: 'preparation'; entry: PushGoldenInference }
  | { kind: 'create-item'; item: PushDatasetItem | null };

const DatasetSelectionRail = ({
  title,
  subtitle,
  focusKey,
  testId,
  children,
  footer,
  onClose,
}: {
  title: React.ReactNode;
  subtitle?: React.ReactNode;
  focusKey: string;
  testId: string;
  children: React.ReactNode;
  footer?: React.ReactNode;
  onClose: () => void;
}) => {
  const [expanded, setExpanded] = useState(false);

  return (
    <DetailsDrawer
      key={focusKey}
      open
      testId={testId}
      onOpenChange={open => { if (!open) onClose(); }}
      title={(
        <h2
          className={styles.selectionDrawerTitle}
          aria-label={typeof title === 'string' ? title : undefined}
        >
          <span>{title}</span>
          {subtitle && <small>{subtitle}</small>}
        </h2>
      )}
      ariaLabel={typeof title === 'string' ? title : 'Выбранный элемент датасета'}
      size="large"
      modalType="non-modal"
      variant="peek"
      expanded={expanded}
      headerActions={(
        <PushButton
          appearance="subtle"
          icon={expanded ? <Minimize2 /> : <Maximize2 />}
          aria-label={expanded ? 'Свернуть панель' : 'Развернуть панель'}
          aria-pressed={expanded}
          title={expanded ? 'Свернуть панель' : 'Развернуть панель'}
          onClick={() => setExpanded(value => !value)}
        />
      )}
      drawerClassName={styles.selectionDrawer}
      actions={footer}
    >
      <div className={styles.selectionDrawerBody}>
        {children}
      </div>
    </DetailsDrawer>
  );
};

const SAFE_REASON_CODE_PATTERN = /^[A-Z][A-Z0-9_]{0,119}$/;

const itemReviewErrorMessage = (error: unknown): string => {
  if (error == null) return '';
  const code = pushDatasetErrorCode(error);
  if (code === 'PUSH_DATASET_DUAL_REVIEW_ACTOR_CONFLICT') {
    return 'Проверку должен выполнить участник, отличный от разметчика. Приложение не меняет учётную запись автоматически.';
  }
  if (code === 'PUSH_DATASET_DUAL_ADJUDICATION_ACTOR_CONFLICT') {
    return 'Арбитраж должен выполнить участник, отличный от разметчика и проверяющего. Приложение не меняет учётную запись автоматически.';
  }
  if (code === 'PUSH_DATASET_REVIEW_REASON_INVALID'
    || code === 'PUSH_DATASET_ADJUDICATION_REASON_INVALID') {
    return 'Введите безопасный код причины заглавными латинскими буквами, цифрами и подчёркиваниями.';
  }
  if (code === 'PUSH_DATASET_ITEM_STATE_TRANSITION_INVALID'
    || code === 'PUSH_DATASET_REVIEW_COMMAND_CONFLICT') {
    return 'Состояние значения изменилось или действие недоступно на текущем этапе. Обновите ревизию.';
  }
  if (code === 'PUSH_DATASET_VERSION_STALE'
    || code === 'PUSH_DATASET_ITEM_REVISION_CONFLICT') {
    return 'Рабочая ревизия изменилась. Обновите данные и повторите действие.';
  }
  const status = error && typeof error === 'object' && 'status' in error
    && typeof error.status === 'number' ? error.status : null;
  if (status === 403) return 'Недостаточно прав для этого действия в датасете.';
  return requestErrorMessage(
    error,
    'Сервер не подтвердил действие с разметкой. Обновите ревизию и проверьте её состояние.',
  );
};

const DatasetItemReviewActions = ({
  dataset,
  item,
  busy,
  error,
  hasRevisionConflict = false,
  onLabel,
  onReview,
  onAdjudicate,
  onReloadAfterConflict,
}: {
  dataset: PushDatasetSummary;
  item: PushDatasetItem;
  busy: boolean;
  error?: string;
  hasRevisionConflict?: boolean;
  onLabel: () => void;
  onReview: (decision: PushDatasetReviewDecision, reasonCode: string) => void;
  onAdjudicate: (reasonCode: string) => void;
  onReloadAfterConflict?: () => void | Promise<unknown>;
}) => {
  const [decision, setDecision] = useState<PushDatasetReviewDecision | ''>('');
  const [reviewReasonCode, setReviewReasonCode] = useState('');
  const [adjudicationReasonCode, setAdjudicationReasonCode] = useState('');
  const canChange = dataset.status === 'ACTIVE' && dataset.golden?.published !== true;
  const canLabel = canChange && (
    item.labelStatus === 'UNLABELED'
    || (item.labelStatus === 'LABELED' && item.reviewState === 'RETURNED')
  );
  const canReview = canChange
    && item.labelStatus === 'LABELED'
    && item.reviewState === 'PENDING';
  const canAdjudicate = canChange
    && item.reviewState === 'CONFLICT'
    && item.adjudicationState === 'PENDING';
  if (!canLabel && !canReview && !canAdjudicate && !error) return null;

  const reviewReasonValid = SAFE_REASON_CODE_PATTERN.test(reviewReasonCode.trim());
  const adjudicationReasonValid = SAFE_REASON_CODE_PATTERN.test(adjudicationReasonCode.trim());
  return (
    <section className={styles.expectationNotice} aria-label="Разметка и проверка значения">
      <strong>Действия с разметкой</strong>
      <p>
        Действия используют текущую учётную запись. Разметчик, проверяющий и арбитр
        должны быть разными участниками согласно политике; приложение не переключает
        участника автоматически.
      </p>
      {error && (
        <PushFeedbackBanner intent="error" title="Не удалось выполнить действие с разметкой">
          {error}
        </PushFeedbackBanner>
      )}
      {error && hasRevisionConflict && onReloadAfterConflict && (
        <DatasetConflictRecovery onReload={onReloadAfterConflict} />
      )}
      {canLabel && (
        <PushButton type="button" disabled={busy} onClick={onLabel}>
          {busy ? 'Сохраняем…' : 'Завершить разметку'}
        </PushButton>
      )}
      {canReview && (
        <form onSubmit={event => {
          event.preventDefault();
          if (decision && reviewReasonValid) onReview(decision, reviewReasonCode.trim());
        }}>
          <PushField label="Решение проверки" required>
            <PushSelect
              value={decision}
              required
              onChange={(_, data) => setDecision(
                data.value as PushDatasetReviewDecision | '',
              )}
            >
              <option value="">Выберите решение</option>
              {Object.entries(REVIEW_DECISION_LABELS).map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </PushSelect>
          </PushField>
          <PushField
            label="Безопасный код причины"
            required
            hint="Заглавные латинские буквы, цифры и подчёркивания; до 120 символов."
            validationState={reviewReasonCode && !reviewReasonValid ? 'error' : 'none'}
            validationMessage={reviewReasonCode && !reviewReasonValid
              ? 'Введите код в формате A-Z, 0-9 и _.' : undefined}
          >
            <PushInput
              maxLength={120}
              value={reviewReasonCode}
              placeholder="КОД_ПРИЧИНЫ"
              onChange={(_, data) => setReviewReasonCode(data.value)}
            />
          </PushField>
          <PushButton type="submit" appearance="primary" disabled={busy || !decision || !reviewReasonValid}>
            {busy ? 'Сохраняем…' : 'Отправить проверку'}
          </PushButton>
        </form>
      )}
      {canAdjudicate && (
        <form onSubmit={event => {
          event.preventDefault();
          if (adjudicationReasonValid) onAdjudicate(adjudicationReasonCode.trim());
        }}>
          <PushField
            label="Безопасный код причины арбитража"
            required
            hint="Заглавные латинские буквы, цифры и подчёркивания; до 120 символов."
            validationState={adjudicationReasonCode && !adjudicationReasonValid ? 'error' : 'none'}
            validationMessage={adjudicationReasonCode && !adjudicationReasonValid
              ? 'Введите код в формате A-Z, 0-9 и _.' : undefined}
          >
            <PushInput
              maxLength={120}
              value={adjudicationReasonCode}
              placeholder="КОД_ПРИЧИНЫ"
              onChange={(_, data) => setAdjudicationReasonCode(data.value)}
            />
          </PushField>
          <PushButton type="submit" appearance="primary" disabled={busy || !adjudicationReasonValid}>
            {busy ? 'Сохраняем…' : 'Завершить арбитраж'}
          </PushButton>
        </form>
      )}
    </section>
  );
};

const DatasetItemSelectionRail = ({
  dataset,
  item,
  entityLabel,
  onEdit,
  onDelete,
  reviewBusy,
  reviewError,
  hasReviewRevisionConflict,
  onLabel,
  onReview,
  onAdjudicate,
  onReloadAfterReviewConflict,
  onClose,
  error,
  hasRevisionConflict = false,
  onReloadAfterConflict,
}: {
  dataset: PushDataset;
  item: PushDatasetItem;
  entityLabel: 'пример' | 'значение';
  onEdit: (item: PushDatasetItem) => void;
  onDelete: (item: PushDatasetItem) => void;
  reviewBusy: boolean;
  reviewError: string;
  hasReviewRevisionConflict: boolean;
  onLabel: (item: PushDatasetItem) => void;
  onReview: (item: PushDatasetItem, decision: PushDatasetReviewDecision, reasonCode: string) => void;
  onAdjudicate: (item: PushDatasetItem, reasonCode: string) => void;
  onReloadAfterReviewConflict?: () => void | Promise<unknown>;
  onClose: () => void;
  error?: string;
  hasRevisionConflict?: boolean;
  onReloadAfterConflict?: () => void | Promise<unknown>;
}) => (
  <DatasetSelectionRail
    title={entityLabel === 'значение' ? 'Значение датасета' : 'Пример датасета'}
    subtitle={item.title}
    focusKey={`item:${item.id}`}
    testId="push-dataset-selection-item"
    onClose={onClose}
    footer={
      <>
        <PushButton
          type="button"
          appearance="secondary"
          size="small"
          icon={<Pencil aria-hidden="true" />}
          onClick={() => onEdit(item)}
        >
          {entityLabel === 'значение' ? 'Редактировать значение' : 'Редактировать пример'}
        </PushButton>
        <PushButton
          type="button"
          appearance="subtle"
          size="small"
          icon={<Trash2 aria-hidden="true" />}
          onClick={() => onDelete(item)}
        >
          {entityLabel === 'значение' ? 'Удалить значение' : 'Удалить пример'}
        </PushButton>
      </>
    }
  >
    <div className={styles.selectionItemDetail}>
      {error && (
        <PushFeedbackBanner intent="error" title="Не удалось удалить значение">
          {error}
        </PushFeedbackBanner>
      )}
      {error && hasRevisionConflict && onReloadAfterConflict && (
        <DatasetConflictRecovery onReload={onReloadAfterConflict} />
      )}
      <DatasetItemReviewActions
        dataset={dataset}
        item={item}
        busy={reviewBusy}
        error={reviewError}
        hasRevisionConflict={hasReviewRevisionConflict}
        onLabel={() => onLabel(item)}
        onReview={(decision, reasonCode) => onReview(item, decision, reasonCode)}
        onAdjudicate={reasonCode => onAdjudicate(item, reasonCode)}
        onReloadAfterConflict={onReloadAfterReviewConflict}
      />
      <ItemCreatePanel
        panelId={`view-${item.id}`}
        busy={false}
        item={item}
        subject={dataset.subject}
        readOnly
        embedded
        entityLabel={entityLabel}
        error=""
        onCancel={onClose}
        onCreate={() => undefined}
      />
    </div>
  </DatasetSelectionRail>
);

const DatasetItemEditorRail = ({
  panelId,
  item,
  subject,
  busy,
  entityLabel,
  boundEvaluatorCode,
  requireBoundEvaluatorExpectation = false,
  error,
  hasRevisionConflict = false,
  onCancel,
  onCreate,
  onReloadAfterConflict,
}: {
  projectId: string;
  panelId: string;
  item: PushDatasetItem | null;
  subject: PushDataset['subject'];
  busy: boolean;
  entityLabel: 'пример' | 'значение';
  boundEvaluatorCode?: string | null;
  requireBoundEvaluatorExpectation?: boolean;
  error: string;
  hasRevisionConflict?: boolean;
  onCancel: () => void;
  onCreate: (input: Parameters<NonNullable<React.ComponentProps<typeof ItemCreatePanel>['onCreate']>>[0]) => void;
  onReloadAfterConflict?: () => void | Promise<unknown>;
}) => (
  <DatasetSelectionRail
    title={entityLabel === 'значение' ? 'Значение датасета' : 'Пример датасета'}
    subtitle={item ? item.title : 'Новое значение рабочей ревизии'}
    focusKey={`editor:${item?.id ?? 'new'}`}
    testId="push-dataset-selection-editor"
    onClose={onCancel}
  >
    <ItemCreatePanel
      panelId={panelId}
      busy={busy}
      item={item}
      subject={subject}
      embedded
      entityLabel={entityLabel}
      boundEvaluatorCode={boundEvaluatorCode}
      requireBoundEvaluatorExpectation={requireBoundEvaluatorExpectation}
      error={error}
      hasRevisionConflict={hasRevisionConflict}
      onCancel={onCancel}
      onCreate={onCreate}
      onReloadAfterConflict={onReloadAfterConflict}
    />
  </DatasetSelectionRail>
);

const DatasetRunSelectionRail = ({
  projectId,
  run,
  goldenEvaluatorCode,
  onClose,
}: {
  projectId: string;
  run: PushDatasetTestRun;
  goldenEvaluatorCode?: string;
  onClose: () => void;
}) => {
  const runItems = useQuery({
    queryKey: ['push-dataset-test-run-items', projectId, run.id],
    queryFn: () => listPushDatasetTestRunItems(projectId, run.id),
    enabled: Boolean(projectId && run.id),
    refetchInterval: pushDatasetRunPollInterval([run]),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const metrics = Object.entries(run.metrics?.evaluators ?? {});
  return (
    <DatasetSelectionRail
      title="Результат прогона"
      subtitle={`${RUN_STATUS_LABELS[run.status]} · ${formatDateTime(run.createdAt)}`}
      focusKey={`run:${run.id}`}
      testId="push-dataset-selection-run"
      onClose={onClose}
      footer={
        <span className={styles.selectionFooterHint}>
          История и результаты прогона доступны только для чтения.
        </span>
      }
    >
      <div className={styles.selectionRunDetail}>
        <div className={styles.selectionRunStatus}>
          <PushStatusBadge tone={RUN_STATUS_TONES[run.status]}>
            {RUN_STATUS_LABELS[run.status]}
          </PushStatusBadge>
          <span>{run.completedItemCount} из {run.itemCount}</span>
        </div>
        <dl className={styles.selectionRunMeta}>
          <dt>Создан</dt><dd>{formatDateTime(run.createdAt)}</dd>
          <dt>Обновлён</dt><dd>{formatDateTime(run.updatedAt)}</dd>
          <dt>Профиль</dt><dd>v{run.profileVersion}</dd>
          <dt>Попытка</dt><dd>{run.attempt}</dd>
          <dt>Ревизия снимка</dt><dd><code>{run.datasetRevisionId}</code></dd>
          <dt>Идентификатор</dt><dd><code>{run.id}</code></dd>
          {run.failureCode && <><dt>Код ошибки</dt><dd><code>{run.failureCode}</code></dd></>}
        </dl>
        <section className={styles.selectionRunSection} aria-label="Проверки прогона">
          <h3>Зафиксированные проверки</h3>
          {run.evaluatorVersions.length === 0 ? (
            <span className={styles.selectionFooterHint}>Версии проверок не сохранены.</span>
          ) : (
            <ul className={evidenceStyles.evidenceList}>
              {run.evaluatorVersions.map(version => (
                <li key={`${version.evaluatorCode}:${version.evaluatorVersionId}`}>
                  <code>{version.evaluatorCode}</code> · v{version.evaluatorVersion}
                </li>
              ))}
            </ul>
          )}
        </section>
        <section className={styles.selectionRunSection} aria-label="Метрики прогона">
          <h3>Метрики</h3>
          {metrics.length === 0 ? (
            <span className={styles.selectionFooterHint}>Метрики появятся после завершения прогона.</span>
          ) : (
            <dl className={styles.selectionRunMeta}>
              {metrics.map(([code, metric]) => (
                <React.Fragment key={code}>
                  <dt><code>{code}</code></dt>
                  <dd>{formatPercent(metric.accuracy)} точность · {formatPercent(metric.f1)} F1</dd>
                </React.Fragment>
              ))}
            </dl>
          )}
        </section>
        <section className={styles.selectionRunSection} aria-label="Состояние значений">
          <h3>Состояние значений</h3>
          {runItems.isLoading ? (
            <span className={styles.selectionFooterHint}>Загружаем состояние значений…</span>
          ) : runItems.isError ? (
            <span className={styles.selectionFooterHint}>Состояние значений временно недоступно.</span>
          ) : runItems.data?.length ? (
            <ul className={styles.selectionRunItems}>
              {runItems.data.slice(0, 8).map(item => {
                const metric = Object.values(item.quality ?? {})[0];
                const metricLabel = item.detailsRedacted
                  ? 'Детали скрыты'
                  : metric
                    ? `${formatPercent(metric.exactDecisionAccuracy)} совпадений`
                    : item.status === 'COMPLETED' ? 'Готово' : item.status === 'FAILED' ? 'Ошибка' : 'В очереди';
                return (
                  <li key={item.itemId}>
                    <strong>{item.name}</strong>
                    <span>{metricLabel}</span>
                    {goldenEvaluatorCode ? (
                      <GoldenRunItemExchange
                        projectId={projectId}
                        datasetId={run.datasetId}
                        runId={run.id}
                        item={item}
                        evaluatorCode={goldenEvaluatorCode}
                      />
                    ) : run.operationalRunId && item.operationalRowId && !item.detailsRedacted && (
                      <PushButton
                        as="a"
                        appearance="subtle"
                        size="small"
                        icon={<ExternalLink aria-hidden="true" />}
                        href={`/ai-agent-testing/push-quality/${encodeURIComponent(run.operationalRunId)}/rows/${encodeURIComponent(item.operationalRowId)}/next?projectId=${encodeURIComponent(projectId)}`}
                      >
                        Открыть запрос и ответ
                      </PushButton>
                    )}
                  </li>
                );
              })}
            </ul>
          ) : run.itemCount > 0 ? (
            <span className={styles.selectionFooterHint}>Состояние значений пока не сохранено.</span>
          ) : null}
        </section>
      </div>
    </DatasetSelectionRail>
  );
};

const DatasetPreparationSelectionRail = ({
  projectId,
  entry,
  canReadPayloads,
  onClose,
}: {
  projectId: string;
  entry: PushGoldenInference;
  canReadPayloads: boolean;
  onClose: () => void;
}) => (
  <DatasetSelectionRail
    title={`${preparationStageLabel(entry)} · ${preparationRoleLabel(entry)}`}
    subtitle="Исторический вызов подготовки"
    focusKey={`preparation:${entry.id}`}
    testId="push-dataset-selection-preparation"
    onClose={onClose}
    footer={
      <span className={styles.selectionFooterHint}>
        История вызова хранится в БД и не запускается повторно при просмотре.
      </span>
    }
  >
    <div className={styles.selectionPreparationDetail}>
      <PreparationCallDetail
        projectId={projectId}
        entry={entry}
        canReadPayloads={canReadPayloads}
        embedded
      />
    </div>
  </DatasetSelectionRail>
);

const GoldenDatasetWorkspace = ({
  dataset,
  programProgress,
  pipelineRun,
  pipelineHistory,
  publishedDataset,
  publishedDatasetLoading,
  publishedDatasetError,
  capabilities,
  onCommitted,
  onTabChange,
  onRefreshPublishedDataset,
  onOpenPublishedItem,
  hrefForPublishedItem,
  selection,
  onRunSelected,
  onPreparationCallSelected,
  selectionResetToken,
}: {
  dataset: PushQualityGoldenDatasetV1;
  programProgress?: PushQualityGoldenDatasetProgressV1 | null;
  pipelineRun?: PushQualityGoldenPipelineRunV1 | null;
  pipelineHistory?: PushQualityGoldenPipelineRunV1[];
  publishedDataset: PushDataset | null;
  publishedDatasetLoading: boolean;
  publishedDatasetError: boolean;
  capabilities?: ReleaseActionCapabilities;
  onCommitted: () => void | Promise<unknown>;
  onTabChange: (tab: DatasetWorkspaceTab) => void;
  onRefreshPublishedDataset: () => void;
  onOpenPublishedItem: (item: PushDatasetItem) => void;
  hrefForPublishedItem: (item: PushDatasetItem) => string;
  selection?: React.ReactNode;
  onRunSelected?: (run: PushDatasetTestRun | null) => void;
  onPreparationCallSelected?: (entry: PushGoldenInference | null) => void;
  selectionResetToken?: number;
}) => {
  const [valueQuery, setValueQuery] = useState('');
  const openGoldenHistory = useCallback((run: PushDatasetTestRun) => {
    onRunSelected?.(run);
    onTabChange('calls');
  }, [onRunSelected, onTabChange]);
  return (
    <DatasetDetailLayout key={dataset.id} information={<>
      <section className={styles.datasetFacts} aria-label="Сводка Golden-набора">
        <h2>О датасете</h2>
        <dl className={styles.goldenFacts}>
          <div><dt>Проверка</dt><dd>{dataset.evaluatorCode}</dd></div>
          <div><dt>Статус</dt><dd>{GOLDEN_STATUS_LABELS[dataset.status] ?? dataset.status}</dd></div>
          <div><dt>Ревизия</dt><dd>r{dataset.aggregateRevision}</dd></div>
        </dl>
      </section>
      <GoldenPipelineProgress
        progress={programProgress}
        durableRun={pipelineRun}
        history={pipelineHistory}
        datasetId={dataset.id}
        compact
      />
      {publishedDataset && (
        <GoldenWorkingRevisionStatus
          dataset={publishedDataset}
          projectId={dataset.projectId}
          evaluatorCode={dataset.evaluatorCode}
          evaluatorVersionId={dataset.anchorEvaluatorVersionId}
          canStart={capabilities?.canCurateGolden === true}
          surface="summary"
          onOpenLaunch={() => onTabChange('runs')}
          onOpenHistory={openGoldenHistory}
        />
      )}
    </>} selection={selection}>
      <div data-unified-dataset-kind="golden" className={styles.datasetWorkspace}>
      <DatasetDetailSection id="overview">
        <section className={styles.datasetOverview} aria-label="Обзор Golden-набора">
          <PushFeedbackBanner intent="info" title="Единый Golden-датасет">
            Набор закреплён за проверкой {dataset.evaluatorCode}. Источник,
            значения, запуск, история, контроль и публикация доступны в одной
            карточке без отдельного Golden-экрана.
          </PushFeedbackBanner>
          <div className={styles.summary}>
            <div><span>Тип</span><strong>Golden-набор</strong></div>
            <div><span>Проверка</span><strong>{dataset.evaluatorCode}</strong></div>
            <div><span>Эталонные значения</span><strong>{dataset.labeledCount} / {dataset.requiredTarget}</strong></div>
            <div><span>Статус</span><strong>{GOLDEN_STATUS_LABELS[dataset.status] ?? dataset.status}</strong></div>
          </div>
          <dl className={styles.goldenFacts}>
            <div><dt>Опорная версия</dt><dd>v{dataset.anchorEvaluatorVersionNumber}</dd></div>
            <div><dt>Исходные кандидаты</dt><dd>{dataset.sourceItemCount}</dd></div>
            <div><dt>Размечено</dt><dd>{dataset.labeledCount}</dd></div>
            <div><dt>Изоляция</dt><dd>{dataset.contaminationStatus === 'CLEAN' ? 'Подтверждена' : 'Не подтверждена'}</dd></div>
            <div><dt>Ревизия</dt><dd>r{dataset.aggregateRevision}</dd></div>
          </dl>
        </section>
      </DatasetDetailSection>
      <DatasetDetailSection id="items">
        {publishedDataset ? (
          <>
            <PushFeedbackBanner
              intent="info"
              title="Рабочая ревизия Golden-набора"
            >
              Значения можно добавлять, открывать, редактировать и удалять.
              Готовность эталонного набора не ограничивает редактирование.
              Зафиксированные источники, эталонные ответы и результаты прогонов
              не изменяются; рабочие правки требуют отдельной проверки.
            </PushFeedbackBanner>
            <DatasetItemsPanel
              dataset={publishedDataset}
              projectId={dataset.projectId}
              query={valueQuery}
              onQueryChange={setValueQuery}
              onOpenItem={onOpenPublishedItem}
              hrefForItem={hrefForPublishedItem}
              isRefreshing={publishedDatasetLoading}
              onRefresh={onRefreshPublishedDataset}
              heading="Значения датасета"
              description={`Текущая рабочая ревизия r${publishedDataset.revision}.`}
              ariaLabel="Значения Golden-датасета"
              tableIdPrefix="push-golden-dataset-values"
            />
          </>
        ) : publishedDatasetLoading ? (
          <PushPageState kind="loading" variant="compact" title="Загружаем значения"
            description="Получаем рабочую ревизию датасета." />
        ) : (
          <PushPageState kind="error" variant="compact"
            title="Не удалось загрузить рабочую ревизию"
            description={publishedDatasetError
              ? 'Проверьте соединение и повторите загрузку. Сохранённые значения не изменились.'
              : 'Рабочая ревизия недоступна. Повторите загрузку или обратитесь к администратору.'}
            actionLabel="Повторить" onAction={onRefreshPublishedDataset} />
        )}
      </DatasetDetailSection>
      <DatasetDetailSection id="runs">
        {publishedDataset ? (
          <section className={styles.runsPanel} aria-labelledby="golden-working-evaluation-heading">
            <div className={styles.runsHeading}>
              <div>
                <h2 id="golden-working-evaluation-heading">Запуск Golden-проверки</h2>
                <p>
                  Рабочая Golden-ревизия запускается только закреплённым evaluator
                  через специальный lifecycle. Профиль и произвольная версия здесь
                  не выбираются.
                </p>
              </div>
            </div>
            <GoldenWorkingRevisionStatus
              dataset={publishedDataset}
              projectId={dataset.projectId}
              evaluatorCode={dataset.evaluatorCode}
              evaluatorVersionId={dataset.anchorEvaluatorVersionId}
              canStart={capabilities?.canCurateGolden === true}
              surface="launch"
              onOpenLaunch={() => undefined}
              onOpenHistory={openGoldenHistory}
            />
          </section>
        ) : (
          <PushPageState
            kind="empty"
            variant="compact"
            title="Запуск пока недоступен"
            description="Загрузите рабочую ревизию датасета. Запуск закреплён за его проверкой."
            actionLabel="Открыть жизненный цикл"
            onAction={() => onTabChange('lifecycle')}
          />
        )}
      </DatasetDetailSection>
      <DatasetDetailSection id="calls">
        <>
          {publishedDataset ? (
            <DatasetRunsPanel
              dataset={publishedDataset}
              projectId={dataset.projectId}
              view="history"
              historyHeading="Тестовые прогоны"
              goldenEvaluatorCode={dataset.evaluatorCode}
              onRunSelected={onRunSelected}
              renderSelectedRunDetail={!selection}
              selectionResetToken={selectionResetToken}
            />
          ) : (
            <PushPageState kind={publishedDatasetError ? 'error' : publishedDatasetLoading ? 'loading' : 'empty'}
              variant="compact" title="Тестовые прогоны рабочей ревизии недоступны"
              description="История подготовки ниже доступна независимо от рабочей ревизии."
              actionLabel="Повторить загрузку рабочей ревизии" onAction={onRefreshPublishedDataset} />
          )}
          <PushFeedbackBanner
            intent="info"
            title="Подготовка Golden-данных и выполнение evaluator — разные истории"
            data-golden-trace-separation="true"
          >
            «Вызовы подготовки» ниже относятся к разметке, арбитражу и импорту
            Golden-данных. Это не evaluator execution trace. Точный запрос и ответ
            тестового прогона открываются в строке «Тестовые прогоны» через
            «Открыть запрос и ответ».
          </PushFeedbackBanner>
          <PushDatasetPreparationHistory key={`${dataset.projectId}:${dataset.id}`}
            projectId={dataset.projectId} datasetId={dataset.id}
            canReadPayloads={capabilities?.canCurateGolden === true}
            onSelectionChange={onPreparationCallSelected}
            renderSelectedDetail={!selection}
            selectionResetToken={selectionResetToken}
          />
        </>
      </DatasetDetailSection>
      <DatasetDetailSection id="lifecycle">
        <GoldenDatasetLifecyclePanel
          dataset={dataset}
          projectId={dataset.projectId}
          capabilities={capabilities}
          onCommitted={onCommitted}
        />
      </DatasetDetailSection>
      </div>
    </DatasetDetailLayout>
  );
};

const GoldenWorkingRevisionStatus = ({
  dataset,
  projectId,
  evaluatorCode,
  evaluatorVersionId,
  canStart,
  surface,
  onOpenLaunch,
  onOpenHistory,
}: {
  dataset: PushDataset;
  projectId: string;
  evaluatorCode: string;
  evaluatorVersionId: string;
  canStart: boolean;
  surface: 'summary' | 'launch';
  onOpenLaunch: () => void;
  onOpenHistory: (run: PushDatasetTestRun) => void;
}) => {
  const queryClient = useQueryClient();
  const revisions = useQuery({
    queryKey: ['push-dataset-test-revisions', projectId, dataset.id],
    queryFn: () => listPushDatasetTestRevisions(projectId, dataset.id),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const runs = useQuery({
    queryKey: ['push-dataset-test-runs', projectId, dataset.id],
    queryFn: () => listPushDatasetTestRuns(projectId, dataset.id),
    enabled: Boolean(projectId),
    refetchInterval: query => pushDatasetRunPollInterval(query.state.data),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const snapshot = revisions.data?.find(value => (
    value.datasetRevision === dataset.revision
  ));
  const run = snapshot
    ? runs.data?.find(value => (
        value.datasetRevisionId === snapshot.id
        && value.evaluatorVersions.length === 1
        && value.evaluatorVersions[0]?.evaluatorCode === evaluatorCode
        && value.evaluatorVersions[0]?.evaluatorVersionId === evaluatorVersionId
      ))
    : undefined;
  const gate = useQuery({
    queryKey: [
      'push-golden-working-revision-gate', projectId, dataset.id, snapshot?.id,
    ],
    queryFn: () => getPushGoldenWorkingRevisionGate(
      projectId, dataset.id, snapshot!.id,
    ),
    enabled: Boolean(projectId && snapshot && run),
    retry: false,
    refetchInterval: query => {
      const successorState = query.state.data?.successor?.state;
      const successorActive = successorState === 'CONTROL_PENDING'
        || successorState === 'CONTROL_PREPARING'
        || successorState === 'CONTROL_RUNNING'
        || successorState === 'CONTROL_PASSED';
      return run && (
        !query.state.data
        || query.state.data.state === 'EVALUATING'
        || successorActive
      ) ? 2_000 : false;
    },
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const start = useMutation({
    mutationFn: () => launchPushGoldenWorkingEvaluation(
      projectId, dataset.id, dataset.revision,
    ),
    onSuccess: async receipt => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: ['push-dataset-revisions', projectId, dataset.id],
        }),
        queryClient.invalidateQueries({
          queryKey: ['push-dataset-test-runs', projectId, dataset.id],
        }),
        queryClient.invalidateQueries({
          queryKey: ['push-golden-working-revision-gate', projectId, dataset.id],
        }),
      ]);
      if (receipt.testRun.id) onOpenHistory(receipt.testRun);
    },
  });
  const startFailureCode = pushDatasetErrorCode(start.error);
  const startAction = surface === 'launch' ? (
    <>
      <PushButton
        size="small"
        appearance="primary"
        disabled={!canStart || start.isPending}
        onClick={() => start.mutate()}
      >
        {start.isPending ? 'Запускаем…' : 'Запустить Golden-проверку'}
      </PushButton>
      {!canStart && (
        <span>Для запуска требуется право управления Golden-наборами.</span>
      )}
      {start.isError && (
        <span role="alert">
          Не удалось запустить повторную проверку. Рабочая ревизия не изменена;
          обновите страницу и повторите действие.
          {startFailureCode && <> Код: <code>{startFailureCode}</code>.</>}
        </span>
      )}
    </>
  ) : null;
  if (revisions.isLoading || runs.isLoading) {
    return <div className={styles.runMessage} role="status">Проверяем состояние рабочей ревизии…</div>;
  }
  if (revisions.isError || runs.isError) {
    return (
      <PushFeedbackBanner
        intent="warning"
        title="Статус рабочей ревизии недоступен"
        data-working-revision-state="UNAVAILABLE"
      >
        Сертифицированный Golden-снимок не изменён. Повторите загрузку перед новым запуском.
      </PushFeedbackBanner>
    );
  }
  if (surface === 'launch') {
    return (
      <PushFeedbackBanner
        intent="info"
        title="Запуск только через Golden working lifecycle"
      >
        Используется закреплённый evaluator рабочей ревизии; общий профиль,
        произвольная версия и generic-запуск здесь недоступны.
        {startAction}
      </PushFeedbackBanner>
    );
  }
  if (!snapshot) {
    return (
      <PushFeedbackBanner
        intent="warning"
        title="Рабочая ревизия требует проверки"
        data-working-revision-state="SNAPSHOT_REQUIRED"
      >
        Значения r{dataset.revision} ещё не входят в сертифицированный Golden-снимок.
        При запуске будет создана отдельная неизменяемая ревизия; опубликованный
        результат останется прежним.
        {startAction}
        {surface === 'summary' && <PushButton size="small" appearance="subtle" onClick={onOpenLaunch}>
          Открыть запуск
        </PushButton>}
      </PushFeedbackBanner>
    );
  }
  if (!run) {
    return (
      <PushFeedbackBanner
        intent="warning"
        title="Снимок создан, проверка не запускалась"
        data-working-revision-state="RUN_REQUIRED"
      >
        Неизменяемая ревизия r{snapshot.revisionNumber} содержит рабочие значения,
        но ещё не имеет результата закреплённой проверки.
        {startAction}
        {surface === 'summary' && <PushButton size="small" appearance="subtle" onClick={onOpenLaunch}>
          Открыть параметры запуска
        </PushButton>}
      </PushFeedbackBanner>
    );
  }
  const active = run.status === 'PREPARING' || run.status === 'RUNNING';
  const gatePassed = gate.data?.state === 'READINESS_PASSED';
  const gateFailed = gate.data?.state === 'READINESS_FAILED';
  const gatePending = !active && !gatePassed && !gateFailed;
  const readiness = gate.data?.readiness;
  const successor = gate.data?.successor;
  const successorFailed = successor?.state === 'CONTROL_FAILED'
    || successor?.state === 'FAILED';
  const successorReleased = successor?.state === 'RELEASED';
  const successorPassed = successor?.state === 'CONTROL_PASSED';
  const successorRunning = successor?.state === 'CONTROL_PREPARING'
    || successor?.state === 'CONTROL_RUNNING';
  const successorTitle = successorReleased
    ? 'Новая Golden-ревизия опубликована'
    : successorPassed
      ? 'Независимый контроль пройден'
      : successorFailed
        ? 'Независимый контроль не пройден'
        : successorRunning
          ? 'Независимый контроль выполняется'
          : successor?.state === 'CONTROL_PENDING'
            ? 'Кандидат зафиксирован, контроль ожидает запуска'
            : null;
  return (
    <PushFeedbackBanner
      intent={successorFailed || gateFailed ? 'error'
        : successorReleased || successorPassed ? 'success' : 'info'}
      title={successorTitle ?? (gatePassed
        ? 'Проверка готовности рабочей ревизии пройдена'
        : gateFailed
          ? 'Рабочая ревизия не прошла проверку готовности'
          : active
            ? 'Проверка рабочей ревизии выполняется'
            : 'Фиксируем итог проверки рабочей ревизии')}
      data-working-revision-state={successor?.state ?? (gatePassed
        ? 'READINESS_PASSED'
        : gateFailed
          ? 'READINESS_FAILED'
          : active
            ? 'RUNNING'
            : 'GATE_PENDING')}
      data-working-revision-run-id={run.id}
    >
      <div className={styles.runMessage}>
        <span>
          {RUN_STATUS_LABELS[run.status]} · обработано {run.completedItemCount} из {run.itemCount}.
        </span>
        <progress
          className={styles.goldenPipelineMeter}
          value={run.completedItemCount}
          max={run.itemCount || 1}
          aria-label={`Повторная проверка ${evaluatorCode}: ${run.completedItemCount} из ${run.itemCount}`}
        />
      </div>
      <div className={styles.goldenPipelineMeta}>
        <span>Проверка: <code>{evaluatorCode}</code></span>
        <span>Версия: <code>{evaluatorVersionId}</code></span>
        <span>Обновлено: {formatDateTime(run.updatedAt)}</span>
        {(gate.data?.failureCode ?? run.failureCode) && (
          <span>Код причины: <code>{gate.data?.failureCode ?? run.failureCode}</code></span>
        )}
      </div>
      {readiness && (
        <div className={styles.goldenPipelineMeta}>
          <span>Неизменяемые: {readiness.immutableItems} из {readiness.requiredItems}</span>
          <span>Размеченные: {readiness.labeledItems}</span>
          <span>Проверенные: {readiness.evaluatedItems}</span>
          <span>Точные совпадения: {readiness.exactDecisionMatches}</span>
        </div>
      )}
      {successor && (
        <div className={styles.goldenPipelineMeta}>
          <span>Кандидат: <code>{successor.id}</code></span>
          <span>Этап: {successorTitle}</span>
          <span>Обновлено: {formatDateTime(successor.updatedAt)}</span>
          {successor.failureCode && (
            <span>Код причины: <code>{successor.failureCode}</code></span>
          )}
          {successor.releaseHash && (
            <span>Хеш публикации: <code>{successor.releaseHash}</code></span>
          )}
        </div>
      )}
      {successorReleased
        ? 'Опубликована именно проверенная рабочая ревизия после независимого контроля.'
        : successorPassed
          ? 'Контроль пройден; сервер завершает атомарную публикацию этой ревизии.'
          : successorFailed
            ? 'Прежняя Golden-ревизия не изменена; отрицательный результат сохранён в БД.'
            : successorRunning
              ? 'Прежняя Golden-ревизия остаётся неизменной до решения по контролю.'
              : successor?.state === 'CONTROL_PENDING'
                ? 'Версионированный кандидат сохранён в БД. До независимого контроля публикации нет.'
                : gatePassed
                  ? 'Рабочая ревизия готова к независимому контролю, но ещё не опубликована.'
        : gateFailed
          ? 'Опубликованный Golden-набор не изменён. Исправьте рабочую ревизию и запустите новую проверку.'
          : gatePending
            ? 'Сервер сохраняет проверяемый итог в БД. Опубликованный Golden-набор не изменён.'
            : 'Завершение прогона не публикует Golden-набор автоматически.'}
      <PushButton size="small" appearance="subtle" onClick={() => onOpenHistory(run)}>
        Открыть прогон
      </PushButton>
    </PushFeedbackBanner>
  );
};

export const PushDatasetsPage: React.FC = () => {
  const { navigate, pathname, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedDatasetState = useMemo(
    () => {
      const parameters = new URLSearchParams(search);
      return {
        projectId: parameters.get('projectId') ?? '',
        query: parameters.get('q') ?? '',
        revision: parameters.get('revision') ?? '',
      };
    },
    [search],
  );
  const requestedProjectId = requestedDatasetState.projectId;
  const [requestedWorkspaceTab, setRequestedWorkspaceTab] = useState(datasetSectionFromHash);
  useEffect(() => {
    let frame = 0;
    const sync = (event?: Event) => {
      setRequestedWorkspaceTab(datasetSectionFromHash());
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => document.getElementById(
        `push-dataset-section-${datasetSectionFromHash()}`,
      )?.scrollIntoView?.({
        block: 'start',
        behavior: event && !window.matchMedia('(prefers-reduced-motion: reduce)').matches
          ? 'smooth' : 'auto',
      }));
    };
    sync();
    window.addEventListener('hashchange', sync);
    window.addEventListener('popstate', sync);
    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener('hashchange', sync);
      window.removeEventListener('popstate', sync);
    };
  }, [pathname]);
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [query, setQuery] = useState(requestedDatasetState.query);
  const datasetRouteState = useMemo(() => ({
    query,
    revision: requestedDatasetState.revision,
  }), [query, requestedDatasetState.revision]);
  const [showCreate, setShowCreate] = useState(false);
  const [editingDataset, setEditingDataset] = useState<PushDatasetSummary | null>(null);
  const [editingItem, setEditingItem] = useState<PushDatasetItem | null>(null);
  const [selection, setSelection] = useState<DatasetSelection | null>(null);
  const [selectionResetToken, setSelectionResetToken] = useState(0);
  const handleRunSelected = useCallback((run: PushDatasetTestRun | null) => {
    setSelection(run ? { kind: 'run', run } : null);
  }, []);
  const handlePreparationCallSelected = useCallback((entry: PushGoldenInference | null) => {
    setSelection(entry ? { kind: 'preparation', entry } : null);
  }, []);
  const createPanelId = useId();
  const createTriggerRef = useRef<HTMLButtonElement>(null);
  const restoreCreateFocusRef = useRef(false);
  const route = useMemo(() => matchPushDatasetRoute(pathname), [pathname]);
  const routeDatasetId = route?.kind === 'dataset' || route?.kind === 'item'
    ? route.datasetId
    : '';

  const closeSelection = useCallback((focus?: { kind: DatasetSelection['kind']; id: string }) => {
    setSelection(null);
    setSelectionResetToken(value => value + 1);
    requestAnimationFrame(() => {
      if (!focus) return;
      const trigger = Array.from(document.querySelectorAll<HTMLElement>(
        `[data-dataset-selection-trigger="${focus.kind}"]`,
      )).find(element => element.dataset.datasetSelectionId === focus.id);
      trigger?.focus({ preventScroll: true });
    });
  }, []);

  const closeCreatePanel = useCallback(() => {
    setShowCreate(false);
    setEditingDataset(null);
    if (route?.kind === 'dataset' && editingItem) {
      const item = editingItem;
      setEditingItem(null);
      setSelection({ kind: 'item', item });
      return;
    }
    restoreCreateFocusRef.current = true;
    setEditingItem(null);
    closeSelection();
  }, [closeSelection, editingItem, route?.kind]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const datasets = useQuery({
    queryKey: pushQualityKeys.datasets(projectId),
    queryFn: () => listPushDatasetsMvp(projectId),
    enabled: Boolean(projectId && route?.kind === 'catalog'),
    ...pushIdentityQuery,
  });
  const goldenCatalog = useQuery({
    queryKey: ['push-quality-golden-datasets-current', projectId],
    queryFn: () => listCurrentPushGoldenDatasets(projectId),
    enabled: Boolean(
      projectId && (route?.kind === 'dataset' || route?.kind === 'item'),
    ),
    retry: false,
    refetchInterval: query => goldenPipelinePollInterval(
      query.state.data?.progress,
    ),
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const catalogGoldenProgress = datasets.data?.goldenProgramProgress ?? null;
  const goldenProgramId = catalogGoldenProgress?.programId
    ?? goldenCatalog.data?.progress.programId
    ?? '';
  const goldenPipelineRun = useQuery({
    queryKey: [
      'push-quality-golden-pipeline-run-current',
      projectId,
      goldenProgramId,
    ],
    queryFn: ({ signal }) => getCurrentPushGoldenPipelineRunOrNull(
      projectId, goldenProgramId, signal,
    ),
    enabled: Boolean(projectId && goldenProgramId),
    retry: false,
    refetchInterval: query => query.state.data?.status === 'RUNNING'
      ? 3_000
      : false,
    refetchIntervalInBackground: false,
    ...pushIdentityQuery,
  });
  const goldenPipelineHistory = useQuery({
    queryKey: [
      'push-quality-golden-pipeline-run-history',
      projectId,
      goldenProgramId,
      goldenPipelineRun.data?.id ?? '',
      goldenPipelineRun.data?.status ?? '',
    ],
    queryFn: ({ signal }) => listPushGoldenPipelineRunHistory(
      projectId, goldenProgramId, 25, signal,
    ),
    enabled: Boolean(projectId && goldenProgramId),
    retry: false,
    ...pushIdentityQuery,
  });
  const datasetDetails = useQuery({
    queryKey: pushQualityKeys.dataset(projectId, routeDatasetId),
    queryFn: () => getPushDatasetMvp(projectId, routeDatasetId),
    enabled: Boolean(projectId && routeDatasetId),
    ...pushIdentityQuery,
  });
  const goldenDatasetDetails = useQuery({
    queryKey: ['push-quality-golden-dataset', projectId, routeDatasetId],
    queryFn: () => getPushGoldenDatasetOrNull(projectId, routeDatasetId),
    enabled: Boolean(
      projectId && routeDatasetId
        && (route?.kind === 'dataset' || route?.kind === 'item'),
    ),
    retry: false,
    ...pushIdentityQuery,
  });
  const currentGoldenDataset = goldenDatasetDetails.data ?? null;
  const activeWorkspaceTab = requestedWorkspaceTab === 'lifecycle'
    && !currentGoldenDataset
    ? 'overview'
    : requestedWorkspaceTab;
  const goldenCapabilities = useQuery({
    queryKey: ['push-golden-release-capabilities', projectId],
    queryFn: ({ signal }) => getPushEvaluatorQualityRuntimeCapabilities(
      projectId,
      signal,
    ),
    enabled: Boolean(projectId && (currentGoldenDataset || route?.kind === 'catalog')),
    retry: false,
    staleTime: 30_000,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      const parameters = new URLSearchParams(search);
      parameters.set('projectId', next);
      const serialized = parameters.toString();
      replace(`${pathname}${serialized ? `?${serialized}` : ''}${window.location.hash}`);
    }
  }, [
    pathname,
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    search,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    setQuery(requestedDatasetState.query);
  }, [requestedDatasetState.query]);

  useEffect(() => {
    setShowCreate(false);
    setEditingDataset(null);
    setEditingItem(null);
    setSelection(null);
    setSelectionResetToken(value => value + 1);
  }, [pathname]);

  useEffect(() => {
    if (showCreate || editingDataset || editingItem || !restoreCreateFocusRef.current) return;
    restoreCreateFocusRef.current = false;
    createTriggerRef.current?.focus({ preventScroll: true });
  }, [editingDataset, editingItem, showCreate]);

  const currentDataset = routeDatasetId
    ? datasetDetails.data ?? null
    : null;
  const currentItem = route?.kind === 'item'
    ? currentDataset?.items.find(item => item.id === route.itemId) ?? null
    : null;
  const currentRouteItem = route?.kind === 'item'
    && selection?.kind === 'item'
    && selection.item.id === route.itemId
    ? selection.item
    : currentItem;

  const createDataset = useMutation({
    mutationFn: (input: Parameters<typeof createPushDatasetMvp>[1]) => (
      createPushDatasetMvp(projectId, input)
    ),
    onSuccess: (created) => {
      queryClient.setQueryData<PushDatasetCatalog>(
        pushQualityKeys.datasets(projectId),
        current => updateCatalogDatasets(current, datasets => [
          toDatasetSummary(created),
          ...datasets.filter(dataset => dataset.id !== created.id),
        ]),
      );
      queryClient.setQueryData(
        pushQualityKeys.dataset(projectId, created.id),
        created,
      );
      setShowCreate(false);
      navigate(pushDatasetHref(projectId, created.id, datasetRouteState));
    },
  });
  const updateDatasetMutation = useMutation({
    mutationFn: ({
      dataset,
      input,
    }: {
      dataset: PushDatasetSummary;
      input: Parameters<typeof updatePushDatasetMvp>[3];
    }) => updatePushDatasetMvp(
      projectId,
      dataset.id,
      dataset.revision,
      input,
    ),
    onSuccess: (updated) => {
      queryClient.setQueryData<PushDatasetCatalog>(
        pushQualityKeys.datasets(projectId),
        current => updateCatalogDatasets(current, datasets => datasets.map(dataset => (
          dataset.id === updated.id ? updated : dataset
        ))),
      );
      queryClient.setQueryData<PushDataset | null>(
        pushQualityKeys.dataset(projectId, updated.id),
        current => current ? { ...current, ...updated } : current,
      );
      restoreCreateFocusRef.current = true;
      setEditingDataset(null);
      setShowCreate(false);
    },
  });
  const deleteDatasetMutation = useMutation({
    mutationFn: (dataset: PushDatasetSummary) => deletePushDatasetMvp(
      projectId,
      dataset.id,
      dataset.revision,
    ),
    onSuccess: (_result, deleted) => {
      queryClient.setQueryData<PushDatasetCatalog>(
        pushQualityKeys.datasets(projectId),
        current => updateCatalogDatasets(
          current,
          datasets => datasets.filter(dataset => dataset.id !== deleted.id),
        ),
      );
      queryClient.removeQueries({
        queryKey: pushQualityKeys.dataset(projectId, deleted.id),
      });
    },
  });
  const createItem = useMutation({
    mutationFn: (input: Parameters<typeof createPushDatasetItemMvp>[2]) => {
      if (!currentDataset) throw new Error('Датасет не найден');
      return createPushDatasetItemMvp(projectId, currentDataset, input);
    },
    onSuccess: async (created) => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.dataset(projectId, created.datasetId),
          exact: true,
        }),
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.datasets(projectId),
          exact: true,
        }),
      ]);
      setShowCreate(false);
      setEditingItem(null);
      setSelection({ kind: 'item', item: created });
    },
  });
  const updateItemMutation = useMutation({
    mutationFn: ({
      item,
      input,
    }: {
      item: PushDatasetItem;
      input: Parameters<typeof updatePushDatasetItemMvp>[3];
    }) => {
      if (!currentDataset) throw new Error('Датасет не найден');
      return updatePushDatasetItemMvp(
        projectId,
        currentDataset,
        item,
        input,
      );
    },
    onSuccess: async (updated) => {
      setEditingItem(null);
      setShowCreate(false);
      setSelection({ kind: 'item', item: updated });
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.dataset(projectId, updated.datasetId),
        }),
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.datasets(projectId),
        }),
      ]);
    },
  });
  const deleteItemMutation = useMutation({
    mutationFn: (item: PushDatasetItem) => {
      if (!currentDataset) throw new Error('Датасет не найден');
      return deletePushDatasetItemMvp(
        projectId,
        currentDataset.id,
        item.id,
        currentDataset.revision,
      );
    },
    onSuccess: async (_result, deleted) => {
      if (!currentDataset) return;
      closeSelection();
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.dataset(projectId, currentDataset.id),
        }),
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.datasets(projectId),
        }),
      ]);
      navigate(`${pushDatasetHref(
        projectId,
        currentGoldenDataset?.id ?? deleted.datasetId,
        datasetRouteState,
      )}#push-dataset-section-items`);
    },
  });
  const itemReviewMutation = useMutation({
    mutationFn: (action:
      | { kind: 'label'; item: PushDatasetItem }
      | { kind: 'review'; item: PushDatasetItem; decision: PushDatasetReviewDecision; reasonCode: string }
      | { kind: 'adjudicate'; item: PushDatasetItem; reasonCode: string }
    ) => {
      if (!currentDataset) throw new Error('Датасет не найден');
      const context = { id: currentDataset.id, revision: currentDataset.revision };
      if (action.kind === 'label') {
        return labelPushDatasetItemMvp(projectId, context, action.item.id);
      }
      if (action.kind === 'review') {
        return reviewPushDatasetItemMvp(
          projectId, context, action.item.id, action.decision, action.reasonCode,
        );
      }
      return adjudicatePushDatasetItemMvp(
        projectId, context, action.item.id, action.reasonCode,
      );
    },
    onSuccess: (updatedDataset, action) => {
      queryClient.setQueryData<PushDataset | null>(
        pushQualityKeys.dataset(projectId, updatedDataset.id),
        updatedDataset,
      );
      queryClient.setQueryData<PushDatasetCatalog>(
        pushQualityKeys.datasets(projectId),
        current => updateCatalogDatasets(current, rows => rows.map(row => (
          row.id === updatedDataset.id ? toDatasetSummary(updatedDataset) : row
        ))),
      );
      const refreshedItem = updatedDataset.items.find(value => (
        value.id === action.item.id
      ));
      if (refreshedItem) {
        setSelection(current => current?.kind === 'item'
          && current.item.id === refreshedItem.id
          ? { kind: 'item', item: refreshedItem }
          : current);
      }
    },
  });

  const reloadCurrentDatasetAfterConflict = useCallback(async () => {
    const refreshed = await datasetDetails.refetch();
    const dataset = refreshed.data ?? null;
    if (!dataset) return;

    const summary = toDatasetSummary(dataset);
    setEditingDataset(current => current?.id === summary.id ? summary : current);
    setEditingItem(current => {
      if (!current) return current;
      return dataset.items.find(item => item.id === current.id) ?? current;
    });
    setSelection(current => {
      if (!current || (current.kind !== 'item' && current.kind !== 'create-item')
        || !current.item) return current;
      const item = dataset.items.find(value => value.id === current.item?.id);
      return item ? { ...current, item } : current;
    });
    updateDatasetMutation.reset();
    updateItemMutation.reset();
    itemReviewMutation.reset();
  }, [datasetDetails, itemReviewMutation, updateDatasetMutation, updateItemMutation]);

  const reloadCatalogAfterConflict = useCallback(async () => {
    await datasets.refetch();
    updateDatasetMutation.reset();
  }, [datasets, updateDatasetMutation]);

  const changeProject = useCallback((next: string) => {
    setProjectId(next);
    setStoredProjectId(next || null);
    navigate(pushDatasetCatalogHref(next));
  }, [navigate, setStoredProjectId]);
  const updateQuery = useCallback((nextQuery: string) => {
    setQuery(nextQuery);
    const parameters = new URLSearchParams(search);
    if (projectId) parameters.set('projectId', projectId);
    else parameters.delete('projectId');
    if (nextQuery) parameters.set('q', nextQuery);
    else parameters.delete('q');
    const serialized = parameters.toString();
    replace(`${pathname}${serialized ? `?${serialized}` : ''}${window.location.hash}`);
  }, [pathname, projectId, replace, search]);
  const openDataset = useCallback((dataset: DatasetCatalogRow) => {
    navigate(pushDatasetHref(projectId, dataset.id, datasetRouteState));
  }, [datasetRouteState, navigate, projectId]);
  const changeWorkspaceTab = useCallback((tab: DatasetWorkspaceTab) => {
    const params = new URLSearchParams(search);
    if (projectId) params.set('projectId', projectId);
    params.delete('tab');
    setRequestedWorkspaceTab(tab);
    navigate(`${pathname}?${params.toString()}#push-dataset-section-${tab}`);
    const target = document.getElementById(`push-dataset-section-${tab}`);
    target?.scrollIntoView?.({
      block: 'start',
      behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches
        ? 'auto' : 'smooth',
    });
    target?.focus({ preventScroll: true });
  }, [navigate, pathname, projectId, search]);
  const openDatasetCreatePanel = useCallback(() => {
    createDataset.reset();
    updateDatasetMutation.reset();
    setEditingDataset(null);
    setShowCreate(true);
  }, [createDataset, updateDatasetMutation]);
  const openItemCreatePanel = useCallback(() => {
    createItem.reset();
    updateItemMutation.reset();
    itemReviewMutation.reset();
    updateDatasetMutation.reset();
    setEditingDataset(null);
    setEditingItem(null);
    setShowCreate(true);
    setSelection({ kind: 'create-item', item: null });
  }, [createItem, itemReviewMutation, updateDatasetMutation, updateItemMutation]);
  const editSelectedItem = useCallback((item: PushDatasetItem) => {
    createItem.reset();
    updateItemMutation.reset();
    itemReviewMutation.reset();
    updateDatasetMutation.reset();
    setShowCreate(false);
    setEditingDataset(null);
    setEditingItem(item);
    setSelection({ kind: 'create-item', item });
  }, [createItem, itemReviewMutation, updateDatasetMutation, updateItemMutation]);
  const editDataset = useCallback((dataset: PushDatasetSummary) => {
    createDataset.reset();
    updateDatasetMutation.reset();
    setShowCreate(false);
    setEditingItem(null);
    setSelection(null);
    setEditingDataset(dataset);
  }, [createDataset, updateDatasetMutation]);
  const deleteDataset = useCallback(async (dataset: PushDatasetSummary) => {
    deleteDatasetMutation.reset();
    const confirmed = await confirmAction({
      title: `Удалить датасет «${dataset.name}»?`,
      message: 'Датасет и его примеры станут недоступны в каталоге. '
        + 'Это действие нельзя отменить через интерфейс.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    });
    if (!confirmed) return;
    try {
      await deleteDatasetMutation.mutateAsync(dataset);
    } catch {
      // Ошибка остаётся в mutation state и показывается рядом с каталогом.
    }
  }, [deleteDatasetMutation]);
  const deleteItem = useCallback(async (item: PushDatasetItem) => {
    deleteItemMutation.reset();
    const golden = Boolean(currentGoldenDataset);
    const confirmed = await confirmAction({
      title: `Удалить ${golden ? 'значение' : 'пример'} «${item.title}»?`,
      message: golden
        ? 'Значение станет недоступно в рабочей ревизии датасета. Исторические ревизии и результаты прогонов не изменятся.'
        : 'Пример станет недоступен в рабочей ревизии датасета. Исторические ревизии и результаты прогонов не изменятся.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    });
    if (!confirmed) return;
    try {
      await deleteItemMutation.mutateAsync(item);
    } catch {
      // Ошибка остаётся в mutation state и показывается в карточке примера.
    }
  }, [currentGoldenDataset, deleteItemMutation]);
  const hrefForDataset = useCallback((dataset: DatasetCatalogRow) => (
    pushDatasetHref(projectId, dataset.id, datasetRouteState)
  ), [datasetRouteState, projectId]);
  const openItem = useCallback((item: PushDatasetItem) => {
    itemReviewMutation.reset();
    setShowCreate(false);
    setEditingItem(null);
    setSelection({ kind: 'item', item });
  }, [itemReviewMutation]);
  const hrefForItem = useCallback((item: PushDatasetItem) => (
    currentDataset
      ? pushDatasetItemHref(projectId, routeDatasetId, item.id, datasetRouteState)
      : '#'
  ), [currentDataset, datasetRouteState, projectId, routeDatasetId]);

  const pageTitle = route?.kind === 'item'
    ? currentRouteItem?.title
      ?? (currentGoldenDataset ? 'Значение датасета' : 'Пример датасета')
    : route?.kind === 'dataset'
      ? currentGoldenDataset
        ? `Golden-набор · ${currentGoldenDataset.evaluatorCode}`
        : currentDataset?.name ?? 'Датасет'
      : 'Датасеты';
  const activeMutationError =
    editingItem
      ? updateItemMutation.error
      : editingDataset
        ? updateDatasetMutation.error
        : createDataset.error ?? createItem.error;
  const createError = createErrorMessage(activeMutationError);
  const hasRevisionConflict = isDatasetRevisionConflict(activeMutationError);
  const deleteError = createErrorMessage(deleteDatasetMutation.error);
  const deleteItemError = createErrorMessage(deleteItemMutation.error);
  const reviewActionError = itemReviewErrorMessage(itemReviewMutation.error);
  const hasReviewActionRevisionConflict = isDatasetRevisionConflict(itemReviewMutation.error);
  const hasDeleteDatasetConflict = isDatasetRevisionConflict(deleteDatasetMutation.error);
  const hasDeleteItemConflict = isDatasetRevisionConflict(deleteItemMutation.error);
  const invalidRoute = route === null;

  const selectionRail = route?.kind === 'dataset' && selection ? (
    selection.kind === 'item' && currentDataset ? (
      <DatasetItemSelectionRail
        dataset={currentDataset}
        item={selection.item}
        entityLabel={currentGoldenDataset ? 'значение' : 'пример'}
        onEdit={editSelectedItem}
        onDelete={item => void deleteItem(item)}
        reviewBusy={itemReviewMutation.isPending}
        reviewError={reviewActionError}
        hasReviewRevisionConflict={hasReviewActionRevisionConflict}
        onLabel={item => itemReviewMutation.mutate({ kind: 'label', item })}
        onReview={(item, decision, reasonCode) => itemReviewMutation.mutate({
          kind: 'review', item, decision, reasonCode,
        })}
        onAdjudicate={(item, reasonCode) => itemReviewMutation.mutate({
          kind: 'adjudicate', item, reasonCode,
        })}
        onReloadAfterReviewConflict={reloadCurrentDatasetAfterConflict}
        error={deleteItemError}
        hasRevisionConflict={hasDeleteItemConflict}
        onReloadAfterConflict={reloadCurrentDatasetAfterConflict}
        onClose={() => closeSelection({ kind: 'item', id: selection.item.id })}
      />
    ) : selection.kind === 'create-item' && currentDataset ? (
      <DatasetItemEditorRail
        projectId={projectId}
        panelId={createPanelId}
        item={selection.item}
        subject={currentDataset.subject}
        busy={selection.item ? updateItemMutation.isPending : createItem.isPending}
        entityLabel={currentGoldenDataset ? 'значение' : 'пример'}
        boundEvaluatorCode={currentDataset.purpose === 'HELD_OUT'
          ? currentDataset.targetEvaluatorCode
          : currentGoldenDataset?.evaluatorCode}
        requireBoundEvaluatorExpectation={currentDataset.purpose === 'HELD_OUT'}
        error={createError}
        hasRevisionConflict={hasRevisionConflict}
        onCancel={closeCreatePanel}
        onCreate={input => {
          if (selection.item) {
            const { labelStatus: _labelStatus, ...editableInput } = input;
            updateItemMutation.mutate({ item: selection.item, input: editableInput });
          } else {
            if (!input.labelStatus) return;
            createItem.mutate({ ...input, labelStatus: input.labelStatus });
          }
        }}
        onReloadAfterConflict={reloadCurrentDatasetAfterConflict}
      />
    ) : selection.kind === 'run' ? (
      <DatasetRunSelectionRail
        projectId={projectId}
        run={selection.run}
        goldenEvaluatorCode={currentGoldenDataset?.evaluatorCode}
        onClose={() => closeSelection({ kind: 'run', id: selection.run.id })}
      />
    ) : selection.kind === 'preparation' ? (
      <DatasetPreparationSelectionRail
        projectId={projectId}
        entry={selection.entry}
        canReadPayloads={goldenCapabilities.data?.canCurateGolden === true}
        onClose={() => closeSelection({ kind: 'preparation', id: selection.entry.id })}
      />
    ) : null
  ) : null;

  const actions = route?.kind === 'catalog' ? (
    <PushButton
        ref={createTriggerRef}
        appearance="primary"
        className={styles.primaryAction}
        icon={<Plus />}
        disabled={!projectId}
        aria-controls={showCreate ? createPanelId : undefined}
        aria-expanded={showCreate}
        onClick={() => {
          if (showCreate && !editingDataset) {
            closeCreatePanel();
            return;
          }
          openDatasetCreatePanel();
        }}
      >
        Новый датасет
      </PushButton>
  ) : route?.kind === 'dataset' && currentDataset ? (
    <div className={styles.itemPageActions}>
      {currentGoldenDataset ? (
        <PushButton
          appearance="subtle"
          icon={<Pencil size={16} aria-hidden="true" />}
          onClick={() => changeWorkspaceTab('lifecycle')}
        >
          Управление жизненным циклом
        </PushButton>
      ) : (
        <PushButton
          appearance="subtle"
          icon={<Pencil size={16} aria-hidden="true" />}
          aria-controls={editingDataset ? createPanelId : undefined}
          aria-expanded={Boolean(editingDataset)}
          onClick={() => {
            if (editingDataset) {
              closeCreatePanel();
            } else {
              editDataset(currentDataset);
            }
          }}
        >
          Настроить набор
        </PushButton>
      )}
      <PushButton
        ref={createTriggerRef}
        appearance="primary"
        className={styles.primaryAction}
        icon={<Plus />}
        aria-controls={showCreate || editingItem ? createPanelId : undefined}
        aria-expanded={showCreate || Boolean(editingItem)}
        onClick={() => {
          createItem.reset();
          updateItemMutation.reset();
          if (showCreate || editingItem) {
            closeCreatePanel();
          } else {
            openItemCreatePanel();
          }
        }}
      >
        {currentGoldenDataset ? 'Добавить значение' : 'Добавить пример'}
      </PushButton>
    </div>
  ) : route?.kind === 'dataset' && currentGoldenDataset ? (
    <PushButton
      appearance="primary"
      className={styles.primaryAction}
      icon={<Plus />}
      disabled
      title="Рабочая ревизия загружается или недоступна"
    >
      Добавить значение
    </PushButton>
  ) : route?.kind === 'item' && currentRouteItem ? (
    <div className={styles.itemPageActions}>
      <PushButton
        ref={createTriggerRef}
        appearance="subtle"
        icon={<Pencil size={16} />}
        title="Изменить значение датасета"
        aria-controls={editingItem ? createPanelId : undefined}
        aria-expanded={Boolean(editingItem)}
        onClick={() => {
          updateItemMutation.reset();
          setEditingItem(value => value ? null : currentRouteItem);
        }}
      >
        {currentGoldenDataset ? 'Редактировать значение' : 'Редактировать пример'}
      </PushButton>
      <PushButton
        appearance="subtle"
        icon={<Trash2 size={16} />}
        disabled={deleteItemMutation.isPending}
        onClick={() => void deleteItem(currentRouteItem)}
      >
        {currentGoldenDataset ? 'Удалить значение' : 'Удалить пример'}
      </PushButton>
    </div>
  ) : undefined;

  return (
    <PushQualitySectionShell
      activeSection="datasets"
      projectId={projectId}
      onProjectChange={changeProject}
      title={pageTitle}
      actions={actions}
      contextNavigation={route?.kind === 'dataset' ? {
        kind: 'anchors',
        ariaLabel: 'Разделы датасета',
        selectedValue: activeWorkspaceTab,
        items: DATASET_WORKSPACE_TABS
          .filter(tab => currentGoldenDataset || !tab.goldenOnly)
          .map(tab => ({ ...tab, panelId: `push-dataset-section-${tab.id}` })),
        onSelect: id => {
          if (isDatasetWorkspaceTab(id)) changeWorkspaceTab(id);
        },
      } : undefined}
      navigationActions={route?.kind === 'item' && currentDataset ? (
        <PushButton
          as="a"
          appearance="subtle"
          icon={<ArrowLeft />}
          href={pushDatasetHref(projectId, routeDatasetId, datasetRouteState)}
        >
          {currentGoldenDataset ? 'К значениям' : 'К примерам'}
        </PushButton>
      ) : undefined}
      breadcrumbFileName={route?.kind === 'item' ? currentDataset?.name : undefined}
      breadcrumbFileHref={route?.kind === 'item' && currentDataset
        ? pushDatasetHref(projectId, routeDatasetId, datasetRouteState)
        : undefined}
    >
      <main className={`${styles.workspace} ${
        route?.kind === 'catalog' || route?.kind === 'dataset'
          ? styles.tablePageWorkspace
          : ''
      } ${route?.kind === 'catalog' || route?.kind === 'dataset' ? styles.catalogPageWorkspace : ''}`}>
        {route?.kind === 'item' && <DatasetMvpNotice />}
        {editingItem && route?.kind === 'item' && currentDataset && currentItem && (
          <ItemCreatePanel
            key={editingItem.id}
            panelId={createPanelId}
            busy={updateItemMutation.isPending}
            item={editingItem}
            subject={currentDataset.subject}
            entityLabel={currentGoldenDataset ? 'значение' : 'пример'}
            boundEvaluatorCode={currentGoldenDataset?.evaluatorCode}
            error={createError}
            hasRevisionConflict={hasRevisionConflict}
            onCancel={closeCreatePanel}
            onCreate={input => updateItemMutation.mutate({
              item: editingItem,
              input,
            })}
            onReloadAfterConflict={reloadCurrentDatasetAfterConflict}
          />
        )}
        {editingDataset && route?.kind === 'dataset' && currentDataset
          && !currentGoldenDataset && (
          <DatasetCreatePanel
            key={editingDataset.id}
            projectId={projectId}
            panelId={createPanelId}
            busy={updateDatasetMutation.isPending}
            dataset={editingDataset}
            error={createError}
            hasRevisionConflict={hasRevisionConflict}
            onCancel={closeCreatePanel}
            onCreate={input => updateDatasetMutation.mutate({
              dataset: editingDataset,
              input: { name: input.name, description: input.description },
            })}
            onReloadAfterConflict={reloadCurrentDatasetAfterConflict}
          />
        )}
        {route?.kind === 'item' && deleteItemError && (
          <PushFeedbackBanner
            intent="error"
            title={currentGoldenDataset
              ? 'Не удалось удалить значение'
              : 'Не удалось удалить пример'}
          >
            {deleteItemError}
          </PushFeedbackBanner>
        )}
        {route?.kind === 'item' && deleteItemError && hasDeleteItemConflict && (
          <DatasetConflictRecovery onReload={reloadCurrentDatasetAfterConflict} />
        )}
        {projects.isLoading ? (
          <div className={styles.asyncState} role="status">Загружаем проекты…</div>
        ) : projects.isError ? (
          <div className={styles.asyncState} role="alert">
            Не удалось загрузить проекты. <PushButton size="small" onClick={() => void projects.refetch()}>Повторить</PushButton>
          </div>
        ) : !projectId ? (
          <PushPageState
            className={styles.emptyState}
            kind="empty"
            variant="compact"
            title="Выберите проект"
            description="Датасеты создаются отдельно для каждого проекта."
          />
        ) : invalidRoute ? (
          <PushPageState
            className={styles.emptyState}
            kind="empty"
            variant="compact"
            title="Некорректная ссылка"
            description="Откройте каталог датасетов и выберите нужный набор."
          />
        ) : route.kind === 'catalog' ? (
          <PushAsyncState
            resource={datasets}
            label="датасеты проекта"
            className={`${styles.resourceState} ${styles.catalogResourceState}`}
          >
            {(loaded) => (
              <Catalog
                information={<>
                  <DatasetMvpNotice />
                  {deleteError && (
                    <>
                      <PushFeedbackBanner intent="error" title="Не удалось удалить датасет">
                        {deleteError}
                      </PushFeedbackBanner>
                      {hasDeleteDatasetConflict && (
                        <DatasetConflictRecovery onReload={reloadCatalogAfterConflict} />
                      )}
                    </>
                  )}
                  {(showCreate || editingDataset) && (
                    <DatasetCreatePanel
                      key={editingDataset?.id ?? 'new-dataset'}
                      projectId={projectId}
                      panelId={createPanelId}
                      busy={editingDataset ? updateDatasetMutation.isPending : createDataset.isPending}
                      dataset={editingDataset}
                      error={createError}
                      hasRevisionConflict={hasRevisionConflict}
                      onCancel={closeCreatePanel}
                      onCreate={input => {
                        if (editingDataset) {
                          updateDatasetMutation.mutate({
                            dataset: editingDataset,
                            input: { name: input.name, description: input.description },
                          });
                        } else if ('purpose' in input) {
                          createDataset.mutate(input);
                        }
                      }}
                      onReloadAfterConflict={editingDataset
                        ? reloadCatalogAfterConflict
                        : undefined}
                    />
                  )}
                </>}
                datasets={loaded.datasets}
                goldenProgress={loaded.goldenProgramProgress}
                goldenPipelineRun={goldenPipelineRun.data}
                goldenPipelineHistory={goldenPipelineHistory.data?.runs ?? []}
                canCurateGolden={goldenCapabilities.data?.canCurateGolden === true}
                projectId={projectId}
                query={query}
                onQueryChange={updateQuery}
                onCreate={openDatasetCreatePanel}
                onOpen={openDataset}
                onEdit={editDataset}
                onDelete={dataset => void deleteDataset(dataset)}
                hrefForDataset={hrefForDataset}
                isRefreshing={datasets.isFetching || goldenPipelineRun.isFetching
                  || goldenPipelineHistory.isFetching}
                onRefresh={() => {
                  void Promise.all([
                    datasets.refetch(),
                    goldenPipelineRun.refetch(),
                    goldenPipelineHistory.refetch(),
                  ]);
                }}
                processingDatasetId={deleteDatasetMutation.isPending
                  ? deleteDatasetMutation.variables?.id
                  : undefined}
              />
            )}
          </PushAsyncState>
        ) : (
          <PushAsyncState resource={datasetDetails} label="датасет" className={styles.resourceState}>
            {(loaded) => !loaded && goldenDatasetDetails.isLoading ? (
              <PushPageState
                className={styles.emptyState}
                kind="loading"
                variant="compact"
                title="Загружаем датасет"
                description="Определяем тип набора и получаем его актуальную ревизию."
              />
            ) : !loaded && goldenDatasetDetails.isError ? (
              <PushPageState
                className={styles.emptyState}
                kind="error"
                variant="compact"
                title="Не удалось загрузить датасет"
                description="Обновите страницу или вернитесь в единый каталог."
                actionLabel="Повторить"
                onAction={() => void goldenDatasetDetails.refetch()}
              />
            ) : currentGoldenDataset && route.kind === 'item' ? (
              datasetDetails.isLoading ? (
                <PushPageState
                  className={styles.emptyState}
                  kind="loading"
                  variant="compact"
                  title="Загружаем значение"
                  description="Получаем текущую рабочую ревизию Golden-набора."
                />
              ) : currentDataset && currentRouteItem ? (
                editingItem ? null : (
                  <>
                    <DatasetItemReviewActions
                      dataset={currentDataset}
                      item={currentRouteItem}
                      busy={itemReviewMutation.isPending}
                      error={reviewActionError}
                      hasRevisionConflict={hasReviewActionRevisionConflict}
                      onLabel={() => itemReviewMutation.mutate({ kind: 'label', item: currentRouteItem })}
                      onReview={(decision, reasonCode) => itemReviewMutation.mutate({
                        kind: 'review', item: currentRouteItem, decision, reasonCode,
                      })}
                      onAdjudicate={reasonCode => itemReviewMutation.mutate({
                        kind: 'adjudicate', item: currentRouteItem, reasonCode,
                      })}
                      onReloadAfterConflict={reloadCurrentDatasetAfterConflict}
                    />
                    <ItemCreatePanel
                      key={`view-${currentRouteItem.id}`}
                      panelId={`${createPanelId}-view`}
                      busy={false}
                      item={currentRouteItem}
                      subject={currentDataset.subject}
                      readOnly
                      entityLabel="значение"
                      error=""
                      onCancel={() => setEditingItem(null)}
                      onCreate={() => undefined}
                    />
                  </>
                )
              ) : (
                <PushPageState
                  className={styles.emptyState}
                  kind="empty"
                  variant="compact"
                  title="Значение не найдено"
                  description="Вернитесь к списку значений Golden-набора."
                />
              )
            ) : currentGoldenDataset ? (
              <GoldenDatasetWorkspace
                dataset={currentGoldenDataset}
                programProgress={goldenCatalog.data?.progress.programId
                  === currentGoldenDataset.programId
                  ? goldenCatalog.data.progress
                  : null}
                pipelineRun={goldenPipelineRun.data?.programId
                  === currentGoldenDataset.programId
                  ? goldenPipelineRun.data
                  : null}
                pipelineHistory={goldenProgramId === currentGoldenDataset.programId
                  ? goldenPipelineHistory.data?.runs ?? []
                  : []}
                publishedDataset={currentDataset}
                publishedDatasetLoading={datasetDetails.isFetching}
                publishedDatasetError={datasetDetails.isError}
                capabilities={goldenCapabilities.data}
                onTabChange={changeWorkspaceTab}
                onRefreshPublishedDataset={() => void datasetDetails.refetch()}
                onOpenPublishedItem={openItem}
                hrefForPublishedItem={hrefForItem}
                onCommitted={async () => {
                  await goldenDatasetDetails.refetch();
                  await Promise.all([
                    queryClient.invalidateQueries({
                      queryKey: pushQualityKeys.dataset(projectId, routeDatasetId),
                    }),
                    queryClient.invalidateQueries({
                      queryKey: ['push-quality-golden-datasets-current', projectId],
                    }),
                  ]);
                }}
                selection={selectionRail}
                onRunSelected={handleRunSelected}
                onPreparationCallSelected={handlePreparationCallSelected}
                selectionResetToken={selectionResetToken}
              />
            ) : !loaded ? (
              <PushPageState
                className={styles.emptyState}
                kind="empty"
                variant="compact"
                title="Датасет не найден"
                description="Вернитесь к каталогу датасетов и выберите другой набор."
              />
            ) : route.kind === 'dataset' ? (
              <DatasetWorkspace
                dataset={loaded}
                projectId={projectId}
                query={query}
                onQueryChange={updateQuery}
                onOpenItem={openItem}
                hrefForItem={hrefForItem}
                isRefreshing={datasetDetails.isFetching}
                onRefresh={() => void datasetDetails.refetch()}
                selection={selectionRail}
                onRunSelected={handleRunSelected}
                selectionResetToken={selectionResetToken}
              />
            ) : currentRouteItem ? (
              editingItem ? null : (
                <>
                  <DatasetItemReviewActions
                    dataset={currentDataset}
                    item={currentRouteItem}
                    busy={itemReviewMutation.isPending}
                    error={reviewActionError}
                    hasRevisionConflict={hasReviewActionRevisionConflict}
                    onLabel={() => itemReviewMutation.mutate({ kind: 'label', item: currentRouteItem })}
                    onReview={(decision, reasonCode) => itemReviewMutation.mutate({
                      kind: 'review', item: currentRouteItem, decision, reasonCode,
                    })}
                    onAdjudicate={reasonCode => itemReviewMutation.mutate({
                      kind: 'adjudicate', item: currentRouteItem, reasonCode,
                    })}
                    onReloadAfterConflict={reloadCurrentDatasetAfterConflict}
                  />
                  <ItemCreatePanel
                    key={`view-${currentRouteItem.id}`}
                    panelId={`${createPanelId}-view`}
                    busy={false}
                    item={currentRouteItem}
                    subject={currentDataset.subject}
                    readOnly
                    entityLabel="пример"
                    error=""
                    onCancel={() => setEditingItem(null)}
                    onCreate={() => undefined}
                  />
                </>
              )
            ) : (
              <PushPageState
                className={styles.emptyState}
                kind="empty"
                variant="compact"
                title="Пример не найден"
                description="Вернитесь к списку примеров и выберите другой."
              />
            )}
          </PushAsyncState>
        )}
      </main>
    </PushQualitySectionShell>
  );
};

export default PushDatasetsPage;
