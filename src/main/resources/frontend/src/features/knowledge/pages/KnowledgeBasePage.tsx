import React, { FC, useState, useCallback, useEffect } from 'react';
import { UploadCloud, Download, RefreshCw, Trash, Play, Settings, FileText, Upload } from 'lucide-react';
import { useThemeStore } from '../../../state/useThemeStore';
import { useFileManagerStore } from '../hooks/useFileManagerStore';
import { useFileUpload } from '../hooks/useFileUpload';
import { useKnowledgeBase } from '../hooks/useKnowledgeBase';
import { useDragAndDrop } from '../../../hooks/useDragAndDrop';
import { SectionHeader, Heading, Button } from '../../../components';
import { KnowledgeConfigPanel } from '../components/KnowledgeConfigPanel';
import { FileUploadProgress } from '../components/FileUploadProgress';
import { PaginationControls } from '../components/PaginationControls';
import { FileViewerModal } from '../components/FileViewerModal';
import { DataTableToolbar, BulkActionButton, TableToolbarButton, FilterButton, SearchInput } from '../../../components/table-toolbar';
import { TypeFilter, DateFilter, SortBy, SortDirection } from '../types';
import { KnowledgeDataTable } from '../components/KnowledgeDataTable';
import { KnowledgeFilterPanel } from '../components/KnowledgeFilterPanel';
import { GenerateTestsModal } from '../components/GenerateTestsModal';
import { LinkToProjectModal } from '../components/LinkToProjectModal';
import { AttachToCollectionModal } from '../components/AttachToCollectionModal';

import { CollectionListSidebar } from '../components/CollectionListSidebar';
import { CollectionPanel } from '../components/CollectionPanel';
import { KnowledgeCoverageDashboard } from '../components/KnowledgeCoverageDashboard';
import { BarChart3 } from 'lucide-react';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { useRouter } from '../../../hooks/useRouter';
import { UnifiedItem } from '../types';
import { FileDto } from '../../../types';
import { KnowledgeCollection } from '../types/collection.types';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeBasePage.module.css';

export const KnowledgeBasePage: FC = () => {
    const { navigate } = useRouter();
    const { searchTerm, setSearchTerm } = useFileManagerStore();
    const contentLayout = useThemeStore(s => s.contentLayout);

    // Collection store
    const selectedCollectionId = useKnowledgeStore((state) => state.selectedCollectionId);
    const setSelectedCollectionId = useKnowledgeStore((state) => state.setSelectedCollectionId);
    const isCollectionPanelOpen = useKnowledgeStore((state) => state.isCollectionPanelOpen);
    const setIsCollectionPanelOpen = useKnowledgeStore((state) => state.setIsCollectionPanelOpen);
    const collectionPanelMode = useKnowledgeStore((state) => state.collectionPanelMode);
    const setCollectionPanelMode = useKnowledgeStore((state) => state.setCollectionPanelMode);
    const editingCollectionId = useKnowledgeStore((state) => state.editingCollectionId);
    const setEditingCollectionId = useKnowledgeStore((state) => state.setEditingCollectionId);

    const { uploads, uploadFilesAsync } = useFileUpload();
    const [isConfigOpen, setIsConfigOpen] = useState(false);
    const [viewingFile, setViewingFile] = useState<FileDto | null>(null);
    const [editingCollection, setEditingCollection] = useState<KnowledgeCollection | null>(null);
    const [isGenerateTestsModalOpen, setIsGenerateTestsModalOpen] = useState(false);
    const [generateTestsItems, setGenerateTestsItems] = useState<UnifiedItem[]>([]);
    const [isLinkToProjectModalOpen, setIsLinkToProjectModalOpen] = useState(false);
    const [linkToProjectItem, setLinkToProjectItem] = useState<UnifiedItem | null>(null);
    const [isAttachToCollectionModalOpen, setIsAttachToCollectionModalOpen] = useState(false);
    const [attachToCollectionItem, setAttachToCollectionItem] = useState<UnifiedItem | null>(null);
    const [viewMode, setViewMode] = useState<'list' | 'dashboard'>('list');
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
        stats,
        hasSelectedFailed,
        isLoading,
        fileInputRef,
        totalPages,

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
        handleReindexFailed,
        handleSelectAll,
        handleSelectRow,
        handleUploadFile,
        handleDelete,
    } = useKnowledgeBase(searchTerm, selectedCollectionId);

    // Drag and drop
    const { isDragging: isDragActive, handleDragEnter, handleDragLeave, handleDragOver, handleDrop } = useDragAndDrop({
        onDropFiles: (files) => uploadFilesAsync(files, selectedCollectionId)
    });

    // Sync drag state with store
    useEffect(() => {
        const { setIsDragging } = useFileManagerStore.getState();
        setIsDragging(isDragActive);
    }, [isDragActive]);

    // File input handler
    const handleFileInputChange = useCallback((e: React.ChangeEvent<HTMLInputElement>) => {
        if (e.target.files && e.target.files.length > 0) {
            uploadFilesAsync(Array.from(e.target.files), selectedCollectionId);
            e.target.value = '';
        }
    }, [uploadFilesAsync, selectedCollectionId]);

    // View handler - открывает редактор для файлов и страниц
    const getEditablePageForFile = useCallback((fileId: string) => {
        return filteredAndSortedItems.find(candidate =>
            candidate.type === 'page' && candidate.sourceFileId === fileId
        );
    }, [filteredAndSortedItems]);

    const handleView = useCallback((item: UnifiedItem) => {
        if (item.type === 'file') {
            const importedPage = getEditablePageForFile(item.id);
            navigate(importedPage ? `/knowledge/${importedPage.id}/edit` : `/knowledge/files/${item.id}/edit`);
        } else if (item.type === 'page') {
            navigate(`/knowledge/${item.id}/edit`);
        }
    }, [getEditablePageForFile, navigate]);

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

    const onReindexFailed = useCallback(() => {
        handleReindexFailed(filteredAndSortedItems);
    }, [handleReindexFailed, filteredAndSortedItems]);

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

    // Collection handlers
    const handleSelectCollection = useCallback((collectionId: string | null) => {
        setSelectedCollectionId(collectionId);
    }, [setSelectedCollectionId]);

    const handleCreateCollection = useCallback(() => {
        setEditingCollection(null);
        setCollectionPanelMode('create');
        setIsCollectionPanelOpen(true);
    }, [setCollectionPanelMode, setIsCollectionPanelOpen]);

    const handleEditCollection = useCallback((collection: KnowledgeCollection) => {
        setEditingCollection(collection);
        setCollectionPanelMode('edit');
        setIsCollectionPanelOpen(true);
    }, [setCollectionPanelMode, setIsCollectionPanelOpen]);

    const handleCloseCollectionPanel = useCallback(() => {
        setIsCollectionPanelOpen(false);
        setEditingCollection(null);
    }, [setIsCollectionPanelOpen]);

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
    const handleAttachToCollection = useCallback((item: UnifiedItem) => {
        setAttachToCollectionItem(item);
        setIsAttachToCollectionModalOpen(true);
    }, []);

    const handleEdit = useCallback((item: UnifiedItem) => {
        if (item.type === 'page') {
            navigate(`/knowledge/${item.id}/edit`);
        } else if (item.type === 'file') {
            const importedPage = getEditablePageForFile(item.id);
            navigate(importedPage ? `/knowledge/${importedPage.id}/edit` : `/knowledge/files/${item.id}/edit`);
        }
    }, [getEditablePageForFile, navigate]);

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
                {/* Left Sidebar - Collection List */}
                <CollectionListSidebar
                    currentCollectionId={selectedCollectionId}
                    onSelectCollection={handleSelectCollection}
                    onCreateCollection={handleCreateCollection}
                    onEditCollection={handleEditCollection}
                />

                {/* Right Content */}
                <div className={sharedStyles.content}>
                    {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}

                    {isDragActive && (
                        <div className={sharedStyles.dragOverlay}>
                            <UploadCloud size={48} style={{ color: 'hsl(var(--primary))', marginBottom: '1rem' }} />
                            <span style={{ color: 'hsl(var(--primary))', fontSize: '1.2rem' }}>Отпустите файлы для загрузки</span>
                        </div>
                    )}

                    {/* Page Header */}
                    <SectionHeader
                        isPageHeader
                        title={<Heading level={2}>База знаний</Heading>}
                        actions={
                            <>
                                {/* Toggle View Mode */}
                                <Button
                                    variant={viewMode === 'dashboard' ? 'black' : 'secondary'}
                                    onClick={() => setViewMode(viewMode === 'list' ? 'dashboard' : 'list')}
                                    title={viewMode === 'list' ? 'Показать дашборд покрытия' : 'Показать список'}
                                    icon={<BarChart3 size={18} />}
                                >
                                    {viewMode === 'list' ? 'Аналитика' : 'Список'}
                                </Button>
                                {/* Кнопка Создать страницу */}
                                <Button
                                    variant="secondary"
                                    icon={<FileText size={16} />}
                                    onClick={() => navigate('/knowledge/new')}
                                >
                                    Создать страницу
                                </Button>
                                {/* Кнопка Загрузить файлы */}
                                <Button
                                    variant="primary"
                                    icon={<Upload size={16} />}
                                    onClick={handleUploadFile}
                                >
                                    Загрузить файлы
                                </Button>
                            </>
                        }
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
                                    <FilterButton
                                        tooltip={activeKnowledgeFilterCount > 0 ? `Фильтры: ${activeKnowledgeFilterCount}` : 'Фильтры'}
                                        active={showFilters || activeKnowledgeFilterCount > 0}
                                        count={activeKnowledgeFilterCount}
                                        onClearFilters={handleClearConfiguredFilters}
                                        onClick={() => setShowFilters(prev => !prev)}
                                    />
                                    <SearchInput
                                        placeholder="Поиск по базе знаний..."
                                        value={searchTerm}
                                        onChange={(e) => handleSearchChange(e.target.value)}
                                    />
                                    <TableToolbarButton
                                        icon={<Settings size={18} />}
                                        iconOnly={false}
                                        onClick={() => setIsConfigOpen(true)}
                                    >
                                        Конфигурация
                                    </TableToolbarButton>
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
                            onSelectRow={handleSelectRow}
                            onView={handleView}
                            onDelete={handleDelete}
                            onEdit={handleEdit}
                            onGenerateTests={handleGenerateTests}
                            onLinkToProject={handleLinkToProject}
                            onAttachToCollection={handleAttachToCollection}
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

                        <AttachToCollectionModal
                            isOpen={isAttachToCollectionModalOpen}
                            onClose={() => {
                                setIsAttachToCollectionModalOpen(false);
                                setAttachToCollectionItem(null);
                            }}
                            item={attachToCollectionItem}
                            defaultCollectionId={selectedCollectionId}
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

                    {/* Collection Panel */}
                    <CollectionPanel
                        isOpen={isCollectionPanelOpen}
                        onClose={handleCloseCollectionPanel}
                        mode={collectionPanelMode}
                        collection={editingCollection}
                    />
                </div>
            </div>
        </div>
    );
};
