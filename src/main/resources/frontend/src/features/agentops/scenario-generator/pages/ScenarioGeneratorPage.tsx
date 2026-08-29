import { useEffect, useMemo, useState } from 'react';
import { Play, Save, Sparkles } from 'lucide-react';
import { platformToast } from '../../../../components';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import { useRouter } from '../../../../hooks/useRouter';
import { ScenarioCatalogToolbar } from '../components/ScenarioCatalogToolbar';
import { ScenarioContextStrip } from '../components/ScenarioContextStrip';
import { GeneratedScenarioCard } from '../components/GeneratedScenarioCard';
import { ScenarioGenerationPanel } from '../components/ScenarioGenerationPanel';
import { ScenarioGenerationProgress } from '../components/ScenarioGenerationProgress';
import { ScenarioDetailsDrawer } from '../components/ScenarioDetailsDrawer';
import {
  useArchiveCurrentScenarioDuplicate,
  useArchiveScenarioDuplicate,
  useBulkUpdateGeneratedScenarioStatus,
  useCancelScenarioGeneration,
  useDismissScenarioDuplicate,
  useGenerateScenarios,
  usePreviewScenarioGeneration,
  usePublishGeneratedScenario,
  useRetryScenarioGeneration,
  useRunSelectedGeneratedScenarios,
  useSaveScenarioGenerationPreset,
  useScenarioCatalog,
  useScenarioDetails,
  useScenarioGenerationEstimate,
  useScenarioGenerationProgress,
  useScenarioGenerationProgressStream,
  useScenarioGeneratorContext,
  useScenarioGeneratorWorkspace,
  useUpdateGeneratedScenarioStatus,
} from '../hooks/useScenarioGeneratorQueries';
import { ScenarioCatalogSummary, ScenarioColumnSettings, ScenarioGenerationPreset, ScenarioGenerationRequest } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

const DEFAULT_LIMITS = {
  minScenarioCount: 10,
  maxScenarioCount: 200,
};
const COLUMN_STORAGE_KEY = 'ai-agent-testing.scenario-generator.columns';
const DEFAULT_COLUMNS: ScenarioColumnSettings = {
  confidence: true,
  duplicates: true,
  coverage: true,
  estimate: true,
  input: true,
  expected: true,
  metrics: true,
  criteria: true,
  tags: true,
  trace: true,
};

export function ScenarioGeneratorPage() {
  const { search, navigate } = useRouter();
  const urlParams = useMemo(() => new URLSearchParams(search), [search]);
  const initialGenerationRunId = urlParams.get('generationRunId');

  const [projectId] = useState<string | null>(urlParams.get('projectId'));
  const [agentId, setAgentId] = useState('');
  const [domainCode, setDomainCode] = useState('');
  const [goal, setGoal] = useState(urlParams.get('goal') ?? '');
  const [selectedKnowledgeIds, setSelectedKnowledgeIds] = useState<string[]>([]);
  const [checkTypes, setCheckTypes] = useState<string[]>([]);
  const [generationLevel, setGenerationLevel] = useState('balanced');
  const [scenarioCount, setScenarioCount] = useState(100);
  const [creativity, setCreativity] = useState(0.6);
  const [maxCostUsd, setMaxCostUsd] = useState<number | null>(null);
  const [language, setLanguage] = useState('ru');
  const [feedback, setFeedback] = useState('');
  const [reviewMode, setReviewMode] = useState(true);
  const [qualityGateEnabled, setQualityGateEnabled] = useState(true);
  const [activeGenerationRunId, setActiveGenerationRunId] = useState<string | null>(initialGenerationRunId);

  const [tab, setTab] = useState('generated');
  const [query, setQuery] = useState('');
  const [checkTypeFilter, setCheckTypeFilter] = useState('all');
  const [confidenceFilter, setConfidenceFilter] = useState('all');
  const [duplicatesFilter, setDuplicatesFilter] = useState('all');
  const [coverageFilter, setCoverageFilter] = useState('all');
  const [costFilter, setCostFilter] = useState('all');
  const [manualFilter, setManualFilter] = useState('all');
  const [sort, setSort] = useState('relevance');
  const [viewMode, setViewMode] = useState<'list' | 'grid'>('list');
  const [page, setPage] = useState(0);
  const [selectedScenarioIds, setSelectedScenarioIds] = useState<string[]>([]);
  const [detailsScenarioId, setDetailsScenarioId] = useState<string | null>(null);
  const [columnsOpen, setColumnsOpen] = useState(false);
  const [columnSettings, setColumnSettings] = useState<ScenarioColumnSettings>(() => loadColumnSettings());
  const [debouncedEstimateRequest, setDebouncedEstimateRequest] = useState<ScenarioGenerationRequest | null>(null);

  const workspaceQuery = useScenarioGeneratorWorkspace(projectId);
  const workspace = workspaceQuery.data;
  const contextQuery = useScenarioGeneratorContext({
    projectId,
    agentId,
    domainCode,
    goal,
    knowledgeSourceIds: selectedKnowledgeIds,
    periodDays: 30,
    enabled: Boolean(workspace && agentId),
  });
  const context = contextQuery.data;

  const catalogParams = useMemo(() => ({
    projectId,
    agentId: agentId || undefined,
    generationRunId: activeGenerationRunId || undefined,
    tab,
    query,
    checkType: checkTypeFilter,
    confidence: confidenceFilter,
    duplicates: duplicatesFilter,
    coverage: coverageFilter,
    cost: costFilter,
    requiresManualApproval: manualFilter,
    sort,
    direction: 'desc',
    page,
    size: 20,
  }), [
    activeGenerationRunId,
    agentId,
    checkTypeFilter,
    confidenceFilter,
    costFilter,
    coverageFilter,
    duplicatesFilter,
    manualFilter,
    page,
    projectId,
    query,
    sort,
    tab,
  ]);
  const catalogQuery = useScenarioCatalog(catalogParams);
  const progressQueryId = activeGenerationRunId ?? undefined;
  const generationProgressQuery = useScenarioGenerationProgress(progressQueryId);
  const progressStream = useScenarioGenerationProgressStream(progressQueryId);
  const estimateRequest = useMemo<ScenarioGenerationRequest | null>(() => {
    if (!workspace || !agentId || checkTypes.length === 0) {
      return null;
    }
    const domain = workspace.domains.find((item) => item.value === domainCode);
    return {
      projectId,
      agentId,
      goal,
      domainCode,
      domainName: domain?.label,
      knowledgeSourceIds: selectedKnowledgeIds,
      checkTypes,
      generationLevel,
      scenarioCount,
      creativity,
      maxCostUsd,
      language,
      feedback: feedback.trim() || undefined,
      reviewMode,
      qualityGateEnabled,
    };
  }, [
    agentId,
    checkTypes,
    creativity,
    domainCode,
    feedback,
    generationLevel,
    goal,
    language,
    maxCostUsd,
    projectId,
    qualityGateEnabled,
    reviewMode,
    scenarioCount,
    selectedKnowledgeIds,
    workspace,
  ]);
  const estimateQuery = useScenarioGenerationEstimate(debouncedEstimateRequest, Boolean(debouncedEstimateRequest));
  const detailsQuery = useScenarioDetails(detailsScenarioId);

  const generateMutation = useGenerateScenarios();
  const previewMutation = usePreviewScenarioGeneration();
  const cancelGenerationMutation = useCancelScenarioGeneration();
  const retryGenerationMutation = useRetryScenarioGeneration();
  const updateStatusMutation = useUpdateGeneratedScenarioStatus();
  const bulkStatusMutation = useBulkUpdateGeneratedScenarioStatus();
  const publishMutation = usePublishGeneratedScenario();
  const runSelectedMutation = useRunSelectedGeneratedScenarios();
  const savePresetMutation = useSaveScenarioGenerationPreset();
  const dismissDuplicateMutation = useDismissScenarioDuplicate();
  const archiveCurrentDuplicateMutation = useArchiveCurrentScenarioDuplicate();
  const archiveDuplicateMutation = useArchiveScenarioDuplicate();
  const canGenerate = Boolean(workspace && agentId && goal.trim() && checkTypes.length > 0 && !generateMutation.isPending);
  const displayContext = useMemo(() => {
    const normalizedGoal = goal.trim();
    if (!context || !normalizedGoal) {
      return context;
    }
    return {
      ...context,
      testingGoal: {
        ...context.testingGoal,
        title: normalizedGoal,
      },
    };
  }, [context, goal]);

  useEffect(() => {
    if (!workspace) {
      return;
    }
    const agentExists = !agentId || workspace.agents.some((agent) => agent.id === agentId);
    if (!agentExists && workspace.agents.length > 0) {
      setAgentId(workspace.agents[0].id);
    } else if (!agentId && workspace.agents.length > 0) {
      setAgentId(workspace.agents[0].id);
    }
    const domainExists = !domainCode || workspace.domains.some((domain) => domain.value === domainCode);
    if (!domainExists && workspace.domains.length > 0) {
      setDomainCode(workspace.domains[0].value);
    } else if (!domainCode && workspace.domains.length > 0) {
      setDomainCode(workspace.domains[0].value);
    }
    if (checkTypes.length === 0 && workspace.defaults.checkTypes.length > 0) {
      setCheckTypes(workspace.defaults.checkTypes);
    }
    setGenerationLevel((value) => value || workspace.defaults.generationLevel);
    setScenarioCount((value) => value || workspace.defaults.scenarioCount);
    setCreativity((value) => value ?? workspace.defaults.creativity);
    setLanguage((value) => value || workspace.defaults.language);
  }, [agentId, checkTypes.length, domainCode, workspace]);

  useEffect(() => {
    if (selectedKnowledgeIds.length === 0 && context?.knowledgeSources.selectedSourceIds?.length) {
      setSelectedKnowledgeIds(context.knowledgeSources.selectedSourceIds);
    }
  }, [context?.knowledgeSources.selectedSourceIds, selectedKnowledgeIds.length]);

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedEstimateRequest(estimateRequest), 500);
    return () => window.clearTimeout(timer);
  }, [estimateRequest]);

  useEffect(() => {
    window.localStorage.setItem(COLUMN_STORAGE_KEY, JSON.stringify(columnSettings));
  }, [columnSettings]);

  const resetFilters = () => {
    setQuery('');
    setCheckTypeFilter('all');
    setConfidenceFilter('all');
    setDuplicatesFilter('all');
    setCoverageFilter('all');
    setCostFilter('all');
    setManualFilter('all');
    setSort('relevance');
    setPage(0);
  };

  const toggleColumn = (key: keyof ScenarioColumnSettings) => {
    setColumnSettings((current) => ({ ...current, [key]: !current[key] }));
  };

  const resetColumns = () => {
    setColumnSettings(DEFAULT_COLUMNS);
  };

  const handleGenerate = () => {
    if (!workspace) {
      platformToast.error('Контекст генерации еще не загружен');
      return;
    }
    if (!agentId) {
      platformToast.error('Выберите агента');
      return;
    }
    if (checkTypes.length === 0) {
      platformToast.error('Выберите хотя бы один тип проверки');
      return;
    }
    if (!goal.trim()) {
      platformToast.error('Укажите цель тестирования');
      return;
    }
    const domain = workspace.domains.find((item) => item.value === domainCode);
    generateMutation.mutate({
      projectId,
      agentId,
      goal,
      domainCode,
      domainName: domain?.label,
      knowledgeSourceIds: selectedKnowledgeIds,
      checkTypes,
      generationLevel,
      scenarioCount,
      creativity,
      maxCostUsd,
      language,
      feedback: feedback.trim() || undefined,
      reviewMode,
      qualityGateEnabled,
    }, {
      onSuccess: (run) => {
        setActiveGenerationRunId(run.generationRunId);
        setTab(reviewMode ? 'draft' : 'generated');
        setPage(0);
        setSelectedScenarioIds([]);
        navigate(`/ai-agent-testing/scenarios?generationRunId=${encodeURIComponent(run.generationRunId)}`);
        platformToast.success(run.message ?? 'Сценарии сгенерированы');
      },
      onError: () => platformToast.error('Не удалось запустить генерацию'),
    });
  };

  const handlePreview = () => {
    if (!estimateRequest || !goal.trim()) {
      platformToast.error('Укажите цель тестирования перед пробной проверкой');
      return;
    }
    previewMutation.mutate({ ...estimateRequest, includePromptPreview: true, dryRun: true }, {
      onSuccess: (preview) => {
        if (preview.readyToGenerate) {
          platformToast.success('Пробная проверка пройдена: генерацию можно запускать');
        } else {
          platformToast.error('Пробная проверка нашла блокеры запуска');
        }
      },
      onError: () => platformToast.error('Не удалось выполнить пробную проверку'),
    });
  };

  const handleCancelGeneration = () => {
    if (!activeGenerationRunId) {
      return;
    }
    cancelGenerationMutation.mutate(activeGenerationRunId, {
      onSuccess: () => platformToast.success('Генерация отменена'),
      onError: () => platformToast.error('Не удалось отменить генерацию'),
    });
  };

  const handleRetryGeneration = () => {
    if (!activeGenerationRunId) {
      return;
    }
    retryGenerationMutation.mutate(activeGenerationRunId, {
      onSuccess: (run) => {
        setActiveGenerationRunId(run.generationRunId);
        navigate(`/ai-agent-testing/scenarios?generationRunId=${encodeURIComponent(run.generationRunId)}`);
        platformToast.success('Повтор генерации запущен');
      },
      onError: () => platformToast.error('Не удалось повторить генерацию'),
    });
  };

  const handleSavePreset = () => {
    if (!workspace || !agentId) {
      platformToast.error('Выберите агента перед сохранением пресета');
      return;
    }
    savePresetMutation.mutate({
      projectId,
      name: `Пресет ${new Date().toLocaleDateString('ru-RU')}`,
      description: 'Пользовательский пресет генератора ИИ-сценариев',
      settings: {
        agentId,
        domainCode,
        checkTypes,
        generationLevel,
        scenarioCount,
        creativity,
        maxCostUsd,
        language,
        goal,
        selectedKnowledgeIds,
        feedback,
        reviewMode,
        qualityGateEnabled,
      },
      defaultPreset: false,
    }, {
      onSuccess: () => platformToast.success('Пресет сохранен'),
      onError: () => platformToast.error('Не удалось сохранить пресет'),
    });
  };

  const applyPreset = (preset: ScenarioGenerationPreset) => {
    const settings = preset.settings ?? {};
    if (typeof settings.agentId === 'string') {
      setAgentId(settings.agentId);
    }
    if (typeof settings.domainCode === 'string') {
      setDomainCode(settings.domainCode);
    }
    if (Array.isArray(settings.checkTypes)) {
      setCheckTypes(settings.checkTypes.map(String));
    }
    if (typeof settings.generationLevel === 'string') {
      setGenerationLevel(settings.generationLevel);
    }
    if (typeof settings.scenarioCount === 'number') {
      setScenarioCount(settings.scenarioCount);
    }
    if (typeof settings.creativity === 'number') {
      setCreativity(settings.creativity);
    }
    if (typeof settings.maxCostUsd === 'number') {
      setMaxCostUsd(settings.maxCostUsd);
    }
    if (typeof settings.language === 'string') {
      setLanguage(settings.language);
    }
    if (Array.isArray(settings.selectedKnowledgeIds)) {
      setSelectedKnowledgeIds(settings.selectedKnowledgeIds.map(String));
    }
    if (typeof settings.goal === 'string') {
      setGoal(settings.goal);
    }
    if (typeof settings.feedback === 'string') {
      setFeedback(settings.feedback);
    }
    if (typeof settings.reviewMode === 'boolean') {
      setReviewMode(settings.reviewMode);
    }
    if (typeof settings.qualityGateEnabled === 'boolean') {
      setQualityGateEnabled(settings.qualityGateEnabled);
    }
    platformToast.success(`Пресет применен: ${preset.name}`);
  };

  const updateSelection = (scenarioId: string, selected: boolean) => {
    setSelectedScenarioIds((current) => selected
      ? Array.from(new Set([...current, scenarioId]))
      : current.filter((item) => item !== scenarioId));
  };

  const updateStatus = (scenarioId: string, lifecycleStatus: string, manualApprovalStatus?: string, comment?: string) => {
    updateStatusMutation.mutate({ scenarioId, lifecycleStatus, manualApprovalStatus, comment }, {
      onSuccess: () => platformToast.success('Статус обновлен'),
      onError: () => platformToast.error('Не удалось обновить статус'),
    });
  };

  const bulkUpdateStatus = (lifecycleStatus: string, manualApprovalStatus?: string) => {
    if (selectedScenarioIds.length === 0) {
      platformToast.error('Выберите сценарии для массового действия');
      return;
    }
    bulkStatusMutation.mutate({
      scenarioIds: selectedScenarioIds,
      lifecycleStatus,
      manualApprovalStatus,
    }, {
      onSuccess: (response) => {
        platformToast.success(`Обновлено сценариев: ${response.updated}`);
        setSelectedScenarioIds([]);
      },
      onError: () => platformToast.error('Не удалось выполнить массовое действие'),
    });
  };

  const publish = (scenarioId: string) => {
    publishMutation.mutate(scenarioId, {
      onSuccess: () => platformToast.success('Сценарий опубликован'),
      onError: () => platformToast.error('Не удалось опубликовать сценарий'),
    });
  };

  const dismissDuplicate = (scenarioId: string, duplicateId: string) => {
    dismissDuplicateMutation.mutate({ scenarioId, duplicateId }, {
      onSuccess: () => platformToast.success('Дубль помечен как проверенный'),
      onError: () => platformToast.error('Не удалось обновить дубль'),
    });
  };

  const archiveCurrentDuplicate = (scenarioId: string, duplicateId: string) => {
    archiveCurrentDuplicateMutation.mutate({ scenarioId, duplicateId }, {
      onSuccess: () => platformToast.success('Текущий сценарий перенесен в архив'),
      onError: () => platformToast.error('Не удалось архивировать текущий сценарий'),
    });
  };

  const archiveDuplicate = (scenarioId: string, duplicateId: string) => {
    archiveDuplicateMutation.mutate({ scenarioId, duplicateId }, {
      onSuccess: () => platformToast.success('Дубль перенесен в архив'),
      onError: () => platformToast.error('Не удалось архивировать дубль'),
    });
  };

  const runSelected = (scenarioIds = selectedScenarioIds) => {
    if (scenarioIds.length === 0) {
      platformToast.error('Выберите сценарии для запуска');
      return;
    }
    const selectedAgentId = agentId
      || scenarios.find((scenario) => scenarioIds.includes(scenario.id))?.agentId
      || detailsQuery.data?.scenario.agentId;
    if (!selectedAgentId) {
      platformToast.error('Не удалось определить агента для запуска');
      return;
    }
    runSelectedMutation.mutate({
      projectId,
      agentId: selectedAgentId,
      scenarioIds,
      language,
    }, {
      onSuccess: (run) => {
        platformToast.success(`Прогон запущен: ${run.scenarioCount} сценариев`);
        if (run.inspectorUrl) {
          navigate(run.inspectorUrl);
        }
      },
      onError: () => platformToast.error('Не удалось запустить выбранные сценарии'),
    });
  };

  const catalog = catalogQuery.data;
  const scenarios = catalog?.items ?? [];
  const progress = generationProgressQuery.data ?? (generateMutation.data
    ? {
      generationRunId: generateMutation.data.generationRunId,
      status: generateMutation.data.status,
      progressPercent: generateMutation.data.progressPercent,
      createdScenarioCount: generateMutation.data.scenarioCountGenerated,
      estimatedTotalScenarioCount: scenarioCount,
      estimatedCostUsd: generateMutation.data.estimatedCostUsd,
      promptTemplateVersion: generateMutation.data.promptTemplateVersion,
      generationConfigVersion: generateMutation.data.generationConfigVersion,
      currentStep: generateMutation.data.status === 'completed' ? 'Сценарии готовы' : 'Генерация сценариев',
      message: generateMutation.data.message,
      updatedAt: generateMutation.data.completedAt ?? generateMutation.data.startedAt,
    }
    : undefined);

  return (
    <div className={styles.page}>
      <header className={styles.pageHeader}>
        <div>
          <h1>Генерация тестовых сценариев</h1>
          <p>ИИ-ассистент анализирует контекст и предлагает релевантные сценарии для выбранного агента</p>
        </div>
        <div className={styles.headerActions}>
          <button
            type="button"
            className={styles.secondaryButton}
            disabled={!workspace || !agentId || savePresetMutation.isPending}
            onClick={handleSavePreset}
          >
            <Save size={16} />
            Сохранить контекст
          </button>
          <button
            type="button"
            className={styles.primaryButton}
            disabled={selectedScenarioIds.length === 0 || runSelectedMutation.isPending}
            onClick={() => runSelected()}
          >
            <Play size={16} />
            Запустить прогон
          </button>
        </div>
      </header>

      <ScenarioContextStrip context={displayContext} loading={workspaceQuery.isLoading || contextQuery.isLoading} />

      <ScenarioGenerationProgress
        progress={progress}
        streamStatus={progressStream.status}
        onCancel={handleCancelGeneration}
        onRetry={handleRetryGeneration}
        cancelling={cancelGenerationMutation.isPending}
        retrying={retryGenerationMutation.isPending}
      />

      <div className={styles.workspaceGrid}>
        <section className={styles.catalogPane}>
          <ScenarioCatalogToolbar
            summary={catalog?.summary}
            query={query}
            tab={tab}
            checkType={checkTypeFilter}
            confidence={confidenceFilter}
            duplicates={duplicatesFilter}
            coverage={coverageFilter}
            cost={costFilter}
            manualApproval={manualFilter}
            sort={sort}
            viewMode={viewMode}
            checkTypes={workspace?.checkTypes ?? []}
            columns={columnSettings}
            columnsOpen={columnsOpen}
            onQueryChange={(value) => { setQuery(value); setPage(0); }}
            onTabChange={(value) => { setTab(value); setPage(0); }}
            onCheckTypeChange={(value) => { setCheckTypeFilter(value); setPage(0); }}
            onConfidenceChange={(value) => { setConfidenceFilter(value); setPage(0); }}
            onDuplicatesChange={(value) => { setDuplicatesFilter(value); setPage(0); }}
            onCoverageChange={(value) => { setCoverageFilter(value); setPage(0); }}
            onCostChange={(value) => { setCostFilter(value); setPage(0); }}
            onManualApprovalChange={(value) => { setManualFilter(value); setPage(0); }}
            onSortChange={(value) => { setSort(value); setPage(0); }}
            onViewModeChange={setViewMode}
            onColumnsOpenChange={setColumnsOpen}
            onColumnToggle={toggleColumn}
            onColumnsReset={resetColumns}
            onReset={resetFilters}
          />

          <CoverageMapPanel summary={catalog?.summary} />

          {selectedScenarioIds.length > 0 && (
            <div className={styles.bulkActionBar}>
              <strong>Выбрано: {selectedScenarioIds.length}</strong>
              <button type="button" onClick={() => bulkUpdateStatus('approved', 'approved')} disabled={bulkStatusMutation.isPending}>
                Утвердить
              </button>
              <button type="button" onClick={() => bulkUpdateStatus('draft', 'pending')} disabled={bulkStatusMutation.isPending}>
                В черновики
              </button>
              <button type="button" onClick={() => bulkUpdateStatus('archived')} disabled={bulkStatusMutation.isPending}>
                В архив
              </button>
              <button type="button" onClick={() => runSelected()} disabled={runSelectedMutation.isPending}>
                Запустить прогон
              </button>
            </div>
          )}

          {catalogQuery.isLoading && scenarios.length === 0 && (
            <div className={styles.loadingList}>
              {Array.from({ length: 3 }).map((_, index) => <div key={index} />)}
            </div>
          )}

          {!catalogQuery.isLoading && scenarios.length === 0 && (
            <div className={styles.emptyState}>
              <Sparkles size={28} />
              <h2>Сценарии пока не сгенерированы</h2>
              <p>Выберите агента, типы проверок и запустите генерацию в правой панели.</p>
              <button
                className={styles.primaryButton}
                type="button"
                disabled={!canGenerate}
                onClick={handleGenerate}
              >
                <Sparkles size={16} />
                Сгенерировать сценарии
              </button>
            </div>
          )}

          {scenarios.length > 0 && (
            <div className={`${styles.scenarioList} ${viewMode === 'grid' ? styles.gridList : ''}`}>
              {scenarios.map((scenario, index) => (
                <GeneratedScenarioCard
                  key={scenario.id}
                  scenario={scenario}
                  index={page * 20 + index + 1}
                  selected={selectedScenarioIds.includes(scenario.id)}
                  compact={viewMode === 'grid'}
                  onSelect={updateSelection}
                  onStatus={updateStatus}
                  onPublish={publish}
                  onDetails={(scenarioId) => setDetailsScenarioId(scenarioId)}
                  columns={columnSettings}
                />
              ))}
            </div>
          )}

          {catalog && catalog.totalPages > 1 && (
            <nav className={styles.pagination} aria-label="Пагинация">
              <button type="button" disabled={page === 0} onClick={() => setPage((value) => Math.max(0, value - 1))}>
                Назад
              </button>
              <span>{page + 1} / {catalog.totalPages}</span>
              <button type="button" disabled={page + 1 >= catalog.totalPages} onClick={() => setPage((value) => value + 1)}>
                Вперед
              </button>
            </nav>
          )}
        </section>

        <ScenarioGenerationPanel
          workspace={workspace}
          agentId={agentId}
          domainCode={domainCode}
          goal={goal}
          selectedKnowledgeIds={selectedKnowledgeIds}
          checkTypes={checkTypes}
          generationLevel={generationLevel}
          scenarioCount={scenarioCount}
          creativity={creativity}
          maxCostUsd={maxCostUsd}
          language={language}
          feedback={feedback}
          reviewMode={reviewMode}
          qualityGateEnabled={qualityGateEnabled}
          generating={generateMutation.isPending}
          estimate={estimateQuery.data}
          estimateLoading={estimateQuery.isFetching}
          estimateError={estimateQuery.isError}
          preview={previewMutation.data}
          previewLoading={previewMutation.isPending}
          previewError={previewMutation.isError}
          selectedCount={selectedScenarioIds.length}
          onAgentChange={setAgentId}
          onDomainChange={setDomainCode}
          onGoalChange={setGoal}
          onKnowledgeChange={setSelectedKnowledgeIds}
          onCheckTypesChange={setCheckTypes}
          onGenerationLevelChange={setGenerationLevel}
          onScenarioCountChange={(value) => {
            const min = workspace?.limits.minScenarioCount ?? DEFAULT_LIMITS.minScenarioCount;
            const max = workspace?.limits.maxScenarioCount ?? DEFAULT_LIMITS.maxScenarioCount;
            setScenarioCount(Math.max(min, Math.min(max, value)));
          }}
          onCreativityChange={(value) => setCreativity(Math.max(0, Math.min(1, value)))}
          onMaxCostUsdChange={setMaxCostUsd}
          onLanguageChange={setLanguage}
          onFeedbackChange={setFeedback}
          onReviewModeChange={setReviewMode}
          onQualityGateEnabledChange={setQualityGateEnabled}
          onPresetApply={applyPreset}
          onSavePreset={handleSavePreset}
          onPreview={handlePreview}
          onGenerate={handleGenerate}
        />
      </div>

      <ScenarioDetailsDrawer
        open={Boolean(detailsScenarioId)}
        details={detailsQuery.data}
        loading={detailsQuery.isLoading}
        error={detailsQuery.isError}
        onClose={() => setDetailsScenarioId(null)}
        onRetry={() => void detailsQuery.refetch()}
        onStatus={updateStatus}
        onPublish={publish}
        onRun={(scenarioId) => runSelected([scenarioId])}
        onDismissDuplicate={dismissDuplicate}
        onArchiveCurrentDuplicate={archiveCurrentDuplicate}
        onArchiveDuplicate={archiveDuplicate}
      />
    </div>
  );
}

function CoverageMapPanel({ summary }: { summary?: ScenarioCatalogSummary }) {
  if (!summary || summary.total === 0) {
    return null;
  }
  return (
    <section className={styles.coverageMapPanel} aria-label="Карта покрытия">
      <CoverageGroup title="Типы проверок" items={summary.coverageByType ?? []} />
      <CoverageGroup title="Риски" items={summary.riskCoverage ?? []} />
      <CoverageGroup title="Доказательства" items={summary.sourceCoverage ?? []} />
    </section>
  );
}

function CoverageGroup({
  title,
  items,
}: {
  title: string;
  items: NonNullable<ScenarioCatalogSummary['coverageByType']>;
}) {
  return (
    <div>
      <h3>{title}</h3>
      {items.length === 0 && <p>Нет данных</p>}
      {items.slice(0, 5).map((item) => (
        <div className={styles.coverageRow} key={`${title}-${item.code}`}>
          <span>{item.label}</span>
          <i className={cspClassName({ width: `${Math.max(4, Math.min(100, item.percent))}%` })} />
          <strong>{item.count}</strong>
        </div>
      ))}
    </div>
  );
}

function loadColumnSettings(): ScenarioColumnSettings {
  if (typeof window === 'undefined') {
    return DEFAULT_COLUMNS;
  }
  try {
    const stored = window.localStorage.getItem(COLUMN_STORAGE_KEY);
    if (!stored) {
      return DEFAULT_COLUMNS;
    }
    const parsed = JSON.parse(stored) as Partial<ScenarioColumnSettings>;
    return { ...DEFAULT_COLUMNS, ...parsed };
  } catch {
    return DEFAULT_COLUMNS;
  }
}
