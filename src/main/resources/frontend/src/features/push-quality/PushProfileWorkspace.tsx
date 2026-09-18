import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushFieldset,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
  PushText,
  PushTextarea,
} from './PushQualityPlatformUi';
import {
  ArrowLeft,
  History,
  Lock,
  Pencil,
  Plus,
  Save,
  Trash2,
} from 'lucide-react';
import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { ApiError } from '../../api';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { Button, Checkbox } from '../../components/elements';
import type { ContextMenuItem } from '../../components/menu';
import { Tooltip } from '../../components/Tooltip';
import { useUserStore } from '../../state/useUserStore';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../iam/permissions/permissionSelectors';
import { Switch } from '../../components/controls';
import {
  CHECKBOX_COLUMN_WIDTH,
  DATE_TIME_COLUMN_WIDTH,
  DEFAULT_TABLE_PAGE_SIZE,
  DateCell,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  TABLE_PAGE_SIZE_OPTIONS,
  type ColumnDef,
  type SortState,
  InlineEditableSelect,
  type InlineEditableSelectOption,
} from '../../components/table';
import {
  FilterButton,
  FilterDropdown,
  SearchInput,
  TableFilterVisibilityControl,
  TableOptionFilterControl,
} from '../../components/table-toolbar';
import { useNavigationBlocker, useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  abandonPushProfileDraft,
  createPushProfileDraft,
  createPushProfileVersionDraft,
  createPushProfileIdempotencyKey,
  deletePushProfileFamily,
  getPushProfileDraft,
  listPushProjectDictionaryVersions,
  makeDefaultPushProfileVersion,
  publishPushProfileDraft,
  previewPushProfileScoreFormula,
  reopenPushProfileAbandonedDraft,
  retirePushProfileVersion,
  updatePushProfileDraft,
  validatePushProfileDraft,
  type PushProfileCapabilities,
  type PushProfileCatalog,
  type PushProfileDraft,
  type PushProfileEnvelope,
  type PushProfileForm,
  type PushScoreFormulaDefinition,
  type PushScoreBandScope,
  type PushProfileFamily,
  type PushProfileVersion,
  type PushProfileVersionDetail,
  type PushProjectDictionaryType,
  type PushScoreThresholdOperator,
} from './pushProfileApi';
import {
  getPushEvaluator,
  listPushEvaluators,
  type PushEvaluatorSummaryV1,
} from './pushEvaluatorApi';
import {
  PUSH_PROFILE_ROOT,
  pushProfileErrorMessage,
  pushProfileFormErrors,
  pushProfileFormValidation,
  pushScoreFormulaErrors,
  pushProfileWithProject,
} from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PushDataTable } from './PushDataTable';
import { PushEvaluatorDetailsDrawer } from './PushEvaluatorDetailsDrawer';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushDecisionPolicyBuilder } from './PushDecisionPolicyBuilder';
import { PushScoreCalculationSettings } from './PushScoreCalculationSettings';
import { PushProfileReleasePolicySelect } from './PushProfileReleasePolicySelect';
import { PushProfileReleaseControlPanel } from './PushProfileReleaseControlPanel';
import {
  defaultPushScoreDecisionPolicy,
  DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
  normalizePushScoreThresholdOperator,
  PUSH_SCORE_THRESHOLD_OPERATOR_LABELS,
  PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS,
  PUSH_SCORE_THRESHOLD_OPERATORS,
  reconcilePushScoreDecisionPolicy,
  upsertPushScoreFloorRule,
} from './pushProfileDecisionPolicy';
import {
  appendPushScoreFormulaGroup,
  buildPushWeightRebalanceProposal,
  canEqualizePushScoreFormulaWeights,
  defaultPushScoreFormula,
  equalizePushScoreFormulaWeights,
  PUSH_SCORE_GROUP_LIMIT,
  normalizePushProfileFormForScoring as normalizePushProfileFormForScoringModel,
  pushScoreBandValuesFor,
  upsertPushScoreBandOverride,
  type PushScoreBandBoundaryValues,
  pushScoreFormulaWeightCapacityIssues,
  reconcilePushScoreFormulaPreservingWeights,
} from './pushProfileScoreFormula';
import {
  usePushProfileDraftResources,
  usePushProfileFamilies,
  usePushProfileFoundation,
  usePushProfileVersionResources,
} from './usePushProfileResources';
import styles from './PushProfileWorkspace.module.css';

type ProfileCapabilityCode = PushProfileCapabilities['operations'][number]['code'];

const PUSH_PROFILE_DRAFT_ACTIONS_ID = 'push-profile-draft-navigation-actions';

const PUSH_PROFILE_DRAFT_SECTIONS = [
  { id: 'identity', label: 'Обзор', panelId: 'profile-draft-section-identity' },
  { id: 'evaluators', label: 'Проверки', panelId: 'profile-draft-section-evaluators' },
  { id: 'formula', label: 'Расчёт оценки', panelId: 'profile-draft-section-formula' },
  { id: 'publication', label: 'Проверка и публикация', panelId: 'profile-draft-section-publication' },
] as const;

const EVALUATOR_TABLE_DESCRIPTION =
  'Выберите проверки и версии, которые войдут в профиль. Настройки каждой проверки берутся из выбранной версии.';

const PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS = {
  groupLabel: 162,
  description: 240,
  familyCode: 117,
  status: 83,
  participation: 96,
  weight: 68,
  groupWeightSum: 68,
  aggregation: 88,
  hardGate: 120,
  boundaries: 120,
  version: 52,
  releasePolicy: 122,
} as const;

// Text columns use a content-first layout: the title grows only until its
// content fits, then the description receives the remaining table width.
// Keeping the other columns in pixel tracks pins them to the right edge.
const PROFILE_GROUP_NAME_COLUMN_WIDTH = 'minmax(162px, max-content)';
const PROFILE_GROUP_DESCRIPTION_COLUMN_WIDTH = 'minmax(240px, 1fr)';
const PROFILE_EVALUATOR_NAME_COLUMN_WIDTH = 'minmax(240px, max-content)';
const PROFILE_EVALUATOR_DESCRIPTION_COLUMN_WIDTH = 'minmax(240px, 1fr)';

const PUSH_SCORE_THRESHOLD_OPERATOR_OPTIONS: InlineEditableSelectOption[] =
  PUSH_SCORE_THRESHOLD_OPERATORS.map(operator => ({
    value: operator,
    label: PUSH_SCORE_THRESHOLD_OPERATOR_LABELS[operator],
  }));

const renderPushScoreThresholdOperator = (value: string): React.ReactNode => {
  const operator = normalizePushScoreThresholdOperator(
    value as PushScoreThresholdOperator,
  );
  return (
    <span
      className={styles.thresholdOperatorSymbol}
      aria-hidden="true"
      title={PUSH_SCORE_THRESHOLD_OPERATOR_LABELS[operator]}
    >
      {PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS[operator]}
    </span>
  );
};

const formatPushScoreThreshold = (value: number): string => (
  Math.min(1, Math.max(0, Number.isFinite(value) ? value : 0.75)).toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
    useGrouping: false,
  })
);

const parsePushScoreThreshold = (value: string): number | null => {
  const normalized = value.trim().replace(/\s/g, '').replace(',', '.');
  if (!normalized || normalized === '.') return null;
  const parsed = Number(normalized);
  return Number.isFinite(parsed)
    ? Math.min(1, Math.max(0, parsed))
    : null;
};

const PUSH_SCORE_BAND_LABELS: Record<string, string> = {
  LOW: 'Низкое качество',
  MEDIUM: 'Требует внимания',
  HIGH: 'Высокое качество',
};

const DEFAULT_PUSH_SCORE_BAND_BOUNDARIES: PushScoreBandBoundaryValues = {
  redLowerInclusive: 0,
  yellowLowerInclusive: 0.5,
  greenLowerInclusive: 0.8,
};

const formatPushScoreWeight = (value: number): string => {
  const safeValue = Math.min(100, Math.max(0, Number.isFinite(value) ? value : 0));
  return `${safeValue === 100
    ? safeValue.toLocaleString('ru-RU', { maximumFractionDigits: 0, useGrouping: false })
    : safeValue.toLocaleString('ru-RU', {
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
      useGrouping: false,
    })}%`;
};

const parsePushScoreWeight = (value: string): number | null => {
  const normalized = value
    .trim()
    .replace(/\s/g, '')
    .replace('%', '')
    .replace(',', '.');
  if (!normalized || normalized === '.') return null;
  const parsed = Number(normalized);
  return Number.isFinite(parsed)
    ? Math.min(100, Math.max(0, parsed))
    : null;
};

const nextPushScoreWheelValue = (
  event: React.WheelEvent<HTMLInputElement>,
  value: number,
  step: number,
  minimum: number,
  maximum: number,
  isFocused: boolean,
): number | null => {
  if (
    event.currentTarget.disabled
    || !isFocused
    || event.deltaY === 0
    || !Number.isFinite(value)
  ) return null;

  event.preventDefault();
  const direction = event.deltaY < 0 ? 1 : -1;
  const precision = Math.max(0, String(step).split('.')[1]?.length ?? 0);
  return Math.min(
    maximum,
    Math.max(
      minimum,
      Number((value + direction * step).toFixed(precision)),
    ),
  );
};

const PushScoreThresholdCell = ({
  operator,
  minimumScore,
  disabled = false,
  operatorAriaLabel,
  thresholdAriaLabel,
  title,
  className,
  onOperatorChange,
  onMinimumScoreChange,
}: {
  operator: PushScoreThresholdOperator;
  minimumScore: number;
  disabled?: boolean;
  operatorAriaLabel: string;
  thresholdAriaLabel: string;
  title?: string;
  className?: string;
  onOperatorChange: (operator: PushScoreThresholdOperator) => void;
  onMinimumScoreChange: (minimumScore: number) => void;
}) => {
  const [draftValue, setDraftValue] = useState(() => formatPushScoreThreshold(minimumScore));
  const [isEditing, setIsEditing] = useState(false);

  useEffect(() => {
    if (!isEditing) setDraftValue(formatPushScoreThreshold(minimumScore));
  }, [isEditing, minimumScore]);

  const commitDraftValue = () => {
    const parsed = parsePushScoreThreshold(draftValue);
    if (parsed === null) {
      setDraftValue(formatPushScoreThreshold(minimumScore));
      return;
    }
    onMinimumScoreChange(parsed);
    setDraftValue(formatPushScoreThreshold(parsed));
  };

  return (
    <div
      className={`${styles.thresholdCell} ${className ?? ''}`.trim()}
      data-table-cell-control="true"
      title={title}
    >
      <InlineEditableSelect
        className={styles.thresholdCellOperator}
        triggerClassName={styles.thresholdCellOperatorTrigger}
        buttonHeight="auto"
        ariaLabel={operatorAriaLabel}
        options={PUSH_SCORE_THRESHOLD_OPERATOR_OPTIONS}
        value={operator}
        disabled={disabled}
        onChange={option => onOperatorChange(option.value as PushScoreThresholdOperator)}
        renderValue={renderPushScoreThresholdOperator}
      />
      <PushInput
        className={styles.thresholdCellInput}
        size="small"
        type="text"
        inputMode="decimal"
        aria-label={thresholdAriaLabel}
        value={draftValue}
        disabled={disabled}
        onFocus={() => setIsEditing(true)}
        onChange={(_, data) => {
          setDraftValue(data.value);
          const parsed = parsePushScoreThreshold(data.value);
          if (parsed !== null) onMinimumScoreChange(parsed);
        }}
        onWheel={event => {
          const parsed = parsePushScoreThreshold(draftValue);
          const next = parsed === null
            ? null
            : nextPushScoreWheelValue(event, parsed, 0.01, 0, 1, isEditing);
          if (next === null) return;
          setDraftValue(formatPushScoreThreshold(next));
          onMinimumScoreChange(next);
        }}
        onBlur={() => {
          setIsEditing(false);
          commitDraftValue();
        }}
      />
    </div>
  );
};

const PushScoreBlockingCell = ({
  hardGate,
  operator,
  minimumScore,
  disabled = false,
  hardGateAriaLabel,
  operatorAriaLabel,
  thresholdAriaLabel,
  title,
  onHardGateChange,
  onOperatorChange,
  onMinimumScoreChange,
}: {
  hardGate: boolean;
  operator: PushScoreThresholdOperator;
  minimumScore: number;
  disabled?: boolean;
  hardGateAriaLabel: string;
  operatorAriaLabel: string;
  thresholdAriaLabel: string;
  title?: string;
  onHardGateChange: (hardGate: boolean) => void;
  onOperatorChange: (operator: PushScoreThresholdOperator) => void;
  onMinimumScoreChange: (minimumScore: number) => void;
}) => (
  <div
    className={styles.blockingCell}
    data-table-cell-control="true"
    title={title}
  >
    <Switch
      className={styles.groupTableSwitch}
      label=""
      aria-label={hardGateAriaLabel}
      checked={hardGate}
      disabled={disabled}
      onCheckedChange={onHardGateChange}
    />
    <PushScoreThresholdCell
      className={styles.blockingThresholdCell}
      operator={operator}
      minimumScore={minimumScore}
      disabled={disabled}
      operatorAriaLabel={operatorAriaLabel}
      thresholdAriaLabel={thresholdAriaLabel}
      onOperatorChange={onOperatorChange}
      onMinimumScoreChange={onMinimumScoreChange}
    />
  </div>
);

type PushScoreBoundaryField = keyof PushScoreBandBoundaryValues;

const PUSH_SCORE_BOUNDARY_FIELDS: Array<{
  key: PushScoreBoundaryField;
  tone: Extract<TableStatusTone, 'success' | 'warning' | 'danger'>;
  label: string;
}> = [
  {
    key: 'redLowerInclusive',
    tone: 'danger',
    label: 'Красная граница',
  },
  {
    key: 'yellowLowerInclusive',
    tone: 'warning',
    label: 'Жёлтая граница',
  },
  {
    key: 'greenLowerInclusive',
    tone: 'success',
    label: 'Зелёная граница',
  },
];

const isValidPushScoreBoundaryValues = (
  values: PushScoreBandBoundaryValues,
): boolean => values.redLowerInclusive >= 0
  && values.redLowerInclusive <= values.yellowLowerInclusive
  && values.yellowLowerInclusive <= values.greenLowerInclusive
  && values.greenLowerInclusive < 1;

const PushScoreBoundariesCell = ({
  values,
  disabled = false,
  label,
  title,
  onChange,
}: {
  values: PushScoreBandBoundaryValues;
  disabled?: boolean;
  label: string;
  title?: string;
  onChange: (values: PushScoreBandBoundaryValues) => void;
}) => {
  const [draftValues, setDraftValues] = useState(() => ({
    redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
    yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
    greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
  }));
  const [editingField, setEditingField] = useState<PushScoreBoundaryField | null>(null);

  useEffect(() => {
    if (editingField !== null) return;
    setDraftValues({
      redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
      yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
      greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
    });
  }, [editingField, values]);

  const resetDraft = () => setDraftValues({
    redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
    yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
    greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
  });

  const commitField = (field: PushScoreBoundaryField) => {
    const parsed = parsePushScoreThreshold(draftValues[field]);
    if (parsed === null) {
      resetDraft();
      return;
    }
    const next = { ...values, [field]: parsed };
    if (!isValidPushScoreBoundaryValues(next)) {
      resetDraft();
      return;
    }
    onChange(next);
    setDraftValues(current => ({
      ...current,
      [field]: formatPushScoreThreshold(parsed),
    }));
  };

  const updateFieldFromWheel = (
    event: React.WheelEvent<HTMLInputElement>,
    field: PushScoreBoundaryField,
  ) => {
    const parsed = parsePushScoreThreshold(draftValues[field]);
    if (parsed === null) return;
    const fieldIndex = PUSH_SCORE_BOUNDARY_FIELDS.findIndex(candidate => candidate.key === field);
    const minimum = fieldIndex === 0
      ? 0
      : values[PUSH_SCORE_BOUNDARY_FIELDS[fieldIndex - 1].key];
    const maximum = fieldIndex === PUSH_SCORE_BOUNDARY_FIELDS.length - 1
      ? 0.99
      : values[PUSH_SCORE_BOUNDARY_FIELDS[fieldIndex + 1].key];
    const nextValue = nextPushScoreWheelValue(
      event,
      parsed,
      0.01,
      minimum,
      maximum,
      editingField === field,
    );
    if (nextValue === null) return;
    const next = { ...values, [field]: nextValue };
    if (!isValidPushScoreBoundaryValues(next)) return;
    setDraftValues(current => ({
      ...current,
      [field]: formatPushScoreThreshold(nextValue),
    }));
    onChange(next);
  };

  return (
    <div
      className={styles.boundariesCell}
      data-table-cell-control="true"
      title={title}
      aria-label={label}
    >
      {PUSH_SCORE_BOUNDARY_FIELDS.map(field => (
        <div className={styles.boundaryItem} key={field.key}>
          <TableStatusBadge
            tone={field.tone}
            className={styles.boundaryBadge}
            data-boundary-tone={field.tone}
          >
            <PushInput
              className={styles.boundaryInput}
              size="small"
              type="text"
              inputMode="decimal"
              aria-label={`${field.label} ${label}`}
              value={draftValues[field.key]}
              disabled={disabled}
              onFocus={() => setEditingField(field.key)}
              onChange={(_, data) => {
                setDraftValues(current => ({ ...current, [field.key]: data.value }));
                const parsed = parsePushScoreThreshold(data.value);
                if (parsed === null) return;
                const next = { ...values, [field.key]: parsed };
                if (isValidPushScoreBoundaryValues(next)) onChange(next);
              }}
              onWheel={event => updateFieldFromWheel(event, field.key)}
              onBlur={() => {
                commitField(field.key);
                setEditingField(null);
              }}
            />
          </TableStatusBadge>
        </div>
      ))}
    </div>
  );
};

const PushScoreReadOnlyBlockingCell = ({
  hardGate,
  thresholdLabel,
  hardGateAriaLabel,
  title,
}: {
  hardGate: boolean;
  thresholdLabel: string;
  hardGateAriaLabel: string;
  title?: string;
}) => (
  <div
    className={styles.blockingCell}
    data-table-cell-control="true"
    title={title}
  >
    <Switch
      className={styles.groupTableSwitch}
      label=""
      aria-label={hardGateAriaLabel}
      checked={hardGate}
      disabled
      onCheckedChange={() => undefined}
    />
    <span className={styles.blockingCellValue}>{thresholdLabel}</span>
  </div>
);

const PushScoreWeightCell = ({
  value,
  disabled = false,
  ariaLabel,
  title,
  onChange,
}: {
  value: number;
  disabled?: boolean;
  ariaLabel: string;
  title?: string;
  onChange: (weight: number) => void;
}) => {
  const [draftValue, setDraftValue] = useState(() => formatPushScoreWeight(value));
  const [isEditing, setIsEditing] = useState(false);

  useEffect(() => {
    if (!isEditing) setDraftValue(formatPushScoreWeight(value));
  }, [isEditing, value]);

  const commitDraftValue = () => {
    const parsed = parsePushScoreWeight(draftValue);
    if (parsed === null) {
      setDraftValue(formatPushScoreWeight(value));
      return;
    }
    onChange(parsed);
    setDraftValue(formatPushScoreWeight(parsed));
  };

  return (
    <div
      className={styles.weightCell}
      data-table-cell-control="true"
      title={title}
    >
      <PushInput
        className={styles.weightCellInput}
        size="small"
        type="text"
        inputMode="decimal"
        aria-label={ariaLabel}
        value={draftValue}
        disabled={disabled}
        onFocus={event => {
          setIsEditing(true);
          setDraftValue(String(value));
          event.currentTarget.select();
        }}
        onChange={(_, data) => {
          setDraftValue(data.value);
          const parsed = parsePushScoreWeight(data.value);
          if (parsed !== null) onChange(parsed);
        }}
        onWheel={event => {
          const parsed = parsePushScoreWeight(draftValue);
          const next = parsed === null
            ? null
            : nextPushScoreWheelValue(event, parsed, 1, 0, 100, isEditing);
          if (next === null) return;
          setDraftValue(formatPushScoreWeight(next));
          onChange(next);
        }}
        onBlur={() => {
          setIsEditing(false);
          commitDraftValue();
        }}
      />
    </div>
  );
};

const CALCULATION_PARTICIPATION_COLUMN_WIDTH = 168;

const normalizePushProfileFormForScoring = (
  form: PushProfileForm,
): PushProfileForm => {
  try {
    return normalizePushProfileFormForScoringModel(form);
  } catch {
    // Keep an over-capacity draft renderable so the validation panel can
    // explain the limit and let the user recover it in the editor.
    return form;
  }
};

type PushProfileDraftSection = (typeof PUSH_PROFILE_DRAFT_SECTIONS)[number]['id'];

const profileDraftSectionFromHash = (hash: string): PushProfileDraftSection => {
  const panelId = hash.replace(/^#/, '');
  return PUSH_PROFILE_DRAFT_SECTIONS.find((item) => item.panelId === panelId)?.id
    ?? 'identity';
};

const scrollProfileDraftSection = (
  panelId: string,
  behavior: ScrollBehavior = 'auto',
): void => {
  const target = document.getElementById(panelId);
  if (!target) return;

  const rail = target.closest<HTMLElement>('aside[aria-label="Сводка профиля"]');
  const railOwnsScroll = Boolean(
    rail
    && (
      window.getComputedStyle(rail).position === 'sticky'
      || rail.scrollHeight > rail.clientHeight + 1
    ),
  );
  const container = railOwnsScroll
    ? rail
    : target.closest<HTMLElement>('[data-push-profile-v1-ui]');
  if (!container) return;

  const containerBounds = container.getBoundingClientRect();
  const targetBounds = target.getBoundingClientRect();
  const top = Math.max(
    0,
    container.scrollTop + targetBounds.top - containerBounds.top - 8,
  );
  if (typeof container.scrollTo === 'function') {
    container.scrollTo({ top, behavior });
  } else {
    container.scrollTop = top;
  }
};

const capabilityAllowed = (
  capabilities: PushProfileCapabilities,
  code: ProfileCapabilityCode,
): boolean => capabilities.operations.some(
  (operation) => operation.code === code && operation.allowed,
);

const mutationError = (error: unknown): { message: string; conflict: boolean } => ({
  message: pushProfileErrorMessage(error),
  conflict: error instanceof ApiError && (error.status === 409 || error.status === 412),
});

const formatDate = (value: string): string => new Date(value).toLocaleString(
  'ru-RU',
  { dateStyle: 'medium', timeStyle: 'short' },
);

const displayVersionNumber = (value: string): string => (
  value.match(/(\d+)\s*$/)?.[1] ?? value
);

type EvaluatorGroupingMode = 'none' | 'family' | 'selection';
type EvaluatorFilterKey = 'selection' | 'group' | 'references';
type EvaluatorReferenceFilter = 'REQUIRED' | 'NOT_REQUIRED';

const PROFILE_EVALUATORS_GROUPING_STORAGE_KEY =
  'push-profile-draft-evaluators-grouping';

const DEFAULT_EVALUATOR_FILTER_VISIBILITY: Record<
EvaluatorFilterKey,
boolean
> = {
  selection: true,
  group: true,
  references: true,
};

const isEvaluatorFilterKey = (key: string): key is EvaluatorFilterKey => (
  key === 'selection' || key === 'group' || key === 'references'
);

const initialEvaluatorGroupingMode = (): EvaluatorGroupingMode => {
  if (typeof window === 'undefined') return 'none';
  try {
    const persisted = window.localStorage.getItem(
      PROFILE_EVALUATORS_GROUPING_STORAGE_KEY,
    );
    return persisted === 'family' || persisted === 'selection'
      ? persisted
      : 'none';
  } catch {
    return 'none';
  }
};

const missingResultPolicyLabel = (
  policy: PushScoreFormulaDefinition['missingResultPolicy'],
): string => ({
  EXCLUDE_WITH_COVERAGE: 'Рассчитать по имеющимся результатам и показать покрытие',
  NO_SCORE_IF_INCOMPLETE: 'Не рассчитывать итоговую оценку',
}[policy] ?? policy);

const statusLabel = (status: string): string => ({
  DRAFT: 'Черновик',
  PUBLISHED: 'Опубликован',
  RETIRED: 'Выведен из использования',
  ABANDONED: 'Черновик отменён',
  DIRTY: 'Изменения не проверены',
  VALID: 'Можно публиковать',
  INVALID: 'Требуются исправления',
}[status] ?? status);

const statusTone = (status: string): PushStatusTone => ({
  DRAFT: 'warning',
  PUBLISHED: 'success',
  RETIRED: 'neutral',
  ABANDONED: 'neutral',
  DIRTY: 'warning',
  VALID: 'success',
  INVALID: 'danger',
}[status] as PushStatusTone | undefined) ?? 'neutral';

const tableStatusTone = (status: string): TableStatusTone => {
  const tone = statusTone(status);
  if (tone === 'brand') return 'accent';
  if (tone === 'informative') return 'info';
  return tone;
};

const validationFieldLabel = (fieldPath: string): string => {
  const labels: Array<[string, string]> = [
    ['evaluatorBindings', 'Проверки'],
    ['scoreFormula', 'Расчёт оценки'],
    ['description', 'Описание'],
    ['name', 'Название профиля'],
  ];
  return labels.find(([path]) => (
    fieldPath === path
    || fieldPath.startsWith(`${path}.`)
    || fieldPath.startsWith(`${path}[`)
  ))?.[1] ?? 'Настройки профиля';
};

const ProfileLoading = ({ label = 'Загружаем профили…' }) => (
  <PushPageState kind="loading" title={label} />
);

const ProfileError = ({ error, onRetry }: { error: unknown; onRetry?: () => void }) => (
  <PushPageState
    kind="error"
    title="Не удалось загрузить данные профилей"
    description={pushProfileErrorMessage(error)}
    actionLabel={onRetry ? 'Повторить загрузку' : undefined}
    onAction={onRetry}
  />
);

const PushProfileCatalogView = ({
  projectId,
  catalog,
  canEdit,
}: {
  projectId: string;
  catalog: PushProfileCatalog;
  canEdit: boolean;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const families = usePushProfileFamilies(projectId);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [catalogSort, setCatalogSort] = useState<SortState>({
    field: 'name',
    desc: false,
  });
  const [deletingFamilyId, setDeletingFamilyId] = useState<string | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [resumingFamilyId, setResumingFamilyId] = useState<string | null>(null);
  const [resumeError, setResumeError] = useState<string | null>(null);

  if (families.isLoading && !families.data) {
    return <ProfileLoading label="Загружаем профили проверок…" />;
  }
  if (families.isError && !families.data) {
    return <ProfileError error={families.error} onRetry={() => { void families.refetch(); }} />;
  }

  const items = families.data ?? [];
  const visibleItems = items.filter((family) => {
    const query = search.trim().toLocaleLowerCase('ru-RU');
    const matchesSearch = !query
      || family.name.toLocaleLowerCase('ru-RU').includes(query);
    const matchesStatus = statusFilter === 'ALL' || family.status === statusFilter;
    return matchesSearch && matchesStatus;
  });
  const familyHref = (family: PushProfileFamily): string | null => {
    if (family.draftId) {
      return pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(family.draftId)}`,
        projectId,
      );
    }
    if (family.latestVersion) {
      return pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
          + `/versions/${family.latestVersion}`,
        projectId,
      );
    }
    return null;
  };
  const openFamily = (family: PushProfileFamily) => {
    const href = familyHref(family);
    if (href) navigate(href);
  };
  const canDeleteFamily = (family: PushProfileFamily): boolean => canEdit && (
    (family.status === 'DRAFT' && Boolean(family.draftId))
    || (family.status === 'PUBLISHED' && family.latestVersion !== null)
    || family.status === 'ABANDONED'
    || family.status === 'RETIRED'
  );
  const canContinueFamily = (family: PushProfileFamily): boolean => canEdit && (
    (family.status === 'DRAFT' && Boolean(family.draftId))
    || family.status === 'ABANDONED'
    || ((family.status === 'PUBLISHED' || family.status === 'RETIRED')
      && family.latestVersion !== null)
  );
  const openFamilyInNewTab = (family: PushProfileFamily) => {
    const href = familyHref(family);
    if (href) window.open(href, '_blank', 'noopener,noreferrer');
  };
  const deleteFamily = async (family: PushProfileFamily) => {
    if (!canDeleteFamily(family) || deletingFamilyId) return;

    const isDraft = family.status === 'DRAFT';
    const removesFamilyFromCatalog = family.status === 'ABANDONED'
      || family.status === 'RETIRED'
      || (isDraft && family.latestVersion === null);
    const removesAlreadyClosedFamily = family.status === 'ABANDONED'
      || family.status === 'RETIRED';
    const confirmed = await confirmAction({
      title: removesAlreadyClosedFamily
        ? 'Удалить профиль из списка?'
        : isDraft ? 'Удалить черновик профиля?' : 'Удалить профиль?',
      message: removesAlreadyClosedFamily
        ? `Профиль «${family.name}» будет удалён из рабочего списка. История профиля сохранится.`
        : isDraft
        ? `Черновик «${family.name}» станет недоступен для редактирования. Опубликованные версии профиля не изменятся.`
        : `Опубликованная версия «${family.name}» будет выведена из использования, а история сохранится.`,
      confirmLabel: removesAlreadyClosedFamily
        ? 'Удалить профиль'
        : isDraft ? 'Удалить черновик' : 'Удалить профиль',
      cancelLabel: 'Отмена',
      tone: 'danger',
    });
    if (!confirmed) return;

    setDeletingFamilyId(family.profileFamilyId);
    setDeleteError(null);
    try {
      if (isDraft && family.draftId) {
        const currentDraft = await getPushProfileDraft(projectId, family.draftId);
        if (currentDraft.resource.status !== 'DRAFT') {
          throw new Error('Черновик уже недоступен для удаления. Обновите список профилей.');
        }
        await abandonPushProfileDraft(
          projectId,
          family.draftId,
          currentDraft.etag,
          createPushProfileIdempotencyKey('delete-draft'),
        );
        if (removesFamilyFromCatalog) {
          await deletePushProfileFamily(
            projectId,
            family.profileFamilyId,
            createPushProfileIdempotencyKey('delete-family'),
          );
        }
      } else if (family.status === 'PUBLISHED' && family.latestVersion !== null) {
        await retirePushProfileVersion(
          projectId,
          family.profileFamilyId,
          family.latestVersion,
          'REMOVED_BY_USER',
          createPushProfileIdempotencyKey('delete-profile'),
        );
      } else if (removesFamilyFromCatalog) {
        await deletePushProfileFamily(
          projectId,
          family.profileFamilyId,
          createPushProfileIdempotencyKey('delete-family'),
        );
      }
      await families.refetch();
    } catch (error) {
      setDeleteError(pushProfileErrorMessage(error));
    } finally {
      setDeletingFamilyId(null);
    }
  };
  const continueProfileWork = async (family: PushProfileFamily) => {
    if (!canContinueFamily(family) || deletingFamilyId || resumingFamilyId) return;

    if (family.status === 'DRAFT') {
      openFamilyInNewTab(family);
      return;
    }

    const isAbandoned = family.status === 'ABANDONED';
    const sourceVersion = family.latestVersion;
    const confirmed = await confirmAction({
      title: 'Продолжить работу с профилем?',
      message: isAbandoned
        ? `Будет создан новый рабочий черновик профиля «${family.name}» на основе последней сохранённой формы. Отменённый черновик останется в истории.`
        : `Будет создан новый рабочий черновик профиля «${family.name}» на основе версии v${sourceVersion}. Исходная версия останется без изменений.`,
      confirmLabel: 'Продолжить работу',
      cancelLabel: 'Отмена',
      tone: 'warning',
    });
    if (!confirmed) return;

    if (!isAbandoned && sourceVersion === null) return;

    const editorWindow = window.open('about:blank', '_blank', 'noopener,noreferrer');
    setResumingFamilyId(family.profileFamilyId);
    setResumeError(null);
    try {
      const envelope = isAbandoned
        ? await reopenPushProfileAbandonedDraft(
            projectId,
            family.profileFamilyId,
            createPushProfileIdempotencyKey('reopen-abandoned-draft'),
          )
        : await createPushProfileVersionDraft(
            projectId,
            family.profileFamilyId,
            sourceVersion,
            createPushProfileIdempotencyKey('create-version-draft'),
          );
      queryClient.setQueryData(
        pushProfileKeys.draft(projectId, envelope.resource.id),
        envelope,
      );
      await families.refetch();
      const href = pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(envelope.resource.id)}`,
        projectId,
      );
      if (editorWindow && !editorWindow.closed) {
        editorWindow.location.href = href;
      } else {
        navigate(href);
      }
    } catch (error) {
      editorWindow?.close();
      setResumeError(pushProfileErrorMessage(error));
    } finally {
      setResumingFamilyId(null);
    }
  };
  const getProfileContextMenuItems = (family: PushProfileFamily): ContextMenuItem[] => {
    const actionBusy = deletingFamilyId !== null || resumingFamilyId !== null;
    return [
      {
        key: 'continue',
        label: 'Продолжить работу',
        icon: <Pencil size={16} aria-hidden="true" />,
        disabled: !canContinueFamily(family) || actionBusy,
        onClick: () => { void continueProfileWork(family); },
      },
      {
        key: 'delete',
        label: 'Удалить',
        icon: <Trash2 size={16} aria-hidden="true" />,
        variant: 'danger',
        disabled: !canDeleteFamily(family) || actionBusy,
        onClick: () => { void deleteFamily(family); },
      },
    ];
  };
  const columns: ColumnDef<PushProfileFamily>[] = [
    {
      key: 'checkbox',
      label: '',
      width: CHECKBOX_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 0,
    },
    {
      key: 'name',
      label: 'Профиль',
      width: 'minmax(220px, 1fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: (family) => familyHref(family) ? (
        <PushQualityNavigationLink
            className={styles.profileNameLink}
            href={familyHref(family) ?? '#'}
            title={family.name}
            onClick={(event) => {
              event.stopPropagation();
            }}
            onNavigate={() => openFamily(family)}
          >
            {family.name}
          </PushQualityNavigationLink>
      ) : (
        <span className={styles.profileNameStatic} title={family.name}>
          {family.name}
        </span>
      ),
    },
    {
      key: 'description',
      label: 'Описание',
      width: 'minmax(280px, 1.4fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: (family) => (
        <span className={styles.profileDescription} title={family.description}>
          {family.description || '—'}
        </span>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 3,
      render: (family) => (
        <TableStatusBadge
          tone={tableStatusTone(family.status)}
          data-status={family.status}
          title={statusLabel(family.status)}
        >
          {statusLabel(family.status)}
        </TableStatusBadge>
      ),
    },
    {
      key: 'latestVersion',
      label: 'Версия',
      width: '72px',
      sortable: true,
      visible: true,
      order: 4,
      align: 'right',
      render: (family) => family.latestVersion ? `v${family.latestVersion}` : '—',
    },
    {
      key: 'defaultProfile',
      label: 'Назначение',
      width: '112px',
      sortable: true,
      visible: true,
      order: 5,
      render: (family) => family.defaultProfile
        ? <TableStatusBadge tone="accent">По умолчанию</TableStatusBadge>
        : '—',
    },
    {
      key: 'createdAt',
      label: 'Создано',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 6,
      stretch: false,
      render: (family) => <DateCell date={family.createdAt} includeTime />,
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 7,
      stretch: false,
      render: (family) => <DateCell date={family.updatedAt} includeTime />,
    },
  ];

  return (
    <div
      className={`${styles.catalog} data-table-list-shell`}
      data-push-profile-v1-catalog="true"
    >
      <h2 className={styles.visuallyHidden}>Профили проверок</h2>

      {resumeError && (
        <PushFeedbackBanner intent="error" title="Не удалось продолжить работу">
          <PushFeedbackBody>
            {resumeError} Повторите попытку.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {deleteError && (
        <PushFeedbackBanner intent="error" title="Не удалось удалить профиль">
          <PushFeedbackBody>
            {deleteError} Повторите попытку.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {families.isError && families.data && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Показаны ранее загруженные профили. Обновление временно недоступно.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      <PushDataTable
        ariaLabel="Профили проверок"
        tableId="push-profile-v1-catalog"
        columnOrderRevision={2}
        columnVisibilityRevision={2}
        className={styles.profileTable}
        data={visibleItems}
        defaultColumns={columns}
        configurable
        pagination={{
          initialPageSize: DEFAULT_TABLE_PAGE_SIZE,
          pageSizeOptions: TABLE_PAGE_SIZE_OPTIONS,
        }}
        getItemId={(family) => family.profileFamilyId}
        getRowLabel={(family) => family.name}
        getAdditionalContextMenuItems={canEdit ? getProfileContextMenuItems : undefined}
        processingIds={deletingFamilyId || resumingFamilyId
          ? new Set([deletingFamilyId, resumingFamilyId].filter(
            (id): id is string => Boolean(id),
          ))
          : undefined}
        sortState={catalogSort}
        onSort={(field) => setCatalogSort((current) => ({
          field,
          desc: current.field === field ? !current.desc : false,
        }))}
        emptyMessage="Профилей пока нет. Создайте профиль, выберите проверки и опубликуйте его."
        toolbar={{
          className: styles.catalogToolbar,
          left: (
            <>
              <SearchInput
                aria-label="Поиск профилей"
                value={search}
                onChange={setSearch}
                placeholder="Найти профиль…"
              />
              <FilterButton
                tooltip={statusFilter === 'ALL' ? 'Фильтры' : 'Фильтры: 1'}
                active={statusFilter !== 'ALL'}
                count={statusFilter === 'ALL' ? 0 : 1}
                onClearFilters={() => setStatusFilter('ALL')}
                dropdown={(
                  <FilterDropdown
                    configs={[{
                      key: 'status',
                      label: 'Статус',
                      options: [
                        { value: 'PUBLISHED', label: 'Опубликован' },
                        { value: 'DRAFT', label: 'Черновик' },
                        { value: 'ABANDONED', label: 'Черновик отменён' },
                        { value: 'RETIRED', label: 'Выведен из использования' },
                      ],
                    }]}
                    values={{ status: statusFilter === 'ALL' ? null : statusFilter }}
                    onChange={(_, value) => setStatusFilter(value ?? 'ALL')}
                    onClear={() => setStatusFilter('ALL')}
                  />
                )}
              />
            </>
          ),
        }}
      />

    </div>
  );
};

type FormUpdater = (update: (current: PushProfileForm) => PushProfileForm) => void;
type DraftNotice = { intent: 'success' | 'warning'; message: string };
type VersionProfileTitle = { routeKey: string; name: string };

const PushScoreWeightSummary = ({ formula }: {
  formula: PushScoreFormulaDefinition;
}) => {
  const groupWeightTotal = formula.groups.reduce((sum, group) => sum + group.weight, 0);
  const standaloneWeightTotal = formula.evaluatorWeights
    .filter(member => member.groupId === null)
    .reduce((sum, member) => sum + member.weight, 0);
  const topLevelWeightTotal = groupWeightTotal + standaloneWeightTotal;

  return (
    <div
      className={styles.weightSummary}
      data-valid={topLevelWeightTotal === 100}
      data-weight-summary="true"
      role="status"
      aria-live="polite"
    >
      <strong>{topLevelWeightTotal}%</strong>
      <span>Сумма весов групп и самостоятельных проверок должна быть 100%</span>
    </div>
  );
};

const PushScoreWeightRepairNotice = ({
  formula,
  update,
}: {
  formula: PushScoreFormulaDefinition;
  update: FormUpdater;
}) => {
  const weightCapacityIssues = useMemo(
    () => pushScoreFormulaWeightCapacityIssues(formula),
    [formula],
  );
  const rebalanceProposal = useMemo(
    () => buildPushWeightRebalanceProposal(formula),
    [formula],
  );

  if (weightCapacityIssues.length > 0 || !rebalanceProposal) return null;

  return (
    <div
      className={styles.weightRepair}
      data-weight-rebalance-notice="true"
      role="status"
      aria-live="polite"
    >
      <div>
        <strong>Нужно подтвердить перераспределение весов</strong>
        <p>
          Структура изменилась, но прежние неравные веса сохранены.
          Ниже показано точное пропорциональное перераспределение до 100%.
        </p>
      </div>
      <ul className={styles.weightRepairDiff} aria-label="Изменения весов">
        {rebalanceProposal.changes.map((change) => {
          const groupLabel = change.groupId
            ? formula.groups.find(group => group.groupId === change.groupId)?.label
              ?? 'Группа'
            : 'Самостоятельная проверка';
          return (
            <li key={`${change.scope}:${change.groupId ?? ''}:${change.id}`}>
              <code>{change.scope === 'GROUP'
                ? `Группа ${change.id}`
                : `${change.id} · ${groupLabel}`}</code>
              <span>{change.from}% → {change.to}%</span>
            </li>
          );
        })}
      </ul>
      <Button
        appearance="primary"
        onClick={() => update(current => ({
          ...current,
          scoreFormula: rebalanceProposal.formula,
        }))}
      >
        Применить это перераспределение
      </Button>
    </div>
  );
};

const ProfileIdentityPanel = ({ form, update, validation }: {
  form: PushProfileForm;
  update: FormUpdater;
  validation: ReturnType<typeof pushProfileFormValidation>;
}) => (
  <section
    id="profile-draft-section-identity"
    className={`${styles.panel} ${styles.identityPanel}`}
    aria-label="Обзор"
  >
    <div className={styles.formGrid}>
      <PushField
        label="Название профиля"
        required
        validationMessage={validation.fieldErrors.name?.[0]}
        validationState={validation.fieldErrors.name ? 'error' : 'none'}
      >
        <PushInput
          value={form.name}
          maxLength={160}
          onChange={(_, data) => update((current) => ({ ...current, name: data.value }))}
        />
      </PushField>
      <PushField label="Описание">
        <PushTextarea
          value={form.description ?? ''}
          maxLength={1000}
          rows={1}
          resize="none"
          autoResize
          onChange={(_, data) => update((current) => ({
            ...current,
            description: data.value || null,
          }))}
        />
      </PushField>
    </div>
  </section>
);

const DraftEvaluatorVersionSelect = ({
  projectId,
  evaluator,
  value,
  onChange,
  disabled = false,
}: {
  projectId: string;
  evaluator: PushEvaluatorSummaryV1;
  value: string;
  onChange: (value: string) => void;
  disabled?: boolean;
}) => {
  const history = useQuery({
    queryKey: [
      'push-quality',
      'profile-draft-global-evaluator-versions',
      projectId,
      evaluator.evaluatorCode,
    ],
    queryFn: () => getPushEvaluator(projectId, evaluator.evaluatorCode),
    enabled: Boolean(evaluator.versionRef.evaluatorVersionId),
    retry: false,
    ...pushIdentityQuery,
  });
  const versions = history.data?.versionHistory ?? [];

  useEffect(() => {
    if (value || versions.length === 0) return;
    const preferred = versions.find(version => (
      version.evaluatorVersionId === evaluator.versionRef.evaluatorVersionId
    ))
      ?? versions[0];
    if (preferred) onChange(preferred.evaluatorVersionId);
  }, [onChange, value, versions]);

  if (history.isLoading) return <PushSpinner size="tiny" label="Загружаем версии…" />;
  if (history.isError) {
    return <PushText size={200}>Не удалось загрузить сохранённые версии</PushText>;
  }
  const options: InlineEditableSelectOption[] = [
    { value: '', label: 'Выберите версию' },
    ...versions.map(version => ({
      value: version.evaluatorVersionId,
      label: `${version.policyVersion}${version.evaluatorVersionId === evaluator.versionRef.evaluatorVersionId
        ? ' · текущая'
        : ''}`,
    })),
  ];
  return (
    <InlineEditableSelect
      value={value}
      options={options}
      onChange={option => onChange(option.value)}
      disabled={disabled}
      ariaLabel={`Версия проверки «${evaluator.label}»`}
      className={styles.evaluatorTableSelect}
      isPill
      renderValue={currentValue => {
        const selectedVersion = versions.find(version => (
          version.evaluatorVersionId === currentValue
        ));
        const label = selectedVersion
          ? displayVersionNumber(selectedVersion.policyVersion)
          : currentValue ? 'Сохранённая версия' : 'Выберите версию';
        return <TableStatusBadge tone={currentValue ? 'info' : 'neutral'}>{label}</TableStatusBadge>;
      }}
    />
  );
};

type FormulaGroup = PushScoreFormulaDefinition['groups'][number];
type FormulaMember = PushScoreFormulaDefinition['evaluatorWeights'][number];

type GroupTableFilterKey = 'enabled' | 'hardGate';
type GroupTableFilterValue = 'ALL' | 'ENABLED' | 'DISABLED';

type GroupTableSettings = {
  description: string;
  enabled: boolean;
  thresholdOperator: PushScoreThresholdOperator;
  minimumScore: number;
  hardGate: boolean;
};

type GroupTableRow = FormulaGroup & GroupTableSettings & {
  boundaries: PushScoreBandBoundaryValues;
};

const DEFAULT_GROUP_FILTER_VISIBILITY: Record<GroupTableFilterKey, boolean> = {
  enabled: true,
  hardGate: true,
};

const DEFAULT_GROUP_DESCRIPTIONS: Record<string, string> = {
  QUALITY: 'Сводное качество и соответствие правилам push-контента.',
  RUSSIAN_LANGUAGE: 'Орфография, грамматика и ясность русского текста.',
};

const GROUP_AGGREGATION_LABELS: Record<FormulaGroup['aggregation'], string> = {
  MAXIMUM: 'Максимум',
  AVERAGE: 'Среднее',
  MINIMUM: 'Минимум',
  P50: 'P50',
  P95: 'P95',
  P99: 'P99',
};

const EVALUATOR_AGGREGATION_LABELS: Record<FormulaMember['aggregation'], string> = {
  MAXIMUM: 'Максимум',
  AVERAGE: 'Среднее',
  MINIMUM: 'Минимум',
  P50: 'P50',
  P95: 'P95',
  P99: 'P99',
};

const AGGREGATION_OPTIONS: InlineEditableSelectOption[] = [
  { value: 'MAXIMUM', label: 'Максимум' },
  { value: 'AVERAGE', label: 'Среднее' },
  { value: 'MINIMUM', label: 'Минимум' },
  { value: 'P50', label: 'P50' },
  { value: 'P95', label: 'P95' },
  { value: 'P99', label: 'P99' },
];

const defaultGroupTableSettings = (
  group: FormulaGroup,
  minimumScore = 0.75,
  thresholdOperator: PushScoreThresholdOperator = DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
): GroupTableSettings => ({
  description: DEFAULT_GROUP_DESCRIPTIONS[group.groupId]
    ?? `Показатели группы «${group.label}».`,
  enabled: true,
  thresholdOperator,
  minimumScore,
  hardGate: false,
});

const PushProfileGroupsTable = ({
  formula,
  groups,
  settings,
  evaluatorCountsByGroup,
  onSettingsChange,
  onGroupChange,
  onBoundariesChange,
  onGroupCountClick,
  onDeleteGroup,
}: {
  formula: PushScoreFormulaDefinition;
  groups: FormulaGroup[];
  settings: Record<string, GroupTableSettings>;
  evaluatorCountsByGroup: ReadonlyMap<string, number>;
  onSettingsChange: (groupId: string, patch: Partial<GroupTableSettings>) => void;
  onGroupChange: (
    groupId: string,
    patch: Partial<Pick<FormulaGroup, 'label' | 'weight' | 'aggregation' | 'participatesInCalculation'>>,
  ) => void;
  onBoundariesChange: (
    groupId: string,
    values: PushScoreBandBoundaryValues,
  ) => void;
  onGroupCountClick: (groupId: string) => void;
  onDeleteGroup: (group: GroupTableRow) => void;
}) => {
  const [search, setSearch] = useState('');
  const [enabledFilter, setEnabledFilter] = useState<GroupTableFilterValue>('ALL');
  const [hardGateFilter, setHardGateFilter] = useState<GroupTableFilterValue>('ALL');
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [filterVisibility, setFilterVisibility] = useState(
    DEFAULT_GROUP_FILTER_VISIBILITY,
  );
  const [sortStates, setSortStates] = useState<SortState[]>(() => [{
    field: 'label',
    desc: false,
  }]);
  const groupNameInputRefs = useRef<Record<string, HTMLInputElement | null>>({});
  const sortState = sortStates[0] ?? { field: 'label', desc: false };
  const evaluatorWeightSumsByGroup = useMemo(() => {
    const sums = new Map<string, number>();
    formula.evaluatorWeights.forEach(member => {
      if (!member.groupId) return;
      sums.set(member.groupId, (sums.get(member.groupId) ?? 0) + member.weight);
    });
    return sums;
  }, [formula.evaluatorWeights]);
  const rows = useMemo<GroupTableRow[]>(() => groups.map(group => ({
    ...group,
    aggregation: group.aggregation ?? 'AVERAGE',
    ...(settings[group.groupId] ?? defaultGroupTableSettings(group)),
    boundaries: pushScoreBandValuesFor(formula, 'GROUP', group.groupId),
    thresholdOperator: normalizePushScoreThresholdOperator(
      settings[group.groupId]?.thresholdOperator,
    ),
  })), [formula, groups, settings]);
  useEffect(() => {
    const knownGroupIds = new Set(rows.map(row => row.groupId));
    setSelectedIds(current => {
      const next = new Set([...current].filter(groupId => knownGroupIds.has(groupId)));
      return next.size === current.size ? current : next;
    });
  }, [rows]);
  const visibleRows = useMemo(() => {
    const query = search.trim().toLocaleLowerCase('ru');
    return rows.filter(row => {
      const matchesSearch = !query || [row.label, row.description]
        .some(value => value.toLocaleLowerCase('ru').includes(query));
      const matchesEnabled = enabledFilter === 'ALL'
        || (enabledFilter === 'ENABLED' && row.enabled)
        || (enabledFilter === 'DISABLED' && !row.enabled);
      const matchesHardGate = hardGateFilter === 'ALL'
        || (hardGateFilter === 'ENABLED' && row.hardGate)
        || (hardGateFilter === 'DISABLED' && !row.hardGate);
      return matchesSearch && matchesEnabled && matchesHardGate;
    });
  }, [enabledFilter, hardGateFilter, rows, search]);
  const focusGroupName = (row: GroupTableRow) => {
    const input = groupNameInputRefs.current[row.groupId];
    input?.focus();
    input?.select();
  };
  const enabledFilterOptions = useMemo(() => ([
    {
      value: 'ENABLED',
      label: 'Активные',
      count: rows.filter(row => row.enabled).length,
      countTone: 'success' as const,
    },
    {
      value: 'DISABLED',
      label: 'Неактивные',
      count: rows.filter(row => !row.enabled).length,
      countTone: 'neutral' as const,
    },
  ]), [rows]);
  const hardGateFilterOptions = useMemo(() => ([
    {
      value: 'ENABLED',
      label: 'Блокирующие',
      count: rows.filter(row => row.hardGate).length,
      countTone: 'danger' as const,
    },
    {
      value: 'DISABLED',
      label: 'Неблокирующие',
      count: rows.filter(row => !row.hardGate).length,
      countTone: 'neutral' as const,
    },
  ]), [rows]);
  const activeFilterCount = Number(enabledFilter !== 'ALL')
    + Number(hardGateFilter !== 'ALL');
  const clearAllFilters = () => {
    setEnabledFilter('ALL');
    setHardGateFilter('ALL');
  };
  const handleFilterVisibilityChange = (key: string, visible: boolean) => {
    if (key !== 'enabled' && key !== 'hardGate') return;
    const filterKey = key as GroupTableFilterKey;
    setFilterVisibility(current => ({ ...current, [filterKey]: visible }));
    if (!visible) {
      if (filterKey === 'enabled') setEnabledFilter('ALL');
      if (filterKey === 'hardGate') setHardGateFilter('ALL');
    }
  };
  const handleSort = (field: string) => {
    if (!['label', 'description', 'evaluatorCount', 'status', 'participation', 'weight', 'evaluatorWeightSum', 'aggregation', 'boundaries', 'hardGate']
      .includes(field)) return;
    setSortStates(current => [{
      field,
      desc: current[0]?.field === field ? !current[0].desc : false,
    }]);
  };

  const columns: ColumnDef<GroupTableRow>[] = [
    {
      key: 'checkbox',
      label: 'Выбор',
      width: CHECKBOX_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 0,
      align: 'center',
    },
    {
      key: 'label',
      label: 'Название группы',
      headerTooltip: 'Название группы оценки, используемое в формуле профиля.',
      width: PROFILE_GROUP_NAME_COLUMN_WIDTH,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.groupLabel,
      sortable: true,
      visible: true,
      order: 1,
      sortValue: row => row.label,
      render: row => (
        <PushInput
          className={styles.groupTableInput}
          size="small"
          ref={input => {
            groupNameInputRefs.current[row.groupId] = input;
          }}
          aria-label={`Название группы в таблице «${row.label}»`}
          value={row.label}
          onChange={(_, data) => onGroupChange(row.groupId, { label: data.value })}
        />
      ),
    },
    {
      key: 'description',
      label: 'Описание группы',
      headerTooltip: 'Краткое описание назначения и состава группы оценки.',
      width: PROFILE_GROUP_DESCRIPTION_COLUMN_WIDTH,
      stretch: true,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.description,
      sortable: true,
      visible: true,
      order: 2,
      sortValue: row => row.description,
      render: row => (
        <PushInput
          className={styles.groupTableInput}
          size="small"
          aria-label={`Описание группы в таблице «${row.label}»`}
          value={row.description}
          onChange={(_, data) => onSettingsChange(row.groupId, {
            description: data.value,
          })}
        />
      ),
    },
    {
      key: 'evaluatorCount',
      label: 'Проверок',
      headerTooltip: 'Количество проверок, включённых в группу оценки.',
      width: '96px',
      stretch: false,
      autoFitWidth: 96,
      sortable: true,
      visible: true,
      order: 3,
      align: 'left',
      sortValue: row => evaluatorCountsByGroup.get(row.groupId) ?? 0,
      render: row => {
        const count = evaluatorCountsByGroup.get(row.groupId) ?? 0;
        return (
          <button
            type="button"
            className={styles.groupTableCountLink}
            data-table-cell-control="true"
            data-button-height="auto"
            aria-label={`Показать проверки группы «${row.label}»: ${count}`}
            title={`Показать проверки группы «${row.label}»`}
            onClick={event => {
              event.stopPropagation();
              onGroupCountClick(row.groupId);
            }}
          >
            {count}
          </button>
        );
      },
    },
    {
      key: 'status',
      label: 'Статус',
      headerTooltip: 'Активность группы. Неактивная группа не участвует в настройке расчёта, но сохраняет свои параметры.',
      ...TABLE_STATUS_COLUMN_PRESET,
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.status}px`,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.status,
      sortable: true,
      visible: true,
      order: 4,
      sortValue: row => Number(row.enabled),
      render: row => (
        <button
          type="button"
          className={styles.tableStatusToggle}
          aria-label={`Статус группы «${row.label}»: ${row.enabled ? 'активна' : 'неактивна'}`}
          aria-pressed={row.enabled}
          title={row.enabled ? 'Выключить группу' : 'Включить группу'}
          onClick={event => {
            event.stopPropagation();
            onSettingsChange(row.groupId, { enabled: !row.enabled });
          }}
        >
          <TableStatusBadge tone={row.enabled ? 'success' : 'danger'}>
            {row.enabled ? 'Активна' : 'Неактивна'}
          </TableStatusBadge>
        </button>
      ),
    },
    {
      key: 'participation',
      label: 'В расчёте',
      headerTooltip: 'Учитывать результаты группы в расчёте и решениях. Это не влияет на статус и запуск отдельных проверок; вес группы сохраняется.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.participation}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.participation,
      sortable: true,
      visible: true,
      order: 5,
      sortValue: row => Number(row.participatesInCalculation),
      render: row => {
        const participatesInCalculation = row.participatesInCalculation;
        return (
          <button
            type="button"
            className={styles.tableStatusToggle}
            aria-label={`В расчёте группы «${row.label}»: ${participatesInCalculation ? 'участвует' : 'не участвует'}`}
            aria-pressed={participatesInCalculation}
            title={participatesInCalculation
              ? 'Исключить группу из расчёта'
              : 'Включить группу в расчёт'}
            onClick={event => {
              event.stopPropagation();
              onGroupChange(row.groupId, {
                participatesInCalculation: !participatesInCalculation,
              });
            }}
          >
            <TableStatusBadge tone={participatesInCalculation ? 'success' : 'danger'}>
              {participatesInCalculation ? 'Участвует' : 'Не участвует'}
            </TableStatusBadge>
          </button>
        );
      },
    },
    {
      key: 'weight',
      label: 'Вес',
      headerTooltip: 'Доля итоговой оценки, выделенная группе. Самостоятельные проверки получают свою долю итоговой оценки отдельно от групп.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.weight}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.weight,
      sortable: true,
      visible: true,
      order: 6,
      align: 'left',
      sortValue: row => row.weight,
      render: row => (
        <PushScoreWeightCell
          value={row.weight}
          ariaLabel={`Вес группы «${row.label}»`}
          disabled={!row.enabled}
          title={!row.enabled
            ? 'Включите группу, чтобы настроить вес.'
            : undefined}
          onChange={weight => onGroupChange(row.groupId, { weight })}
        />
      ),
    },
    {
      key: 'evaluatorWeightSum',
      label: 'Сумма',
      headerTooltip: 'Сумма весов всех проверок, включённых в группу. Для полного состава группы значение должно быть равно 100%.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.groupWeightSum}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.groupWeightSum,
      sortable: true,
      visible: true,
      order: 7,
      align: 'left',
      sortValue: row => evaluatorWeightSumsByGroup.get(row.groupId) ?? 0,
      render: row => (
        <span className={styles.staticTableValue}>
          {formatPushScoreWeight(evaluatorWeightSumsByGroup.get(row.groupId) ?? 0)}
        </span>
      ),
    },
    {
      key: 'aggregation',
      label: 'Агрегация',
      headerTooltip: 'Как объединяются оценки завершённых проверок внутри группы: максимум, среднее, минимум, P50, P95 или P99.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation,
      sortable: true,
      visible: true,
      order: 8,
      sortValue: row => GROUP_AGGREGATION_LABELS[row.aggregation],
      render: row => (
        <InlineEditableSelect
          value={row.aggregation}
          options={AGGREGATION_OPTIONS}
          isPill
          tableCellControl
          ariaLabel={`Агрегация группы «${row.label}»`}
          className={styles.evaluatorTableSelect}
          title={!row.enabled
            ? 'Включите группу, чтобы настроить агрегацию.'
            : undefined}
          disabled={!row.enabled}
          onChange={option => onGroupChange(row.groupId, {
            aggregation: option.value as FormulaGroup['aggregation'],
          })}
          renderValue={currentValue => (
            <TableStatusBadge tone="neutral">
              {GROUP_AGGREGATION_LABELS[currentValue as FormulaGroup['aggregation']]
                ?? currentValue}
            </TableStatusBadge>
          )}
        />
      ),
    },
    {
      key: 'boundaries',
      label: 'Границы',
      headerTooltip: 'Локальные нижние границы красного, жёлтого и зелёного диапазонов. Они переопределяют глобальные диапазоны качества только для этой группы.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.boundaries}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.boundaries,
      sortable: true,
      visible: true,
      order: 9,
      sortValue: row => `${row.boundaries.redLowerInclusive}:${row.boundaries.yellowLowerInclusive}:${row.boundaries.greenLowerInclusive}`,
      render: row => (
        <PushScoreBoundariesCell
          values={row.boundaries}
          disabled={!row.enabled}
          label={`Границы группы «${row.label}»`}
          title={!row.enabled
            ? 'Включите группу, чтобы настроить границы качества.'
            : 'Красная, жёлтая и зелёная границы качества. Значения — нижние границы диапазонов.'}
          onChange={values => onBoundariesChange(row.groupId, values)}
        />
      ),
    },
    {
      key: 'hardGate',
      label: 'Блокирующая',
      headerTooltip: 'Переключатель блокировки, условие и значение от 0,00 до 1,00, с которыми сравнивается итоговая оценка группы.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate,
      sortable: true,
      visible: true,
      order: 10,
      sortValue: row => Number(row.hardGate),
      render: row => (
        <PushScoreBlockingCell
          hardGate={row.hardGate}
          operator={normalizePushScoreThresholdOperator(row.thresholdOperator)}
          minimumScore={row.minimumScore}
          disabled={!row.enabled}
          hardGateAriaLabel={`${row.label}: блокировка ${row.hardGate ? 'включена' : 'выключена'}`}
          operatorAriaLabel={`Условие порога группы «${row.label}»`}
          thresholdAriaLabel={`Порог группы «${row.label}»`}
          title={!row.enabled
            ? 'Включите группу, чтобы настроить блокировку и порог.'
            : undefined}
          onHardGateChange={hardGate => onSettingsChange(row.groupId, { hardGate })}
          onOperatorChange={thresholdOperator => onSettingsChange(row.groupId, {
            thresholdOperator,
          })}
          onMinimumScoreChange={minimumScore => onSettingsChange(row.groupId, {
            minimumScore,
          })}
        />
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel="Группы проверок"
      tableId="push-profile-draft-groups"
      className={`${styles.profileConfigurationTable} ${styles.groupTable}`}
      data={visibleRows}
      defaultColumns={columns}
      configurable
      columnSettingsIconOnly
      contained
      verticalScroll
      footerPlacement="inside"
      getItemId={row => row.groupId}
      getRowLabel={row => row.label}
      selectOnRowClick={false}
      onEdit={focusGroupName}
      onDelete={onDeleteGroup}
      deleteDisabled={groups.length <= 1}
      columnOrderRevision={10}
      selectedIds={selectedIds}
      onSelectIds={setSelectedIds}
      onSort={handleSort}
      sortState={sortState}
      sortStates={sortStates}
      pagination={{
        initialPageSize: 10,
        pageSizeOptions: [10, 20, 50, 100],
        storageKey: 'push-profile-draft-groups-page-size-v1',
        variant: 'compact',
        placement: 'footer',
        showSelectionSummary: true,
      }}
      emptyMessage={search || activeFilterCount > 0
        ? 'По этому запросу и фильтру группы не найдены. Измените условия поиска.'
        : 'Формула оценки ещё не содержит групп.'}
      toolbar={{
        className: styles.groupToolbar,
        layout: 'table',
        left: (
          <SearchInput
            aria-label="Поиск групп проверок по названию или описанию"
            value={search}
            onChange={setSearch}
            placeholder="Название или описание группы…"
          />
        ),
        filtering: (
          <>
            <TableFilterVisibilityControl
              tooltip={activeFilterCount > 0
                ? `Фильтры групп: ${activeFilterCount}`
                : 'Фильтры групп'}
              activeCount={activeFilterCount}
              onClearFilters={clearAllFilters}
              popoverLabel="Отображаемые фильтры групп"
              options={[
                { key: 'enabled', label: 'Статус', visible: filterVisibility.enabled },
                { key: 'hardGate', label: 'Блокировка', visible: filterVisibility.hardGate },
              ]}
              onChange={handleFilterVisibilityChange}
            />
            {filterVisibility.enabled && (
              <TableOptionFilterControl
                label="Статус"
                value={enabledFilter === 'ALL' ? null : enabledFilter}
                options={enabledFilterOptions}
                onChange={value => setEnabledFilter(
                  (value ?? 'ALL') as GroupTableFilterValue,
                )}
                ariaLabel="Фильтр по статусу группы"
                popoverLabel="Статус группы"
                allOptionsLabel="Все статусы"
              />
            )}
            {filterVisibility.hardGate && (
              <TableOptionFilterControl
                label="Блокировка"
                value={hardGateFilter === 'ALL' ? null : hardGateFilter}
                options={hardGateFilterOptions}
                onChange={value => setHardGateFilter(
                  (value ?? 'ALL') as GroupTableFilterValue,
                )}
                ariaLabel="Фильтр по блокировке"
                popoverLabel="Состояние блокировки"
                allOptionsLabel="Все варианты"
              />
            )}
          </>
        ),
      }}
    />
  );
};

const FormulaGroupMembersTable = ({
  group,
  groups,
  members,
  onMoveMember,
  onUpdateWeight,
  onUpdateParticipation,
}: {
  group: FormulaGroup;
  groups: FormulaGroup[];
  members: FormulaMember[];
  onMoveMember: (evaluatorCode: string, groupId: string) => void;
  onUpdateWeight: (evaluatorCode: string, weight: number) => void;
  onUpdateParticipation: (evaluatorCode: string, participates: boolean) => void;
}) => {
  const [search, setSearch] = useState('');
  const visibleMembers = useMemo(() => {
    const query = search.trim().toLocaleLowerCase('ru');
    return query
      ? members.filter(member => member.evaluatorCode.toLocaleLowerCase('ru').includes(query))
      : members;
  }, [members, search]);
  const columns: ColumnDef<FormulaMember>[] = [
    {
      key: 'evaluatorCode',
      label: 'Проверка',
      headerTooltip: 'Проверка, входящая в эту группу оценки.',
      width: 'minmax(220px, 1.4fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: member => (
        <code className={styles.formulaMemberCode}>{member.evaluatorCode}</code>
      ),
    },
    {
      key: 'groupId',
      label: 'Группа',
      headerTooltip: 'Группа, в которой учитывается проверка.',
      width: 'minmax(200px, 1fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: member => (
        <PushSelect
          aria-label={`Группа проверки ${member.evaluatorCode}`}
          value={member.groupId}
          onChange={event => onMoveMember(member.evaluatorCode, event.target.value)}
        >
          {groups.map(option => (
            <option key={option.groupId} value={option.groupId}>{option.label}</option>
          ))}
        </PushSelect>
      ),
    },
    {
      key: 'weight',
      label: 'Вес',
      width: 'minmax(150px, .6fr)',
      headerTooltip: 'Процент веса внутри выбранной группы. Самостоятельные проверки настраиваются отдельно и получают процент итоговой оценки напрямую.',
      sortable: false,
      visible: true,
      order: 2,
      render: member => (
        <PushInput
          aria-label={`Вес проверки ${member.evaluatorCode}`}
          type="number"
          min={1}
          max={100}
          value={String(member.weight)}
          onChange={(_, data) => onUpdateWeight(member.evaluatorCode, Number(data.value))}
        />
      ),
    },
    {
      key: 'membership',
      label: 'В расчёте',
      headerTooltip: 'Учитывать результат проверки в расчёте и решениях. Вес проверки сохраняется при выключении.',
      width: 'minmax(190px, .7fr)',
      sortable: false,
      visible: true,
      order: 3,
      render: member => (
        <button
          type="button"
          className={styles.tableStatusToggle}
          aria-label={`В расчёте проверки «${member.evaluatorCode}»: ${member.participatesInCalculation ? 'участвует' : 'не участвует'}`}
          aria-pressed={member.participatesInCalculation}
          title={member.participatesInCalculation
            ? 'Исключить проверку из расчёта'
            : 'Включить проверку в расчёт'}
          onClick={event => {
            event.stopPropagation();
            onUpdateParticipation(
              member.evaluatorCode,
              !member.participatesInCalculation,
            );
          }}
        >
          <TableStatusBadge tone={member.participatesInCalculation ? 'success' : 'danger'}>
            {member.participatesInCalculation ? 'Участвует' : 'Не участвует'}
          </TableStatusBadge>
        </button>
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel={`Проверки группы ${group.label}`}
      tableId={`push-profile-draft-formula-${group.groupId}`}
      className={styles.formulaMemberTable}
      data={visibleMembers}
      defaultColumns={columns}
      configurable={false}
      contained
      pagination={false}
      getItemId={member => member.evaluatorCode}
      selectOnRowClick={false}
      emptyMessage={search
        ? 'В этой группе нет проверки с таким кодом.'
        : 'В группе нет проверок. Перенесите сюда проверку из другой группы.'}
      toolbar={{
        className: styles.formulaMemberToolbar,
        left: (
          <SearchInput
            aria-label={`Поиск проверок в группе ${group.label}`}
            value={search}
            onChange={setSearch}
            placeholder="Найти по коду…"
          />
        ),
        right: (
          <PushText size={200} className={styles.evaluatorTableCount}>
            Показано {visibleMembers.length} из {members.length}
          </PushText>
        ),
      }}
    />
  );
};

const FormulaStandaloneMembersTable = ({
  members,
  onUpdateWeight,
  onUpdateAggregation,
  onUpdateParticipation,
}: {
  members: FormulaMember[];
  onUpdateWeight: (evaluatorCode: string, weight: number) => void;
  onUpdateAggregation: (
    evaluatorCode: string,
    aggregation: FormulaMember['aggregation'],
  ) => void;
  onUpdateParticipation: (evaluatorCode: string, participates: boolean) => void;
}) => {
  const columns: ColumnDef<FormulaMember>[] = [
    {
      key: 'evaluatorCode',
      label: 'Проверка',
      headerTooltip: 'Самостоятельная проверка, которая получает долю итоговой оценки напрямую.',
      width: 'minmax(240px, 1.4fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: member => (
        <code className={styles.formulaMemberCode}>{member.evaluatorCode}</code>
      ),
    },
    {
      key: 'weight',
      label: 'Вес, %',
      headerTooltip: 'Процент итоговой оценки, выделенный самостоятельной проверке.',
      width: 'minmax(140px, .6fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: member => (
        <PushInput
          aria-label={`Вес самостоятельной проверки ${member.evaluatorCode}`}
          type="number"
          min={1}
          max={100}
          value={String(member.weight)}
          onChange={(_, data) => onUpdateWeight(member.evaluatorCode, Number(data.value))}
        />
      ),
    },
    {
      key: 'aggregation',
      label: 'Агрегация',
      headerTooltip: 'Как объединяются оценки самостоятельной проверки по строкам аудита: максимум, среднее, минимум, P50, P95 или P99.',
      width: 'minmax(160px, .8fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: member => (
        <PushSelect
          aria-label={`Агрегация самостоятельной проверки ${member.evaluatorCode}`}
          value={member.aggregation}
          onChange={event => onUpdateAggregation(
            member.evaluatorCode,
            event.target.value as FormulaMember['aggregation'],
          )}
        >
          <option value="MAXIMUM">Максимум</option>
          <option value="AVERAGE">Среднее</option>
          <option value="MINIMUM">Минимум</option>
          <option value="P50">P50</option>
          <option value="P95">P95</option>
          <option value="P99">P99</option>
        </PushSelect>
      ),
    },
    {
      key: 'participation',
      label: 'В расчёте',
      headerTooltip: 'Учитывать результат самостоятельной проверки в расчёте и решениях. Вес сохраняется при выключении.',
      width: 'minmax(190px, .7fr)',
      sortable: false,
      visible: true,
      order: 3,
      render: member => (
        <button
          type="button"
          className={styles.tableStatusToggle}
          aria-label={`В расчёте проверки «${member.evaluatorCode}»: ${member.participatesInCalculation ? 'участвует' : 'не участвует'}`}
          aria-pressed={member.participatesInCalculation}
          title={member.participatesInCalculation
            ? 'Исключить проверку из расчёта'
            : 'Включить проверку в расчёт'}
          onClick={event => {
            event.stopPropagation();
            onUpdateParticipation(
              member.evaluatorCode,
              !member.participatesInCalculation,
            );
          }}
        >
          <TableStatusBadge tone={member.participatesInCalculation ? 'success' : 'danger'}>
            {member.participatesInCalculation ? 'Участвует' : 'Не участвует'}
          </TableStatusBadge>
        </button>
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel="Самостоятельные проверки в формуле"
      tableId="push-profile-draft-formula-standalone"
      className={styles.formulaMemberTable}
      data={members}
      defaultColumns={columns}
      configurable={false}
      contained
      pagination={false}
      getItemId={member => member.evaluatorCode}
      selectOnRowClick={false}
      emptyMessage="Все проверки распределены по группам."
    />
  );
};

const ScoreFormulaBuilder = ({
  projectId,
  form,
  update,
  evaluatorParticipationDefaults = {},
  sectionId,
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
  evaluatorParticipationDefaults?: Readonly<Record<string, boolean>>;
  sectionId?: string;
}) => {
  const [exampleScores, setExampleScores] = useState<Record<string, number>>({});
  const formula = form.scoreFormula;
  const weightCapacityIssues = useMemo(
    () => formula ? pushScoreFormulaWeightCapacityIssues(formula) : [],
    [formula],
  );
  const formulaValidationErrors = useMemo(
    () => pushScoreFormulaErrors(formula, form.evaluatorBindings),
    [form.evaluatorBindings, formula],
  );
  const previewScores = Object.fromEntries((formula?.evaluatorWeights ?? []).map(
    weight => [weight.evaluatorCode, exampleScores[weight.evaluatorCode] ?? 0.75],
  ));
  const previewInputValid = Boolean(formula)
    && formulaValidationErrors.length === 0
    && Object.values(previewScores).every(score => (
      Number.isFinite(score) && score >= 0 && score <= 1
    ));
  const preview = useQuery({
    queryKey: [
      'push-profile-score-formula-preview',
      projectId,
      formula,
      previewScores,
    ],
    queryFn: () => previewPushProfileScoreFormula(
      projectId,
      formula!,
      previewScores,
    ),
    enabled: Boolean(projectId) && previewInputValid,
    retry: false,
    staleTime: 0,
  });
  if (!formula) {
    return (
      <section
        id={sectionId}
        className={styles.subPanel}
        aria-labelledby="score-formula-title"
      >
        <h4 id="score-formula-title">Расчёт итоговой оценки</h4>
        <p className={styles.muted}>
          Объедините проверки в группы и задайте их влияние на итог.
          Оценка рассчитывается по шкале от 0 до 1; объяснения и подтверждения сохраняются отдельно.
        </p>
        <div className={styles.formulaMembershipOnboarding}>
          <strong>Добавьте проверки в расчёт</strong>
          <p className={styles.muted}>
            Все выбранные в профиле проверки участвуют в расчёте. После создания формулы
            каждая проверка без явной группы станет самостоятельным участником верхнего
            уровня и будет влиять на итоговую оценку без создания отдельной группы.
          </p>
        </div>
        <Button
          disabled={form.evaluatorBindings.length === 0}
          onClick={() => update(current => {
            const scoreFormula = defaultPushScoreFormula(
              current.evaluatorBindings,
              evaluatorParticipationDefaults,
            );
            return {
              ...current,
              scoreFormula,
              decisionPolicy: defaultPushScoreDecisionPolicy({
                scoreFormula,
                evaluatorBindings: current.evaluatorBindings,
              }),
            };
          })}
        >
          Настроить расчёт оценки
        </Button>
      </section>
    );
  }

  const standaloneMembers = formula.evaluatorWeights.filter(member => member.groupId === null);
  const groupWeightTotal = formula.groups.reduce((sum, group) => sum + group.weight, 0);
  const topLevelWeightTotal = groupWeightTotal
    + standaloneMembers.reduce((sum, member) => sum + member.weight, 0);
  const previewBandLabel = preview.data
    ? formula.displayBands.find(band => band.bandCode === preview.data?.bandCode)?.label
      ?? preview.data.bandCode
    : null;
  return (
    <section
      id={sectionId}
      className={`${styles.subPanel} ${styles.formulaLabBuilder}`}
      aria-labelledby="score-formula-title"
    >
      <div className={styles.formulaHeading}>
        <div>
          <h4 id="score-formula-title">Расчёт итоговой оценки</h4>
          <p className={styles.muted}>
            Итог зависит от веса проверок внутри групп, веса групп и самостоятельных проверок.
          </p>
        </div>
      </div>

      {weightCapacityIssues.length > 0 && (
        <PushFeedbackBanner
          intent="error"
          title="Невозможно распределить положительные веса"
        >
          <PushFeedbackBody>
            {weightCapacityIssues.map(issue => (
              <p key={issue.groupId}>
                В группе «{issue.groupLabel}» {issue.memberCount} проверок. Максимум —{' '}
                {issue.maximumMembers}; распределите проверки между группами.
              </p>
            ))}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      <div className={styles.formulaOverview} aria-label="Сводка расчёта оценки">
        <article>
          <span>Групп</span>
          <strong>{formula.groups.length}</strong>
          <small>Суммарный вес групп {groupWeightTotal}%</small>
        </article>
        <article>
          <span>Самостоятельных проверок</span>
          <strong>{standaloneMembers.length}</strong>
          <small>
            Вклад в общий расчёт {standaloneMembers.reduce((sum, member) => sum + member.weight, 0)}%
          </small>
        </article>
        <article>
          <span>Проверок</span>
          <strong>{formula.evaluatorWeights.length}</strong>
          <small>
            Все выбранные проверки включены в расчёт
          </small>
        </article>
        <article>
          <span>Минимальное покрытие</span>
          <strong>{Math.round(formula.minimumCoverage * 100)}%</strong>
          <small>Порог для расчёта итога</small>
        </article>
      </div>

      <aside className={styles.formulaResultPanel} aria-label="Предпросмотр итоговой оценки">
        <div className={styles.formulaResultScore}>
          <span>Предпросмотр оценки</span>
          <strong>{preview.data ? preview.data.displayScore : '—'}</strong>
          <small>
            {preview.data
              ? `из 100 · ${previewBandLabel}`
              : 'Настройте расчёт для предпросмотра'}
          </small>
        </div>
        {preview.isFetching && <PushSpinner size="tiny" label="Пересчитываем оценку…" />}
        {!previewInputValid && (
          <PushText role="status">
            Предпросмотр приостановлен: {formulaValidationErrors[0]
              ?? 'проверьте тестовые значения от 0 до 1.'}
          </PushText>
        )}
        {preview.isError && (
          <PushFeedbackBanner intent="error" title="Не удалось пересчитать оценку">
            <PushFeedbackBody>
              {pushProfileErrorMessage(preview.error)} Измените настройки и попробуйте снова.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {preview.data?.evaluators.filter(evaluator => evaluator.groupId === null).map(evaluator => (
          <div className={styles.formulaResultGroup} key={`standalone:${evaluator.evaluatorCode}`}>
            <span>Самостоятельная проверка: {evaluator.evaluatorCode}</span>
            <strong>{evaluator.rawScore === null ? '—' : Math.round(evaluator.rawScore * 100)}</strong>
            <small>
              Вклад в итог: {evaluator.weightedContribution === null
                ? '—'
                : (evaluator.weightedContribution * 100).toLocaleString('ru-RU', {
                  maximumFractionDigits: formula.roundingPolicy.displayScale,
                })}
            </small>
            {preview.data.localBandCodes?.[`EVALUATOR:${evaluator.evaluatorCode}`] && (
              <small>
                Диапазон: {PUSH_SCORE_BAND_LABELS[
                  preview.data.localBandCodes[`EVALUATOR:${evaluator.evaluatorCode}`]
                ] ?? preview.data.localBandCodes[`EVALUATOR:${evaluator.evaluatorCode}`]}
              </small>
            )}
          </div>
        ))}
      </aside>

      <details className={styles.formulaPreview}>
        <summary>Проверка на примере и технические данные</summary>
        <div className={styles.formulaExample}>
          {formula.evaluatorWeights.map(weight => (
            <PushField key={weight.evaluatorCode} label={`Оценка ${weight.evaluatorCode}, 0–1`}>
              <PushInput
                aria-label={`Пример оценки проверки ${weight.evaluatorCode}`}
                type="number"
                min={0}
                max={1}
                step={0.05}
                value={String(exampleScores[weight.evaluatorCode] ?? 0.75)}
                onChange={(_, data) => setExampleScores(current => ({
                  ...current,
                  [weight.evaluatorCode]: Number(data.value),
                }))}
              />
            </PushField>
          ))}
          {!previewInputValid && (
            <PushText role="status">
              Предпросмотр приостановлен: {formulaValidationErrors[0]
                ?? 'проверьте тестовые значения от 0 до 1.'}
            </PushText>
          )}
          {preview.isFetching && (
            <PushSpinner size="tiny" label="Рассчитываем пример…" />
          )}
          {preview.isError && (
            <PushFeedbackBanner intent="error" title="Не удалось рассчитать пример">
              <PushFeedbackBody>
                {pushProfileErrorMessage(preview.error)} Проверьте настройки и попробуйте снова.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {preview.data && (
            <div data-score-formula-server-preview="true">
              <strong>Итоговая оценка: {preview.data.displayScore === null
                ? 'недоступна'
                : preview.data.displayScore}</strong>
              <PushText>Диапазон: {previewBandLabel ?? 'нет'}</PushText>
              {preview.data.groups.map(group => (
                <PushText key={group.groupId}>
                  {group.label}: {group.displayScore === null
                    ? 'не участвует в расчёте'
                    : `${group.displayScore} · вклад в итог ${group.weightedContribution === null
                      ? '—'
                      : (group.weightedContribution * 100).toLocaleString('ru-RU', {
                        maximumFractionDigits: formula.roundingPolicy.displayScale,
                      })}`}
                </PushText>
              ))}
              {preview.data.evaluators.filter(evaluator => evaluator.groupId === null).map(evaluator => (
                <PushText key={`standalone:${evaluator.evaluatorCode}`}>
                  Самостоятельная проверка {evaluator.evaluatorCode}: {evaluator.rawScore === null
                    ? 'нет результата'
                    : `${Math.round(evaluator.rawScore * 100)} · вклад в итог ${evaluator.weightedContribution === null
                      ? '—'
                      : (evaluator.weightedContribution * 100).toLocaleString('ru-RU', {
                        maximumFractionDigits: formula.roundingPolicy.displayScale,
                      })}`}
                </PushText>
              ))}
              <PushText size={100}>Версия расчёта: {preview.data.engineVersion}</PushText>
              <PushText size={100}>Контрольная сумма: {preview.data.formulaDigest}</PushText>
            </div>
          )}
        </div>
        <pre>{JSON.stringify(formula, null, 2)}</pre>
      </details>
    </section>
  );
};

/** The profile only selects exact evaluator versions. */
const EvaluatorConfigurationPanel = ({
  projectId,
  form,
  update,
  evaluatorParticipationDefaults = {},
  onEvaluatorParticipationDefaultChange,
  onContentReady,
  formulaValidationMessages = [],
  validationMessages = [],
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
  evaluatorParticipationDefaults?: Readonly<Record<string, boolean>>;
  onEvaluatorParticipationDefaultChange?: (evaluatorCode: string, value?: boolean) => void;
  onContentReady?: () => void;
  formulaValidationMessages?: string[];
  validationMessages?: string[];
}) => {
  const user = useUserStore(state => state.user);
  const { navigate, registerNavigationBlocker } = useRouter();
  const canManageGlobalCatalog = canUseAdminControlPlane(
    user,
    PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT,
  );
  const [evaluatorSearch, setEvaluatorSearch] = useState('');
  const [evaluatorSelectionFilter, setEvaluatorSelectionFilter] = useState<
    'ALL' | 'SELECTED' | 'NOT_SELECTED'
  >('ALL');
  const [evaluatorGroupFilter, setEvaluatorGroupFilter] = useState<string | null>(null);
  const [evaluatorReferenceFilter, setEvaluatorReferenceFilter] = useState<
    EvaluatorReferenceFilter | null
  >(null);
  const [filterVisibility, setFilterVisibility] = useState(
    DEFAULT_EVALUATOR_FILTER_VISIBILITY,
  );
  const [groupingMode, setGroupingMode] = useState<EvaluatorGroupingMode>(
    initialEvaluatorGroupingMode,
  );
  const [sortStates, setSortStates] = useState<SortState[]>(() => [{
    field: 'label',
    desc: false,
  }]);
  const [evaluatorDetailsCode, setEvaluatorDetailsCode] = useState('');
  const [evaluatorDetailsVersionId, setEvaluatorDetailsVersionId] = useState('');
  const [groupSettings, setGroupSettings] = useState<
    Record<string, GroupTableSettings>
  >({});
  const [evaluatorHardGateSettings, setEvaluatorHardGateSettings] = useState<
    Record<string, boolean>
  >({});
  const [evaluatorStatusSettings, setEvaluatorStatusSettings] = useState<
    Record<string, boolean>
  >({});
  const evaluatorDetailsDirtyRef = useRef(false);
  const evaluatorDetailsConfirmationRef = useRef<Promise<boolean> | null>(null);
  const sortState = sortStates[0] ?? { field: 'label', desc: false };
  const formulaGroups = form.scoreFormula?.groups ?? [];
  const canEqualizeWeights = Boolean(
    form.scoreFormula && canEqualizePushScoreFormulaWeights(form.scoreFormula),
  );
  const equalizeWeights = () => update(current => {
    const scoreFormula = current.scoreFormula;
    if (!scoreFormula) return current;
    return {
      ...current,
      scoreFormula: equalizePushScoreFormulaWeights(scoreFormula),
    };
  });
  const groupFloorRules = form.decisionPolicy?.floorRules ?? [];
  const evaluators = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    queryFn: () => listPushEvaluators(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const requiredReferenceTypes = useMemo(() => Array.from(new Set(
    (evaluators.data?.items ?? []).flatMap(evaluator => (
      evaluator.requiredReferenceTypes ?? []
    )),
  )).sort(), [evaluators.data?.items]);
  const referenceVersionQueries = useQueries({
    queries: requiredReferenceTypes.map(type => ({
      queryKey: pushProfileKeys.dictionaryVersions(projectId, type),
      queryFn: () => listPushProjectDictionaryVersions(
        projectId,
        type as PushProjectDictionaryType,
      ),
      enabled: Boolean(projectId),
    })),
  });
  const referenceVersionsLoading = referenceVersionQueries.some(query => query.isLoading);

  useEffect(() => {
    if (evaluators.isLoading || referenceVersionsLoading) return;
    onContentReady?.();
  }, [evaluators.isLoading, onContentReady, referenceVersionsLoading]);

  useEffect(() => {
    setGroupSettings(current => {
      const next = Object.fromEntries(formulaGroups.map(group => {
        const existing = current[group.groupId];
        const floorRule = groupFloorRules.find(rule => (
          rule.scope === 'GROUP' && rule.targets.includes(group.groupId)
        ));
        if (existing) {
          const nextMinimumScore = floorRule?.minimumScore;
          const nextThresholdOperator = normalizePushScoreThresholdOperator(
            floorRule?.operator,
          );
          const nextHardGate = floorRule?.hardGate ?? false;
          return [
            group.groupId,
            nextMinimumScore !== undefined && existing.minimumScore !== nextMinimumScore
              || existing.thresholdOperator !== nextThresholdOperator
              || existing.hardGate !== nextHardGate
              ? {
                ...existing,
                ...(nextMinimumScore === undefined
                  ? {}
                  : { minimumScore: nextMinimumScore }),
                thresholdOperator: nextThresholdOperator,
                hardGate: nextHardGate,
              }
              : existing,
          ];
        }
        return [
          group.groupId,
          defaultGroupTableSettings(
            group,
            floorRule?.minimumScore ?? 0.75,
            normalizePushScoreThresholdOperator(floorRule?.operator),
          ),
        ];
      }));
      const currentKeys = Object.keys(current);
      const nextKeys = Object.keys(next);
      return currentKeys.length === nextKeys.length
        && currentKeys.every(key => current[key] === next[key])
        ? current
        : next;
    });
  }, [formulaGroups, groupFloorRules]);

  const referenceVersions = new Map(requiredReferenceTypes.map((type, index) => [
    type,
    referenceVersionQueries[index]?.data ?? [],
  ]));
  const selected = useMemo(() => new Map(form.evaluatorBindings.map(binding => [
    binding.evaluatorCode,
    binding.evaluatorVersionId,
  ])), [form.evaluatorBindings]);
  const evaluatorItems = evaluators.data?.items ?? [];
  const [tableSelectedIds, setTableSelectedIds] = useState<Set<string>>(new Set());
  useEffect(() => {
    const knownEvaluatorCodes = new Set(
      evaluatorItems.map(evaluator => evaluator.evaluatorCode),
    );
    setTableSelectedIds(current => {
      const next = new Set([...current].filter(code => knownEvaluatorCodes.has(code)));
      return next.size === current.size ? current : next;
    });
    setEvaluatorHardGateSettings(current => {
      const hardGatesByCode = new Map<string, boolean>();
      (form.decisionPolicy?.floorRules ?? [])
        .filter(rule => rule.scope === 'EVALUATOR')
        .forEach(rule => rule.targets.forEach(target => {
          hardGatesByCode.set(target, rule.hardGate ?? false);
        }));
      const next = Object.fromEntries(
        evaluatorItems.map(evaluator => [
          evaluator.evaluatorCode,
          hardGatesByCode.get(evaluator.evaluatorCode)
            ?? current[evaluator.evaluatorCode]
            ?? false,
        ]),
      );
      const currentKeys = Object.keys(current);
      const nextKeys = Object.keys(next);
      return currentKeys.length === nextKeys.length
        && currentKeys.every(key => current[key] === next[key])
        ? current
        : next;
    });
    setEvaluatorStatusSettings(current => {
      const next = Object.fromEntries(evaluatorItems.filter(evaluator => (
        selected.has(evaluator.evaluatorCode)
      )).map(evaluator => {
        const evaluatorCode = evaluator.evaluatorCode;
        return [
          evaluatorCode,
          current[evaluatorCode] ?? true,
        ];
      }));
      const currentKeys = Object.keys(current);
      const nextKeys = Object.keys(next);
      return currentKeys.length === nextKeys.length
        && currentKeys.every(key => current[key] === next[key])
        ? current
        : next;
    });
  }, [evaluatorItems, form.decisionPolicy?.floorRules, selected]);
  const scoreGroupLabels = useMemo(
    () => new Map(formulaGroups.map(group => [group.groupId, group.label])),
    [formulaGroups],
  );
  const evaluatorScoreMembers = useMemo(
    () => new Map((form.scoreFormula?.evaluatorWeights ?? []).map(weight => [
      weight.evaluatorCode,
      weight,
    ])),
    [form.scoreFormula?.evaluatorWeights],
  );
  const evaluatorMinimumScores = useMemo(() => {
    const scores = new Map<string, number>();
    (form.decisionPolicy?.floorRules ?? []).forEach(rule => {
      if (rule.scope !== 'EVALUATOR') return;
      rule.targets.forEach(target => scores.set(target, rule.minimumScore));
    });
    return scores;
  }, [form.decisionPolicy?.floorRules]);
  const evaluatorMinimumScoreOperators = useMemo(() => {
    const operators = new Map<string, PushScoreThresholdOperator>();
    (form.decisionPolicy?.floorRules ?? []).forEach(rule => {
      if (rule.scope !== 'EVALUATOR') return;
      rule.targets.forEach(target => operators.set(
        target,
        normalizePushScoreThresholdOperator(rule.operator),
      ));
    });
    return operators;
  }, [form.decisionPolicy?.floorRules]);
  const evaluatorScoreGroupIds = useMemo(
    () => new Map(Array.from(evaluatorScoreMembers.entries()).map(([code, member]) => [
      code,
      member.groupId,
    ])),
    [evaluatorScoreMembers],
  );
  const isEvaluatorActive = (evaluatorCode: string) => (
    evaluatorStatusSettings[evaluatorCode] ?? selected.has(evaluatorCode)
  );
  const evaluatorCountsByGroup = useMemo(() => {
    const counts = new Map<string, number>();
    evaluatorItems.forEach(evaluator => {
      const groupId = evaluatorScoreGroupIds.get(evaluator.evaluatorCode);
      if (!groupId) return;
      counts.set(groupId, (counts.get(groupId) ?? 0) + 1);
    });
    return counts;
  }, [evaluatorItems, evaluatorScoreGroupIds]);
  const evaluatorGroupFilterOptions = useMemo(() => formulaGroups.map(group => ({
    value: group.groupId,
    label: group.label,
    count: evaluatorCountsByGroup.get(group.groupId) ?? 0,
    countTone: 'info' as const,
  })), [evaluatorCountsByGroup, formulaGroups]);
  useEffect(() => {
    if (evaluatorGroupFilter && !formulaGroups.some(group => (
      group.groupId === evaluatorGroupFilter
    ))) {
      setEvaluatorGroupFilter(null);
    }
  }, [evaluatorGroupFilter, formulaGroups]);
  const scoreGroupLabelForEvaluator = (evaluator: PushEvaluatorSummaryV1): string => {
    const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
    if (!member) return 'Вне формулы';
    return member.groupId
      ? scoreGroupLabels.get(member.groupId) ?? member.groupId
      : 'Самостоятельная проверка';
  };
  const evaluatorDetailsTriggerCodeRef = useRef('');
  const evaluatorDetailsEvaluator = useMemo(() => {
    const evaluator = evaluatorItems.find(item => (
      item.evaluatorCode === evaluatorDetailsCode
    ));
    if (!evaluator) return null;
    return {
      evaluatorCode: evaluator.evaluatorCode,
      label: evaluator.label,
      lifecycleState: evaluator.lifecycleState,
      currentVersionId: evaluator.versionRef.evaluatorVersionId ?? null,
    };
  }, [evaluatorDetailsCode, evaluatorItems]);
  const setEvaluatorDetailsDirty = useCallback((dirty: boolean) => {
    evaluatorDetailsDirtyRef.current = dirty;
  }, []);
  const closeEvaluatorDetails = useCallback(async () => {
    if (evaluatorDetailsDirtyRef.current) {
      if (!evaluatorDetailsConfirmationRef.current) {
        evaluatorDetailsConfirmationRef.current = confirmAction({
          title: 'Закрыть без сохранения?',
          message: 'В проверке есть несохранённые изменения. Если закрыть панель, они будут потеряны.',
          confirmLabel: 'Закрыть без сохранения',
          cancelLabel: 'Продолжить редактирование',
          tone: 'warning',
        }).finally(() => {
          evaluatorDetailsConfirmationRef.current = null;
        });
      }
      if (!await evaluatorDetailsConfirmationRef.current) return false;
    }
    evaluatorDetailsDirtyRef.current = false;
    setEvaluatorDetailsCode('');
    setEvaluatorDetailsVersionId('');
    return true;
  }, []);
  const openEvaluatorDetails = useCallback(async (evaluator: PushEvaluatorSummaryV1) => {
    if (evaluator.evaluatorCode === evaluatorDetailsCode
      || !await closeEvaluatorDetails()) return;
    evaluatorDetailsTriggerCodeRef.current = evaluator.evaluatorCode;
    setEvaluatorDetailsVersionId(
      selected.get(evaluator.evaluatorCode)
        ?? evaluator.versionRef.evaluatorVersionId
        ?? '',
    );
    setEvaluatorDetailsCode(evaluator.evaluatorCode);
  }, [closeEvaluatorDetails, evaluatorDetailsCode, selected]);
  useEffect(() => registerNavigationBlocker(async request => {
    if (!evaluatorDetailsDirtyRef.current) return true;
    const target = new URL(request.target, window.location.origin);
    const current = new URL(
      `${request.fromPathname}${request.fromSearch}`,
      window.location.origin,
    );
    if (target.pathname === current.pathname && target.search === current.search) {
      return true;
    }
    return closeEvaluatorDetails();
  }), [closeEvaluatorDetails, registerNavigationBlocker]);
  const openEvaluatorPage = useCallback(async (href: string) => {
    if (!await closeEvaluatorDetails()) return;
    navigate(href);
  }, [closeEvaluatorDetails, navigate]);
  const restoreEvaluatorDetailsFocus = useCallback(() => {
    const selectedRow = Array.from(
      document.querySelectorAll<HTMLElement>('[data-table-row="true"]'),
    ).find(row => row.dataset.rowId === evaluatorDetailsTriggerCodeRef.current);
    return selectedRow?.querySelector<HTMLElement>('[data-column-key="label"]')
      ?? selectedRow
      ?? null;
  }, []);
  const refreshEvaluatorDetails = useCallback(() => {
    void evaluators.refetch();
  }, [evaluators]);
  const evaluatorReferenceFilterOptions = useMemo(() => {
    const requiredCount = evaluatorItems.filter(evaluator => (
      (evaluator.requiredReferenceTypes ?? []).length > 0
    )).length;
    return [
      {
        value: 'REQUIRED',
        label: 'Требуются',
        count: requiredCount,
        countTone: 'warning' as const,
      },
      {
        value: 'NOT_REQUIRED',
        label: 'Не требуются',
        count: evaluatorItems.length - requiredCount,
        countTone: 'neutral' as const,
      },
    ];
  }, [evaluatorItems]);
  const evaluatorSelectionFilterOptions = useMemo(() => {
    const selectedCount = evaluatorItems.filter(evaluator => (
      tableSelectedIds.has(evaluator.evaluatorCode)
    )).length;
    return [
      {
        value: 'SELECTED',
        label: 'Выбранные',
        count: selectedCount,
        countTone: 'success' as const,
      },
      {
        value: 'NOT_SELECTED',
        label: 'Невыбранные',
        count: evaluatorItems.length - selectedCount,
        countTone: 'neutral' as const,
      },
    ];
  }, [evaluatorItems, tableSelectedIds]);
  const visibleEvaluators = useMemo(() => {
    const query = evaluatorSearch.trim().toLocaleLowerCase('ru');
    return evaluatorItems.filter(evaluator => {
      const matchesSearch = !query || [
        evaluator.label,
        evaluator.description,
        evaluator.evaluatorCode,
        evaluator.familyCode,
      ].some(value => value.toLocaleLowerCase('ru').includes(query));
      const isSelected = tableSelectedIds.has(evaluator.evaluatorCode);
      const matchesSelection = evaluatorSelectionFilter === 'ALL'
        || (evaluatorSelectionFilter === 'SELECTED' && isSelected)
        || (evaluatorSelectionFilter === 'NOT_SELECTED' && !isSelected);
      const matchesGroup = evaluatorGroupFilter === null
        || evaluatorScoreGroupIds.get(evaluator.evaluatorCode) === evaluatorGroupFilter;
      const hasReferences = (evaluator.requiredReferenceTypes ?? []).length > 0;
      const matchesReferences = evaluatorReferenceFilter === null
        || (evaluatorReferenceFilter === 'REQUIRED' && hasReferences)
        || (evaluatorReferenceFilter === 'NOT_REQUIRED' && !hasReferences);
      return matchesSearch
        && matchesSelection
        && matchesGroup
        && matchesReferences;
    });
  }, [
    evaluatorGroupFilter,
    evaluatorItems,
    evaluatorReferenceFilter,
    evaluatorSearch,
    evaluatorSelectionFilter,
    evaluatorScoreGroupIds,
    tableSelectedIds,
  ]);
  const evaluatorsByCode = useMemo(() => new Map(
    (evaluators.data?.items ?? []).map(evaluator => [evaluator.evaluatorCode, evaluator]),
  ), [evaluators.data?.items]);
  const setActiveEvaluatorIds = (nextSelectedIds: Set<string>) => {
    update(current => {
      const currentBindings = new Map(current.evaluatorBindings.map(binding => [
        binding.evaluatorCode,
        binding,
      ]));
      const evaluatorBindings = Array.from(nextSelectedIds).flatMap(evaluatorCode => {
        const evaluator = evaluatorsByCode.get(evaluatorCode);
        if (!evaluator) return [];
        const existing = currentBindings.get(evaluatorCode);
        if (existing) return [existing];
        const evaluatorVersionId = evaluator?.versionRef.evaluatorVersionId;
        if (!evaluatorVersionId) return [];
        return [{
          evaluatorCode,
          evaluatorVersionId,
          referenceBindings: Object.fromEntries(
            (evaluator.requiredReferenceTypes ?? []).flatMap(type => {
              const latest = referenceVersions.get(type)?.[0];
              return latest ? [[type, latest.id]] : [];
            }),
          ),
        }];
      });
      const newlyActiveEvaluatorCodes = evaluatorBindings
        .filter(binding => !currentBindings.has(binding.evaluatorCode))
        .map(binding => binding.evaluatorCode);
      const scoreFormula = current.scoreFormula && evaluatorBindings.length > 0
        ? reconcilePushScoreFormulaPreservingWeights(
          current.scoreFormula,
          evaluatorBindings,
          {
            addEvaluatorCodes: newlyActiveEvaluatorCodes,
            participatesInCalculation: false,
            preserveEmptyGroups: true,
          },
        )
        : undefined;
      return {
        ...current,
        evaluatorBindings,
        scoreFormula,
        decisionPolicy: scoreFormula && current.decisionPolicy
          ? reconcilePushScoreDecisionPolicy(current.decisionPolicy, {
            scoreFormula,
            evaluatorBindings,
          })
          : undefined,
      };
    });
  };
  const toggleEvaluatorStatus = (evaluatorCode: string) => {
    const isActive = evaluatorStatusSettings[evaluatorCode] ?? selected.has(evaluatorCode);
    if (isActive) {
      setEvaluatorStatusSettings(current => ({
        ...current,
        [evaluatorCode]: false,
      }));
      return;
    }
    const isSelected = selected.has(evaluatorCode);
    const evaluator = evaluatorsByCode.get(evaluatorCode);
    if (!isSelected && !evaluator?.versionRef.evaluatorVersionId) return;
    setEvaluatorStatusSettings(current => ({
      ...current,
      [evaluatorCode]: true,
    }));
    if (!isSelected && !form.scoreFormula) {
      onEvaluatorParticipationDefaultChange?.(evaluatorCode, false);
    }
    if (!isSelected) setActiveEvaluatorIds(new Set([...selected.keys(), evaluatorCode]));
  };
  const setVersion = (evaluatorCode: string, evaluatorVersionId: string) => {
    update(current => {
      const evaluator = evaluatorsByCode.get(evaluatorCode);
      const requiredReferenceTypes = evaluator?.versionRef.evaluatorVersionId
        === evaluatorVersionId
        ? new Set(evaluator.requiredReferenceTypes ?? [])
        : new Set<string>();
      const evaluatorBindings = current.evaluatorBindings.map(binding => (
        binding.evaluatorCode === evaluatorCode
          ? {
            ...binding,
            evaluatorVersionId,
            referenceBindings: Object.fromEntries(
              Object.entries(binding.referenceBindings ?? {}).filter(([type]) => (
                requiredReferenceTypes.has(type)
              )),
            ),
          }
          : binding
      ));
      const scoreFormula = current.scoreFormula
        ? reconcilePushScoreFormulaPreservingWeights(current.scoreFormula, evaluatorBindings)
        : undefined;
      return {
        ...current,
        evaluatorBindings,
        scoreFormula,
        decisionPolicy: scoreFormula && current.decisionPolicy
          ? reconcilePushScoreDecisionPolicy(current.decisionPolicy, {
            scoreFormula,
            evaluatorBindings,
          })
          : undefined,
      };
    });
  };
  const updateEvaluatorAggregation = (
    evaluatorCode: string,
    aggregation: FormulaMember['aggregation'],
  ) => update(current => {
    if (!current.scoreFormula) return current;
    return {
      ...current,
      scoreFormula: {
        ...current.scoreFormula,
        evaluatorWeights: current.scoreFormula.evaluatorWeights.map(weight => (
          weight.evaluatorCode === evaluatorCode
            ? { ...weight, aggregation }
            : weight
        )),
      },
    };
  });
  const updateEvaluatorParticipation = (
    evaluatorCode: string,
    participatesInCalculation: boolean,
  ) => update(current => {
    if (!current.scoreFormula) return current;
    return {
      ...current,
      scoreFormula: {
        ...current.scoreFormula,
        evaluatorWeights: current.scoreFormula.evaluatorWeights.map(member => (
          member.evaluatorCode === evaluatorCode
            ? { ...member, participatesInCalculation }
            : member
        )),
      },
    };
  });
  const updateEvaluatorWeight = (evaluatorCode: string, weight: number) => update(current => {
    if (!current.scoreFormula) return current;
    const nextWeight = Math.min(100, Math.max(0, Math.round(weight)));
    return {
      ...current,
      scoreFormula: {
        ...current.scoreFormula,
        evaluatorWeights: current.scoreFormula.evaluatorWeights.map(member => (
          member.evaluatorCode === evaluatorCode
            ? { ...member, weight: nextWeight }
            : member
        )),
      },
    };
  });
  const updateEvaluatorMinimumScore = (
    evaluatorCode: string,
    minimumScore: number,
  ) => update(current => {
    const scoreFormula = current.scoreFormula;
    if (!scoreFormula || !scoreFormula.evaluatorWeights.some(member => (
      member.evaluatorCode === evaluatorCode
    ))) return current;
    const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
      scoreFormula,
      evaluatorBindings: current.evaluatorBindings,
    });
    const nextMinimumScore = Math.min(1, Math.max(0, minimumScore));
    return {
      ...current,
      decisionPolicy: upsertPushScoreFloorRule(
        decisionPolicy,
        'EVALUATOR',
        evaluatorCode,
        nextMinimumScore,
        decisionPolicy.floorRules.find(rule => (
          rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
        ))?.operator ?? DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
      ),
    };
  });
  const updateEvaluatorThresholdOperator = (
    evaluatorCode: string,
    operator: PushScoreThresholdOperator,
  ) => update(current => {
    const scoreFormula = current.scoreFormula;
    if (!scoreFormula || !scoreFormula.evaluatorWeights.some(member => (
      member.evaluatorCode === evaluatorCode
    ))) return current;
    const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
      scoreFormula,
      evaluatorBindings: current.evaluatorBindings,
    });
    const currentFloor = decisionPolicy.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
    ));
    return {
      ...current,
      decisionPolicy: upsertPushScoreFloorRule(
        decisionPolicy,
        'EVALUATOR',
        evaluatorCode,
        currentFloor?.minimumScore ?? 0.75,
        normalizePushScoreThresholdOperator(operator),
      ),
    };
  });
  const updateEvaluatorHardGate = (
    evaluatorCode: string,
    hardGate: boolean,
  ) => {
    setEvaluatorHardGateSettings(current => ({
      ...current,
      [evaluatorCode]: hardGate,
    }));
    update(current => {
      const scoreFormula = current.scoreFormula;
      if (!scoreFormula || !scoreFormula.evaluatorWeights.some(member => (
        member.evaluatorCode === evaluatorCode
      ))) return current;
      const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
        scoreFormula,
        evaluatorBindings: current.evaluatorBindings,
      });
      const currentFloor = decisionPolicy.floorRules.find(rule => (
        rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
      ));
      return {
        ...current,
        decisionPolicy: upsertPushScoreFloorRule(
          decisionPolicy,
          'EVALUATOR',
          evaluatorCode,
          currentFloor?.minimumScore ?? 0.75,
          normalizePushScoreThresholdOperator(currentFloor?.operator),
          hardGate,
        ),
      };
    });
  };
  const updateEvaluatorGroup = (evaluatorCode: string, groupId: string | null) => update(current => {
    const scoreFormula = current.scoreFormula;
    if (!scoreFormula || !scoreFormula.evaluatorWeights.some(weight => (
      weight.evaluatorCode === evaluatorCode
    ))) return current;
    const nextScoreFormula = {
      ...scoreFormula,
      evaluatorWeights: scoreFormula.evaluatorWeights.map(weight => (
        weight.evaluatorCode === evaluatorCode
          ? { ...weight, groupId }
          : weight
      )),
    };
    return {
      ...current,
      scoreFormula: nextScoreFormula,
      decisionPolicy: current.decisionPolicy
        ? reconcilePushScoreDecisionPolicy(current.decisionPolicy, {
          scoreFormula: nextScoreFormula,
          evaluatorBindings: current.evaluatorBindings,
        })
      : undefined,
    };
  });
  const addEvaluatorToScoreGroup = (evaluatorCode: string, groupId: string) => update(current => {
    if (!current.scoreFormula || !current.evaluatorBindings.some(binding => (
      binding.evaluatorCode === evaluatorCode
    ))) return current;
    const preserveEmptyGroups = current.scoreFormula.groups.some(group => (
      !current.scoreFormula!.evaluatorWeights.some(weight => weight.groupId === group.groupId)
    ));
    const scoreFormula = reconcilePushScoreFormulaPreservingWeights(
      current.scoreFormula,
      current.evaluatorBindings,
      {
        addEvaluatorCodes: [evaluatorCode],
        targetGroupId: groupId,
        preserveEmptyGroups,
      },
    );
    return {
      ...current,
      scoreFormula,
      decisionPolicy: current.decisionPolicy
        ? reconcilePushScoreDecisionPolicy(current.decisionPolicy, {
          scoreFormula,
          evaluatorBindings: current.evaluatorBindings,
        })
        : undefined,
    };
  });
  const setReferenceVersion = (
    evaluatorCode: string,
    type: string,
    referenceVersionId: string,
  ) => update(current => ({
    ...current,
    evaluatorBindings: current.evaluatorBindings.map(binding => (
      binding.evaluatorCode === evaluatorCode
        ? {
          ...binding,
          referenceBindings: {
            ...(binding.referenceBindings ?? {}),
            [type]: referenceVersionId,
          },
        }
      : binding
    )),
  }));
  const updateGroupTableSettings = (
    groupId: string,
    patch: Partial<GroupTableSettings>,
  ) => {
    const group = formulaGroups.find(item => item.groupId === groupId);
    if (!group) return;
    const nextMinimumScore = patch.minimumScore === undefined
      ? undefined
      : Math.min(1, Math.max(0, patch.minimumScore));
    const nextThresholdOperator = patch.thresholdOperator === undefined
      ? undefined
      : normalizePushScoreThresholdOperator(patch.thresholdOperator);
    const nextHardGate = patch.hardGate;
    setGroupSettings(current => ({
      ...current,
      [groupId]: {
        ...(current[groupId] ?? defaultGroupTableSettings(group)),
        ...patch,
        ...(nextThresholdOperator === undefined
          ? {}
          : { thresholdOperator: nextThresholdOperator }),
        ...(nextMinimumScore === undefined ? {} : { minimumScore: nextMinimumScore }),
      },
    }));
    if (nextMinimumScore === undefined
      && nextThresholdOperator === undefined
      && nextHardGate === undefined) return;
    update(current => {
      const scoreFormula = current.scoreFormula;
      if (!scoreFormula || !scoreFormula.groups.some(item => item.groupId === groupId)) {
        return current;
      }
      const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
        scoreFormula,
        evaluatorBindings: current.evaluatorBindings,
      });
      const floorRule = decisionPolicy.floorRules.find(rule => (
        rule.scope === 'GROUP' && rule.targets.includes(groupId)
      ));
      return {
        ...current,
        decisionPolicy: upsertPushScoreFloorRule(
          decisionPolicy,
          'GROUP',
          groupId,
          nextMinimumScore ?? floorRule?.minimumScore ?? 0.75,
          nextThresholdOperator
            ?? normalizePushScoreThresholdOperator(floorRule?.operator),
          nextHardGate,
        ),
      };
    });
  };
  const updateScoreGroup = (
    groupId: string,
    patch: Partial<Pick<FormulaGroup, 'label' | 'weight' | 'aggregation'>>,
  ) => update(current => {
    if (!current.scoreFormula) return current;
    const nextWeight = patch.weight === undefined
      ? undefined
      : Math.min(100, Math.max(0, Math.round(patch.weight)));
    return {
      ...current,
      scoreFormula: {
        ...current.scoreFormula,
        groups: current.scoreFormula.groups.map(group => (
          group.groupId === groupId
            ? {
              ...group,
              ...patch,
              ...(nextWeight === undefined ? {} : { weight: nextWeight }),
            }
            : group
        )),
      },
    };
  });
  const updateScoreBandBoundaries = (
    scope: PushScoreBandScope,
    target: string,
    values: PushScoreBandBoundaryValues,
  ) => update(current => {
    if (!current.scoreFormula) return current;
    return {
      ...current,
      scoreFormula: upsertPushScoreBandOverride(
        current.scoreFormula,
        scope,
        target,
        values,
      ),
    };
  });
  const canAddScoreGroup = Boolean(
    !form.scoreFormula
      || form.scoreFormula.groups.length < PUSH_SCORE_GROUP_LIMIT,
  );
  const addScoreGroup = () => update(current => {
    const formula = current.scoreFormula;
    if (!formula) {
      const scoreFormula = defaultPushScoreFormula(
        current.evaluatorBindings,
        evaluatorParticipationDefaults,
      );
      return {
        ...current,
        scoreFormula,
        decisionPolicy: current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
          scoreFormula,
          evaluatorBindings: current.evaluatorBindings,
        }),
      };
    }
    if (formula.groups.length >= PUSH_SCORE_GROUP_LIMIT) return current;
    return {
      ...current,
      scoreFormula: appendPushScoreFormulaGroup(formula),
    };
  });
  const deleteScoreGroup = (group: FormulaGroup) => {
    if (formulaGroups.length <= 1) return;
    void confirmAction({
      title: 'Удалить группу?',
      message: `Удалить группу «${group.label}»? Проверки из неё будут перемещены в другую группу.`,
      confirmLabel: 'Удалить',
      cancelLabel: 'Отмена',
      tone: 'danger',
    }).then(confirmed => {
      if (!confirmed) return;
      update(current => {
        const formula = current.scoreFormula;
        if (!formula || formula.groups.length <= 1) return current;
        const target = formula.groups.find(candidate => candidate.groupId !== group.groupId);
        if (!target) return current;
        return {
          ...current,
          scoreFormula: reconcilePushScoreFormulaPreservingWeights({
            ...formula,
            groups: formula.groups.filter(candidate => candidate.groupId !== group.groupId),
            evaluatorWeights: formula.evaluatorWeights.map(weight => (
              weight.groupId === group.groupId
                ? { ...weight, groupId: target.groupId }
                : weight
            )),
          }, current.evaluatorBindings),
        };
      });
    });
  };
  const evaluatorDetailsReferenceBindingContent = (() => {
    const evaluator = evaluatorItems.find(item => (
      item.evaluatorCode === evaluatorDetailsCode
    ));
    const binding = form.evaluatorBindings.find(item => (
      item.evaluatorCode === evaluatorDetailsCode
    ));
    const referenceTypes = evaluator?.requiredReferenceTypes ?? [];
    if (!binding || referenceTypes.length === 0) return null;

    return (
      <section
        className={styles.evaluatorReferencePanel}
        aria-label="Версии справочников проверки"
      >
        <div className={styles.evaluatorReferencePanelHeading}>
          <h4>Версии справочников</h4>
          <p>
            Связь сохраняется внутри выбранной проверки и фиксирует конкретную
            опубликованную версию справочника.
          </p>
        </div>
        <div className={styles.evaluatorReferencePanelRows}>
          {referenceTypes.map(type => {
            const versions = referenceVersions.get(type) ?? [];
            const options: InlineEditableSelectOption[] = [
              { value: '', label: 'Выберите версию' },
              ...versions.map(version => ({
                value: version.id,
                label: `v${version.version} · ${version.id.slice(0, 8)}`,
              })),
            ];
            const value = binding.referenceBindings?.[type] ?? '';
            const selectedVersion = versions.find(version => version.id === value);
            return (
              <div key={type} className={styles.evaluatorReferencePanelRow}>
                <span title={type}>{type}</span>
                <InlineEditableSelect
                  value={value}
                  options={options}
                  ariaLabel={`${evaluator?.label}: ${type}`}
                  className={styles.evaluatorReferencePanelSelect}
                  isPill
                  onChange={option => setReferenceVersion(
                    evaluatorDetailsCode,
                    type,
                    option.value,
                  )}
                  renderValue={currentValue => {
                    const currentVersion = versions.find(version => (
                      version.id === currentValue
                    ));
                    const label = currentVersion
                      ? String(currentVersion.version)
                      : currentValue ? 'Сохранённая версия' : 'Выберите версию';
                    return (
                      <TableStatusBadge
                        tone={currentValue ? 'info' : 'neutral'}
                        title={currentVersion?.id}
                      >
                        {label}
                      </TableStatusBadge>
                    );
                  }}
                />
                {selectedVersion && (
                  <code
                    className={styles.evaluatorReferencePanelId}
                    title={selectedVersion.id}
                  >
                    {selectedVersion.id.slice(0, 8)}
                  </code>
                )}
              </div>
            );
          })}
        </div>
      </section>
    );
  })();
  const columns: ColumnDef<PushEvaluatorSummaryV1>[] = [
    {
      key: 'releasePolicy', label: 'Политика качества',
      headerTooltip: 'Политика качества, применяемая к результату этой проверки.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.releasePolicy}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.releasePolicy,
      sortable: true, visible: true, order: 11,
      sortValue: evaluator => form.evaluatorBindings.find(item => (
        item.evaluatorCode === evaluator.evaluatorCode
      ))?.releasePolicyVersionId ?? null,
      render: evaluator => {
        const binding = form.evaluatorBindings.find(item => item.evaluatorCode === evaluator.evaluatorCode);
        return binding ? <PushProfileReleasePolicySelect projectId={projectId} evaluatorCode={evaluator.evaluatorCode}
          label={evaluator.label} value={binding.releasePolicyVersionId}
          disabled={!isEvaluatorActive(evaluator.evaluatorCode)}
          compact
          onChange={releasePolicyVersionId => update(current => ({ ...current,
            evaluatorBindings: current.evaluatorBindings.map(item => item.evaluatorCode === evaluator.evaluatorCode
              ? { ...item, releasePolicyVersionId } : item),
          }))} /> : <PushText size={300}>—</PushText>;
      },
    },
    {
      key: 'checkbox', label: 'Выбор', width: CHECKBOX_COLUMN_WIDTH,
      sortable: false, visible: true, order: 0, align: 'center',
    },
    {
      key: 'label', label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
      headerTooltip: 'Название проверки из каталога.',
      width: PROFILE_EVALUATOR_NAME_COLUMN_WIDTH,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.description,
      sortable: true, visible: true, order: 1,
      sortValue: evaluator => evaluator.label,
      render: evaluator => (
        <button
          type="button"
          className={styles.profileNameLink}
          title={evaluator.label}
          onClick={() => openEvaluatorDetails(evaluator)}
        >
          {evaluator.label}
        </button>
      ),
    },
    {
      key: 'description', label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription,
      headerTooltip: 'Описание того, что проверяет evaluator.',
      width: PROFILE_EVALUATOR_DESCRIPTION_COLUMN_WIDTH,
      stretch: true,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.description,
      sortable: true, visible: true, order: 2,
      sortValue: evaluator => evaluator.description,
      render: evaluator => <PushText size={300}>{evaluator.description}</PushText>,
    },
    {
      key: 'status', label: 'Статус',
      headerTooltip: 'Активность проверки. Неактивную проверку нельзя включить в расчёт.',
      ...TABLE_STATUS_COLUMN_PRESET,
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.status}px`,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.status,
      sortable: true, visible: true, order: 5,
      sortValue: evaluator => Number(isEvaluatorActive(evaluator.evaluatorCode)),
      render: evaluator => {
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        return (
          <button
            type="button"
            className={styles.tableStatusToggle}
            aria-label={`Статус проверки «${evaluator.label}»: ${isActive ? 'активна' : 'неактивна'}`}
            aria-pressed={isActive}
            title={isActive ? 'Выключить проверку' : 'Включить проверку'}
            onClick={event => {
              event.stopPropagation();
              toggleEvaluatorStatus(evaluator.evaluatorCode);
            }}
          >
            <TableStatusBadge tone={isActive ? 'success' : 'danger'}>
              {isActive ? 'Активна' : 'Неактивна'}
            </TableStatusBadge>
          </button>
        );
      },
    },
    {
      key: 'participation',
      label: 'В расчёте',
      headerTooltip: 'Учитывать результат проверки в расчёте и решениях. Это не влияет на статус и запуск проверки; вес сохраняется.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.participation}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.participation,
      sortable: true,
      visible: true,
      order: 6,
      sortValue: evaluator => Number(
        evaluatorScoreMembers.get(evaluator.evaluatorCode)
          ?.participatesInCalculation ?? false
      ),
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const participatesInCalculation = member?.participatesInCalculation ?? false;
        return (
          <button
            type="button"
            className={styles.tableStatusToggle}
            aria-label={`В расчёте проверки «${evaluator.label}»: ${participatesInCalculation ? 'участвует' : 'не участвует'}`}
            aria-pressed={participatesInCalculation}
            disabled={!member}
            title={!member
              ? 'Сначала выберите проверку, чтобы включить её в расчёт.'
              : participatesInCalculation
                ? 'Исключить проверку из расчёта'
                : 'Включить проверку в расчёт'}
            onClick={event => {
              event.stopPropagation();
              if (member) {
                updateEvaluatorParticipation(
                  evaluator.evaluatorCode,
                  !participatesInCalculation,
                );
              }
            }}
          >
            <TableStatusBadge tone={participatesInCalculation ? 'success' : 'danger'}>
              {participatesInCalculation ? 'Участвует' : 'Не участвует'}
            </TableStatusBadge>
          </button>
        );
      },
    },
    {
      key: 'weight',
      label: 'Вес',
      headerTooltip: 'Для проверки в группе — процент веса этой группы; для самостоятельной проверки — процент итоговой оценки напрямую.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.weight}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.weight,
      sortable: true,
      visible: true,
      order: 7,
      align: 'left',
      sortValue: evaluator => evaluatorScoreMembers.get(evaluator.evaluatorCode)?.weight ?? null,
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        if (!member) return <PushText size={300}>—</PushText>;
        return (
          <PushScoreWeightCell
            value={member.weight}
            ariaLabel={`Вклад проверки «${evaluator.label}»`}
            disabled={!isEvaluatorActive(evaluator.evaluatorCode)}
            title={!isEvaluatorActive(evaluator.evaluatorCode)
              ? 'Включите проверку, чтобы настроить вес.'
              : undefined}
            onChange={weight => updateEvaluatorWeight(evaluator.evaluatorCode, weight)}
          />
        );
      },
    },
    {
      key: 'familyCode', label: 'Группа проверок',
      headerTooltip: 'Группа оценки из таблицы «Группы проверок».',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.familyCode}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.familyCode,
      sortable: true, visible: true, order: 4,
      sortValue: evaluator => scoreGroupLabelForEvaluator(evaluator),
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        if (!member && (!isActive || formulaGroups.length === 0)) {
          return <PushText size={300}>Вне формулы</PushText>;
        }
        return (
          <InlineEditableSelect
            value={member?.groupId ?? ''}
            options={[
              { value: '', label: 'Самостоятельная проверка' },
              ...formulaGroups.map(group => ({
                value: group.groupId,
                label: group.label,
              })),
            ]}
            ariaLabel={`Группа проверки «${evaluator.label}»`}
            className={styles.evaluatorTableSelect}
            isPill
            disabled={!isActive}
            onChange={option => member
              ? updateEvaluatorGroup(evaluator.evaluatorCode, option.value || null)
              : option.value
                ? addEvaluatorToScoreGroup(evaluator.evaluatorCode, option.value)
                : undefined}
            renderValue={currentValue => (
              <TableStatusBadge tone="neutral">
                {(scoreGroupLabels.get(currentValue) ?? currentValue)
                  || (member ? 'Самостоятельная проверка' : 'Вне формулы')}
              </TableStatusBadge>
            )}
          />
        );
      },
    },
    {
      key: 'aggregation', label: 'Агрегация',
      headerTooltip: 'Как объединяются оценки этой проверки по строкам аудита: максимум, среднее, минимум, P50, P95 или P99.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation,
      sortable: true, visible: true, order: 8,
      sortValue: evaluator => EVALUATOR_AGGREGATION_LABELS[
        evaluatorScoreMembers.get(evaluator.evaluatorCode)?.aggregation ?? 'AVERAGE'
      ],
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const value = member?.aggregation ?? 'AVERAGE';
        return (
          <InlineEditableSelect
            value={value}
            options={AGGREGATION_OPTIONS}
            isPill
            tableCellControl
            className={styles.evaluatorTableSelect}
            ariaLabel={`Агрегация проверки «${evaluator.label}»`}
            title={!member
              ? 'Добавьте проверку в расчёт, чтобы настроить агрегацию.'
              : !isEvaluatorActive(evaluator.evaluatorCode)
                ? 'Включите проверку, чтобы настроить агрегацию.'
                : undefined}
            disabled={!member || !isEvaluatorActive(evaluator.evaluatorCode)}
            onChange={option => updateEvaluatorAggregation(
              evaluator.evaluatorCode,
              option.value as FormulaMember['aggregation'],
            )}
            renderValue={currentValue => (
              <TableStatusBadge tone="neutral">
                {EVALUATOR_AGGREGATION_LABELS[
                  currentValue as FormulaMember['aggregation']
                ] ?? currentValue}
              </TableStatusBadge>
            )}
          />
        );
      },
    },
    {
      key: 'boundaries', label: 'Границы',
      headerTooltip: 'Локальные нижние границы красного, жёлтого и зелёного диапазонов. Они переопределяют глобальные диапазоны качества только для этой проверки.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.boundaries}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.boundaries,
      sortable: true, visible: true, order: 9,
      sortValue: evaluator => {
        const boundaries = form.scoreFormula
          ? pushScoreBandValuesFor(form.scoreFormula, 'EVALUATOR', evaluator.evaluatorCode)
          : DEFAULT_PUSH_SCORE_BAND_BOUNDARIES;
        return `${boundaries.redLowerInclusive}:${boundaries.yellowLowerInclusive}:${boundaries.greenLowerInclusive}`;
      },
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        const boundaries = form.scoreFormula
          ? pushScoreBandValuesFor(form.scoreFormula, 'EVALUATOR', evaluator.evaluatorCode)
          : DEFAULT_PUSH_SCORE_BAND_BOUNDARIES;
        return (
          <PushScoreBoundariesCell
            values={boundaries}
            disabled={!member || !isActive}
            label={`Границы проверки «${evaluator.label}»`}
            title={!member
              ? 'Сначала выберите проверку, чтобы настроить границы качества.'
              : !isActive
                ? 'Включите проверку, чтобы настроить границы качества.'
                : 'Красная, жёлтая и зелёная границы качества. Значения — нижние границы диапазонов.'}
            onChange={values => updateScoreBandBoundaries('EVALUATOR', evaluator.evaluatorCode, values)}
          />
        );
      },
    },
    {
      key: 'hardGate', label: 'Блокирующая',
      headerTooltip: 'Переключатель блокировки, условие и значение от 0,00 до 1,00, с которыми сравнивается оценка проверки.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate,
       sortable: true, visible: true, order: 10,
      sortValue: evaluator => Number(evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false),
      render: evaluator => {
        const hardGate = evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false;
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        return (
          <PushScoreBlockingCell
            hardGate={hardGate}
            operator={evaluatorMinimumScoreOperators.get(evaluator.evaluatorCode)
              ?? DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR}
            minimumScore={evaluatorMinimumScores.get(evaluator.evaluatorCode) ?? 0.75}
            disabled={!member || !isActive}
            hardGateAriaLabel={`${evaluator.label}: блокировка ${hardGate ? 'включена' : 'выключена'}`}
            operatorAriaLabel={`Условие порога проверки «${evaluator.label}»`}
            thresholdAriaLabel={`Порог проверки «${evaluator.label}»`}
            title={!member
              ? 'Сначала выберите проверку, чтобы настроить блокировку и порог.'
              : !isActive
                ? 'Включите проверку, чтобы настроить блокировку и порог.'
                : undefined}
            onHardGateChange={checked => updateEvaluatorHardGate(
              evaluator.evaluatorCode,
              checked,
            )}
            onOperatorChange={operator => updateEvaluatorThresholdOperator(
              evaluator.evaluatorCode,
              operator,
            )}
            onMinimumScoreChange={minimumScore => updateEvaluatorMinimumScore(
              evaluator.evaluatorCode,
              minimumScore,
            )}
          />
        );
      },
    },
    {
      key: 'version', label: 'Версия',
      headerTooltip: 'Выбранная версия проверки, используемая профилем.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.version}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.version,
      sortable: true, visible: true, order: 3,
      sortValue: evaluator => evaluator.versionRef.policyVersion,
      render: evaluator => !evaluator.versionRef.evaluatorVersionId ? (
        <PushText size={300}>Входит в профиль автоматически</PushText>
      ) : selected.has(evaluator.evaluatorCode) ? (
        <DraftEvaluatorVersionSelect
          projectId={projectId}
          evaluator={evaluator}
          value={selected.get(evaluator.evaluatorCode) ?? ''}
          disabled={!isEvaluatorActive(evaluator.evaluatorCode)}
          onChange={value => setVersion(evaluator.evaluatorCode, value)}
        />
      ) : <PushText size={300}>—</PushText>,
    },
  ];

  useEffect(() => {
    try {
      window.localStorage.setItem(
        PROFILE_EVALUATORS_GROUPING_STORAGE_KEY,
        groupingMode,
      );
    } catch {
      // Storage can be unavailable in restricted browser contexts.
    }
  }, [groupingMode]);

  const handleSort = (field: string) => {
    if (!columns.some(column => column.key === field && column.sortable)) return;
    setSortStates(current => [{
      field,
      desc: current[0]?.field === field ? !current[0].desc : false,
    }]);
  };

  const clearAllEvaluatorFilters = () => {
    setEvaluatorSelectionFilter('ALL');
    setEvaluatorGroupFilter(null);
    setEvaluatorReferenceFilter(null);
  };

  const handleFilterVisibilityChange = (key: string, visible: boolean) => {
    if (!isEvaluatorFilterKey(key)) return;
    setFilterVisibility(current => ({ ...current, [key]: visible }));
    if (!visible) {
      if (key === 'selection') setEvaluatorSelectionFilter('ALL');
      if (key === 'group') setEvaluatorGroupFilter(null);
      if (key === 'references') setEvaluatorReferenceFilter(null);
    }
  };

  const activeFilterCount = Number(evaluatorSelectionFilter !== 'ALL')
    + Number(evaluatorGroupFilter !== null)
    + Number(evaluatorReferenceFilter !== null);

  const handleGroupCountClick = (groupId: string) => {
    setEvaluatorGroupFilter(current => current === groupId ? null : groupId);
    setFilterVisibility(current => current.group
      ? current
      : { ...current, group: true });
  };

  const handleGroupingModeChange = (nextMode: EvaluatorGroupingMode) => {
    setGroupingMode(nextMode);
  };

  return (
    <section
      id="profile-draft-section-evaluators"
      className={`${styles.panel} table-section-shell`}
      data-table-section="true"
      aria-labelledby="profile-evaluator-migration-title"
    >
      {formulaValidationMessages.length > 0 && (
        <PushFeedbackBanner
          intent="warning"
          title="Исправьте расчёт оценки"
          data-formula-validation-banner="true"
        >
          <PushFeedbackBody>
            {formulaValidationMessages.join(' ')}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      <PushScoreCalculationSettings form={form} update={update} />
      <div
        className={styles.groupTableSection}
        data-profile-group-table="true"
        aria-labelledby="profile-group-metrics-title"
      >
        {form.scoreFormula && (
          <PushScoreWeightRepairNotice formula={form.scoreFormula} update={update} />
        )}
        <div
          className={`${styles.groupTableSectionHeading} table-section-heading`}
          data-table-section-heading="true"
        >
          <h4
            id="profile-group-metrics-title"
            data-table-section-title="true"
          >
            <Tooltip
              inline
              content="Настройте состав групп, их вес и минимальный показатель перед выбором отдельных проверок."
            >
              <span
                className={styles.groupTableSectionTitle}
                tabIndex={0}
              >
                Группы проверок
              </span>
            </Tooltip>
          </h4>
          <div className={styles.tableHeadingActions}>
            <Button
              appearance="subtle"
              disabled={!canEqualizeWeights}
              title="Распределить веса поровну только между участниками расчёта; веса исключённых сохранить"
              onClick={equalizeWeights}
            >
              Распределить веса поровну
            </Button>
            <Button
              appearance="subtle"
              icon={<Plus size={16} aria-hidden="true" />}
              disabled={!canAddScoreGroup}
              title={canAddScoreGroup
                ? 'Добавить группу в формулу оценки'
                : `Достигнут лимит: ${PUSH_SCORE_GROUP_LIMIT} групп`}
              onClick={addScoreGroup}
            >
              Добавить группу
            </Button>
          </div>
        </div>
        {form.scoreFormula && (
          <PushScoreWeightSummary formula={form.scoreFormula} />
        )}
        <PushProfileGroupsTable
          formula={form.scoreFormula ?? defaultPushScoreFormula(form.evaluatorBindings)}
          groups={formulaGroups}
          settings={groupSettings}
          evaluatorCountsByGroup={evaluatorCountsByGroup}
          onSettingsChange={updateGroupTableSettings}
          onGroupChange={updateScoreGroup}
          onBoundariesChange={(groupId, values) => updateScoreBandBoundaries('GROUP', groupId, values)}
          onGroupCountClick={handleGroupCountClick}
          onDeleteGroup={deleteScoreGroup}
        />
      </div>
      <div
        className="table-section-heading"
        data-table-section-heading="true"
      >
        <h3
          id="profile-evaluator-migration-title"
          data-table-section-title="true"
          title={EVALUATOR_TABLE_DESCRIPTION}
        >
          Проверки
        </h3>
      </div>
      {validationMessages.length > 0 && (
        <PushFeedbackBanner intent="warning" title="Выберите проверки">
          <PushFeedbackBody>
            {validationMessages.join(' ')}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {evaluators.isLoading ? (
        <PushSpinner size="tiny" label="Загружаем проверки…" />
      ) : evaluators.isError ? (
        <PushFeedbackBanner intent="error" title="Не удалось загрузить проверки">
          <PushFeedbackBody>
            {pushProfileErrorMessage(evaluators.error)} Повторите загрузку страницы.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      ) : (
          <PushDataTable
            ariaLabel="Проверки профиля"
            tableId="push-profile-draft-evaluators"
            className={`${styles.profileConfigurationTable} ${styles.evaluatorTable}`}
            data={visibleEvaluators}
            defaultColumns={columns}
            configurable
            columnSettingsIconOnly
            columnOrderRevision={12}
            contained
            footerPlacement="inside"
            temporarilyHiddenColumnKeys={groupingMode === 'family'
              ? ['familyCode']
              : undefined}
            pagination={{
              initialPageSize: 10,
              pageSizeOptions: [10, 20, 50, 100],
              storageKey: 'push-profile-draft-evaluators-page-size-v1',
              variant: 'compact',
              placement: 'footer',
              showSelectionSummary: true,
            }}
            getItemId={evaluator => evaluator.evaluatorCode}
            selectOnRowClick={false}
            selectedIds={tableSelectedIds}
            onSelectIds={setTableSelectedIds}
            onSort={handleSort}
            sortState={sortState}
            sortStates={sortStates}
            grouping={{
              enabled: groupingMode !== 'none',
              getGroupKey: evaluator => groupingMode === 'family'
                ? evaluatorScoreMembers.get(evaluator.evaluatorCode)?.groupId
                  ?? (evaluatorScoreMembers.has(evaluator.evaluatorCode)
                    ? 'STANDALONE_FORMULA'
                    : 'OUTSIDE_FORMULA')
                : tableSelectedIds.has(evaluator.evaluatorCode)
                  ? 'SELECTED'
                  : 'NOT_SELECTED',
              getGroupSortValue: (groupKey, groupItems, field) => {
                if (groupingMode === 'selection' && field === 'label') {
                  return groupKey === 'SELECTED' ? 0 : 1;
                }
                if (groupingMode === 'family' && field === 'label') {
                  return scoreGroupLabels.get(groupKey)
                    ?? (groupKey === 'STANDALONE_FORMULA'
                      ? 'Самостоятельные проверки'
                      : groupKey === 'OUTSIDE_FORMULA'
                        ? 'Вне формулы'
                        : groupKey);
                }
                const firstItem = groupItems[0];
                if (!firstItem) return null;
                const column = columns.find(item => item.key === field);
                const value = column?.sortValue?.(firstItem);
                return value == null
                  || typeof value === 'string'
                  || typeof value === 'number'
                  ? value
                  : undefined;
              },
              renderGroupHeader: (groupKey, groupItems) => {
                const groupLabel = groupingMode === 'family'
                  ? `Группа · ${scoreGroupLabels.get(groupKey)
                    ?? (groupKey === 'STANDALONE_FORMULA'
                      ? 'Самостоятельные проверки'
                      : groupKey === 'OUTSIDE_FORMULA'
                        ? 'Вне формулы'
                        : groupKey)}`
                  : groupKey === 'SELECTED'
                    ? 'Выбранные проверки'
                    : 'Невыбранные проверки';
                return (
                  <span className={styles.evaluatorGroupHeader}>
                    <span>{groupLabel}</span>
                    <strong
                      aria-label={`Проверок: ${groupItems.length}`}
                      title={`Проверок: ${groupItems.length}`}
                    >
                      {groupItems.length}
                    </strong>
                  </span>
                );
              },
            }}
            emptyMessage={evaluatorSearch || activeFilterCount > 0
              ? 'По этому запросу и фильтру ничего не найдено. Измените условия поиска.'
              : 'В библиотеке нет активных проверок. Сначала добавьте или активируйте проверку.'}
            toolbar={{
              className: styles.evaluatorToolbar,
              layout: 'table',
              left: (
                <SearchInput
                  aria-label="Поиск проверок по названию, описанию или коду"
                  value={evaluatorSearch}
                  onChange={setEvaluatorSearch}
                  placeholder="Название, описание или код…"
                />
              ),
              filtering: (
                <>
                  <TableFilterVisibilityControl
                    tooltip={activeFilterCount > 0
                      ? `Фильтры проверок: ${activeFilterCount}`
                      : 'Фильтры проверок'}
                    activeCount={activeFilterCount}
                    onClearFilters={clearAllEvaluatorFilters}
                    popoverLabel="Отображаемые фильтры"
                    options={[
                      {
                        key: 'selection',
                        label: 'Выбор',
                        visible: filterVisibility.selection,
                      },
                      {
                        key: 'group',
                        label: 'Группа',
                        visible: filterVisibility.group,
                      },
                      {
                        key: 'references',
                        label: 'Справочники',
                        visible: filterVisibility.references,
                      },
                    ]}
                    onChange={handleFilterVisibilityChange}
                  />
                  {filterVisibility.selection && (
                    <TableOptionFilterControl
                      label="Выбор"
                      value={evaluatorSelectionFilter === 'ALL'
                        ? null
                        : evaluatorSelectionFilter}
                      options={evaluatorSelectionFilterOptions}
                      onChange={value => setEvaluatorSelectionFilter(
                        (value ?? 'ALL') as 'ALL' | 'SELECTED' | 'NOT_SELECTED',
                      )}
                      ariaLabel="Фильтр по выбору"
                      popoverLabel="Выбор состояния"
                      allOptionsLabel="Все состояния"
                    />
                  )}
                  {filterVisibility.group && (
                    <TableOptionFilterControl
                      label="Группа"
                      value={evaluatorGroupFilter}
                      options={evaluatorGroupFilterOptions}
                      onChange={setEvaluatorGroupFilter}
                      ariaLabel="Фильтр по группе проверок"
                      popoverLabel="Выбор группы проверки"
                      allOptionsLabel="Все группы"
                    />
                  )}
                  {filterVisibility.references && (
                    <TableOptionFilterControl
                      label="Справочники"
                      value={evaluatorReferenceFilter}
                      options={evaluatorReferenceFilterOptions}
                      onChange={value => setEvaluatorReferenceFilter(
                        (value ?? null) as EvaluatorReferenceFilter | null,
                      )}
                      ariaLabel="Фильтр по справочникам"
                      popoverLabel="Выбор справочников"
                      allOptionsLabel="Все варианты"
                    />
                  )}
                </>
              ),
              grouping: [
                {
                  enabled: groupingMode === 'family',
                  onChange: enabled => handleGroupingModeChange(
                    enabled ? 'family' : 'none',
                  ),
                  iconOnly: true,
                  icon: 'tree',
                  label: 'Группировка по группе',
                  enableTooltip: 'Включить группировку по группе',
                  disableTooltip: 'Отключить группировку по группе',
                },
                {
                  enabled: groupingMode === 'selection',
                  onChange: enabled => handleGroupingModeChange(
                    enabled ? 'selection' : 'none',
                  ),
                  iconOnly: true,
                  icon: 'rows',
                  label: 'Группировка по выбору',
                  enableTooltip: 'Включить группировку по состоянию выбора',
                  disableTooltip: 'Отключить группировку по состоянию выбора',
                },
              ],
            }}
          />
      )}
      <PushEvaluatorDetailsDrawer
        open={Boolean(evaluatorDetailsCode)}
        projectId={projectId}
        evaluator={evaluatorDetailsEvaluator}
        evaluatorCode={evaluatorDetailsCode}
        evaluatorVersionId={evaluatorDetailsVersionId}
        canManageGlobalCatalog={canManageGlobalCatalog}
        loading={evaluators.isLoading}
        restoreFocusTarget={restoreEvaluatorDetailsFocus}
        onClose={closeEvaluatorDetails}
        onOpenPage={href => { void openEvaluatorPage(href); }}
        onEvaluatorChanged={refreshEvaluatorDetails}
        onDirtyChange={setEvaluatorDetailsDirty}
        profileBindingContent={evaluatorDetailsReferenceBindingContent}
      />
    </section>
  );
};

const ProfileFormulaPanel = ({
  projectId,
  form,
  update,
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
}) => (
  <section className={styles.panel} aria-labelledby="profile-formula-title">
    <div className={styles.panelHeading}>
      <div><h3 id="profile-formula-title">Расчёт оценки</h3></div>
      <p>Настройте вклад проверок в итоговую оценку и проверьте результат на примере.</p>
    </div>
    <PushDecisionPolicyBuilder projectId={projectId} form={form} update={update} />
  </section>
);

const ProfileNotice = ({
  tone,
  title,
  icon,
  children,
}: {
  tone: 'informative' | 'warning';
  title?: string;
  icon?: React.ReactNode;
  children: React.ReactNode;
}) => (
  <div
    className={styles.profileNotice}
    data-profile-notice={tone}
    role={tone === 'warning' ? 'alert' : 'note'}
  >
    {icon && <span className={styles.profileNoticeIcon}>{icon}</span>}
    <div className={styles.profileNoticeContent}>
      {title && <strong>{title}</strong>}
      {children}
    </div>
  </div>
);

const DraftValidationPanel = ({ draft, localErrors, formDirty }: {
  draft: PushProfileDraft;
  localErrors: string[];
  formDirty: boolean;
}) => (
  <section
    id="profile-draft-section-publication"
    className={styles.draftSummarySection}
    aria-labelledby="profile-validation-title"
  >
    <div className={styles.panelHeading}>
      <div><h3 id="profile-validation-title">Проверка и публикация</h3></div>
      <p>Перед публикацией изменения сохранятся, а профиль будет проверен ещё раз.</p>
    </div>
    <div className={styles.validationStatus}>
      <PushStatusBadge tone={statusTone(draft.validationState)}>
        {statusLabel(draft.validationState)}
      </PushStatusBadge>
      <span>Редакция черновика: {draft.revision}</span>
    </div>
    {localErrors.length > 0 && (
      <ProfileNotice tone="warning" title="Исправьте обязательные настройки">
        <ul>{localErrors.map((error) => <li key={error}>{error}</li>)}</ul>
      </ProfileNotice>
    )}
    {draft.validationIssues.length > 0 && (
      <div className={styles.validationIssues}>
        {draft.validationIssues.map((issue, index) => (
          <article key={`${issue.code}-${issue.fieldPath}-${index}`} data-severity={issue.severity}>
            <strong>{issue.message}</strong>
            <span>{validationFieldLabel(issue.fieldPath)}</span>
            <p>{issue.correction}</p>
          </article>
        ))}
      </div>
    )}
      <PushProfileReleaseControlPanel draft={draft} dirty={formDirty} />
      <ProfileNotice
        tone="informative"
        icon={<Lock aria-hidden="true" />}
      >
        <p>
          После публикации эта версия станет неизменяемой.
          Для новых правок потребуется создать следующий черновик.
        </p>
    </ProfileNotice>
  </section>
);

const ProfileDraftSummary = ({
  projectId,
  draft,
  form,
  update,
  evaluatorParticipationDefaults,
  formDirty,
  localErrors,
  busy,
  canPublish,
}: {
  projectId: string;
  draft: PushProfileDraft;
  form: PushProfileForm;
  update: FormUpdater;
  evaluatorParticipationDefaults: Readonly<Record<string, boolean>>;
  formDirty: boolean;
  localErrors: string[];
  busy: string | null;
  canPublish: boolean;
}) => {
  const groupCount = form.scoreFormula?.groups.length ?? 0;
  const groupWeight = form.scoreFormula?.groups.reduce(
    (sum, group) => sum + group.weight,
    0,
  ) ?? 0;
  const minimumCoverage = form.scoreFormula
    ? `${(form.scoreFormula.minimumCoverage * 100).toLocaleString('ru-RU')}%`
    : 'Не настроено';
  const readinessState = localErrors.length > 0 ? 'INVALID' : draft.validationState;

  return (
    <>
      <section
        className={styles.draftSummarySection}
        aria-labelledby="profile-draft-summary-title"
      >
        <div className={styles.draftSummaryHeading}>
          <h2 id="profile-draft-summary-title">Сводка профиля</h2>
          <PushStatusBadge tone={statusTone(readinessState)}>
            {statusLabel(readinessState)}
          </PushStatusBadge>
        </div>
        <p
          className={styles.draftSaveState}
          data-dirty={formDirty || undefined}
          role="status"
          aria-live="polite"
        >
          {formDirty ? 'Изменения не сохранены' : 'Черновик сохранён'}
        </p>
        <dl className={styles.draftSummaryFacts}>
          <div><dt>Редакция</dt><dd>{draft.revision}</dd></div>
          <div><dt>Проверок</dt><dd>{form.evaluatorBindings.length}</dd></div>
          <div><dt>Групп</dt><dd>{groupCount}</dd></div>
          <div><dt>Сумма весов групп</dt><dd>{groupCount > 0 ? `${groupWeight}%` : '—'}</dd></div>
          <div><dt>Минимальное покрытие</dt><dd>{minimumCoverage}</dd></div>
          <div>
            <dt>Политика решения</dt>
            <dd>{form.decisionPolicy ? 'Настроена' : 'Не настроена'}</dd>
          </div>
          <div>
            <dt>Обязательные системные ограничения</dt>
            <dd>{form.decisionPolicy?.platformHardGatePolicyVersion ?? '—'}</dd>
          </div>
        </dl>
      </section>

      <div className={styles.draftSummaryFormula}>
        <ScoreFormulaBuilder
          projectId={projectId}
          form={form}
          update={update}
          evaluatorParticipationDefaults={evaluatorParticipationDefaults}
          sectionId="profile-draft-section-formula"
        />
      </div>

      {!canPublish && (
        <section
          className={`${styles.draftSummarySection} ${styles.draftSummaryActions}`}
          aria-labelledby="profile-draft-save-title"
        >
          <h3 id="profile-draft-save-title">Черновик</h3>
          <p className={styles.draftPermissionNote} role="note">
            У вас нет права на публикацию профиля. Черновик можно сохранить и проверить.
          </p>
        </section>
      )}

      <DraftValidationPanel draft={draft} localErrors={localErrors} formDirty={formDirty} />
    </>
  );
};

const PushProfileDraftView = ({
  projectId,
  draftId,
  resources,
  canEditProfile,
  canPublish,
  onSectionChange,
}: {
  projectId: string;
  draftId: string;
  resources: ReturnType<typeof usePushProfileDraftResources>;
  canEditProfile: boolean;
  canPublish: boolean;
  onSectionChange: (section: PushProfileDraftSection) => void;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<PushProfileDraft | null>(
    () => resources.draft.data?.resource ?? null,
  );
  const [etag, setEtag] = useState<string | null>(
    () => resources.draft.data?.etag ?? null,
  );
  const [form, setForm] = useState<PushProfileForm | null>(
    () => resources.draft.data?.resource.form
      ? normalizePushProfileFormForScoring(resources.draft.data.resource.form)
      : null,
  );
  const [evaluatorParticipationDefaults, setEvaluatorParticipationDefaults] = useState<
    Record<string, boolean>
  >({});
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<DraftNotice | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);
  const [navigationActionsTarget, setNavigationActionsTarget] = useState<HTMLElement | null>(null);
  const formDirty = useMemo(() => Boolean(
    form
    && draft
    && JSON.stringify(normalizePushProfileFormForScoring(form))
      !== JSON.stringify(normalizePushProfileFormForScoring(draft.form)),
  ), [draft, form]);
  const formDirtyRef = useRef(formDirty);
  const leaveConfirmationRef = useRef<Promise<boolean> | null>(null);
  formDirtyRef.current = formDirty;

  useNavigationBlocker(async (request) => {
    if (!formDirtyRef.current) return true;
    const target = new URL(request.target, window.location.origin);
    const current = new URL(
      `${request.fromPathname}${request.fromSearch}`,
      window.location.origin,
    );
    if (target.pathname === current.pathname && target.search === current.search) {
      return true;
    }

    if (!leaveConfirmationRef.current) {
      leaveConfirmationRef.current = confirmAction({
        title: 'Покинуть страницу без сохранения?',
        message: 'Несохранённые изменения в профиле будут потеряны.',
        confirmLabel: 'Покинуть страницу',
        cancelLabel: 'Остаться в редакторе',
        tone: 'warning',
      }).finally(() => {
        leaveConfirmationRef.current = null;
      });
    }
    return leaveConfirmationRef.current;
  });

  useEffect(() => {
    setNavigationActionsTarget(document.getElementById(PUSH_PROFILE_DRAFT_ACTIONS_ID));
  }, [draftId]);

  useEffect(() => {
    if (!resources.draft.data || formDirty) return;
    setDraft(resources.draft.data.resource);
    setForm(normalizePushProfileFormForScoring(resources.draft.data.resource.form));
    setEtag(resources.draft.data.etag);
    setEvaluatorParticipationDefaults({});
  }, [resources.draft.data, formDirty]);

  const alignDeepLinkedSection = useCallback((behavior: ScrollBehavior = 'auto') => {
    if (!window.location.hash) return;
    const panelId = window.location.hash.replace(/^#/, '');
    window.requestAnimationFrame(() => {
      scrollProfileDraftSection(panelId, behavior);
    });
  }, []);

  useEffect(() => {
    if (!draft?.id) return;
    alignDeepLinkedSection('smooth');

    const evaluatorPanel = document.getElementById('profile-draft-section-evaluators');
    if (!evaluatorPanel || typeof ResizeObserver === 'undefined') return undefined;

    let settleTimer: number | undefined;
    const observer = new ResizeObserver(() => {
      window.clearTimeout(settleTimer);
      settleTimer = window.setTimeout(() => alignDeepLinkedSection(), 120);
    });
    observer.observe(evaluatorPanel);

    const stopTimer = window.setTimeout(() => {
      observer.disconnect();
      alignDeepLinkedSection();
    }, 5_000);

    return () => {
      observer.disconnect();
      window.clearTimeout(settleTimer);
      window.clearTimeout(stopTimer);
    };
  }, [alignDeepLinkedSection, draft?.id]);

  useEffect(() => {
    if (!draft?.id) return undefined;
    const workspace = document.querySelector<HTMLElement>('[data-push-profile-v1-ui]');
    if (!workspace) return undefined;
    const rail = workspace.querySelector<HTMLElement>('aside[aria-label="Сводка профиля"]');
    let frame: number | null = null;

    const scheduleMainSectionUpdate = () => {
      if (frame !== null) return;
      frame = window.requestAnimationFrame(() => {
        frame = null;
        const railIsIndependent = Boolean(
          rail
          && (
            window.getComputedStyle(rail).position === 'sticky'
            || rail.scrollHeight > rail.clientHeight + 1
          ),
        );
        const sections = railIsIndependent
          ? PUSH_PROFILE_DRAFT_SECTIONS.filter(section => section.id !== 'publication')
          : PUSH_PROFILE_DRAFT_SECTIONS;
        const activationLine = workspace.getBoundingClientRect().top + 24;
        let activeSection = sections[0];
        sections.forEach((section) => {
          const panel = document.getElementById(section.panelId);
          if (panel && panel.getBoundingClientRect().top <= activationLine) {
            activeSection = section;
          }
        });
        if (
          workspace.scrollHeight > workspace.clientHeight
          && workspace.scrollTop + workspace.clientHeight >= workspace.scrollHeight - 8
        ) {
          activeSection = sections[sections.length - 1];
        }
        onSectionChange(activeSection.id);
      });
    };
    const handleRailScroll = () => onSectionChange('publication');

    workspace.addEventListener('scroll', scheduleMainSectionUpdate, { passive: true });
    rail?.addEventListener('scroll', handleRailScroll, { passive: true });
    return () => {
      workspace.removeEventListener('scroll', scheduleMainSectionUpdate);
      rail?.removeEventListener('scroll', handleRailScroll);
      if (frame !== null) window.cancelAnimationFrame(frame);
    };
  }, [draft?.id, onSectionChange]);

  const update: FormUpdater = (updater) => {
    setForm((current) => {
      if (!current) return current;
      const next = normalizePushProfileFormForScoring(updater(current));
      formDirtyRef.current = !draft
        || JSON.stringify(next)
          !== JSON.stringify(normalizePushProfileFormForScoring(draft.form));
      return next;
    });
    setNotice(null);
  };

  const applyDraftEnvelope = (
    envelope: PushProfileEnvelope<PushProfileDraft>,
  ) => {
    setDraft(envelope.resource);
    setForm(normalizePushProfileFormForScoring(envelope.resource.form));
    setEtag(envelope.etag);
    setEvaluatorParticipationDefaults({});
    formDirtyRef.current = false;
    queryClient.setQueryData(pushProfileKeys.draft(projectId, draftId), envelope);
  };

  const showMutationError = (caught: unknown) => {
    const problem = mutationError(caught);
    setError(problem.message);
    setConflict(problem.conflict);
  };

  const saveFormInternal = async (currentEtag: string): Promise<string> => {
    if (!form || !draft || !formDirty) return currentEtag;
    const errors = pushProfileFormErrors(form);
    if (errors.length > 0) throw new Error(errors[0]);
    const envelope = await updatePushProfileDraft(
      projectId,
      draft.id,
      currentEtag,
      form,
    );
    applyDraftEnvelope(envelope);
    return envelope.etag;
  };

  const persistAll = async (): Promise<string> => {
    if (!etag) {
      throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
    }
    const currentEtag = await saveFormInternal(etag);
    setEtag(currentEtag);
    return currentEtag;
  };

  const run = async (name: string, operation: () => Promise<void>) => {
    setBusy(name);
    setError(null);
    setConflict(false);
    setNotice(null);
    try {
      await operation();
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const reloadLatest = async () => {
    setBusy('reload');
    setError(null);
    try {
      const latest = await getPushProfileDraft(projectId, draftId);
      applyDraftEnvelope(latest);
      setConflict(false);
      setNotice({
        intent: 'success',
        message: 'Загружена последняя версия черновика.',
      });
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const saveForm = () => run('save', async () => {
    await persistAll();
    setNotice({ intent: 'success', message: 'Черновик сохранён.' });
  });

  const validate = () => run('validate', async () => {
    const currentEtag = await persistAll();
    const envelope = await validatePushProfileDraft(
      projectId,
      draftId,
      currentEtag,
      createPushProfileIdempotencyKey('validate'),
    );
    applyDraftEnvelope(envelope);
    setNotice(envelope.resource.validationState === 'VALID'
      ? { intent: 'success', message: 'Проверка пройдена. Профиль готов к публикации.' }
      : { intent: 'warning', message: 'Проверка завершена. Исправьте отмеченные настройки.' });
  });

  const publish = () => run('publish', async () => {
    if (!canPublish) return;
    const currentEtag = await persistAll();
    const validation = await validatePushProfileDraft(
      projectId,
      draftId,
      currentEtag,
      createPushProfileIdempotencyKey('validate-before-publish'),
    );
    applyDraftEnvelope(validation);
    if (validation.resource.validationState !== 'VALID') {
      setNotice({
        intent: 'warning',
        message: 'Профиль не опубликован: проверка нашла ошибки. Исправьте отмеченные настройки.',
      });
      return;
    }
    const version = await publishPushProfileDraft(
      projectId,
      draftId,
      validation.etag,
      createPushProfileIdempotencyKey('publish'),
    );
    await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
    navigate(pushProfileWithProject(
      `${PUSH_PROFILE_ROOT}/${encodeURIComponent(version.profileFamilyId)}/versions/${version.version}`,
      projectId,
    ));
  });

  const abandon = async () => {
    const confirmed = await confirmAction({
      title: 'Отказаться от черновика?',
      message: 'Черновик станет недоступен для редактирования. Опубликованные версии профиля не изменятся.',
      confirmLabel: 'Отказаться от черновика',
      cancelLabel: 'Остаться в редакторе',
      tone: 'warning',
    });
    if (!confirmed) return;

    await run('abandon', async () => {
      if (!etag) {
        throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
      }
      await abandonPushProfileDraft(
        projectId,
        draftId,
        etag,
        createPushProfileIdempotencyKey('abandon'),
      );
      await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
      formDirtyRef.current = false;
      navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId));
    });
  };

  if (resources.draft.isError && !resources.draft.data) {
    return <ProfileError error={resources.draft.error} onRetry={() => { void resources.draft.refetch(); }} />;
  }
  if (resources.draft.isLoading || !draft || !form || !etag) {
    return <ProfileLoading label="Загружаем черновик профиля…" />;
  }
  const readOnly = draft.status !== 'DRAFT' || !canEditProfile;
  if (!canEditProfile && draft.status === 'DRAFT') {
    return (
      <div className={styles.emptyState}>
        <Lock aria-hidden="true" />
        <h3>Редактирование недоступно</h3>
        <p>Для изменения черновика требуется право на редактирование профилей.</p>
        <Button
          as="a"
          href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
        >
          К списку профилей
        </Button>
      </div>
    );
  }

  const localValidation = pushProfileFormValidation(form);
  const localErrors = localValidation.errors;
  return (
    <div
      className={styles.draftView}
      data-push-profile-v1-draft={draft.id}
      data-push-profile-draft-layout="split"
      data-push-profile-readonly={readOnly ? 'true' : undefined}
    >
      {navigationActionsTarget && !readOnly && createPortal(
        <>
          <Button
            icon={<Save />}
            size="small"
            disabled={busy !== null || localErrors.length > 0}
            onClick={() => { void saveForm(); }}
          >
            {busy === 'save' ? 'Сохраняем черновик…' : 'Сохранить черновик'}
          </Button>
          <Button
            variant="danger-ghost"
            size="small"
            disabled={busy !== null}
            onClick={() => { void abandon(); }}
          >
            Отказаться от черновика
          </Button>
          <Button
            disabled={busy !== null || localErrors.length > 0}
            onClick={() => { void validate(); }}
          >
            {busy === 'validate' ? 'Проверяем черновик…' : 'Проверить черновик'}
          </Button>
          <Button
            appearance="primary"
            disabled={busy !== null || localErrors.length > 0 || !canPublish}
            onClick={() => { void publish(); }}
          >
            {busy === 'publish' ? 'Публикуем профиль…' : 'Опубликовать профиль'}
          </Button>
        </>,
        navigationActionsTarget,
      )}
      <PushQualityResizableRailLayout
        storageKey="push-quality-profile-editor-rail-width-v1"
        resizeAriaLabel="Изменить ширину сводки профиля"
        railAriaLabel="Сводка профиля"
        mainClassName={styles.draftMain}
        railClassName={styles.draftSummaryRail}
        main={(
          <>
            {error && (
              <PushFeedbackBanner
                intent="error"
                title={conflict ? 'Черновик уже изменён' : 'Операция не выполнена'}
              >
                <PushFeedbackBody>
                  {error}
                  {conflict && (
                    <>
                      <p>Несохранённые изменения в этой вкладке будут заменены.</p>
                      <Button size="small" disabled={busy !== null} onClick={() => { void reloadLatest(); }}>
                        Загрузить версию с сервера
                      </Button>
                    </>
                  )}
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {notice && (
              <PushFeedbackBanner intent={notice.intent}>
                <PushFeedbackBody>{notice.message}</PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {readOnly && (
              <PushFeedbackBanner intent="warning">
                <PushFeedbackBody>
                  {draft.status === 'ABANDONED'
                    ? 'Черновик отменён. Профиль доступен только для просмотра.'
                    : 'Профиль доступен только для просмотра.'}
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            <fieldset className={styles.readOnlyForm} disabled={readOnly}>
              <ProfileIdentityPanel form={form} update={update} validation={localValidation} />
              <EvaluatorConfigurationPanel
                projectId={projectId}
                form={form}
                update={update}
                evaluatorParticipationDefaults={evaluatorParticipationDefaults}
                onEvaluatorParticipationDefaultChange={(evaluatorCode, value) => {
                  setEvaluatorParticipationDefaults(current => {
                    const next = { ...current };
                    if (value === undefined) delete next[evaluatorCode];
                    else next[evaluatorCode] = value;
                    return next;
                  });
                }}
                onContentReady={alignDeepLinkedSection}
                formulaValidationMessages={localValidation.fieldErrors.formula}
                validationMessages={localValidation.fieldErrors.evaluators}
              />
          <ProfileFormulaPanel
            projectId={projectId}
            form={form}
            update={update}
          />
            </fieldset>
          </>
        )}
        rail={(
          <ProfileDraftSummary
            projectId={projectId}
            draft={draft}
            form={form}
            update={update}
            evaluatorParticipationDefaults={evaluatorParticipationDefaults}
            formDirty={formDirty}
            localErrors={localErrors}
            busy={busy}
            canPublish={canPublish}
          />
        )}
      />
    </div>
  );
};

/**
 * The configurable publication is rendered alongside historical versions
 * while their immutable snapshots remain readable. It never infers a plan
 * from an older form: the user explicitly selects evaluator definitions.
 */
type PublishedEvaluatorBindingRow = PushProfileForm['evaluatorBindings'][number] & {
  evaluator: PushEvaluatorSummaryV1 | null;
  scoreWeight: FormulaMember | null;
  groupLabel: string;
  floorRule: PublishedFloorRule | null;
};

type PublishedFloorRule = NonNullable<PushProfileForm['decisionPolicy']>['floorRules'][number];

type PublishedGroupRow = FormulaGroup & {
  description: string;
  evaluatorCount: number;
  floorRule: PublishedFloorRule | null;
};

const publishedFloorRule = (
  policy: PushProfileForm['decisionPolicy'],
  scope: PublishedFloorRule['scope'],
  target: string,
): PublishedFloorRule | null => policy?.floorRules.find(rule => (
  rule.scope === scope && rule.targets.includes(target)
)) ?? null;

const publishedGroupDescription = (group: FormulaGroup): string => (
  DEFAULT_GROUP_DESCRIPTIONS[group.groupId]
    ?? `Показатели группы «${group.label}».`
);

const publishedScoreLabel = (value: number): string => value.toLocaleString('ru-RU', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

const PublishedProfileIdentityPanel = ({ form }: { form: PushProfileForm }) => (
  <section
    id="profile-draft-section-identity"
    className={`${styles.panel} ${styles.identityPanel}`}
    aria-label="Обзор"
  >
    <div className={styles.formGrid}>
      <PushField label="Название профиля">
        <PushInput value={form.name} disabled readOnly aria-label="Название профиля" />
      </PushField>
      <PushField label="Описание">
        <PushTextarea
          value={form.description ?? ''}
          rows={1}
          resize="none"
          autoResize
          disabled
          readOnly
          aria-label="Описание"
        />
      </PushField>
    </div>
  </section>
);

const PublishedProfileGroupsTable = ({
  rows,
}: {
  rows: PublishedGroupRow[];
}) => {
  const [search, setSearch] = useState('');
  const visibleRows = useMemo(() => {
    const query = search.trim().toLocaleLowerCase('ru');
    if (!query) return rows;
    return rows.filter(row => [row.label, row.description]
      .some(value => value.toLocaleLowerCase('ru').includes(query)));
  }, [rows, search]);
  const columns: ColumnDef<PublishedGroupRow>[] = [
    {
      key: 'label',
      label: 'Название группы',
      width: 'minmax(190px, .85fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: row => (
        <span className={styles.profileNameStatic} title={row.label}>{row.label}</span>
      ),
    },
    {
      key: 'description',
      label: 'Описание группы',
      width: 'minmax(260px, 1.45fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: row => (
        <span className={styles.profileDescription} title={row.description}>
          {row.description}
        </span>
      ),
    },
    {
      key: 'evaluatorCount',
      label: 'Проверок',
      headerTooltip: 'Количество проверок, зафиксированных в группе оценки.',
      width: '96px',
      sortable: false,
      visible: true,
      order: 2,
      align: 'left',
      render: row => <span className={styles.staticTableValue}>{row.evaluatorCount}</span>,
    },
    {
      key: 'participatesInCalculation',
      label: 'В расчёте',
      headerTooltip: 'Учитывать результаты группы в сохранённом расчёте.',
      width: `${CALCULATION_PARTICIPATION_COLUMN_WIDTH}px`,
      stretch: false,
      autoFitWidth: CALCULATION_PARTICIPATION_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 3,
      render: row => (
        <TableStatusBadge tone={row.participatesInCalculation ? 'success' : 'danger'}>
          {row.participatesInCalculation ? 'Участвует' : 'Не участвует'}
        </TableStatusBadge>
      ),
    },
    {
      key: 'weight',
      label: 'Вес',
      headerTooltip: 'Доля итоговой оценки, зафиксированная за группой.',
      width: '96px',
      sortable: false,
      visible: true,
      order: 4,
      align: 'left',
      render: row => <span className={styles.staticTableValue}>{formatPushScoreWeight(row.weight)}</span>,
    },
    {
      key: 'aggregation',
      label: 'Агрегация',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation,
      sortable: false,
      visible: true,
      order: 5,
      render: row => (
        <span className={styles.staticTableValue}>{GROUP_AGGREGATION_LABELS[row.aggregation]}</span>
      ),
    },
    {
      key: 'hardGate',
      label: 'Блокирующая',
      headerTooltip: 'Переключатель блокировки, сохранённое условие и минимальное значение оценки группы.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate,
      sortable: false,
      visible: true,
      order: 6,
      render: row => (
        <PushScoreReadOnlyBlockingCell
          hardGate={row.floorRule?.hardGate ?? false}
          thresholdLabel={row.floorRule
            ? `${PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS[
              normalizePushScoreThresholdOperator(row.floorRule.operator)
            ]} ${publishedScoreLabel(row.floorRule.minimumScore)}`
            : '—'}
          hardGateAriaLabel={`${row.label}: блокировка ${row.floorRule?.hardGate ? 'включена' : 'выключена'}`}
        />
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel="Группы проверок"
      tableId="push-profile-published-groups"
      className={styles.groupTable}
      data={visibleRows}
      defaultColumns={columns}
      configurable
      columnSettingsIconOnly
      contained
      verticalScroll
      footerPlacement="inside"
      getItemId={row => row.groupId}
      getRowLabel={row => row.label}
      selectOnRowClick={false}
      columnOrderRevision={3}
      pagination={{
        initialPageSize: 10,
        pageSizeOptions: [10, 20, 50, 100],
        storageKey: 'push-profile-published-groups-page-size-v1',
        variant: 'compact',
        placement: 'footer',
        showSelectionSummary: true,
      }}
      emptyMessage={search
        ? 'По запросу группы не найдены.'
        : 'В опубликованной версии группы не настроены.'}
      toolbar={{
        className: styles.groupToolbar,
        layout: 'table',
        left: (
          <SearchInput
            aria-label="Поиск групп проверок по названию или описанию"
            value={search}
            onChange={setSearch}
            placeholder="Название или описание группы…"
          />
        ),
      }}
    />
  );
};

const PublishedProfileEvaluatorTable = ({
  rows,
}: {
  rows: PublishedEvaluatorBindingRow[];
}) => {
  const [search, setSearch] = useState('');
  const visibleRows = useMemo(() => {
    const query = search.trim().toLocaleLowerCase('ru');
    if (!query) return rows;
    return rows.filter(row => [
      row.evaluator?.label,
      row.evaluator?.description,
      row.evaluatorCode,
      row.groupLabel,
      row.evaluatorVersionId,
    ].filter((value): value is string => Boolean(value))
      .some(value => value.toLocaleLowerCase('ru').includes(query)));
  }, [rows, search]);
  const columns: ColumnDef<PublishedEvaluatorBindingRow>[] = [
    {
      key: 'label',
      label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
      width: 'minmax(250px, 2fr)',
      sortable: false,
      visible: true,
      order: 0,
      // Keep the name column atomic: independent description text belongs to
      // its own column and must not be composed into the name cell.
      renderValue: row => row.evaluator?.label ?? row.evaluatorCode,
    },
    {
      key: 'evaluatorCode',
      label: 'Код',
      width: 'minmax(190px, 1.4fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: row => <code title={row.evaluatorCode}>{row.evaluatorCode}</code>,
    },
    {
      key: 'familyCode',
      label: 'Категория',
      width: 'minmax(150px, 1fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: row => (
        <span className={styles.profileNameStatic} title={row.evaluator?.familyCode ?? 'Не указана'}>
          {row.evaluator?.familyCode ?? 'Не указана'}
        </span>
      ),
    },
    {
      key: 'groupLabel',
      label: 'Группа проверок',
      width: 'minmax(190px, 1.35fr)',
      sortable: false,
      visible: true,
      order: 3,
      render: row => <span className={styles.profileNameStatic}>{row.groupLabel}</span>,
    },
    {
      key: 'evaluatorVersionId',
      label: 'Версия',
      width: 'minmax(280px, 1.8fr)',
      sortable: false,
      visible: true,
      order: 4,
      render: row => <code title={row.evaluatorVersionId}>{row.evaluatorVersionId}</code>,
    },
    {
      key: 'weight',
      label: 'Вес',
      headerTooltip: 'Сохранённая доля проверки внутри её группы или верхнего уровня.',
      width: '90px',
      sortable: false,
      visible: true,
      order: 5,
      align: 'left',
      render: row => (
        <span className={styles.staticTableValue}>
          {row.scoreWeight ? formatPushScoreWeight(row.scoreWeight.weight) : '—'}
        </span>
      ),
    },
    {
      key: 'participatesInCalculation',
      label: 'В расчёте',
      headerTooltip: 'Учитывать результат проверки в сохранённом расчёте.',
      width: `${CALCULATION_PARTICIPATION_COLUMN_WIDTH}px`,
      stretch: false,
      autoFitWidth: CALCULATION_PARTICIPATION_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 6,
      render: row => {
        const participates = row.scoreWeight?.participatesInCalculation ?? true;
        return (
          <TableStatusBadge tone={participates ? 'success' : 'danger'}>
            {participates ? 'Участвует' : 'Не участвует'}
          </TableStatusBadge>
        );
      },
    },
    {
      key: 'aggregation',
      label: 'Агрегация',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.aggregation,
      sortable: false,
      visible: true,
      order: 7,
      render: row => (
        <span className={styles.staticTableValue}>
          {row.scoreWeight ? EVALUATOR_AGGREGATION_LABELS[row.scoreWeight.aggregation] : '—'}
        </span>
      ),
    },
    {
      key: 'hardGate',
      label: 'Блокирующая',
      headerTooltip: 'Переключатель блокировки, сохранённое условие и порог отдельной проверки, если они заданы.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate,
      sortable: false,
      visible: true,
      order: 8,
      render: row => (
        <PushScoreReadOnlyBlockingCell
          hardGate={row.floorRule?.hardGate ?? false}
          thresholdLabel={row.floorRule
            ? `${PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS[
              normalizePushScoreThresholdOperator(row.floorRule.operator)
            ]} ${publishedScoreLabel(row.floorRule.minimumScore)}`
            : '—'}
          hardGateAriaLabel={`${row.evaluator?.label ?? row.evaluatorCode}: блокировка ${row.floorRule?.hardGate ? 'включена' : 'выключена'}`}
        />
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel="Проверки и версии"
      tableId="push-profile-published-evaluator-bindings"
      className={styles.evaluatorTable}
      data={visibleRows}
      defaultColumns={columns}
      configurable
      columnSettingsIconOnly
      contained
      verticalScroll
      stablePaginationHeight
      footerPlacement="inside"
      getItemId={row => `${row.evaluatorCode}:${row.evaluatorVersionId}`}
      selectOnRowClick={false}
      columnOrderRevision={3}
      pagination={{
        initialPageSize: 10,
        pageSizeOptions: [10, 20, 50, 100],
        storageKey: 'push-profile-published-evaluators-page-size-v1',
        variant: 'compact',
        placement: 'footer',
        showSelectionSummary: true,
      }}
      emptyMessage={search
        ? 'По запросу проверки не найдены.'
        : 'В этой версии профиля проверки не выбраны.'}
      toolbar={{
        className: styles.evaluatorToolbar,
        layout: 'table',
        left: (
          <SearchInput
            aria-label="Поиск проверок в опубликованной версии"
            value={search}
            onChange={setSearch}
            placeholder="Название, описание или код проверки…"
          />
        ),
      }}
    />
  );
};

const PublishedFormulaMembersTable = ({
  group,
  members,
}: {
  group: FormulaGroup;
  members: FormulaMember[];
}) => {
  const columns: ColumnDef<FormulaMember>[] = [
    {
      key: 'evaluatorCode',
      label: 'Проверка',
      width: 'minmax(220px, 1.5fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: member => <code className={styles.formulaMemberCode}>{member.evaluatorCode}</code>,
    },
    {
      key: 'weight',
      label: 'Вес',
      width: '110px',
      sortable: false,
      visible: true,
      order: 1,
      align: 'right',
      render: member => <span className={styles.staticTableValue}>{member.weight}%</span>,
    },
    {
      key: 'participatesInCalculation',
      label: 'В расчёте',
      width: `${CALCULATION_PARTICIPATION_COLUMN_WIDTH}px`,
      stretch: false,
      autoFitWidth: CALCULATION_PARTICIPATION_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 2,
      render: member => (
        <TableStatusBadge tone={member.participatesInCalculation ? 'success' : 'danger'}>
          {member.participatesInCalculation ? 'Участвует' : 'Не участвует'}
        </TableStatusBadge>
      ),
    },
    {
      key: 'aggregation',
      label: 'Агрегация',
      width: '136px',
      sortable: false,
      visible: true,
      order: 3,
      render: member => (
        <span className={styles.staticTableValue}>{EVALUATOR_AGGREGATION_LABELS[member.aggregation]}</span>
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel={`Проверки группы ${group.label}`}
      tableId={`push-profile-published-formula-${group.groupId}`}
      className={styles.formulaMemberTable}
      data={members}
      defaultColumns={columns}
      configurable={false}
      contained
      pagination={false}
      getItemId={member => member.evaluatorCode}
      selectOnRowClick={false}
      emptyMessage="В группе нет проверок."
    />
  );
};

const PublishedProfileFormulaPanel = ({
  form,
  policyDigest,
}: {
  form: PushProfileForm;
  policyDigest?: string;
}) => {
  const formula = form.scoreFormula;
  const groupWeightTotal = formula?.groups.reduce((sum, group) => sum + group.weight, 0) ?? 0;
  const standaloneMembers = formula?.evaluatorWeights.filter(member => member.groupId === null) ?? [];
  const topLevelWeightTotal = groupWeightTotal
    + standaloneMembers.reduce((sum, member) => sum + member.weight, 0);

  return (
    <section
      id="profile-draft-section-formula"
      className={styles.panel}
      aria-labelledby="profile-formula-title"
    >
      <div className={styles.panelHeading}>
        <div><h3 id="profile-formula-title">Расчёт оценки</h3></div>
        <p>Неизменяемая формула и правила решения, сохранённые в опубликованной версии.</p>
      </div>
      {!formula ? (
        <PushText size={200} className={styles.muted}>
          В этой версии все проверки имеют одинаковый вес.
        </PushText>
      ) : (
        <div className={styles.formulaLabBuilder}>
          <div className={`${styles.formulaHeading} ${styles.publishedFormulaHeading}`}>
            <div>
              <h4 id="profile-formula-detail-title">Расчёт итоговой оценки</h4>
              <p className={styles.muted}>
                Итоговая формула и правила решения сохранены в опубликованном снимке.
              </p>
            </div>
          </div>
          <div className={`${styles.formulaOverview} ${styles.publishedFormulaOverview}`} aria-label="Сводка расчёта оценки">
            <article>
              <span>Групп</span>
              <strong>{formula.groups.length}</strong>
              <small>Суммарный вес групп {groupWeightTotal}%</small>
            </article>
            <article>
              <span>Самостоятельных проверок</span>
              <strong>{standaloneMembers.length}</strong>
              <small>
                Вклад в общий расчёт {standaloneMembers.reduce((sum, member) => sum + member.weight, 0)}%
              </small>
            </article>
            <article>
              <span>Проверок</span>
              <strong>{formula.evaluatorWeights.length}</strong>
              <small>Все сохранённые проверки учтены в снимке</small>
            </article>
            <article>
              <span>Минимальное покрытие</span>
              <strong>{Math.round(formula.minimumCoverage * 100)}%</strong>
              <small>Порог для расчёта итога</small>
            </article>
          </div>

          <div className={`${styles.twoColumnSettings} ${styles.publishedFormulaSettings}`}>
            <PushField label="Если часть проверок не вернула результат">
              <PushSelect
                aria-label="Как учитывать проверки без результата"
                value={formula.missingResultPolicy}
                disabled
                onChange={() => undefined}
              >
                <option value="EXCLUDE_WITH_COVERAGE">Рассчитать по имеющимся</option>
                <option value="NO_SCORE_IF_INCOMPLETE">Не рассчитывать итоговую оценку</option>
              </PushSelect>
            </PushField>
            <PushField label="Минимальное покрытие (от 0 до 1)">
              <PushInput
                aria-label="Минимальное покрытие расчёта"
                type="number"
                value={String(formula.minimumCoverage)}
                disabled
                readOnly
              />
            </PushField>
          </div>

          <div className={`${styles.weightSummary} ${styles.publishedWeightSummary}`} data-valid="true">
            <strong>{topLevelWeightTotal}%</strong>
            <span>Сумма весов групп и самостоятельных проверок сохранена в снимке</span>
          </div>

          <div className={styles.formulaGroups}>
            {formula.groups.map(group => {
              const members = formula.evaluatorWeights.filter(member => member.groupId === group.groupId);
              return (
                <fieldset className={`${styles.groupSelector} ${styles.formulaGroup}`} key={group.groupId}>
                  <legend data-table-section-title="true">{group.label}</legend>
                  <div className={styles.formulaGroupHeader}>
                    <PushField label="Название группы">
                      <PushInput aria-label={`Название группы «${group.label}»`} value={group.label} disabled readOnly />
                    </PushField>
                    <PushField label="Вес группы">
                      <PushInput aria-label={`Вес группы «${group.label}»`} type="number" value={String(group.weight)} disabled readOnly />
                    </PushField>
                    <PushField label="Агрегация">
                      <PushSelect
                        aria-label={`Агрегация группы «${group.label}»`}
                        value={group.aggregation}
                        disabled
                        onChange={() => undefined}
                      >
                        <option value="MAXIMUM">Максимум</option>
                        <option value="AVERAGE">Среднее</option>
                        <option value="MINIMUM">Минимум</option>
                        <option value="P50">P50</option>
                        <option value="P95">P95</option>
                        <option value="P99">P99</option>
                      </PushSelect>
                    </PushField>
                  </div>
                  <PublishedFormulaMembersTable group={group} members={members} />
                  <PushText size={200} className={styles.muted}>
                    Сумма весов проверок в группе: {members.reduce((sum, member) => sum + member.weight, 0)}%
                  </PushText>
                </fieldset>
              );
            })}
          </div>

          {form.decisionPolicy && (
            <div className={styles.publishedDecisionPolicy}>
              <h4>Сохранённые правила решения</h4>
              <dl className={styles.compactFacts}>
                <div>
                  <dt>Диапазоны решения по строкам</dt>
                  <dd>{form.decisionPolicy.rowVerdictBands.map(band => (
                    `${band.verdict} от ${band.minInclusive}`
                  )).join(' · ')}</dd>
                </div>
                <div>
                  <dt>Нижние пороги</dt>
                  <dd>{form.decisionPolicy.floorRules.length}</dd>
                </div>
                <div>
                  <dt>Неполная строка / пакет</dt>
                  <dd>Требует проверки · наследует худшее решение по строке</dd>
                </div>
                <div>
                  <dt>Обязательные системные ограничения</dt>
                  <dd>
                    <Lock aria-hidden="true" />
                    {form.decisionPolicy.platformHardGatePolicyVersion}
                  </dd>
                </div>
                <div>
                  <dt>Контрольная сумма неизменяемого снимка</dt>
                  <dd><code>{policyDigest ?? 'Не опубликована'}</code></dd>
                </div>
              </dl>
            </div>
          )}

          <details className={styles.formulaPreview}>
            <summary>Технические данные расчёта</summary>
            <pre>{JSON.stringify({
              scoreFormula: formula,
              decisionPolicy: form.decisionPolicy,
            }, null, 2)}</pre>
          </details>
          <aside className={styles.formulaResultPanel} aria-label="Сводка сохранённой формулы">
            <div className={styles.formulaResultScore}>
              <span>Сохранённая формула</span>
              <strong>{Math.round(formula.minimumCoverage * 100)}%</strong>
              <small>Минимальное покрытие · только чтение</small>
            </div>
            {formula.groups.map(group => (
              <div className={styles.formulaResultGroup} key={`published-group:${group.groupId}`}>
                <span>{group.label}</span>
                <strong>{group.weight}%</strong>
                <small>Агрегация: {GROUP_AGGREGATION_LABELS[group.aggregation]}</small>
              </div>
            ))}
            {standaloneMembers.length === 0 && (
              <div className={styles.formulaResultGroup}>
                <span>Самостоятельные проверки</span>
                <strong>0</strong>
                <small>Не выделены в сохранённом снимке</small>
              </div>
            )}
          </aside>
        </div>
      )}
    </section>
  );
};

const PublishedProfileSummary = ({
  detail,
}: {
  detail: PushProfileVersionDetail;
}) => {
  const { version, form } = detail;
  const groupCount = form.scoreFormula?.groups.length ?? 0;
  const groupWeight = form.scoreFormula?.groups.reduce((sum, group) => sum + group.weight, 0) ?? 0;
  const minimumCoverage = form.scoreFormula
    ? `${Math.round(form.scoreFormula.minimumCoverage * 100)}%`
    : 'Не настроено';

  return (
    <>
      <section className={styles.draftSummarySection} aria-labelledby="profile-version-summary-title">
        <div className={styles.draftSummaryHeading}>
          <h2 id="profile-version-summary-title">Сводка профиля</h2>
          <div className={styles.familyHeader}>
            <PushStatusBadge tone={statusTone(version.availabilityStatus)}>
              {statusLabel(version.availabilityStatus)}
            </PushStatusBadge>
            {version.defaultProfile && <PushStatusBadge tone="brand">По умолчанию</PushStatusBadge>}
          </div>
        </div>
        <span className={styles.eyebrow}>Сохранённая конфигурация · только чтение</span>
        <p className={styles.draftSaveState}>Опубликованная версия неизменяема</p>
        <dl className={styles.draftSummaryFacts}>
          <div><dt>Версия</dt><dd>v{version.version}</dd></div>
          <div><dt>Проверок</dt><dd>{form.evaluatorBindings.length}</dd></div>
          <div><dt>Групп</dt><dd>{groupCount}</dd></div>
          <div><dt>Сумма весов групп</dt><dd>{groupCount > 0 ? `${groupWeight}%` : '—'}</dd></div>
          <div><dt>Минимальное покрытие</dt><dd>{minimumCoverage}</dd></div>
          <div><dt>Опубликована</dt><dd>{formatDate(version.publishedAt)}</dd></div>
          <div><dt>Опубликовал</dt><dd>{version.publishedBy}</dd></div>
        </dl>
      </section>
      <section className={`${styles.draftSummarySection} ${styles.draftSummaryActions}`} aria-labelledby="profile-version-lock-title">
        <h3 id="profile-version-lock-title">Неизменяемый снимок</h3>
        <ProfileNotice tone="informative" icon={<Lock aria-hidden="true" />}>
          <p>Для новых изменений создайте следующий черновик профиля.</p>
        </ProfileNotice>
      </section>
    </>
  );
};

const PushProfileVersionView = ({
  projectId,
  familyId,
  version,
  canEdit,
  onSectionChange,
  onProfileNameChange,
}: {
  projectId: string;
  familyId: string;
  version: number;
  canEdit: boolean;
  onSectionChange: (section: PushProfileDraftSection) => void;
  onProfileNameChange: (name: string) => void;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const resources = usePushProfileVersionResources(projectId, familyId, version);
  const evaluators = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, {
      limit: 100,
      lifecycle: 'ACTIVE',
    }),
    queryFn: () => listPushEvaluators(projectId, {
      limit: 100,
      lifecycle: 'ACTIVE',
    }),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [retirementReason, setRetirementReason] = useState('SUPERSEDED');

  useEffect(() => {
    const name = resources.detail.data?.form.name.trim();
    if (name) onProfileNameChange(name);
  }, [onProfileNameChange, resources.detail.data]);

  useEffect(() => {
    const detailId = resources.detail.data?.version.profileId;
    if (!detailId) return undefined;
    const workspace = document.querySelector<HTMLElement>('[data-push-profile-v1-ui]');
    if (!workspace) return undefined;
    const syncSection = () => {
      const activationLine = workspace.getBoundingClientRect().top + 24;
      let activeSection: PushProfileDraftSection = PUSH_PROFILE_DRAFT_SECTIONS[0].id;
      PUSH_PROFILE_DRAFT_SECTIONS.forEach(section => {
        const panel = document.getElementById(section.panelId);
        if (panel && panel.getBoundingClientRect().top <= activationLine) activeSection = section.id;
      });
      if (workspace.scrollHeight > workspace.clientHeight
        && workspace.scrollTop + workspace.clientHeight >= workspace.scrollHeight - 8) {
        activeSection = PUSH_PROFILE_DRAFT_SECTIONS[PUSH_PROFILE_DRAFT_SECTIONS.length - 1].id;
      }
      onSectionChange(activeSection);
    };
    const frame = window.requestAnimationFrame(() => {
      if (window.location.hash) scrollProfileDraftSection(window.location.hash.slice(1), 'auto');
      syncSection();
    });
    workspace.addEventListener('scroll', syncSection, { passive: true });
    return () => {
      window.cancelAnimationFrame(frame);
      workspace.removeEventListener('scroll', syncSection);
    };
  }, [onSectionChange, resources.detail.data?.version.profileId]);

  const run = async (name: string, operation: () => Promise<void>) => {
    setBusy(name);
    setError(null);
    try {
      await operation();
      await Promise.all([
        resources.detail.refetch(),
        resources.versions.refetch(),
        queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) }),
      ]);
    } catch (caught) {
      setError(pushProfileErrorMessage(caught));
    } finally {
      setBusy(null);
    }
  };

  if ((resources.detail.isLoading && !resources.detail.data)
    || (resources.versions.isLoading && !resources.versions.data)) {
    return <ProfileLoading label="Загружаем опубликованную версию…" />;
  }
  if (resources.detail.isError && !resources.detail.data) {
    return <ProfileError error={resources.detail.error} onRetry={() => { void resources.detail.refetch(); }} />;
  }
  if (!resources.detail.data) return null;
  const detail = resources.detail.data;
  const published = detail.version;
  const versions = resources.versions.data ?? [];
  const evaluatorByCode = new Map(
    (evaluators.data?.items ?? []).map((evaluator) => [
      evaluator.evaluatorCode,
      evaluator,
    ]),
  );
  const formulaGroups = detail.form.scoreFormula?.groups ?? [];
  const formulaMembers = detail.form.scoreFormula?.evaluatorWeights ?? [];
  const groupById = new Map(formulaGroups.map(group => [group.groupId, group]));
  const evaluatorBindingRows: PublishedEvaluatorBindingRow[] = detail.form.evaluatorBindings
    .map(binding => {
      const scoreWeight = formulaMembers.find(member => member.evaluatorCode === binding.evaluatorCode) ?? null;
      const groupLabel = scoreWeight?.groupId
        ? groupById.get(scoreWeight.groupId)?.label ?? 'Группа не найдена'
        : 'Верхний уровень';
      return {
        ...binding,
        evaluator: evaluatorByCode.get(binding.evaluatorCode) ?? null,
        scoreWeight,
        groupLabel,
        floorRule: publishedFloorRule(detail.form.decisionPolicy, 'EVALUATOR', binding.evaluatorCode),
      };
    });
  const groupRows: PublishedGroupRow[] = formulaGroups.map(group => ({
    ...group,
    description: publishedGroupDescription(group),
    evaluatorCount: formulaMembers.filter(member => member.groupId === group.groupId).length,
    floorRule: publishedFloorRule(detail.form.decisionPolicy, 'GROUP', group.groupId),
  }));
  const versionColumns: ColumnDef<PushProfileVersion>[] = [
    {
      key: 'version',
      label: 'Версия',
      width: 'minmax(110px, 0.7fr)',
      sortable: true,
      visible: true,
      order: 0,
      render: (item) => (
        <a
          className={styles.profileNameLink}
          href={pushProfileWithProject(
            `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}/versions/${item.version}`,
            projectId,
          )}
          onClick={(event) => event.stopPropagation()}
        >
          Версия {item.version}
        </a>
      ),
    },
    {
      key: 'availabilityStatus',
      label: 'Статус',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 1,
      render: (item) => (
        <div className={styles.badgeGroup}>
          <TableStatusBadge
            tone={tableStatusTone(item.availabilityStatus)}
            data-status={item.availabilityStatus}
            title={statusLabel(item.availabilityStatus)}
          >
            {statusLabel(item.availabilityStatus)}
          </TableStatusBadge>
          {item.defaultProfile && (
            <TableStatusBadge tone="accent">По умолчанию</TableStatusBadge>
          )}
        </div>
      ),
    },
    {
      key: 'publishedAt',
      label: 'Опубликована',
      width: 'minmax(190px, 1.1fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: (item) => (
        <span className={styles.singleLineCell} title={formatDate(item.publishedAt)}>
          {formatDate(item.publishedAt)}
        </span>
      ),
    },
    {
      key: 'actions',
      label: 'Действия',
      width: '56px',
      sortable: false,
      visible: true,
      order: 3,
      align: 'center',
      renderHeader: () => <span className={styles.visuallyHidden}>Действия</span>,
    },
  ];
  const openVersion = (item: PushProfileVersion) => navigate(pushProfileWithProject(
    `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}/versions/${item.version}`,
    projectId,
  ));
  const versionHref = (item: PushProfileVersion): string => pushProfileWithProject(
    `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}/versions/${item.version}`,
    projectId,
  );

  return (
    <div
      className={`${styles.draftView} ${styles.versionView}`}
      data-push-profile-v1-version={published.version}
      data-push-profile-version-layout="split"
      data-push-profile-draft-layout="split"
    >
      <PushQualityResizableRailLayout
        storageKey="push-quality-profile-editor-rail-width-v1"
        resizeAriaLabel="Изменить ширину сводки профиля"
        railAriaLabel="Сводка профиля"
        mainClassName={styles.draftMain}
        railClassName={styles.draftSummaryRail}
        main={(
          <>
            {error && (
              <PushFeedbackBanner intent="error" title="Операция не выполнена">
                <PushFeedbackBody>{error}</PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            <PublishedProfileIdentityPanel form={detail.form} />
            <section
              id="profile-draft-section-evaluators"
              className={`${styles.panel} table-section-shell`}
              data-table-section="true"
              aria-labelledby="profile-evaluator-migration-title"
            >
              {groupRows.length > 0 && (
                <section className={styles.groupTableSection} data-profile-group-table="true" aria-labelledby="published-profile-groups-title">
                  <div
                    className={`${styles.groupTableSectionHeading} table-section-heading`}
                    data-table-section-heading="true"
                  >
                    <h4 id="published-profile-groups-title" data-table-section-title="true">
                      Группы проверок
                    </h4>
                    <p className={styles.groupTableSectionDescription}>
                      Сохранённые группы и их вклад в расчёт оценки.
                    </p>
                  </div>
                  <PublishedProfileGroupsTable rows={groupRows} />
                </section>
              )}
              {evaluators.isError && (
                <PushFeedbackBanner intent="warning">
                  <PushFeedbackBody>
                    Названия части проверок временно недоступны. Точные коды и версии сохранены ниже без потери данных.
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              <div
                className="table-section-heading"
                data-table-section-heading="true"
              >
                <h3
                  id="profile-evaluator-migration-title"
                  data-table-section-title="true"
                  title={EVALUATOR_TABLE_DESCRIPTION}
                >
                  Проверки
                </h3>
              </div>
              <PublishedProfileEvaluatorTable rows={evaluatorBindingRows} />
            </section>
            <PublishedProfileFormulaPanel
              form={detail.form}
              policyDigest={detail.version.score.decisionPolicy?.policyDigest}
            />
            <section id="profile-draft-section-publication" className={styles.panel} aria-labelledby="profile-publication-title">
              <div className={styles.panelHeading}>
                <div><h3 id="profile-publication-title">Проверка и публикация</h3></div>
                <p>Опубликованная версия доступна только для просмотра. Для изменений создаётся следующий черновик.</p>
              </div>
              <div className={styles.validationStatus}>
                <PushStatusBadge tone={statusTone(published.availabilityStatus)}>
                  {statusLabel(published.availabilityStatus)}
                </PushStatusBadge>
                <span>Версия {published.version} · {formatDate(published.publishedAt)}</span>
              </div>
              <ProfileNotice tone="informative" icon={<Lock aria-hidden="true" />}>
                <p>Снимок профиля неизменяем. История версий и управление публикацией доступны ниже.</p>
              </ProfileNotice>
              <section className={styles.subPanel} aria-labelledby="profile-history-title">
                <div className={styles.subPanelHeader}>
                  <div>
                    <h4 id="profile-history-title">История версий</h4>
                    <p className={styles.muted}>Все опубликованные версии этой группы профиля.</p>
                  </div>
                </div>
                {resources.versions.isError && <p className={styles.muted}>Не удалось загрузить историю.</p>}
                <PushDataTable
                  ariaLabel={`Версии профиля ${published.name}`}
                  tableId="push-profile-v1-version-history"
                  className={styles.versionHistoryTable}
                  data={versions}
                  defaultColumns={versionColumns}
                  configurable={false}
                  contained
                  verticalScroll
                  footerPlacement="inside"
                  pagination={{
                    initialPageSize: 10,
                    pageSizeOptions: [10, 20, 50, 100],
                    variant: 'compact',
                    placement: 'footer',
                    showSelectionSummary: false,
                  }}
                  getItemId={item => item.profileId}
                  onRowClick={openVersion}
                  selectOnRowClick={false}
                  detailingIds={new Set([published.profileId])}
                  renderActions={item => (
                    <Button
                      as="a"
                      href={versionHref(item)}
                      size="small"
                      appearance="subtle"
                      icon={<History />}
                      aria-label={`Открыть версию ${item.version}`}
                      title={`Открыть версию ${item.version}`}
                      onClick={event => event.stopPropagation()}
                    />
                  )}
                  emptyMessage="История версий пока пуста."
                />
              </section>
              {canEdit && (
                <section className={styles.subPanel} aria-labelledby="profile-version-management-title">
                  <h4 id="profile-version-management-title">Управление версией</h4>
                  <div className={styles.lifecycleActions}>
                    <Button
                      disabled={busy !== null}
                      onClick={() => { void run('new-version', async () => {
                        const envelope = await createPushProfileVersionDraft(
                          projectId,
                          familyId,
                          version,
                          createPushProfileIdempotencyKey('new-version'),
                        );
                        navigate(pushProfileWithProject(
                          `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(envelope.resource.id)}`,
                          projectId,
                        ));
                      }); }}
                    >
                      {busy === 'new-version' ? 'Создаём…' : 'Создать следующую версию'}
                    </Button>
                    <Button
                      disabled={busy !== null || published.defaultProfile || published.availabilityStatus !== 'PUBLISHED'}
                      onClick={() => { void run('default', async () => {
                        await makeDefaultPushProfileVersion(
                          projectId,
                          familyId,
                          version,
                          createPushProfileIdempotencyKey('make-default'),
                        );
                      }); }}
                    >
                      {busy === 'default' ? 'Назначаем…' : 'Использовать по умолчанию'}
                    </Button>
                    <PushField label="Код причины вывода">
                      <PushInput
                        value={retirementReason}
                        disabled={published.availabilityStatus !== 'PUBLISHED'}
                        onChange={(_, data) => setRetirementReason(data.value.toUpperCase().replace(/[^A-Z0-9_]/g, ''))}
                      />
                    </PushField>
                    <Button
                      disabled={busy !== null || published.availabilityStatus !== 'PUBLISHED' || !retirementReason}
                      onClick={() => { void run('retire', async () => {
                        await retirePushProfileVersion(
                          projectId,
                          familyId,
                          version,
                          retirementReason,
                          createPushProfileIdempotencyKey('retire'),
                        );
                      }); }}
                    >
                      {busy === 'retire' ? 'Выводим…' : 'Вывести из использования'}
                    </Button>
                  </div>
                </section>
              )}
            </section>
          </>
        )}
        rail={<PublishedProfileSummary detail={detail} />}
      />
    </div>
  );
};

export const PushProfileWorkspace: React.FC = () => {
  const { navigate, replace, pathname, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore((state) => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [draftSection, setDraftSection] = useState<PushProfileDraftSection>(() => (
    profileDraftSectionFromHash(window.location.hash)
  ));
  const [versionProfileTitle, setVersionProfileTitle] = useState<VersionProfileTitle | null>(null);
  const creatingProfileRef = useRef(false);
  const [profileCreationBusy, setProfileCreationBusy] = useState(false);
  const [profileCreationError, setProfileCreationError] = useState<string | null>(null);

  useEffect(() => {
    if (requestedProjectId && requestedProjectId !== projectId) {
      setProjectId(requestedProjectId);
      setStoredProjectId(requestedProjectId);
    }
  }, [projectId, requestedProjectId, setStoredProjectId]);

  const isCatalog = pathname === PUSH_PROFILE_ROOT || pathname === `${PUSH_PROFILE_ROOT}/`;
  const isCreate = pathname === `${PUSH_PROFILE_ROOT}/new`
    || pathname === `${PUSH_PROFILE_ROOT}/new/`;
  const draftMatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/drafts\/([^/]+)\/?$/,
  );
  const versionMatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/([^/]+)\/versions\/([1-9][0-9]*)\/?$/,
  );
  const profileDetailRouteKey = draftMatch
    ? `draft:${draftMatch[1]}`
    : versionMatch
      ? `version:${versionMatch[1]}:${versionMatch[2]}`
      : '';
  const versionProfileName = versionProfileTitle?.routeKey === profileDetailRouteKey
    ? versionProfileTitle.name
    : '';
  const handleVersionProfileNameChange = useCallback((name: string) => {
    const normalized = name.trim();
    if (!normalized) return;
    setVersionProfileTitle(current => (
      current?.routeKey === profileDetailRouteKey && current.name === normalized
        ? current
        : { routeKey: profileDetailRouteKey, name: normalized }
    ));
  }, [profileDetailRouteKey]);
  const currentDraftId = draftMatch ? decodeURIComponent(draftMatch[1]) : '';
  const foundation = usePushProfileFoundation(projectId);
  const draftResources = usePushProfileDraftResources(projectId, currentDraftId);
  const draftProfileName = draftResources.draft.data?.resource.form.name.trim();
  const draftAllowsEditing = draftResources.draft.data?.resource.status === 'DRAFT';

  useEffect(() => {
    if (!isCreate) return;
    replace(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId));
  }, [isCreate, projectId, replace]);

  useEffect(() => {
    setProfileCreationError(null);
  }, [projectId]);

  useEffect(() => {
    if (!profileDetailRouteKey) return undefined;
    const syncSectionFromHash = () => {
      setDraftSection(profileDraftSectionFromHash(window.location.hash));
    };
    syncSectionFromHash();
    window.addEventListener('hashchange', syncSectionFromHash);
    return () => window.removeEventListener('hashchange', syncSectionFromHash);
  }, [profileDetailRouteKey]);

  const selectDraftSection = (sectionId: string) => {
    const item = PUSH_PROFILE_DRAFT_SECTIONS.find((section) => section.id === sectionId);
    if (!item) return;
    setDraftSection(item.id);
    navigate(`${pathname}${search}#${item.panelId}`);
    window.requestAnimationFrame(() => {
      scrollProfileDraftSection(item.panelId, 'smooth');
    });
  };

  const onProjectChange = (nextProjectId: string) => {
    navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, nextProjectId));
  };

  const catalog = foundation.catalog.data;
  const capabilities = foundation.capabilities.data;
  const loading = (foundation.catalog.isLoading && !catalog)
    || (foundation.capabilities.isLoading && !capabilities);
  const error = (!catalog ? foundation.catalog.error : null)
    ?? (!capabilities ? foundation.capabilities.error : null);
  const cachedFoundationError = Boolean(
    (catalog && foundation.catalog.isError)
    || (capabilities && foundation.capabilities.isError),
  );
  const canEditProfile = capabilities
    ? capabilityAllowed(capabilities, 'EDIT_PROFILE')
    : false;
  const canPublish = capabilities
    ? capabilityAllowed(capabilities, 'PUBLISH_PROFILE')
    : false;
  const createRecommendedProfile = useCallback(async () => {
    if (creatingProfileRef.current || !projectId || !canEditProfile) return;
    creatingProfileRef.current = true;
    setProfileCreationBusy(true);
    setProfileCreationError(null);
    try {
      const envelope = await createPushProfileDraft(
        projectId,
        'RECOMMENDED',
        createPushProfileIdempotencyKey('create'),
      );
      queryClient.setQueryData(
        pushProfileKeys.draft(projectId, envelope.resource.id),
        envelope,
      );
      await queryClient.invalidateQueries({
        queryKey: pushProfileKeys.families(projectId),
      });
      navigate(pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(envelope.resource.id)}`,
        projectId,
      ));
    } catch (caught) {
      setProfileCreationError(pushProfileErrorMessage(caught));
    } finally {
      creatingProfileRef.current = false;
      setProfileCreationBusy(false);
    }
  }, [canEditProfile, navigate, projectId, queryClient]);

  return (
    <PushQualitySectionShell
      activeSection="profiles"
      layout={isCatalog ? 'standard' : 'detail-first'}
      title={draftMatch && draftProfileName
        ? draftProfileName
        : versionProfileName
          ? versionProfileName
        : 'Профили проверки'}
      projectId={projectId}
      onProjectChange={onProjectChange}
      contextNavigation={profileDetailRouteKey ? {
        kind: 'anchors',
        ariaLabel: draftMatch ? 'Разделы черновика профиля' : 'Разделы опубликованной версии профиля',
        selectedValue: draftSection,
        items: [...PUSH_PROFILE_DRAFT_SECTIONS],
        onSelect: selectDraftSection,
      } : undefined}
      navigationActions={isCatalog && canEditProfile ? (
          <Button
            appearance="primary"
            icon={profileCreationBusy ? <PushSpinner size="tiny" /> : <Plus />}
            disabled={profileCreationBusy || !projectId}
            aria-busy={profileCreationBusy}
            onClick={() => { void createRecommendedProfile(); }}
          >
            {profileCreationBusy ? 'Создаём…' : 'Создать профиль'}
          </Button>
        ) : draftMatch && canEditProfile && draftAllowsEditing ? (
          <div
            id={PUSH_PROFILE_DRAFT_ACTIONS_ID}
            className={styles.draftNavigationActionHost}
            role="group"
            aria-label="Действия с черновиком"
          />
        ) : versionMatch ? (
          <Button
            as="a"
            href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
            appearance="subtle"
            icon={<ArrowLeft />}
          >
            К профилям
          </Button>
        ) : undefined}
      contentClassName={styles.shellContent}
    >
      <div
        className={`${styles.workspace} ${isCatalog ? styles.workspaceCatalog : ''} ${
          profileDetailRouteKey ? styles.workspaceDraft : ''
        }`}
        data-push-profile-v1-ui="api-backed-v1"
        data-push-quality-scroll-container="true"
      >
        {isCatalog && profileCreationError && (
          <PushFeedbackBanner intent="error" title="Не удалось создать профиль">
            <PushFeedbackBody>
              {profileCreationError} Повторите попытку.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {cachedFoundationError && (
          <PushFeedbackBanner intent="warning">
            <PushFeedbackBody>
              Показаны ранее загруженные данные профилей. Обновление временно недоступно.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {loading ? (
          <ProfileLoading />
        ) : error ? (
          <ProfileError
            error={error}
            onRetry={() => {
              void foundation.catalog.refetch();
              void foundation.capabilities.refetch();
            }}
          />
        ) : !catalog || !capabilities ? null : isCatalog ? (
          <PushProfileCatalogView
            projectId={projectId}
            catalog={catalog}
            canEdit={canEditProfile}
          />
        ) : isCreate ? (
          <ProfileLoading label="Возвращаем к списку профилей…" />
        ) : draftMatch ? (
          <PushProfileDraftView
            projectId={projectId}
            draftId={currentDraftId}
            resources={draftResources}
            canEditProfile={canEditProfile}
            canPublish={canPublish}
            onSectionChange={setDraftSection}
          />
        ) : versionMatch ? (
          <PushProfileVersionView
            projectId={projectId}
            familyId={decodeURIComponent(versionMatch[1])}
            version={Number(versionMatch[2])}
            canEdit={canEditProfile}
            onSectionChange={setDraftSection}
            onProfileNameChange={handleVersionProfileNameChange}
          />
        ) : (
          <div className={styles.emptyState}>
            <h3>Страница профиля не найдена</h3>
            <Button
              as="a"
              href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
            >
              К профилям
            </Button>
          </div>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushProfileWorkspace;
