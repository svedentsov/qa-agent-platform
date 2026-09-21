import {
  DetailsDrawer,
  DetailsDrawerActionBar,
  DetailsDrawerPeekHeader,
  Switch,
} from '../../components';
import {
  Maximize2,
  Minimize2,
  Save,
} from 'lucide-react';
import React, { useEffect, useRef, useState } from 'react';
import {
  PushButton,
  PushField,
  PushInput,
  PushPageState,
  PushText,
  PushTextarea,
} from './PushQualityPlatformUi';
import type {
  PushScoreFormulaDefinition,
  PushScoreThresholdOperator,
} from './pushProfileApi';
import type { PushScoreBandBoundaryValues } from './pushProfileScoreFormula';
import drawerStyles from './PushEvaluatorDetailsDrawer.module.css';
import styles from './PushProfileGroupDetailsDrawer.module.css';

type FormulaGroup = PushScoreFormulaDefinition['groups'][number];

const AGGREGATION_LABELS: Record<FormulaGroup['aggregation'], string> = {
  MAXIMUM: 'Максимум',
  AVERAGE: 'Среднее',
  MINIMUM: 'Минимум',
  P50: 'P50',
  P95: 'P95',
  P99: 'P99',
};

const THRESHOLD_OPERATOR_SYMBOLS: Record<PushScoreThresholdOperator, string> = {
  EQUAL: '=',
  GREATER_THAN: '>',
  GREATER_THAN_OR_EQUAL: '≥',
  LESS_THAN: '<',
  LESS_THAN_OR_EQUAL: '≤',
};

const formatScore = (value: number): string => value.toLocaleString('ru-RU', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

const formatWeight = (value: number): string => `${value.toLocaleString('ru-RU', {
  maximumFractionDigits: 0,
})}%`;

export type PushProfileGroupDetails = {
  group: FormulaGroup;
  description: string;
  enabled: boolean;
  evaluatorCount: number;
  participatesInCalculation: boolean;
  hardGate: boolean;
  thresholdOperator: PushScoreThresholdOperator;
  minimumScore: number;
  boundaries: PushScoreBandBoundaryValues;
  checks: PushProfileGroupCheck[];
};

export type PushProfileGroupCheck = {
  evaluatorCode: string;
  label: string;
  enabled: boolean;
};

export type PushProfileGroupDetailsDraft = {
  label: string;
  description: string;
  checkEnabled: Record<string, boolean>;
};

const draftFromDetails = (
  details: PushProfileGroupDetails,
): PushProfileGroupDetailsDraft => ({
  label: details.group.label,
  description: details.description,
  checkEnabled: Object.fromEntries(details.checks.map(check => [
    check.evaluatorCode,
    check.enabled,
  ])),
});

const draftsEqual = (
  left: PushProfileGroupDetailsDraft | null,
  right: PushProfileGroupDetailsDraft | null,
): boolean => Boolean(left && right
  && left.label === right.label
  && left.description === right.description
  && JSON.stringify(left.checkEnabled) === JSON.stringify(right.checkEnabled));

export type PushProfileGroupDetailsDrawerProps = {
  readOnly?: boolean;
  open: boolean;
  details: PushProfileGroupDetails | null;
  restoreFocusTarget?: () => HTMLElement | null;
  onClose: () => boolean | void | Promise<boolean | void>;
  onSave: (draft: PushProfileGroupDetailsDraft) => void | Promise<void>;
  onDirtyChange?: (dirty: boolean) => void;
};

export const PushProfileGroupDetailsDrawer: React.FC<
  PushProfileGroupDetailsDrawerProps
> = ({
  readOnly = false,
  open,
  details,
  restoreFocusTarget,
  onClose,
  onSave,
  onDirtyChange,
}) => {
  const [expanded, setExpanded] = useState(false);
  const [draft, setDraft] = useState<PushProfileGroupDetailsDraft | null>(null);
  const [savedDraft, setSavedDraft] = useState<PushProfileGroupDetailsDraft | null>(null);
  const contentRef = useRef<HTMLElement>(null);
  const title = details?.group.label || 'Описание группы';
  // A closed drawer has no draft to compare. Treat that initial state as
  // clean so opening a group never triggers the unsaved-changes guard.
  const dirty = Boolean(draft && savedDraft && !draftsEqual(draft, savedDraft));

  useEffect(() => {
    if (!open) {
      setExpanded(false);
      setDraft(null);
      setSavedDraft(null);
      onDirtyChange?.(false);
      return;
    }
    if (!details) return;
    const nextDraft = draftFromDetails(details);
    setDraft(nextDraft);
    setSavedDraft(nextDraft);
    onDirtyChange?.(false);
  }, [details?.group.groupId, onDirtyChange, open]);

  useEffect(() => {
    onDirtyChange?.(dirty);
  }, [dirty, onDirtyChange]);

  useEffect(() => {
    const drawerBody = contentRef.current?.closest<HTMLElement>(
      '[data-details-drawer-body="true"]',
    );
    if (drawerBody) drawerBody.scrollTop = 0;
  }, [details?.group.groupId]);

  const close = async () => {
    const closed = await onClose();
    if (closed === false) return;
    setExpanded(false);
  };

  const cancelChanges = async () => {
    if (savedDraft) setDraft(savedDraft);
    onDirtyChange?.(false);
    const closed = await onClose();
    if (closed === false) return;
    setExpanded(false);
  };

  const saveChanges = async () => {
    if (readOnly || !draft) return;
    await onSave(draft);
    setSavedDraft(draft);
    onDirtyChange?.(false);
    const closed = await onClose();
    if (closed === false) return;
    setExpanded(false);
  };

  return (
    <DetailsDrawer
      open={open}
      onOpenChange={nextOpen => { if (!nextOpen) void close(); }}
      title={(
        <DetailsDrawerPeekHeader
          title={title}
          metadata={details ? {
            ariaLabel: 'Параметры группы',
            items: [
              { id: 'count', label: 'Проверок', value: details.evaluatorCount },
              { id: 'weight', label: 'Вес', value: formatWeight(details.group.weight) },
              {
                id: 'participation',
                label: 'Способ учёта',
                value: details.participatesInCalculation
                  ? 'Учитывается'
                  : 'Не учитывается',
              },
            ],
          } : undefined}
        />
      )}
      ariaLabel={details ? `Группа ${details.group.label}` : 'Описание группы'}
      size="large"
      modalType="non-modal"
      restoreFocusTarget={restoreFocusTarget}
      suppressRestoreFocusRingOnEscape
      variant="peek"
      expanded={expanded}
      headerActions={(
        <PushButton
          appearance="subtle"
          icon={expanded ? <Minimize2 /> : <Maximize2 />}
          className={drawerStyles.expandButton}
          aria-label={expanded ? 'Свернуть панель' : 'Развернуть панель'}
          aria-pressed={expanded}
          title={expanded ? 'Свернуть панель' : 'Развернуть панель'}
          onClick={() => setExpanded(value => !value)}
        />
      )}
    >
      <section
        ref={contentRef}
        className={`${drawerStyles.content} ${styles.content}`}
        aria-label="Настройки выбранной группы"
        data-group-details-drawer-area="editor"
      >
        {!details ? (
          <PushPageState
            kind="error"
            title="Группа не найдена"
            description="Выбранная группа больше не входит в формулу профиля. Закройте панель и обновите список."
          />
        ) : (
          <>
            <div className={styles.fields}>
              <PushField label="Название группы" required>
                <PushInput
                  readOnly={readOnly}
                  value={draft?.label ?? details.group.label}
                  aria-label={`Название группы «${details.group.label}»`}
                  onChange={(_, data) => {
                    setDraft(current => current
                      ? { ...current, label: data.value }
                      : current);
                  }}
                />
              </PushField>
              <PushField label="Описание группы">
                <PushTextarea
                  readOnly={readOnly}
                  value={draft?.description ?? details.description}
                  rows={3}
                  resize="vertical"
                  aria-label={`Описание группы «${details.group.label}»`}
                  onChange={(_, data) => {
                    setDraft(current => current
                      ? { ...current, description: data.value }
                      : current);
                  }}
                />
              </PushField>
            </div>
            <section className={styles.checks} aria-label="Включение проверок">
              <div className={styles.checksHeading}>
                <h3>Включение проверок</h3>
                <p>{readOnly
                  ? 'Проверки группы, сохранённые в этой версии профиля.'
                  : 'Выберите, какие проверки группы участвуют в профиле.'}</p>
              </div>
              {details.checks.length === 0 ? (
                <PushText size={300}>В группе пока нет проверок.</PushText>
              ) : (
                <div className={styles.checkList}>
                  {details.checks.map(check => {
                    const enabled = draft?.checkEnabled[check.evaluatorCode]
                      ?? check.enabled;
                    return (
                      <Switch
                        disabled={readOnly}
                        key={check.evaluatorCode}
                        className={styles.checkSwitch}
                        checked={enabled}
                        aria-label={`${check.label}: ${enabled ? 'Включена' : 'Выключена'}`}
                        label={(
                          <span className={styles.checkSwitchLabel}>
                            <span>{check.label}</span>
                            <code>{check.evaluatorCode}</code>
                          </span>
                        )}
                        onCheckedChange={nextEnabled => {
                          setDraft(current => current
                            ? {
                              ...current,
                              checkEnabled: {
                                ...current.checkEnabled,
                                [check.evaluatorCode]: nextEnabled,
                              },
                            }
                            : current);
                        }}
                      />
                    );
                  })}
                </div>
              )}
            </section>
            <section className={styles.summary} aria-label="Параметры расчёта группы">
              <h3>Параметры расчёта</h3>
              <dl className={styles.summaryGrid}>
                <div>
                  <dt>Состояние</dt>
                  <dd>{details.enabled ? 'Включена' : 'Выключена'}</dd>
                </div>
                <div>
                  <dt>Агрегация</dt>
                  <dd>{AGGREGATION_LABELS[details.group.aggregation]}</dd>
                </div>
                <div>
                  <dt>Блокирующая</dt>
                  <dd>{details.hardGate ? 'Включена' : 'Выключена'}</dd>
                </div>
                <div>
                  <dt>Порог</dt>
                  <dd>{THRESHOLD_OPERATOR_SYMBOLS[details.thresholdOperator]} {formatScore(details.minimumScore)}</dd>
                </div>
                <div>
                  <dt>Границы</dt>
                  <dd>
                    {formatScore(details.boundaries.redLowerInclusive)} · {formatScore(details.boundaries.yellowLowerInclusive)} · {formatScore(details.boundaries.greenLowerInclusive)}
                  </dd>
                </div>
              </dl>
            </section>
          </>
        )}
      </section>
      {details && !readOnly && (
        <DetailsDrawerActionBar className={styles.footer}>
          <PushButton
            appearance="secondary"
            disabled={!dirty}
            onClick={() => { void cancelChanges(); }}
          >
            Отменить изменения
          </PushButton>
          <PushButton
            appearance="primary"
            icon={<Save />}
            disabled={!dirty}
            onClick={() => { void saveChanges(); }}
          >
            Сохранить сведения
          </PushButton>
        </DetailsDrawerActionBar>
      )}
    </DetailsDrawer>
  );
};

export default PushProfileGroupDetailsDrawer;
