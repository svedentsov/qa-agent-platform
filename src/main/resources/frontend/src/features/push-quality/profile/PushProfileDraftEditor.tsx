import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
  PushText,
  PushTextarea,
} from '../PushQualityPlatformUi';
import {
  ArrowLeft,
  ChevronDown,
  History,
  Lock,
  Plus,
} from 'lucide-react';
import {
  useQueries,
  useQuery,
} from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { createPortal } from 'react-dom';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { Button } from '../../../components/elements';
import { Modal } from '../../../components/Modal';
import { Popover } from '../../../components/Popover';
import { Tooltip } from '../../../components/Tooltip';
import { SectionNavigation } from '../../../components/toggle-group';
import { useUserStore } from '../../../state/useUserStore';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../../iam/permissions/permissionSelectors';
import { Switch } from '../../../components/controls';
import {
  CHECKBOX_COLUMN_WIDTH,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  type ColumnDef,
  type DataTableGroupingOptions,
  type SortState,
  InlineEditableSelect,
  type InlineEditableSelectOption,
  orderTableData,
} from '../../../components/table';
import {
  SearchInput,
  TableFilterVisibilityControl,
  TableOptionFilterControl,
  TableToolbarButton,
} from '../../../components/table-toolbar';
import { useRouter } from '../../../hooks/useRouter';
import {
  getPushProfileVersion,
  listPushProjectDictionaryVersions,
  type PushProfileCapabilities,
  type PushProfileDraft,
  type PushProfileForm as GeneratedPushProfileForm,
  type PushScoreBandScope,
  type PushProfileVersion,
  type PushProjectDictionaryType,
  type PushScoreThresholdOperator,
} from '../pushProfileApi';
import {
  getPushEvaluator,
  listPushEvaluators,
  type PushEvaluatorSummaryV1,
} from '../pushEvaluatorApi';
import {
  PUSH_PROFILE_ROOT,
  pushProfileErrorMessage,
  pushProfileFamilyHref,
  pushProfileFormErrors,
  pushProfileFormValidation,
  pushProfileWithProject,
} from '../pushProfileModel';
import {
  diffPushProfileForms,
  type PushProfileVersionDiffChange,
} from '../pushProfileVersionDiff';
import { pushProfileKeys } from '../pushProfileQueryKeys';
import { PUSH_QUALITY_COLUMN_LABELS } from '../pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from '../pushQualityQueryKeys';
import { PushDataTable } from '../PushDataTable';
import { PushProfileAuditsPanel } from '../PushProfileAuditsPanel';
import { PushEvaluatorDetailsDrawer } from '../PushEvaluatorDetailsDrawer';
import {
  PushProfileGroupDetailsDrawer,
  type PushProfileGroupDetailsDraft,
} from '../PushProfileGroupDetailsDrawer';
import { PushQualityResizableRailLayout } from '../PushQualityResizableRailLayout';
import { PushScoreCalculationSettings } from '../PushScoreCalculationSettings';
import { PushProfileFormulaOverview } from '../PushProfileFormulaOverview';
import type { FormulaSelection } from '../pushProfileFormulaOverviewModel';
import {
  defaultPushScoreDecisionPolicy as defaultGeneratedPushScoreDecisionPolicy,
  DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
  normalizePushScoreThresholdOperator,
  PUSH_SCORE_THRESHOLD_OPERATOR_LABELS,
  PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS,
  PUSH_SCORE_THRESHOLD_OPERATORS,
  reconcilePushScoreDecisionPolicy as reconcileGeneratedPushScoreDecisionPolicy,
  upsertPushScoreFloorRule,
} from '../pushProfileDecisionPolicy';
import {
  appendPushScoreFormulaGroup,
  buildPushWeightRebalanceProposal,
  pushScoreTopLevelWeightTotal,
  defaultPushScoreFormula,
  PUSH_SCORE_GROUP_LIMIT,
  normalizePushProfileFormForScoring as normalizePushProfileFormForScoringModel,
  pushScoreBandValuesFor,
  upsertPushScoreBandOverride,
  type PushScoreBandBoundaryValues,
  pushScoreFormulaWeightCapacityIssues,
  reconcilePushScoreFormulaPreservingWeights,
  removePushScoreFormulaMemberPreservingWeights,
  hydratePushProfileFormForReadOnly,
  isPushScoreEntityActive,
  type PushProfileFormV2 as PushProfileForm,
  type PushScoreFormulaDefinitionV3 as PushScoreFormulaDefinition,
} from '../pushProfileScoreFormula';
import { usePushProfileDraftResources } from '../usePushProfileResources';
import { usePushProfileDraftCommands } from '../usePushProfileDraftCommands';
import type { FormUpdater } from '../pushProfileDraftCommandState';
import styles from '../PushProfileWorkspace.module.css';

type ProfileCapabilityCode = PushProfileCapabilities['operations'][number]['code'];

export const PUSH_PROFILE_DRAFT_ACTIONS_ID = 'push-profile-draft-navigation-actions';
export const PUSH_PROFILE_VERSION_ACTIONS_ID = 'push-profile-version-navigation-actions';

type WorkspaceDecisionPolicyContext = {
  scoreFormula?: PushScoreFormulaDefinition;
  evaluatorBindings: PushProfileForm['evaluatorBindings'];
};

const defaultPushScoreDecisionPolicy = (
  context?: WorkspaceDecisionPolicyContext,
) => defaultGeneratedPushScoreDecisionPolicy(
  context as unknown as Parameters<typeof defaultGeneratedPushScoreDecisionPolicy>[0],
);

const reconcilePushScoreDecisionPolicy = (
  policy: Parameters<typeof reconcileGeneratedPushScoreDecisionPolicy>[0],
  context: WorkspaceDecisionPolicyContext,
) => reconcileGeneratedPushScoreDecisionPolicy(
  policy,
  context as unknown as Parameters<typeof reconcileGeneratedPushScoreDecisionPolicy>[1],
);

export const PUSH_PROFILE_DRAFT_SECTIONS = [
  { id: 'identity', label: 'Обзор', panelId: 'profile-draft-section-identity' },
  { id: 'groups', label: 'Группы', panelId: 'profile-draft-section-groups' },
  { id: 'checks', label: 'Проверки', panelId: 'profile-draft-section-checks' },
  { id: 'evaluators', label: 'Параметры расчёта', panelId: 'profile-draft-section-evaluators' },
] as const;

export const PROFILE_RAIL_SECTIONS = [
  { id: 'summary', label: 'Сводка', panelId: 'profile-rail-panel-summary' },
  { id: 'formula', label: 'Формула', panelId: 'profile-rail-panel-formula' },
  { id: 'versions', label: 'Версии', panelId: 'profile-rail-panel-versions' },
  { id: 'audits', label: 'Аудиты', panelId: 'profile-rail-panel-audits' },
] as const;

export type ProfileRailSection = (typeof PROFILE_RAIL_SECTIONS)[number]['id'];

export const handleProfileRailTabKeyDown = (
  event: React.KeyboardEvent<HTMLButtonElement>,
  onChange: (section: ProfileRailSection) => void,
) => {
  const tabs = Array.from(
    event.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>('[role="tab"]') ?? [],
  );
  const currentIndex = tabs.indexOf(event.currentTarget);
  if (currentIndex < 0 || tabs.length === 0) return;

  let nextIndex: number | null = null;
  if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
    nextIndex = (currentIndex + 1) % tabs.length;
  } else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
    nextIndex = (currentIndex - 1 + tabs.length) % tabs.length;
  } else if (event.key === 'Home') {
    nextIndex = 0;
  } else if (event.key === 'End') {
    nextIndex = tabs.length - 1;
  }

  if (nextIndex === null) return;
  event.preventDefault();
  const nextTab = tabs[nextIndex];
  nextTab.focus();
  const sectionId = nextTab.dataset.highlightId;
  if (sectionId) onChange(sectionId as ProfileRailSection);
};

const EVALUATOR_TABLE_DESCRIPTION =
  'Выберите проверки и версии, которые войдут в профиль. Настройки каждой проверки берутся из выбранной версии.';

// Both editable profile tables use the same compact boundary-range control.
const PROFILE_BOUNDARIES_COLUMN_WIDTH = 166;

const PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS = {
  groupLabel: 162,
  description: 240,
  enabled: 86,
  participation: 96,
  accountingMode: 110,
  groupAccountingMode: 110,
  // 54px is the measured compact width that keeps an editable percentage
  // legible without creating a gutter between the numeric profile columns.
  weight: 54,
  aggregation: 80,
  hardGate: 104,
  boundaries: PROFILE_BOUNDARIES_COLUMN_WIDTH,
} as const;

// Text columns use a content-first layout: the title grows only until its
// content fits, then the description receives the remaining table width.
// Keeping the other columns in pixel tracks pins them to the right edge.
const PROFILE_GROUP_NAME_COLUMN_WIDTH = 'minmax(162px, max-content)';
const PROFILE_GROUP_DESCRIPTION_COLUMN_WIDTH = 'minmax(240px, 1fr)';
const PROFILE_EVALUATOR_NAME_COLUMN_WIDTH = 'minmax(240px, max-content)';
const PROFILE_EVALUATOR_DESCRIPTION_COLUMN_WIDTH = 'minmax(240px, 1fr)';
// The evaluator ranges are fixed two-decimal labels. Keep this track close to
// their intrinsic content width so the compact table does not carry a second
// empty gutter after the green range.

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

const formatPushScoreThresholdInputValue = (value: number): string => (
  formatPushScoreThreshold(value).replace(',', '.')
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
  return `${Math.round(safeValue).toLocaleString('ru-RU', {
    maximumFractionDigits: 0,
    useGrouping: false,
  })}%`;
};

const formatPushScoreWeightInputValue = (value: number): string => (
  formatPushScoreWeight(value).replace('%', '').replace(',', '.')
);

const parsePushScoreWeight = (value: string): number | null => {
  const normalized = value
    .trim()
    .replace(/\s/g, '')
    .replace('%', '')
    .replace(',', '.');
  if (!normalized || normalized === '.') return null;
  const parsed = Number(normalized);
  if (!Number.isFinite(parsed) || !Number.isInteger(parsed)) return null;
  return Math.min(100, Math.max(0, parsed));
};

export const formatPushEvaluatorCount = (count: number): string => {
  const normalized = Math.max(0, Math.trunc(count));
  const tens = normalized % 100;
  const units = normalized % 10;
  const label = tens >= 11 && tens <= 14
    ? 'проверок'
    : units === 1
      ? 'проверка'
      : units >= 2 && units <= 4
        ? 'проверки'
        : 'проверок';
  return `${normalized} ${label}`;
};

const formatPushScoreGroupParticipationLabel = (participatesInCalculation: boolean): string => (
  participatesInCalculation ? 'Учитывается' : 'Не учитывается'
);

/**
 * The tables route ordinary wheel gestures to the page when their viewport is
 * scrollable. Intercept a focused numeric editor during the capture phase so
 * the configured numeric step wins before the table can consume the gesture.
 */
const nextPushScoreWheelValue = (
  event: React.WheelEvent<HTMLInputElement>,
  minimum: number,
  maximum: number,
  step: number,
): number | null => {
  const input = event.currentTarget;
  if (
    input.disabled
    || input.ownerDocument.activeElement !== input
    || event.ctrlKey
    || event.metaKey
    || event.shiftKey
    || event.deltaY === 0
    || Math.abs(event.deltaX) > Math.abs(event.deltaY)
  ) return null;

  event.preventDefault();
  event.stopPropagation();

  const current = Number(input.value);
  if (!Number.isFinite(current)) return null;

  const candidate = current + (event.deltaY < 0 ? step : -step);
  const clamped = Math.min(maximum, Math.max(minimum, candidate));
  return Math.round(clamped * 1_000_000) / 1_000_000;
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
        type={isEditing ? 'number' : 'text'}
        inputMode="numeric"
        min={0}
        max={1}
        step={0.01}
        aria-label={thresholdAriaLabel}
        value={draftValue}
        disabled={disabled}
        onFocus={() => {
          setIsEditing(true);
          setDraftValue(formatPushScoreThresholdInputValue(minimumScore));
        }}
        onWheelCapture={event => {
          const next = nextPushScoreWheelValue(event, 0, 1, 0.01);
          if (next === null) return;
          setDraftValue(formatPushScoreThresholdInputValue(next));
          onMinimumScoreChange(next);
        }}
        onChange={(_, data) => {
          setDraftValue(data.value);
          const parsed = parsePushScoreThreshold(data.value);
          if (parsed !== null) onMinimumScoreChange(parsed);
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

const PushScoreEnabledCell = ({
  enabled,
  disabled = false,
  ariaLabel,
  title,
  onEnabledChange,
}: {
  enabled: boolean;
  disabled?: boolean;
  ariaLabel: string;
  title: string;
  onEnabledChange: (enabled: boolean) => void;
}) => (
  <div
    className={`${styles.blockingCell} ${styles.enabledStatusCell}`}
    data-table-cell-control="true"
    title={title}
  >
    <button
      type="button"
      className={styles.tableStatusTextToggle}
      aria-label={ariaLabel}
      aria-pressed={enabled}
      disabled={disabled}
      title={title}
      onClick={event => {
        event.stopPropagation();
        onEnabledChange(!enabled);
      }}
    >
      <TableStatusBadge
        tone={enabled ? 'info' : 'neutral'}
        title={enabled ? 'Включена' : 'Выключена'}
      >
        {enabled ? 'Включена' : 'Выключена'}
      </TableStatusBadge>
    </button>
  </div>
);

type PushScoreBoundaryField = keyof PushScoreBandBoundaryValues;
type PushScoreBoundariesEditorMode = 'inline' | 'popover';
type PushScoreBoundaryEditorField = {
  key: PushScoreBoundaryField;
  tone: Extract<TableStatusTone, 'success' | 'warning' | 'danger'>;
  label: string;
};

const formatPushScoreBoundaryRange = (
  values: PushScoreBandBoundaryValues,
  field: PushScoreBoundaryField,
): string => {
  switch (field) {
    case 'redLowerInclusive':
      return values.redLowerInclusive === 0
        ? `<${formatPushScoreThreshold(values.yellowLowerInclusive)}`
        : `${formatPushScoreThreshold(values.redLowerInclusive)}-${formatPushScoreThreshold(values.yellowLowerInclusive)}`;
    case 'yellowLowerInclusive':
      return `${formatPushScoreThreshold(values.yellowLowerInclusive)}-${formatPushScoreThreshold(values.greenLowerInclusive)}`;
    case 'greenLowerInclusive':
      return `≥${formatPushScoreThreshold(values.greenLowerInclusive)}`;
  }
};

const PUSH_SCORE_BOUNDARY_FIELDS: PushScoreBoundaryEditorField[] = [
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

const PUSH_SCORE_TRANSITION_BOUNDARY_FIELDS: Array<{
  key: Exclude<PushScoreBoundaryField, 'redLowerInclusive'>;
  tone: Extract<TableStatusTone, 'success' | 'warning'>;
  label: string;
}> = [
  {
    key: 'yellowLowerInclusive',
    tone: 'warning',
    label: 'Граница жёлтой зоны',
  },
  {
    key: 'greenLowerInclusive',
    tone: 'success',
    label: 'Граница зелёной зоны',
  },
];

const PUSH_SCORE_POPOVER_TRANSITION_FIELDS: readonly PushScoreBoundaryEditorField[] =
  PUSH_SCORE_TRANSITION_BOUNDARY_FIELDS;

const pushScoreBoundaryLimits = (
  values: PushScoreBandBoundaryValues,
  field: PushScoreBoundaryField,
) => {
  const fieldIndex = PUSH_SCORE_BOUNDARY_FIELDS.findIndex(candidate => candidate.key === field);
  const previousField = PUSH_SCORE_BOUNDARY_FIELDS[fieldIndex - 1];
  const nextField = PUSH_SCORE_BOUNDARY_FIELDS[fieldIndex + 1];
  return {
    minimum: previousField ? values[previousField.key] : 0,
    maximum: nextField ? values[nextField.key] : 0.99,
  };
};

const isValidPushScoreBoundaryValues = (
  values: PushScoreBandBoundaryValues,
): boolean => values.redLowerInclusive >= 0
  && values.redLowerInclusive < values.yellowLowerInclusive
  && values.yellowLowerInclusive < values.greenLowerInclusive
  && values.greenLowerInclusive < 1;

const PushScoreBoundariesCell = ({
  values,
  disabled = false,
  muted = false,
  label,
  title,
  displayRanges = false,
  editorMode = 'inline',
  popoverFields = PUSH_SCORE_POPOVER_TRANSITION_FIELDS,
  onChange,
}: {
  values: PushScoreBandBoundaryValues;
  disabled?: boolean;
  muted?: boolean;
  label: string;
  title?: string;
  displayRanges?: boolean;
  editorMode?: PushScoreBoundariesEditorMode;
  popoverFields?: readonly PushScoreBoundaryEditorField[];
  onChange: (values: PushScoreBandBoundaryValues) => void;
}) => {
  const [draftValues, setDraftValues] = useState(() => ({
    redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
    yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
    greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
  }));
  const [editingField, setEditingField] = useState<PushScoreBoundaryField | null>(null);
  const [popoverEditorOpen, setPopoverEditorOpen] = useState(false);
  const popoverEditorTriggerRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (editingField !== null || popoverEditorOpen) return;
    setDraftValues({
      redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
      yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
      greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
    });
  }, [editingField, popoverEditorOpen, values]);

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

  const openPopoverEditor = () => {
    if (disabled) return;
    setDraftValues({
      redLowerInclusive: formatPushScoreThresholdInputValue(values.redLowerInclusive),
      yellowLowerInclusive: formatPushScoreThresholdInputValue(values.yellowLowerInclusive),
      greenLowerInclusive: formatPushScoreThresholdInputValue(values.greenLowerInclusive),
    });
    setPopoverEditorOpen(true);
  };

  const closePopoverEditor = () => {
    setPopoverEditorOpen(false);
  };

  const resetPopoverDraft = () => setDraftValues({
    redLowerInclusive: formatPushScoreThresholdInputValue(values.redLowerInclusive),
    yellowLowerInclusive: formatPushScoreThresholdInputValue(values.yellowLowerInclusive),
    greenLowerInclusive: formatPushScoreThresholdInputValue(values.greenLowerInclusive),
  });

  const commitPopoverField = (field: PushScoreBoundaryField) => {
    const parsed = parsePushScoreThreshold(draftValues[field]);
    if (parsed === null) {
      resetPopoverDraft();
      return;
    }
    const next = { ...values, [field]: parsed };
    if (!isValidPushScoreBoundaryValues(next)) {
      resetPopoverDraft();
      return;
    }
    onChange(next);
    setDraftValues(current => ({
      ...current,
      [field]: formatPushScoreThresholdInputValue(parsed),
    }));
  };

  if (editorMode === 'popover') {
    return (
      <div
        data-table-cell-control="true"
        data-table-boundaries-cell="true"
        data-table-boundaries-editor-mode="popover"
        data-table-boundaries-muted={muted || undefined}
        title={title}
        aria-label={label}
      >
        <Popover
          triggerRef={popoverEditorTriggerRef}
          isOpen={popoverEditorOpen}
          onClose={closePopoverEditor}
          position="bottom-start"
          ariaLabel={`Настройка ${label}`}
          trigger={(
            <button
              ref={popoverEditorTriggerRef}
              type="button"
              disabled={disabled}
              data-table-boundaries-trigger="true"
              aria-label={`Настроить ${label}`}
              onClick={event => {
                event.stopPropagation();
                openPopoverEditor();
              }}
            >
              {PUSH_SCORE_BOUNDARY_FIELDS.map(field => (
                <TableStatusBadge
                  key={field.key}
                  tone={field.tone}
                  data-table-boundaries-badge="true"
                  data-boundary-tone={field.tone}
                >
                  <span data-table-boundaries-value="true">
                    {formatPushScoreBoundaryRange(values, field.key)}
                  </span>
                </TableStatusBadge>
              ))}
            </button>
          )}
        >
          <div
            data-table-boundaries-editor="true"
            data-table-boundaries-editor-columns={popoverFields.length}
          >
            {popoverFields.map(field => {
              const { minimum, maximum } = pushScoreBoundaryLimits(values, field.key);
              return (
                <label data-table-boundaries-editor-field="true" key={field.key}>
                  <span>{field.label}</span>
                  <PushInput
                    size="small"
                    type="number"
                    inputMode="decimal"
                    min={minimum}
                    max={maximum}
                    step={0.01}
                    aria-label={`${field.label} ${label}`}
                    value={draftValues[field.key]}
                    disabled={disabled}
                    data-table-boundaries-input="true"
                    onWheelCapture={event => {
                      const nextValue = nextPushScoreWheelValue(
                        event,
                        minimum,
                        maximum,
                        0.01,
                      );
                      if (nextValue === null) return;
                      const next = { ...values, [field.key]: nextValue };
                      if (!isValidPushScoreBoundaryValues(next)) return;
                      setDraftValues(current => ({
                        ...current,
                        [field.key]: formatPushScoreThresholdInputValue(nextValue),
                      }));
                      onChange(next);
                    }}
                    onChange={(_, data) => {
                      const parsed = parsePushScoreThreshold(data.value);
                      if (parsed === null) {
                        setDraftValues(current => ({ ...current, [field.key]: data.value }));
                        return;
                      }
                      const next = { ...values, [field.key]: parsed };
                      if (!isValidPushScoreBoundaryValues(next)) {
                        setDraftValues(current => ({
                          ...current,
                          [field.key]: formatPushScoreThresholdInputValue(values[field.key]),
                        }));
                        return;
                      }
                      setDraftValues(current => ({ ...current, [field.key]: data.value }));
                      onChange(next);
                    }}
                    onBlur={() => commitPopoverField(field.key)}
                  />
                </label>
              );
            })}
          </div>
        </Popover>
      </div>
    );
  }

  return (
    <div
      data-table-cell-control="true"
      data-table-boundaries-cell="true"
      data-table-boundaries-editor-mode="inline"
      data-table-boundaries-muted={muted || undefined}
      title={title}
      aria-label={label}
    >
      {PUSH_SCORE_BOUNDARY_FIELDS.map(field => {
        const { minimum, maximum } = pushScoreBoundaryLimits(values, field.key);
        const displayValue = displayRanges && editingField === null
          ? formatPushScoreBoundaryRange(values, field.key)
          : draftValues[field.key];

        return (
          <div data-table-boundaries-item="true" key={field.key}>
            <TableStatusBadge
              tone={field.tone}
              data-table-boundaries-badge="true"
              data-boundary-tone={field.tone}
            >
              <PushInput
                size="small"
                type={editingField === field.key ? 'number' : 'text'}
                inputMode="decimal"
                min={minimum}
                max={maximum}
                step={0.01}
                aria-label={`${field.label} ${label}`}
                value={displayValue}
                disabled={disabled}
                data-table-boundaries-input="true"
                onFocus={() => {
                  setEditingField(field.key);
                  setDraftValues(current => ({
                    ...current,
                    [field.key]: formatPushScoreThresholdInputValue(values[field.key]),
                  }));
                }}
                onWheelCapture={event => {
                  const nextValue = nextPushScoreWheelValue(
                    event,
                    minimum,
                    maximum,
                    0.01,
                  );
                  if (nextValue === null) return;
                  const next = { ...values, [field.key]: nextValue };
                  if (!isValidPushScoreBoundaryValues(next)) return;
                  setDraftValues(current => ({
                    ...current,
                    [field.key]: formatPushScoreThresholdInputValue(nextValue),
                  }));
                  onChange(next);
                }}
                onChange={(_, data) => {
                  const parsed = parsePushScoreThreshold(data.value);
                  if (parsed === null) {
                    setDraftValues(current => ({ ...current, [field.key]: data.value }));
                    return;
                  }
                  const next = { ...values, [field.key]: parsed };
                  if (!isValidPushScoreBoundaryValues(next)) {
                    setDraftValues(current => ({
                      ...current,
                      [field.key]: formatPushScoreThresholdInputValue(values[field.key]),
                    }));
                    return;
                  }
                  setDraftValues(current => ({ ...current, [field.key]: data.value }));
                  onChange(next);
                }}
                onBlur={() => {
                  commitField(field.key);
                  setEditingField(null);
                }}
              />
            </TableStatusBadge>
          </div>
        );
      })}
    </div>
  );
};


const PushScoreWeightCell = ({
  value,
  disabled = false,
  tone,
  ariaLabel,
  title,
  onChange,
}: {
  value: number;
  disabled?: boolean;
  tone?: 'success' | 'danger';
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
        className={`${styles.weightCellInput} ${styles.weightTone}`}
        data-tone={tone}
        size="small"
        type={isEditing ? 'number' : 'text'}
        inputMode="decimal"
        min={0}
        max={100}
        step={1}
        aria-label={ariaLabel}
        value={draftValue}
        disabled={disabled}
        onFocus={event => {
          setIsEditing(true);
          setDraftValue(formatPushScoreWeightInputValue(value));
          event.currentTarget.select();
        }}
        onWheelCapture={event => {
          const next = nextPushScoreWheelValue(event, 0, 100, 1);
          if (next === null) return;
          setDraftValue(formatPushScoreWeightInputValue(next));
          onChange(next);
        }}
        onChange={(_, data) => {
          setDraftValue(data.value);
          const parsed = parsePushScoreWeight(data.value);
          if (parsed !== null) onChange(parsed);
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
  form: Parameters<typeof normalizePushProfileFormForScoringModel>[0]
    | PushProfileForm,
): PushProfileForm => {
  try {
    return normalizePushProfileFormForScoringModel(
      form as Parameters<typeof normalizePushProfileFormForScoringModel>[0],
    );
  } catch {
    // Keep an over-capacity draft renderable so the validation panel can
    // explain the limit and let the user recover it in the editor.
    return hydratePushProfileFormForReadOnly(
      form as Parameters<typeof normalizePushProfileFormForScoringModel>[0],
    );
  }
};

export const pushProfileFormValidationForEditor = (
  form: PushProfileForm,
): ReturnType<typeof pushProfileFormValidation> => pushProfileFormValidation(form);

const pushProfileFormErrorsForEditor = (form: PushProfileForm): string[] => (
  pushProfileFormErrors(form)
);

export type PushProfileDraftSection = (typeof PUSH_PROFILE_DRAFT_SECTIONS)[number]['id'];

export const profileDraftSectionFromHash = (hash: string): PushProfileDraftSection => {
  const panelId = hash.replace(/^#/, '');
  return PUSH_PROFILE_DRAFT_SECTIONS.find((item) => item.panelId === panelId)?.id
    ?? 'identity';
};

export const scrollProfileDraftSection = (
  panelId: string,
  behavior: ScrollBehavior = 'auto',
  onComplete?: () => void,
): (() => void) => {
  const target = document.getElementById(panelId);
  if (!target) {
    onComplete?.();
    return () => {};
  }

  const workspace = target.closest<HTMLElement>(
    '[data-push-profile-v1-ui][data-push-quality-scroll-container="true"]',
  ) ?? target.closest<HTMLElement>('[data-push-profile-v1-ui]');
  const rail = target.closest<HTMLElement>(
    '[data-push-quality-scroll-region="summary"]',
  );
  const railOwnsScroll = Boolean(
    rail
    && (
      window.getComputedStyle(rail).position === 'sticky'
      || rail.scrollHeight > rail.clientHeight + 1
    ),
  );
  const container = railOwnsScroll ? rail : workspace;
  if (!container) {
    onComplete?.();
    return () => {};
  }

  const containerBounds = container.getBoundingClientRect();
  const targetBounds = target.getBoundingClientRect();
  const top = Math.min(
    Math.max(0, container.scrollHeight - container.clientHeight),
    Math.max(0, container.scrollTop + targetBounds.top - containerBounds.top - 8),
  );
  const resolvedBehavior = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
    ? 'auto'
    : behavior;
  let completed = false;
  const complete = () => {
    if (completed) return;
    completed = true;
    container.removeEventListener('scrollend', handleScrollEnd);
    container.removeEventListener('wheel', complete);
    container.removeEventListener('touchstart', complete);
    container.removeEventListener('pointerdown', complete);
    container.removeEventListener('keydown', handleScrollKey);
    onComplete?.();
  };
  const handleScrollEnd = () => {
    // A superseded animation can emit scrollend after a new click. Only the
    // current destination may release its selection lock.
    if (Math.abs(container.scrollTop - top) <= 1) complete();
  };
  const handleScrollKey = (event: KeyboardEvent) => {
    if (['ArrowUp', 'ArrowDown', 'PageUp', 'PageDown', 'Home', 'End', ' '].includes(event.key)) {
      complete();
    }
  };
  if (onComplete) {
    container.addEventListener('scrollend', handleScrollEnd, { passive: true });
    container.addEventListener('wheel', complete, { passive: true });
    container.addEventListener('touchstart', complete, { passive: true });
    container.addEventListener('pointerdown', complete, { passive: true });
    container.addEventListener('keydown', handleScrollKey);
  }
  if (typeof container.scrollTo === 'function') {
    container.scrollTo({ top, behavior: resolvedBehavior });
  } else {
    container.scrollTop = top;
  }
  // No scrollend is emitted when already at the destination (or when the
  // whole section fits in the viewport).
  if (resolvedBehavior !== 'smooth' || Math.abs(container.scrollTop - top) <= 1) complete();
  return complete;
};

export const capabilityAllowed = (
  capabilities: PushProfileCapabilities,
  code: ProfileCapabilityCode,
): boolean => capabilities.operations.some(
  (operation) => operation.code === code && operation.allowed,
);

export const formatDate = (value: string): string => new Date(value).toLocaleString(
  'ru-RU',
  { dateStyle: 'medium', timeStyle: 'short' },
);

const displayVersionNumber = (value: string): string => (
  value.match(/(\d+)\s*$/)?.[1] ?? value
);

type EvaluatorGroupingMode = 'none' | 'family' | 'selection';
type EvaluatorFilterKey = 'status' | 'accountingMode' | 'aggregation' | 'hardGate' | 'formulaCheck';
type EvaluatorToggleFilter = 'ENABLED' | 'DISABLED';
type EvaluatorAggregationFilter = PushScoreFormulaDefinition['evaluatorWeights'][number]['aggregation'];

const PUSH_SCORE_ACCOUNTING_MODE = {
  EXCLUDED: '__push-score-excluded__',
  STANDALONE: '__push-score-standalone__',
} as const;

const formatPushScoreAccountingModeLabel = (
  value: string,
  scoreGroupLabels: ReadonlyMap<string, string>,
): string => {
  if (value === PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED) return 'Не учитывается';
  if (value === PUSH_SCORE_ACCOUNTING_MODE.STANDALONE) return 'Учитывается';
  const groupLabel = scoreGroupLabels.get(value);
  return groupLabel ? `${groupLabel} (группа)` : value;
};

const PROFILE_EVALUATORS_GROUPING_STORAGE_KEY =
  'push-profile-draft-evaluators-grouping';

const DEFAULT_EVALUATOR_FILTER_VISIBILITY: Record<
EvaluatorFilterKey,
boolean
> = {
  status: true,
  accountingMode: true,
  aggregation: true,
  hardGate: true,
  formulaCheck: true,
};

const isEvaluatorFilterKey = (key: string): key is EvaluatorFilterKey => (
  key === 'status'
  || key === 'accountingMode'
  || key === 'aggregation'
  || key === 'hardGate'
  || key === 'formulaCheck'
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

export const statusLabel = (status: string): string => ({
  DRAFT: 'Черновик',
  PUBLISHED: 'Опубликован',
  RETIRED: 'Выведен из использования',
  ABANDONED: 'Черновик отменён',
  DIRTY: 'Изменения не проверены',
  VALID: 'Можно публиковать',
  INVALID: 'Требуются исправления',
}[status] ?? status);

export const statusTone = (status: string): PushStatusTone => ({
  DRAFT: 'warning',
  PUBLISHED: 'success',
  RETIRED: 'neutral',
  ABANDONED: 'neutral',
  DIRTY: 'warning',
  VALID: 'success',
  INVALID: 'danger',
}[status] as PushStatusTone | undefined) ?? 'neutral';

export const tableStatusTone = (status: string): TableStatusTone => {
  const tone = statusTone(status);
  if (tone === 'brand') return 'accent';
  if (tone === 'informative') return 'info';
  return tone;
};

export const ProfileLoading = ({ label = 'Загружаем профили…' }) => (
  <PushPageState kind="loading" title={label} />
);

export const ProfileError = ({ error, onRetry }: { error: unknown; onRetry?: () => void }) => (
  <PushPageState
    kind="error"
    title="Не удалось загрузить данные профилей"
    description={pushProfileErrorMessage(error)}
    actionLabel={onRetry ? 'Повторить загрузку' : undefined}
    onAction={onRetry}
  />
);

export const decodePushProfileRouteSegment = (value: string): string => {
  try {
    const decoded = decodeURIComponent(value);
    return decoded.includes('/') ? '' : decoded;
  } catch {
    return '';
  }
};

export const immutableProfileUpdate: FormUpdater = () => undefined;

// Lock configuration controls only; searching, filtering, selection and
// opening details remain available when viewing an immutable publication.
const profileColumnsForMode = <T,>(columns: ColumnDef<T>[], readOnly: boolean): ColumnDef<T>[] => (
  readOnly ? columns.map(column => {
    const render = column.render;
    if (!render || ['checkbox', 'label', 'description', 'evaluatorCount'].includes(column.key)) return column;
    return {
      ...column,
      render: item => (
        <fieldset className={styles.readOnlyCell} data-table-cell-control="true" disabled>
          {render(item, column)}
        </fieldset>
      ),
    };
  }) : columns
);

type ProfileEvaluatorRow = Pick<PushEvaluatorSummaryV1,
  'evaluatorCode' | 'label' | 'description' | 'familyCode' | 'requiredReferenceTypes'
> & {
  lifecycleState: PushEvaluatorSummaryV1['lifecycleState'] | null;
  versionRef: Pick<PushEvaluatorSummaryV1['versionRef'], 'evaluatorVersionId'>;
};
export type VersionProfileTitle = { routeKey: string; name: string };

const emptyPushProfileForm = (
  preset: GeneratedPushProfileForm['preset'],
): GeneratedPushProfileForm => ({
  schemaVersion: 'push-evaluation-profile-v1',
  name: '',
  description: null,
  preset,
  evaluatorBindings: [],
});

const profileVersionDiffChangeLabel: Record<PushProfileVersionDiffChange, string> = {
  ADDED: 'Добавлено',
  REMOVED: 'Удалено',
  MODIFIED: 'Изменено',
};

const PushScoreWeightRepairNotice = ({
  formula,
  update,
  evaluatorLabels,
}: {
  formula: PushScoreFormulaDefinition;
  update: FormUpdater;
  evaluatorLabels?: ReadonlyMap<string, string>;
}) => {
  const weightCapacityIssues = useMemo(
    () => pushScoreFormulaWeightCapacityIssues(formula),
    [formula],
  );
  const rebalanceProposal = useMemo(
    () => buildPushWeightRebalanceProposal(formula),
    [formula],
  );

  if (weightCapacityIssues.length > 0) {
    return (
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
    );
  }
  if (!rebalanceProposal) return null;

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
          Учитываются только включённые элементы, выбранные для расчёта.
          Неактивные веса сохраняются; подтвердите изменения ниже, чтобы
          распределить активный бюджет до 100%.
        </p>
      </div>
      <ul className={styles.weightRepairDiff} aria-label="Изменения весов">
        {rebalanceProposal.changes.map((change) => {
          const groupId = change.scope === 'GROUP' ? change.id : change.groupId;
          const groupLabel = groupId
            ? formula.groups.find(group => group.groupId === groupId)?.label
              ?? 'Без названия'
            : null;
          const changeLabel = change.scope === 'GROUP'
            ? `Группа ${groupLabel}`
            : `${evaluatorLabels?.get(change.id) ?? 'Проверка'}${groupLabel
              ? ` (${groupLabel})`
              : ''}`;
          return (
            <li key={`${change.scope}:${change.groupId ?? ''}:${change.id}`}>
              <span className={styles.weightRepairChangeLabel}>{changeLabel}</span>
              <span className={styles.weightRepairChangeValue}>{change.from}% → {change.to}%</span>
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
        Применить все
      </Button>
    </div>
  );
};

export const ProfileIdentityPanel = ({
  form,
  update,
  validation,
  readOnly = false,
}: {
  form: PushProfileForm;
  update: FormUpdater;
  validation: ReturnType<typeof pushProfileFormValidation>;
  readOnly?: boolean;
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
          readOnly={readOnly}
          onChange={(_, data) => update((current) => ({ ...current, name: data.value }))}
        />
      </PushField>
      <PushField label="Описание">
        <PushTextarea
          value={form.description ?? ''}
          maxLength={1000}
          readOnly={readOnly}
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

export const ProfileFormulaRailPanel = ({
  form,
  labels,
  selection,
  onSelectionChange,
  selectionNotice,
  readOnly = false,
}: {
  form: PushProfileForm;
  labels: ReadonlyMap<string, string>;
  selection: FormulaSelection;
  onSelectionChange: (selection: FormulaSelection) => void;
  selectionNotice?: string;
  readOnly?: boolean;
}) => (
  <section
    id="profile-rail-panel-formula"
    role="tabpanel"
    className={`${styles.draftSummarySection} ${styles.formulaRailPanel}`}
    aria-labelledby="profile-rail-tab-formula"
  >
    <PushProfileFormulaOverview
      form={form}
      labels={labels}
      selection={selection}
      onSelectionChange={onSelectionChange}
      readOnly={readOnly}
    />
    {selectionNotice && <p role="status">{selectionNotice}</p>}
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
  evaluator: ProfileEvaluatorRow;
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
    enabled: Boolean(value || evaluator.versionRef.evaluatorVersionId),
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
          ? `v${displayVersionNumber(selectedVersion.policyVersion)}`
          : currentValue ? 'Сохранённая версия' : 'Выберите версию';
        return <TableStatusBadge tone={currentValue ? 'info' : 'neutral'} title={currentValue}>{label}</TableStatusBadge>;
      }}
    />
  );
};

type FormulaGroup = PushScoreFormulaDefinition['groups'][number];
type FormulaMember = PushScoreFormulaDefinition['evaluatorWeights'][number];

const sortFormulaGroupsByLabel = (groups: readonly FormulaGroup[]): FormulaGroup[] => (
  [...groups].sort((left, right) => (
    left.label.localeCompare(right.label, 'ru-RU', { sensitivity: 'base' })
      || left.groupId.localeCompare(right.groupId)
  ))
);

type GroupTableFilterKey = 'enabled' | 'hardGate' | 'group';
type GroupTableFilterValue = 'ALL' | 'ENABLED' | 'DISABLED';

type GroupTableSettings = {
  description: string;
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
  group: true,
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
  thresholdOperator,
  minimumScore,
  hardGate: false,
});

const PushProfileGroupsTable = ({
  formula,
  groups,
  settings,
  evaluatorCountsByGroup,
  formulaSelection,
  onFormulaSelectionChange,
  onVisibleCountChange,
  onSettingsChange,
  onGroupChange,
  onBoundariesChange,
  onGroupCountClick,
  onGroupClick,
  onDeleteGroup,
  paginationTarget,
  readOnly = false,
}: {
  formula: PushScoreFormulaDefinition;
  groups: FormulaGroup[];
  settings: Record<string, GroupTableSettings>;
  evaluatorCountsByGroup: ReadonlyMap<string, number>;
  formulaSelection: FormulaSelection;
  onFormulaSelectionChange: (selection: FormulaSelection) => void;
  onVisibleCountChange: (count: number) => void;
  onSettingsChange: (groupId: string, patch: Partial<GroupTableSettings>) => void;
  onGroupChange: (
    groupId: string,
    patch: Partial<Pick<FormulaGroup, 'label' | 'weight' | 'aggregation' | 'participatesInCalculation' | 'enabled'>>,
  ) => void;
  onBoundariesChange: (
    groupId: string,
    values: PushScoreBandBoundaryValues,
  ) => void;
  onGroupCountClick: (groupId: string) => void;
  onGroupClick: (group: GroupTableRow) => void;
  onDeleteGroup: (group: GroupTableRow) => void;
  paginationTarget?: HTMLElement | null;
  readOnly?: boolean;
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
  const sortState = sortStates[0] ?? { field: 'label', desc: false };
  const selectedGroupId = formulaSelection?.kind === 'GROUP'
    ? formulaSelection.groupId
    : formulaSelection?.kind === 'EVALUATOR'
      ? formula.evaluatorWeights.find(member => (
        member.evaluatorCode === formulaSelection.evaluatorCode
      ))?.groupId ?? null
      : null;
  const evaluatorWeightSumsByGroup = useMemo(() => {
    const sums = new Map<string, number>();
    formula.evaluatorWeights.forEach(member => {
      if (!member.groupId || !isPushScoreEntityActive(member)) return;
      sums.set(member.groupId, (sums.get(member.groupId) ?? 0) + member.weight);
    });
    return sums;
  }, [formula.evaluatorWeights]);
  const topLevelWeightTotal = pushScoreTopLevelWeightTotal(formula);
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
      if (formulaSelection && row.groupId !== selectedGroupId) return false;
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
  }, [enabledFilter, formulaSelection, hardGateFilter, rows, search, selectedGroupId]);
  useEffect(() => {
    onVisibleCountChange(visibleRows.length);
  }, [onVisibleCountChange, visibleRows.length]);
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
  const groupFilterOptions = useMemo(() => groups.map(group => ({
    value: group.groupId,
    label: group.label,
    count: 1,
    countTone: 'info' as const,
  })), [groups]);
  const groupFilterVisible = filterVisibility.group || selectedGroupId !== null;
  const activeFilterCount = Number(enabledFilter !== 'ALL')
    + Number(hardGateFilter !== 'ALL')
    + Number(selectedGroupId !== null);
  const clearAllFilters = () => {
    setEnabledFilter('ALL');
    setHardGateFilter('ALL');
    onFormulaSelectionChange(null);
  };
  const handleFilterVisibilityChange = (key: string, visible: boolean) => {
    if (key !== 'enabled' && key !== 'hardGate' && key !== 'group') return;
    const filterKey = key as GroupTableFilterKey;
    setFilterVisibility(current => ({ ...current, [filterKey]: visible }));
    if (!visible) {
      if (filterKey === 'enabled') setEnabledFilter('ALL');
      if (filterKey === 'hardGate') setHardGateFilter('ALL');
      if (filterKey === 'group') onFormulaSelectionChange(null);
    }
  };
  const handleSort = (field: string) => {
    if (!['label', 'description', 'evaluatorCount', 'status', 'participation', 'weight', 'aggregation', 'boundaries', 'hardGate']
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
        <button
          type="button"
          className={styles.profileNameLink}
          title={row.label}
          onClick={event => {
            event.stopPropagation();
            onGroupClick(row);
          }}
        >
          {row.label}
        </button>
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
        <span className={styles.profileDescription} title={row.description}>
          {row.description}
        </span>
      ),
    },
    {
      key: 'evaluatorCount',
      label: 'Проверок',
      headerTooltip: 'Количество проверок в группе и сумма их весов. Нажмите, чтобы показать проверки группы.',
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
        const weightSum = evaluatorWeightSumsByGroup.get(row.groupId) ?? 0;
        const weightSumLabel = formatPushScoreWeight(weightSum);
        const invalidWeightSum = row.enabled
          && row.participatesInCalculation !== false
          && weightSum !== 100;
        const summaryLabel = `${count} (${weightSumLabel})`;
        return (
          <button
            type="button"
            className={`${styles.groupTableCountLink} ${styles.groupChecksSummary}`}
            data-table-cell-control="true"
            data-button-height="auto"
            aria-label={`Показать проверки группы «${row.label}»: ${summaryLabel}`}
            title={`Показать проверки группы «${row.label}»: ${summaryLabel}`}
            onClick={event => {
              event.stopPropagation();
              onGroupCountClick(row.groupId);
            }}
          >
            <span>{count}</span>
            <span className={styles.groupChecksSummaryValue}>
              <span aria-hidden="true">(</span>
              <span
                data-group-weight-sum="true"
                data-tone={invalidWeightSum ? 'danger' : undefined}
                className={invalidWeightSum ? styles.groupWeightSumInvalid : undefined}
              >
                {weightSumLabel}
              </span>
              <span aria-hidden="true">)</span>
            </span>
          </button>
        );
      },
    },
    {
      key: 'status',
      label: 'Статус',
      headerTooltip: 'Включает или выключает группу. Выключенная группа не участвует в настройке расчёта, но сохраняет свои параметры.',
      ...TABLE_STATUS_COLUMN_PRESET,
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.enabled}px`,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.enabled,
      sortable: true,
      visible: true,
      order: 4,
      sortValue: row => Number(row.enabled),
      render: row => (
        <PushScoreEnabledCell
          enabled={row.enabled}
          disabled={readOnly}
          ariaLabel={`Статус — группа «${row.label}»: ${row.enabled ? 'Включена' : 'Выключена'}`}
          title={row.enabled ? 'Выключить группу' : 'Включить группу'}
          onEnabledChange={enabled => onGroupChange(row.groupId, { enabled })}
        />
      ),
    },
    {
      key: 'participation',
      label: 'Способ учёта',
      headerTooltip: 'Определяет, как группа влияет на аудит: учитывается в расчёте или не учитывается. Вне расчёта её вес и цветовые пороги не используются. Блокирующее правило можно настроить заранее, но сервер применяет его только к учитываемой группе. Выключенная группа недоступна для настройки.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.groupAccountingMode}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.groupAccountingMode,
      sortable: true,
      visible: true,
      order: 5,
      sortValue: row => formatPushScoreGroupParticipationLabel(row.participatesInCalculation),
      render: row => {
        const accountingModeLabel = formatPushScoreGroupParticipationLabel(
          row.participatesInCalculation,
        );
        return (
          <div
            className={styles.tableAccountingModeValue}
            data-table-cell-control="true"
          >
            <button
              type="button"
              className={styles.tableStatusTextToggle}
              aria-label={`Способ учёта группы «${row.label}»: ${accountingModeLabel.toLocaleLowerCase('ru')}`}
              aria-pressed={row.participatesInCalculation}
              disabled={readOnly || !row.enabled}
              title={!row.enabled
                ? 'Включите группу, чтобы выбрать способ учёта.'
                : row.participatesInCalculation
                  ? 'Исключить группу из расчёта.'
                  : 'Учитывать группу в расчёте.'}
              onClick={event => {
                event.stopPropagation();
                onGroupChange(row.groupId, {
                  participatesInCalculation: !row.participatesInCalculation,
                });
              }}
            >
              <TableStatusBadge tone={row.participatesInCalculation ? 'info' : 'neutral'}>
                {accountingModeLabel}
              </TableStatusBadge>
            </button>
          </div>
        );
      },
    },
    {
      key: 'weight',
      label: 'Вес',
      headerTooltip: 'Доля итоговой оценки, выделенная группе. Самостоятельные проверки получают свою долю итоговой оценки отдельно от групп. Сумма весов групп и самостоятельных проверок должна быть 100%; при отклонении значение подсвечивается красным.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.weight}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.weight,
      sortable: true,
      visible: true,
      order: 6,
      align: 'left',
      sortValue: row => row.enabled && row.participatesInCalculation ? row.weight : null,
      render: row => {
        if (!row.enabled || !row.participatesInCalculation) {
          return <PushText size={300}>—</PushText>;
        }
        const tone = topLevelWeightTotal !== 100 ? 'danger' : undefined;
        return (
          <PushScoreWeightCell
            value={row.weight}
            tone={tone}
            ariaLabel={`Вес группы «${row.label}»`}
            disabled={readOnly}
            onChange={weight => onGroupChange(row.groupId, { weight })}
          />
        );
      },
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
      order: 7,
      sortValue: row => GROUP_AGGREGATION_LABELS[row.aggregation],
      render: row => {
        const isExcluded = !row.participatesInCalculation;
        const isBlockingExcludedGroup = row.enabled && isExcluded && row.hardGate;
        return (
          <InlineEditableSelect
            value={row.aggregation}
            options={AGGREGATION_OPTIONS}
            isPill
            tableCellControl
            ariaLabel={`Агрегация группы «${row.label}»`}
            className={[
              styles.evaluatorTableSelect,
              styles.tableAggregationValue,
              isBlockingExcludedGroup ? styles.tableAggregationHardGateActive : '',
            ].filter(Boolean).join(' ')}
            title={!row.enabled
              ? 'Включите группу, чтобы настроить агрегацию.'
              : isBlockingExcludedGroup
                ? 'У группы сохранено включённое блокирующее правило. Чтобы оно применялось в аудите, включите учёт группы в расчёте.'
                : isExcluded
                  ? 'Включите учёт группы в расчёте, чтобы настроить агрегацию.'
                  : undefined}
            disabled={readOnly || !row.enabled || isExcluded}
            onChange={option => onGroupChange(row.groupId, {
              aggregation: option.value as FormulaGroup['aggregation'],
            })}
            renderValue={currentValue => (
              <TableStatusBadge tone="info">
                {GROUP_AGGREGATION_LABELS[currentValue as FormulaGroup['aggregation']]
                ?? currentValue}
              </TableStatusBadge>
            )}
          />
        );
      },
    },
    {
      key: 'boundaries',
      label: 'Пороги',
      headerTooltip: 'Три порога задают локальные нижние границы:\nКритический (красный)\nПредупреждение (жёлтый)\nЦель (зелёный)\nОни переопределяют глобальные диапазоны качества только для этой группы.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.boundaries}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.boundaries,
      sortable: true,
      visible: true,
      order: 8,
      sortValue: row => `${row.boundaries.redLowerInclusive}:${row.boundaries.yellowLowerInclusive}:${row.boundaries.greenLowerInclusive}`,
      render: row => (
        <PushScoreBoundariesCell
          values={row.boundaries}
          disabled={readOnly || !row.enabled || !row.participatesInCalculation}
          muted={!row.participatesInCalculation}
          label={`Границы группы «${row.label}»`}
          displayRanges
          editorMode="popover"
          title={!row.enabled
            ? 'Включите группу, чтобы настроить границы качества.'
            : !row.participatesInCalculation
              ? 'Группа не учитывается: цветовые пороги не участвуют в расчёте и решении. Настройки сохраняются до включения учёта группы.'
              : 'Нижние границы уровней «Критический», «Предупреждение» и «Цель»: красный, жёлтый и зелёный диапазоны слева направо.'}
          onChange={values => onBoundariesChange(row.groupId, values)}
        />
      ),
    },
    {
      key: 'hardGate',
      label: 'Блокирующая',
      headerTooltip: 'Правило минимального порога: переключатель включает или выключает его, а число от 0,00 до 1,00 задаёт минимальный порог оценки для выбранного условия.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate,
      sortable: true,
      visible: true,
      order: 9,
      sortValue: row => Number(row.hardGate),
      render: row => (
        <PushScoreBlockingCell
          hardGate={row.hardGate}
          operator={normalizePushScoreThresholdOperator(row.thresholdOperator)}
          minimumScore={row.minimumScore}
          disabled={readOnly || !row.enabled}
          hardGateAriaLabel={`${row.label}: блокировка ${row.hardGate ? 'включена' : 'выключена'}`}
          operatorAriaLabel={`Условие порога группы «${row.label}»`}
          thresholdAriaLabel={`Порог группы «${row.label}»`}
          title={!row.enabled
            ? 'Включите группу, чтобы настроить блокировку и порог.'
            : !row.participatesInCalculation
              ? 'Правило можно настроить заранее. Сервер применяет блокировку только к группе, учитываемой в расчёте.'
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
    <>
    <PushDataTable
      ariaLabel="Группы проверок"
      tableId="push-profile-draft-groups"
      className={`${styles.profileConfigurationTable} ${styles.groupTable}`}
      data={visibleRows}
      defaultColumns={profileColumnsForMode(columns, readOnly)}
      configurable
      columnSettingsIconOnly
      contained
      verticalScroll
      footerPlacement="inside"
      getItemId={row => row.groupId}
      getRowLabel={row => row.label}
      selectOnRowClick={false}
      onEdit={readOnly ? undefined : onGroupClick}
      onDelete={readOnly ? undefined : onDeleteGroup}
      deleteDisabled={groups.length <= 1}
      columnOrderRevision={14}
      selectedIds={selectedIds}
      onSelectIds={setSelectedIds}
      onSort={handleSort}
      sortState={sortState}
      sortStates={sortStates}
      pagination={{
        initialPageSize: 10,
        pageSizeOptions: [10, 20, 50, 100],
        storageKey: 'push-profile-draft-groups-page-size-v1',
         showSummaryLabel: false,
         showNavigation: false,
         variant: 'numbered',
         placement: 'header',
        splitSummary: true,
        splitFooter: {
          variant: 'compact',
          showNavigation: true,
          showSummaryLabel: true,
          showSelectionSummary: true,
        },
        showSelectionSummary: true,
      }}
      paginationTarget={paginationTarget}
      emptyMessage={formulaSelection?.kind === 'EVALUATOR' && selectedGroupId === null
        ? 'Эта проверка входит в итог напрямую и не принадлежит группе.'
        : search || activeFilterCount > 0 || formulaSelection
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
                { key: 'group', label: 'Группа', visible: groupFilterVisible },
                { key: 'enabled', label: 'Статус', visible: filterVisibility.enabled },
                { key: 'hardGate', label: 'Блокировка', visible: filterVisibility.hardGate },
              ]}
              onChange={handleFilterVisibilityChange}
            />
            {groupFilterVisible && (
              <TableOptionFilterControl
                label="Группа"
                value={selectedGroupId}
                options={groupFilterOptions}
                onChange={value => onFormulaSelectionChange(value
                  ? { kind: 'GROUP', groupId: value }
                  : null)}
                ariaLabel="Фильтр по группе"
                popoverLabel="Выбор группы проверок"
                allOptionsLabel="Все группы"
              />
            )}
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
    </>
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

/** The profile only selects exact evaluator versions. */
export const EvaluatorConfigurationPanel = ({
  projectId,
  form,
  update,
  formulaSelection,
  onFormulaSelectionChange,
  onVisibleGroupCountChange,
  onVisibleEvaluatorCountChange,
  readOnly = false,
  evaluatorParticipationDefaults = {},
  onEvaluatorParticipationDefaultChange,
  onEvaluatorLabelsChange,
  onContentReady,
  formulaValidationMessages = [],
  validationMessages = [],
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
  formulaSelection: FormulaSelection;
  onFormulaSelectionChange: (selection: FormulaSelection) => void;
  onVisibleGroupCountChange: (count: number) => void;
  onVisibleEvaluatorCountChange: (count: number) => void;
  readOnly?: boolean;
  evaluatorParticipationDefaults?: Readonly<Record<string, boolean>>;
  onEvaluatorParticipationDefaultChange?: (evaluatorCode: string, value?: boolean) => void;
  onEvaluatorLabelsChange?: (labels: ReadonlyMap<string, string>) => void;
  onContentReady?: () => void;
  formulaValidationMessages?: string[];
  validationMessages?: string[];
}) => {
  const user = useUserStore(state => state.user);
  const { navigate, registerNavigationBlocker } = useRouter();
  const canManageGlobalCatalog = !readOnly && canUseAdminControlPlane(
    user,
    PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT,
  );
  const [evaluatorSearch, setEvaluatorSearch] = useState('');
  const [evaluatorStatusFilter, setEvaluatorStatusFilter] = useState<
    EvaluatorToggleFilter | null
  >(null);
  const [evaluatorAccountingModeFilter, setEvaluatorAccountingModeFilter] = useState<string | null>(null);
  const [evaluatorAggregationFilter, setEvaluatorAggregationFilter] = useState<
    EvaluatorAggregationFilter | null
  >(null);
  const [evaluatorHardGateFilter, setEvaluatorHardGateFilter] = useState<
    EvaluatorToggleFilter | null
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
  const [groupDetailsId, setGroupDetailsId] = useState('');
  const [groupPaginationTarget, setGroupPaginationTarget] = useState<HTMLDivElement | null>(null);
  const [evaluatorPaginationTarget, setEvaluatorPaginationTarget] = useState<HTMLDivElement | null>(null);
  const [groupSettings, setGroupSettings] = useState<
    Record<string, GroupTableSettings>
  >({});
  const [evaluatorHardGateSettings, setEvaluatorHardGateSettings] = useState<
    Record<string, boolean>
  >({});
  const evaluatorDetailsDirtyRef = useRef(false);
  const evaluatorDetailsConfirmationRef = useRef<Promise<boolean> | null>(null);
  const groupDetailsTriggerIdRef = useRef('');
  const groupDetailsDirtyRef = useRef(false);
  const groupDetailsConfirmationRef = useRef<Promise<boolean> | null>(null);
  const sortState = sortStates[0] ?? { field: 'label', desc: false };
  const formulaGroups = form.scoreFormula?.groups ?? [];
  const groupFloorRules = form.decisionPolicy?.floorRules ?? [];
  const evaluators = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    queryFn: () => listPushEvaluators(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    enabled: Boolean(projectId),
    retry: false,
    ...pushIdentityQuery,
  });
  // The snapshot determines membership, even if an evaluator has since
  // left the active catalogue. Metadata never replaces its saved version.
  const missingBindings = form.evaluatorBindings.filter(binding => (
    !evaluators.data?.items.some(item => item.evaluatorCode === binding.evaluatorCode)
  ));
  const missingEvaluatorData = useQueries({
    queries: missingBindings.map(binding => ({
      queryKey: ['push-quality', 'profile-snapshot-evaluator', projectId, binding.evaluatorCode],
      queryFn: () => getPushEvaluator(projectId, binding.evaluatorCode),
      enabled: !evaluators.isLoading,
      retry: false,
      ...pushIdentityQuery,
    })),
    combine: results => results.map(result => result.data),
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
          {
            ...defaultGroupTableSettings(
              group,
              floorRule?.minimumScore ?? 0.75,
              normalizePushScoreThresholdOperator(floorRule?.operator),
            ),
            hardGate: floorRule?.hardGate ?? false,
          },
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
  const evaluatorItems: ProfileEvaluatorRow[] = useMemo(() => {
    const catalogue = evaluators.data?.items ?? [];
    const boundRows = form.evaluatorBindings.map(binding => {
      const metadata = catalogue.find(item => item.evaluatorCode === binding.evaluatorCode)
        ?? missingEvaluatorData[missingBindings.findIndex(item => (
          item.evaluatorCode === binding.evaluatorCode
        ))]?.summary;
      return metadata ? {
        ...metadata,
        versionRef: { ...metadata.versionRef, evaluatorVersionId: binding.evaluatorVersionId },
      } : {
        evaluatorCode: binding.evaluatorCode,
        label: binding.evaluatorCode,
        description: 'Описание проверки недоступно',
        familyCode: '',
        requiredReferenceTypes: [],
        lifecycleState: null,
        versionRef: { evaluatorVersionId: binding.evaluatorVersionId },
      };
    });
    if (readOnly) return boundRows;
    const catalogCodes = new Set(catalogue.map(item => item.evaluatorCode));
    return [...catalogue, ...boundRows.filter(item => !catalogCodes.has(item.evaluatorCode))];
  }, [evaluators.data?.items, form.evaluatorBindings, readOnly, missingEvaluatorData]);
  useEffect(() => {
    if (!onEvaluatorLabelsChange) return;
    onEvaluatorLabelsChange(new Map(
      evaluatorItems.map(evaluator => [evaluator.evaluatorCode, evaluator.label]),
    ));
  }, [evaluatorItems, onEvaluatorLabelsChange]);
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
  const evaluatorWeightSumsByGroup = useMemo(() => {
    const sums = new Map<string, number>();
    (form.scoreFormula?.evaluatorWeights ?? []).forEach(member => {
      if (member.groupId === null || !isPushScoreEntityActive(member)) return;
      sums.set(member.groupId, (sums.get(member.groupId) ?? 0) + member.weight);
    });
    return sums;
  }, [form.scoreFormula?.evaluatorWeights]);
  const topLevelWeightTotal = form.scoreFormula ? pushScoreTopLevelWeightTotal(form.scoreFormula) : 0;
  const weightToneForEvaluator = (member: FormulaMember): 'danger' | undefined => {
    const group = member.groupId === null
      ? undefined
      : formulaGroups.find(candidate => candidate.groupId === member.groupId);
    if (!isPushScoreEntityActive(member)
      || (member.groupId !== null && (!group || !isPushScoreEntityActive(group)))) {
      return undefined;
    }
    const total = member.groupId === null
      ? topLevelWeightTotal
      : evaluatorWeightSumsByGroup.get(member.groupId) ?? 0;
    return total === 100 ? undefined : 'danger';
  };
  const evaluatorExcludedCodes = useMemo(() => new Set(
    (form.decisionPolicy?.floorRules ?? []).flatMap(rule => (
      rule.scope === 'EVALUATOR' && rule.allowAdvisory ? rule.targets : []
    )),
  ), [form.decisionPolicy?.floorRules]);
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
  const evaluatorAccountingModeForCode = (evaluatorCode: string): string => {
    const member = evaluatorScoreMembers.get(evaluatorCode);
    if (!member || !member.participatesInCalculation) {
      return PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED;
    }
    return member.groupId ?? PUSH_SCORE_ACCOUNTING_MODE.STANDALONE;
  };
  const isEvaluatorEnabled = (evaluatorCode: string): boolean => (
    form.evaluatorBindings.find(binding => binding.evaluatorCode === evaluatorCode)?.enabled
      ?? false
  );
  const isEvaluatorActive = (evaluatorCode: string) => (
    isEvaluatorEnabled(evaluatorCode)
      && (() => {
        const member = evaluatorScoreMembers.get(evaluatorCode);
        if (member?.enabled === false) return false;
        const groupId = member?.groupId;
        if (!groupId) return true;
        const group = formulaGroups.find(candidate => candidate.groupId === groupId);
        return !group || isPushScoreEntityActive(group);
      })()
  );
  const evaluatorAggregationForCode = (
    evaluatorCode: string,
  ): EvaluatorAggregationFilter => (
    evaluatorScoreMembers.get(evaluatorCode)?.aggregation ?? 'AVERAGE'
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
  const groupDetails = useMemo(() => {
    const group = formulaGroups.find(item => item.groupId === groupDetailsId);
    if (!group || !form.scoreFormula) return null;
    const settings = groupSettings[group.groupId] ?? defaultGroupTableSettings(group);
    return {
      group: {
      ...group,
      aggregation: group.aggregation ?? 'AVERAGE',
      },
      description: settings.description,
      enabled: group.enabled,
      evaluatorCount: evaluatorCountsByGroup.get(group.groupId) ?? 0,
      participatesInCalculation: group.participatesInCalculation,
      hardGate: settings.hardGate,
      thresholdOperator: normalizePushScoreThresholdOperator(settings.thresholdOperator),
      minimumScore: settings.minimumScore,
      boundaries: pushScoreBandValuesFor(form.scoreFormula, 'GROUP', group.groupId),
      checks: evaluatorItems
        .filter(evaluator => evaluatorScoreGroupIds.get(evaluator.evaluatorCode) === group.groupId)
        .sort((left, right) => (
          left.label.localeCompare(right.label, 'ru-RU', { sensitivity: 'base' })
            || left.evaluatorCode.localeCompare(right.evaluatorCode)
        ))
        .map(evaluator => ({
          evaluatorCode: evaluator.evaluatorCode,
          label: evaluator.label,
          enabled: isEvaluatorEnabled(evaluator.evaluatorCode),
        })),
    };
  }, [evaluatorCountsByGroup, evaluatorItems, evaluatorScoreGroupIds, form.scoreFormula,
    formulaGroups, groupDetailsId, groupSettings, form.evaluatorBindings]);
  const evaluatorAccountingModeFilterOptions = useMemo(() => {
    const countByMode = new Map<string, number>();
    evaluatorItems.forEach(evaluator => {
      const mode = evaluatorAccountingModeForCode(evaluator.evaluatorCode);
      countByMode.set(mode, (countByMode.get(mode) ?? 0) + 1);
    });
    return [
      {
        value: PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED,
        label: 'Не учитываются',
        count: countByMode.get(PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED) ?? 0,
        countTone: 'neutral' as const,
      },
      {
        value: PUSH_SCORE_ACCOUNTING_MODE.STANDALONE,
        label: 'Учитываются',
        count: countByMode.get(PUSH_SCORE_ACCOUNTING_MODE.STANDALONE) ?? 0,
        countTone: 'info' as const,
      },
      ...formulaGroups.map(group => ({
        value: group.groupId,
        label: group.label,
        count: evaluatorItems.filter(evaluator => (
          selected.has(evaluator.evaluatorCode)
          && evaluatorScoreMembers.get(evaluator.evaluatorCode)?.groupId === group.groupId
        )).length,
        countTone: 'info' as const,
      })),
    ];
  }, [evaluatorExcludedCodes, evaluatorItems, evaluatorScoreMembers, formulaGroups, selected]);
  const evaluatorStatusFilterOptions = useMemo(() => {
    const enabledCount = evaluatorItems.filter(evaluator => (
      isEvaluatorActive(evaluator.evaluatorCode)
    )).length;
    return [
      {
        value: 'ENABLED',
        label: 'Включены',
        count: enabledCount,
        countTone: 'info' as const,
      },
      {
        value: 'DISABLED',
        label: 'Выключены',
        count: evaluatorItems.length - enabledCount,
        countTone: 'neutral' as const,
      },
    ];
  }, [evaluatorItems, form.evaluatorBindings, formulaGroups]);
  const evaluatorAggregationFilterOptions = useMemo(() => (
    AGGREGATION_OPTIONS.map(option => ({
      ...option,
      count: evaluatorItems.filter(evaluator => (
        evaluatorAggregationForCode(evaluator.evaluatorCode) === option.value
      )).length,
      countTone: 'info' as const,
    }))
  ), [evaluatorItems, evaluatorScoreMembers]);
  const evaluatorHardGateFilterOptions = useMemo(() => {
    const enabledCount = evaluatorItems.filter(evaluator => (
      evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false
    )).length;
    return [
      {
        value: 'ENABLED',
        label: 'Блокирующие',
        count: enabledCount,
        countTone: 'danger' as const,
      },
      {
        value: 'DISABLED',
        label: 'Неблокирующие',
        count: evaluatorItems.length - enabledCount,
        countTone: 'neutral' as const,
      },
    ];
  }, [evaluatorHardGateSettings, evaluatorItems]);
  useEffect(() => {
    if (evaluatorAccountingModeFilter
      && !evaluatorAccountingModeFilterOptions.some(option => (
        option.value === evaluatorAccountingModeFilter
      ))) {
      setEvaluatorAccountingModeFilter(null);
    }
  }, [evaluatorAccountingModeFilter, evaluatorAccountingModeFilterOptions]);
  const accountingModeLabelForEvaluator = (evaluator: ProfileEvaluatorRow): string => {
    return formatPushScoreAccountingModeLabel(
      evaluatorAccountingModeForCode(evaluator.evaluatorCode),
      scoreGroupLabels,
    );
  };
  const evaluatorDetailsTriggerCodeRef = useRef('');
  const evaluatorDetailsEvaluator = useMemo(() => {
    const evaluator = evaluatorItems.find(item => (
      item.evaluatorCode === evaluatorDetailsCode
    ));
    if (!evaluator?.lifecycleState) return null;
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
  const setGroupDetailsDirty = useCallback((dirty: boolean) => {
    groupDetailsDirtyRef.current = dirty;
  }, []);
  const closeGroupDetails = useCallback(async () => {
    if (groupDetailsDirtyRef.current) {
      if (!groupDetailsConfirmationRef.current) {
        groupDetailsConfirmationRef.current = confirmAction({
          title: 'Закрыть без сохранения?',
          message: 'В группе есть несохранённые изменения. Если закрыть панель, они будут потеряны.',
          confirmLabel: 'Закрыть без сохранения',
          cancelLabel: 'Продолжить редактирование',
          tone: 'warning',
        }).finally(() => {
          groupDetailsConfirmationRef.current = null;
        });
      }
      if (!await groupDetailsConfirmationRef.current) return false;
    }
    groupDetailsDirtyRef.current = false;
    setGroupDetailsId('');
    return true;
  }, []);
  const openEvaluatorDetails = useCallback(async (evaluator: ProfileEvaluatorRow) => {
    if (evaluator.evaluatorCode === evaluatorDetailsCode
      || !await closeGroupDetails()
      || !await closeEvaluatorDetails()) return;
    evaluatorDetailsTriggerCodeRef.current = evaluator.evaluatorCode;
    setEvaluatorDetailsVersionId(
      selected.get(evaluator.evaluatorCode)
        ?? evaluator.versionRef.evaluatorVersionId
        ?? '',
    );
    setEvaluatorDetailsCode(evaluator.evaluatorCode);
  }, [closeEvaluatorDetails, closeGroupDetails, evaluatorDetailsCode, selected]);
  const openGroupDetails = useCallback(async (row: GroupTableRow) => {
    if (row.groupId === groupDetailsId) return;
    if (!await closeEvaluatorDetails() || !await closeGroupDetails()) return;
    groupDetailsTriggerIdRef.current = row.groupId;
    setGroupDetailsDirty(false);
    setGroupDetailsId(row.groupId);
  }, [closeEvaluatorDetails, closeGroupDetails, groupDetailsId, setGroupDetailsDirty]);
  useEffect(() => registerNavigationBlocker(async request => {
    if (!evaluatorDetailsDirtyRef.current && !groupDetailsDirtyRef.current) return true;
    const target = new URL(request.target, window.location.origin);
    const current = new URL(
      `${request.fromPathname}${request.fromSearch}`,
      window.location.origin,
    );
    if (target.pathname === current.pathname && target.search === current.search) {
      return true;
    }
    if (!await closeEvaluatorDetails()) return false;
    return closeGroupDetails();
  }), [closeEvaluatorDetails, closeGroupDetails, registerNavigationBlocker]);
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
  const restoreGroupDetailsFocus = useCallback(() => {
    const selectedRow = Array.from(
      document.querySelectorAll<HTMLElement>('[data-table-row="true"]'),
    ).find(row => row.dataset.rowId === groupDetailsTriggerIdRef.current);
    return selectedRow?.querySelector<HTMLElement>('[data-column-key="label"]')
      ?? selectedRow
      ?? null;
  }, []);
  const refreshEvaluatorDetails = useCallback(() => {
    void evaluators.refetch();
  }, [evaluators]);
  useEffect(() => {
    if (formulaSelection?.kind === 'GROUP' && evaluatorAccountingModeFilter !== null) {
      setEvaluatorAccountingModeFilter(null);
    }
  }, [evaluatorAccountingModeFilter, formulaSelection]);
  const visibleEvaluators = useMemo(() => {
    const query = evaluatorSearch.trim().toLocaleLowerCase('ru');
    return evaluatorItems.filter(evaluator => {
      if (formulaSelection?.kind === 'EVALUATOR'
        && evaluator.evaluatorCode !== formulaSelection.evaluatorCode) {
        return false;
      }
      const matchesSearch = !query || [
        evaluator.label,
        evaluator.description,
        evaluator.evaluatorCode,
        evaluator.familyCode,
      ].some(value => value.toLocaleLowerCase('ru').includes(query));
      const isActive = isEvaluatorActive(evaluator.evaluatorCode);
      const matchesStatus = evaluatorStatusFilter === null
        || (evaluatorStatusFilter === 'ENABLED' && isActive)
        || (evaluatorStatusFilter === 'DISABLED' && !isActive);
      const accountingFilterValue = formulaSelection?.kind === 'GROUP'
        ? formulaSelection.groupId
        : evaluatorAccountingModeFilter;
      const accountingFilterIsGroup = accountingFilterValue !== null
        && formulaGroups.some(group => group.groupId === accountingFilterValue);
      const matchesAccountingMode = accountingFilterValue === null
        || (accountingFilterIsGroup
          ? selected.has(evaluator.evaluatorCode)
            && evaluatorScoreMembers.get(evaluator.evaluatorCode)?.groupId === accountingFilterValue
          : evaluatorAccountingModeForCode(evaluator.evaluatorCode) === accountingFilterValue);
      const matchesAggregation = evaluatorAggregationFilter === null
        || evaluatorAggregationForCode(evaluator.evaluatorCode)
          === evaluatorAggregationFilter;
      const isHardGate = evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false;
      const matchesHardGate = evaluatorHardGateFilter === null
        || (evaluatorHardGateFilter === 'ENABLED' && isHardGate)
        || (evaluatorHardGateFilter === 'DISABLED' && !isHardGate);
      return matchesSearch
        && matchesStatus
        && matchesAccountingMode
        && matchesAggregation
        && matchesHardGate;
    });
  }, [
    evaluatorAccountingModeFilter,
    evaluatorAggregationFilter,
    evaluatorExcludedCodes,
    evaluatorHardGateFilter,
    evaluatorHardGateSettings,
    evaluatorItems,
    evaluatorSearch,
    evaluatorScoreMembers,
    evaluatorStatusFilter,
    form.evaluatorBindings,
    formulaSelection,
    formulaGroups,
    selected,
  ]);
  useEffect(() => {
    onVisibleEvaluatorCountChange(visibleEvaluators.length);
  }, [onVisibleEvaluatorCountChange, visibleEvaluators.length]);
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
          enabled: true,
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
          { preserveEmptyGroups: true },
        )
        : undefined;
      const baseDecisionPolicy = scoreFormula
        ? current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
          scoreFormula,
          evaluatorBindings,
        })
        : undefined;
      let decisionPolicy = baseDecisionPolicy && scoreFormula
        ? reconcilePushScoreDecisionPolicy(baseDecisionPolicy, {
          scoreFormula,
          evaluatorBindings,
        })
        : undefined;
      newlyActiveEvaluatorCodes.forEach(evaluatorCode => {
        if (!decisionPolicy) return;
        decisionPolicy = upsertPushScoreFloorRule(
          decisionPolicy,
          'EVALUATOR',
          evaluatorCode,
          0.75,
          DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
          false,
          true,
        );
      });
      return {
        ...current,
        evaluatorBindings,
        scoreFormula,
        decisionPolicy,
      };
    });
  };
  const toggleEvaluatorStatus = (evaluatorCode: string) => {
    const nextEnabled = !isEvaluatorEnabled(evaluatorCode);
    const isSelected = selected.has(evaluatorCode);
    const evaluator = evaluatorsByCode.get(evaluatorCode);
    if (nextEnabled && !isSelected && !evaluator?.versionRef.evaluatorVersionId) return;
    if (nextEnabled && !isSelected) {
      if (!form.scoreFormula) {
        onEvaluatorParticipationDefaultChange?.(evaluatorCode, false);
      }
      setActiveEvaluatorIds(new Set([...selected.keys(), evaluatorCode]));
      return;
    }
    update(current => ({
      ...current,
      evaluatorBindings: current.evaluatorBindings.map(binding => (
        binding.evaluatorCode === evaluatorCode
          ? { ...binding, enabled: nextEnabled }
          : binding
      )),
      scoreFormula: current.scoreFormula ? {
        ...current.scoreFormula,
        evaluatorWeights: current.scoreFormula.evaluatorWeights.map(member => (
          member.evaluatorCode === evaluatorCode
            ? { ...member, enabled: nextEnabled }
            : member
        )),
      } : undefined,
    }));
  };
  const saveGroupDetails = (next: PushProfileGroupDetailsDraft) => {
    if (!groupDetailsId || !groupDetails) return;
    const label = next.label.trim();
    if (label && label !== groupDetails.group.label) {
      updateScoreGroup(groupDetailsId, { label });
    }
    if (next.description !== groupDetails.description) {
      updateGroupTableSettings(groupDetailsId, {
        description: next.description,
      });
    }
    groupDetails.checks.forEach(check => {
      const nextEnabled = next.checkEnabled[check.evaluatorCode];
      if (nextEnabled !== undefined && nextEnabled !== check.enabled) {
        toggleEvaluatorStatus(check.evaluatorCode);
      }
    });
    setGroupDetailsDirty(false);
    setGroupDetailsId('');
  };
  const setEvaluatorAccountingMode = (evaluatorCode: string, mode: string) => {
    update(current => {
      const scoreFormula = current.scoreFormula;
      if (!scoreFormula) return current;
      const existingBinding = current.evaluatorBindings.find(binding => (
        binding.evaluatorCode === evaluatorCode
      ));
      const evaluator = evaluatorsByCode.get(evaluatorCode);
      const evaluatorVersionId = existingBinding?.evaluatorVersionId
        ?? evaluator?.versionRef.evaluatorVersionId;
      if (!evaluatorVersionId) return current;
      const evaluatorBindings = existingBinding
        ? current.evaluatorBindings
        : [
          ...current.evaluatorBindings,
          {
            evaluatorCode,
            evaluatorVersionId,
            enabled: true,
            referenceBindings: Object.fromEntries(
              (evaluator?.requiredReferenceTypes ?? []).flatMap(type => {
                const latest = referenceVersions.get(type)?.[0];
                return latest ? [[type, latest.id]] : [];
              }),
            ),
          },
        ];
      const member = scoreFormula.evaluatorWeights.find(weight => (
        weight.evaluatorCode === evaluatorCode
      ));
      if (mode === PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED) {
        const nextScoreFormula = removePushScoreFormulaMemberPreservingWeights(
          scoreFormula,
          evaluatorCode,
        );
        const baseDecisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
          scoreFormula: nextScoreFormula,
          evaluatorBindings,
        });
        const decisionPolicy = reconcilePushScoreDecisionPolicy(baseDecisionPolicy, {
          scoreFormula: nextScoreFormula,
          evaluatorBindings,
        });
        const currentFloor = decisionPolicy.floorRules.find(rule => (
          rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
        ));
        return {
          ...current,
          evaluatorBindings,
          scoreFormula: nextScoreFormula,
          decisionPolicy: upsertPushScoreFloorRule(
            decisionPolicy,
            'EVALUATOR',
            evaluatorCode,
            currentFloor?.minimumScore ?? 0.75,
            normalizePushScoreThresholdOperator(currentFloor?.operator),
            currentFloor?.hardGate ?? false,
            true,
          ),
        };
      }

      const targetGroupId = mode === PUSH_SCORE_ACCOUNTING_MODE.STANDALONE
        ? null
        : mode;
      if (targetGroupId !== null && !scoreFormula.groups.some(group => (
        group.groupId === targetGroupId
      ))) return current;
      const nextScoreFormula = member
        ? {
          ...scoreFormula,
          evaluatorWeights: scoreFormula.evaluatorWeights.map(weight => (
            weight.evaluatorCode === evaluatorCode
              ? {
                ...weight,
                groupId: targetGroupId,
                participatesInCalculation: true,
              }
              : weight
          )),
        }
        : reconcilePushScoreFormulaPreservingWeights(
          scoreFormula,
          evaluatorBindings,
          {
            addEvaluatorCodes: [evaluatorCode],
            ...(targetGroupId === null ? {} : { targetGroupId }),
            preserveEmptyGroups: true,
          },
        );
      const decisionPolicy = current.decisionPolicy
        ? reconcilePushScoreDecisionPolicy(current.decisionPolicy, {
          scoreFormula: nextScoreFormula,
          evaluatorBindings,
        })
        : undefined;
      const currentFloor = decisionPolicy?.floorRules.find(rule => (
        rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
      ));
      return {
        ...current,
        evaluatorBindings,
        scoreFormula: nextScoreFormula,
        decisionPolicy: currentFloor?.allowAdvisory
          ? upsertPushScoreFloorRule(
            decisionPolicy!,
            'EVALUATOR',
            evaluatorCode,
            currentFloor.minimumScore,
            normalizePushScoreThresholdOperator(currentFloor.operator),
            currentFloor.hardGate ?? false,
            false,
          )
          : decisionPolicy,
      };
    });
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
    if (!scoreFormula || !current.evaluatorBindings.some(binding => (
      binding.evaluatorCode === evaluatorCode
    ))) return current;
    const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
      scoreFormula,
      evaluatorBindings: current.evaluatorBindings,
    });
    const currentFloor = decisionPolicy.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
    ));
    const isFormulaMember = scoreFormula.evaluatorWeights.some(member => (
      member.evaluatorCode === evaluatorCode
    ));
    const isExcluded = !isFormulaMember && currentFloor?.allowAdvisory === true;
    if (!isFormulaMember && !isExcluded) return current;
    const nextMinimumScore = Math.min(1, Math.max(0, minimumScore));
    return {
      ...current,
      decisionPolicy: upsertPushScoreFloorRule(
        decisionPolicy,
        'EVALUATOR',
        evaluatorCode,
        nextMinimumScore,
        currentFloor?.operator ?? DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
        currentFloor?.hardGate ?? false,
        isExcluded,
      ),
    };
  });
  const updateEvaluatorThresholdOperator = (
    evaluatorCode: string,
    operator: PushScoreThresholdOperator,
  ) => update(current => {
    const scoreFormula = current.scoreFormula;
    if (!scoreFormula || !current.evaluatorBindings.some(binding => (
      binding.evaluatorCode === evaluatorCode
    ))) return current;
    const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
      scoreFormula,
      evaluatorBindings: current.evaluatorBindings,
    });
    const currentFloor = decisionPolicy.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
    ));
    const isFormulaMember = scoreFormula.evaluatorWeights.some(member => (
      member.evaluatorCode === evaluatorCode
    ));
    const isExcluded = !isFormulaMember && currentFloor?.allowAdvisory === true;
    if (!isFormulaMember && !isExcluded) return current;
    return {
      ...current,
      decisionPolicy: upsertPushScoreFloorRule(
        decisionPolicy,
        'EVALUATOR',
        evaluatorCode,
        currentFloor?.minimumScore ?? 0.75,
        normalizePushScoreThresholdOperator(operator),
        currentFloor?.hardGate ?? false,
        isExcluded,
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
      if (!scoreFormula || !current.evaluatorBindings.some(binding => (
        binding.evaluatorCode === evaluatorCode
      ))) return current;
      const decisionPolicy = current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
        scoreFormula,
        evaluatorBindings: current.evaluatorBindings,
      });
      const currentFloor = decisionPolicy.floorRules.find(rule => (
        rule.scope === 'EVALUATOR' && rule.targets.includes(evaluatorCode)
      ));
      const isFormulaMember = scoreFormula.evaluatorWeights.some(member => (
        member.evaluatorCode === evaluatorCode
      ));
      const isExcluded = !isFormulaMember && currentFloor?.allowAdvisory === true;
      if (!isFormulaMember && !isExcluded) return current;
      return {
        ...current,
        decisionPolicy: upsertPushScoreFloorRule(
          decisionPolicy,
          'EVALUATOR',
          evaluatorCode,
          currentFloor?.minimumScore ?? 0.75,
          normalizePushScoreThresholdOperator(currentFloor?.operator),
          hardGate,
          isExcluded,
        ),
      };
    });
  };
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
    patch: Partial<Pick<FormulaGroup, 'label' | 'weight' | 'aggregation' | 'participatesInCalculation' | 'enabled'>>,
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
                  disabled={readOnly}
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
  const columns: ColumnDef<ProfileEvaluatorRow>[] = [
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
        <div
          className={styles.evaluatorNameCell}
          data-evaluator-name-cell="true"
        >
          <button
            type="button"
            className={styles.profileNameLink}
            title={evaluator.label}
            onClick={() => openEvaluatorDetails(evaluator)}
          >
            {evaluator.label}
          </button>
          <div
            className={styles.evaluatorVersionControl}
            data-evaluator-version-control="true"
            data-evaluator-version-id={selected.get(evaluator.evaluatorCode)}
          >
            {!readOnly && !evaluator.versionRef.evaluatorVersionId ? (
              <PushText size={300} title="Входит в профиль автоматически">
                Входит в профиль автоматически
              </PushText>
            ) : selected.has(evaluator.evaluatorCode) ? (
              <DraftEvaluatorVersionSelect
                projectId={projectId}
                evaluator={evaluator}
                value={selected.get(evaluator.evaluatorCode) ?? ''}
                disabled={readOnly || !isEvaluatorActive(evaluator.evaluatorCode)}
                onChange={value => setVersion(evaluator.evaluatorCode, value)}
              />
            ) : <PushText size={300}>—</PushText>}
          </div>
        </div>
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
      headerTooltip: 'Включает или выключает проверку. Выключенную проверку нельзя включить в расчёт.',
      ...TABLE_STATUS_COLUMN_PRESET,
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.enabled}px`,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.enabled,
      sortable: true, visible: true, order: 3,
      sortValue: evaluator => Number(isEvaluatorActive(evaluator.evaluatorCode)),
      render: evaluator => {
        const enabled = isEvaluatorEnabled(evaluator.evaluatorCode);
        const groupId = evaluatorScoreGroupIds.get(evaluator.evaluatorCode);
        const groupDisabled = Boolean(groupId && formulaGroups.some(group => (
          group.groupId === groupId && !group.enabled
        )));
        return (
          <PushScoreEnabledCell
            enabled={enabled}
            disabled={readOnly || groupDisabled}
            ariaLabel={`Статус — проверка «${evaluator.label}»: ${enabled ? 'Включена' : 'Выключена'}`}
            title={groupDisabled
              ? `Группа выключена; собственный статус проверки сохранён: ${enabled ? 'включена' : 'выключена'}.`
              : enabled ? 'Выключить проверку' : 'Включить проверку'}
            onEnabledChange={() => {
              toggleEvaluatorStatus(evaluator.evaluatorCode);
            }}
          />
        );
      },
    },
    {
      key: 'accountingMode', label: 'Способ учёта',
      headerTooltip: 'Определяет, как проверка влияет на аудит: в составе группы, самостоятельно или вне расчёта. Не учитываемая проверка запускается, не имеет веса в формуле и влияет на итоговое решение только при включённой блокировке.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.accountingMode}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.accountingMode,
      sortable: true, visible: true, order: 5,
      sortValue: evaluator => accountingModeLabelForEvaluator(evaluator),
      render: evaluator => {
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        const value = evaluatorAccountingModeForCode(evaluator.evaluatorCode);
        const tone: TableStatusTone = value === PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED
          ? 'neutral'
          : 'info';
        return (
          <InlineEditableSelect
            value={value}
            options={[
               ...[
                 PUSH_SCORE_ACCOUNTING_MODE.STANDALONE,
                 PUSH_SCORE_ACCOUNTING_MODE.EXCLUDED,
               ].map(optionValue => ({
                value: optionValue,
                label: formatPushScoreAccountingModeLabel(optionValue, scoreGroupLabels),
              })),
               ...sortFormulaGroupsByLabel(formulaGroups).map(group => ({
                 value: group.groupId,
                 label: formatPushScoreAccountingModeLabel(group.groupId, scoreGroupLabels),
               })),
            ]}
            ariaLabel={`Способ учёта проверки «${evaluator.label}»: ${accountingModeLabelForEvaluator(evaluator).toLocaleLowerCase('ru')}`}
            className={`${styles.evaluatorTableSelect} ${styles.tableAccountingModeValue}`}
            isPill
            tableCellControl
            disabled={readOnly || !isActive || !form.scoreFormula}
            title={!form.scoreFormula
              ? 'Сначала настройте расчёт оценки.'
              : !isActive
                ? 'Включите проверку, чтобы выбрать способ учёта.'
                : 'Выберите группу, самостоятельный расчёт или исключение из расчёта.'}
            onChange={option => setEvaluatorAccountingMode(
              evaluator.evaluatorCode,
              option.value,
            )}
            renderValue={() => (
              <TableStatusBadge tone={tone}>
                {accountingModeLabelForEvaluator(evaluator)}
              </TableStatusBadge>
            )}
          />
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
      order: 6,
      align: 'left',
      sortValue: evaluator => isEvaluatorActive(evaluator.evaluatorCode)
        ? evaluatorScoreMembers.get(evaluator.evaluatorCode)?.weight ?? null
        : null,
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        if (!member || !isActive) return <PushText size={300}>—</PushText>;
        return (
          <PushScoreWeightCell
            value={member.weight}
            tone={weightToneForEvaluator(member)}
            ariaLabel={`Вклад проверки «${evaluator.label}»`}
            onChange={weight => updateEvaluatorWeight(evaluator.evaluatorCode, weight)}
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
      sortable: true, visible: true, order: 7,
      sortValue: evaluator => EVALUATOR_AGGREGATION_LABELS[
        evaluatorScoreMembers.get(evaluator.evaluatorCode)?.aggregation ?? 'AVERAGE'
      ],
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        const isExcluded = evaluatorExcludedCodes.has(evaluator.evaluatorCode);
        const isBlockingExcludedCheck = isActive
          && isExcluded
          && (evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false);
        const value = member?.aggregation ?? 'AVERAGE';
        return (
          <InlineEditableSelect
            value={value}
            options={AGGREGATION_OPTIONS}
            isPill
            tableCellControl
            className={[
              styles.evaluatorTableSelect,
              styles.tableAggregationValue,
              isBlockingExcludedCheck ? styles.tableAggregationHardGateActive : '',
            ].filter(Boolean).join(' ')}
            ariaLabel={`Агрегация проверки «${evaluator.label}»`}
            title={!isActive
                ? 'Включите проверку, чтобы настроить агрегацию.'
                : isBlockingExcludedCheck
                  ? 'Проверка не учитывается в формуле, но включённая блокировка может повлиять на итоговое решение.'
                  : !member
                    ? 'Добавьте проверку в расчёт, чтобы настроить агрегацию.'
                : undefined}
            disabled={readOnly || !member || !isActive}
            onChange={option => updateEvaluatorAggregation(
              evaluator.evaluatorCode,
              option.value as FormulaMember['aggregation'],
            )}
            renderValue={currentValue => (
              <TableStatusBadge tone="info">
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
      key: 'boundaries', label: 'Пороги',
      headerTooltip: 'Две границы задают три локальных диапазона:\nКритический (красный) — ниже первой границы\nПредупреждение (жёлтый) — между границами\nЦель (зелёный) — от второй границы\nОни переопределяют глобальные диапазоны качества только для этой проверки.',
      width: `${PROFILE_BOUNDARIES_COLUMN_WIDTH}px`,
      stretch: false,
      autoFitWidth: PROFILE_BOUNDARIES_COLUMN_WIDTH,
      sortable: true, visible: true, order: 8,
      sortValue: evaluator => {
        const boundaries = form.scoreFormula
          ? pushScoreBandValuesFor(form.scoreFormula, 'EVALUATOR', evaluator.evaluatorCode)
          : DEFAULT_PUSH_SCORE_BAND_BOUNDARIES;
        return `${boundaries.redLowerInclusive}:${boundaries.yellowLowerInclusive}:${boundaries.greenLowerInclusive}`;
      },
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        const isExcluded = evaluatorExcludedCodes.has(evaluator.evaluatorCode);
        const boundaries = form.scoreFormula
          ? pushScoreBandValuesFor(form.scoreFormula, 'EVALUATOR', evaluator.evaluatorCode)
          : DEFAULT_PUSH_SCORE_BAND_BOUNDARIES;
        return (
          <PushScoreBoundariesCell
            values={boundaries}
            disabled={readOnly || !member || !isActive}
            muted={isExcluded}
            label={`Пороги проверки «${evaluator.label}»`}
            displayRanges
            editorMode="popover"
            title={!isActive
                ? 'Включите проверку, чтобы настроить границы качества.'
                : isExcluded
                  ? 'Проверка не учитывается: цветовые пороги не участвуют в расчёте и решении. Для отдельного правила используйте «Блокирующая».'
                  : !member
                    ? 'Сначала выберите проверку, чтобы настроить границы качества.'
                : 'Две границы задают красный, жёлтый и зелёный диапазоны слева направо. Нажмите на ячейку, чтобы настроить переходы к жёлтой и зелёной зонам.'}
            onChange={values => updateScoreBandBoundaries('EVALUATOR', evaluator.evaluatorCode, values)}
          />
        );
      },
    },
    {
      key: 'hardGate', label: 'Блокирующая',
      headerTooltip: 'Правило минимального порога: переключатель включает или выключает его, а число от 0,00 до 1,00 задаёт минимальный порог оценки для выбранного условия.',
      width: `${PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS.hardGate,
       sortable: true, visible: true, order: 9,
      sortValue: evaluator => Number(evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false),
      render: evaluator => {
        const hardGate = evaluatorHardGateSettings[evaluator.evaluatorCode] ?? false;
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        const isExcluded = evaluatorExcludedCodes.has(evaluator.evaluatorCode);
        const canConfigureFloor = isActive && (Boolean(member) || isExcluded);
        return (
          <PushScoreBlockingCell
            hardGate={hardGate}
            operator={evaluatorMinimumScoreOperators.get(evaluator.evaluatorCode)
              ?? DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR}
            minimumScore={evaluatorMinimumScores.get(evaluator.evaluatorCode) ?? 0.75}
            disabled={readOnly || !canConfigureFloor}
            hardGateAriaLabel={`${evaluator.label}: блокировка ${hardGate ? 'включена' : 'выключена'}`}
            operatorAriaLabel={`Условие порога проверки «${evaluator.label}»`}
            thresholdAriaLabel={`Порог проверки «${evaluator.label}»`}
            title={!isActive
                ? 'Включите проверку, чтобы настроить блокировку и порог.'
                : !member && !isExcluded
                  ? 'Выберите способ учёта, чтобы настроить блокировку и порог.'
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
    setEvaluatorStatusFilter(null);
    setEvaluatorAccountingModeFilter(null);
    setEvaluatorAggregationFilter(null);
    setEvaluatorHardGateFilter(null);
    onFormulaSelectionChange(null);
  };

  const handleFilterVisibilityChange = (key: string, visible: boolean) => {
    if (!isEvaluatorFilterKey(key)) return;
    setFilterVisibility(current => ({ ...current, [key]: visible }));
    if (!visible) {
      if (key === 'status') setEvaluatorStatusFilter(null);
      if (key === 'accountingMode') setEvaluatorAccountingModeFilter(null);
      if (key === 'aggregation') setEvaluatorAggregationFilter(null);
      if (key === 'hardGate') setEvaluatorHardGateFilter(null);
      if (key === 'accountingMode' && formulaSelection?.kind === 'GROUP') {
        onFormulaSelectionChange(null);
      }
      if (key === 'formulaCheck' && formulaSelection?.kind === 'EVALUATOR') {
        onFormulaSelectionChange(null);
      }
    }
  };

  const activeFilterCount = Number(evaluatorStatusFilter !== null)
    + Number(evaluatorAccountingModeFilter !== null || formulaSelection?.kind === 'GROUP')
    + Number(evaluatorAggregationFilter !== null)
    + Number(evaluatorHardGateFilter !== null)
    + Number(formulaSelection?.kind === 'EVALUATOR');

  const accountingModeFilterValue = formulaSelection?.kind === 'GROUP'
    ? formulaSelection.groupId
    : evaluatorAccountingModeFilter;
  const handleAccountingModeFilterChange = (value: string | null) => {
    const selectedGroup = value && formulaGroups.find(group => (
      group.groupId === value
    ));
    if (selectedGroup) {
      setEvaluatorAccountingModeFilter(null);
      onFormulaSelectionChange({ kind: 'GROUP', groupId: selectedGroup.groupId });
      return;
    }
    if (formulaSelection?.kind === 'GROUP') onFormulaSelectionChange(null);
    setEvaluatorAccountingModeFilter(value);
  };

  const evaluatorFilterVisible = filterVisibility.accountingMode
    || formulaSelection?.kind === 'GROUP';
  const formulaCheckFilterVisible = filterVisibility.formulaCheck
    || formulaSelection?.kind === 'EVALUATOR';
  const formulaCheckFilterOptions = useMemo(() => (
    (form.scoreFormula?.evaluatorWeights ?? []).map(member => ({
      value: member.evaluatorCode,
      label: evaluatorItems.find(item => (
        item.evaluatorCode === member.evaluatorCode
      ))?.label ?? member.evaluatorCode,
      count: 1,
      countTone: 'info' as const,
    }))
  ), [evaluatorItems, form.scoreFormula?.evaluatorWeights]);

  const handleGroupCountClick = (groupId: string) => {
    onFormulaSelectionChange(formulaSelection?.kind === 'GROUP'
      && formulaSelection.groupId === groupId
      ? null
      : { kind: 'GROUP', groupId });
  };

  const handleGroupingModeChange = (nextMode: EvaluatorGroupingMode) => {
    setGroupingMode(nextMode);
  };

  const evaluatorGrouping: DataTableGroupingOptions<ProfileEvaluatorRow> = {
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
  };
  const sortableEvaluatorFields = new Set(
    columns.filter(column => column.sortable).map(column => column.key),
  );
  const orderedEvaluators = orderTableData({
    data: visibleEvaluators,
    sortStates: sortStates.filter(state => sortableEvaluatorFields.has(state.field)),
    getSortValue: (evaluator, field) => columns.find(column => (
      column.key === field
    ))?.sortValue?.(evaluator),
    sortMissingLastFields: new Set(columns.filter(column => (
      column.sortMissingLast
    )).map(column => column.key)),
    grouping: evaluatorGrouping,
  });
  const selectedEvaluatorIndex = orderedEvaluators.findIndex(evaluator => (
    evaluator.evaluatorCode === evaluatorDetailsCode
  ));
  const openEvaluatorByIndex = (index: number) => {
    const evaluator = orderedEvaluators[index];
    if (evaluator) void openEvaluatorDetails(evaluator);
  };

  return (
    <>
      <section
        id="profile-draft-section-groups"
        className={`${styles.panel} ${styles.groupTableSection} table-section-shell`}
        data-table-section="true"
        data-profile-group-table="true"
        aria-labelledby="profile-group-metrics-title"
      >
        <div
          className={`${styles.groupTableSectionHeading} table-section-heading`}
          data-table-section-heading="true"
        >
          <h4
            id="profile-group-metrics-title"
            data-table-section-title="true"
            tabIndex={-1}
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
          <div
            ref={setGroupPaginationTarget}
            className="table-section-heading-pagination-target"
          />
          {!readOnly && <div className={styles.tableHeadingActions}>
            <TableToolbarButton
              icon={<Plus size={16} aria-hidden="true" />}
              iconOnly={false}
              disabled={!canAddScoreGroup}
              title={canAddScoreGroup
                ? 'Добавить группу в формулу оценки'
                : `Достигнут лимит: ${PUSH_SCORE_GROUP_LIMIT} групп`}
              onClick={addScoreGroup}
            >
              Добавить группу
            </TableToolbarButton>
          </div>}
        </div>
        {form.scoreFormula || !readOnly ? <PushProfileGroupsTable
          readOnly={readOnly}
          formula={form.scoreFormula ?? defaultPushScoreFormula(form.evaluatorBindings)}
          groups={formulaGroups}
          settings={groupSettings}
          evaluatorCountsByGroup={evaluatorCountsByGroup}
          formulaSelection={formulaSelection}
          onFormulaSelectionChange={onFormulaSelectionChange}
          onVisibleCountChange={onVisibleGroupCountChange}
          onSettingsChange={updateGroupTableSettings}
          onGroupChange={updateScoreGroup}
          onBoundariesChange={(groupId, values) => updateScoreBandBoundaries('GROUP', groupId, values)}
          onGroupCountClick={handleGroupCountClick}
          onGroupClick={openGroupDetails}
          onDeleteGroup={deleteScoreGroup}
          paginationTarget={groupPaginationTarget}
        /> : <PushText>Формула оценки не настроена в этой версии.</PushText>}
      </section>
      <section
        id="profile-draft-section-checks"
        className={`${styles.panel} table-section-shell`}
        data-table-section="true"
        aria-labelledby="profile-evaluator-migration-title"
      >
        <div
          className="table-section-heading"
          data-table-section-heading="true"
        >
          <h3
            id="profile-evaluator-migration-title"
            data-table-section-title="true"
            title={EVALUATOR_TABLE_DESCRIPTION}
            tabIndex={-1}
          >
            Проверки
          </h3>
          <div
            ref={setEvaluatorPaginationTarget}
            className="table-section-heading-pagination-target"
          />
        </div>
      {validationMessages.length > 0 && (
        <PushFeedbackBanner intent="warning" title="Выберите проверки">
          <PushFeedbackBody>
            {validationMessages.join(' ')}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {readOnly && evaluators.isError && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Каталог проверок недоступен. Сохранённые коды, версии и параметры профиля показаны без изменений.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {!readOnly && evaluators.isLoading ? (
        <PushSpinner size="tiny" label="Загружаем проверки…" />
      ) : !readOnly && evaluators.isError ? (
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
            defaultColumns={profileColumnsForMode(columns, readOnly)}
            configurable
            columnSettingsIconOnly
            columnOrderRevision={14}
            contained
            footerPlacement="inside"
            temporarilyHiddenColumnKeys={groupingMode === 'family'
              ? ['familyCode']
              : undefined}
            pagination={{
              initialPageSize: 10,
              pageSizeOptions: [10, 20, 50, 100],
              storageKey: 'push-profile-draft-evaluators-page-size-v1',
              showSummaryLabel: false,
              showNavigation: false,
              variant: 'numbered',
              placement: 'header',
              splitSummary: true,
              splitFooter: {
                variant: 'compact',
                showNavigation: true,
                showSummaryLabel: true,
                showSelectionSummary: true,
              },
              showSelectionSummary: true,
            }}
            paginationTarget={evaluatorPaginationTarget}
            getItemId={evaluator => evaluator.evaluatorCode}
            selectOnRowClick={false}
            detailingIds={evaluatorDetailsCode ? new Set([evaluatorDetailsCode]) : undefined}
            selectedIds={tableSelectedIds}
            onSelectIds={setTableSelectedIds}
            onSort={handleSort}
            sortState={sortState}
            sortStates={sortStates}
            grouping={evaluatorGrouping}
            emptyMessage={evaluatorSearch || activeFilterCount > 0 || formulaSelection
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
                        key: 'status',
                        label: 'Статус',
                        visible: filterVisibility.status,
                      },
                      {
                        key: 'accountingMode',
                        label: 'Способ учёта',
                        visible: evaluatorFilterVisible,
                      },
                      {
                        key: 'aggregation',
                        label: 'Агрегация',
                        visible: filterVisibility.aggregation,
                      },
                      {
                        key: 'hardGate',
                        label: 'Блокирующая',
                        visible: filterVisibility.hardGate,
                      },
                      {
                        key: 'formulaCheck',
                        label: 'Проверка',
                        visible: formulaCheckFilterVisible,
                      },
                    ]}
                    onChange={handleFilterVisibilityChange}
                  />
                  {filterVisibility.status && (
                    <TableOptionFilterControl
                      label="Статус"
                      value={evaluatorStatusFilter}
                      options={evaluatorStatusFilterOptions}
                      onChange={value => setEvaluatorStatusFilter(
                        value as EvaluatorToggleFilter | null,
                      )}
                      ariaLabel="Фильтр по статусу"
                      popoverLabel="Выбор статуса"
                      allOptionsLabel="Все статусы"
                    />
                  )}
                  {evaluatorFilterVisible && (
                    <TableOptionFilterControl
                      label="Способ учёта"
                      value={accountingModeFilterValue}
                      options={evaluatorAccountingModeFilterOptions}
                      onChange={handleAccountingModeFilterChange}
                      ariaLabel="Фильтр по способу учёта"
                      popoverLabel="Выбор способа учёта"
                      allOptionsLabel="Все способы учёта"
                    />
                  )}
                  {formulaCheckFilterVisible && (
                    <TableOptionFilterControl
                      label="Проверка"
                      value={formulaSelection?.kind === 'EVALUATOR'
                        ? formulaSelection.evaluatorCode
                        : null}
                      options={formulaCheckFilterOptions}
                      onChange={value => onFormulaSelectionChange(value
                        ? { kind: 'EVALUATOR', evaluatorCode: value }
                        : null)}
                      ariaLabel="Фильтр по проверке формулы"
                      popoverLabel="Выбор проверки формулы"
                      allOptionsLabel="Все проверки"
                    />
                  )}
                  {filterVisibility.aggregation && (
                    <TableOptionFilterControl
                      label="Агрегация"
                      value={evaluatorAggregationFilter}
                      options={evaluatorAggregationFilterOptions}
                      onChange={value => setEvaluatorAggregationFilter(
                        value as EvaluatorAggregationFilter | null,
                      )}
                      ariaLabel="Фильтр по агрегации"
                      popoverLabel="Выбор агрегации"
                      allOptionsLabel="Все агрегации"
                    />
                  )}
                  {filterVisibility.hardGate && (
                    <TableOptionFilterControl
                      label="Блокирующая"
                      value={evaluatorHardGateFilter}
                      options={evaluatorHardGateFilterOptions}
                      onChange={value => setEvaluatorHardGateFilter(
                        value as EvaluatorToggleFilter | null,
                      )}
                      ariaLabel="Фильтр по блокирующей"
                      popoverLabel="Выбор режима блокировки"
                      allOptionsLabel="Все состояния блокировки"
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
      </section>
      <section
        id="profile-draft-section-evaluators"
        className={styles.panel}
        aria-labelledby={form.scoreFormula ? 'profile-score-calculation-settings-title' : undefined}
        aria-label={form.scoreFormula ? undefined : 'Параметры расчёта'}
        tabIndex={-1}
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
        <fieldset className={styles.readOnlyForm} disabled={readOnly}>
          <PushScoreCalculationSettings
            form={form as unknown as GeneratedPushProfileForm}
            update={update as unknown as (updater: (
              current: GeneratedPushProfileForm,
            ) => GeneratedPushProfileForm) => void}
            readOnly={readOnly}
          />
        </fieldset>
      </section>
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
        previous={{
          disabled: selectedEvaluatorIndex <= 0,
          onClick: () => openEvaluatorByIndex(selectedEvaluatorIndex - 1),
          ariaLabel: 'Предыдущая проверка',
        }}
        next={{
          disabled: selectedEvaluatorIndex < 0
            || selectedEvaluatorIndex >= orderedEvaluators.length - 1,
          onClick: () => openEvaluatorByIndex(selectedEvaluatorIndex + 1),
          ariaLabel: 'Следующая проверка',
        }}
        onEvaluatorChanged={refreshEvaluatorDetails}
        onDirtyChange={setEvaluatorDetailsDirty}
        profileBindingContent={(
          <fieldset className={styles.readOnlyForm} disabled={readOnly}>
            {evaluatorDetailsReferenceBindingContent}
          </fieldset>
        )}
      />
      <PushProfileGroupDetailsDrawer
        readOnly={readOnly || groupDetails?.enabled === false}
        open={Boolean(groupDetailsId)}
        details={groupDetails}
        restoreFocusTarget={restoreGroupDetailsFocus}
        onClose={closeGroupDetails}
        onSave={saveGroupDetails}
        onDirtyChange={setGroupDetailsDirty}
      />
    </>
  );
};

export const ProfileNotice = ({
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

const ProfileDraftSummary = ({
  draft,
  form,
  formDirty,
  localErrors,
  canPublish,
}: {
  draft: PushProfileDraft;
  form: PushProfileForm;
  formDirty: boolean;
  localErrors: string[];
  canPublish: boolean;
}) => {
  const groupCount = form.scoreFormula?.groups.length ?? 0;
  const groupWeight = form.scoreFormula?.groups.filter(isPushScoreEntityActive).reduce(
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
        id="profile-rail-panel-summary"
        role="tabpanel"
        className={styles.draftSummarySection}
        aria-labelledby="profile-rail-tab-summary"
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
          {formDirty ? 'Изменения не сохранены' : 'Изменения сохранены'}
        </p>
        <dl className={styles.draftSummaryFacts}>
          {draft.baseProfileId != null && <div><dt>Редакция</dt><dd>{draft.revision}</dd></div>}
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
            <dd>{form.decisionPolicy ? 'Включены платформой' : '—'}</dd>
          </div>
        </dl>
      </section>

      {!canPublish && (
        <section
          className={`${styles.draftSummarySection} ${styles.draftSummaryActions}`}
          aria-labelledby="profile-draft-save-title"
        >
          <h3 id="profile-draft-save-title">Черновик</h3>
          <p className={styles.draftPermissionNote} role="note">
            У вас нет права на публикацию профиля. Изменения сохраняются автоматически; настройки можно проверить.
          </p>
        </section>
      )}

    </>
  );
};

export type ProfileHistoryDraft = Pick<
  PushProfileDraft,
  'id' | 'revision' | 'status' | 'updatedBy' | 'updatedAt'
>;

const ProfileVersionDiffSections = ({
  diff,
  noChangesMessage,
  evaluatorLabels,
}: {
  diff: ReturnType<typeof diffPushProfileForms>;
  noChangesMessage: string;
  evaluatorLabels: ReadonlyMap<string, string>;
}) => (
  diff.changedItemCount === 0 ? (
    <PushFeedbackBanner intent="info">
      <PushFeedbackBody>{noChangesMessage}</PushFeedbackBody>
    </PushFeedbackBanner>
  ) : (
    <div className={styles.profileVersionDiffSections}>
      {diff.sections.map(diffSection => (
        <section key={diffSection.id} className={styles.profileVersionDiffSection}>
          <h3>{diffSection.label}</h3>
          <ul>
            {diffSection.items.map(diffItem => (
              <li key={diffItem.key}>
                <PushStatusBadge tone={diffItem.change === 'REMOVED' ? 'danger' : diffItem.change === 'ADDED' ? 'success' : 'informative'}>
                  {profileVersionDiffChangeLabel[diffItem.change]}
                </PushStatusBadge>
                <strong>{[...(diffItem.evaluatorCodes ?? [])]
                  .sort((left, right) => right.length - left.length)
                  .reduce((label, code) => label.replaceAll(
                    code,
                    evaluatorLabels.get(code) ?? 'проверка без названия',
                  ), diffItem.label)}</strong>
                <span className={styles.profileVersionDiffItemSummary}>{diffItem.summary}</span>
                <details className={styles.profileVersionDiffItemTechnical}>
                  <summary>Технические детали</summary>
                  <dl>
                    {diffItem.evaluatorCodes && (
                      <div><dt>Код</dt><dd>{diffItem.evaluatorCodes.join(', ')}</dd></div>
                    )}
                    {diffItem.before !== undefined && <div><dt>Было</dt><dd>{diffItem.before}</dd></div>}
                    {diffItem.after !== undefined && <div><dt>Стало</dt><dd>{diffItem.after}</dd></div>}
                  </dl>
                </details>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  )
);

export const ProfileDraftVersions = ({
  projectId,
  familyId,
  versions,
  evaluatorLabels,
  isLoading,
  isError,
  selectedVersion,
  selectedDraftId,
  activeDraft,
  canCreateDraftFromVersion = false,
  createDraftBusy = false,
  onCreateDraftFromVersion,
}: {
  projectId: string;
  familyId: string;
  versions: PushProfileVersion[];
  evaluatorLabels: ReadonlyMap<string, string>;
  isLoading: boolean;
  isError: boolean;
  selectedVersion?: number;
  selectedDraftId?: string;
  activeDraft?: ProfileHistoryDraft | null;
  canCreateDraftFromVersion?: boolean;
  createDraftBusy?: boolean;
  onCreateDraftFromVersion?: (sourceVersion: number) => void;
}) => {
  const [comparisonVersions, setComparisonVersions] = useState<number[]>([]);
  const [comparisonOpen, setComparisonOpen] = useState(false);
  const selectedComparisonVersions = useMemo(() => [...comparisonVersions].sort((left, right) => (
    left - right
  )), [comparisonVersions]);
  const comparisonDetails = useQueries({
    queries: selectedComparisonVersions.map(selected => {
      const expected = versions.find(version => version.version === selected);
      return {
        queryKey: pushProfileKeys.version(projectId, familyId, selected),
        queryFn: async () => {
          const detail = await getPushProfileVersion(projectId, familyId, selected);
          if (!expected
            || detail.version.profileFamilyId !== familyId
            || detail.version.profileId !== expected.profileId
            || detail.version.version !== selected) {
            throw new Error('Выбранная версия не совпадает с неизменяемым снимком истории.');
          }
          return detail;
        },
        enabled: Boolean(expected),
        retry: false,
        ...pushIdentityQuery,
      };
    }),
  });
  const comparisonLoading = comparisonDetails.some(result => (
    result.isLoading && !result.data
  ));
  const comparisonError = comparisonDetails.find(result => result.isError)?.error;
  const comparisonDiff = useMemo(() => {
    const [base, candidate] = comparisonDetails.map(result => result.data);
    return base && candidate ? diffPushProfileForms(base.form, candidate.form) : null;
  }, [comparisonDetails]);

  useEffect(() => {
    setComparisonVersions(current => {
      const next = current.filter(candidate => versions.some(version => (
        version.version === candidate
      )));
      return next.length === current.length ? current : next;
    });
  }, [familyId, versions]);

  useEffect(() => {
    if (comparisonVersions.length !== 2) setComparisonOpen(false);
  }, [comparisonVersions.length]);

  const toggleComparisonVersion = (candidate: number, checked: boolean) => {
    setComparisonVersions(current => {
      if (checked) return current.includes(candidate) ? current : [...current, candidate];
      return current.filter(version => version !== candidate);
    });
  };

  return (
    <>
      <section
        id="profile-rail-panel-versions"
        role="tabpanel"
        className={`${styles.draftSummarySection} ${styles.draftVersionsPanel}`}
        aria-labelledby="profile-rail-tab-versions"
      >
        <div className={styles.draftSummaryHeading}>
          <h2>Версии</h2>
        </div>
        <p className={styles.draftVersionDescription}>
          Черновик и опубликованные неизменяемые снимки текущего семейства профиля.
        </p>
        {isLoading && <PushSpinner label="Загружаем версии…" />}
        {isError && (
          <p className={styles.draftVersionState} role="alert">
            Не удалось загрузить историю версий.
          </p>
        )}
        {!isLoading && !isError && !activeDraft && versions.length === 0 && (
          <p className={styles.draftVersionState}>Черновика и опубликованных версий пока нет.</p>
        )}
        {!isError && (activeDraft || versions.length > 0) && (
          <ul className={styles.draftVersionList}>
            {activeDraft && (
              <li
                className={styles.draftVersionItem}
                data-selected={activeDraft.id === selectedDraftId || undefined}
              >
                <a
                  className={styles.draftVersionLink}
                  href={pushProfileFamilyHref(familyId, projectId, { draftId: activeDraft.id })}
                  aria-current={activeDraft.id === selectedDraftId ? 'page' : undefined}
                >
                  <span className={styles.draftVersionLinkLabel}>
                    Черновик · редакция {activeDraft.revision}
                  </span>
                  <span className={styles.draftVersionBadges}>
                    <TableStatusBadge tone={tableStatusTone(activeDraft.status)}>
                      {statusLabel(activeDraft.status)}
                    </TableStatusBadge>
                    {activeDraft.id === selectedDraftId && (
                      <TableStatusBadge tone="accent">Выбран</TableStatusBadge>
                    )}
                  </span>
                </a>
                <span className={styles.draftVersionMeta}>Изменил {activeDraft.updatedBy}</span>
                <time dateTime={activeDraft.updatedAt}>{formatDate(activeDraft.updatedAt)}</time>
              </li>
            )}
            {versions.map(version => {
              const selectedForComparison = comparisonVersions.includes(version.version);
              const comparisonFull = comparisonVersions.length === 2 && !selectedForComparison;
              const isSelected = version.version === selectedVersion;
              return (
                <li
                  key={version.profileId}
                  className={styles.draftVersionItem}
                  data-selected={isSelected || undefined}
                >
                  <a
                    className={styles.draftVersionLink}
                    href={pushProfileFamilyHref(
                      familyId,
                      projectId,
                      { version: version.version },
                    )}
                    aria-current={isSelected ? 'page' : undefined}
                  >
                    <span className={styles.draftVersionLinkLabel}>
                      Версия {version.version}
                    </span>
                    <span className={styles.draftVersionBadges}>
                      <TableStatusBadge tone={tableStatusTone(version.availabilityStatus)}>
                        {statusLabel(version.availabilityStatus)}
                      </TableStatusBadge>
                      {isSelected && <TableStatusBadge tone="accent">Выбрана</TableStatusBadge>}
                      {version.defaultProfile && (
                        <TableStatusBadge tone="accent">По умолчанию</TableStatusBadge>
                      )}
                    </span>
                  </a>
                  <span className={styles.draftVersionMeta}>Опубликовал {version.publishedBy}</span>
                  <time dateTime={version.publishedAt}>{formatDate(version.publishedAt)}</time>
                  <label className={styles.draftVersionComparisonChoice}>
                    <input
                      type="checkbox"
                      aria-label={`Выбрать версию ${version.version} для сравнения`}
                      checked={selectedForComparison}
                      disabled={comparisonFull}
                      onChange={event => toggleComparisonVersion(version.version, event.target.checked)}
                    />
                    <span>Выбрать для сравнения</span>
                  </label>
                  {canCreateDraftFromVersion && onCreateDraftFromVersion && (
                    <Button
                      variant="secondary"
                      disabled={createDraftBusy}
                      onClick={() => onCreateDraftFromVersion(version.version)}
                    >
                      {createDraftBusy ? 'Создаём…' : 'Создать черновик из этой версии'}
                    </Button>
                  )}
                </li>
              );
            })}
          </ul>
        )}
        {!isError && versions.length >= 2 && (
          <div className={styles.draftVersionComparisonActions}>
            <p className={styles.draftVersionState}>
              Выбрано для сравнения: {comparisonVersions.length} из 2.
            </p>
            <Button
              variant="secondary"
              disabled={comparisonVersions.length !== 2}
              onClick={() => setComparisonOpen(true)}
            >
              Сравнить выбранные версии
            </Button>
          </div>
        )}
      </section>
      <Modal
        isOpen={comparisonOpen}
        onClose={() => setComparisonOpen(false)}
        title="Сравнение версий профиля"
        maxWidth="760px"
        footer={(
          <Button type="button" variant="secondary" onClick={() => setComparisonOpen(false)}>
            Закрыть
          </Button>
        )}
      >
        <div className={styles.profileVersionDiff}>
          <p className={styles.profileVersionDiffHeadline}>
            Версия {selectedComparisonVersions[0]} → Версия {selectedComparisonVersions[1]}
          </p>
          <p className={styles.profileVersionDiffHint}>
            Сравниваются два точных неизменяемых снимка из истории этого семейства.
          </p>
          {comparisonLoading && <PushSpinner label="Загружаем выбранные версии…" />}
          {comparisonError && (
            <PushFeedbackBanner intent="error" title="Сравнение недоступно">
              <PushFeedbackBody>
                {pushProfileErrorMessage(comparisonError)} Сравнение не заменено пустым списком изменений.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {comparisonDiff && (
            <ProfileVersionDiffSections
              diff={comparisonDiff}
              noChangesMessage="Выбранные неизменяемые версии не отличаются по настройкам профиля."
              evaluatorLabels={evaluatorLabels}
            />
          )}
        </div>
      </Modal>
    </>
  );
};

export const PushProfileDraftView = ({
  projectId,
  familyId,
  draftId,
  resources,
  canEditProfile,
  canPublish,
  onSectionChange,
}: {
  projectId: string;
  familyId: string;
  draftId: string;
  resources: ReturnType<typeof usePushProfileDraftResources>;
  canEditProfile: boolean;
  canPublish: boolean;
  onSectionChange: (section: PushProfileDraftSection) => void;
}) => {
  const [evaluatorParticipationDefaults, setEvaluatorParticipationDefaults] = useState<
    Record<string, boolean>
  >({});
  const resetParticipationDefaults = useCallback(() => {
    setEvaluatorParticipationDefaults({});
  }, []);
  const [evaluatorLabels, setEvaluatorLabels] = useState<ReadonlyMap<string, string>>(
    () => new Map(),
  );
  const handleEvaluatorLabelsChange = useCallback((labels: ReadonlyMap<string, string>) => {
    setEvaluatorLabels(current => current.size === labels.size
      && [...labels].every(([code, label]) => current.get(code) === label)
      ? current
      : labels);
  }, []);
  const commands = usePushProfileDraftCommands({
    projectId,
    familyId,
    draftId,
    draftEnvelope: resources.draft.data,
    canEditProfile,
    canPublish,
    normalizeForm: normalizePushProfileFormForScoring,
    errorsForForm: pushProfileFormErrorsForEditor,
    resetParticipationDefaults,
  });
  const {
    abandon,
    busy,
    changeReview,
    changeReviewError,
    conflict,
    dismissChangeReview,
    draft,
    error,
    etag,
    form,
    formDirty,
    notice,
    openChangeReview,
    publishReviewedRevision,
    reloadLatest,
    retrySave,
    saveTransportState,
    update,
    validate,
  } = commands;
  const [formulaSelection, setFormulaSelection] = useState<FormulaSelection>(null);
  const [formulaSelectionNotice, setFormulaSelectionNotice] = useState('');
  const [visibleGroupCount, setVisibleGroupCount] = useState(0);
  const [visibleEvaluatorCount, setVisibleEvaluatorCount] = useState(0);
  const handleFormulaSelectionChange = useCallback((selection: FormulaSelection) => {
    setFormulaSelection(selection);
    setFormulaSelectionNotice('');
  }, []);
  useEffect(() => {
    setFormulaSelection(null);
    setFormulaSelectionNotice('');
  }, [draftId, projectId]);
  useEffect(() => {
    if (!form || !formulaSelection) return;
    const exists = formulaSelection.kind === 'GROUP'
      ? form.scoreFormula?.groups.some(group => group.groupId === formulaSelection.groupId)
      : form.scoreFormula?.evaluatorWeights.some(member => (
        member.evaluatorCode === formulaSelection.evaluatorCode
      ));
    if (!exists) {
      setFormulaSelection(null);
      setFormulaSelectionNotice('Выбранный элемент удалён из формулы. Показаны все строки.');
    }
  }, [form, formulaSelection]);
  const [actionMenuOpen, setActionMenuOpen] = useState(false);
  const [navigationActionsTarget, setNavigationActionsTarget] = useState<HTMLElement | null>(null);
  const [railSection, setRailSection] = useState<ProfileRailSection>('summary');
  const actionMenuTriggerRef = useRef<HTMLButtonElement>(null);
  const hasCompleteReviewBase = Boolean(
    changeReview?.baseProfileId && changeReview.baseProfileVersion && changeReview.baseProfileVersion > 0,
  );
  const hasPartialReviewBase = Boolean(changeReview) && !hasCompleteReviewBase && (
    changeReview?.baseProfileId !== null || changeReview?.baseProfileVersion !== null
  );
  const reviewedBaseVersion = useQuery({
    queryKey: pushProfileKeys.version(
      projectId,
      familyId,
      changeReview?.baseProfileVersion ?? 0,
    ),
    queryFn: async () => {
      const review = changeReview;
      if (!review?.baseProfileId || !review.baseProfileVersion) {
        throw new Error('Не указана точная исходная версия для сравнения.');
      }
      const detail = await getPushProfileVersion(
        projectId,
        familyId,
        review.baseProfileVersion,
      );
      if (detail.version.profileFamilyId !== familyId
        || detail.version.profileId !== review.baseProfileId
        || detail.version.version !== review.baseProfileVersion) {
        throw new Error('Исходная версия не совпадает с сохранённым происхождением черновика.');
      }
      return detail;
    },
    enabled: Boolean(changeReview) && hasCompleteReviewBase,
    retry: false,
  });

  useEffect(() => {
    setNavigationActionsTarget(document.getElementById(PUSH_PROFILE_DRAFT_ACTIONS_ID));
  }, [draftId, canEditProfile, resources.draft.data?.resource.status]);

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

    const dynamicPanels = [
      'profile-draft-section-groups',
      'profile-draft-section-checks',
      'profile-draft-section-evaluators',
    ].map(panelId => document.getElementById(panelId)).filter(
      (panel): panel is HTMLElement => panel !== null,
    );
    if (dynamicPanels.length === 0 || typeof ResizeObserver === 'undefined') return undefined;

    let settleTimer: number | undefined;
    const observer = new ResizeObserver(() => {
      window.clearTimeout(settleTimer);
      settleTimer = window.setTimeout(() => alignDeepLinkedSection(), 120);
    });
    dynamicPanels.forEach(panel => observer.observe(panel));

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
    const workspace = document.querySelector<HTMLElement>(
      '[data-push-profile-v1-ui][data-push-quality-scroll-container="true"]',
    ) ?? document.querySelector<HTMLElement>('[data-push-profile-v1-ui]');
    if (!workspace) return undefined;
    const rail = workspace.querySelector<HTMLElement>(
      '[data-push-quality-scroll-region="summary"]',
    );
    let frame: number | null = null;

    const sectionsIn = (region: 'main' | 'summary') => PUSH_PROFILE_DRAFT_SECTIONS
      .filter(section => {
        const panel = document.getElementById(section.panelId);
        return Boolean(panel?.closest(`[data-push-quality-scroll-region="${region}"]`));
      });

    const scheduleMainSectionUpdate = () => {
      if (frame !== null) return;
      frame = window.requestAnimationFrame(() => {
        frame = null;
        const sections = sectionsIn('main');
        if (sections.length === 0) return;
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
    const handleRailScroll = () => {
      if (!rail) return;
      const sections = sectionsIn('summary');
      if (sections.length === 0) return;
      const activationLine = rail.getBoundingClientRect().top + 24;
      let activeSection = sections[0];
      sections.forEach((section) => {
        const panel = document.getElementById(section.panelId);
        if (panel && panel.getBoundingClientRect().top <= activationLine) {
          activeSection = section;
        }
      });
      if (
        rail.scrollHeight > rail.clientHeight
        && rail.scrollTop + rail.clientHeight >= rail.scrollHeight - 8
      ) {
        activeSection = sections[sections.length - 1];
      }
      onSectionChange(activeSection.id);
    };

    workspace.addEventListener('scroll', scheduleMainSectionUpdate, { passive: true });
    rail?.addEventListener('scroll', handleRailScroll, { passive: true });
    return () => {
      workspace.removeEventListener('scroll', scheduleMainSectionUpdate);
      rail?.removeEventListener('scroll', handleRailScroll);
      if (frame !== null) window.cancelAnimationFrame(frame);
    };
  }, [draft?.id, onSectionChange]);

  if (resources.draft.isError && !resources.draft.data) {
    return <ProfileError error={resources.draft.error} onRetry={() => { void resources.draft.refetch(); }} />;
  }
  if (resources.draft.isLoading || !draft || !form || !etag) {
    return <ProfileLoading label="Загружаем черновик профиля…" />;
  }
  if (draft.profileFamilyId !== familyId) {
    return <ProfileError error={new Error(
      'Черновик не относится к выбранному профилю. Откройте его из списка профилей.',
    )} />;
  }
  const readOnly = draft.status !== 'DRAFT' || !canEditProfile;
  const firstPublication = draft.baseProfileId == null && draft.baseProfileVersion == null;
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

  const localValidation = pushProfileFormValidationForEditor(form);
  const localErrors = localValidation.errors;
  const hasSavedValidationErrors = draft.validationState === 'INVALID' && !formDirty;
  const publicationBlockedBySave = saveTransportState === 'ERROR'
    || saveTransportState === 'CONFLICT';
  const publicationBlocked = busy !== null
    || localErrors.length > 0
    || hasSavedValidationErrors
    || !canPublish
    || publicationBlockedBySave;
  const actionStatus = (() => {
    if (busy === 'publish') return { label: 'Публикуем версию…', detail: null };
    if (busy === 'prepare-review') return { label: 'Подготавливаем сравнение…', detail: null };
    if (busy === 'validate') return { label: 'Проверяем настройки…', detail: null };
    if (saveTransportState === 'CONFLICT' || conflict) {
      return {
        label: 'Черновик изменён в другой сессии',
        detail: 'Загрузите версию с сервера, чтобы продолжить.',
      };
    }
    if (saveTransportState === 'ERROR') {
      return { label: 'Не удалось сохранить', detail: 'Повторите сохранение перед публикацией.' };
    }
    if (saveTransportState === 'QUEUED' || saveTransportState === 'SAVING' || formDirty) {
      return { label: 'Сохраняем изменения…', detail: null };
    }
    if (localErrors.length > 0 || hasSavedValidationErrors) {
      return { label: 'Черновик сохранён', detail: 'Требуются исправления' };
    }
    if (!canPublish) {
      return { label: 'Черновик сохранён', detail: 'Публикация недоступна с вашими правами' };
    }
    return { label: 'Черновик сохранён', detail: null };
  })();
  const reviewBaseUnavailable = Boolean(changeReview) && (
    hasPartialReviewBase
    || (hasCompleteReviewBase && (
      reviewedBaseVersion.isError
      || (!reviewedBaseVersion.isLoading && !reviewedBaseVersion.data)
    ))
  );
  const reviewDiff = !changeReview || reviewedBaseVersion.isLoading || reviewBaseUnavailable
    ? null
    : diffPushProfileForms(
      hasCompleteReviewBase
        ? reviewedBaseVersion.data!.form
        : emptyPushProfileForm(changeReview.form.preset),
      changeReview.form,
    );
  const reviewCanPublish = Boolean(changeReview)
    && !reviewBaseUnavailable
    && !reviewedBaseVersion.isLoading
    && (!hasCompleteReviewBase || Boolean(reviewedBaseVersion.data))
    && !changeReviewError
    && !publicationBlocked;
  return (
    <div
      className={styles.draftView}
      data-push-profile-v1-draft={draft.id}
      data-push-profile-draft-layout="split"
      data-push-profile-readonly={readOnly ? 'true' : undefined}
    >
      {navigationActionsTarget && !readOnly && createPortal(
        <>
          <div className={styles.draftActionStatus} role="status" aria-live="polite" aria-atomic="true">
            <span>{firstPublication ? actionStatus.label.replace('Черновик', 'Профиль') : actionStatus.label}</span>
            {actionStatus.detail && <span>{actionStatus.detail}</span>}
          </div>
          {saveTransportState === 'ERROR' && (
            <Button
              variant="outline"
              size="small"
              disabled={busy !== null}
              onClick={() => { void retrySave(); }}
            >
              {busy === 'retry-save' ? 'Сохраняем…' : 'Повторить сохранение'}
            </Button>
          )}
          <div className={styles.draftPublishActionGroup}>
            <Button
              className={styles.draftPublishAction}
              appearance="primary"
              size="small"
              disabled={publicationBlocked}
              onClick={() => { void openChangeReview(firstPublication); }}
            >
              {busy === 'publish' ? 'Публикуем…' : 'Опубликовать'}
            </Button>
            <Popover
              triggerRef={actionMenuTriggerRef}
              isOpen={actionMenuOpen}
              onClose={() => setActionMenuOpen(false)}
              position="bottom"
              role="menu"
              ariaLabel="Дополнительные действия с черновиком"
              trigger={(
                <Button
                  ref={actionMenuTriggerRef}
                  className={styles.draftActionMenuTrigger}
                  appearance="primary"
                  size="small"
                  icon={<ChevronDown />}
                  iconOnly
                  aria-label="Дополнительные действия с черновиком"
                  disabled={busy !== null}
                  onClick={() => setActionMenuOpen(current => !current)}
                >
                  Дополнительные действия с черновиком
                </Button>
              )}
            >
              <div className={styles.draftActionMenu}>
                <Button
                  role="menuitem"
                  variant="ghost"
                  fullWidth
                  disabled={publicationBlocked}
                  onClick={() => {
                    setActionMenuOpen(false);
                    void openChangeReview();
                  }}
                >
                  Посмотреть изменения
                </Button>
                <Button
                  role="menuitem"
                  variant="ghost"
                  fullWidth
                  disabled={busy !== null || localErrors.length > 0}
                  onClick={() => {
                    setActionMenuOpen(false);
                    void validate();
                  }}
                >
                  Проверить настройки
                </Button>
                <Button
                  role="menuitem"
                  variant="ghost"
                  fullWidth
                  disabled={busy !== null}
                  onClick={() => {
                    setActionMenuOpen(false);
                    setRailSection('versions');
                  }}
                >
                  <History size={16} aria-hidden="true" />
                  История версий
                </Button>
                <div className={styles.draftActionMenuDivider} role="separator" />
                <Button
                  role="menuitem"
                  variant="danger-ghost"
                  fullWidth
                  disabled={busy !== null}
                  onClick={() => {
                    setActionMenuOpen(false);
                    void abandon();
                  }}
                >
                  Отказаться от черновика…
                </Button>
              </div>
            </Popover>
          </div>
        </>,
        navigationActionsTarget,
      )}
      <PushQualityResizableRailLayout
        storageKey="push-quality-profile-editor-rail-width-v1"
        resizeAriaLabel="Изменить ширину правой области профиля"
        railAriaLabel="Правая область профиля"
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
            <ProfileIdentityPanel
              form={form}
              update={update}
              validation={localValidation}
              readOnly={readOnly}
            />
            <EvaluatorConfigurationPanel
                projectId={projectId}
                form={form}
                update={update}
                formulaSelection={formulaSelection}
                onFormulaSelectionChange={handleFormulaSelectionChange}
                onVisibleGroupCountChange={setVisibleGroupCount}
                onVisibleEvaluatorCountChange={setVisibleEvaluatorCount}
                evaluatorParticipationDefaults={evaluatorParticipationDefaults}
                onEvaluatorParticipationDefaultChange={(evaluatorCode, value) => {
                  setEvaluatorParticipationDefaults(current => {
                    const next = { ...current };
                    if (value === undefined) delete next[evaluatorCode];
                    else next[evaluatorCode] = value;
                    return next;
                  });
                }}
                onEvaluatorLabelsChange={handleEvaluatorLabelsChange}
                onContentReady={alignDeepLinkedSection}
                formulaValidationMessages={localValidation.fieldErrors.formula}
                validationMessages={localValidation.fieldErrors.evaluators}
                readOnly={readOnly}
            />
          </>
        )}
        rail={(
          <>
            <SectionNavigation
              activeItemId={railSection}
              ariaLabel="Навигация правой области профиля"
              contentRole="tablist"
              indicatorCacheKey={`push-profile-rail-navigation-${draftId}`}
              mobileNavigation={(
                <PushSelect
                  value={railSection}
                  options={PROFILE_RAIL_SECTIONS.map(item => ({ value: item.id, label: item.label }))}
                  aria-label="Навигация правой области профиля"
                  onChange={(_, data) => setRailSection(data.value as ProfileRailSection)}
                />
              )}
            >
              {PROFILE_RAIL_SECTIONS.map(item => {
                const selected = railSection === item.id;
                return (
                  <button
                    key={item.id}
                    id={`profile-rail-tab-${item.id}`}
                    type="button"
                    role="tab"
                    aria-controls={selected ? item.panelId : undefined}
                    aria-selected={selected}
                    data-highlight-id={item.id}
                    data-state={selected ? 'active' : 'inactive'}
                    tabIndex={selected ? 0 : -1}
                    onClick={() => setRailSection(item.id)}
                    onKeyDown={event => handleProfileRailTabKeyDown(event, setRailSection)}
                  >
                    {item.label}
                  </button>
                );
              })}
            </SectionNavigation>
            <div
              className={styles.draftSummaryBody}
              data-push-quality-scroll-region="summary-content"
            >
              {railSection === 'summary' ? (
                <>
                  {form.scoreFormula && (
                    <PushScoreWeightRepairNotice
                      formula={form.scoreFormula}
                      evaluatorLabels={evaluatorLabels}
                      update={update}
                    />
                  )}
                  <ProfileDraftSummary
                    draft={draft}
                    form={form}
                    formDirty={formDirty}
                    localErrors={localErrors}
                    canPublish={canPublish}
                  />
                </>
              ) : railSection === 'formula' ? (
                <ProfileFormulaRailPanel
                  form={form}
                  labels={evaluatorLabels}
                  selection={formulaSelection}
                  onSelectionChange={handleFormulaSelectionChange}
                  selectionNotice={formulaSelectionNotice}
                  readOnly={readOnly}
                />
              ) : railSection === 'versions' ? (
                <ProfileDraftVersions
                  projectId={projectId}
                  familyId={draft.profileFamilyId}
                  versions={resources.versions.data ?? []}
                  evaluatorLabels={evaluatorLabels}
                  isLoading={resources.versions.isLoading}
                  isError={resources.versions.isError}
                  selectedDraftId={draft.id}
                  activeDraft={draft}
                />
              ) : (
                <PushProfileAuditsPanel
                  key={`${projectId}:${draft.profileFamilyId}`}
                  projectId={projectId}
                  familyId={draft.profileFamilyId}
                />
              )}
            </div>
          </>
        )}
      />
      <Modal
        isOpen={Boolean(changeReview)}
        onClose={() => {
          if (busy !== null) return;
          dismissChangeReview();
        }}
        beforeClose={() => busy === null}
        title="Изменения перед публикацией"
        maxWidth="760px"
        footer={(
          <>
            <Button
              type="button"
              variant="secondary"
              disabled={busy !== null}
              onClick={dismissChangeReview}
            >
              Отмена
            </Button>
            <Button
              type="button"
              variant="primary"
              disabled={!reviewCanPublish}
              onClick={() => {
                void publishReviewedRevision(undefined, hasPartialReviewBase || reviewedBaseVersion.isError);
              }}
            >
              {busy === 'publish' ? 'Публикуем…' : 'Подтвердить публикацию'}
            </Button>
          </>
        )}
      >
        {changeReview && (
          <div className={styles.profileVersionDiff}>
            <p className={styles.profileVersionDiffHeadline}>
              {changeReview.baseProfileVersion === null
                ? `Первая публикация → Черновик, редакция ${changeReview.revision}`
                : `Исходная версия ${changeReview.baseProfileVersion} → Черновик, редакция ${changeReview.revision}`}
            </p>
            <p className={styles.profileVersionDiffHint}>
              Публикация создаст неизменяемую версию только из этой сохранённой редакции.
            </p>
            {changeReviewError && (
              <PushFeedbackBanner intent="warning">
                <PushFeedbackBody>{changeReviewError}</PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {hasPartialReviewBase && (
              <PushFeedbackBanner intent="error" title="Исходная версия недоступна">
                <PushFeedbackBody>
                  Происхождение черновика задано неполно. Сравнение и публикация остановлены.
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {hasCompleteReviewBase && reviewedBaseVersion.isLoading && (
              <PushSpinner label="Загружаем точную исходную версию…" />
            )}
            {hasCompleteReviewBase && reviewedBaseVersion.isError && (
              <PushFeedbackBanner intent="error" title="Исходная версия недоступна">
                <PushFeedbackBody>
                  {pushProfileErrorMessage(reviewedBaseVersion.error)} Сравнение не заменено пустым списком изменений.
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {reviewDiff && <ProfileVersionDiffSections
              diff={reviewDiff}
              noChangesMessage="Сохранённая редакция не отличается от исходной версии."
              evaluatorLabels={evaluatorLabels}
            />}
            <details className={styles.profileVersionDiffTechnical}>
              <summary>Технические сведения</summary>
              <dl>
                <div><dt>Редакция черновика</dt><dd>{changeReview.revision}</dd></div>
                <div><dt>ETag редакции</dt><dd><code>{changeReview.etag}</code></dd></div>
                {changeReview.baseProfileId && (
                  <div><dt>ID исходного снимка</dt><dd><code>{changeReview.baseProfileId}</code></dd></div>
                )}
                {changeReview.baseProfileVersion !== null && (
                  <div><dt>Номер исходной версии</dt><dd>{changeReview.baseProfileVersion}</dd></div>
                )}
                {changeReview.configFingerprint && (
                  <div><dt>Fingerprint черновика</dt><dd><code>{changeReview.configFingerprint}</code></dd></div>
                )}
                {reviewedBaseVersion.data && (
                  <div><dt>Fingerprint исходной формы</dt><dd><code>{reviewedBaseVersion.data.formFingerprint}</code></dd></div>
                )}
              </dl>
            </details>
          </div>
        )}
      </Modal>
    </div>
  );
};
