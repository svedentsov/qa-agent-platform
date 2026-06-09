import React, { FC, useState, useCallback, useEffect } from 'react';
import { UploadCloud, Download, RefreshCw, Trash, Play } from 'lucide-react';
import { useThemeStore } from '../../../state/useThemeStore';
import { useFileManagerStore } from '../hooks/useFileManagerStore';
import { useFileUpload } from '../hooks/useFileUpload';
import { useKnowledgeBase } from '../hooks/useKnowledgeBase';
import { useKnowledgeTree } from '../hooks/useKnowledgeTree';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useDragAndDrop } from '../../../hooks/useDragAndDrop';
import { KnowledgeConfigPanel } from '../components/KnowledgeConfigPanel';
import { FileUploadProgress } from '../components/FileUploadProgress';
import { PaginationControls } from '../components/PaginationControls';
import { FileViewerModal } from '../components/FileViewerModal';
import { DataTableToolbar, BulkActionButton, FilterButton, SearchInput } from '../../../components/table-toolbar';
import { TypeFilter, RequirementTypeFilter, DateFilter, SortBy, SortDirection } from '../types';
import { KnowledgeDataTable } from '../components/KnowledgeDataTable';
import { KnowledgeFilterPanel } from '../components/KnowledgeFilterPanel';
import { GenerateTestsModal } from '../components/GenerateTestsModal';
import { LinkToProjectModal } from '../components/LinkToProjectModal';
import { KnowledgeTreeSidebar } from '../components/KnowledgeTreeSidebar';
import { KnowledgePageHeader } from '../components/KnowledgePageHeader';
import { KnowledgeCoverageDashboard } from '../components/KnowledgeCoverageDashboard';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import { FileDto } from '../../../types';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeBasePage.module.css';

const getInitialViewMode = (): 'list' | 'dashboard' => {
    if (typeof window === 'undefined') {
        return 'list';
    }

    return new URLSearchParams(window.location.search).get('view') === 'dashboard' ? 'dashboard' : 'list';
};

export const KnowledgeBasePage: FC = () => {
    const { navigateWithTransition } = useKnowledgeRouteTransition();
    const { searchTerm, setSearchTerm } = useFileManagerStore();
    const contentLayout = useThemeStore(s => s.contentLayout);

    const selectedSpaceId = useKnowledgeStore((state) => state.selectedSpaceId);
    const setSelectedSpaceId = useKnowledgeStore((state) => state.setSelectedSpaceId);

    const { uploads, uploadFilesAsync } = useFileUpload();
    const [isConfigOpen, setIsConfigOpen] = useState(false);
    const [viewingFile, setViewingFile] = useState<FileDto | null>(null);
    const [isGenerateTestsModalOpen, setIsGenerateTestsModalOpen] = useState(false);
    const [generateTestsItems, setGenerateTestsItems] = useState<UnifiedItem[]>([]);
    const [isLinkToProjectModalOpen, setIsLinkToProjectModalOpen] = useState(false);
    const [linkToProjectItem, setLinkToProjectItem] = useState<UnifiedItem | null>(null);
    const [viewMode, setViewMode] = useState<'list' | 'dashboard'>(() => getInitialViewMode());
    const [showFilters, setShowFilters] = useState(false);

    const {
        // State
        selectedIds,
        typeFilter,
        requirementTypeFilter,
        dateFilter,
        statusFilter,
        sortBy,
        sortDirection,
        filePagination,
        filteredAndSortedItems,
        isLoading,
        fileInputRef,
        totalPages,

        // Setters
        setTypeFilter,
        setRequirementTypeFilter,
        setDateFilter,
        setStatusFilter,
        setSortBy,
        setSortDirection,
        setFilePagination,

        // Handlers
        handleSort,
        handleBulkDelete,
        handleBulkDownload,
        handleBulkReindex,
        handleSelectAll,
        handleSelectIds,
        handleSelectRow,
        handleUploadFile,
        handleDelete,
    } = useKnowledgeBase(searchTerm, selectedSpaceId);
    const { items: treeItems, isLoading: isTreeLoading } = useKnowledgeTree(selectedSpaceId);

    // Drag and drop
    const { isDragging: isDragActive, handleDragEnter, handleDragLeave, handleDragOver, handleDrop } = useDragAndDrop({
        onDropFiles: (files) => uploadFilesAsync(files, selectedSpaceId)
    });

    // Sync drag state with store
    useEffect(() => {
        const { setIsDragging } = useFileManagerStore.getState();
        setIsDragging(isDragActive);
    }, [isDragActive]);

    // File input handler
    const handleFileInputChange = useCallback((e: React.ChangeEvent<HTMLInputElement>) => {
        if (e.target.files && e.target.files.length > 0) {
            uploadFilesAsync(Array.from(e.target.files), selectedSpaceId);
            e.target.value = '';
        }
    }, [uploadFilesAsync, selectedSpaceId]);

    // View handler - открывает редактор для файлов и страниц
    const getEditablePageForFile = useCallback((fileId: string) => {
        const candidates = [...filteredAndSortedItems, ...treeItems].filter(candidate =>
            candidate.type === 'page' && candidate.sourceFileId === fileId
        );
        return candidates.find(candidate => candidate.sourceFragmentType === 'FULL_FILE') ?? candidates[0];
    }, [filteredAndSortedItems, treeItems]);

    const handleView = useCallback((item: UnifiedItem) => {
        if (item.type === 'file') {
            const importedPage = getEditablePageForFile(item.id);
            navigateWithTransition(importedPage ? `/knowledge/${importedPage.id}` : `/knowledge/files/${item.id}`);
        } else if (item.type === 'page') {
            navigateWithTransition(`/knowledge/${item.id}`);
        }
    }, [getEditablePageForFile, navigateWithTransition]);

    // Bulk operations with current items
    const onBulkDelete = useCallback(() => {
        handleBulkDelete(filteredAndSortedItems);
    }, [handleBulkDelete, filteredAndSortedItems]);

    const onBulkDownload = useCallback(() => {
        const selectedItems = filteredAndSortedItems.filter(i => selectedIds.has(i.id));
        handleBulkDownload(selectedItems);
    }, [handleBulkDownload, filteredAndSortedItems, selectedIds]);

    const onBulkReindex = useCallback(() => {
        handleBulkReindex(filteredAndSortedItems);
    }, [handleBulkReindex, filteredAndSortedItems]);

    const resetFilePage = useCallback(() => {
        setFilePagination(prev => ({ ...prev, page: 0 }));
    }, [setFilePagination]);

    // Search handler
    const handleSearchChange = useCallback((value: string) => {
        setSearchTerm(value);
        resetFilePage();
    }, [resetFilePage, setSearchTerm]);

    const handleTypeFilterChange = useCallback((value: TypeFilter) => {
        setTypeFilter(value);
        resetFilePage();
    }, [resetFilePage, setTypeFilter]);

    const handleRequirementTypeFilterChange = useCallback((value: RequirementTypeFilter) => {
        setRequirementTypeFilter(value);
        resetFilePage();
    }, [resetFilePage, setRequirementTypeFilter]);

    const handleDateFilterChange = useCallback((value: DateFilter) => {
        setDateFilter(value);
        resetFilePage();
    }, [resetFilePage, setDateFilter]);

    const handleStatusFilterChange = useCallback((value: string) => {
        setStatusFilter(value);
        resetFilePage();
    }, [resetFilePage, setStatusFilter]);

    const handleSortByChange = useCallback((value: SortBy) => {
        setSortBy(value);
        resetFilePage();
    }, [resetFilePage, setSortBy]);

    const handleSortDirectionChange = useCallback((value: SortDirection) => {
        setSortDirection(value);
        resetFilePage();
    }, [resetFilePage, setSortDirection]);

    const handleClearConfiguredFilters = useCallback(() => {
        setTypeFilter('ALL');
        setRequirementTypeFilter('ALL');
        setDateFilter('ALL');
        setStatusFilter('ALL');
        setSortBy('title');
        setSortDirection('asc');
        resetFilePage();
    }, [resetFilePage, setDateFilter, setRequirementTypeFilter, setSortBy, setSortDirection, setStatusFilter, setTypeFilter]);

    const activeKnowledgeFilterCount = [
        typeFilter !== 'ALL',
        requirementTypeFilter !== 'ALL',
        dateFilter !== 'ALL',
        statusFilter !== 'ALL',
        sortBy !== 'title' || sortDirection !== 'asc',
    ].filter(Boolean).length;

    const handleSelectSpace = useCallback((spaceId: string | null) => {
        setSelectedSpaceId(spaceId);
        resetFilePage();
    }, [resetFilePage, setSelectedSpaceId]);

    // Generate tests handlers
    const handleGenerateTests = useCallback((item: UnifiedItem) => {
        setGenerateTestsItems([item]);
        setIsGenerateTestsModalOpen(true);
    }, []);

    const handleBulkGenerateTests = useCallback(() => {
        const selectedItems = filteredAndSortedItems.filter(i => selectedIds.has(i.id));
        setGenerateTestsItems(selectedItems);
        setIsGenerateTestsModalOpen(true);
    }, [filteredAndSortedItems, selectedIds]);

    // Link to project handler
    const handleLinkToProject = useCallback((item: UnifiedItem) => {
        setLinkToProjectItem(item);
        setIsLinkToProjectModalOpen(true);
    }, []);

    // Edit handler - открывает редактор для страниц и файлов
    const handleEdit = useCallback((item: UnifiedItem) => {
        if (item.type === 'page') {
            navigateWithTransition(`/knowledge/${item.id}/edit`);
        } else if (item.type === 'file') {
            const importedPage = getEditablePageForFile(item.id);
            navigateWithTransition(importedPage ? `/knowledge/${importedPage.id}/edit` : `/knowledge/files/${item.id}/edit`);
        }
    }, [getEditablePageForFile, navigateWithTransition]);

    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div
                className={sharedStyles.layout}
                onDragEnter={handleDragEnter}
                onDragOver={handleDragOver}
                onDragLeave={handleDragLeave}
                onDrop={handleDrop}
            >
                {/* Left Sidebar */}
                <KnowledgeTreeSidebar
                    className={sharedStyles.knowledgeTransitionSidebar}
                    currentSpaceId={selectedSpaceId}
                    items={treeItems}
                    isTreeLoading={isTreeLoading}
                    activeItemId={selectedIds.size === 1 ? Array.from(selectedIds)[0] : null}
                    onOpenItem={handleView}
                />

                {/* Right Content */}
                <div
                    className={`${sharedStyles.content} ${sharedStyles.knowledgeTransitionContent}`}
                    data-knowledge-transition-content="true"
                >
                    {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}

                    {isDragActive && (
                        <div className={sharedStyles.dragOverlay}>
                            <UploadCloud size={48} style={{ color: 'hsl(var(--primary))', marginBottom: '1rem' }} />
                            <span style={{ color: 'hsl(var(--primary))', fontSize: '1.2rem' }}>Отпустите файлы для загрузки</span>
                        </div>
                    )}

                    <KnowledgePageHeader
                        currentSpaceId={selectedSpaceId}
                        onSelectSpace={handleSelectSpace}
                        analyticsActive={viewMode === 'dashboard'}
                        onAnalyticsClick={() => setViewMode(viewMode === 'list' ? 'dashboard' : 'list')}
                        onArtifactAgentsClick={() => navigateWithTransition('/knowledge/artifact-agents')}
                        onCategoriesClick={() => navigateWithTransition('/knowledge/decomposition/categories')}
                        onProfilesClick={() => navigateWithTransition('/knowledge/decomposition/profiles')}
                        onConfigClick={() => setIsConfigOpen(true)}
                        onCreatePage={() => navigateWithTransition('/knowledge/new')}
                        onUploadFiles={handleUploadFile}
                    />

                    <div className={sharedStyles.contentInner}>
                        {/* Coverage Dashboard View */}
                        {viewMode === 'dashboard' ? (
                            <KnowledgeCoverageDashboard />
                        ) : (
                        <>
                        {/* Toolbar with bulk actions */}
                        <DataTableToolbar
                            visible={!isLoading}
                            left={
                                <>
                                    <BulkActionButton
                                        icon={<Download size={18} />}
                                        selectedCount={selectedIds.size}
                                        tooltipWithSelection="Скачать {count} выбранных"
                                        tooltipWithoutSelection="Выберите элементы для скачивания"
                                        onClick={onBulkDownload}
                                    />
                                    <BulkActionButton
                                        icon={<RefreshCw size={18} />}
                                        selectedCount={selectedIds.size}
                                        tooltipWithSelection="Переиндексировать {count} выбранных"
                                        tooltipWithoutSelection="Выберите элементы для переиндексации"
                                        onClick={onBulkReindex}
                                    />
                                    <BulkActionButton
                                        icon={<Trash size={18} />}
                                        variant="danger"
                                        selectedCount={selectedIds.size}
                                        tooltipWithSelection="Удалить {count} выбранных"
                                        tooltipWithoutSelection="Выберите элементы для удаления"
                                        onClick={onBulkDelete}
                                    />
                                    <BulkActionButton
                                        icon={<Play size={18} />}
                                        selectedCount={selectedIds.size}
                                        tooltipWithSelection="Сгенерировать тесты из {count} выбранных"
                                        tooltipWithoutSelection="Выберите страницы для генерации тестов"
                                        onClick={handleBulkGenerateTests}
                                    />
                                </>
                            }
                            right={
                                <>
                                    <SearchInput
                                        placeholder="Поиск по базе знаний..."
                                        value={searchTerm}
                                        onChange={(e) => handleSearchChange(e.target.value)}
                                    />
                                    <FilterButton
                                        tooltip={activeKnowledgeFilterCount > 0 ? `Фильтры: ${activeKnowledgeFilterCount}` : 'Фильтры'}
                                        active={showFilters || activeKnowledgeFilterCount > 0}
                                        count={activeKnowledgeFilterCount}
                                        onClearFilters={handleClearConfiguredFilters}
                                        onClick={() => setShowFilters(prev => !prev)}
                                    />
                                </>
                            }
                        />

                        {showFilters && (
                            <KnowledgeFilterPanel
                                typeFilter={typeFilter}
                                requirementTypeFilter={requirementTypeFilter}
                                dateFilter={dateFilter}
                                statusFilter={statusFilter}
                                sortBy={sortBy}
                                sortDirection={sortDirection}
                                onTypeFilterChange={handleTypeFilterChange}
                                onRequirementTypeFilterChange={handleRequirementTypeFilterChange}
                                onDateFilterChange={handleDateFilterChange}
                                onStatusFilterChange={handleStatusFilterChange}
                                onSortByChange={handleSortByChange}
                                onSortDirectionChange={handleSortDirectionChange}
                            />
                        )}

                        <KnowledgeDataTable
                            className={styles.tableWrapper}
                            items={filteredAndSortedItems}
                            selectedIds={selectedIds}
                            sortBy={sortBy}
                            sortDirection={sortDirection}
                            isLoading={isLoading}
                            searchTerm={searchTerm}
                            onSort={handleSort}
                            onSelectAll={handleSelectAll}
                            onSelectIds={handleSelectIds}
                            onSelectRow={handleSelectRow}
                            onView={handleView}
                            onDelete={handleDelete}
                            onEdit={handleEdit}
                            onGenerateTests={handleGenerateTests}
                            onLinkToProject={handleLinkToProject}
                        />

                        <GenerateTestsModal
                            isOpen={isGenerateTestsModalOpen}
                            onClose={() => setIsGenerateTestsModalOpen(false)}
                            items={generateTestsItems}
                        />

                        <LinkToProjectModal
                            isOpen={isLinkToProjectModalOpen}
                            onClose={() => setIsLinkToProjectModalOpen(false)}
                            item={linkToProjectItem}
                            onLinked={() => {
                                setLinkToProjectItem(null);
                            }}
                        />

                        {totalPages > 1 && (
                            <PaginationControls
                                page={filePagination.page}
                                totalPages={totalPages}
                                onPageChange={(p) => setFilePagination(prev => ({...prev, page: p}))}
                            />
                        )}

                        
                        </>
                        )}
                    </div>

                    <KnowledgeConfigPanel isOpen={isConfigOpen} onClose={() => setIsConfigOpen(false)} />

                    <input
                        ref={fileInputRef}
                        type="file"
                        style={{ display: 'none' }}
                        onChange={handleFileInputChange}
                        multiple
                    />

                    <FileViewerModal file={viewingFile} onClose={() => setViewingFile(null)} />
                </div>
            </div>
        </div>
    );
};
