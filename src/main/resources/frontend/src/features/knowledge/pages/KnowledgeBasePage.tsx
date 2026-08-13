import React, { FC, useState, useCallback, useEffect } from 'react';
import { useMemo } from 'react';
import { UploadCloud, Settings, Upload } from 'lucide-react';
import { Heading, SectionHeader, SidebarToggleButton } from '../../../components';
import { SidebarLayoutShell } from '../../../components/containers';
import { useFileManagerStore } from '../hooks/useFileManagerStore';
import { useFileUpload } from '../hooks/useFileUpload';
import { useKnowledgeBase } from '../hooks/useKnowledgeBase';
import { useKnowledgeTree } from '../hooks/useKnowledgeTree';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useDragAndDrop } from '../../../hooks/useDragAndDrop';
import { KnowledgeConfigPanel } from '../components/KnowledgeConfigPanel';
import { FileUploadProgress } from '../components/FileUploadProgress';
import {
    TableColumnSettings,
    TablePagination,
    useTableSettings,
} from '../../../components/table';
import { FileViewerModal } from '../components/FileViewerModal';
import {
    DataTableToolbar,
    FilterButton,
    SearchInput,
    TableToolbarButton,
} from '../../../components/table-toolbar';
import { TypeFilter, DateFilter, SortBy, SortDirection } from '../types';
import { KNOWLEDGE_COLUMNS, KnowledgeDataTable } from '../components/KnowledgeDataTable';
import { KnowledgeFilterPanel } from '../components/KnowledgeFilterPanel';
import { GenerateTestsModal } from '../components/GenerateTestsModal';
import { LinkToProjectModal } from '../components/LinkToProjectModal';
import { MovePageToSpaceModal } from '../components/MovePageToSpaceModal';
import { KnowledgeTreeSidebar } from '../components/KnowledgeTreeSidebar';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import type { FileDto } from '../types/fileApiTypes';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeBasePage.module.css';
import { getKnowledgeItemEditHref } from '../utils/knowledgeItemRoutes';

export const KnowledgeBasePage: FC = () => {
    const { navigateWithTransition } = useKnowledgeRouteTransition();
    const { searchTerm, setSearchTerm } = useFileManagerStore();

    const selectedSpaceId = useKnowledgeStore((state) => state.selectedSpaceId);
    const setSelectedSpaceId = useKnowledgeStore((state) => state.setSelectedSpaceId);

    const { uploads, uploadFilesAsync } = useFileUpload();
    const [isConfigOpen, setIsConfigOpen] = useState(false);
    const [viewingFile, setViewingFile] = useState<FileDto | null>(null);
    const [isGenerateTestsModalOpen, setIsGenerateTestsModalOpen] = useState(false);
    const [generateTestsItems, setGenerateTestsItems] = useState<UnifiedItem[]>([]);
    const [isLinkToProjectModalOpen, setIsLinkToProjectModalOpen] = useState(false);
    const [linkToProjectItem, setLinkToProjectItem] = useState<UnifiedItem | null>(null);
    const [movePageToSpaceItem, setMovePageToSpaceItem] = useState<UnifiedItem | null>(null);
    const [showFilters, setShowFilters] = useState(false);

    const {
        // State
        selectedIds,
        typeFilter,
        dateFilter,
        statusFilter,
        sortBy,
        sortDirection,
        filePagination,
        filteredAndSortedItems,
        paginatedItems,
        isLoading,
        fileInputRef,
        currentPage,
        totalPages,
        totalItems,

        // Setters
        setTypeFilter,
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
        return candidates[0];
    }, [filteredAndSortedItems, treeItems]);

    const handleView = useCallback((item: UnifiedItem) => {
        if (item.type === 'file') {
            const importedPage = getEditablePageForFile(item.id);
            navigateWithTransition(importedPage ? `/knowledge/${importedPage.id}` : `/knowledge/files/${item.id}`);
        } else if (item.type === 'page') {
            navigateWithTransition(`/knowledge/${item.id}`);
        }
    }, [getEditablePageForFile, navigateWithTransition]);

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
        setDateFilter('ALL');
        setStatusFilter('ALL');
        setSortBy('title');
        setSortDirection('asc');
        resetFilePage();
    }, [resetFilePage, setDateFilter, setSortBy, setSortDirection, setStatusFilter, setTypeFilter]);

    const activeKnowledgeFilterCount = [
        typeFilter !== 'ALL',
        dateFilter !== 'ALL',
        statusFilter !== 'ALL',
        sortBy !== 'title' || sortDirection !== 'asc',
    ].filter(Boolean).length;
    const hasPagination = totalItems > 0;
    const filteredSelectedRowCount = useMemo(
        () => filteredAndSortedItems.filter(item => selectedIds.has(item.id)).length,
        [filteredAndSortedItems, selectedIds],
    );
    const selectedCurrentPageRowCount = useMemo(
        () => paginatedItems.filter(item => selectedIds.has(item.id)).length,
        [paginatedItems, selectedIds],
    );
    const selectCurrentKnowledgePage = useCallback(() => {
        handleSelectIds(new Set([
            ...selectedIds,
            ...paginatedItems.map(item => item.id),
        ]));
    }, [handleSelectIds, paginatedItems, selectedIds]);
    const selectAllKnowledgeRows = useCallback(() => {
        handleSelectIds(new Set(filteredAndSortedItems.map(item => item.id)));
    }, [filteredAndSortedItems, handleSelectIds]);
    const clearKnowledgeSelection = useCallback(() => {
        handleSelectIds(new Set());
    }, [handleSelectIds]);
    const {
        columns: tableColumns,
        isLoaded: areColumnSettingsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings,
    } = useTableSettings<UnifiedItem>('knowledge-table', KNOWLEDGE_COLUMNS);
    const configurableColumns = useMemo(
        () => tableColumns.filter(column => column.key !== 'checkbox' && column.key !== 'actions'),
        [tableColumns],
    );
    const visibleConfigurableColumnsCount = useMemo(
        () => configurableColumns.filter(column => column.visible).length,
        [configurableColumns],
    );

    const handleSelectSpace = useCallback((spaceId: string | null) => {
        setSelectedSpaceId(spaceId);
        resetFilePage();
    }, [resetFilePage, setSelectedSpaceId]);

    // Generate tests handlers
    const handleGenerateTests = useCallback((item: UnifiedItem) => {
        setGenerateTestsItems([item]);
        setIsGenerateTestsModalOpen(true);
    }, []);

    const handleBulkGenerateTests = useCallback((selectedItems: UnifiedItem[]) => {
        setGenerateTestsItems(selectedItems);
        setIsGenerateTestsModalOpen(true);
    }, []);

    // Link to project handler
    const handleLinkToProject = useCallback((item: UnifiedItem) => {
        setLinkToProjectItem(item);
        setIsLinkToProjectModalOpen(true);
    }, []);

    const handleMovePageToSpace = useCallback((item: UnifiedItem) => {
        if (item.type !== 'page') {
            return;
        }
        setMovePageToSpaceItem(item);
    }, []);

    // Edit handler - открывает редактор для страниц и файлов
    const handleEdit = useCallback((item: UnifiedItem) => {
        navigateWithTransition(getKnowledgeItemEditHref(item));
    }, [navigateWithTransition]);

    const containerClass = sharedStyles.pageContainer;

    return (
        <div className={containerClass}>
            <SidebarLayoutShell
                header={(
                    <SectionHeader
                        isPageHeader
                        icon={<SidebarToggleButton sidebarLabel="дерево базы знаний" />}
                        title={<Heading level={2}>База знаний</Heading>}
                    />
                )}
                sidebar={(
                    <KnowledgeTreeSidebar
                        className={sharedStyles.knowledgeTransitionSidebar}
                        currentSpaceId={selectedSpaceId}
                        onSelectSpace={handleSelectSpace}
                        items={treeItems}
                        isTreeLoading={isTreeLoading}
                        activeItemId={selectedIds.size === 1 ? Array.from(selectedIds)[0] : null}
                        onOpenItem={handleView}
                    />
                )}
                persistenceKey="knowledge-tree"
                workspaceClassName={sharedStyles.layout}
                contentClassName={`${sharedStyles.content} ${sharedStyles.knowledgeTransitionContent}`}
                contentProps={{ 'data-knowledge-transition-content': 'true' }}
                onDragEnter={handleDragEnter}
                onDragOver={handleDragOver}
                onDragLeave={handleDragLeave}
                onDrop={handleDrop}
            >
                    {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}

                    {isDragActive && (
                        <div className={sharedStyles.dragOverlay}>
                            <UploadCloud size={48} style={{ color: 'hsl(var(--primary))', marginBottom: '1rem' }} />
                            <span style={{ color: 'hsl(var(--primary))', fontSize: '1.2rem' }}>Отпустите файлы для загрузки</span>
                        </div>
                    )}

                    <div className={sharedStyles.contentInner}>
                        <>
                        {/* Unified table toolbar */}
                        <DataTableToolbar
                            visible={!isLoading}
                            left={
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
                            right={
                                <>
                                    <TableToolbarButton
                                        type="button"
                                        icon={<Settings size={18} />}
                                        tooltip="Конфигурация базы знаний"
                                        onClick={() => setIsConfigOpen(true)}
                                    />
                                    <TableToolbarButton
                                        type="button"
                                        icon={<Upload size={18} />}
                                        tooltip="Загрузить файлы"
                                        onClick={handleUploadFile}
                                    />
                                    {areColumnSettingsLoaded && (
                                        <TableColumnSettings
                                            columns={tableColumns}
                                            onToggleVisibility={toggleColumnVisibility}
                                            onMoveColumn={moveColumn}
                                            onReset={resetSettings}
                                            trigger={(
                                                <TableToolbarButton
                                                    type="button"
                                                    iconOnly={false}
                                                    tooltip="Настройка колонок"
                                                    aria-label={`Настройка колонок: ${visibleConfigurableColumnsCount} из ${configurableColumns.length}`}
                                                >
                                                    Колонки {visibleConfigurableColumnsCount}/{configurableColumns.length}
                                                </TableToolbarButton>
                                            )}
                                        />
                                    )}
                                </>
                            }
                        />

                        {showFilters && (
                            <KnowledgeFilterPanel
                                typeFilter={typeFilter}
                                dateFilter={dateFilter}
                                statusFilter={statusFilter}
                                sortBy={sortBy}
                                sortDirection={sortDirection}
                                onTypeFilterChange={handleTypeFilterChange}
                                onDateFilterChange={handleDateFilterChange}
                                onStatusFilterChange={handleStatusFilterChange}
                                onSortByChange={handleSortByChange}
                                onSortDirectionChange={handleSortDirectionChange}
                            />
                        )}

                        <div className={styles.tableBlock}>
                            <div className={styles.tableSurface}>
                                <KnowledgeDataTable
                                    className={styles.tableWrapper}
                                    items={paginatedItems}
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
                                    onMoveToSpace={handleMovePageToSpace}
                                    onGenerateTests={handleGenerateTests}
                                    onGenerateTestsItems={handleBulkGenerateTests}
                                    onLinkToProject={handleLinkToProject}
                                    onDownloadItems={handleBulkDownload}
                                    onReindexItems={handleBulkReindex}
                                    onBulkDelete={handleBulkDelete}
                                  allColumns={tableColumns}
                                  areColumnSettingsLoaded={areColumnSettingsLoaded}
                                  onMoveColumn={moveColumn}
                                />
                            </div>

                            {hasPagination && (
                                <TablePagination
                                    className={styles.tablePagination}
                                    currentPage={currentPage + 1}
                                    pageSize={filePagination.size}
                                    totalPages={Math.max(1, totalPages)}
                                    selectedRowCount={filteredSelectedRowCount}
                                    selectedCurrentPageRowCount={selectedCurrentPageRowCount}
                                    currentPageRowCount={paginatedItems.length}
                                    totalRowCount={totalItems}
                                    onPageChange={(p) => setFilePagination(prev => ({...prev, page: p - 1}))}
                                    onPageSizeChange={(size) => setFilePagination(prev => ({...prev, page: 0, size}))}
                                    onSelectCurrentPage={selectCurrentKnowledgePage}
                                    onSelectAllRows={selectAllKnowledgeRows}
                                    onClearSelection={clearKnowledgeSelection}
                                />
                            )}
                        </div>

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

                        <MovePageToSpaceModal
                            isOpen={Boolean(movePageToSpaceItem)}
                            onClose={() => setMovePageToSpaceItem(null)}
                            item={movePageToSpaceItem}
                            onMoved={() => setMovePageToSpaceItem(null)}
                        />

                        </>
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
            </SidebarLayoutShell>
        </div>
    );
};
