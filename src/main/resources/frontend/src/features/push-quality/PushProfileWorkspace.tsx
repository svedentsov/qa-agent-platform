import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ArrowLeft,
  Plus,
} from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { Button } from '../../components/elements';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  createPushProfileDraft,
  createPushProfileIdempotencyKey,
} from './pushProfileApi';
import {
  PUSH_PROFILE_ROOT,
  pushProfileErrorMessage,
  pushProfileFamilyHref,
  pushProfileWithProject,
} from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import {
  usePushProfileDraftResources,
  usePushProfileFamilies,
  usePushProfileFoundation,
} from './usePushProfileResources';
import styles from './PushProfileWorkspace.module.css';
import {
  PUSH_PROFILE_DRAFT_ACTIONS_ID,
  PUSH_PROFILE_VERSION_ACTIONS_ID,
  PUSH_PROFILE_DRAFT_SECTIONS,
  PushProfileDraftSection,
  profileDraftSectionFromHash,
  scrollProfileDraftSection,
  capabilityAllowed,
  ProfileLoading,
  ProfileError,
  decodePushProfileRouteSegment,
  VersionProfileTitle,
  ProfileHistoryDraft,
  PushProfileDraftView,
} from './profile/PushProfileDraftEditor';
import { PushProfileCatalogView } from './profile/PushProfileCatalogPanel';
import { PushProfileReadOnlyWorkspace } from './profile/PushProfilePublishedView';

export const PushProfileWorkspace: React.FC = () => {
  const { navigate, replace, pathname, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore((state) => state.setSelectedProjectId);
  const isCatalog = pathname === PUSH_PROFILE_ROOT || pathname === `${PUSH_PROFILE_ROOT}/`;
  const isCreate = pathname === `${PUSH_PROFILE_ROOT}/new`
    || pathname === `${PUSH_PROFILE_ROOT}/new/`;
  const profileFamilyMatch = !isCreate ? pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/([^/]+)\/?$/,
  ) : null;
  const isProfileFamilyRoute = Boolean(profileFamilyMatch);
  const profileParameters = useMemo(() => new URLSearchParams(search), [search]);
  const projectIdParameters = profileParameters.getAll('projectId');
  const requestedProjectId = projectIdParameters[0]?.trim() ?? '';
  const hasExactProfileProject = projectIdParameters.length === 1
    && Boolean(requestedProjectId);
  const [projectId, setProjectId] = useState(
    isProfileFamilyRoute && !hasExactProfileProject
      ? ''
      : requestedProjectId || storedProjectId || '',
  );
  const [draftSection, setDraftSection] = useState<PushProfileDraftSection>(() => (
    profileDraftSectionFromHash(window.location.hash)
  ));
  const pendingSectionScrollRef = useRef<PushProfileDraftSection | null>(null);
  const cancelSectionScrollRef = useRef<(() => void) | null>(null);
  const handleVisibleSectionChange = useCallback((section: PushProfileDraftSection) => {
    // Scroll-spy must not retarget the underline through intermediate sections
    // while an explicit navigation is still moving to its destination.
    if (pendingSectionScrollRef.current === null) setDraftSection(section);
  }, []);
  const [versionProfileTitle, setVersionProfileTitle] = useState<VersionProfileTitle | null>(null);
  const creatingProfileRef = useRef(false);
  const [profileCreationBusy, setProfileCreationBusy] = useState(false);
  const [profileCreationError, setProfileCreationError] = useState<string | null>(null);

  useEffect(() => {
    if (isProfileFamilyRoute && !hasExactProfileProject) {
      if (projectId) setProjectId('');
      return;
    }
    if (requestedProjectId && requestedProjectId !== projectId) {
      setProjectId(requestedProjectId);
      setStoredProjectId(requestedProjectId);
    }
  }, [
    hasExactProfileProject,
    isProfileFamilyRoute,
    projectId,
    requestedProjectId,
    setStoredProjectId,
  ]);

  const routeFamilyId = profileFamilyMatch
    ? decodePushProfileRouteSegment(profileFamilyMatch[1])
    : '';
  const draftParameters = profileParameters.getAll('draftId');
  const versionParameters = profileParameters.getAll('version');
  const selectedDraftId = draftParameters[0]?.trim() || '';
  const selectedVersionText = versionParameters[0] || '';
  const selectedProfileVersion = /^[1-9][0-9]*$/.test(selectedVersionText)
    ? Number(selectedVersionText)
    : 0;
  const invalidProfileSelection = isProfileFamilyRoute && (
    !routeFamilyId
    || !hasExactProfileProject
    || draftParameters.length > 1
    || versionParameters.length > 1
    || (draftParameters.length === 1 && !selectedDraftId)
    || (versionParameters.length === 1 && selectedProfileVersion === 0)
    || (draftParameters.length === 1 && versionParameters.length === 1)
    || [...profileParameters.keys()].some(key => (
      key !== 'projectId' && key !== 'draftId' && key !== 'version'
    ))
  );
  const isRemovedProfileRoute = pathname.startsWith(`${PUSH_PROFILE_ROOT}/`)
    && !isCreate
    && !isProfileFamilyRoute;
  const isInvalidProfileRoute = invalidProfileSelection || isRemovedProfileRoute;
  const hasDraftSelection = isProfileFamilyRoute
    && !isInvalidProfileRoute
    && draftParameters.length === 1;
  const hasVersionSelection = isProfileFamilyRoute
    && !isInvalidProfileRoute
    && versionParameters.length === 1;
  const profileDetailRouteKey = hasDraftSelection
    ? `draft:${routeFamilyId}:${selectedDraftId}`
    : hasVersionSelection
      ? `version:${routeFamilyId}:${selectedProfileVersion}`
      : isProfileFamilyRoute && !isInvalidProfileRoute
        ? `family:${routeFamilyId}`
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
  const currentDraftId = hasDraftSelection ? selectedDraftId : '';
  const profileProjectId = isProfileFamilyRoute && !hasExactProfileProject
    ? ''
    : projectId;
  const foundation = usePushProfileFoundation(profileProjectId);
  const families = usePushProfileFamilies(profileProjectId);
  const draftResources = usePushProfileDraftResources(profileProjectId, currentDraftId);
  const draftProfileName = draftResources.draft.data?.resource.form.name.trim();
  const draftAllowsEditing = draftResources.draft.data?.resource.status === 'DRAFT';
  const selectedFamily = families.data?.find(
    family => family.profileFamilyId === routeFamilyId,
  );
  const activeFamilyDraft: ProfileHistoryDraft | null | undefined = !families.data
    ? undefined
    : selectedFamily?.draftId
      && selectedFamily.draftRevision !== null
      ? {
        id: selectedFamily.draftId,
        revision: selectedFamily.draftRevision,
        status: 'DRAFT',
        updatedBy: selectedFamily.updatedBy,
        updatedAt: selectedFamily.updatedAt,
      }
      : null;

  useEffect(() => {
    if (!isProfileFamilyRoute
      || isInvalidProfileRoute
      || hasDraftSelection
      || hasVersionSelection
      || !selectedFamily) return;
    const nextHref = selectedFamily.draftId
      ? pushProfileFamilyHref(
        selectedFamily.profileFamilyId,
        projectId,
        { draftId: selectedFamily.draftId },
      )
      : selectedFamily.latestVersion
        ? pushProfileFamilyHref(
          selectedFamily.profileFamilyId,
          projectId,
          { version: selectedFamily.latestVersion },
        )
        : null;
    if (nextHref && `${pathname}${search}` !== nextHref) replace(nextHref);
  }, [
    hasDraftSelection,
    hasVersionSelection,
    isInvalidProfileRoute,
    isProfileFamilyRoute,
    pathname,
    projectId,
    replace,
    search,
    selectedFamily,
  ]);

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
      if (window.location.hash === '#profile-draft-section-formula') {
        setDraftSection('identity');
        replace(`${pathname}${search}`);
        return;
      }
      setDraftSection(profileDraftSectionFromHash(window.location.hash));
    };
    syncSectionFromHash();
    window.addEventListener('hashchange', syncSectionFromHash);
    return () => window.removeEventListener('hashchange', syncSectionFromHash);
  }, [pathname, profileDetailRouteKey, replace, search]);

  useEffect(() => () => {
    cancelSectionScrollRef.current?.();
  }, [profileDetailRouteKey]);

  const selectDraftSection = (sectionId: string) => {
    const item = PUSH_PROFILE_DRAFT_SECTIONS.find((section) => section.id === sectionId);
    if (!item) return;
    cancelSectionScrollRef.current?.();
    pendingSectionScrollRef.current = item.id;
    setDraftSection(item.id);
    navigate(`${pathname}${search}#${item.panelId}`);
    const frame = window.requestAnimationFrame(() => {
      cancelSectionScrollRef.current = scrollProfileDraftSection(item.panelId, 'smooth', () => {
        pendingSectionScrollRef.current = null;
      });
    });
    cancelSectionScrollRef.current = () => {
      window.cancelAnimationFrame(frame);
      pendingSectionScrollRef.current = null;
    };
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
      navigate(pushProfileFamilyHref(
        envelope.resource.profileFamilyId,
        projectId,
        { draftId: envelope.resource.id },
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
      title={hasDraftSelection && draftProfileName
        ? draftProfileName
        : versionProfileName
          ? versionProfileName
          : 'Профили проверки'}
      projectId={projectId}
      onProjectChange={onProjectChange}
      contextNavigation={profileDetailRouteKey ? {
        kind: 'anchors',
        ariaLabel: 'Разделы профиля',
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
        ) : hasDraftSelection && canEditProfile && draftAllowsEditing ? (
          <div
            id={PUSH_PROFILE_DRAFT_ACTIONS_ID}
            className={styles.draftNavigationActionHost}
            role="group"
            aria-label="Действия с черновиком"
          />
        ) : hasVersionSelection && canEditProfile ? (
          <div
            id={PUSH_PROFILE_VERSION_ACTIONS_ID}
            className={styles.draftNavigationActionHost}
            role="group"
            aria-label="Действия с опубликованной версией"
          />
        ) : isProfileFamilyRoute && !isInvalidProfileRoute ? (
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
        ) : isInvalidProfileRoute ? (
          <div className={styles.emptyState}>
            <h3>Ссылка на профиль не поддерживается</h3>
            <p>Выберите черновик или опубликованную версию из списка профилей.</p>
            <Button
              as="a"
              href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
            >
              К профилям
            </Button>
          </div>
        ) : !catalog || !capabilities ? null : isCatalog ? (
          <PushProfileCatalogView
            projectId={projectId}
            catalog={catalog}
            canEdit={canEditProfile}
          />
        ) : isCreate ? (
          <ProfileLoading label="Возвращаем к списку профилей…" />
        ) : isProfileFamilyRoute && !hasDraftSelection && !hasVersionSelection ? (
          families.isLoading ? (
            <ProfileLoading label="Определяем доступную версию профиля…" />
          ) : families.isError ? (
            <ProfileError
              error={families.error}
              onRetry={() => { void families.refetch(); }}
            />
          ) : !selectedFamily ? (
            <div className={styles.emptyState}>
              <h3>Профиль не найден</h3>
              <p>Проверьте адрес или откройте профиль из списка.</p>
              <Button
                as="a"
                href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
              >
                К профилям
              </Button>
            </div>
          ) : (
            <div className={styles.emptyState}>
              <h3>У профиля нет доступной версии</h3>
              <p>В этом семействе нет активного черновика или опубликованной версии.</p>
              <Button
                as="a"
                href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
              >
                К профилям
              </Button>
            </div>
          )
        ) : hasDraftSelection ? (
          <PushProfileDraftView
            key={`${profileProjectId}:${routeFamilyId}:${currentDraftId}`}
            projectId={projectId}
            familyId={routeFamilyId}
            draftId={currentDraftId}
            resources={draftResources}
            canEditProfile={canEditProfile}
            canPublish={canPublish}
            onSectionChange={handleVisibleSectionChange}
          />
        ) : hasVersionSelection ? (
          <PushProfileReadOnlyWorkspace
            projectId={projectId}
            familyId={routeFamilyId}
            version={selectedProfileVersion}
            canEdit={canEditProfile}
            activeDraft={activeFamilyDraft}
            onSectionChange={handleVisibleSectionChange}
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
