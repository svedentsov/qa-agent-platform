import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushSelect,
  PushStatusBadge,
} from '../PushQualityPlatformUi';
import {
  ChevronDown,
  Lock,
} from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import {
  useCallback,
  useEffect,
  useRef,
  useState,
} from 'react';
import { createPortal } from 'react-dom';
import { Button } from '../../../components/elements';
import { Popover } from '../../../components/Popover';
import { SectionNavigation } from '../../../components/toggle-group';
import { useRouter } from '../../../hooks/useRouter';
import {
  createPushProfileVersionDraft,
  createPushProfileIdempotencyKey,
  makeDefaultPushProfileVersion,
  retirePushProfileVersion,
  type PushProfileVersionDetail,
} from '../pushProfileApi';
import {
  pushProfileErrorMessage,
  pushProfileFamilyHref,
} from '../pushProfileModel';
import { pushProfileKeys } from '../pushProfileQueryKeys';
import { PushProfileAuditsPanel } from '../PushProfileAuditsPanel';
import { PushQualityResizableRailLayout } from '../PushQualityResizableRailLayout';
import type { FormulaSelection } from '../pushProfileFormulaOverviewModel';
import {
  hydratePushProfileFormForReadOnly,
  isPushScoreEntityActive,
} from '../pushProfileScoreFormula';
import { usePushProfileVersionResources } from '../usePushProfileResources';
import styles from '../PushProfileWorkspace.module.css';
import {
  PUSH_PROFILE_VERSION_ACTIONS_ID,
  PUSH_PROFILE_DRAFT_SECTIONS,
  PROFILE_RAIL_SECTIONS,
  ProfileRailSection,
  handleProfileRailTabKeyDown,
  pushProfileFormValidationForEditor,
  PushProfileDraftSection,
  scrollProfileDraftSection,
  formatDate,
  statusLabel,
  statusTone,
  ProfileLoading,
  ProfileError,
  immutableProfileUpdate,
  ProfileIdentityPanel,
  ProfileFormulaRailPanel,
  EvaluatorConfigurationPanel,
  ProfileNotice,
  ProfileHistoryDraft,
  ProfileDraftVersions,
} from './PushProfileDraftEditor';

const PublishedProfileSummary = ({
  detail,
}: {
  detail: PushProfileVersionDetail;
}) => {
  const { version, form } = detail;
  const groupCount = form.scoreFormula?.groups.length ?? 0;
  const groupWeight = form.scoreFormula?.groups.filter(isPushScoreEntityActive).reduce((sum, group) => sum + group.weight, 0) ?? 0;
  const minimumCoverage = form.scoreFormula
    ? `${Math.round(form.scoreFormula.minimumCoverage * 100)}%`
    : 'Не настроено';

  return (
    <>
      <section
        id="profile-rail-panel-summary"
        role="tabpanel"
        className={styles.draftSummarySection}
        aria-labelledby="profile-rail-tab-summary"
      >
        <div className={styles.draftSummaryHeading}>
          <h2 id="profile-version-summary-title">Сводка профиля</h2>
          <div className={styles.familyHeader}>
            <PushStatusBadge tone={statusTone(version.availabilityStatus)}>
              {statusLabel(version.availabilityStatus)}
            </PushStatusBadge>
            {version.defaultProfile && <PushStatusBadge tone="brand">По умолчанию</PushStatusBadge>}
          </div>
        </div>
        <p className={styles.draftSaveState}>Опубликованная версия неизменяема</p>
        <dl className={styles.draftSummaryFacts}>
          <div><dt>Версия</dt><dd>v{version.version}</dd></div>
          <div><dt>Проверок</dt><dd>{form.evaluatorBindings.length}</dd></div>
          <div><dt>Групп</dt><dd>{groupCount}</dd></div>
          <div><dt>Сумма весов групп</dt><dd>{groupCount > 0 ? `${groupWeight}%` : '—'}</dd></div>
          <div><dt>Минимальное покрытие</dt><dd>{minimumCoverage}</dd></div>
          <div><dt>Политика решения</dt><dd>{form.decisionPolicy ? 'Настроена' : 'Не настроена'}</dd></div>
          <div><dt>Обязательные системные ограничения</dt><dd>Включены платформой</dd></div>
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

export const PushProfileReadOnlyWorkspace = ({
  projectId,
  familyId,
  version,
  canEdit,
  activeDraft,
  onSectionChange,
  onProfileNameChange,
}: {
  projectId: string;
  familyId: string;
  version: number;
  canEdit: boolean;
  activeDraft?: ProfileHistoryDraft | null;
  onSectionChange: (section: PushProfileDraftSection) => void;
  onProfileNameChange: (name: string) => void;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const resources = usePushProfileVersionResources(projectId, familyId, version);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [retirementReason, setRetirementReason] = useState('SUPERSEDED');
  const [actionMenuOpen, setActionMenuOpen] = useState(false);
  const [navigationActionsTarget, setNavigationActionsTarget] = useState<HTMLElement | null>(null);
  const actionMenuTriggerRef = useRef<HTMLButtonElement>(null);
  const [railSection, setRailSection] = useState<ProfileRailSection>('summary');
  const [evaluatorLabels, setEvaluatorLabels] = useState<ReadonlyMap<string, string>>(
    () => new Map(),
  );
  const handleEvaluatorLabelsChange = useCallback((labels: ReadonlyMap<string, string>) => {
    setEvaluatorLabels(current => current.size === labels.size
      && [...labels].every(([code, label]) => current.get(code) === label)
      ? current
      : labels);
  }, []);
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
    setEvaluatorLabels(new Map());
  }, [familyId, projectId, version]);
  useEffect(() => {
    setNavigationActionsTarget(document.getElementById(PUSH_PROFILE_VERSION_ACTIONS_ID));
    setActionMenuOpen(false);
  }, [canEdit, familyId, projectId, version]);
  useEffect(() => {
    if (!formulaSelection) return;
    const form = resources.detail.data?.form;
    if (!form) return;
    const exists = formulaSelection.kind === 'GROUP'
      ? form.scoreFormula?.groups.some(group => group.groupId === formulaSelection.groupId)
      : form.scoreFormula?.evaluatorWeights.some(member => (
        member.evaluatorCode === formulaSelection.evaluatorCode
      ));
    if (!exists) {
      setFormulaSelection(null);
      setFormulaSelectionNotice('Выбранный элемент удалён из формулы. Показаны все строки.');
    }
  }, [formulaSelection, resources.detail.data?.form]);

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

  const createDraftFromVersion = (sourceVersion: number) => {
    if (!canEdit || busy !== null || activeDraft === undefined || activeDraft?.status === 'DRAFT') return;
    void run('new-version', async () => {
      const envelope = await createPushProfileVersionDraft(
        projectId,
        familyId,
        sourceVersion,
        createPushProfileIdempotencyKey('new-version'),
      );
      navigate(pushProfileFamilyHref(
        envelope.resource.profileFamilyId,
        projectId,
        { draftId: envelope.resource.id },
      ));
    });
  };

  if (resources.detail.isLoading && !resources.detail.data) {
    return <ProfileLoading label="Загружаем опубликованную версию…" />;
  }
  if (resources.detail.isError && !resources.detail.data) {
    return <ProfileError error={resources.detail.error} onRetry={() => { void resources.detail.refetch(); }} />;
  }
  if (!resources.detail.data) return null;
  const detail = resources.detail.data;
  const published = detail.version;
  const versions = resources.versions.data ?? [];
  const readOnlyForm = hydratePushProfileFormForReadOnly(detail.form);
  const activeDraftLoaded = activeDraft !== undefined;
  const activeDraftId = activeDraft?.status === 'DRAFT' ? activeDraft.id : null;
  const primaryActionLabel = !activeDraftLoaded
    ? 'Проверяем черновик…'
    : activeDraftId
      ? 'Продолжить редактирование'
      : busy === 'new-version' ? 'Создаём…' : 'Создать следующую версию';
  const startOrContinueEditing = () => {
    if (busy !== null || !canEdit || !activeDraftLoaded) return;
    if (activeDraftId) {
      navigate(pushProfileFamilyHref(familyId, projectId, { draftId: activeDraftId }));
      return;
    }
    createDraftFromVersion(version);
  };
  const runDefaultVersionAction = () => {
    setActionMenuOpen(false);
    void run('default', async () => {
      await makeDefaultPushProfileVersion(
        projectId,
        familyId,
        version,
        createPushProfileIdempotencyKey('make-default'),
      );
    });
  };
  const runRetireVersionAction = () => {
    setActionMenuOpen(false);
    void run('retire', async () => {
      await retirePushProfileVersion(
        projectId,
        familyId,
        version,
        retirementReason,
        createPushProfileIdempotencyKey('retire'),
      );
    });
  };

  return (
    <div
      className={`${styles.draftView} ${styles.versionView}`}
      data-push-profile-v1-version={published.version}
      data-push-profile-version-layout="split"
      data-push-profile-draft-layout="split"
    >
      {navigationActionsTarget && canEdit && createPortal(
        <div className={styles.draftPublishActionGroup}>
          <Button
            className={styles.draftPublishAction}
            appearance="primary"
            size="small"
            disabled={busy !== null || !activeDraftLoaded}
            onClick={startOrContinueEditing}
          >
            {primaryActionLabel}
          </Button>
          <Popover
            triggerRef={actionMenuTriggerRef}
            isOpen={actionMenuOpen}
            onClose={() => setActionMenuOpen(false)}
            position="bottom"
            role="menu"
            ariaLabel="Действия с опубликованной версией"
            trigger={(
              <Button
                ref={actionMenuTriggerRef}
                className={styles.draftActionMenuTrigger}
                appearance="primary"
                size="small"
                icon={<ChevronDown />}
                iconOnly
                aria-label="Действия с опубликованной версией"
                disabled={busy !== null || !activeDraftLoaded}
                onClick={() => setActionMenuOpen(current => !current)}
              >
                Действия с опубликованной версией
              </Button>
            )}
          >
            <div className={styles.draftActionMenu}>
              <Button
                role="menuitem"
                variant="ghost"
                fullWidth
                disabled={busy !== null
                  || published.defaultProfile
                  || published.availabilityStatus !== 'PUBLISHED'}
                onClick={runDefaultVersionAction}
              >
                {busy === 'default' ? 'Назначаем…' : 'Использовать по умолчанию'}
              </Button>
              <div className={styles.draftActionMenuDivider} role="separator" />
              <PushField label="Код причины вывода">
                <PushInput
                  value={retirementReason}
                  disabled={busy !== null || published.availabilityStatus !== 'PUBLISHED'}
                  onChange={(_, data) => setRetirementReason(data.value.toUpperCase().replace(/[^A-Z0-9_]/g, ''))}
                />
              </PushField>
              <Button
                role="menuitem"
                variant="danger-ghost"
                fullWidth
                disabled={busy !== null
                  || published.availabilityStatus !== 'PUBLISHED'
                  || !retirementReason}
                onClick={runRetireVersionAction}
              >
                {busy === 'retire' ? 'Выводим…' : 'Вывести из использования'}
              </Button>
            </div>
          </Popover>
        </div>,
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
              <PushFeedbackBanner intent="error" title="Операция не выполнена">
                <PushFeedbackBody>{error}</PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            <div className={styles.readOnlyForm}>
              <ProfileIdentityPanel
                form={readOnlyForm}
                update={immutableProfileUpdate}
                validation={pushProfileFormValidationForEditor(readOnlyForm)}
                readOnly
              />
              <EvaluatorConfigurationPanel
                projectId={projectId}
                form={readOnlyForm}
                update={immutableProfileUpdate}
                formulaSelection={formulaSelection}
                onFormulaSelectionChange={handleFormulaSelectionChange}
                onVisibleGroupCountChange={setVisibleGroupCount}
                onVisibleEvaluatorCountChange={setVisibleEvaluatorCount}
                onEvaluatorLabelsChange={handleEvaluatorLabelsChange}
                readOnly
              />
            </div>
          </>
        )}
        rail={(
          <>
            <SectionNavigation
              activeItemId={railSection}
              ariaLabel="Навигация правой области профиля"
              contentRole="tablist"
              indicatorCacheKey={`push-profile-rail-navigation-${published.profileId}`}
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
                  <PublishedProfileSummary detail={detail} />
                </>
              ) : railSection === 'formula' ? (
                <ProfileFormulaRailPanel
                  form={readOnlyForm}
                  labels={evaluatorLabels}
                  selection={formulaSelection}
                  onSelectionChange={handleFormulaSelectionChange}
                  selectionNotice={formulaSelectionNotice}
                  readOnly
                />
              ) : railSection === 'versions' ? (
                <ProfileDraftVersions
                  projectId={projectId}
                  familyId={familyId}
                  versions={versions}
                  evaluatorLabels={evaluatorLabels}
                  isLoading={resources.versions.isLoading}
                  isError={resources.versions.isError}
                  selectedVersion={published.version}
                  activeDraft={activeDraft}
                  canCreateDraftFromVersion={canEdit && activeDraftLoaded && !activeDraftId}
                  createDraftBusy={busy === 'new-version'}
                  onCreateDraftFromVersion={createDraftFromVersion}
                />
              ) : (
                <PushProfileAuditsPanel
                  key={`${projectId}:${familyId}`}
                  projectId={projectId}
                  familyId={familyId}
                />
              )}
            </div>
          </>
        )}
      />
    </div>
  );
};
