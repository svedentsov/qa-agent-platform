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
import { Popover } from '../../components/Popover';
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
  pushProfileWithProject,
} from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PushDataTable } from './PushDataTable';
import { PushEvaluatorDetailsDrawer } from './PushEvaluatorDetailsDrawer';
import { PushProfileGroupDetailsDrawer } from './PushProfileGroupDetailsDrawer';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushDecisionPolicyBuilder } from './PushDecisionPolicyBuilder';
import { PushScoreCalculationSettings } from './PushScoreCalculationSettings';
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
  defaultPushScoreFormula,
  PUSH_SCORE_GROUP_LIMIT,
  normalizePushProfileFormForScoring as normalizePushProfileFormForScoringModel,
  pushScoreBandValuesFor,
  upsertPushScoreBandOverride,
  type PushScoreBandBoundaryValues,
  pushScoreFormulaWeightCapacityIssues,
  reconcilePushScoreFormulaPreservingWeights,
  removePushScoreFormulaMemberPreservingWeights,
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
const PUSH_PROFILE_AUTOSAVE_DELAY_MS = 600;

const PUSH_PROFILE_DRAFT_SECTIONS = [
  { id: 'identity', label: 'Обзор', panelId: 'profile-draft-section-identity' },
  { id: 'evaluators', label: 'Параметры расчёта', panelId: 'profile-draft-section-evaluators' },
  { id: 'formula', label: 'Расчёт оценки', panelId: 'profile-draft-section-formula' },
] as const;

const EVALUATOR_TABLE_DESCRIPTION =
  'Выберите проверки и версии, которые войдут в профиль. Настройки каждой проверки берутся из выбранной версии.';

const PROFILE_EVALUATOR_FIXED_COLUMN_WIDTHS = {
  groupLabel: 162,
  description: 240,
  enabled: 86,
  participation: 96,
  accountingMode: 150,
  groupAccountingMode: 110,
  weight: 68,
  groupWeightSum: 68,
  aggregation: 88,
  hardGate: 120,
  boundaries: 120,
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
const PROFILE_EVALUATOR_BOUNDARIES_COLUMN_WIDTH = 166;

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
  ariaLabel,
  title,
  onEnabledChange,
}: {
  enabled: boolean;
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
type PushScoreTransitionBoundaryField = Exclude<
  PushScoreBoundaryField,
  'redLowerInclusive'
>;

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
      return `≥ ${formatPushScoreThreshold(values.greenLowerInclusive)}`;
  }
};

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

const PUSH_SCORE_TRANSITION_BOUNDARY_FIELDS: Array<{
  key: PushScoreTransitionBoundaryField;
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

const isValidPushScoreBoundaryValues = (
  values: PushScoreBandBoundaryValues,
): boolean => values.redLowerInclusive >= 0
  && values.redLowerInclusive < values.yellowLowerInclusive
  && values.yellowLowerInclusive < values.greenLowerInclusive
  && values.greenLowerInclusive < 1;

const PushScoreBoundariesCell = ({
  values,
  disabled = false,
  label,
  title,
  displayRanges = false,
  twoBoundaryEditor = false,
  onChange,
}: {
  values: PushScoreBandBoundaryValues;
  disabled?: boolean;
  label: string;
  title?: string;
  displayRanges?: boolean;
  twoBoundaryEditor?: boolean;
  onChange: (values: PushScoreBandBoundaryValues) => void;
}) => {
  const [draftValues, setDraftValues] = useState(() => ({
    redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
    yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
    greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
  }));
  const [editingField, setEditingField] = useState<PushScoreBoundaryField | null>(null);
  const [twoBoundaryEditorOpen, setTwoBoundaryEditorOpen] = useState(false);
  const twoBoundaryEditorTriggerRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (editingField !== null || twoBoundaryEditorOpen) return;
    setDraftValues({
      redLowerInclusive: formatPushScoreThreshold(values.redLowerInclusive),
      yellowLowerInclusive: formatPushScoreThreshold(values.yellowLowerInclusive),
      greenLowerInclusive: formatPushScoreThreshold(values.greenLowerInclusive),
    });
  }, [editingField, twoBoundaryEditorOpen, values]);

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

  const openTwoBoundaryEditor = () => {
    if (disabled) return;
    setDraftValues({
      redLowerInclusive: formatPushScoreThresholdInputValue(0),
      yellowLowerInclusive: formatPushScoreThresholdInputValue(values.yellowLowerInclusive),
      greenLowerInclusive: formatPushScoreThresholdInputValue(values.greenLowerInclusive),
    });
    setTwoBoundaryEditorOpen(true);
  };

  const closeTwoBoundaryEditor = () => {
    setTwoBoundaryEditorOpen(false);
  };

  const resetTwoBoundaryDraft = () => setDraftValues({
    redLowerInclusive: formatPushScoreThresholdInputValue(0),
    yellowLowerInclusive: formatPushScoreThresholdInputValue(values.yellowLowerInclusive),
    greenLowerInclusive: formatPushScoreThresholdInputValue(values.greenLowerInclusive),
  });

  const twoBoundaryLimits = (field: PushScoreTransitionBoundaryField) => ({
    minimum: field === 'yellowLowerInclusive' ? 0 : values.yellowLowerInclusive,
    maximum: field === 'yellowLowerInclusive' ? values.greenLowerInclusive : 0.99,
  });

  const nextTwoBoundaryValues = (
    field: PushScoreTransitionBoundaryField,
    value: number,
  ): PushScoreBandBoundaryValues => ({
    ...values,
    redLowerInclusive: 0,
    [field]: value,
  });

  const commitTwoBoundaryField = (field: PushScoreTransitionBoundaryField) => {
    const parsed = parsePushScoreThreshold(draftValues[field]);
    if (parsed === null) {
      resetTwoBoundaryDraft();
      return;
    }
    const next = nextTwoBoundaryValues(field, parsed);
    if (!isValidPushScoreBoundaryValues(next)) {
      resetTwoBoundaryDraft();
      return;
    }
    onChange(next);
    setDraftValues(current => ({
      ...current,
      [field]: formatPushScoreThresholdInputValue(parsed),
    }));
  };

  if (twoBoundaryEditor) {
    return (
      <div
        className={styles.boundariesCell}
        data-table-cell-control="true"
        title={title}
        aria-label={label}
      >
        <Popover
          triggerRef={twoBoundaryEditorTriggerRef}
          isOpen={twoBoundaryEditorOpen}
          onClose={closeTwoBoundaryEditor}
          position="bottom-start"
          ariaLabel={`Настройка ${label}`}
          trigger={(
            <button
              ref={twoBoundaryEditorTriggerRef}
              className={styles.boundariesRangeTrigger}
              type="button"
              disabled={disabled}
              aria-label={`Настроить ${label}`}
              onClick={event => {
                event.stopPropagation();
                openTwoBoundaryEditor();
              }}
            >
              {PUSH_SCORE_BOUNDARY_FIELDS.map(field => (
                <TableStatusBadge
                  key={field.key}
                  tone={field.tone}
                  className={styles.boundaryBadge}
                  data-boundary-tone={field.tone}
                >
                  <span className={styles.boundaryRangeValue}>
                    {formatPushScoreBoundaryRange(values, field.key)}
                  </span>
                </TableStatusBadge>
              ))}
            </button>
          )}
        >
          <div className={styles.boundariesEditor}>
            {PUSH_SCORE_TRANSITION_BOUNDARY_FIELDS.map(field => {
              const { minimum, maximum } = twoBoundaryLimits(field.key);
              return (
                <label className={styles.boundariesEditorField} key={field.key}>
                  <span>{field.label}</span>
                  <PushInput
                    className={styles.boundariesEditorInput}
                    size="small"
                    type="number"
                    inputMode="decimal"
                    min={minimum}
                    max={maximum}
                    step={0.01}
                    aria-label={`${field.label} ${label}`}
                    value={draftValues[field.key]}
                    disabled={disabled}
                    onWheelCapture={event => {
                      const nextValue = nextPushScoreWheelValue(
                        event,
                        minimum,
                        maximum,
                        0.01,
                      );
                      if (nextValue === null) return;
                      const next = nextTwoBoundaryValues(field.key, nextValue);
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
                      const next = nextTwoBoundaryValues(field.key, parsed);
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
                    onBlur={() => commitTwoBoundaryField(field.key)}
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
      className={styles.boundariesCell}
      data-table-cell-control="true"
      title={title}
      aria-label={label}
    >
      {PUSH_SCORE_BOUNDARY_FIELDS.map((field, fieldIndex) => {
        const minimum = fieldIndex === 0
          ? 0
          : values[PUSH_SCORE_BOUNDARY_FIELDS[fieldIndex - 1].key];
        const maximum = fieldIndex === PUSH_SCORE_BOUNDARY_FIELDS.length - 1
          ? 0.99
          : values[PUSH_SCORE_BOUNDARY_FIELDS[fieldIndex + 1].key];
        const displayValue = displayRanges && editingField === null
          ? formatPushScoreBoundaryRange(values, field.key)
          : draftValues[field.key];

        return (
          <div className={styles.boundaryItem} key={field.key}>
            <TableStatusBadge
              tone={field.tone}
              className={styles.boundaryBadge}
              data-boundary-tone={field.tone}
            >
              <PushInput
                className={styles.boundaryInput}
                size="small"
                type={editingField === field.key ? 'number' : 'text'}
                inputMode="decimal"
                min={minimum}
                max={maximum}
                step={0.01}
                aria-label={`${field.label} ${label}`}
                value={displayValue}
                disabled={disabled}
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
type EvaluatorFilterKey = 'selection' | 'accountingMode' | 'references';
type EvaluatorReferenceFilter = 'REQUIRED' | 'NOT_REQUIRED';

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
  selection: true,
  accountingMode: true,
  references: true,
};

const isEvaluatorFilterKey = (key: string): key is EvaluatorFilterKey => (
  key === 'selection' || key === 'accountingMode' || key === 'references'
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
  const [deletingFamilyIds, setDeletingFamilyIds] = useState<Set<string>>(new Set());
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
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
  const deleteFamilyResources = async (family: PushProfileFamily) => {
    const isDraft = family.status === 'DRAFT';
    const removesFamilyFromCatalog = family.status === 'ABANDONED'
      || family.status === 'RETIRED'
      || (isDraft && family.latestVersion === null);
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
  };
  const deleteFamilies = async (familiesToDelete: PushProfileFamily[]) => {
    if (deletingFamilyIds.size > 0 || resumingFamilyId || familiesToDelete.length === 0) return;
    if (familiesToDelete.some(family => !canDeleteFamily(family))) return;

    const isBulk = familiesToDelete.length > 1;
    const familyIds = new Set(familiesToDelete.map(family => family.profileFamilyId));
    const familyNames = familiesToDelete.map(family => `«${family.name}»`).join(', ');
    const family = familiesToDelete[0];
    const isDraft = family.status === 'DRAFT';
    const removesAlreadyClosedFamily = family.status === 'ABANDONED'
      || family.status === 'RETIRED';
    const confirmed = await confirmAction(isBulk ? {
      title: `Удалить выбранные профили (${familiesToDelete.length})?`,
      message: `Будут обработаны выбранные профили: ${familyNames}. Для каждого профиля выполнится действие удаления согласно его статусу, история сохранится.`,
      confirmLabel: `Удалить ${familiesToDelete.length}`,
      cancelLabel: 'Отмена',
      tone: 'danger',
    } : {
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

    setDeletingFamilyIds(familyIds);
    setDeleteError(null);
    let completedCount = 0;
    try {
      for (const familyToDelete of familiesToDelete) {
        await deleteFamilyResources(familyToDelete);
        completedCount += 1;
      }
      setSelectedIds(current => {
        const next = new Set(current);
        familyIds.forEach(id => next.delete(id));
        return next;
      });
    } catch (error) {
      const prefix = isBulk && completedCount > 0
        ? `Удалено ${completedCount} из ${familiesToDelete.length} выбранных профилей. `
        : '';
      setDeleteError(`${prefix}${pushProfileErrorMessage(error)}`);
      setSelectedIds(current => {
        const next = new Set(current);
        familiesToDelete.slice(0, completedCount).forEach(item => next.delete(item.profileFamilyId));
        return next;
      });
    } finally {
      await families.refetch();
      setDeletingFamilyIds(new Set());
    }
  };
  const continueProfileWork = async (family: PushProfileFamily) => {
    if (!canContinueFamily(family) || deletingFamilyIds.size > 0 || resumingFamilyId) return;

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
  const getProfileContextMenuItems = (
    family: PushProfileFamily,
    actionItems: PushProfileFamily[],
  ): ContextMenuItem[] => {
    const actionBusy = deletingFamilyIds.size > 0 || resumingFamilyId !== null;
    const hasMultipleSelection = actionItems.length > 1;
    const allSelectedFamiliesCanBeDeleted = actionItems.every(canDeleteFamily);
    return [
      {
        key: 'continue',
        label: 'Продолжить работу',
        icon: <Pencil size={16} aria-hidden="true" />,
        disabled: hasMultipleSelection || !canContinueFamily(family) || actionBusy,
        onClick: () => { void continueProfileWork(family); },
      },
      {
        key: 'delete',
        label: hasMultipleSelection
          ? `Удалить выбранные (${actionItems.length})`
          : 'Удалить',
        icon: <Trash2 size={16} aria-hidden="true" />,
        variant: 'danger',
        disabled: !allSelectedFamiliesCanBeDeleted || actionBusy,
        onClick: () => { void deleteFamilies(actionItems); },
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
        selectedIds={selectedIds}
        onSelectIds={setSelectedIds}
        processingIds={deletingFamilyIds.size > 0 || resumingFamilyId
          ? new Set([...deletingFamilyIds, resumingFamilyId].filter(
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
          Структура изменилась, но прежние неравные веса сохранены.
          Ниже показано точное пропорциональное перераспределение до 100%.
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
          ? `v${displayVersionNumber(selectedVersion.policyVersion)}`
          : currentValue ? 'Сохранённая версия' : 'Выберите версию';
        return <TableStatusBadge tone={currentValue ? 'info' : 'neutral'}>{label}</TableStatusBadge>;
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
  onGroupClick,
  onDeleteGroup,
  paginationTarget,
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
  onGroupClick: (group: GroupTableRow) => void;
  onDeleteGroup: (group: GroupTableRow) => void;
  paginationTarget?: HTMLElement | null;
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
  const evaluatorWeightSumsByGroup = useMemo(() => {
    const sums = new Map<string, number>();
    formula.evaluatorWeights.forEach(member => {
      if (!member.groupId) return;
      sums.set(member.groupId, (sums.get(member.groupId) ?? 0) + member.weight);
    });
    return sums;
  }, [formula.evaluatorWeights]);
  const topLevelWeightTotal = groups.reduce((sum, group) => sum + group.weight, 0)
    + formula.evaluatorWeights
      .filter(member => member.groupId === null)
      .reduce((sum, member) => sum + member.weight, 0);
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
        <span className={styles.profileNameStatic} title={row.label}>
          {row.label}
        </span>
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
        const countLabel = formatPushEvaluatorCount(count);
        return (
          <button
            type="button"
            className={styles.groupTableCountLink}
            data-table-cell-control="true"
            data-button-height="auto"
            aria-label={`Показать проверки группы «${row.label}»: ${countLabel}`}
            title={`Показать проверки группы «${row.label}»: ${countLabel}`}
            onClick={event => {
              event.stopPropagation();
              onGroupCountClick(row.groupId);
            }}
          >
            {countLabel}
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
          ariaLabel={`Статус — группа «${row.label}»: ${row.enabled ? 'Включена' : 'Выключена'}`}
          title={row.enabled ? 'Выключить группу' : 'Включить группу'}
          onEnabledChange={enabled => onSettingsChange(row.groupId, { enabled })}
        />
      ),
    },
    {
      key: 'participation',
      label: 'Способ учёта',
      headerTooltip: 'Определяет, как группа влияет на аудит: учитывается как группа или не учитывается. Выключенная группа недоступна для выбора.',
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
              disabled={!row.enabled}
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
      sortValue: row => row.weight,
      render: row => {
        const tone = row.enabled ? (topLevelWeightTotal === 100 ? 'success' : 'danger') : undefined;
        return (
          <PushScoreWeightCell
            value={row.weight}
            tone={tone}
            ariaLabel={`Вес группы «${row.label}»`}
            disabled={!row.enabled}
            title={!row.enabled
              ? 'Включите группу, чтобы настроить вес.'
              : undefined}
            onChange={weight => onGroupChange(row.groupId, { weight })}
          />
        );
      },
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
      render: row => {
        const weightSum = evaluatorWeightSumsByGroup.get(row.groupId) ?? 0;
        const tone = row.enabled ? (weightSum === 100 ? 'success' : 'danger') : undefined;
        const weightSumLabel = formatPushScoreWeight(weightSum);
        return (
          <button
            type="button"
            className={`${styles.groupTableCountLink} ${styles.groupWeightSum}`}
            data-table-cell-control="true"
            data-button-height="auto"
            data-group-weight-sum="true"
            data-tone={tone}
            aria-label={`Показать проверки группы «${row.label}»: ${weightSumLabel}`}
            title={`Показать проверки группы «${row.label}»: ${weightSumLabel}`}
            onClick={event => {
              event.stopPropagation();
              onGroupCountClick(row.groupId);
            }}
          >
            {weightSumLabel}
          </button>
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
            <TableStatusBadge tone="info">
              {GROUP_AGGREGATION_LABELS[currentValue as FormulaGroup['aggregation']]
                ?? currentValue}
            </TableStatusBadge>
          )}
        />
      ),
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
      order: 9,
      sortValue: row => `${row.boundaries.redLowerInclusive}:${row.boundaries.yellowLowerInclusive}:${row.boundaries.greenLowerInclusive}`,
      render: row => (
        <PushScoreBoundariesCell
          values={row.boundaries}
          disabled={!row.enabled}
          label={`Границы группы «${row.label}»`}
          title={!row.enabled
            ? 'Включите группу, чтобы настроить границы качества.'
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
      onRowClick={onGroupClick}
      onEdit={onGroupClick}
      onDelete={onDeleteGroup}
      deleteDisabled={groups.length <= 1}
      columnOrderRevision={13}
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

/** The profile only selects exact evaluator versions. */
const EvaluatorConfigurationPanel = ({
  projectId,
  form,
  update,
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
  evaluatorParticipationDefaults?: Readonly<Record<string, boolean>>;
  onEvaluatorParticipationDefaultChange?: (evaluatorCode: string, value?: boolean) => void;
  onEvaluatorLabelsChange?: (labels: ReadonlyMap<string, string>) => void;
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
  const [evaluatorAccountingModeFilter, setEvaluatorAccountingModeFilter] = useState<string | null>(null);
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
  const [groupDetailsId, setGroupDetailsId] = useState('');
  const [groupPaginationTarget, setGroupPaginationTarget] = useState<HTMLDivElement | null>(null);
  const [evaluatorPaginationTarget, setEvaluatorPaginationTarget] = useState<HTMLDivElement | null>(null);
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
    if (!onEvaluatorLabelsChange || !evaluators.data?.items) return;
    onEvaluatorLabelsChange(new Map(
      evaluators.data.items.map(evaluator => [evaluator.evaluatorCode, evaluator.label]),
    ));
  }, [evaluators.data?.items, onEvaluatorLabelsChange]);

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
  const evaluatorWeightSumsByGroup = useMemo(() => {
    const sums = new Map<string, number>();
    (form.scoreFormula?.evaluatorWeights ?? []).forEach(member => {
      if (member.groupId === null) return;
      sums.set(member.groupId, (sums.get(member.groupId) ?? 0) + member.weight);
    });
    return sums;
  }, [form.scoreFormula?.evaluatorWeights]);
  const topLevelWeightTotal = formulaGroups.reduce((sum, group) => sum + group.weight, 0)
    + (form.scoreFormula?.evaluatorWeights ?? [])
      .filter(member => member.groupId === null)
      .reduce((sum, member) => sum + member.weight, 0);
  const weightToneForEvaluator = (member: FormulaMember): 'success' | 'danger' | undefined => {
    const groupEnabled = member.groupId === null
      || (groupSettings[member.groupId]?.enabled ?? true);
    if (!groupEnabled) return undefined;
    const total = member.groupId === null
      ? topLevelWeightTotal
      : evaluatorWeightSumsByGroup.get(member.groupId) ?? 0;
    return total === 100 ? 'success' : 'danger';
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
      enabled: settings.enabled,
      evaluatorCount: evaluatorCountsByGroup.get(group.groupId) ?? 0,
      participatesInCalculation: group.participatesInCalculation,
      hardGate: settings.hardGate,
      thresholdOperator: normalizePushScoreThresholdOperator(settings.thresholdOperator),
      minimumScore: settings.minimumScore,
      boundaries: pushScoreBandValuesFor(form.scoreFormula, 'GROUP', group.groupId),
    };
  }, [evaluatorCountsByGroup, form.scoreFormula, formulaGroups, groupDetailsId, groupSettings]);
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
        label: 'Самостоятельные',
        count: countByMode.get(PUSH_SCORE_ACCOUNTING_MODE.STANDALONE) ?? 0,
        countTone: 'info' as const,
      },
      ...formulaGroups.map(group => ({
        value: group.groupId,
        label: group.label,
        count: countByMode.get(group.groupId) ?? 0,
        countTone: 'info' as const,
      })),
    ];
  }, [evaluatorExcludedCodes, evaluatorItems, evaluatorScoreMembers, formulaGroups]);
  useEffect(() => {
    if (evaluatorAccountingModeFilter
      && !evaluatorAccountingModeFilterOptions.some(option => (
        option.value === evaluatorAccountingModeFilter
      ))) {
      setEvaluatorAccountingModeFilter(null);
    }
  }, [evaluatorAccountingModeFilter, evaluatorAccountingModeFilterOptions]);
  const accountingModeLabelForEvaluator = (evaluator: PushEvaluatorSummaryV1): string => {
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
  const openEvaluatorDetails = useCallback(async (evaluator: PushEvaluatorSummaryV1) => {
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
      const matchesAccountingMode = evaluatorAccountingModeFilter === null
        || evaluatorAccountingModeForCode(evaluator.evaluatorCode)
          === evaluatorAccountingModeFilter;
      const hasReferences = (evaluator.requiredReferenceTypes ?? []).length > 0;
      const matchesReferences = evaluatorReferenceFilter === null
        || (evaluatorReferenceFilter === 'REQUIRED' && hasReferences)
        || (evaluatorReferenceFilter === 'NOT_REQUIRED' && !hasReferences);
      return matchesSearch
        && matchesSelection
        && matchesAccountingMode
        && matchesReferences;
    });
  }, [
    evaluatorAccountingModeFilter,
    evaluatorExcludedCodes,
    evaluatorItems,
    evaluatorReferenceFilter,
    evaluatorSearch,
    evaluatorSelectionFilter,
    evaluatorScoreMembers,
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
    patch: Partial<Pick<FormulaGroup, 'label' | 'weight' | 'aggregation' | 'participatesInCalculation'>>,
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
          >
            {!evaluator.versionRef.evaluatorVersionId ? (
              <PushText size={300} title="Входит в профиль автоматически">
                Входит в профиль автоматически
              </PushText>
            ) : selected.has(evaluator.evaluatorCode) ? (
              <DraftEvaluatorVersionSelect
                projectId={projectId}
                evaluator={evaluator}
                value={selected.get(evaluator.evaluatorCode) ?? ''}
                disabled={!isEvaluatorActive(evaluator.evaluatorCode)}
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
        const isActive = isEvaluatorActive(evaluator.evaluatorCode);
        return (
          <PushScoreEnabledCell
            enabled={isActive}
            ariaLabel={`Статус — проверка «${evaluator.label}»: ${isActive ? 'Включена' : 'Выключена'}`}
            title={isActive ? 'Выключить проверку' : 'Включить проверку'}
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
            disabled={!isActive || !form.scoreFormula}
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
      sortValue: evaluator => evaluatorScoreMembers.get(evaluator.evaluatorCode)?.weight ?? null,
      render: evaluator => {
        const member = evaluatorScoreMembers.get(evaluator.evaluatorCode);
        if (!member) return <PushText size={300}>—</PushText>;
        return (
          <PushScoreWeightCell
            value={member.weight}
            tone={weightToneForEvaluator(member)}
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
      width: `${PROFILE_EVALUATOR_BOUNDARIES_COLUMN_WIDTH}px`,
      stretch: false,
      autoFitWidth: PROFILE_EVALUATOR_BOUNDARIES_COLUMN_WIDTH,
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
        const boundaries = form.scoreFormula
          ? pushScoreBandValuesFor(form.scoreFormula, 'EVALUATOR', evaluator.evaluatorCode)
          : DEFAULT_PUSH_SCORE_BAND_BOUNDARIES;
        return (
          <PushScoreBoundariesCell
            values={boundaries}
            disabled={!member || !isActive}
            label={`Пороги проверки «${evaluator.label}»`}
            displayRanges
            twoBoundaryEditor
            title={!member
              ? 'Сначала выберите проверку, чтобы настроить границы качества.'
              : !isActive
                ? 'Включите проверку, чтобы настроить границы качества.'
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
            disabled={!canConfigureFloor}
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
    setEvaluatorSelectionFilter('ALL');
    setEvaluatorAccountingModeFilter(null);
    setEvaluatorReferenceFilter(null);
  };

  const handleFilterVisibilityChange = (key: string, visible: boolean) => {
    if (!isEvaluatorFilterKey(key)) return;
    setFilterVisibility(current => ({ ...current, [key]: visible }));
    if (!visible) {
      if (key === 'selection') setEvaluatorSelectionFilter('ALL');
      if (key === 'accountingMode') setEvaluatorAccountingModeFilter(null);
      if (key === 'references') setEvaluatorReferenceFilter(null);
    }
  };

  const activeFilterCount = Number(evaluatorSelectionFilter !== 'ALL')
    + Number(evaluatorAccountingModeFilter !== null)
    + Number(evaluatorReferenceFilter !== null);

  const handleGroupCountClick = (groupId: string) => {
    setEvaluatorAccountingModeFilter(current => current === groupId ? null : groupId);
    setFilterVisibility(current => current.accountingMode
      ? current
      : { ...current, accountingMode: true });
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
          <div
            ref={setGroupPaginationTarget}
            className="table-section-heading-pagination-target"
          />
          <div className={styles.tableHeadingActions}>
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
        <PushProfileGroupsTable
          formula={form.scoreFormula ?? defaultPushScoreFormula(form.evaluatorBindings)}
          groups={formulaGroups}
          settings={groupSettings}
          evaluatorCountsByGroup={evaluatorCountsByGroup}
          onSettingsChange={updateGroupTableSettings}
          onGroupChange={updateScoreGroup}
          onBoundariesChange={(groupId, values) => updateScoreBandBoundaries('GROUP', groupId, values)}
          onGroupCountClick={handleGroupCountClick}
          onGroupClick={openGroupDetails}
          onDeleteGroup={deleteScoreGroup}
          paginationTarget={groupPaginationTarget}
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
                        key: 'accountingMode',
                        label: 'Способ учёта',
                        visible: filterVisibility.accountingMode,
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
                  {filterVisibility.accountingMode && (
                    <TableOptionFilterControl
                      label="Способ учёта"
                      value={evaluatorAccountingModeFilter}
                      options={evaluatorAccountingModeFilterOptions}
                      onChange={setEvaluatorAccountingModeFilter}
                      ariaLabel="Фильтр по способу учёта"
                      popoverLabel="Выбор способа учёта"
                      allOptionsLabel="Все варианты"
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
      <PushProfileGroupDetailsDrawer
        open={Boolean(groupDetailsId)}
        details={groupDetails}
        restoreFocusTarget={restoreGroupDetailsFocus}
        onClose={closeGroupDetails}
        onLabelChange={value => {
          if (groupDetailsId) updateScoreGroup(groupDetailsId, { label: value });
        }}
        onDescriptionChange={value => {
          if (groupDetailsId) updateGroupTableSettings(groupDetailsId, {
            description: value,
          });
        }}
        onDirtyChange={setGroupDetailsDirty}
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
  <section
    id="profile-draft-section-formula"
    className={styles.panel}
    aria-labelledby="profile-formula-title"
  >
    <div className={styles.panelHeading}>
      <div><h3 id="profile-formula-title">Расчёт оценки</h3></div>
      <p>Настройте вклад проверок в итоговую оценку.</p>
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
            У вас нет права на публикацию профиля. Черновик можно сохранить и проверить.
          </p>
        </section>
      )}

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
  const [evaluatorLabels, setEvaluatorLabels] = useState<ReadonlyMap<string, string>>(
    () => new Map(),
  );
  const handleEvaluatorLabelsChange = useCallback((labels: ReadonlyMap<string, string>) => {
    setEvaluatorLabels(labels);
  }, []);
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
  const formRef = useRef(form);
  const draftRef = useRef(draft);
  const etagRef = useRef(etag);
  const formRevisionRef = useRef(0);
  const previousFormRef = useRef(form);
  const autosaveTimerRef = useRef<number | null>(null);
  const autosaveQueueRef = useRef<Promise<void>>(Promise.resolve());
  formRef.current = form;
  draftRef.current = draft;
  etagRef.current = etag;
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
    if (previousFormRef.current === form) return;
    previousFormRef.current = form;
    formRevisionRef.current += 1;
  }, [form]);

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

  const update: FormUpdater = (updater) => {
    setForm((current) => {
      if (!current) return current;
      const next = normalizePushProfileFormForScoring(updater(current));
      formRef.current = next;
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
    const normalizedForm = normalizePushProfileFormForScoring(envelope.resource.form);
    draftRef.current = envelope.resource;
    formRef.current = normalizedForm;
    etagRef.current = envelope.etag;
    setDraft(envelope.resource);
    setForm(normalizedForm);
    setEtag(envelope.etag);
    setEvaluatorParticipationDefaults({});
    formDirtyRef.current = false;
    queryClient.setQueryData(pushProfileKeys.draft(projectId, draftId), envelope);
  };

  const showMutationError = useCallback((caught: unknown) => {
    const problem = mutationError(caught);
    setError(problem.message);
    setConflict(problem.conflict);
  }, []);

  const enqueueDraftSave = useCallback((
    snapshot: PushProfileForm,
    revision: number,
    automatic: boolean,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const operation = autosaveQueueRef.current.then(async () => {
      const currentDraft = draftRef.current;
      const currentEtag = etagRef.current;
      if (!currentDraft || !currentEtag) {
        throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
      }
      const envelope = await updatePushProfileDraft(
        projectId,
        currentDraft.id,
        currentEtag,
        snapshot,
      );
      draftRef.current = envelope.resource;
      etagRef.current = envelope.etag;
      setDraft(envelope.resource);
      setEtag(envelope.etag);
      setEvaluatorParticipationDefaults({});
      queryClient.setQueryData(pushProfileKeys.draft(projectId, draftId), envelope);
      if (automatic && formRevisionRef.current === revision) {
        setError(null);
        setConflict(false);
      }
      return envelope;
    });
    autosaveQueueRef.current = operation.then(
      () => undefined,
      caught => {
        if (automatic) showMutationError(caught);
      },
    );
    return operation;
  }, [draftId, projectId, queryClient, showMutationError]);

  useEffect(() => {
    if (
      !formDirty
      || !form
      || !draft
      || !canEditProfile
      || draft.status !== 'DRAFT'
    ) return undefined;

    if (autosaveTimerRef.current !== null) {
      window.clearTimeout(autosaveTimerRef.current);
    }
    const snapshot = form;
    const revision = formRevisionRef.current;
    autosaveTimerRef.current = window.setTimeout(() => {
      autosaveTimerRef.current = null;
      void enqueueDraftSave(snapshot, revision, true).catch(() => undefined);
    }, PUSH_PROFILE_AUTOSAVE_DELAY_MS);

    return () => {
      if (autosaveTimerRef.current !== null) {
        window.clearTimeout(autosaveTimerRef.current);
        autosaveTimerRef.current = null;
      }
    };
  }, [canEditProfile, draft?.id, draft?.status, enqueueDraftSave, form, formDirty]);

  const persistAll = async (): Promise<string> => {
    if (!etagRef.current) {
      throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
    }
    if (autosaveTimerRef.current !== null) {
      window.clearTimeout(autosaveTimerRef.current);
      autosaveTimerRef.current = null;
    }
    await autosaveQueueRef.current;
    const currentForm = formRef.current;
    const currentDraft = draftRef.current;
    const currentEtag = etagRef.current;
    if (!currentForm || !currentDraft || !currentEtag) return currentEtag ?? '';
    const isDirty = JSON.stringify(normalizePushProfileFormForScoring(currentForm))
      !== JSON.stringify(normalizePushProfileFormForScoring(currentDraft.form));
    if (!isDirty) return currentEtag;
    const errors = pushProfileFormErrors(currentForm);
    if (errors.length > 0) throw new Error(errors[0]);
    const envelope = await enqueueDraftSave(
      currentForm,
      formRevisionRef.current,
      false,
    );
    return envelope.etag;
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
      if (autosaveTimerRef.current !== null) {
        window.clearTimeout(autosaveTimerRef.current);
        autosaveTimerRef.current = null;
      }
      await autosaveQueueRef.current;
      const currentEtag = etagRef.current;
      if (!currentEtag) {
        throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
      }
      await abandonPushProfileDraft(
        projectId,
        draftId,
        currentEtag,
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
                onEvaluatorLabelsChange={handleEvaluatorLabelsChange}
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
          {formatPushScoreGroupParticipationLabel(row.participatesInCalculation)}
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
      render: member => (
        <span className={styles.staticTableValue}>{formatPushScoreWeight(member.weight)}</span>
      ),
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
                    Включены платформой
                  </dd>
                </div>
                <div>
                  <dt>Контрольная сумма неизменяемого снимка</dt>
                  <dd><code>{policyDigest ?? 'Не опубликована'}</code></dd>
                </div>
              </dl>
            </div>
          )}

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
