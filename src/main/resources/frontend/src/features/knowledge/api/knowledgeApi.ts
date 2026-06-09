/**
 * API слой для работы с базой знаний
 */
import { api as coreApi } from '../../../api';
import {
    BulkReviewKnowledgeAnalysisFragmentsRequest,
    CreatePageTreeNodeRequest,
    FileDto,
    KnowledgeAgentDefinition,
    KnowledgeAgentLevel,
    KnowledgeAnalysisFragment,
    KnowledgeAnalysisFragmentRelation,
    KnowledgeDecompositionCategory,
    KnowledgeDecompositionCategoryMetadata,
    KnowledgeDecompositionCategorySimulationRequest,
    KnowledgeDecompositionCategorySimulationResponse,
    KnowledgeDecompositionCategorySuggestionResponse,
    KnowledgeDecompositionCategoryValidationResult,
    KnowledgeDecompositionCategoryVersionHistory,
    CloneKnowledgeDecompositionProfileRequest,
    CreateKnowledgeDecompositionProfileRequest,
    CreateKnowledgeDecompositionProfileVersionRequest,
    KnowledgeDecompositionProfile,
    KnowledgeDecompositionProfileVersion,
    UpdateKnowledgeDecompositionProfileRequest,
    ArtifactAgentContract,
    ArtifactBatchQualityReport,
    ArtifactDecompositionBatch,
    ArtifactWorkerSettings,
    ArtifactAgentPreviewRequest,
    ArtifactAgentPreviewResponse,
    ArtifactAgentRevision,
    ArtifactAgentDiff,
    ArtifactAgentPublishedPageDiff,
    ArtifactAgentFeatureFlag,
    ArtifactAgentReview,
    ArtifactAgentReviewRequest,
    ArtifactAgentRun,
    ArtifactAgentRunComparison,
    ArtifactAgentRunEvent,
    ArtifactAgentSkill,
    ArtifactAgentSkillVersion,
    ArtifactAgentSkillVersionChangeReport,
    ArtifactAgentTemplate,
    ArtifactAgentValidator,
    PublishArtifactRequest,
    StartArtifactDecompositionBatchRequest,
    UpdateArtifactDraftRequest,
    UpdateArtifactAgentFeatureFlagRequest,
    UpsertArtifactAgentTemplateRequest,
    UpsertArtifactAgentSkillRequest,
    UpsertArtifactAgentValidatorRequest,
    GenerateKnowledgeDecompositionDraftsRequest,
    KnowledgeDecompositionDraftGenerationResponse,
    KnowledgeDecompositionPreviewRequest,
    KnowledgeDecompositionPreviewResponse,
    KnowledgeDecompositionRun,
    KnowledgeDecompositionRunComparisonResponse,
    KnowledgeDecompositionRunEvent,
    KnowledgeDecompositionRunExportResponse,
    KnowledgePage,
    KnowledgePageTreeNode,
    MergeKnowledgeAnalysisFragmentsRequest,
    MovePageTreeNodeRequest,
    Page,
    ReorderKnowledgeDecompositionCategoriesRequest,
    RollbackKnowledgeDecompositionCategoryRequest,
    SuggestKnowledgeDecompositionCategoryRequest,
    SplitKnowledgeAnalysisFragmentRequest,
    StartKnowledgeDecompositionRunRequest,
    UpdateKnowledgeDecompositionCategoryEnabledRequest,
    UpdateKnowledgeAnalysisFragmentReviewRequest,
    UpdateKnowledgePageTitleRequest,
    UpsertKnowledgeDecompositionCategoryRequest,
} from '../../../types';

/**
 * Получить список страниц базы знаний
 */
export const getKnowledgePages = (): Promise<KnowledgePage[]> => {
    return coreApi.getKnowledgePages();
};

export const getKnowledgePageById = (id: string): Promise<KnowledgePage> => {
    return coreApi.getKnowledgePageById(id);
};

export const getKnowledgePageTree = (spaceId?: string | null): Promise<KnowledgePageTreeNode[]> => {
    return coreApi.getKnowledgePageTree(spaceId);
};

export const createKnowledgePageTreeNode = (data: CreatePageTreeNodeRequest): Promise<KnowledgePageTreeNode> => {
    return coreApi.createKnowledgePageTreeNode(data);
};

export const moveKnowledgePageTreeNode = (id: string, data: MovePageTreeNodeRequest): Promise<void> => {
    return coreApi.moveKnowledgePageTreeNode(id, data);
};

export const reorderKnowledgePageTree = (nodeIds: string[]): Promise<void> => {
    return coreApi.reorderKnowledgePageTree(nodeIds);
};

/**
 * Получить список файлов
 */
export const getFiles = (params: {
    page: number;
    size: number;
    sort: string;
    direction: 'ASC' | 'DESC';
    query: string;
}): Promise<Page<FileDto>> => {
    return coreApi.getFiles(params);
};

/**
 * Получить содержимое файла
 */
export const getFileContent = (fileId: string): Promise<string> => {
    return coreApi.getFileContent(fileId);
};

/**
 * Сохранить страницу базы знаний
 */
export const saveKnowledgePage = (data: KnowledgePage): Promise<KnowledgePage> => {
    return coreApi.saveKnowledgePage(data);
};

export const updateKnowledgePageTitle = (id: string, data: UpdateKnowledgePageTitleRequest): Promise<KnowledgePage> => {
    return coreApi.updateKnowledgePageTitle(id, data);
};

/**
 * Обновить содержимое файла
 */
export const updateFileContent = (fileId: string, content: string): Promise<void> => {
    return coreApi.updateFileContent(fileId, content).then(() => undefined);
};

/**
 * Удалить страницу базы знаний
 */
export const deleteKnowledgePage = (id: string): Promise<void> => {
    return coreApi.deleteKnowledgePage(id);
};

/**
 * Удалить файлы
 */
export const deleteFiles = (fileIds: string[]): Promise<void> => {
    return coreApi.deleteFiles(fileIds);
};

/**
 * Переиндексировать страницы базы знаний
 */
export const reindexKnowledgePages = (ids: string[]): Promise<void> => {
    return coreApi.reindexKnowledgePages(ids).then(() => undefined);
};

/**
 * Переиндексировать файл
 */
export const reindexFile = (fileId: string): Promise<void> => {
    return coreApi.reindexFile(fileId);
};

export const startFileDecompositionRun = (
    fileId: string,
    request?: StartKnowledgeDecompositionRunRequest,
): Promise<KnowledgeDecompositionRun> => {
    return coreApi.startFileDecompositionRun(fileId, request);
};

export const startPageDecompositionRun = (
    pageId: string,
    request?: StartKnowledgeDecompositionRunRequest,
): Promise<KnowledgeDecompositionRun> => {
    return coreApi.startPageDecompositionRun(pageId, request);
};

export const getKnowledgeDecompositionRun = (runId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.getKnowledgeDecompositionRun(runId);
};

export const getKnowledgeDecompositionRuns = (limit = 50): Promise<KnowledgeDecompositionRun[]> => {
    return coreApi.getKnowledgeDecompositionRuns(limit);
};

export const getKnowledgeAgentCatalog = (level?: KnowledgeAgentLevel): Promise<KnowledgeAgentDefinition[]> => {
    return coreApi.getKnowledgeAgentCatalog(level);
};

export const getArtifactAgentTemplates = (): Promise<ArtifactAgentTemplate[]> => {
    return coreApi.getArtifactAgentTemplates();
};

export const createArtifactAgentTemplate = (
    request: UpsertArtifactAgentTemplateRequest,
): Promise<ArtifactAgentTemplate> => {
    return coreApi.createArtifactAgentTemplate(request);
};

export const updateArtifactAgentTemplate = (
    templateId: string,
    request: UpsertArtifactAgentTemplateRequest,
): Promise<ArtifactAgentTemplate> => {
    return coreApi.updateArtifactAgentTemplate(templateId, request);
};

export const getArtifactAgentSkills = (): Promise<ArtifactAgentSkill[]> => {
    return coreApi.getArtifactAgentSkills();
};

export const getArtifactAgentSkillVersions = (skillId: string): Promise<ArtifactAgentSkillVersion[]> => {
    return coreApi.getArtifactAgentSkillVersions(skillId);
};

export const getArtifactAgentSkillVersionReport = (
    skillId: string,
    fromVersion?: string | null,
    toVersion?: string | null,
): Promise<ArtifactAgentSkillVersionChangeReport> => {
    return coreApi.getArtifactAgentSkillVersionReport(skillId, fromVersion, toVersion);
};

export const createArtifactAgentSkill = (
    request: UpsertArtifactAgentSkillRequest,
): Promise<ArtifactAgentSkill> => {
    return coreApi.createArtifactAgentSkill(request);
};

export const updateArtifactAgentSkill = (
    skillId: string,
    request: UpsertArtifactAgentSkillRequest,
): Promise<ArtifactAgentSkill> => {
    return coreApi.updateArtifactAgentSkill(skillId, request);
};

export const disableArtifactAgentSkill = (skillId: string): Promise<void> => {
    return coreApi.disableArtifactAgentSkill(skillId);
};

export const getArtifactAgentValidators = (): Promise<ArtifactAgentValidator[]> => {
    return coreApi.getArtifactAgentValidators();
};

export const createArtifactAgentValidator = (
    request: UpsertArtifactAgentValidatorRequest,
): Promise<ArtifactAgentValidator> => {
    return coreApi.createArtifactAgentValidator(request);
};

export const updateArtifactAgentValidator = (
    validatorId: string,
    request: UpsertArtifactAgentValidatorRequest,
): Promise<ArtifactAgentValidator> => {
    return coreApi.updateArtifactAgentValidator(validatorId, request);
};

export const disableArtifactAgentValidator = (validatorId: string): Promise<void> => {
    return coreApi.disableArtifactAgentValidator(validatorId);
};

export const getArtifactAgentContracts = (): Promise<ArtifactAgentContract[]> => {
    return coreApi.getArtifactAgentContracts();
};

export const getArtifactAgentFeatureFlags = (): Promise<ArtifactAgentFeatureFlag[]> => {
    return coreApi.getArtifactAgentFeatureFlags();
};

export const updateArtifactAgentFeatureFlag = (
    key: string,
    request: UpdateArtifactAgentFeatureFlagRequest,
): Promise<ArtifactAgentFeatureFlag> => {
    return coreApi.updateArtifactAgentFeatureFlag(key, request);
};

export const previewArtifactAgentRun = (
    templateId: string,
    request: ArtifactAgentPreviewRequest,
): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.previewArtifactAgentRun(templateId, request);
};

export const enqueueArtifactAgentRun = (
    templateId: string,
    request: ArtifactAgentPreviewRequest,
): Promise<ArtifactAgentRun> => {
    return coreApi.enqueueArtifactAgentRun(templateId, request);
};

export const startArtifactDecompositionBatch = (
    request: StartArtifactDecompositionBatchRequest,
): Promise<ArtifactDecompositionBatch> => {
    return coreApi.startArtifactDecompositionBatch(request);
};

export const getArtifactDecompositionBatches = (
    sourcePageId?: string,
    limit: number = 10,
): Promise<ArtifactDecompositionBatch[]> => {
    return coreApi.getArtifactDecompositionBatches(sourcePageId, limit);
};

export const getArtifactDecompositionBatch = (batchId: string): Promise<ArtifactDecompositionBatch> => {
    return coreApi.getArtifactDecompositionBatch(batchId);
};

export const getArtifactDecompositionBatchQualityReport = (batchId: string): Promise<ArtifactBatchQualityReport> => {
    return coreApi.getArtifactDecompositionBatchQualityReport(batchId);
};

export const getArtifactAgentWorkerSettings = (): Promise<ArtifactWorkerSettings> => {
    return coreApi.getArtifactAgentWorkerSettings();
};

export const cancelArtifactDecompositionBatch = (batchId: string): Promise<ArtifactDecompositionBatch> => {
    return coreApi.cancelArtifactDecompositionBatch(batchId);
};

export const resumeArtifactDecompositionBatch = (batchId: string): Promise<ArtifactDecompositionBatch> => {
    return coreApi.resumeArtifactDecompositionBatch(batchId);
};

export const retryFailedArtifactDecompositionBatch = (batchId: string): Promise<ArtifactDecompositionBatch> => {
    return coreApi.retryFailedArtifactDecompositionBatch(batchId);
};

export const getArtifactAgentRunPreview = (runId: string): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.getArtifactAgentRunPreview(runId);
};

export const getArtifactAgentRuns = (templateId?: string, limit: number = 30): Promise<ArtifactAgentRun[]> => {
    return coreApi.getArtifactAgentRuns(templateId, limit);
};

export const getArtifactAgentRun = (runId: string): Promise<ArtifactAgentRun> => {
    return coreApi.getArtifactAgentRun(runId);
};

export const getArtifactAgentRunEvents = (runId: string): Promise<ArtifactAgentRunEvent[]> => {
    return coreApi.getArtifactAgentRunEvents(runId);
};

export const compareArtifactAgentRuns = (fromRunId: string, toRunId: string): Promise<ArtifactAgentRunComparison> => {
    return coreApi.compareArtifactAgentRuns(fromRunId, toRunId);
};

export const validateArtifactAgentRun = (runId: string): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.validateArtifactAgentRun(runId);
};

export const retryArtifactAgentRun = (runId: string): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.retryArtifactAgentRun(runId);
};

export const resumeArtifactAgentRun = (runId: string): Promise<ArtifactAgentRun> => {
    return coreApi.resumeArtifactAgentRun(runId);
};

export const cancelArtifactAgentRunState = (runId: string): Promise<ArtifactAgentRun> => {
    return coreApi.cancelArtifactAgentRunState(runId);
};

export const cancelArtifactAgentRun = (runId: string): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.cancelArtifactAgentRun(runId);
};

export const updateArtifactAgentDraft = (
    runId: string,
    request: UpdateArtifactDraftRequest,
): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.updateArtifactAgentDraft(runId, request);
};

export const getArtifactAgentRevisions = (artifactId: string): Promise<ArtifactAgentRevision[]> => {
    return coreApi.getArtifactAgentRevisions(artifactId);
};

export const getArtifactAgentRevisionDiff = (
    artifactId: string,
    fromRevision: number,
    toRevision: number,
): Promise<ArtifactAgentDiff> => {
    return coreApi.getArtifactAgentRevisionDiff(artifactId, fromRevision, toRevision);
};

export const getArtifactAgentPublishedPageDiff = (artifactId: string): Promise<ArtifactAgentPublishedPageDiff> => {
    return coreApi.getArtifactAgentPublishedPageDiff(artifactId);
};

export const getArtifactAgentRunReviews = (runId: string): Promise<ArtifactAgentReview[]> => {
    return coreApi.getArtifactAgentRunReviews(runId);
};

export const approveArtifactAgentRun = (
    runId: string,
    request?: ArtifactAgentReviewRequest,
): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.approveArtifactAgentRun(runId, request);
};

export const requestArtifactAgentRunChanges = (
    runId: string,
    request?: ArtifactAgentReviewRequest,
): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.requestArtifactAgentRunChanges(runId, request);
};

export const rejectArtifactAgentRun = (
    runId: string,
    request?: ArtifactAgentReviewRequest,
): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.rejectArtifactAgentRun(runId, request);
};

export const publishArtifactAgentRun = (
    runId: string,
    request?: PublishArtifactRequest,
): Promise<ArtifactAgentPreviewResponse> => {
    return coreApi.publishArtifactAgentRun(runId, request);
};

export const getKnowledgeDecompositionCategories = (params?: {
    spaceId?: string | null;
    projectId?: string | null;
    includeDisabled?: boolean;
}): Promise<KnowledgeDecompositionCategory[]> => {
    return coreApi.getKnowledgeDecompositionCategories(params);
};

export const getKnowledgeDecompositionCategory = (id: string): Promise<KnowledgeDecompositionCategory> => {
    return coreApi.getKnowledgeDecompositionCategory(id);
};

export const getKnowledgeDecompositionCategoryMetadata = (): Promise<KnowledgeDecompositionCategoryMetadata> => {
    return coreApi.getKnowledgeDecompositionCategoryMetadata();
};

export const suggestKnowledgeDecompositionCategory = (
    request: SuggestKnowledgeDecompositionCategoryRequest,
): Promise<KnowledgeDecompositionCategorySuggestionResponse> => {
    return coreApi.suggestKnowledgeDecompositionCategory(request);
};

export const createKnowledgeDecompositionCategory = (
    request: UpsertKnowledgeDecompositionCategoryRequest,
): Promise<KnowledgeDecompositionCategory> => {
    return coreApi.createKnowledgeDecompositionCategory(request);
};

export const updateKnowledgeDecompositionCategory = (
    id: string,
    request: UpsertKnowledgeDecompositionCategoryRequest,
): Promise<KnowledgeDecompositionCategory> => {
    return coreApi.updateKnowledgeDecompositionCategory(id, request);
};

export const updateKnowledgeDecompositionCategoryEnabled = (
    id: string,
    request: UpdateKnowledgeDecompositionCategoryEnabledRequest,
): Promise<KnowledgeDecompositionCategory> => {
    return coreApi.updateKnowledgeDecompositionCategoryEnabled(id, request);
};

export const getKnowledgeDecompositionCategoryVersions = (
    id: string,
    limit?: number,
): Promise<KnowledgeDecompositionCategoryVersionHistory> => {
    return coreApi.getKnowledgeDecompositionCategoryVersions(id, limit);
};

export const rollbackKnowledgeDecompositionCategory = (
    id: string,
    request: RollbackKnowledgeDecompositionCategoryRequest,
): Promise<KnowledgeDecompositionCategory> => {
    return coreApi.rollbackKnowledgeDecompositionCategory(id, request);
};

export const deleteKnowledgeDecompositionCategory = (id: string): Promise<void> => {
    return coreApi.deleteKnowledgeDecompositionCategory(id);
};

export const reorderKnowledgeDecompositionCategories = (
    request: ReorderKnowledgeDecompositionCategoriesRequest,
): Promise<KnowledgeDecompositionCategory[]> => {
    return coreApi.reorderKnowledgeDecompositionCategories(request);
};

export const validateKnowledgeDecompositionCategory = (
    request: UpsertKnowledgeDecompositionCategoryRequest,
): Promise<KnowledgeDecompositionCategoryValidationResult> => {
    return coreApi.validateKnowledgeDecompositionCategory(request);
};

export const simulateKnowledgeDecompositionCategory = (
    request: KnowledgeDecompositionCategorySimulationRequest,
): Promise<KnowledgeDecompositionCategorySimulationResponse> => {
    return coreApi.simulateKnowledgeDecompositionCategory(request);
};

export const getKnowledgeDecompositionProfiles = (): Promise<KnowledgeDecompositionProfile[]> => {
    return coreApi.getKnowledgeDecompositionProfiles();
};

export const getKnowledgeDecompositionProfileVersions = (
    profileId: string,
): Promise<KnowledgeDecompositionProfileVersion[]> => {
    return coreApi.getKnowledgeDecompositionProfileVersions(profileId);
};

export const createKnowledgeDecompositionProfile = (
    request: CreateKnowledgeDecompositionProfileRequest,
): Promise<KnowledgeDecompositionProfile> => {
    return coreApi.createKnowledgeDecompositionProfile(request);
};

export const updateKnowledgeDecompositionProfile = (
    profileId: string,
    request: UpdateKnowledgeDecompositionProfileRequest,
): Promise<KnowledgeDecompositionProfile> => {
    return coreApi.updateKnowledgeDecompositionProfile(profileId, request);
};

export const createKnowledgeDecompositionProfileVersion = (
    profileId: string,
    request: CreateKnowledgeDecompositionProfileVersionRequest,
): Promise<KnowledgeDecompositionProfile> => {
    return coreApi.createKnowledgeDecompositionProfileVersion(profileId, request);
};

export const deleteKnowledgeDecompositionProfile = (profileId: string): Promise<void> => {
    return coreApi.deleteKnowledgeDecompositionProfile(profileId);
};

export const publishKnowledgeDecompositionProfileVersion = (
    profileId: string,
    versionId: string,
): Promise<KnowledgeDecompositionProfile> => {
    return coreApi.publishKnowledgeDecompositionProfileVersion(profileId, versionId);
};

export const cloneKnowledgeDecompositionProfile = (
    profileId: string,
    request?: CloneKnowledgeDecompositionProfileRequest,
): Promise<KnowledgeDecompositionProfile> => {
    return coreApi.cloneKnowledgeDecompositionProfile(profileId, request);
};

export const exportKnowledgeDecompositionRun = (runId: string): Promise<KnowledgeDecompositionRunExportResponse> => {
    return coreApi.exportKnowledgeDecompositionRun(runId);
};

export const compareKnowledgeDecompositionRuns = (
    runId: string,
    baselineRunId: string,
): Promise<KnowledgeDecompositionRunComparisonResponse> => {
    return coreApi.compareKnowledgeDecompositionRuns(runId, baselineRunId);
};

export const getPageDecompositionRuns = (pageId: string): Promise<KnowledgeDecompositionRun[]> => {
    return coreApi.getPageDecompositionRuns(pageId);
};

export const getFileDecompositionRuns = (fileId: string): Promise<KnowledgeDecompositionRun[]> => {
    return coreApi.getFileDecompositionRuns(fileId);
};

export const getLatestFileDecompositionRun = (fileId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.getLatestFileDecompositionRun(fileId);
};

export const getLatestPageDecompositionRun = (pageId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.getLatestPageDecompositionRun(pageId);
};

export const previewPageDecompositionRun = (
    pageId: string,
    request?: KnowledgeDecompositionPreviewRequest,
): Promise<KnowledgeDecompositionPreviewResponse> => {
    return coreApi.previewPageDecompositionRun(pageId, request);
};

export const getKnowledgeDecompositionRunFragments = (runId: string): Promise<KnowledgeAnalysisFragment[]> => {
    return coreApi.getKnowledgeDecompositionRunFragments(runId);
};

export const getKnowledgeDecompositionRunEvents = (runId: string): Promise<KnowledgeDecompositionRunEvent[]> => {
    return coreApi.getKnowledgeDecompositionRunEvents(runId);
};

export const updateKnowledgeDecompositionFragmentReview = (
    runId: string,
    fragmentId: string,
    request: UpdateKnowledgeAnalysisFragmentReviewRequest,
): Promise<KnowledgeDecompositionPreviewResponse> => {
    return coreApi.updateKnowledgeDecompositionFragmentReview(runId, fragmentId, request);
};

export const bulkReviewKnowledgeDecompositionFragments = (
    runId: string,
    request: BulkReviewKnowledgeAnalysisFragmentsRequest,
): Promise<KnowledgeDecompositionPreviewResponse> => {
    return coreApi.bulkReviewKnowledgeDecompositionFragments(runId, request);
};

export const mergeKnowledgeDecompositionFragments = (
    runId: string,
    request: MergeKnowledgeAnalysisFragmentsRequest,
): Promise<KnowledgeDecompositionPreviewResponse> => {
    return coreApi.mergeKnowledgeDecompositionFragments(runId, request);
};

export const splitKnowledgeDecompositionFragment = (
    runId: string,
    fragmentId: string,
    request: SplitKnowledgeAnalysisFragmentRequest,
): Promise<KnowledgeDecompositionPreviewResponse> => {
    return coreApi.splitKnowledgeDecompositionFragment(runId, fragmentId, request);
};

export const getKnowledgeDecompositionRunRelations = (runId: string): Promise<KnowledgeAnalysisFragmentRelation[]> => {
    return coreApi.getKnowledgeDecompositionRunRelations(runId);
};

export const rebuildKnowledgeDecompositionRunRelations = (runId: string): Promise<KnowledgeAnalysisFragmentRelation[]> => {
    return coreApi.rebuildKnowledgeDecompositionRunRelations(runId);
};

export const generateKnowledgeDecompositionDrafts = (
    runId: string,
    request?: GenerateKnowledgeDecompositionDraftsRequest,
): Promise<KnowledgeDecompositionDraftGenerationResponse> => {
    return coreApi.generateKnowledgeDecompositionDrafts(runId, request);
};

export const retryKnowledgeDecompositionRun = (runId: string): Promise<KnowledgeDecompositionPreviewResponse> => {
    return coreApi.retryKnowledgeDecompositionRun(runId);
};

export const approveKnowledgeDecompositionRun = (runId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.approveKnowledgeDecompositionRun(runId);
};

export const cancelKnowledgeDecompositionRun = (runId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.cancelKnowledgeDecompositionRun(runId);
};

export const persistPreviewDecompositionRun = (runId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.persistPreviewDecompositionRun(runId);
};
