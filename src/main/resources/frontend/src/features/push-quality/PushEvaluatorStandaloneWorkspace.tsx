import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { Tabs } from '../../components/Tabs';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { can, canUseAdminControlPlane, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import { PushEvaluatorReviewComments } from './PushEvaluatorReviewComments';
import { PushEvaluatorVersionsPanel } from './PushEvaluatorVersionsPanel';
import { PushEvaluatorExecutionsPanel } from './PushEvaluatorExecutionsPanel';
import { PushEvaluatorUsagesSheet } from './PushEvaluatorUsagesSheet';
import { PushEvaluatorExecutionContractPanel } from './PushEvaluatorExecutionContractPanel';
import { PushEvaluatorMappingPreviewPanel } from './PushEvaluatorMappingPreviewPanel';
import { PushEvaluatorTestPanel } from './PushEvaluatorTestPanel';
import { PushEvaluatorForecastPanel } from './PushEvaluatorForecastPanel';
import { PushEvaluatorLlmSettingsPanel } from './PushEvaluatorLlmSettingsPanel';
import { PushEvaluatorCloneDialog, PushEvaluatorCloneProvenance } from './PushEvaluatorCloneDialog';
import { PushEvaluatorDetailWorkspace } from './PushEvaluatorDetailWorkspace';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushButton, PushPageState, PushStatusBadge } from './PushQualityPlatformUi';
import { pushEvaluatorDefinitionQuery } from './pushEvaluatorDefinitionQuery';
import { buildPushEvaluatorCatalogHref, parsePushEvaluatorDetailRoute } from './pushEvaluatorRoutes';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import { usePushEvaluatorDraftGuard } from './usePushEvaluatorDraftGuard';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushEvaluatorDetailWorkspace.module.css';

const evaluatorContextNavigationItems = [
  { id: 'definition', label: 'Определение', panelId: 'push-evaluator-page-panel-definition-0' },
  { id: 'comments', label: 'Комментарии', panelId: 'push-evaluator-page-panel-comments-1' },
  { id: 'executions', label: 'История вызовов', panelId: 'push-evaluator-page-panel-executions-2' },
  { id: 'versions', label: 'Версии', panelId: 'push-evaluator-page-panel-versions-3' },
  { id: 'quality', label: 'Качество', panelId: 'push-evaluator-page-panel-quality-4' },
];

export const PushEvaluatorStandaloneWorkspace: React.FC<{
  evaluatorCode: string;
  runtime: PushEvaluatorQualityRuntime;
  client: PushEvaluatorQualityClient;
  isResolvingQuality?: boolean;
}> = ({ evaluatorCode, runtime, client, isResolvingQuality = false }) => {
  const { pathname, search, replace } = useRouter();
  const route = parsePushEvaluatorDetailRoute(search);
  const projectId = route.projectId;
  const user = useUserStore(state => state.user);
  const canManage = canUseAdminControlPlane(user, PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT);
  const canEditSettings = can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ)
    && can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_EDIT);
  const canCompare = can(user, PERMISSIONS.PUSH_QUALITY_EVALUATOR_APPROVE);
  const [dirty, setDirty] = useState(false);
  const [settingsDirty, setSettingsDirty] = useState(false);
  const [metadataDirty, setMetadataDirty] = useState(false);
  const [cloneOpen, setCloneOpen] = useState(false);
  const saveVersion = useRef<(() => Promise<string | null>) | null>(null);
  const registerSaveVersion = useCallback((save: (() => Promise<string | null>) | null) => { saveVersion.current = save; }, []);
  const saveForTest = useCallback(() => saveVersion.current?.() ?? Promise.resolve(null), []);
  const dirtyRef = useRef(false);
  const settingsDirtyRef = useRef(false);
  const [editorMounted, setEditorMounted] = useState(route.tab === 'definition');
  const updateDirty = useCallback((value: boolean) => {
    dirtyRef.current = value;
    setDirty(value);
  }, []);
  const updateSettingsDirty = useCallback((value: boolean) => {
    settingsDirtyRef.current = value;
    setSettingsDirty(value);
  }, []);
  const anyDirty = dirty || settingsDirty;
  usePushEvaluatorDraftGuard(anyDirty, () => {
    updateDirty(false);
    updateSettingsDirty(false);
  }, () => dirtyRef.current || settingsDirtyRef.current);
  useEffect(() => {
    if (route.tab === 'definition') setEditorMounted(true);
  }, [route.tab]);
  const queryClient = useQueryClient();
  const definitionOptions = pushEvaluatorDefinitionQuery(user, projectId, evaluatorCode);
  const key = definitionOptions.queryKey;
  const definition = useQuery({
    ...definitionOptions,
    enabled: Boolean(projectId), retry: false,
  });
  const detail = definition.data;
  const versionId = route.evaluatorVersionId || detail?.resource.definition.currentVersionId || '';
  const version = detail?.resource.versions.find(item => item.versionId === versionId);
  const evaluatorTitle = detail?.resource.definition.label?.trim() || evaluatorCode;
  const canReadEvaluator = Boolean(projectId && detail && can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ));
  const canCloneVersion = canManage && Boolean(version);
  const searchRef = useRef(search);
  searchRef.current = search;
  const updateParameters = useCallback((updates: Record<string, string | null>) => {
    const next = new URLSearchParams(searchRef.current);
    next.delete('peek');
    Object.entries(updates).forEach(([name, value]) => {
      if (value) next.set(name, value); else next.delete(name);
    });
    replace(`${pathname}?${next}`);
  }, [pathname, replace]);
  const editorVersionChanged = useCallback((id: string) => {
    // The editor already confirmed a destructive version switch, or completed a save.
    updateDirty(false);
    if (new URLSearchParams(searchRef.current).get('evaluatorVersionId') !== id) {
      updateParameters({ evaluatorVersionId: id, testRunId: null, testItemId: null });
    }
  }, [updateDirty, updateParameters]);
  const reloadDefinition = () => { void queryClient.invalidateQueries({ queryKey: key }); };
  const catalogHref = buildPushEvaluatorCatalogHref({ projectId, catalogContext: route.catalogContext });
  return <PushQualitySectionShell activeSection="evaluators" layout="detail-first"
    title={evaluatorTitle} projectId={projectId}
    navigationActions={canReadEvaluator || canCloneVersion ? (
      <div className={styles.primaryActions} role="group" aria-label="Основные действия проверки">
        {canReadEvaluator && <PushButton data-button-height="auto" id="push-evaluator-test-trigger" appearance="primary"
          aria-expanded={route.panel === 'test-run'}
          onClick={() => updateParameters({ panel: route.panel === 'test-run' ? null : 'test-run', tab: 'definition' })}>
          Пробный запуск
        </PushButton>}
        {canCloneVersion && <PushButton data-button-height="auto" appearance="subtle" id="push-evaluator-clone-trigger"
          onClick={() => setCloneOpen(true)}>Создать на основе</PushButton>}
      </div>
    ) : null}
    contextNavigation={{
      ariaLabel: 'Разделы проверки',
      selectedValue: route.tab,
      items: evaluatorContextNavigationItems,
      onSelect: tab => updateParameters({ tab }),
    }}
    onProjectChange={id => updateParameters({ projectId: id, runId: null, attemptId: null, memberId: null,
      historyRunType: null, historyVersionId: null, historyItemId: null,
      contractProfileId: null, contractProfileVersion: null, testDatasetId: null, testRevisionId: null, testRunId: null, testItemId: null,
      forecastDraftId: null, forecastFrom: null, forecastTo: null })}>
    <div className={styles.page} data-push-evaluator-standalone>
      <PushQualityResizableRailLayout
        storageKey="push-quality-evaluator-detail-rail-width-v1"
        resizeAriaLabel="Изменить ширину правой области проверки"
        railAriaLabel="Контекст проверки и инструменты"
        mainClassName={styles.detailMain}
        railClassName={styles.detailRail}
        main={(
          <>
            <header className={styles.identity}>
              <PushQualityNavigationLink className={styles.backLink} href={catalogHref}>
                <ArrowLeft size={14} aria-hidden="true" />Каталог проверок
              </PushQualityNavigationLink>
            </header>
            {!projectId ? <PushPageState kind="empty" title="Выберите проект" description="Определение глобальное; история, комментарии и готовность к выпуску относятся к проекту." />
              : definition.isPending ? <PushPageState kind="loading" title="Загружаем проверку" />
                : definition.isError ? <PushPageState kind="error" title="Проверка недоступна" description={pushErrorText(definition.error, 'Проверьте проект и права доступа.')} actionLabel="Повторить" onAction={() => void definition.refetch()} />
                  : detail && <Tabs id="push-evaluator-page" hideNavigation ariaLabel="Разделы проверки" className={`${styles.tabs} ${styles.standaloneTabs}`}
              activeTab={route.tab} onChange={tab => updateParameters({ tab })} tabs={[
                { id: 'definition', label: 'Определение', panelId: 'push-evaluator-page-panel-definition-0', panel: <>
                  <PushEvaluatorForecastPanel projectId={projectId} evaluatorCode={evaluatorCode} evaluatorVersionId={versionId}
                    forecastDraftId={route.forecastDraftId} forecastFrom={route.forecastFrom} forecastTo={route.forecastTo}
                    active={route.tab === 'definition' && route.panel === 'forecast'} dirty={dirty}
                    onContextChange={updateParameters}
                    onClose={() => { updateParameters({ panel: null }); document.getElementById('push-evaluator-forecast-trigger')?.focus(); }} />
                  <PushEvaluatorTestPanel projectId={projectId} evaluatorCode={evaluatorCode} evaluatorVersionId={versionId}
                    datasetId={route.testDatasetId} revisionId={route.testRevisionId} runId={route.testRunId} itemId={route.testItemId}
                    active={route.tab === 'definition' && route.panel === 'test-run'} dirty={dirty}
                    metadataDirty={metadataDirty} onEditMetadata={() => document.getElementById('push-evaluator-save-metadata')?.focus()}
                    saveVersion={saveForTest} onContextChange={updateParameters}
                    onClose={() => { updateParameters({ panel: null }); document.getElementById('push-evaluator-test-trigger')?.focus(); }} />
                  <PushEvaluatorMappingPreviewPanel projectId={projectId} evaluatorCode={evaluatorCode} evaluatorVersionId={versionId}
                    profileId={route.contractProfileId} profileVersion={route.contractProfileVersion}
                    datasetId={route.testDatasetId} revisionId={route.testRevisionId} dirty={dirty}
                    active={route.tab === 'definition' && route.panel === 'input-mapping'} onContextChange={updateParameters}
                    onClose={() => { updateParameters({ panel: null }); document.getElementById('push-evaluator-mapping-trigger')?.focus(); }} />
                  <PushEvaluatorExecutionContractPanel projectId={projectId} evaluatorCode={evaluatorCode} evaluatorVersionId={versionId}
                    profileId={route.contractProfileId} profileVersion={route.contractProfileVersion}
                    active={route.tab === 'definition' && route.panel === 'execution-contract'}
                    onContextChange={(contractProfileId, contractProfileVersion) => updateParameters({ contractProfileId, contractProfileVersion })}
                    onClose={() => { updateParameters({ panel: null }); document.getElementById('push-evaluator-contract-trigger')?.focus(); }} />
                  <PushEvaluatorLlmSettingsPanel projectId={projectId} evaluatorCode={evaluatorCode}
                    active={route.tab === 'definition'} canEdit={canEditSettings}
                    onDirtyChange={updateSettingsDirty} />
                  {editorMounted || route.tab === 'definition' ? <PushGlobalEvaluatorEditor
                  key={`${projectId}:${evaluatorCode}`} evaluatorCode={evaluatorCode} evaluatorVersionId={route.evaluatorVersionId}
                  surface="page" readOnly={!canManage} readProjectId={projectId}
                  onEvaluatorVersionChange={editorVersionChanged} onDirtyChange={updateDirty}
                  onMetadataDirtyChange={setMetadataDirty}
                  onSaveVersionReady={registerSaveVersion}
                  onEvaluatorChanged={reloadDefinition} /> : null}</> },
                { id: 'comments', label: 'Комментарии', panelId: 'push-evaluator-page-panel-comments-1', panel: <div className={styles.singleTab}><PushEvaluatorReviewComments projectId={projectId}
                  evaluatorCode={evaluatorCode} observedEvaluatorVersionId={versionId}
                  canCreate={can(user, 'PUSH_QUALITY_ANNOTATE')} active={route.tab === 'comments'} /></div> },
                { id: 'executions', label: 'История вызовов', panelId: 'push-evaluator-page-panel-executions-2', panel: <PushEvaluatorExecutionsPanel projectId={projectId}
                  evaluatorCode={evaluatorCode} active={route.tab === 'executions'} search={search}
                  onParametersChange={updateParameters} /> },
                { id: 'versions', label: 'Версии', panelId: 'push-evaluator-page-panel-versions-3', panel: <PushEvaluatorVersionsPanel projectId={projectId} evaluatorCode={evaluatorCode}
                  detail={detail} canManage={canManage} canCompare={canCompare}
                  comparisonAvailable={runtime.earlyUiEnabled && !isResolvingQuality} active={route.tab === 'versions'}
                  baseVersionId={route.baseVersionId} compareVersionId={route.compareVersionId}
                  onCompare={(baseVersionId, compareVersionId) => updateParameters({ baseVersionId, compareVersionId })}
                  onCompareOnData={(baseVersionId, compareVersionId) => updateParameters({
                    tab: 'quality', draftPurpose: 'EXPLORATORY', draftBaselineMode: 'SAVED_VERSION',
                    draftBaselineSelectorId: baseVersionId, draftCandidateVersionId: compareVersionId,
                  })}
                  onOpenVersion={id => updateParameters({ evaluatorVersionId: id, tab: 'definition' })}
                  onRestored={id => { reloadDefinition(); updateParameters({ evaluatorVersionId: id, tab: 'definition' }); }} /> },
                { id: 'quality', label: 'Качество', panelId: 'push-evaluator-page-panel-quality-4', panel: route.tab !== 'quality' ? null
                  : isResolvingQuality ? <PushPageState kind="loading" title="Проверяем доступ к качеству" />
                    : runtime.earlyUiEnabled ? <PushEvaluatorDetailWorkspace evaluatorCode={evaluatorCode} runtime={runtime} client={client} embedded />
                      : <PushPageState kind="empty" title="Динамика качества пока недоступна" description="Определение, версии и комментарии доступны независимо от этого раздела." /> },
                  ]} />}
          </>
        )}
        rail={(
          <>
            <section className={styles.versionSummary} aria-labelledby="push-evaluator-version-summary-title">
              <h2 id="push-evaluator-version-summary-title">Версия проверки</h2>
              <code className={styles.evaluatorCode} title={evaluatorCode}>{evaluatorCode}</code>
              {detail?.resource.definition.familyCode && <p className={styles.familyCode}>{detail.resource.definition.familyCode}</p>}
              <dl className={styles.versionFacts}>
                <div><dt>Выбранная версия</dt><dd>{version ? `v${version.version}` : versionId || '—'}</dd></div>
                {versionId && <div><dt>ID версии</dt><dd><code>{versionId}</code></dd></div>}
              </dl>
              <div className={styles.versionStatuses} aria-label="Статус версии">
                {version && <PushStatusBadge tone={version.current ? 'brand' : 'neutral'}>
                  {version.current ? 'Текущая' : 'Историческая'}
                </PushStatusBadge>}
                {version?.production && <PushStatusBadge tone="informative">Рабочая версия</PushStatusBadge>}
                {anyDirty && <PushStatusBadge tone="warning">Не сохранено</PushStatusBadge>}
                {detail && versionId && !version && <PushStatusBadge tone="warning">Версия не найдена</PushStatusBadge>}
              </div>
            </section>
            {projectId && detail && <div className={styles.provenance}>
              <PushEvaluatorCloneProvenance projectId={projectId} evaluatorCode={evaluatorCode} />
            </div>}
            {canReadEvaluator && <section className={styles.tools} aria-labelledby="push-evaluator-tools-title">
              <h2 id="push-evaluator-tools-title">Инструменты</h2>
              <div className={styles.toolActions}>
                <PushButton data-button-height="auto" className={styles.toolAction} appearance="subtle" id="push-evaluator-contract-trigger"
                  aria-expanded={route.panel === 'execution-contract'}
                  onClick={() => updateParameters({ panel: route.panel === 'execution-contract' ? null : 'execution-contract', tab: 'definition' })}>
                  Контракт исполнения
                </PushButton>
                <PushButton data-button-height="auto" className={styles.toolAction} appearance="subtle" id="push-evaluator-mapping-trigger"
                  aria-expanded={route.panel === 'input-mapping'}
                  onClick={() => updateParameters({ panel: route.panel === 'input-mapping' ? null : 'input-mapping', tab: 'definition' })}>
                  Подстановка переменных
                </PushButton>
                <PushButton data-button-height="auto" className={styles.toolAction} appearance="subtle" id="push-evaluator-forecast-trigger"
                  aria-expanded={route.panel === 'forecast'}
                  onClick={() => updateParameters({ panel: route.panel === 'forecast' ? null : 'forecast', tab: 'definition' })}>
                  Прогноз
                </PushButton>
                <PushButton data-button-height="auto" className={styles.toolAction} appearance="subtle"
                  aria-expanded={route.panel === 'usages'}
                  onClick={() => updateParameters({ panel: route.panel === 'usages' ? null : 'usages' })}>
                  Где используется
                </PushButton>
              </div>
            </section>}
          </>
        )}
      />
    </div>
    {cloneOpen && detail && version && <PushEvaluatorCloneDialog key={`${evaluatorCode}:${versionId}`}
      projectId={projectId} evaluatorCode={evaluatorCode} versionId={versionId} version={version.version}
      label={detail.resource.definition.label} description={detail.resource.definition.description} dirty={dirty}
      onClose={() => { setCloneOpen(false); document.getElementById('push-evaluator-clone-trigger')?.focus(); }} />}
    {projectId && detail && <PushEvaluatorUsagesSheet key={`${projectId}:${evaluatorCode}`} projectId={projectId}
      evaluatorCode={evaluatorCode} evaluatorVersionId={versionId} evaluatorVersion={version?.version}
      onOpenContract={(contractProfileId, contractProfileVersion) => updateParameters({ panel: 'execution-contract',
        tab: 'definition', contractProfileId, contractProfileVersion })}
      open={route.panel === 'usages'} onClose={() => updateParameters({ panel: null })} />}
  </PushQualitySectionShell>;
};
